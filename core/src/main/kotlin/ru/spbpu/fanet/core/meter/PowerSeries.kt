package ru.spbpu.fanet.core.meter

import kotlin.math.abs

/**
 * Мощность, потребляемая телефоном, по показаниям аккумулятора на произвольном интервале.
 *
 * Источник выбирается по частоте обновления (опыт телефонов, docs/phones):
 * интеграл тока, если ток обновляется не реже раза в 3 с (SM-S928B — 1,4 с); иначе счётчик заряда,
 * если он обновляется не реже раза в 2 с с шагом не более 0,3 мА·ч (OnePlus 6T).
 * Единицы тока (мкА или мА) и знак разряда определяются по самим показаниям.
 */
class PowerSeries(samples: List<MeterSample>) {
    private val all = samples.sortedBy { it.tMs }
    val currentUpdateMs: Double?
    val currentMinStepRaw: Long?
    val chargeUpdateMs: Double?
    val chargeMinStepUah: Long?
    val currentScale: Long
    val dischargeSign: Int
    val source: EnergySource
    val notes = ArrayList<String>()

    init {
        val cur = all.filter { it.currentRaw != null && it.currentRaw != 0L }
        val (cu, cs) = MeterAnalysis.updateStats(cur.map { it.tMs to it.currentRaw!! })
        currentUpdateMs = cu; currentMinStepRaw = cs
        val (qu, qs) = MeterAnalysis.updateStats(all.filter { it.chargeUah != null }.map { it.tMs to it.chargeUah!! })
        chargeUpdateMs = qu; chargeMinStepUah = qs
        val pos = cur.count { it.currentRaw!! > 0 }
        dischargeSign = if (pos * 2 >= cur.size) 1 else -1
        val med = cur.map { abs(it.currentRaw!!) }.sorted().let { if (it.isEmpty()) 0L else it[it.size / 2] }
        currentScale = if (med in 1..9_999) 1000L else 1L
        if (currentScale == 1000L) notes.add("ток отдаётся в мА (по документации — мкА); значения пересчитаны")
        source = when {
            cu != null && cu <= 3000.0 -> EnergySource.CURRENT   // SM-S928B: 1,4 с — годен при блоках ≥ 12 с
            qu != null && qu <= 2000.0 && qs != null && qs <= 300 -> EnergySource.CHARGE
            else -> EnergySource.NONE
        }
        if (source == EnergySource.CURRENT && cu != null && cu > 1000.0)
            notes.add("ток обновляется редко (${MeterAnalysis.fmtMs(cu)}): в окне блока меньше показаний, точность ниже")
        if (source == EnergySource.CHARGE) notes.add("ток обновляется редко (${MeterAnalysis.fmtMs(cu)}), мощность — по счётчику заряда")
    }

    fun window(t1: Long, t2: Long): List<MeterSample> = all.filter { it.tMs in t1 until t2 }

    /** Среднее напряжение на интервале (или ближайшее известное), В. */
    fun voltage(t1: Long, t2: Long): Double {
        val w = window(t1, t2).mapNotNull { it.voltageMv }
        if (w.isNotEmpty()) return w.average() / 1000.0
        val near = all.filter { it.voltageMv != null }.minByOrNull { abs(it.tMs - t1) }
        return (near?.voltageMv ?: 3800) / 1000.0
    }

    /** Средняя мощность на интервале [t1, t2), Вт; null — данных недостаточно. */
    fun power(t1: Long, t2: Long): Double? {
        val w = window(t1, t2)
        val v = voltage(t1, t2)
        return when (source) {
            EnergySource.CURRENT -> {
                val i = w.mapNotNull { it.currentRaw }.filter { it != 0L }
                if (i.size < 5) null else i.average() * dischargeSign * currentScale / 1e6 * v
            }
            EnergySource.CHARGE -> {
                val q = w.filter { it.chargeUah != null }
                if (q.size < 5) null else {
                    val xs = q.map { (it.tMs - q.first().tMs) / 1000.0 }; val ys = q.map { it.chargeUah!!.toDouble() }
                    val mx = xs.average(); val my = ys.average()
                    val den = xs.sumOf { (it - mx) * (it - mx) }
                    if (den == 0.0) null else {
                        val slope = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / den   // МкА·ч / с
                        -slope * 3600 / 1e6 * v
                    }
                }
            }
            EnergySource.NONE -> null
        }
    }
}
