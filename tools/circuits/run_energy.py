"""Расчёт энергии сложения и умножения машинных слов на библиотеке Nangate 45 нм.
Запуск: python3 synth.py 8 16 32 64 && python3 run_energy.py"""
import json, sys, time, numpy as np
from libsim import load_library, Netlist, simulate

WS = [int(x) for x in sys.argv[1:]] or [8, 16, 32, 64]
DES = ['rca', 'bk', 'ks', 'array', 'booth', 'dadda']
rng = np.random.default_rng(1)
needed = set()
for w in WS:
    for d in DES:
        for c in json.load(open(f'{d}{w}.json'))['modules']['top']['cells'].values():
            needed.add(c['type'])
lib = load_library('nangate.lib', needed)

def check(net, w, d, inp):
    """Проверка правильности схемы: результат при нулевых задержках = a+b или a*b."""
    from libsim import simulate as _s
    K = inp.shape[1]
    v = np.zeros((net.n, K), np.uint8); v[1] = 1; v[net.in_nets] = inp
    for gi in net.topo():
        g = net.gates[gi]; v[g['out']] = net.fn[g['type']]([v[x] for x in g['ins']])
    a = sum(inp[i].astype(object) << i for i in range(w))
    b = sum(inp[w + i].astype(object) << i for i in range(w))
    res = sum(v[n].astype(object) << i for i, n in enumerate(net.out_nets))
    ref = a * b if d in ('array', 'booth', 'dadda') else a + b
    assert all(res == ref), d

print('схема;w;элементов;t_кр_пс;E0_фДж;Eтр_фДж;Eин_фДж;T0;Tтр;Tин', flush=True)
for w in WS:
    K = 200 if w <= 32 else 80
    for d in DES:
        net = Netlist(f'{d}{w}.json', lib)
        inp = rng.integers(0, 2, (len(net.in_nets), K + 1), dtype=np.uint8)
        check(net, w, d, inp)
        res = [simulate(net, inp[:, :-1], inp[:, 1:], m) for m in ('zero', 'transport', 'inertial')]
        print(f'{d};{w};{len(net.gates)};{net.critical_path():.0f};' +
              ';'.join(f'{e:.1f}' for e, _ in res) + ';' + ';'.join(f'{n:.1f}' for _, n in res), flush=True)
