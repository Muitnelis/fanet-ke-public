# Стенд из 17 телефонов: сравнение модели и эксперимента, 2026-12-17 13:11

**Итоговая модель — Chinoe BV6600E (Z), ошибка замера 9,5 %, тихий узел выбран вручную: отношений протоколов в пределах ±15 % — 6 из 10** (c = 1,21)

Ошибка замера тихого узла больше 5,5 %: стенд неточный, сравнение ненадёжно.

По сумме всех узлов (справочно; ошибка суммы — от шумных телефонов): отношений протоколов в пределах ±15 % — 0 из 0; «что дешевле» совпало — 0 из 0

| Сведения |  |
|---|---|
| Теория | Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-17 13:11 |
| Эксперимент | Chinoe BV6600E + Google Pixel 7 + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, 2026-12-17 13:11 (стенд из 17 телефонов) |
| Версия | 1.0 |

```
══════════════════════════════════════════════════════════════════
ИТОГ СТЕНДА (телефонов: 17, n = 16)
Тихий узел: Chinoe BV6600E (Z), ошибка замера 9,5 %, выбран вручную
Модель: итоговая (уровень связи c = 1,21 по парному протоколу этого стенда)

Энергия одного выполнения у тихого узла, мкДж
  протокол             замер     расчёт   замер/расчёт
  парный              5994,5     5994,5           1,00
  с обращением        8431,8     9136,7           0,92
  групповой          10224,7    17157,8           0,60
  DH Curve25519     105281,0   102836,3           1,02
  DH P-256          143159,0   137909,8           1,04

Отношения протоколов: замер / расчёт, допуск 0,85–1,15
  Протоколы одного класса:
    с обращением / парный              связь      0,92  да
    групповой / парный                 связь      0,60  нет
    групповой / с обращением           связь      0,65  нет
    DH P-256 / DH Curve25519           вычисл.    1,01  да
  Протоколы разных классов:
    DH Curve25519 / парный                        1,02  да
    DH P-256 / парный                             1,04  да
    DH Curve25519 / с обращением                  1,11  да
    DH P-256 / с обращением                       1,12  да
    DH Curve25519 / групповой                     1,72  нет
    DH P-256 / групповой                          1,74  нет

Итог: в допуске 6 из 10 (одного класса — 2 из 4, разных классов — 4 из 6)
══════════════════════════════════════════════════════════════════
```

## Итоговая модель: тихий узел Chinoe BV6600E (Z)

Уровень связи c = 1,21 (по парному протоколу); k_кп = 2,06; k_DH: DH Curve25519 1,09, DH P-256 1,10; P_ож = 3,3 мВт; цена бита: приём 4,3, отправка 24,3 нДж/бит.

| Протокол | n | Замер | Ст. ошибка | Вычисления | Ожидание | Связь | Расчёт | Замер / расчёт |
|---|---:|---:|---|---:|---:|---:|---:|---:|
| парный | 16 | 5994,5 | ±0,9 % | 382,9 | 21,2 | 5590,5 | 5994,5 | 1,00 |
| парный с обращением | 16 | 8431,8 | ±3,3 % | 3527,6 | 18,7 | 5590,5 | 9136,7 | 0,92 |
| DH (Curve25519) | 16 | 105281,0 | ±1,0 % | 90924,2 | 1743,9 | 10168,3 | 102836,3 | 1,02 |
| DH (P-256) | 16 | 143159,0 | ±2,0 % | 126032,8 | 1723,0 | 10154,0 | 137909,8 | 1,04 |
| групповой | 16 | 10224,7 | ±20,8 % | 3109,7 | 3216,8 | 10831,2 | 17157,8 | 0,60 |

| Телефон | Узел | Архив |
|---|---|---|
| Chinoe BV6600E | Z (ведущий) | fanetke_Chinoe_BV6600E_20261216_1529.zip |
| Google Pixel 7 | Y1 | fanetke_Google_Pixel_7_20261216_1529.zip |
| HUAWEI ANA-NX9 | Y2 | fanetke_HUAWEI_ANA-NX9_20261216_1529.zip |
| OUKITEL WP200 Pro | Y3 | fanetke_OUKITEL_WP200_Pro_20261216_1529.zip |
| OUKITEL WP5 Pro | Y4 | fanetke_OUKITEL_WP5_Pro_20261216_1529.zip |
| OnePlus CPH2747 | Y5 | fanetke_OnePlus_CPH2747_20261216_1529.zip |
| TECNO TECNO CL6 | Y6 | fanetke_TECNO_TECNO_CL6_20261216_1529.zip |
| Xiaomi 2201123G | Y7 | fanetke_Xiaomi_2201123G_20261216_1529.zip |
| Xiaomi 2207117BPG | Y8 | fanetke_Xiaomi_2207117BPG_20261216_1529.zip |
| Xiaomi 25100RA69G | Y9 | fanetke_Xiaomi_25100RA69G_20261216_1529.zip |
| Xiaomi 2510DRA23G | Y10 | fanetke_Xiaomi_2510DRA23G_20261216_1529.zip |
| asus ASUS AI2202 | Y11 | fanetke_asus_ASUS_AI2202_20261216_1529.zip |
| samsung SM-A015F | Y12 | fanetke_samsung_SM-A015F_20261216_1529.zip |
| samsung SM-A605FN | Y13 | fanetke_samsung_SM-A605FN_20261216_1529.zip |
| samsung SM-S928B | Y14 | fanetke_samsung_SM-S928B_20261216_1529.zip |
| unknown Phh-Treble vanilla | Y15 | fanetke_unknown_Phh-Treble_vanilla_20261216_1529.zip |
| vivo V2061 | Y16 | fanetke_vivo_V2061_20261216_1529.zip |

<details><summary>Энергия у каждого узла (замер и расчёт итоговой модели по своему c, мкДж)</summary>

| Телефон | Узел | Протокол | n | Замер | Расчёт | Замер / расчёт |
|---|---|---|---:|---:|---:|---:|
| Chinoe BV6600E | Z | парный | 16 | 5994,5 | 5994,5 | 1,00 |
| Google Pixel 7 | Y1 | парный | 16 | 1358,9 | 1358,9 | 1,00 |
| OUKITEL WP5 Pro | Y4 | парный | 16 | 2343,2 | — | — |
| samsung SM-A015F | Y12 | парный | 16 | 1067,3 | — | — |
| unknown Phh-Treble vanilla | Y15 | парный | 16 | 552,1 | — | — |
| vivo V2061 | Y16 | парный | 16 | 845,7 | 845,7 | 1,00 |
| Chinoe BV6600E | Z | парный с обращением | 16 | 8431,8 | 9136,7 | 0,92 |
| Google Pixel 7 | Y1 | парный с обращением | 16 | 1774,1 | 1471,2 | 1,21 |
| HUAWEI ANA-NX9 | Y2 | парный с обращением | 16 | 5396,2 | — | — |
| OUKITEL WP5 Pro | Y4 | парный с обращением | 16 | 804,3 | — | — |
| samsung SM-A015F | Y12 | парный с обращением | 16 | 1418,6 | — | — |
| unknown Phh-Treble vanilla | Y15 | парный с обращением | 16 | 618,8 | — | — |
| vivo V2061 | Y16 | парный с обращением | 16 | 730,6 | 884,8 | 0,83 |
| Chinoe BV6600E | Z | DH (Curve25519) | 16 | 105281,0 | 102836,3 | 1,02 |
| Google Pixel 7 | Y1 | DH (Curve25519) | 16 | 14067,1 | 18038,2 | 0,78 |
| samsung SM-A015F | Y12 | DH (Curve25519) | 16 | 15945,7 | — | — |
| unknown Phh-Treble vanilla | Y15 | DH (Curve25519) | 16 | 4960,8 | — | — |
| vivo V2061 | Y16 | DH (Curve25519) | 16 | 2543,6 | 3897,9 | 0,65 |
| Chinoe BV6600E | Z | DH (P-256) | 16 | 143159,0 | 137909,8 | 1,04 |
| Google Pixel 7 | Y1 | DH (P-256) | 16 | 6296,8 | 19869,0 | 0,32 |
| samsung SM-A015F | Y12 | DH (P-256) | 16 | 7152,8 | — | — |
| unknown Phh-Treble vanilla | Y15 | DH (P-256) | 16 | 2775,7 | — | — |
| vivo V2061 | Y16 | DH (P-256) | 16 | 3372,0 | 4387,1 | 0,77 |
| Chinoe BV6600E | Z | групповой | 16 | 10224,7 | 17157,8 | 0,60 |
| Google Pixel 7 | Y1 | групповой | 16 | 42661,8 | 42823,8 | 1,00 |
| samsung SM-A015F | Y12 | групповой | 16 | 10421,5 | — | — |
| unknown Phh-Treble vanilla | Y15 | групповой | 16 | 37262,5 | — | — |
| vivo V2061 | Y16 | групповой | 16 | 17996,2 | 27796,0 | 0,65 |

</details>

<details><summary>Полный текст сравнения</summary>

```
# FANET KE — стенд из телефонов: сравнение теории и эксперимента
Телефоны: 1 — Chinoe BV6600E (узел Z, fanetke_Chinoe_BV6600E_20261216_1529.zip); 2 — Google Pixel 7 (узел Y1, fanetke_Google_Pixel_7_20261216_1529.zip); 3 — HUAWEI ANA-NX9 (узел Y2, fanetke_HUAWEI_ANA-NX9_20261216_1529.zip); 4 — OUKITEL WP200 Pro (узел Y3, fanetke_OUKITEL_WP200_Pro_20261216_1529.zip); 5 — OUKITEL WP5 Pro (узел Y4, fanetke_OUKITEL_WP5_Pro_20261216_1529.zip); 6 — OnePlus CPH2747 (узел Y5, fanetke_OnePlus_CPH2747_20261216_1529.zip); 7 — TECNO TECNO CL6 (узел Y6, fanetke_TECNO_TECNO_CL6_20261216_1529.zip); 8 — Xiaomi 2201123G (узел Y7, fanetke_Xiaomi_2201123G_20261216_1529.zip); 9 — Xiaomi 2207117BPG (узел Y8, fanetke_Xiaomi_2207117BPG_20261216_1529.zip); 10 — Xiaomi 25100RA69G (узел Y9, fanetke_Xiaomi_25100RA69G_20261216_1529.zip); 11 — Xiaomi 2510DRA23G (узел Y10, fanetke_Xiaomi_2510DRA23G_20261216_1529.zip); 12 — asus ASUS AI2202 (узел Y11, fanetke_asus_ASUS_AI2202_20261216_1529.zip); 13 — samsung SM-A015F (узел Y12, fanetke_samsung_SM-A015F_20261216_1529.zip); 14 — samsung SM-A605FN (узел Y13, fanetke_samsung_SM-A605FN_20261216_1529.zip); 15 — samsung SM-S928B (узел Y14, fanetke_samsung_SM-S928B_20261216_1529.zip); 16 — unknown Phh-Treble vanilla (узел Y15, fanetke_unknown_Phh-Treble_vanilla_20261216_1529.zip); 17 — vivo V2061 (узел Y16, fanetke_vivo_V2061_20261216_1529.zip)
Единицы — мкДж: телефоны могут быть разных моделей, энергия всего протокола сводится в джоулях;
расчёт каждого узла — модель (13) по калибровке его телефона (e_M, κ, ρ, σ).

Телефоны стенда (энергия одного выполнения у узла, мкДж; расчёт — модель (13) по калибровке этого телефона):
   телефон                          узел  протокол              n      замер          расчёт
   1. Chinoe BV6600E                Z     парный               16      5994,5     11230,8
   2. Google Pixel 7                Y1    парный               16      1358,9      2907,5
   5. OUKITEL WP5 Pro               Y4    парный               16      2343,2      4381,1
   13. samsung SM-A015F             Y12   парный               16      1067,3      3590,2
   16. unknown Phh-Treble vanilla   Y15   парный               16       552,1      1112,8
   17. vivo V2061                   Y16   парный               16       845,7       725,4
   1. Chinoe BV6600E                Z     парный с обращением  16      8431,8     13050,7
   2. Google Pixel 7                Y1    парный с обращением  16      1774,1      2983,3
   3. HUAWEI ANA-NX9                Y2    парный с обращением  16      5396,2      1017,6
   5. OUKITEL WP5 Pro               Y4    парный с обращением  16       804,3      4436,9
   13. samsung SM-A015F             Y12   парный с обращением  16      1418,6      3665,5
   16. unknown Phh-Treble vanilla   Y15   парный с обращением  16       618,8      1155,7
   17. vivo V2061                   Y16   парный с обращением  16       730,6       761,6
   1. Chinoe BV6600E                Z     DH (Curve25519)      16    105281,0     96733,3
   2. Google Pixel 7                Y1    DH (Curve25519)      16     14067,1     15807,4
   13. samsung SM-A015F             Y12   DH (Curve25519)      16     15945,7     26003,4
   16. unknown Phh-Treble vanilla   Y15   DH (Curve25519)      16      4960,8      8099,5
   17. vivo V2061                   Y16   DH (Curve25519)      16      2543,6      3317,3
   1. Chinoe BV6600E                Z     DH (P-256)           16    143159,0    128222,9
   2. Google Pixel 7                Y1    DH (P-256)           16      6296,8     18294,2
   13. samsung SM-A015F             Y12   DH (P-256)           16      7152,8     31461,5
   16. unknown Phh-Treble vanilla   Y15   DH (P-256)           16      2775,7      9794,4
   17. vivo V2061                   Y16   DH (P-256)           16      3372,0      4107,1
   1. Chinoe BV6600E                Z     групповой            16     10224,7     32843,5
   2. Google Pixel 7                Y1    групповой            16     42661,8     91242,5
   13. samsung SM-A015F             Y12   групповой            16     10421,5    112877,8
   16. unknown Phh-Treble vanilla   Y15   групповой            16     37262,5     45445,2
   17. vivo V2061                   Y16   групповой            16     17996,2     36716,2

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
