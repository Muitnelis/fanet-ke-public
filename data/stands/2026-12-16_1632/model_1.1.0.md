# Стенд из 17 телефонов: сравнение модели и эксперимента, 2026-12-24 11:02

**Итоговая модель — Chinoe BV6600E (Z), ошибка замера 2,4 %, тихий узел выбран вручную: отношений протоколов в пределах ±15 % — 7 из 10** (γ_с = 1,06)

По сумме всех узлов (справочно; ошибка суммы — от шумных телефонов): отношений протоколов в пределах ±15 % — 0 из 0; «что дешевле» совпало — 0 из 0

| Сведения |  |
|---|---|
| Теория | Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-24 11:02 |
| Эксперимент | Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, 2026-12-24 11:02 (стенд из 17 телефонов) |
| Версия | 1.1.0 |

```
══════════════════════════════════════════════════════════════════
ИТОГ СТЕНДА (телефонов: 17, n = 16)
Тихий узел: Chinoe BV6600E (Z), ошибка замера 2,4 %, выбран вручную
Модель: итоговая (множитель связи γ_с = 1,06 по парному протоколу этого стенда)

Энергия одного выполнения у тихого узла, мкДж
  протокол             замер     расчёт   замер/расчёт
  парный              5342,3     5342,3           1,00
  с обращением        8014,1     8484,7           0,94
  групповой          11949,7    14800,9           0,81
  DH Curve25519     102624,0   101504,0           1,01
  DH P-256          131704,0   136734,7           0,96

Отношения протоколов: замер / расчёт, допуск 0,85–1,15
  с обращением / парный                0,94  ✓
  групповой / парный                   0,81  ✗
  DH Curve25519 / парный               1,01  ✓
  DH P-256 / парный                    0,96  ✓
  групповой / с обращением             0,85  ✓
  DH Curve25519 / с обращением         1,07  ✓
  DH P-256 / с обращением              1,02  ✓
  DH Curve25519 / групповой            1,25  ✗
  DH P-256 / групповой                 1,19  ✗
  DH P-256 / DH Curve25519             0,95  ✓

Итог: в допуске 7 из 10
══════════════════════════════════════════════════════════════════
```

## Итоговая модель: тихий узел Chinoe BV6600E (Z)

Множитель связи γ_с = 1,06 (по парному протоколу); множитель вычислений γ_в = 2,06 (парные протоколы); вычисления пары DH по частям: DH Curve25519 5684 мкДж, DH P-256 7878 мкДж; P_ож = 3,3 мВт; энергия бита — единая для приёма и отправки.

| Протокол | n | Замер | Ст. ошибка | Вычисления | Ожидание | Связь | Расчёт | Замер / расчёт |
|---|---:|---:|---|---:|---:|---:|---:|---:|
| парный | 16 | 5342,3 | ±0,4 % | 382,9 | 5,5 | 4954,0 | 5342,3 | 1,00 |
| парный с обращением | 16 | 8014,1 | ±1,3 % | 3527,6 | 3,2 | 4954,0 | 8484,7 | 0,94 |
| DH (Curve25519) | 16 | 102624,0 | ±2,5 % | 90940,8 | 1659,4 | 8903,8 | 101504,0 | 1,01 |
| DH (P-256) | 16 | 131704,0 | ±1,5 % | 126049,6 | 1644,2 | 9040,9 | 136734,7 | 0,96 |
| групповой | 16 | 11949,7 | ±4,2 % | 1951,3 | 858,6 | 11991,0 | 14800,9 | 0,81 |

| Телефон | Узел | Архив |
|---|---|---|
| Chinoe BV6600E | Z (ведущий) | fanetke_Chinoe_BV6600E_20261216_1632.zip |
| Google Pixel 7 | Y1 | fanetke_Google_Pixel_7_20261216_1632.zip |
| HUAWEI ANA-NX9 | Y2 | fanetke_HUAWEI_ANA-NX9_20261216_1632.zip |
| OUKITEL WP200 Pro | Y3 | fanetke_OUKITEL_WP200_Pro_20261216_1632.zip |
| OUKITEL WP5 Pro | Y4 | fanetke_OUKITEL_WP5_Pro_20261216_1632.zip |
| OnePlus CPH2747 | Y5 | fanetke_OnePlus_CPH2747_20261216_1632.zip |
| TECNO TECNO CL6 | Y6 | fanetke_TECNO_TECNO_CL6_20261216_1632.zip |
| Xiaomi 2201123G | Y7 | fanetke_Xiaomi_2201123G_20261216_1632.zip |
| Xiaomi 2207117BPG | Y8 | fanetke_Xiaomi_2207117BPG_20261216_1632.zip |
| Xiaomi 25100RA69G | Y9 | fanetke_Xiaomi_25100RA69G_20261216_1632.zip |
| Xiaomi 2510DRA23G | Y10 | fanetke_Xiaomi_2510DRA23G_20261216_1632.zip |
| asus ASUS AI2202 | Y11 | fanetke_asus_ASUS_AI2202_20261216_1632.zip |
| samsung SM-A015F | Y12 | fanetke_samsung_SM-A015F_20261216_1632.zip |
| samsung SM-A605FN | Y13 | fanetke_samsung_SM-A605FN_20261216_1632.zip |
| samsung SM-S928B | Y14 | fanetke_samsung_SM-S928B_20261216_1632.zip |
| unknown Phh-Treble vanilla | Y15 | fanetke_unknown_Phh-Treble_vanilla_20261216_1632.zip |
| vivo V2061 | Y16 | fanetke_vivo_V2061_20261216_1632.zip |

<details><summary>Энергия у каждого узла (замер и расчёт итоговой модели по своему c, мкДж)</summary>

| Телефон | Узел | Протокол | n | Замер | Расчёт | Замер / расчёт |
|---|---|---|---:|---:|---:|---:|
| Chinoe BV6600E | Z | парный | 16 | 5342,3 | 5342,3 | 1,00 |
| Google Pixel 7 | Y1 | парный | 16 | 1960,1 | 1960,1 | 1,00 |
| HUAWEI ANA-NX9 | Y2 | парный | 16 | 1016,5 | — | — |
| OUKITEL WP5 Pro | Y4 | парный | 16 | 1388,6 | — | — |
| samsung SM-A015F | Y12 | парный | 16 | 902,4 | — | — |
| unknown Phh-Treble vanilla | Y15 | парный | 16 | 441,7 | — | — |
| vivo V2061 | Y16 | парный | 16 | 693,4 | 693,4 | 1,00 |
| Chinoe BV6600E | Z | парный с обращением | 16 | 8014,1 | 8484,7 | 0,94 |
| Google Pixel 7 | Y1 | парный с обращением | 16 | 1511,7 | 2074,9 | 0,73 |
| HUAWEI ANA-NX9 | Y2 | парный с обращением | 16 | 1031,9 | — | — |
| OUKITEL WP5 Pro | Y4 | парный с обращением | 16 | 1332,3 | — | — |
| samsung SM-A015F | Y12 | парный с обращением | 16 | 1823,2 | — | — |
| unknown Phh-Treble vanilla | Y15 | парный с обращением | 16 | 500,0 | — | — |
| vivo V2061 | Y16 | парный с обращением | 16 | 789,5 | 732,6 | 1,08 |
| Chinoe BV6600E | Z | DH (Curve25519) | 16 | 102624,0 | 101504,0 | 1,01 |
| Google Pixel 7 | Y1 | DH (Curve25519) | 16 | 9810,1 | 18408,3 | 0,53 |
| HUAWEI ANA-NX9 | Y2 | DH (Curve25519) | 16 | 15962,1 | — | — |
| samsung SM-A015F | Y12 | DH (Curve25519) | 16 | 28316,2 | — | — |
| unknown Phh-Treble vanilla | Y15 | DH (Curve25519) | 16 | 299,8 | — | — |
| vivo V2061 | Y16 | DH (Curve25519) | 16 | 3309,3 | 3728,4 | 0,89 |
| Chinoe BV6600E | Z | DH (P-256) | 16 | 131704,0 | 136734,7 | 0,96 |
| Google Pixel 7 | Y1 | DH (P-256) | 16 | 3501,6 | 20357,3 | 0,17 |
| HUAWEI ANA-NX9 | Y2 | DH (P-256) | 16 | 12502,5 | — | — |
| samsung SM-A015F | Y12 | DH (P-256) | 16 | 52587,6 | — | — |
| unknown Phh-Treble vanilla | Y15 | DH (P-256) | 16 | 6784,8 | — | — |
| vivo V2061 | Y16 | DH (P-256) | 16 | 1412,4 | 4232,5 | 0,33 |
| Chinoe BV6600E | Z | групповой | 16 | 11949,7 | 14800,9 | 0,81 |
| Google Pixel 7 | Y1 | групповой | 16 | 22760,5 | 49972,3 | 0,46 |
| HUAWEI ANA-NX9 | Y2 | групповой | 16 | 21535,3 | — | — |
| OUKITEL WP5 Pro | Y4 | групповой | 16 | 21554,7 | — | — |
| samsung SM-A015F | Y12 | групповой | 16 | 28294,3 | — | — |
| unknown Phh-Treble vanilla | Y15 | групповой | 16 | 23993,8 | — | — |
| vivo V2061 | Y16 | групповой | 16 | 16016,9 | 26103,9 | 0,61 |

</details>

<details><summary>Полный текст сравнения</summary>

```
# FANET KE — стенд из телефонов: сравнение теории и эксперимента
Телефоны: 1 — Chinoe BV6600E (узел Z, fanetke_Chinoe_BV6600E_20261216_1632.zip); 2 — Google Pixel 7 (узел Y1, fanetke_Google_Pixel_7_20261216_1632.zip); 3 — HUAWEI ANA-NX9 (узел Y2, fanetke_HUAWEI_ANA-NX9_20261216_1632.zip); 4 — OUKITEL WP200 Pro (узел Y3, fanetke_OUKITEL_WP200_Pro_20261216_1632.zip); 5 — OUKITEL WP5 Pro (узел Y4, fanetke_OUKITEL_WP5_Pro_20261216_1632.zip); 6 — OnePlus CPH2747 (узел Y5, fanetke_OnePlus_CPH2747_20261216_1632.zip); 7 — TECNO TECNO CL6 (узел Y6, fanetke_TECNO_TECNO_CL6_20261216_1632.zip); 8 — Xiaomi 2201123G (узел Y7, fanetke_Xiaomi_2201123G_20261216_1632.zip); 9 — Xiaomi 2207117BPG (узел Y8, fanetke_Xiaomi_2207117BPG_20261216_1632.zip); 10 — Xiaomi 25100RA69G (узел Y9, fanetke_Xiaomi_25100RA69G_20261216_1632.zip); 11 — Xiaomi 2510DRA23G (узел Y10, fanetke_Xiaomi_2510DRA23G_20261216_1632.zip); 12 — asus ASUS AI2202 (узел Y11, fanetke_asus_ASUS_AI2202_20261216_1632.zip); 13 — samsung SM-A015F (узел Y12, fanetke_samsung_SM-A015F_20261216_1632.zip); 14 — samsung SM-A605FN (узел Y13, fanetke_samsung_SM-A605FN_20261216_1632.zip); 15 — samsung SM-S928B (узел Y14, fanetke_samsung_SM-S928B_20261216_1632.zip); 16 — unknown Phh-Treble vanilla (узел Y15, fanetke_unknown_Phh-Treble_vanilla_20261216_1632.zip); 17 — vivo V2061 (узел Y16, fanetke_vivo_V2061_20261216_1632.zip)
Единицы — мкДж: телефоны могут быть разных моделей, энергия всего протокола сводится в джоулях;
расчёт каждого узла — модель (13) по калибровке его телефона (e_M, κ, ρ, σ).

Телефоны стенда (энергия одного выполнения у узла, мкДж; расчёт — модель (13) по калибровке этого телефона):
   телефон                          узел  протокол              n      замер          расчёт
   1. Chinoe BV6600E                Z     парный               16      5342,3     11233,3
   2. Google Pixel 7                Y1    парный               16      1960,1      2921,9
   3. HUAWEI ANA-NX9                Y2    парный               16      1016,5       974,0
   5. OUKITEL WP5 Pro               Y4    парный               16      1388,6      4422,1
   13. samsung SM-A015F             Y12   парный               16       902,4      3620,1
   16. unknown Phh-Treble vanilla   Y15   парный               16       441,7      1120,3
   17. vivo V2061                   Y16   парный               16       693,4       726,3
   1. Chinoe BV6600E                Z     парный с обращением  16      8014,1     12137,9
   2. Google Pixel 7                Y1    парный с обращением  16      1511,7      2997,8
   3. HUAWEI ANA-NX9                Y2    парный с обращением  16      1031,9      1020,9
   5. OUKITEL WP5 Pro               Y4    парный с обращением  16      1332,3      4478,0
   13. samsung SM-A015F             Y12   парный с обращением  16      1823,2      3695,4
   16. unknown Phh-Treble vanilla   Y15   парный с обращением  16       500,0      1163,2
   17. vivo V2061                   Y16   парный с обращением  16       789,5       762,6
   1. Chinoe BV6600E                Z     DH (Curve25519)      16    102624,0     96738,8
   2. Google Pixel 7                Y1    DH (Curve25519)      16      9810,1     15835,5
   3. HUAWEI ANA-NX9                Y2    DH (Curve25519)      16     15962,1      5557,2
   13. samsung SM-A015F             Y12   DH (Curve25519)      16     28316,2     26051,1
   16. unknown Phh-Treble vanilla   Y15   DH (Curve25519)      16       299,8      8114,4
   17. vivo V2061                   Y16   DH (Curve25519)      16      3309,3      3319,3
   1. Chinoe BV6600E                Z     DH (P-256)           16    131704,0    128230,3
   2. Google Pixel 7                Y1    DH (P-256)           16      3501,6     18322,0
   3. HUAWEI ANA-NX9                Y2    DH (P-256)           16     12502,5      6811,3
   13. samsung SM-A015F             Y12   DH (P-256)           16     52587,6     31515,4
   16. unknown Phh-Treble vanilla   Y15   DH (P-256)           16      6784,8      9814,1
   17. vivo V2061                   Y16   DH (P-256)           16      1412,4      4109,5
   1. Chinoe BV6600E                Z     групповой            16     11949,7     32905,9
   2. Google Pixel 7                Y1    групповой            16     22760,5     91600,4
   3. HUAWEI ANA-NX9                Y2    групповой            16     21535,3     43450,9
   5. OUKITEL WP5 Pro               Y4    групповой            16     21554,7    126492,8
   13. samsung SM-A015F             Y12   групповой            16     28294,3    113618,5
   16. unknown Phh-Treble vanilla   Y15   групповой            16     23993,8     45630,3
   17. vivo V2061                   Y16   групповой            16     16016,9     36738,9

# FANET KE — сравнение теории и эксперимента
type = compare
date = 2026-12-24 11:02
theory = Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-24 11:02 (калибровки каждого телефона)
experiment = Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, прогон 2026-12-24 11:02 (стенд из 17 телефонов)

СРАВНЕНИЕ ТЕОРИИ И ЭКСПЕРИМЕНТА (раздел 2.7 отчёта)
Модель (13): Ê = V + ρb + σN_с, весь протокол Ê_Σ = Ê_Z + n·Ê_Y. Расчёт — уточнённый: κ операций, измеренные на этом
телефоне, и расходы программы ν₀ + ν·N_с; справочно — κ по (22). Энергия ожидания не учитывается (раздел 2.4).
Нет общих настроек (протокол, узел, n, режим).
```
</details>
