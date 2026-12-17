package ru.spbpu.fanet.core.meter

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Анализ показаний аккумулятора, не зависящий от Android (проверяется на компьютере
 * по сохранённым CSV-отчётам телефонов).
 *
 * По опыту проверки 10 телефонов (docs/phones):
 *  - единицы тока различаются (мкА по документации, у realme — мА), знак разряда — тоже;
 *  - ток обновляется от 100 мс до 12 с; при редком токе (OnePlus 6T) лучше счётчик заряда;
 *  - после нагрузки ток 10–20 с остаётся повышенным (переходный процесс);
 *  - прогон портят выключение экрана, пропуски опроса и фоновая активность.
 */
class MeterSample(
    @JvmField val tMs: Long,
    @JvmField val phase: String,
    @JvmField val chargeUah: Long?,
    @JvmField val currentRaw: Long?,
    @JvmField val voltageMv: Int?,
    @JvmField val interactive: Boolean? = null,
    @JvmField val plugged: Boolean? = null,
    @JvmField val tempDeciC: Int? = null,
    /**
     * Счётчики работы на момент показания: процессор — c1 = операции;
     * сеть — c1 = переданные байты, c2 = принятые байты, c3 = сообщения. Скорость считается
     * по тому же окну, что и мощность (без начала блока и с учётом данных, ещё не ушедших в эфир).
     */
    @JvmField val c1: Long? = null,
    @JvmField val c2: Long? = null,
    @JvmField val c3: Long? = null,
)

enum class EnergySource(val title: String) {
    CURRENT("интеграл тока"),
    CHARGE("счётчик заряда"),
    NONE("нет"),
}

class PhaseResult(
    val phase: String,
    val windowSec: Double,
    /** Средняя мощность по окну, Вт. */
    val powerW: Double,
    /** Средняя мощность за последовательные 10-секундные интервалы, Вт. */
    val power10s: List<Double>,
    val voltageV: Double,
    val tempC: Double?,
) {
    val energyJ get() = powerW * windowSec
    val sd10: Double get() {
        if (power10s.size < 2) return 0.0
        val m = power10s.average()
        return sqrt(power10s.sumOf { (it - m) * (it - m) } / (power10s.size - 1))
    }
}

class MeterAnalysis(
    samples: List<MeterSample>,
    /** Сколько отбросить в начале фазы простоя и нагрузки (переходные процессы), мс. */
    private val idleSkipMs: Long = 0,
    private val loadSkipMs: Long = 5000,
    /** Число операций, выполненных в фазе нагрузки, и её длительность — для энергии одной операции. */
    private val loadOps: Long = 0,
    private val loadOpsMs: Long = 0,
) {
    val fatal = ArrayList<String>()
    val warnings = ArrayList<String>()
    val notes = ArrayList<String>()

    // --- характеристики тока ---
    val currentUpdateMs: Double?
    val currentMinStepRaw: Long?
    /** Множитель «сырое значение → мкА» (1 или 1000) и знак разряда (+1 или −1). */
    val currentScale: Long
    val dischargeSign: Int

    // --- характеристики счётчика заряда ---
    val chargeUpdateMs: Double?
    val chargeMinStepUah: Long?

    val source: EnergySource
    val idle: PhaseResult?
    val load: PhaseResult?

    /** Энергия одной операции нагрузки (умножения в поле), Дж. */
    val energyPerOpJ: Double?

    init {
        val all = samples.sortedBy { it.tMs }
        val cur = all.filter { it.currentRaw != null && it.currentRaw != 0L }
        val (cu, cs) = updateStats(cur.map { it.tMs to it.currentRaw!! })
        currentUpdateMs = cu; currentMinStepRaw = cs
        val (qu, qs) = updateStats(all.filter { it.chargeUah != null }.map { it.tMs to it.chargeUah!! })
        chargeUpdateMs = qu; chargeMinStepUah = qs

        // Знак разряда: преобладающий знак показаний (зарядка проверяется отдельно)
        val pos = cur.count { it.currentRaw!! > 0 }
        dischargeSign = if (pos * 2 >= cur.size) 1 else -1
        // Единицы: телефон с включённым экраном не потребляет меньше 10 мА,
        // значит медиана |I| < 10 000 означает миллиамперы
        val med = cur.map { abs(it.currentRaw!!) }.sorted().let { if (it.isEmpty()) 0L else it[it.size / 2] }
        currentScale = if (med in 1..9_999) 1000L else 1L
        if (currentScale == 1000L) notes.add("ток отдаётся в мА (по документации — мкА); значения пересчитаны")
        if (dischargeSign < 0) notes.add("разряд отдаётся отрицательным током")

        source = when {
            cu != null && cu <= 3000.0 -> EnergySource.CURRENT   // SM-S928B: 1,4 с — годен при блоках ≥ 12 с
            qu != null && qu <= 2000.0 && qs != null && qs <= 300 -> EnergySource.CHARGE
            else -> EnergySource.NONE
        }
        if (source == EnergySource.NONE)
            fatal.add("ни ток, ни счётчик заряда не обновляются достаточно часто (ток: ${fmtMs(cu)}, заряд: ${fmtMs(qu)})")
        if (source == EnergySource.CHARGE)
            notes.add("ток обновляется редко (${fmtMs(cu)}), энергия считается по счётчику заряда")

        // --- проверки условий ---
        if (all.any { it.plugged == true }) fatal.add("во время проверки было подключено зарядное устройство")
        if (all.any { it.interactive == false }) fatal.add("экран выключался во время проверки")
        for (ph in listOf("idle", "load")) {
            val t = all.filter { it.phase == ph }.map { it.tMs }
            val gaps = t.zipWithNext { a, b -> b - a }.filter { it > 500 }
            if (gaps.isNotEmpty())
                fatal.add("опрос в фазе «${phName(ph)}» прерывался (${gaps.size} раз, до ${gaps.max() / 1000.0} с) — телефон засыпал или приложение сворачивали")
        }

        idle = if (source == EnergySource.NONE) null else phase(all, "idle", idleSkipMs)
        load = if (source == EnergySource.NONE) null else phase(all, "load", loadSkipMs)

        if (idle != null && load != null) {
            val dP = load.powerW - idle.powerW
            val noise = maxOf(idle.sd10, load.sd10, 0.02)
            if (dP <= 3 * noise)
                fatal.add("мощность при нагрузке (%.2f Вт) не отличается от простоя (%.2f Вт) — вероятна фоновая активность".format(load.powerW, idle.powerW))
            val relIdle = if (idle.powerW > 0) idle.sd10 / idle.powerW else 0.0
            if (relIdle > 0.2) warnings.add("простой нестабилен: разброс средних за 10 с %.0f %%".format(100 * relIdle))
            if (load.power10s.size >= 3) {
                val mn = load.power10s.min(); val mx = load.power10s.max()
                if (mx > 0 && (mx - mn) / mx > 0.25)
                    warnings.add("мощность при нагрузке менялась на %.0f %% (снижение частоты или смена ядра)".format(100 * (mx - mn) / mx))
            }
            energyPerOpJ = if (loadOps > 0 && loadOpsMs > 0 && dP > 0) dP / (loadOps * 1000.0 / loadOpsMs) else null
        } else energyPerOpJ = null
    }

    val valid: Boolean get() = fatal.isEmpty()

    private fun phase(all: List<MeterSample>, ph: String, skipMs: Long): PhaseResult? {
        val ps = all.filter { it.phase == ph }
        if (ps.isEmpty()) return null
        val t0 = ps.first().tMs + skipMs
        val w = ps.filter { it.tMs >= t0 }
        if (w.size < 10) return null
        val volts = w.mapNotNull { it.voltageMv }.ifEmpty { ps.mapNotNull { it.voltageMv } }
        val v = if (volts.isEmpty()) { warnings.add("напряжение недоступно, принято 3,8 В"); 3.8 } else volts.average() / 1000.0
        val temps = ps.mapNotNull { it.tempDeciC }
        val win = (w.last().tMs - w.first().tMs) / 1000.0
        fun powerOf(seg: List<MeterSample>): Double? = when (source) {
            EnergySource.CURRENT -> {
                val i = seg.mapNotNull { it.currentRaw }.filter { it != 0L }
                if (i.isEmpty()) null else i.average() * dischargeSign * currentScale / 1e6 * v
            }
            EnergySource.CHARGE -> {
                // Наклон заряда по МНК: расход мкА·ч в секунду → ток
                val q = seg.filter { it.chargeUah != null }
                if (q.size < 3) null else {
                    val xs = q.map { (it.tMs - q.first().tMs) / 1000.0 }; val ys = q.map { it.chargeUah!!.toDouble() }
                    val mx = xs.average(); val my = ys.average()
                    val den = xs.sumOf { (it - mx) * (it - mx) }
                    if (den == 0.0) null else {
                        val slope = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / den   // МкА·ч / с
                        -slope * 3600 / 1e6 * v                                              // А · В
                    }
                }
            }
            EnergySource.NONE -> null
        }
        val p = powerOf(w) ?: return null
        val blockMs = if (source == EnergySource.CHARGE) 20_000L else 10_000L
        val blocks = w.groupBy { (it.tMs - w.first().tMs) / blockMs }.values
            .filter { it.size >= 5 && (it.last().tMs - it.first().tMs) >= blockMs * 0.8 }
            .mapNotNull { powerOf(it) }
        return PhaseResult(ph, win, p, blocks, v, if (temps.isEmpty()) null else temps.average() / 10.0)
    }

    companion object {
        /** Средний интервал между изменениями значения и наименьший шаг изменения. */
        fun updateStats(v: List<Pair<Long, Long>>): Pair<Double?, Long?> {
            var last: Long? = null; val iv = ArrayList<Long>(); var minStep: Long? = null
            for (k in 1 until v.size) {
                val d = v[k].second - v[k - 1].second
                if (d != 0L) {
                    last?.let { iv.add(v[k].first - it) }
                    last = v[k].first
                    val a = abs(d); if (minStep == null || a < minStep) minStep = a
                }
            }
            return (if (iv.isEmpty()) null else iv.average()) to minStep
        }

        fun fmtMs(x: Double?) = if (x == null) "не обновляется" else if (x < 1000) "%.0f мс".format(x) else "%.1f с".format(x / 1000)
        fun phName(p: String) = when (p) { "idle" -> "простой"; "load" -> "нагрузка"; else -> p }

        /** Разбор CSV показаний (столбцы счётчиков необязательны). */
        fun parseCsv(text: String): List<MeterSample> {
            val lines = text.trim().lines()
            val h = lines.first().split(',').map { it.trim() }
            fun idx(n: String) = h.indexOf(n)
            val iT = idx("t_ms"); val iP = idx("phase"); val iQ = idx("charge_uAh"); val iI = idx("current_now_uA")
            val iV = idx("voltage_mV"); val iS = idx("interactive"); val iPl = idx("plugged"); val iTe = idx("temp_dC")
            val i1 = idx("c1"); val i2 = idx("c2"); val i3 = idx("c3")
            return lines.drop(1).mapNotNull { line ->
                val c = line.split(',')
                if (c.size < h.size) return@mapNotNull null
                fun l(i: Int) = if (i < 0 || c[i].isBlank()) null else c[i].trim().toDouble().toLong()
                fun b(i: Int) = if (i < 0 || c[i].isBlank()) null else c[i].trim() == "1" || c[i].trim() == "true"
                MeterSample(l(iT)!!, c[iP].trim(), l(iQ), l(iI), l(iV)?.toInt(), b(iS), b(iPl), l(iTe)?.toInt(), l(i1), l(i2), l(i3))
            }
        }
    }

    /** Текстовая сводка для отчёта. */
    fun summary(): String = buildString {
        appendLine("Ток: обновление ${fmtMs(currentUpdateMs)}, мин. шаг ${currentMinStepRaw?.let { it * currentScale } ?: "—"} мкА")
        appendLine("Счётчик заряда: обновление ${fmtMs(chargeUpdateMs)}, мин. шаг ${chargeMinStepUah ?: "—"} мкА·ч")
        appendLine("Источник энергии: ${source.title}")
        for (p in listOfNotNull(idle, load)) {
            appendLine("[${phName(p.phase)}] окно %.0f с: мощность %.3f Вт, энергия %.1f Дж, разброс за 10 с ±%.3f Вт, U = %.3f В%s".format(
                p.windowSec, p.powerW, p.energyJ, p.sd10, p.voltageV, p.tempC?.let { ", t = %.1f °C".format(it) } ?: ""))
            appendLine("   по 10 с: " + p.power10s.joinToString(" ") { "%.2f".format(it) } + " Вт")
        }
        if (idle != null && load != null) appendLine("Прирост мощности при нагрузке: %.3f Вт".format(load.powerW - idle.powerW))
        energyPerOpJ?.let { appendLine("Энергия одного умножения в поле: %.3f мкДж".format(it * 1e6)) }
        for (n in notes) appendLine("Примечание: $n")
        for (w in warnings) appendLine("Предупреждение: $w")
        for (f in fatal) appendLine("ПРОГОН НЕДЕЙСТВИТЕЛЕН: $f")
        appendLine("ИТОГ: " + when {
            !valid && source == EnergySource.NONE -> "телефон непригоден для измерений"
            !valid -> "повторите проверку (см. причины выше)"
            warnings.isNotEmpty() -> "пригоден, прогон годный с замечаниями"
            else -> "пригоден, прогон годный"
        })
    }
}
