#!/usr/bin/env python3
"""Проверка APK-сборки без Gradle: нет ли вызовов методов с invokedynamic.

Сборка идёт через dx без desugaring: invokedynamic (лямбды Java 8) на Android 8–13 даёт NoSuchMethodError
LambdaMetafactory во время работы. Наш код компилируется без invokedynamic (-Xlambdas=class), но в стандартной
библиотеке Kotlin такие методы есть (например, compareBy с несколькими лямбдами).
Проверка: методы с invokedynamic в классах после ProGuard и вызовы их из нашего кода и из методов, вызываемых
нашим кодом (транзитивно). Аргумент — каталог с распакованными классами (out.jar).
Использование: python3 check-indy.py <каталог>
"""
import os
import re
import subprocess
import sys

root = sys.argv[1]
classes = []
for d, _, fs in os.walk(root):
    for f in fs:
        if f.endswith(".class"):
            classes.append(os.path.relpath(os.path.join(d, f), root)[:-6])
calls = {}      # "pkg/Cls.method" -> set of callees
supers = {}     # класс -> суперкласс (фасады многофайловых классов Kotlin наследуют методы частей)
indy = set()
cur = None
cls = None
for i in range(0, len(classes), 200):
    out = subprocess.run(["javap", "-c", "-p", "-cp", root] + [c.replace("/", ".") for c in classes[i:i + 200]],
                         capture_output=True, text=True).stdout
    for line in out.splitlines():
        m = re.match(r"^(?:public |private |protected |final |static |abstract |synchronized |native |\S+ )*(?:class|interface|enum) (\S+)", line)
        if m and not line.startswith(" "):
            cls = m.group(1).replace(".", "/").split("<")[0]
            e = re.search(r" extends ([\w.$]+)", line)
            if e:
                supers[cls] = e.group(1).replace(".", "/")
            continue
        m = re.match(r"^  \S.*?([\w$<>]+)\(.*\).*;$", line)
        if m and cls:
            cur = cls + "." + m.group(1)
            calls.setdefault(cur, set())
            continue
        if cur is None:
            continue
        if "invokedynamic" in line:
            indy.add(cur)
        m = re.search(r"invoke(?:static|virtual|special|interface)\s+#\d+\s+// (?:Interface)?Method ([\w/$]+)\.([\w$<>\"]+):", line)
        if m:
            calls[cur].add(m.group(1) + "." + m.group(2).strip('"'))
def resolve(c):
    """Вызов Cls.m, если у Cls нет такого метода, — метод суперкласса."""
    cl, _, m = c.rpartition(".")
    while cl and cl + "." + m not in calls and cl in supers:
        cl = supers[cl]
    return cl + "." + m


for k in calls:
    calls[k] = {resolve(c) for c in calls[k]}
# методы, из которых достижим invokedynamic
bad = set(indy)
changed = True
while changed:
    changed = False
    for k, v in calls.items():
        if k not in bad and v & bad:
            bad.add(k); changed = True
ours = sorted(k for k in bad if k.startswith("ru/spbpu/"))
if ours:
    print("ОШИБКА: из нашего кода вызываются методы с invokedynamic (на Android — NoSuchMethodError):")
    for k in ours:
        print("  ", k, "->", ", ".join(sorted(c for c in calls[k] if c in bad))[:300])
    sys.exit(1)
print("invokedynamic: из нашего кода не вызывается (методов с invokedynamic в сборке: %d)" % len(indy))
