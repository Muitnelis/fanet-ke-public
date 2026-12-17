package ru.spbpu.fanet.core.meter

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Блок калибровочного замера. Для процессора: ops — число операций (kind = mul | add).
 * Для сети: bytesTx / bytesRx — переданные и принятые байты полезных данных, msgs — число
 * сообщений в обе стороны (kind = send | recv | msgNN, где NN — темп в сообщениях в секунду).
 */
class CalBlock(
    @JvmField val kind: String,
    @JvmField val t0: Long,
    @JvmField val t1: Long,
    @JvmField val ops: Long = 0,
    @JvmField val bytesTx: Long = 0,
    @JvmField val bytesRx: Long = 0,
    @JvmField val msgs: Long = 0,
    /** Прогон протоколов: суммарное время выполнения протокола в блоке, мс. */
    @JvmField val busyMs: Long = 0,
    /**
     * Длительность выполнения по частям: waitUs — сколько телефон ждал сообщений партнёров, waits — число
     * таких ожиданий; peerBusyUs — вычисления виртуальных узлов ноутбука (сумма по узлам), peerReactUs и peerReacts —
     * время на ноутбуке от сообщения телефона до ответа ему (сумма) и число ответов. Всё — за блок.
     */
    @JvmField val waitUs: Long = 0, @JvmField val waits: Long = 0,
    @JvmField val peerBusyUs: Long = 0, @JvmField val peerReactUs: Long = 0, @JvmField val peerReacts: Long = 0,
    /** Радиособытия канала протокола (кадры R туда и обратно) по промежутку до предыдущего — ProtoPhone.GAP_BINS_US. */
    @JvmField val gaps: LongArray = LongArray(0),
) {
    val sec: Double get() = (t1 - t0) / 1000.0
}

/**
 * Общая часть калибровок: мощность блоков, опорный уровень простоя, проверки условий.
 *
 * Опорный уровень простоя — устойчивая прямая Тейла — Сена по всем блокам простоя (учитывает
 * медленный дрейф: нагрев, остывание, заряд). Мощность блока простоя — медиана 3-секундных окон,
 * блоки простоя с фоновой активностью исключаются из подгонки (порог: 3·MAD, 5 % простоя и 3 %
 * типичного прироста при нагрузке). Шум σ₃ — медиана СКО 3-секундных окон в блоках простоя.
 */
class BlockAnalysis(
    private val samples: List<MeterSample>,
    val blocks: List<CalBlock>,
    /** Не учитывать начало каждого блока (переходный процесс), мс. */
    val skipMs: Long = 3000,
) {
    val series = PowerSeries(samples)
    val fatal = ArrayList<String>()
    val warnings = ArrayList<String>()

    /** Мощность по 3-секундным окнам внутри блока (после пропуска начала). */
    val subPower: List<List<Double>> = blocks.map { b ->
        val out = ArrayList<Double>(); var t = b.t0 + skipMs
        while (t + 3000 <= b.t1 + 500) { series.power(t, minOf(t + 3000, b.t1))?.let { out.add(it) }; t += 3000 }
        out
    }

    /** Мощность блока по окну [t0 + skip, t1); для простоя — медиана 3-секундных окон. */
    val blockPower: List<Double?> = blocks.mapIndexed { i, b ->
        val sp = subPower[i]
        if (b.kind == "idle" && sp.size >= 3) median(sp) else series.power(b.t0 + skipMs, b.t1)
    }

    /** Номера блоков простоя, исключённых из опорной прямой. */
    var idleExcluded: List<Int> = emptyList(); private set
    /** Шум мощности 3-секундных окон в простое, Вт. */
    var noise3 = 0.0; private set
    /** Температура аккумулятора за время замера, °C (мин., макс.). */
    var tempRange: Pair<Double, Double>? = null; private set

    private var slope = 0.0
    private var intercept = 0.0
    private var usedIdle: List<Int> = emptyList()

    private fun mid(i: Int) = (blocks[i].t0 + blocks[i].t1) / 2000.0

    /** Опорная мощность простоя в середине блока i, Вт; null — простоя недостаточно. */
    fun idleRef(i: Int): Double? = if (usedIdle.size < 2) null else intercept + slope * mid(i)

    /**
     * Скорость счётчика (1 — c1, 2 — c2, 3 — c3) в единицах в секунду по окну блока [t0 + skip, t1),
     * тому же, по которому считается мощность; null — счётчиков в показаниях нет (отчёты).
     */
    fun rate(i: Int, which: Int): Double? {
        val b = blocks[i]
        fun c(m: MeterSample) = when (which) { 1 -> m.c1; 2 -> m.c2; else -> m.c3 }
        val w = samples.filter { it.tMs >= b.t0 + skipMs && it.tMs < b.t1 && c(it) != null }
        if (w.size < 2) return null
        val dt = (w.last().tMs - w.first().tMs) / 1000.0
        return if (dt <= 0) null else (c(w.last())!! - c(w.first())!!) / dt
    }

    /** Размах 3-секундных окон блока больше половины прироста и больше 5·σ₃ — всплеск внутри блока. */
    fun unstable(i: Int, ref: Double): Boolean {
        val sp = subPower[i]; if (sp.size < 3) return false
        val inc = sp.average() - ref
        return inc > 0 && sp.max() - sp.min() > maxOf(0.5 * inc, 5 * noise3)
    }

    init {
        val meas = samples.filter { smp -> blocks.any { smp.tMs in it.t0 until it.t1 } }
        meas.mapNotNull { it.tempDeciC }.let { if (it.isNotEmpty()) tempRange = it.min() / 10.0 to it.max() / 10.0 }
        if (series.source == EnergySource.NONE) fatal.add("ни ток, ни счётчик заряда не обновляются достаточно часто")
        if (meas.any { it.plugged == true }) fatal.add("во время калибровки было подключено зарядное устройство")
        val screen = meas.mapNotNull { it.interactive }.distinct()
        if (screen.size > 1) fatal.add("экран включали или выключали во время замера (после первых 20 с)")
        val t = meas.map { it.tMs }
        // Пауза опроса до 2 с на результат почти не влияет (ток держит значение между обновлениями,
        // а мощность блока — среднее по ~120 показаниям): только предупреждение: при нагрузке обменом
        // короткие паузы опроса бывают и у годных калибровок.
        // Паузы ищутся только внутри блоков: в прогоне протоколов блоки одной конфигурации идут вперемежку
        // с блоками других, и промежуток между ними — не пауза опроса.
        val dts = blocks.flatMap { bl -> meas.filter { it.tMs in bl.t0 until bl.t1 }.map { it.tMs }.zipWithNext { a, b -> b - a } }
            .ifEmpty { t.zipWithNext { a, b -> b - a } }
        val long = dts.filter { it > 2000 }
        val short = dts.filter { it in 501..2000 }
        if (long.isNotEmpty()) fatal.add("опрос прерывался (${long.size} раз, до ${long.max() / 1000.0} с)")
        if (short.isNotEmpty()) warnings.add("опрос задерживался ${short.size} раз (до %.2f с) — на результат почти не влияет".format(short.max() / 1000.0))

        val idleIdx = blocks.indices.filter { blocks[it].kind == "idle" && blockPower[it] != null }
        fun fit(ids: List<Int>): Pair<Double, Double> {
            val slopes = ArrayList<Double>()
            for (a in ids) for (b in ids) if (mid(b) > mid(a)) slopes.add((blockPower[b]!! - blockPower[a]!!) / (mid(b) - mid(a)))
            val k = if (slopes.isEmpty()) 0.0 else median(slopes)
            return k to median(ids.map { blockPower[it]!! - k * mid(it) })
        }
        if (idleIdx.size < 3) fatal.add("недостаточно данных в блоках простоя (${idleIdx.size} из ${blocks.count { it.kind == "idle" }})")
        var used = idleIdx
        var (k, b0) = fit(used)
        val res = idleIdx.associateWith { blockPower[it]!! - (b0 + k * mid(it)) }
        val mad = 1.4826 * median(res.values.map { abs(it - median(res.values.toList())) })
        val idleMed = median(idleIdx.map { blockPower[it]!! })
        val workMed = median(blocks.indices.filter { blocks[it].kind != "idle" && blockPower[it] != null }.map { blockPower[it]!! })
        val lim = maxOf(3 * mad, 0.05 * abs(idleMed), 0.03 * maxOf(0.0, workMed - idleMed))
        val bad = if (idleIdx.size < 3) emptyList() else idleIdx.filter { abs(res.getValue(it)) > lim }
        if (bad.isNotEmpty()) {
            used = idleIdx - bad.toSet()
            val f = fit(used); k = f.first; b0 = f.second
            warnings.add("исключено блоков простоя с фоновой активностью: ${bad.size} из ${idleIdx.size}")
            if (bad.size * 3 > idleIdx.size) fatal.add("фоновая активность в простое слишком часто (${bad.size} из ${idleIdx.size} блоков)")
        }
        idleExcluded = bad
        usedIdle = used; slope = k; intercept = b0
        noise3 = median(idleIdx.filter { subPower[it].size >= 3 }.map { i ->
            val sp = subPower[i]; val m = sp.average(); sqrt(sp.sumOf { (it - m) * (it - m) } / (sp.size - 1)) })
    }

    fun header(): String = buildString {
        appendLine("Источник мощности: ${series.source.title}; ток обновляется ${MeterAnalysis.fmtMs(series.currentUpdateMs)}, " +
            "счётчик заряда ${MeterAnalysis.fmtMs(series.chargeUpdateMs)}")
        tempRange?.let { appendLine("Температура аккумулятора: %.1f–%.1f °C".format(it.first, it.second)) }
        appendLine("Шум простоя (СКО 3-секундных окон в блоках простоя): ±%.3f Вт".format(noise3))
    }

    companion object {
        fun median(x: List<Double>): Double = if (x.isEmpty()) 0.0 else
            x.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }

        fun sd(x: List<Double>): Double { val m = x.average(); return sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1)) }

        /** Выбросы: отклонение от медианы больше max(3·MAD, frac·|медиана|) или неположительное значение. */
        fun outliers(x: List<Double>, frac: Double = 0.10): List<Boolean> {
            val m = median(x); val d = 1.4826 * median(x.map { abs(it - m) })
            val l = maxOf(3 * d, frac * abs(m))
            return x.map { it <= 0 || abs(it - m) > l }
        }
    }
}
