# Стенд из 17 телефонов: сравнение модели и эксперимента, 2026-12-24 11:02

**Итоговая модель — Chinoe BV6600E (Y1), ошибка замера 8,0 %, тихий узел выбран вручную: отношений протоколов в пределах ±15 % — 8 из 10** (γ_с = 1,39)

Ошибка замера тихого узла больше 5,5 %: стенд неточный, сравнение ненадёжно.

По сумме всех узлов (справочно; ошибка суммы — от шумных телефонов): отношений протоколов в пределах ±15 % — 0 из 0; «что дешевле» совпало — 0 из 0

| Сведения |  |
|---|---|
| Теория | Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-24 11:02 |
| Эксперимент | Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, 2026-12-24 11:02 (стенд из 17 телефонов) |
| Версия | 1.1.0 |

```
══════════════════════════════════════════════════════════════════
ИТОГ СТЕНДА (телефонов: 17, n = 16)
Тихий узел: Chinoe BV6600E (Y1), ошибка замера 8,0 %, выбран вручную
Модель: итоговая (множитель связи γ_с = 1,39 по парному протоколу этого стенда)

Энергия одного выполнения у тихого узла, мкДж
  протокол             замер     расчёт   замер/расчёт
  парный               849,0      849,0           1,00
  с обращением         860,5      948,6           0,91
  групповой          34870,1    36930,5           0,94
  DH Curve25519       8707,8     8957,6           0,97
  DH P-256            9189,0    11339,2           0,81

Отношения протоколов: замер / расчёт, допуск 0,85–1,15
  с обращением / парный                0,91  ✓
  групповой / парный                   0,94  ✓
  DH Curve25519 / парный               0,97  ✓
  DH P-256 / парный                    0,81  ✗
  групповой / с обращением             1,04  ✓
  DH Curve25519 / с обращением         1,07  ✓
  DH P-256 / с обращением              0,89  ✓
  DH Curve25519 / групповой            1,03  ✓
  DH P-256 / групповой                 0,86  ✓
  DH P-256 / DH Curve25519             0,83  ✗

Итог: в допуске 8 из 10
══════════════════════════════════════════════════════════════════
```

## Итоговая модель: тихий узел Chinoe BV6600E (Y1)

Множитель связи γ_с = 1,39 (по парному протоколу); множитель вычислений γ_в = 1,00; вычисления пары DH по частям: DH Curve25519 5684 мкДж, DH P-256 7878 мкДж; P_ож = 3,3 мВт; энергия бита — единая для приёма и отправки.

| Протокол | n | Замер | Ст. ошибка | Вычисления | Ожидание | Связь | Расчёт | Замер / расчёт |
|---|---:|---:|---|---:|---:|---:|---:|---:|
| парный | 16 | 849,0 | ±1,5 % | 12,6 | 96,7 | 739,7 | 849,0 | 1,00 |
| парный с обращением | 16 | 860,5 | ±5,2 % | 108,0 | 100,9 | 739,7 | 948,6 | 0,91 |
| DH (Curve25519) | 16 | 8707,8 | ±10,0 % | 5683,8 | 2525,7 | 748,1 | 8957,6 | 0,97 |
| DH (P-256) | 16 | 9189,0 | ±12,2 % | 7878,1 | 2701,8 | 759,2 | 11339,2 | 0,81 |
| групповой | 16 | 34870,1 | ±6,5 % | 5541,7 | 2610,0 | 28778,8 | 36930,5 | 0,94 |

| Телефон | Узел | Архив |
|---|---|---|
| Google Pixel 7 | Z (ведущий) | fanetke_Google_Pixel_7_20261216_1540.zip |
| Chinoe BV6600E | Y1 | fanetke_Chinoe_BV6600E_20261216_1540.zip |
| HUAWEI ANA-NX9 | Y2 | fanetke_HUAWEI_ANA-NX9_20261216_1540.zip |
| OUKITEL WP200 Pro | Y3 | fanetke_OUKITEL_WP200_Pro_20261216_1540.zip |
| OUKITEL WP5 Pro | Y4 | fanetke_OUKITEL_WP5_Pro_20261216_1540.zip |
| OnePlus CPH2747 | Y5 | fanetke_OnePlus_CPH2747_20261216_1540.zip |
| TECNO TECNO CL6 | Y6 | fanetke_TECNO_TECNO_CL6_20261216_1540.zip |
| Xiaomi 2201123G | Y7 | fanetke_Xiaomi_2201123G_20261216_1540.zip |
| Xiaomi 2207117BPG | Y8 | fanetke_Xiaomi_2207117BPG_20261216_1540.zip |
| Xiaomi 25100RA69G | Y9 | fanetke_Xiaomi_25100RA69G_20261216_1540.zip |
| Xiaomi 2510DRA23G | Y10 | fanetke_Xiaomi_2510DRA23G_20261216_1540.zip |
| asus ASUS AI2202 | Y11 | fanetke_asus_ASUS_AI2202_20261216_1540.zip |
| samsung SM-A015F | Y12 | fanetke_samsung_SM-A015F_20261216_1540.zip |
| samsung SM-A605FN | Y13 | fanetke_samsung_SM-A605FN_20261216_1540.zip |
| samsung SM-S928B | Y14 | fanetke_samsung_SM-S928B_20261216_1540.zip |
| unknown Phh-Treble vanilla | Y15 | fanetke_unknown_Phh-Treble_vanilla_20261216_1540.zip |
| vivo V2061 | Y16 | fanetke_vivo_V2061_20261216_1540.zip |

<details><summary>Энергия у каждого узла (замер и расчёт итоговой модели по своему c, мкДж)</summary>

| Телефон | Узел | Протокол | n | Замер | Расчёт | Замер / расчёт |
|---|---|---|---:|---:|---:|---:|
| Google Pixel 7 | Z | парный | 16 | 7866,5 | 7866,5 | 1,00 |
| Chinoe BV6600E | Y1 | парный | 16 | 849,0 | 849,0 | 1,00 |
| HUAWEI ANA-NX9 | Y2 | парный | 16 | 1153,4 | — | — |
| OUKITEL WP5 Pro | Y4 | парный | 16 | 555,6 | — | — |
| samsung SM-A015F | Y12 | парный | 16 | 2462,8 | — | — |
| unknown Phh-Treble vanilla | Y15 | парный | 16 | 762,1 | — | — |
| vivo V2061 | Y16 | парный | 16 | 640,9 | 640,9 | 1,00 |
| Google Pixel 7 | Z | парный с обращением | 16 | 9428,9 | 10539,6 | 0,89 |
| Chinoe BV6600E | Y1 | парный с обращением | 16 | 860,5 | 948,6 | 0,91 |
| HUAWEI ANA-NX9 | Y2 | парный с обращением | 16 | 1131,6 | — | — |
| OUKITEL WP5 Pro | Y4 | парный с обращением | 16 | 738,4 | — | — |
| samsung SM-A015F | Y12 | парный с обращением | 16 | 3309,8 | — | — |
| unknown Phh-Treble vanilla | Y15 | парный с обращением | 16 | 666,5 | — | — |
| vivo V2061 | Y16 | парный с обращением | 16 | 779,5 | 679,1 | 1,15 |
| Google Pixel 7 | Z | DH (Curve25519) | 16 | 42243,2 | 107724,0 | 0,39 |
| Chinoe BV6600E | Y1 | DH (Curve25519) | 16 | 8707,8 | 8957,6 | 0,97 |
| HUAWEI ANA-NX9 | Y2 | DH (Curve25519) | 16 | 7571,0 | — | — |
| samsung SM-A015F | Y12 | DH (Curve25519) | 16 | 19993,5 | — | — |
| unknown Phh-Treble vanilla | Y15 | DH (Curve25519) | 16 | 3302,0 | — | — |
| vivo V2061 | Y16 | DH (Curve25519) | 16 | 7283,5 | 3796,9 | 1,92 |
| Google Pixel 7 | Z | DH (P-256) | 16 | 53336,6 | 121681,2 | 0,44 |
| Chinoe BV6600E | Y1 | DH (P-256) | 16 | 9189,0 | 11339,2 | 0,81 |
| HUAWEI ANA-NX9 | Y2 | DH (P-256) | 16 | 6149,4 | — | — |
| samsung SM-A015F | Y12 | DH (P-256) | 16 | 41647,7 | — | — |
| unknown Phh-Treble vanilla | Y15 | DH (P-256) | 16 | 1645,1 | — | — |
| vivo V2061 | Y16 | DH (P-256) | 16 | 5903,8 | 4290,2 | 1,38 |
| Google Pixel 7 | Z | групповой | 16 | 48085,7 | 36286,9 | 1,33 |
| Chinoe BV6600E | Y1 | групповой | 16 | 34870,1 | 36930,5 | 0,94 |
| HUAWEI ANA-NX9 | Y2 | групповой | 16 | 37587,0 | — | — |
| OUKITEL WP5 Pro | Y4 | групповой | 16 | 95342,4 | — | — |
| samsung SM-A015F | Y12 | групповой | 16 | 82505,7 | — | — |
| unknown Phh-Treble vanilla | Y15 | групповой | 16 | 19752,8 | — | — |
| vivo V2061 | Y16 | групповой | 16 | 27294,0 | 26446,9 | 1,03 |

</details>

<details><summary>Полный текст сравнения</summary>

```
# FANET KE — стенд из телефонов: сравнение теории и эксперимента
Телефоны: 1 — Google Pixel 7 (узел Z, fanetke_Google_Pixel_7_20261216_1540.zip); 2 — Chinoe BV6600E (узел Y1, fanetke_Chinoe_BV6600E_20261216_1540.zip); 3 — HUAWEI ANA-NX9 (узел Y2, fanetke_HUAWEI_ANA-NX9_20261216_1540.zip); 4 — OUKITEL WP200 Pro (узел Y3, fanetke_OUKITEL_WP200_Pro_20261216_1540.zip); 5 — OUKITEL WP5 Pro (узел Y4, fanetke_OUKITEL_WP5_Pro_20261216_1540.zip); 6 — OnePlus CPH2747 (узел Y5, fanetke_OnePlus_CPH2747_20261216_1540.zip); 7 — TECNO TECNO CL6 (узел Y6, fanetke_TECNO_TECNO_CL6_20261216_1540.zip); 8 — Xiaomi 2201123G (узел Y7, fanetke_Xiaomi_2201123G_20261216_1540.zip); 9 — Xiaomi 2207117BPG (узел Y8, fanetke_Xiaomi_2207117BPG_20261216_1540.zip); 10 — Xiaomi 25100RA69G (узел Y9, fanetke_Xiaomi_25100RA69G_20261216_1540.zip); 11 — Xiaomi 2510DRA23G (узел Y10, fanetke_Xiaomi_2510DRA23G_20261216_1540.zip); 12 — asus ASUS AI2202 (узел Y11, fanetke_asus_ASUS_AI2202_20261216_1540.zip); 13 — samsung SM-A015F (узел Y12, fanetke_samsung_SM-A015F_20261216_1540.zip); 14 — samsung SM-A605FN (узел Y13, fanetke_samsung_SM-A605FN_20261216_1540.zip); 15 — samsung SM-S928B (узел Y14, fanetke_samsung_SM-S928B_20261216_1540.zip); 16 — unknown Phh-Treble vanilla (узел Y15, fanetke_unknown_Phh-Treble_vanilla_20261216_1540.zip); 17 — vivo V2061 (узел Y16, fanetke_vivo_V2061_20261216_1540.zip)
Единицы — мкДж: телефоны могут быть разных моделей, энергия всего протокола сводится в джоулях;
расчёт каждого узла — модель (13) по калибровке его телефона (e_M, κ, ρ, σ).

Телефоны стенда (энергия одного выполнения у узла, мкДж; расчёт — модель (13) по калибровке этого телефона):
   телефон                          узел  протокол              n      замер          расчёт
   1. Google Pixel 7                Z     парный               16      7866,5     19203,2
   2. Chinoe BV6600E                Y1    парный               16       849,0      1044,5
   3. HUAWEI ANA-NX9                Y2    парный               16      1153,4      1049,9
   5. OUKITEL WP5 Pro               Y4    парный               16       555,6      5360,5
   13. samsung SM-A015F             Y12   парный               16      2462,8      4304,4
   16. unknown Phh-Treble vanilla   Y15   парный               16       762,1      1291,4
   17. vivo V2061                   Y16   парный               16       640,9       747,3
   1. Google Pixel 7                Z     парный с обращением  16      9428,9     24173,7
   2. Chinoe BV6600E                Y1    парный с обращением  16       860,5      1139,2
   3. HUAWEI ANA-NX9                Y2    парный с обращением  16      1131,6      1096,9
   5. OUKITEL WP5 Pro               Y4    парный с обращением  16       738,4      5416,3
   13. samsung SM-A015F             Y12   парный с обращением  16      3309,8      4379,7
   16. unknown Phh-Treble vanilla   Y15   парный с обращением  16       666,5      1334,3
   17. vivo V2061                   Y16   парный с обращением  16       779,5       783,5
   1. Google Pixel 7                Z     DH (Curve25519)      16     42243,2    102763,7
   2. Chinoe BV6600E                Y1    DH (Curve25519)      16      8707,8      8225,2
   3. HUAWEI ANA-NX9                Y2    DH (Curve25519)      16      7571,0      6224,4
   13. samsung SM-A015F             Y12   DH (Curve25519)      16     19993,5     32080,2
   16. unknown Phh-Treble vanilla   Y15   DH (Curve25519)      16      3302,0      9617,1
   17. vivo V2061                   Y16   DH (Curve25519)      16      7283,5      3503,3
   1. Google Pixel 7                Z     DH (P-256)           16     53336,6    120666,6
   2. Chinoe BV6600E                Y1    DH (P-256)           16      9189,0     10490,7
   3. HUAWEI ANA-NX9                Y2    DH (P-256)           16      6149,4      7551,0
   13. samsung SM-A015F             Y12   DH (P-256)           16     41647,7     38176,5
   16. unknown Phh-Treble vanilla   Y15   DH (P-256)           16      1645,1     11478,9
   17. vivo V2061                   Y16   DH (P-256)           16      5903,8      4313,5
   1. Google Pixel 7                Z     групповой            16     48085,7     94208,2
   2. Chinoe BV6600E                Y1    групповой            16     34870,1     50958,3
   3. HUAWEI ANA-NX9                Y2    групповой            16     37587,0     45331,6
   5. OUKITEL WP5 Pro               Y4    групповой            16     95342,4    149730,7
   13. samsung SM-A015F             Y12   групповой            16     82505,7    130566,0
   16. unknown Phh-Treble vanilla   Y15   групповой            16     19752,8     49867,2
   17. vivo V2061                   Y16   групповой            16     27294,0     37257,7

# FANET KE — сравнение теории и эксперимента
type = compare
date = 2026-12-24 11:02
theory = Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-24 11:02 (калибровки каждого телефона)
experiment = Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, прогон 2026-12-24 11:02 (стенд из 17 телефонов)

СРАВНЕНИЕ ТЕОРИИ И ЭКСПЕРИМЕНТА (раздел 2.7 отчёта)
Модель (13): Ê = V + ρb + σN_с, весь протокол Ê_Σ = Ê_Z + n·Ê_Y. Расчёт — уточнённый: κ операций, измеренные на этом
телефоне, и расходы программы ν₀ + ν·N_с; справочно — κ по (22). Энергия ожидания не учитывается (раздел 2.4).
Нет общих настроек (протокол, узел, n, режим).
```
</details>
