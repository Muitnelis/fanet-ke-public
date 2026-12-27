"""Оценка энергопотребления синтезированной схемы по данным библиотеки элементов
(формат Liberty) — упрощённый аналог расчёта мощности в САПР.

Для каждого элемента из библиотеки берутся: логическая функция, ёмкости входов,
задержка (таблицы cell_rise/cell_fall), энергия внутреннего переключения
(таблицы internal_power). Ёмкость проводника оценивается по модели нагрузки
проводов библиотеки (default_wire_load). Для каждой смены входного набора
моделируется переходный процесс (модели задержек: нулевые, транспортные,
инерционные) и суммируется энергия всех переключений:
    E = sum по переключениям ( E_внутр + 1/2 * C_нагр * U^2 ).
Ток утечки не учитывается."""
import re, json, numpy as np

# ---------------------------------------------------------------- Liberty
def tokenize(text):
    text = re.sub(r'/\*.*?\*/', ' ', text, flags=re.S).replace('\\\n', ' ')
    return re.findall(r'"[^"]*"|[{}();:,]|[^\s{}();:,"]+', text)

def parse_group(tok, i):
    """Разбор группы Liberty: возвращает (attrs, groups, i)."""
    attrs, groups = {}, []
    while tok[i] != '}':
        name = tok[i]; i += 1
        if tok[i] == ':':
            val = tok[i + 1]; i += 2
            if tok[i] == ';': i += 1
            attrs[name] = val.strip('"')
        elif tok[i] == '(':
            args = []; i += 1
            while tok[i] != ')':
                if tok[i] != ',': args.append(tok[i].strip('"'))
                i += 1
            i += 1
            if tok[i] == '{':
                a, g, i = parse_group(tok, i + 1)
                groups.append((name, args, a, g))
            else:
                if tok[i] == ';': i += 1
                attrs.setdefault(name, []).append(args)
        else:
            i += 1
    return attrs, groups, i + 1

def load_library(path, needed):
    text = open(path).read()
    lib = {'cells': {}}
    head = text[:text.index('cell (')]
    lib['voltage'] = float(re.search(r'nom_voltage\s*:\s*([\d.]+)', head).group(1))
    wl_name = re.search(r'default_wire_load\s*:\s*"([^"]+)"', head).group(1)
    wl = re.search(r'wire_load\("' + re.escape(wl_name) + r'"\)\s*\{(.*?)\}', head, re.S).group(1)
    lib['wire_cap'] = float(re.search(r'capacitance\s*:\s*([\d.eE+-]+)', wl).group(1))
    lib['wire_slope'] = float(re.search(r'slope\s*:\s*([\d.eE+-]+)', wl).group(1))
    lib['fanout_len'] = {int(a): float(b) for a, b in re.findall(r'fanout_length\(\s*(\d+)\s*,\s*([\d.]+)\s*\)', wl)}
    for m in re.finditer(r'\n\s*cell \((\w+)\)\s*\{', text):
        name = m.group(1)
        if name not in needed: continue
        tok = tokenize(text[m.end():m.end() + 400000])
        attrs, groups, _ = parse_group(tok, 0)
        cell = {'inputs': {}, 'outputs': {}}
        for gname, args, a, g in groups:
            if gname != 'pin': continue
            pin = args[0]
            if a.get('direction') == 'input':
                cell['inputs'][pin] = float(a['capacitance'])
            elif a.get('direction') == 'output':
                o = {'function': a['function'], 'delay': [], 'trans': [], 'power': []}
                for gn, ar, aa, gg in g:
                    if gn == 'timing':
                        tabs = {x[0]: x for x in gg}
                        o['delay'].append((aa['related_pin'], table(tabs['cell_rise']), table(tabs['cell_fall'])))
                        o['trans'].append((aa['related_pin'], table(tabs['rise_transition']), table(tabs['fall_transition'])))
                    if gn == 'internal_power':
                        tabs = {x[0]: x for x in gg}
                        o['power'].append((aa['related_pin'], table(tabs['rise_power']), table(tabs['fall_power'])))
                cell['outputs'][pin] = o
        lib['cells'][name] = cell
    return lib

def table(grp):
    _, _, a, _ = grp
    nums = lambda s: np.array([float(x) for x in s.split(',')])
    i1 = nums(a['index_1'][0][0]); i2 = nums(a['index_2'][0][0])
    vals = np.array([nums(r) for r in a['values'][0]])
    return i1, i2, vals

def lookup(tab, x, y):
    """Билинейная интерполяция (с экстраполяцией по краям)."""
    i1, i2, v = tab
    def frac(idx, t):
        k = int(np.clip(np.searchsorted(idx, t) - 1, 0, len(idx) - 2))
        return k, (t - idx[k]) / (idx[k + 1] - idx[k])
    a, fa = frac(i1, x); b, fb = frac(i2, y)
    return ((1 - fa) * (1 - fb) * v[a, b] + fa * (1 - fb) * v[a + 1, b]
            + (1 - fa) * fb * v[a, b + 1] + fa * fb * v[a + 1, b + 1])

# ---------------------------------------------------------- логические функции
def compile_function(expr, pins):
    """Перевод выражения Liberty в выражение Python над массивами 0/1."""
    tok = re.findall(r"[A-Za-z_]\w*|[!()&|^*+']|[01]", expr); p = [0]
    def peek(): return tok[p[0]] if p[0] < len(tok) else None
    def take(): p[0] += 1; return tok[p[0] - 1]
    def atom():
        t = take()
        if t == '(':
            e = orx(); take(); r = e
        elif t == '!':
            r = '(1^' + atom() + ')'
        elif t in ('0', '1'):
            r = t
        else:
            r = 'v[%d]'% pins.index(t)
        while peek() == "'": take(); r = '(1^' + r + ')'
        return r
    def xorx():
        e = atom()
        while peek() == '^': take(); e = '(' + e + '^' + atom() + ')'
        return e
    def andx():
        e = xorx()
        while peek() in ('&', '*') or (peek() not in (None, '|', '+', ')')):
            if peek() in ('&', '*'): take()
            e = '(' + e + '&' + xorx() + ')'
        return e
    def orx():
        e = andx()
        while peek() in ('|', '+'): take(); e = '(' + e + '|' + andx() + ')'
        return e
    return eval('lambda v: ' + orx())

# ---------------------------------------------------------------- схема
class Netlist:
    def __init__(self, json_path, lib, out_load=None):
        m = json.load(open(json_path))['modules']['top']
        self.inputs, self.outputs = [], []
        for name, port in m['ports'].items():
            (self.inputs if port['direction'] == 'input' else self.outputs).append((name, port['bits']))
        # нумерация цепей: 0 и 1 — константы
        ids = {'0': 0, '1': 1}
        def nid(b):
            if b not in ids: ids[b] = len(ids)
            return ids[b]
        self.in_nets = [nid(b) for _, bits in self.inputs for b in bits]
        self.gates = []
        for c in m['cells'].values():
            cell = lib['cells'][c['type']]
            outs = [p for p in c['connections'] if p in cell['outputs']]
            assert len(outs) == 1, c['type']
            op = outs[0]; pins = list(cell['inputs'])
            self.gates.append({'type': c['type'], 'pins': pins,
                               'ins': [nid(c['connections'][q][0]) for q in pins],
                               'out': nid(c['connections'][op][0]), 'opin': op})
        self.out_nets = [nid(b) for _, bits in self.outputs for b in bits]
        self.n = len(ids)
        # нагрузка цепей: входы элементов + проводник по модели нагрузки + нагрузка выходов
        pin_cap = np.zeros(self.n); fanout = np.zeros(self.n, int)
        for g in self.gates:
            for q, net in zip(g['pins'], g['ins']):
                pin_cap[net] += lib['cells'][g['type']]['inputs'][q]; fanout[net] += 1
        out_load = out_load if out_load is not None else 1.6        # фФ — вход элемента NAND2_X1
        for net in self.out_nets: pin_cap[net] += out_load; fanout[net] += 1
        fl = lib['fanout_len']; mx = max(fl)
        wire = np.array([0.0 if f == 0 else lib['wire_cap'] * (fl[f] if f in fl else
                         fl[mx] + lib['wire_slope'] * (f - mx)) for f in fanout])
        self.load = pin_cap + wire; self.load[:2] = 0
        V = lib['voltage']
        self.e_switch = 0.5 * self.load * V * V                       # фДж на переключение
        # статический расчёт крутизны фронтов, задержек и внутренней энергии
        order = self.topo()
        slew = np.full(self.n, 0.01)                                  # нс на входах схемы
        self.delay = {}; self.e_int = np.zeros(self.n)
        for gi in order:
            g = self.gates[gi]; o = lib['cells'][g['type']]['outputs'][g['opin']]
            L = self.load[g['out']]
            ds, ts, es = [], [], []
            for rp, tr, tf in o['delay']:
                s = slew[g['ins'][g['pins'].index(rp)]]
                ds.append((lookup(tr, s, L) + lookup(tf, s, L)) / 2)
            for rp, tr, tf in o['trans']:
                s = slew[g['ins'][g['pins'].index(rp)]]
                ts.append(max(lookup(tr, s, L), lookup(tf, s, L)))
            for rp, pr, pf in o['power']:
                s = slew[g['ins'][g['pins'].index(rp)]]
                es.append((lookup(pr, s, L) + lookup(pf, s, L)) / 2)
            self.delay[gi] = float(np.mean(ds)) * 1000                # пс
            slew[g['out']] = max(ts)
            self.e_int[g['out']] = float(np.mean(es)) if es else 0.0  # фДж на переключение выхода
        self.fn = {}
        for g in self.gates:
            if g['type'] not in self.fn:
                o = lib['cells'][g['type']]['outputs'][g['opin']]
                self.fn[g['type']] = compile_function(o['function'], g['pins'])

    def topo(self):
        drv = {g['out']: i for i, g in enumerate(self.gates)}
        seen, order = set(), []
        def visit(i):
            stack = [(i, 0)]
            while stack:
                j, k = stack.pop()
                if k == 0:
                    if j in seen: continue
                    seen.add(j); stack.append((j, 1))
                    for net in self.gates[j]['ins']:
                        if net in drv and drv[net] not in seen: stack.append((drv[net], 0))
                else:
                    order.append(j)
        for i in range(len(self.gates)): visit(i)
        return order

    def critical_path(self):
        t = np.zeros(self.n)
        for gi in self.topo():
            g = self.gates[gi]
            t[g['out']] = max(t[x] for x in g['ins']) + self.delay[gi]
        return t.max()

# ------------------------------------------------------------ моделирование
def simulate(net, inputs_old, inputs_new, model, step=2.0):
    """Возвращает (энергия, фДж; количество переключений) на одну смену набора (среднее).
    inputs_*: массивы (число входных разрядов, K)."""
    K = inputs_old.shape[1]
    order = net.topo()
    groups = {}
    for gi in order:
        groups.setdefault(net.gates[gi]['type'], []).append(gi)
    gtab = {t: (np.array([net.gates[i]['out'] for i in gl]),
                [np.array([net.gates[i]['ins'][k] for i in gl]) for k in range(len(net.gates[gl[0]]['ins']))],
                gl) for t, gl in groups.items()}
    def settle(inp):
        v = np.zeros((net.n, K), np.uint8); v[1] = 1
        v[net.in_nets] = inp
        for gi in order:                                   # по топологическому порядку
            g = net.gates[gi]
            v[g['out']] = net.fn[g['type']]([v[x] for x in g['ins']])
        return v
    v0, v1 = settle(inputs_old), settle(inputs_new)
    e_net = (net.e_switch + net.e_int)[:, None]
    # энергия переключения входов схемы (заряд их нагрузки)
    e_in = ((v0[net.in_nets] != v1[net.in_nets]) * net.e_switch[net.in_nets][:, None]).sum(0)
    if model == 'zero':
        ch = (v0 != v1); ch[net.in_nets] = False
        E = (ch * e_net).sum(0) + e_in
        return E.mean(), ch.sum(0).mean()
    # задержки в шагах
    dsteps = {}
    for t, (outs, ins, gl) in gtab.items():
        dsteps[t] = np.array([max(1, int(round(net.delay[i] / step))) for i in gl])
    dmax = max(int(d.max()) for d in dsteps.values())
    y = v0.copy(); y[net.in_nets] = inputs_new
    def F(state):
        f = state.copy()
        for t, (outs, ins, gl) in gtab.items():
            f[outs] = net.fn[t]([state[x] for x in ins])
        return f
    hist = [v0.copy() for _ in range(dmax - 1)] + [F(y)]    # F(t-dmax) .. F(t-1)
    since = np.zeros((net.n, K), np.int32)                   # шагов с последнего изменения F
    since[:] = 10 ** 6
    fprev = hist[-1]
    since[(fprev != v0)] = 0
    E = e_in.astype(float).copy(); toggles = np.zeros(K)
    t = 0
    while True:
        t += 1
        nxt = y.copy()
        for typ, (outs, ins, gl) in gtab.items():
            d = dsteps[typ]
            if model == 'transport':
                cand = np.empty((len(outs), K), np.uint8)
                for dv in np.unique(d):
                    sel = d == dv
                    cand[sel] = hist[-dv][outs[sel]]
                nxt[outs] = cand
            else:                                            # инерционная
                f_now = hist[-1][outs]
                ok = since[outs] + 1 >= d[:, None]          # F не менялась не менее d шагов
                nxt[outs] = np.where(ok, f_now, y[outs])
        ch = (nxt != y)
        toggles += ch.sum(0); E += (ch * e_net).sum(0)
        y = nxt
        f = F(y)
        since = np.where(f != hist[-1], 0, since + 1)
        hist = hist[1:] + [f]
        if (y == f).all() and all((h == f).all() for h in hist):
            break
        if t > 10 ** 6: raise RuntimeError('не установилось')
    assert (y == v1).all()
    return E.mean(), toggles.mean()
