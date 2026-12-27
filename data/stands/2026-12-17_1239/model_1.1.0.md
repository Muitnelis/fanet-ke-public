# Стенд из 11 телефонов: сравнение модели и эксперимента, 2026-12-24 11:02

**Итоговая модель — Chinoe BV6600E (Y1), ошибка замера 14,9 %, тихий узел выбран вручную: отношений протоколов в пределах ±15 % — 5 из 10** (γ_с = 1,22)

Ошибка замера тихого узла больше 5,5 %: стенд неточный, сравнение ненадёжно.

По сумме всех узлов (справочно; ошибка суммы — от шумных телефонов): отношений протоколов в пределах ±15 % — 0 из 0; «что дешевле» совпало — 0 из 0

| Сведения |  |
|---|---|
| Теория | Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + Xiaomi M2006C3LG A + Xiaomi M2006C3LG B + samsung SM-A015F + samsung SM-A605FN + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-24 11:02 |
| Эксперимент | Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + Xiaomi M2006C3LG A + Xiaomi M2006C3LG B + samsung SM-A015F + samsung SM-A605FN + unknown Phh-Treble vanilla + vivo V2061, 2026-12-24 11:02 (стенд из 11 телефонов) |
| Версия | 1.1.0 |

```
══════════════════════════════════════════════════════════════════
ИТОГ СТЕНДА (телефонов: 11, n = 10)
Тихий узел: Chinoe BV6600E (Y1), ошибка замера 14,9 %, выбран вручную
Модель: итоговая (множитель связи γ_с = 1,22 по парному протоколу этого стенда)

Энергия одного выполнения у тихого узла, мкДж
  протокол             замер     расчёт   замер/расчёт
  парный               737,5      737,5           1,00
  с обращением         718,3      837,0           0,86
  групповой          17484,9    17651,0           0,99
  DH Curve25519       7745,4     8541,8           0,91
  DH P-256            5300,0    10788,0           0,49

Отношения протоколов: замер / расчёт, допуск 0,85–1,15
  с обращением / парный                0,86  ✓
  групповой / парный                   0,99  ✓
  DH Curve25519 / парный               0,91  ✓
  DH P-256 / парный                    0,49  ✗
  групповой / с обращением             1,15  ✗
  DH Curve25519 / с обращением         1,06  ✓
  DH P-256 / с обращением              0,57  ✗
  DH Curve25519 / групповой            0,92  ✓
  DH P-256 / групповой                 0,50  ✗
  DH P-256 / DH Curve25519             0,54  ✗

Итог: в допуске 5 из 10
══════════════════════════════════════════════════════════════════
```

## Итоговая модель: тихий узел Chinoe BV6600E (Y1)

Множитель связи γ_с = 1,22 (по парному протоколу); множитель вычислений γ_в = 1,00; вычисления пары DH по частям: DH Curve25519 5684 мкДж, DH P-256 7878 мкДж; P_ож = 3,3 мВт; энергия бита: приём 4,3, отправка 24,3 нДж/бит.

| Протокол | n | Замер | Ст. ошибка | Вычисления | Ожидание | Связь | Расчёт | Замер / расчёт |
|---|---:|---:|---|---:|---:|---:|---:|---:|
| парный | 10 | 737,5 | ±5,3 % | 12,4 | 76,7 | 648,4 | 737,5 | 1,00 |
| парный с обращением | 10 | 718,3 | ±1,8 % | 106,8 | 81,8 | 648,4 | 837,0 | 0,86 |
| DH (Curve25519) | 10 | 7745,4 | ±32,2 % | 5683,8 | 2205,3 | 652,7 | 8541,8 | 0,91 |
| DH (P-256) | 10 | 5300,0 | ±6,5 % | 7878,1 | 2248,3 | 661,6 | 10788,0 | 0,49 |
| групповой | 10 | 17484,9 | ±2,0 % | 1737,4 | 601,1 | 15312,5 | 17651,0 | 0,99 |

| Телефон | Узел | Архив |
|---|---|---|
| Google Pixel 7 | Z (ведущий) | fanetke_Google_Pixel_7_20261217_1239.zip |
| Chinoe BV6600E | Y1 | fanetke_Chinoe_BV6600E_20261217_1239.zip |
| HUAWEI ANA-NX9 | Y2 | fanetke_HUAWEI_ANA-NX9_20261217_1239.zip |
| OUKITEL WP200 Pro | Y3 | fanetke_OUKITEL_WP200_Pro_20261217_1239.zip |
| OUKITEL WP5 Pro | Y4 | fanetke_OUKITEL_WP5_Pro_20261217_1239.zip |
| Xiaomi M2006C3LG A | Y5 | fanetke_Xiaomi_M2006C3LG_A_20261217_1239.zip |
| Xiaomi M2006C3LG B | Y6 | fanetke_Xiaomi_M2006C3LG_B_20261217_1239.zip |
| samsung SM-A015F | Y7 | fanetke_samsung_SM-A015F_20261217_1239.zip |
| samsung SM-A605FN | Y8 | fanetke_samsung_SM-A605FN_20261217_1239.zip |
| unknown Phh-Treble vanilla | Y9 | fanetke_unknown_Phh-Treble_vanilla_20261217_1239.zip |
| vivo V2061 | Y10 | fanetke_vivo_V2061_20261217_1239.zip |

<details><summary>Энергия у каждого узла (замер и расчёт итоговой модели по своему c, мкДж)</summary>

| Телефон | Узел | Протокол | n | Замер | Расчёт | Замер / расчёт |
|---|---|---|---:|---:|---:|---:|
| Google Pixel 7 | Z | парный | 10 | 5395,5 | 5395,5 | 1,00 |
| Chinoe BV6600E | Y1 | парный | 10 | 737,5 | 737,5 | 1,00 |
| HUAWEI ANA-NX9 | Y2 | парный | 10 | 839,9 | — | — |
| OUKITEL WP5 Pro | Y4 | парный | 10 | 920,9 | — | — |
| samsung SM-A015F | Y7 | парный | 10 | 259,1 | — | — |
| unknown Phh-Treble vanilla | Y9 | парный | 10 | 557,4 | — | — |
| vivo V2061 | Y10 | парный | 10 | 503,4 | 503,4 | 1,00 |
| Google Pixel 7 | Z | парный с обращением | 10 | 7373,3 | 7079,4 | 1,04 |
| Chinoe BV6600E | Y1 | парный с обращением | 10 | 718,3 | 837,0 | 0,86 |
| HUAWEI ANA-NX9 | Y2 | парный с обращением | 10 | 1554,7 | — | — |
| OUKITEL WP5 Pro | Y4 | парный с обращением | 10 | 239,9 | — | — |
| samsung SM-A015F | Y7 | парный с обращением | 10 | 980,5 | — | — |
| unknown Phh-Treble vanilla | Y9 | парный с обращением | 10 | 561,9 | — | — |
| vivo V2061 | Y10 | парный с обращением | 10 | 260,2 | 541,7 | 0,48 |
| Google Pixel 7 | Z | DH (Curve25519) | 10 | 27840,1 | 70874,9 | 0,39 |
| Chinoe BV6600E | Y1 | DH (Curve25519) | 10 | 7745,4 | 8541,8 | 0,91 |
| HUAWEI ANA-NX9 | Y2 | DH (Curve25519) | 10 | 32546,2 | — | — |
| OUKITEL WP5 Pro | Y4 | DH (Curve25519) | 10 | 9914,1 | — | — |
| samsung SM-A015F | Y7 | DH (Curve25519) | 10 | 41829,8 | — | — |
| unknown Phh-Treble vanilla | Y9 | DH (Curve25519) | 10 | 2750,4 | — | — |
| Google Pixel 7 | Z | DH (P-256) | 10 | 27679,2 | 79333,5 | 0,35 |
| Chinoe BV6600E | Y1 | DH (P-256) | 10 | 5300,0 | 10788,0 | 0,49 |
| HUAWEI ANA-NX9 | Y2 | DH (P-256) | 10 | 14300,3 | — | — |
| OUKITEL WP5 Pro | Y4 | DH (P-256) | 10 | 31893,8 | — | — |
| samsung SM-A015F | Y7 | DH (P-256) | 10 | 4108,2 | — | — |
| unknown Phh-Treble vanilla | Y9 | DH (P-256) | 10 | 4746,1 | — | — |
| vivo V2061 | Y10 | DH (P-256) | 10 | 4207,8 | 4001,0 | 1,05 |
| Google Pixel 7 | Z | групповой | 10 | 14050,7 | 16668,9 | 0,84 |
| Chinoe BV6600E | Y1 | групповой | 10 | 17484,9 | 17651,0 | 0,99 |
| HUAWEI ANA-NX9 | Y2 | групповой | 10 | 12512,9 | — | — |
| OUKITEL WP5 Pro | Y4 | групповой | 10 | 19748,2 | — | — |
| samsung SM-A015F | Y7 | групповой | 10 | 6725,2 | — | — |
| unknown Phh-Treble vanilla | Y9 | групповой | 10 | 10878,5 | — | — |
| vivo V2061 | Y10 | групповой | 10 | 7060,3 | 11763,8 | 0,60 |

</details>

<details><summary>Полный текст сравнения</summary>

```
# FANET KE — стенд из телефонов: сравнение теории и эксперимента
Телефоны: 1 — Google Pixel 7 (узел Z, fanetke_Google_Pixel_7_20261217_1239.zip); 2 — Chinoe BV6600E (узел Y1, fanetke_Chinoe_BV6600E_20261217_1239.zip); 3 — HUAWEI ANA-NX9 (узел Y2, fanetke_HUAWEI_ANA-NX9_20261217_1239.zip); 4 — OUKITEL WP200 Pro (узел Y3, fanetke_OUKITEL_WP200_Pro_20261217_1239.zip); 5 — OUKITEL WP5 Pro (узел Y4, fanetke_OUKITEL_WP5_Pro_20261217_1239.zip); 6 — Xiaomi M2006C3LG A (узел Y5, fanetke_Xiaomi_M2006C3LG_A_20261217_1239.zip); 7 — Xiaomi M2006C3LG B (узел Y6, fanetke_Xiaomi_M2006C3LG_B_20261217_1239.zip); 8 — samsung SM-A015F (узел Y7, fanetke_samsung_SM-A015F_20261217_1239.zip); 9 — samsung SM-A605FN (узел Y8, fanetke_samsung_SM-A605FN_20261217_1239.zip); 10 — unknown Phh-Treble vanilla (узел Y9, fanetke_unknown_Phh-Treble_vanilla_20261217_1239.zip); 11 — vivo V2061 (узел Y10, fanetke_vivo_V2061_20261217_1239.zip)
Единицы — мкДж: телефоны могут быть разных моделей, энергия всего протокола сводится в джоулях;
расчёт каждого узла — модель (13) по калибровке его телефона (e_M, κ, ρ, σ).

Телефоны стенда (энергия одного выполнения у узла, мкДж; расчёт — модель (13) по калибровке этого телефона):
   телефон                          узел  протокол              n      замер          расчёт
   1. Google Pixel 7                Z     парный               10      5395,5     14647,5
   2. Chinoe BV6600E                Y1    парный               10       737,5       925,7
   3. HUAWEI ANA-NX9                Y2    парный               10       839,9       895,0
   5. OUKITEL WP5 Pro               Y4    парный               10       920,9      3446,3
   8. samsung SM-A015F              Y7    парный               10       259,1      2908,4
   10. unknown Phh-Treble vanilla   Y9    парный               10       557,4       942,4
   11. vivo V2061                   Y10   парный               10       503,4       704,6
   1. Google Pixel 7                Z     парный с обращением  10      7373,3     16479,3
   2. Chinoe BV6600E                Y1    парный с обращением  10       718,3      1019,3
   3. HUAWEI ANA-NX9                Y2    парный с обращением  10      1554,7       942,0
   5. OUKITEL WP5 Pro               Y4    парный с обращением  10       239,9      3502,1
   8. samsung SM-A015F              Y7    парный с обращением  10       980,5      2983,7
   10. unknown Phh-Treble vanilla   Y9    парный с обращением  10       561,9       985,3
   11. vivo V2061                   Y10   парный с обращением  10       260,2       740,8
   1. Google Pixel 7                Z     DH (Curve25519)      10     27840,1     64430,0
   2. Chinoe BV6600E                Y1    DH (Curve25519)      10      7745,4      7342,5
   3. HUAWEI ANA-NX9                Y2    DH (Curve25519)      10     32546,2      5137,8
   5. OUKITEL WP5 Pro               Y4    DH (Curve25519)      10      9914,1     27555,1
   8. samsung SM-A015F              Y7    DH (Curve25519)      10     41829,8     22299,2
   10. unknown Phh-Treble vanilla   Y9    DH (Curve25519)      10      2750,4      7173,5
   1. Google Pixel 7                Z     DH (P-256)           10     27679,2     75640,0
   2. Chinoe BV6600E                Y1    DH (P-256)           10      5300,0      9475,3
   3. HUAWEI ANA-NX9                Y2    DH (P-256)           10     14300,3      6316,7
   5. OUKITEL WP5 Pro               Y4    DH (P-256)           10     31893,8     31768,1
   8. samsung SM-A015F              Y7    DH (P-256)           10      4108,2     27064,4
   10. unknown Phh-Treble vanilla   Y9    DH (P-256)           10      4746,1      8702,3
   11. vivo V2061                   Y10   DH (P-256)           10      4207,8      3973,4
   1. Google Pixel 7                Z     групповой            10     14050,7     43246,9
   2. Chinoe BV6600E                Y1    групповой            10     17484,9     27227,1
   3. HUAWEI ANA-NX9                Y2    групповой            10     12512,9     24437,2
   5. OUKITEL WP5 Pro               Y4    групповой            10     19748,2     62823,3
   8. samsung SM-A015F              Y7    групповой            10      6725,2     58223,2
   10. unknown Phh-Treble vanilla   Y9    групповой            10     10878,5     23150,2
   11. vivo V2061                   Y10   групповой            10      7060,3     21168,6

# FANET KE — сравнение теории и эксперимента
type = compare
date = 2026-12-24 11:02
theory = Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + Xiaomi M2006C3LG A + Xiaomi M2006C3LG B + samsung SM-A015F + samsung SM-A605FN + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-24 11:02 (калибровки каждого телефона)
experiment = Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + Xiaomi M2006C3LG A + Xiaomi M2006C3LG B + samsung SM-A015F + samsung SM-A605FN + unknown Phh-Treble vanilla + vivo V2061, прогон 2026-12-24 11:02 (стенд из 11 телефонов)

СРАВНЕНИЕ ТЕОРИИ И ЭКСПЕРИМЕНТА (раздел 2.7 отчёта)
Модель (13): Ê = V + ρb + σN_с, весь протокол Ê_Σ = Ê_Z + n·Ê_Y. Расчёт — уточнённый: κ операций, измеренные на этом
телефоне, и расходы программы ν₀ + ν·N_с; справочно — κ по (22). Энергия ожидания не учитывается (раздел 2.4).
Нет общих настроек (протокол, узел, n, режим).
```
</details>
