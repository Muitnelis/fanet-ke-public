# Стенд из 17 телефонов: сравнение модели и эксперимента, 2026-12-17 13:11

**Итоговая модель — Chinoe BV6600E (Y1), ошибка замера 21,7 %, тихий узел выбран вручную: отношений протоколов в пределах ±15 % — 1 из 6** (c = 1,13)

Ошибка замера тихого узла больше 5,5 %: стенд неточный, сравнение ненадёжно.

По сумме всех узлов (справочно; ошибка суммы — от шумных телефонов): отношений протоколов в пределах ±15 % — 0 из 0; «что дешевле» совпало — 0 из 0

| Сведения |  |
|---|---|
| Теория | Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-17 13:11 |
| Эксперимент | Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, 2026-12-17 13:11 (стенд из 17 телефонов) |
| Версия | 1.0 |

```
══════════════════════════════════════════════════════════════════
ИТОГ СТЕНДА (телефонов: 17, n = 16)
Тихий узел: Chinoe BV6600E (Y1), ошибка замера 21,7 %, выбран вручную
Модель: итоговая (уровень связи c = 1,13 по парному протоколу этого стенда)

Энергия одного выполнения у тихого узла, мкДж
  протокол             замер     расчёт   замер/расчёт
  парный               731,6      731,6           1,00
  с обращением         621,2      827,8           0,75
  групповой          27344,2    25031,7           1,09
  DH P-256            5635,9    11556,1           0,49

Отношения протоколов: замер / расчёт, допуск 0,85–1,15
  Протоколы одного класса:
    с обращением / парный              связь      0,75  нет
    групповой / парный                 связь      1,09  да
    групповой / с обращением           связь      1,46  нет
  Протоколы разных классов:
    DH P-256 / парный                             0,49  нет
    DH P-256 / с обращением                       0,65  нет
    DH P-256 / групповой                          0,45  нет

Итог: в допуске 1 из 6 (одного класса — 1 из 3, разных классов — 0 из 3)
══════════════════════════════════════════════════════════════════
```

## Итоговая модель: тихий узел Chinoe BV6600E (Y1)

Уровень связи c = 1,13 (по парному протоколу); k_кп = 1,00; k_DH: DH Curve25519 1,09, DH P-256 1,10; P_ож = 3,3 мВт; цена бита: приём 4,3, отправка 24,3 нДж/бит.

| Протокол | n | Замер | Ст. ошибка | Вычисления | Ожидание | Связь | Расчёт | Замер / расчёт |
|---|---:|---:|---|---:|---:|---:|---:|---:|
| парный | 16 | 731,6 | ±18,3 % | 12,6 | 116,5 | 602,5 | 731,6 | 1,00 |
| парный с обращением | 16 | 621,2 | ±9,0 % | 108,0 | 117,3 | 602,5 | 827,8 | 0,75 |
| DH (P-256) | 16 | 5635,9 | ±37,8 % | 7878,1 | 3079,1 | 598,9 | 11556,1 | 0,49 |
| групповой | 16 | 27344,2 | ±5,8 % | 5514,1 | 1153,2 | 18364,4 | 25031,7 | 1,09 |

| Телефон | Узел | Архив |
|---|---|---|
| Google Pixel 7 | Z (ведущий) | fanetke_Google_Pixel_7_20261216_1643.zip |
| Chinoe BV6600E | Y1 | fanetke_Chinoe_BV6600E_20261216_1643.zip |
| HUAWEI ANA-NX9 | Y2 | fanetke_HUAWEI_ANA-NX9_20261216_1643.zip |
| OUKITEL WP200 Pro | Y3 | fanetke_OUKITEL_WP200_Pro_20261216_1643.zip |
| OUKITEL WP5 Pro | Y4 | fanetke_OUKITEL_WP5_Pro_20261216_1643.zip |
| OnePlus CPH2747 | Y5 | fanetke_OnePlus_CPH2747_20261216_1643.zip |
| TECNO TECNO CL6 | Y6 | fanetke_TECNO_TECNO_CL6_20261216_1643.zip |
| Xiaomi 2201123G | Y7 | fanetke_Xiaomi_2201123G_20261216_1643.zip |
| Xiaomi 2207117BPG | Y8 | fanetke_Xiaomi_2207117BPG_20261216_1643.zip |
| Xiaomi 25100RA69G | Y9 | fanetke_Xiaomi_25100RA69G_20261216_1643.zip |
| Xiaomi 2510DRA23G | Y10 | fanetke_Xiaomi_2510DRA23G_20261216_1643.zip |
| asus ASUS AI2202 | Y11 | fanetke_asus_ASUS_AI2202_20261216_1643.zip |
| samsung SM-A015F | Y12 | fanetke_samsung_SM-A015F_20261216_1643.zip |
| samsung SM-A605FN | Y13 | fanetke_samsung_SM-A605FN_20261216_1643.zip |
| samsung SM-S928B | Y14 | fanetke_samsung_SM-S928B_20261216_1643.zip |
| unknown Phh-Treble vanilla | Y15 | fanetke_unknown_Phh-Treble_vanilla_20261216_1643.zip |
| vivo V2061 | Y16 | fanetke_vivo_V2061_20261216_1643.zip |

<details><summary>Энергия у каждого узла (замер и расчёт итоговой модели по своему c, мкДж)</summary>

| Телефон | Узел | Протокол | n | Замер | Расчёт | Замер / расчёт |
|---|---|---|---:|---:|---:|---:|
| Google Pixel 7 | Z | парный | 16 | 7995,3 | 7995,3 | 1,00 |
| Chinoe BV6600E | Y1 | парный | 16 | 731,6 | 731,6 | 1,00 |
| HUAWEI ANA-NX9 | Y2 | парный | 16 | 1137,1 | — | — |
| OUKITEL WP5 Pro | Y4 | парный | 16 | 928,5 | — | — |
| samsung SM-A015F | Y12 | парный | 16 | 506,3 | — | — |
| unknown Phh-Treble vanilla | Y15 | парный | 16 | 297,1 | — | — |
| vivo V2061 | Y16 | парный | 16 | 414,8 | 414,8 | 1,00 |
| Google Pixel 7 | Z | парный с обращением | 16 | 9454,1 | 10643,5 | 0,89 |
| Chinoe BV6600E | Y1 | парный с обращением | 16 | 621,2 | 827,8 | 0,75 |
| HUAWEI ANA-NX9 | Y2 | парный с обращением | 16 | 1067,4 | — | — |
| OUKITEL WP5 Pro | Y4 | парный с обращением | 16 | 2783,9 | — | — |
| samsung SM-A015F | Y12 | парный с обращением | 16 | 1205,0 | — | — |
| unknown Phh-Treble vanilla | Y15 | парный с обращением | 16 | 288,1 | — | — |
| vivo V2061 | Y16 | парный с обращением | 16 | 698,1 | 451,5 | 1,55 |
| Google Pixel 7 | Z | DH (Curve25519) | 16 | 73784,2 | 117037,0 | 0,63 |
| HUAWEI ANA-NX9 | Y2 | DH (Curve25519) | 16 | 99747,9 | — | — |
| OUKITEL WP5 Pro | Y4 | DH (Curve25519) | 16 | 7128,0 | — | — |
| Google Pixel 7 | Z | DH (P-256) | 16 | 34931,7 | 124475,9 | 0,28 |
| Chinoe BV6600E | Y1 | DH (P-256) | 16 | 5635,9 | 11556,1 | 0,49 |
| HUAWEI ANA-NX9 | Y2 | DH (P-256) | 16 | 13002,3 | — | — |
| OUKITEL WP5 Pro | Y4 | DH (P-256) | 16 | 33498,0 | — | — |
| samsung SM-A015F | Y12 | DH (P-256) | 16 | 22053,9 | — | — |
| unknown Phh-Treble vanilla | Y15 | DH (P-256) | 16 | 3893,0 | — | — |
| Google Pixel 7 | Z | групповой | 16 | 16510,9 | 24883,8 | 0,66 |
| Chinoe BV6600E | Y1 | групповой | 16 | 27344,2 | 25031,7 | 1,09 |
| HUAWEI ANA-NX9 | Y2 | групповой | 16 | 24233,5 | — | — |
| OUKITEL WP5 Pro | Y4 | групповой | 16 | 28236,5 | — | — |
| samsung SM-A015F | Y12 | групповой | 16 | 15415,0 | — | — |
| unknown Phh-Treble vanilla | Y15 | групповой | 16 | 16786,9 | — | — |
| vivo V2061 | Y16 | групповой | 16 | 15007,4 | 13352,5 | 1,12 |

</details>

<details><summary>Полный текст сравнения</summary>

```
# FANET KE — стенд из телефонов: сравнение теории и эксперимента
Телефоны: 1 — Google Pixel 7 (узел Z, fanetke_Google_Pixel_7_20261216_1643.zip); 2 — Chinoe BV6600E (узел Y1, fanetke_Chinoe_BV6600E_20261216_1643.zip); 3 — HUAWEI ANA-NX9 (узел Y2, fanetke_HUAWEI_ANA-NX9_20261216_1643.zip); 4 — OUKITEL WP200 Pro (узел Y3, fanetke_OUKITEL_WP200_Pro_20261216_1643.zip); 5 — OUKITEL WP5 Pro (узел Y4, fanetke_OUKITEL_WP5_Pro_20261216_1643.zip); 6 — OnePlus CPH2747 (узел Y5, fanetke_OnePlus_CPH2747_20261216_1643.zip); 7 — TECNO TECNO CL6 (узел Y6, fanetke_TECNO_TECNO_CL6_20261216_1643.zip); 8 — Xiaomi 2201123G (узел Y7, fanetke_Xiaomi_2201123G_20261216_1643.zip); 9 — Xiaomi 2207117BPG (узел Y8, fanetke_Xiaomi_2207117BPG_20261216_1643.zip); 10 — Xiaomi 25100RA69G (узел Y9, fanetke_Xiaomi_25100RA69G_20261216_1643.zip); 11 — Xiaomi 2510DRA23G (узел Y10, fanetke_Xiaomi_2510DRA23G_20261216_1643.zip); 12 — asus ASUS AI2202 (узел Y11, fanetke_asus_ASUS_AI2202_20261216_1643.zip); 13 — samsung SM-A015F (узел Y12, fanetke_samsung_SM-A015F_20261216_1643.zip); 14 — samsung SM-A605FN (узел Y13, fanetke_samsung_SM-A605FN_20261216_1643.zip); 15 — samsung SM-S928B (узел Y14, fanetke_samsung_SM-S928B_20261216_1643.zip); 16 — unknown Phh-Treble vanilla (узел Y15, fanetke_unknown_Phh-Treble_vanilla_20261216_1643.zip); 17 — vivo V2061 (узел Y16, fanetke_vivo_V2061_20261216_1643.zip)
Единицы — мкДж: телефоны могут быть разных моделей, энергия всего протокола сводится в джоулях;
расчёт каждого узла — модель (13) по калибровке его телефона (e_M, κ, ρ, σ).

Телефоны стенда (энергия одного выполнения у узла, мкДж; расчёт — модель (13) по калибровке этого телефона):
   телефон                          узел  протокол              n      замер          расчёт
   1. Google Pixel 7                Z     парный               16      7995,3     18725,2
   2. Chinoe BV6600E                Y1    парный               16       731,6      1054,7
   3. HUAWEI ANA-NX9                Y2    парный               16      1137,1      1063,4
   5. OUKITEL WP5 Pro               Y4    парный               16       928,5      5527,2
   13. samsung SM-A015F             Y12   парный               16       506,3      4426,0
   16. unknown Phh-Treble vanilla   Y15   парный               16       297,1      1321,8
   17. vivo V2061                   Y16   парный               16       414,8       751,0
   1. Google Pixel 7                Z     парный с обращением  16      9454,1     24891,6
   2. Chinoe BV6600E                Y1    парный с обращением  16       621,2      1149,4
   3. HUAWEI ANA-NX9                Y2    парный с обращением  16      1067,4      1110,4
   5. OUKITEL WP5 Pro               Y4    парный с обращением  16      2783,9      5583,1
   13. samsung SM-A015F             Y12   парный с обращением  16      1205,0      4501,3
   16. unknown Phh-Treble vanilla   Y15   парный с обращением  16       288,1      1364,7
   17. vivo V2061                   Y16   парный с обращением  16       698,1       787,2
   1. Google Pixel 7                Z     DH (Curve25519)      16     73784,2    102876,9
   3. HUAWEI ANA-NX9                Y2    DH (Curve25519)      16     99747,9      6250,9
   5. OUKITEL WP5 Pro               Y4    DH (Curve25519)      16      7128,0     41296,3
   1. Google Pixel 7                Z     DH (P-256)           16     34931,7    120780,0
   2. Chinoe BV6600E                Y1    DH (P-256)           16      5635,9     10511,1
   3. HUAWEI ANA-NX9                Y2    DH (P-256)           16     13002,3      7576,2
   5. OUKITEL WP5 Pro               Y4    DH (P-256)           16     33498,0     47357,7
   13. samsung SM-A015F             Y12   DH (P-256)           16     22053,9     38428,3
   16. unknown Phh-Treble vanilla   Y15   DH (P-256)           16      3893,0     11544,2
   1. Google Pixel 7                Z     групповой            16     16510,9     95663,7
   2. Chinoe BV6600E                Y1    групповой            16     27344,2     51211,9
   3. HUAWEI ANA-NX9                Y2    групповой            16     24233,5     45665,9
   5. OUKITEL WP5 Pro               Y4    групповой            16     28236,5    153861,3
   13. samsung SM-A015F             Y12   групповой            16     15415,0    133578,4
   16. unknown Phh-Treble vanilla   Y15   групповой            16     16786,9     50620,3
   17. vivo V2061                   Y16   групповой            16     15007,4     37349,9

# FANET KE — сравнение теории и эксперимента
type = compare
date = 2026-12-17 13:11
theory = Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, расчёт 2026-12-17 13:11 (калибровки каждого телефона)
experiment = Google Pixel 7 + Chinoe BV6600E + HUAWEI ANA-NX9 + OUKITEL WP200 Pro + OUKITEL WP5 Pro + OnePlus CPH2747 + TECNO TECNO CL6 + Xiaomi 2201123G + Xiaomi 2207117BPG + Xiaomi 25100RA69G + Xiaomi 2510DRA23G + asus ASUS AI2202 + samsung SM-A015F + samsung SM-A605FN + samsung SM-S928B + unknown Phh-Treble vanilla + vivo V2061, прогон 2026-12-17 13:11 (стенд из 17 телефонов)

СРАВНЕНИЕ ТЕОРИИ И ЭКСПЕРИМЕНТА (раздел 2.7 отчёта)
Модель (13): Ê = V + ρb + σN_с, весь протокол Ê_Σ = Ê_Z + n·Ê_Y. Расчёт — уточнённый: κ операций, измеренные на этом
телефоне, и расходы программы ν₀ + ν·N_с; справочно — κ по (22). Энергия ожидания не учитывается (раздел 2.4).
Нет общих настроек (протокол, узел, n, режим).
```
</details>
