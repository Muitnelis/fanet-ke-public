"""Синтез сумматоров и умножителей в Yosys с отображением на библиотеку Nangate 45 нм."""
import subprocess, sys, json, os
os.chdir(os.path.dirname(os.path.abspath(__file__)))

def v_rca(w):
    return f"""module top(input [{w-1}:0] a, b, output [{w-1}:0] s, output co);
  wire [{w}:0] c; assign c[0] = 1'b0;
  genvar i;
  generate for (i = 0; i < {w}; i = i + 1) begin : fa
    assign s[i] = a[i] ^ b[i] ^ c[i];
    assign c[i+1] = (a[i] & b[i]) | (a[i] & c[i]) | (b[i] & c[i]);
  end endgenerate
  assign co = c[{w}];
endmodule
"""

def v_add(w):
    return f"""module top(input [{w-1}:0] a, b, output [{w}:0] s);
  assign s = a + b;
endmodule
"""

def v_array(w):
    # матричный умножитель по рис. 5.18 Harris & Harris: ряды сумматоров с последовательным переносом
    L = [f"module top(input [{w-1}:0] a, b, output [{2*w-1}:0] p);"]
    L.append(f"  wire [{w-1}:0] pp [0:{w-1}];")
    L.append(f"  genvar i, j;")
    L.append(f"  generate for (i = 0; i < {w}; i = i + 1) begin : r")
    L.append(f"    for (j = 0; j < {w}; j = j + 1) begin : c")
    L.append(f"      assign pp[i][j] = a[j] & b[i];")
    L.append(f"    end end endgenerate")
    # acc[k] — сумма после ряда k: w+1 разрядов
    L.append(f"  wire [{w}:0] acc [0:{w-1}];")
    L.append(f"  assign acc[0] = {{1'b0, pp[0]}};")
    L.append(f"  assign p[0] = acc[0][0];")
    L.append(f"  generate for (i = 1; i < {w}; i = i + 1) begin : row")
    L.append(f"    wire [{w}:0] c; assign c[0] = 1'b0;")
    L.append(f"    for (j = 0; j < {w}; j = j + 1) begin : fa")
    L.append(f"      wire x = acc[i-1][j+1], y = pp[i][j];")
    L.append(f"      assign acc[i][j] = x ^ y ^ c[j];")
    L.append(f"      assign c[j+1] = (x & y) | (x & c[j]) | (y & c[j]);")
    L.append(f"    end")
    L.append(f"    assign acc[i][{w}] = c[{w}];")
    L.append(f"    assign p[i] = acc[i][0];")
    L.append(f"  end endgenerate")
    L.append(f"  assign p[{2*w-1}:{w}] = acc[{w-1}][{w}:1];")
    L.append("endmodule")
    return "\n".join(L) + "\n"

def v_mul(w):
    return f"""module top(input [{w-1}:0] a, b, output [{2*w-1}:0] p);
  assign p = a * b;
endmodule
"""


def v_dadda(w):
    """Умножитель с деревом Дадды: частичные произведения a[j]&b[i], сокращение
    полными и полусумматорами по алгоритму Дадды, итоговое сложение двух строк
    префиксным сумматором Когге — Стоуна."""
    L = [f"module top(input [{w-1}:0] a, b, output [{2*w-1}:0] p);"]
    cols = [[] for _ in range(2 * w + 1)]
    for i in range(w):
        for j in range(w):
            n = f"pp_{i}_{j}"; L.append(f"  wire {n} = a[{j}] & b[{i}];"); cols[i + j].append(n)
    ds = [2]
    while ds[-1] < w: ds.append(ds[-1] * 3 // 2)
    cnt = [0]
    def new():
        cnt[0] += 1; return f"t{cnt[0]}"
    for d in reversed([x for x in ds if x < max(len(c) for c in cols)]):
        nc = [[] for _ in cols]
        for i in range(len(cols)):
            avail = list(cols[i]); h = len(avail) + len(nc[i])
            while h > d:
                if h - d == 1:
                    x, y = avail.pop(), avail.pop(); s_, c_ = new(), new()
                    L.append(f"  wire {s_} = {x} ^ {y}; wire {c_} = {x} & {y};"); h -= 1
                else:
                    x, y, z = avail.pop(), avail.pop(), avail.pop(); s_, c_ = new(), new()
                    L.append(f"  wire {s_} = {x} ^ {y} ^ {z}; wire {c_} = ({x} & {y}) | ({x} & {z}) | ({y} & {z});"); h -= 2
                nc[i].append(s_); nc[i + 1].append(c_)
            nc[i] = avail + nc[i]
        cols = nc
    r0 = [c[0] if len(c) > 0 else "1'b0" for c in cols[:2 * w]]
    r1 = [c[1] if len(c) > 1 else "1'b0" for c in cols[:2 * w]]
    assert all(len(c) <= 2 for c in cols)
    L.append(f"  wire [{2*w-1}:0] r0 = {{{', '.join(reversed(r0))}}};")
    L.append(f"  wire [{2*w-1}:0] r1 = {{{', '.join(reversed(r1))}}};")
    # префиксный сумматор Когге — Стоуна для двух строк, разрядность 2w
    n2 = 2 * w
    L.append(f"  wire [{n2-1}:0] g0 = r0 & r1, p0 = r0 ^ r1;")
    g, pr, k, lev = "g0", "p0", 1, 0
    while k < n2:
        lev += 1
        L.append(f"  wire [{n2-1}:0] g{lev}, p{lev};")
        for i in range(n2):
            if i >= k:
                L.append(f"  assign g{lev}[{i}] = {g}[{i}] | ({pr}[{i}] & {g}[{i-k}]);")
                L.append(f"  assign p{lev}[{i}] = {pr}[{i}] & {pr}[{i-k}];")
            else:
                L.append(f"  assign g{lev}[{i}] = {g}[{i}]; assign p{lev}[{i}] = {pr}[{i}];")
        g, pr, k = f"g{lev}", f"p{lev}", 2 * k
    L.append(f"  assign p[0] = p0[0];")
    L.append(f"  assign p[{n2-1}:1] = p0[{n2-1}:1] ^ {g}[{n2-2}:0];")
    L.append("endmodule")
    return "\n".join(L) + "\n"

DESIGNS = {
    'rca':   (v_rca,   "synth -top top -flatten -noabc"),
    'bk':    (v_add,   "synth -top top -flatten -noabc"),   # $lcu по умолчанию — Брента — Кунга
    'ks':    (v_add,   "synth -top top -flatten -run begin:fine; techmap -map +/techmap.v -map +/choices/kogge-stone.v; synth -top top -flatten -noabc -run fine:"),
    'array': (v_array, "synth -top top -flatten -noabc"),
    'booth': (v_mul,   "synth -top top -flatten -noabc -booth"),
    'dadda': (v_dadda, "synth -top top -flatten -noabc"),
}

def run(name, w):
    gen, flow = DESIGNS[name]
    base = f"{name}{w}"
    open(base + ".v", "w").write(gen(w))
    script = (f"read_verilog {base}.v; {flow}; "
              f"abc -liberty nangate.lib -script +strash;map;topo; opt_clean; "
              f"tee -o {base}.stat stat -liberty nangate.lib; write_json {base}.json")
    r = subprocess.run(["yowasp-yosys", "-q", "-p", script], capture_output=True, text=True)
    if r.returncode:
        print(r.stdout[-2000:], r.stderr[-2000:]); raise SystemExit(1)
    return base

if __name__ == "__main__":
    for w in map(int, sys.argv[1:] or ["8", "16", "32", "64"]):
        for name in DESIGNS:
            b = run(name, w)
            st = open(b + ".stat").read()
            cells = [l for l in st.splitlines() if "cells" in l.lower()][:1]
            print(b, cells, flush=True)
