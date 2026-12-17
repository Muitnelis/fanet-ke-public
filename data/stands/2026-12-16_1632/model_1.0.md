# Стенд из 17 телефонов: сравнение модели и эксперимента, 2026-12-17 13:11

**Итоговая модель — Chinoe BV6600E (Z), ошибка замера 2,4 %, тихий узел выбран вручную: отношений протоколов в пределах ±15 % — 10 из 10** (c = 1,07)

По сумме всех узлов (справочно; ошибка суммы — от шумных телефонов): отношений протоколов в пределах ±15 % — 0 из 0; «что дешевле» совпало — 0 из 0

| Сведения |  |
|---|---|
| Теория | Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-17 13:11 |
| Эксперимент | Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, 2026-12-17 13:11 (стенд из 17 телефонов) |
| Версия | 1.0 |

```
══════════════════════════════════════════════════════════════════
ИТОГ СТЕНДА (телефонов: 17, n = 16)
Тихий узел: Chinoe BV6600E (Z), ошибка замера 2,4 %, выбран вручную
Модель: итоговая (уровень связи c = 1,07 по парному протоколу этого стенда)

Энергия одного выполнения у тихого узла, мкДж
  протокол             замер     расчёт   замер/расчёт
  парный              5342,3     5342,3           1,00
  с обращением        8014,1     8484,7           0,94
  групповой          11949,7    12752,2           0,94
  DH Curve25519     102624,0   101594,2           1,01
  DH P-256          131704,0   136674,9           0,96

Отношения протоколов: замер / расчёт, допуск 0,85–1,15
  Протоколы одного класса:
    с обращением / парный              связь      0,94  да
    групповой / парный                 связь      0,94  да
    групповой / с обращением           связь      0,99  да
    DH P-256 / DH Curve25519           вычисл.    0,95  да
  Протоколы разных классов:
    DH Curve25519 / парный                        1,01  да
    DH P-256 / парный                             0,96  да
    DH Curve25519 / с обращением                  1,07  да
    DH P-256 / с обращением                       1,02  да
    DH Curve25519 / групповой                     1,08  да
    DH P-256 / групповой                          1,03  да

Итог: в допуске 10 из 10 (одного класса — 4 из 4, разных классов — 6 из 6)
══════════════════════════════════════════════════════════════════
```

## Итоговая модель: тихий узел Chinoe BV6600E (Z)

Уровень связи c = 1,07 (по парному протоколу); k_кп = 2,06; k_DH: DH Curve25519 1,09, DH P-256 1,10; P_ож = 3,3 мВт; цена бита: приём 4,3, отправка 24,3 нДж/бит.

| Протокол | n | Замер | Ст. ошибка | Вычисления | Ожидание | Связь | Расчёт | Замер / расчёт |
|---|---:|---:|---|---:|---:|---:|---:|---:|
| парный | 16 | 5342,3 | ±0,4 % | 382,9 | 5,5 | 4954,0 | 5342,3 | 1,00 |
| парный с обращением | 16 | 8014,1 | ±1,3 % | 3527,6 | 3,2 | 4954,0 | 8484,7 | 0,94 |
| DH (Curve25519) | 16 | 102624,0 | ±2,5 % | 90924,2 | 1659,4 | 9010,7 | 101594,2 | 1,01 |
| DH (P-256) | 16 | 131704,0 | ±1,5 % | 126032,8 | 1644,2 | 8997,9 | 136674,9 | 0,96 |
| групповой | 16 | 11949,7 | ±4,2 % | 3109,7 | 858,6 | 8783,9 | 12752,2 | 0,94 |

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
| Chinoe BV6600E | Z | DH (Curve25519) | 16 | 102624,0 | 101594,2 | 1,01 |
| Google Pixel 7 | Y1 | DH (Curve25519) | 16 | 9810,1 | 18397,2 | 0,53 |
| HUAWEI ANA-NX9 | Y2 | DH (Curve25519) | 16 | 15962,1 | — | — |
| samsung SM-A015F | Y12 | DH (Curve25519) | 16 | 28316,2 | — | — |
| unknown Phh-Treble vanilla | Y15 | DH (Curve25519) | 16 | 299,8 | — | — |
| vivo V2061 | Y16 | DH (Curve25519) | 16 | 3309,3 | 3719,6 | 0,89 |
| Chinoe BV6600E | Z | DH (P-256) | 16 | 131704,0 | 136674,9 | 0,96 |
| Google Pixel 7 | Y1 | DH (P-256) | 16 | 3501,6 | 20331,2 | 0,17 |
| HUAWEI ANA-NX9 | Y2 | DH (P-256) | 16 | 12502,5 | — | — |
| samsung SM-A015F | Y12 | DH (P-256) | 16 | 52587,6 | — | — |
| unknown Phh-Treble vanilla | Y15 | DH (P-256) | 16 | 6784,8 | — | — |
| vivo V2061 | Y16 | DH (P-256) | 16 | 1412,4 | 4212,0 | 0,34 |
| Chinoe BV6600E | Z | групповой | 16 | 11949,7 | 12752,2 | 0,94 |
| Google Pixel 7 | Y1 | групповой | 16 | 22760,5 | 43215,6 | 0,53 |
| HUAWEI ANA-NX9 | Y2 | групповой | 16 | 21535,3 | — | — |
| OUKITEL WP5 Pro | Y4 | групповой | 16 | 21554,7 | — | — |
| samsung SM-A015F | Y12 | групповой | 16 | 28294,3 | — | — |
| unknown Phh-Treble vanilla | Y15 | групповой | 16 | 23993,8 | — | — |
| vivo V2061 | Y16 | групповой | 16 | 16016,9 | 20948,7 | 0,76 |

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
   1. Chinoe BV6600E                Z     DH (Curve25519)      16    102624,0     96738,1
   2. Google Pixel 7                Y1    DH (Curve25519)      16      9810,1     15834,6
   3. HUAWEI ANA-NX9                Y2    DH (Curve25519)      16     15962,1      5556,5
   13. samsung SM-A015F             Y12   DH (Curve25519)      16     28316,2     26067,1
   16. unknown Phh-Treble vanilla   Y15   DH (Curve25519)      16       299,8      8114,8
   17. vivo V2061                   Y16   DH (Curve25519)      16      3309,3      3319,1
   1. Chinoe BV6600E                Z     DH (P-256)           16    131704,0    128228,8
   2. Google Pixel 7                Y1    DH (P-256)           16      3501,6     18321,9
   3. HUAWEI ANA-NX9                Y2    DH (P-256)           16     12502,5      6809,6
   13. samsung SM-A015F             Y12   DH (P-256)           16     52587,6     31511,5
   16. unknown Phh-Treble vanilla   Y15   DH (P-256)           16      6784,8      9815,9
   17. vivo V2061                   Y16   DH (P-256)           16      1412,4      4109,8
   1. Chinoe BV6600E                Z     групповой            16     11949,7     32905,9
   2. Google Pixel 7                Y1    групповой            16     22760,5     91600,4
   3. HUAWEI ANA-NX9                Y2    групповой            16     21535,3     43450,9
   5. OUKITEL WP5 Pro               Y4    групповой            16     21554,7    126492,8
   13. samsung SM-A015F             Y12   групповой            16     28294,3    113618,5
   16. unknown Phh-Treble vanilla   Y15   групповой            16     23993,8     45630,3
   17. vivo V2061                   Y16   групповой            16     16016,9     36738,9

# FANET KE — сравнение теории и эксперимента
type = compare
date = 2026-12-17 13:11
theory = Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-17 13:11 (калибровки каждого телефона)
experiment = Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, прогон 2026-12-17 13:11 (стенд из 17 телефонов)

СРАВНЕНИЕ ТЕОРИИ И ЭКСПЕРИМЕНТА (раздел 2.7 отчёта)
Модель (13): Ê = V + ρb + σN_с, весь протокол Ê_Σ = Ê_Z + n·Ê_Y. Расчёт — уточнённый: κ операций, измеренные на этом
телефоне, и расходы программы ν₀ + ν·N_с; справочно — κ по (22). Энергия ожидания не учитывается (раздел 2.4).
Нет общих настроек (протокол, узел, n, режим).
```
</details>
