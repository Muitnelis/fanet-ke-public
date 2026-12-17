package ru.spbpu.fanet.core.meter

import kotlin.math.sqrt

/**
 * Калибровка обмена по Wi-Fi: энергия передачи бита e_бит и энергия сообщения e_с (формула (1) отчёта:
 * E_обм = e_бит·b + e_с·N_с, b и N_с — переданные и принятые биты и сообщения).
 *
 * Цикл блоков: простой — передача — простой — приём — простой — сообщения 20/с — простой — 10/с — простой — 5/с —
 * простой — 2/с; в конце простой (10 и 5 обменов/с —, для проверки формы зависимости e_с от темпа). Сообщения — по 72 байта (как сообщение парного протокола, 576 бит) с ответом
 * партнёра того же размера: за один обмен узел передаёт и принимает по одному сообщению.
 *   e_бит,пер = (P_пер − P_пр) / (бит/с передачи),  e_бит,пр = (P_пр.д − P_пр) / (бит/с приёма),
 *   e_бит    = (e_бит,пер + e_бит,пр) / 2  (в модели одна величина для переданных и принятых бит),
 *   e_с(R)   = (P_сообщ − P_пр − e_бит · бит/с) / (сообщений/с)  при темпе R = 20 и 2 обмена в секунду.
 * Опорный уровень простоя, отбор блоков и циклов — как в калибровке процессора (BlockAnalysis).
 * Если известна энергия умножения e_M этого телефона, вычисляются ρ = e_бит/e_M и σ = e_с/e_M.
 */
class NetCalibration(
    samples: List<MeterSample>,
    val blocks: List<CalBlock>,
    /** E_M этого телефона из калибровки процессора, Дж (для ρ и σ); null — неизвестна. */
    val eM: Double? = null,
    skipMs: Long = 3000,
) {
    private val ba = BlockAnalysis(samples, blocks, skipMs)
    val fatal get() = ba.fatal
    val warnings get() = ba.warnings
    val tempRange get() = ba.tempRange

    /** Оценки одной величины по циклам. */
    class Quantity(val name: String, val unit: String, val scale: Double, val limit: Double) {
        val values = ArrayList<Double>()
        /** Фактический темп блока, сообщений в секунду у узла (для блоков сообщений). */
        val rates = ArrayList<Double>()
        val used = ArrayList<Boolean>()
        val reasons = ArrayList<String>()
        var mean: Double? = null; var sd: Double? = null; var rse: Double? = null
        val ok get() = rse != null && rse!! <= limit
        fun finish() {
            val o = BlockAnalysis.outliers(values, 0.15)
            for (i in values.indices) if (used[i] && o[i]) { used[i] = false; reasons[i] = "выброс" }
            val v = values.filterIndexed { i, _ -> used[i] }
            if (v.size >= 2) { mean = v.average(); sd = BlockAnalysis.sd(v); rse = sd!! / sqrt(v.size.toDouble()) / mean!! }
        }
        fun usedCount() = used.count { it }
        /** Средний фактический темп по учтённым блокам, сообщений в секунду. */
        val rate: Double? get() = rates.filterIndexed { i, _ -> used.getOrElse(i) { false } }.takeIf { it.isNotEmpty() }?.average()
    }

    val eTx = Quantity("e_бит, передача", "нДж/бит", 1e9, 0.10)
    val eRx = Quantity("e_бит, приём", "нДж/бит", 1e9, 0.10)
    val eMsg20 = Quantity("e_с при 20 обменах/с", "мкДж", 1e6, 0.20)
    val eMsg10 = Quantity("e_с при 10 обменах/с", "мкДж", 1e6, 0.20)
    val eMsg5 = Quantity("e_с при 5 обменах/с", "мкДж", 1e6, 0.20)
    val eMsg2 = Quantity("e_с при 2 обменах/с", "мкДж", 1e6, 0.20)
    /** Обмены подряд без пауз (темп ограничен временем обмена, ≈ 100–300 обменов/с) —. */
    val eMsgMax = Quantity("e_с при максимальном темпе", "мкДж", 1e6, 0.20)
    /**
     * Пачки: телефон отправляет BURST сообщений подряд, не дожидаясь ответов, затем принимает BURST ответов —
     * как узел Z в протоколах (отправка всем партнёрам, затем приём). Темп ≈ 1000+ сообщ./с, как в непрерывных сериях
     * протоколов (у прежнего максимального темпа — ≈ 400 сообщ./с, и прогноз для протоколов был экстраполяцией).
     */
    val eMsgBurst = Quantity("e_с пачками", "мкДж", 1e6, 0.20)
    /** Вид блока → величина; 10 и 5 обменов/с —, максимальный темп —, пачки —. */
    val msgQuantities get() = linkedMapOf("msgburst" to eMsgBurst, "msgmax" to eMsgMax, "msg20" to eMsg20, "msg10" to eMsg10, "msg5" to eMsg5, "msg2" to eMsg2)

    class Row(val cycle: Int, val kind: String, val ref: Double, val p: Double, val rateBits: Double, val rateMsgs: Double, val e: Double)
    val rows = ArrayList<Row>()

    val eBit: Double? get() = if (eTx.mean != null && eRx.mean != null) (eTx.mean!! + eRx.mean!!) / 2 else null

    init {
        var cycle = 0
        var cycleBit: Double? = null
        for ((i, b) in blocks.withIndex()) {
            if (b.kind == "idle") continue
            if (b.kind == "send") cycle++
            val p = ba.blockPower[i] ?: continue
            val ref = ba.idleRef(i) ?: continue
            val dP = p - ref
            // Скорости — по окну мощности: данные, записанные в сокет, но ещё не переданные
            // к концу блока, иначе завышали бы скорость передачи
            val tx = ba.rate(i, 1); val rx = ba.rate(i, 2); val ms = ba.rate(i, 3)
            val bitsRate = if (tx != null && rx != null) 8.0 * (tx + rx) else 8.0 * (b.bytesTx + b.bytesRx) / b.sec
            val msgRate = ms ?: (b.msgs / b.sec)
            // Проверка «всплеска внутри блока» — только для блоков сообщений. При передаче и приёме мощность
            // внутри блока законно меняется вместе со скоростью Wi-Fi, и проверка отбрасывала годные блоки.
            // Выбросы передачи и приёма отсеиваются по циклам (отклонение от медианы).
            val unstable = b.kind.startsWith("msg") && ba.unstable(i, ref)
            fun put(q: Quantity, e: Double) { q.values.add(e); q.used.add(!unstable); q.reasons.add(if (unstable) "всплеск внутри блока" else "") }
            when {
                b.kind == "send" && b.bytesTx > 0 -> { val e = dP / bitsRate; put(eTx, e); rows.add(Row(cycle, b.kind, ref, p, bitsRate, 0.0, e)) }
                b.kind == "recv" && b.bytesRx > 0 -> {
                    val e = dP / bitsRate; put(eRx, e); rows.add(Row(cycle, b.kind, ref, p, bitsRate, 0.0, e))
                    cycleBit = eTx.values.lastOrNull()?.let { (it + e) / 2 } ?: e
                }
                b.kind.startsWith("msg") && b.msgs > 0 -> {
                    val e = (dP - (cycleBit ?: 0.0) * bitsRate) / msgRate
                    val q = msgQuantities[b.kind] ?: continue
                    put(q, e); q.rates.add(msgRate)
                    rows.add(Row(cycle, b.kind, ref, p, bitsRate, msgRate, e))
                }
            }
        }
        for (q in listOf(eTx, eRx) + msgQuantities.values) q.finish()
        // Минимум — 2 годных значения (по ним уже есть среднее и разброс); если меньше 3 — предупреждение.
        // При 3 циклах отбрасывание одного выброса оставляет 2 значения — такую калибровку браковать неправильно.
        if (eTx.usedCount() < 2 || eRx.usedCount() < 2) fatal.add("годных блоков передачи или приёма меньше двух")
        else if (eTx.usedCount() < 3 || eRx.usedCount() < 3) warnings.add("годных блоков передачи или приёма только два")
        if (eMsg20.usedCount() < 2 && eMsg2.usedCount() < 2) fatal.add("годных блоков сообщений меньше двух")
        for (n in ba.series.notes) warnings.add(n)
    }

    /** Модель сеанса по средним значениям темпов (SessionModel). */
    fun session(): SessionModel? = SessionModel.fit(msgQuantities.values.mapNotNull { q -> val m = q.mean; val r = q.rate; if (m != null && r != null) r to m else null })

    val valid get() = fatal.isEmpty()
    val precisionOk get() = eTx.ok && eRx.ok && (eMsg20.ok || eMsg2.ok)
    /** Можно заканчивать замер: годно, точность достаточна и по каждой основной величине не меньше 3 значений. */
    val enoughToStop get() = valid && precisionOk && eTx.usedCount() >= 3 && eRx.usedCount() >= 3 &&
        (eMsg20.usedCount() >= 3 || eMsg2.usedCount() >= 3)

    fun summary(): String = buildString {
        append(ba.header())
        appendLine("Блоки (мощность — Вт; скорость — Мбит/с или обменов/с):")
        appendLine("  цикл  вид     P_пр   P      скорость   оценка")
        for (r in rows) {
            val rate = if (r.kind.startsWith("msg")) "%.1f обм/с".format(r.rateMsgs / 2) else "%.1f Мбит/с".format(r.rateBits / 1e6)
            val est = if (r.kind.startsWith("msg")) "e_с = %.1f мкДж".format(r.e * 1e6) else "e_бит = %.2f нДж/бит".format(r.e * 1e9)
            appendLine("  %d     %-6s  %.3f  %.3f  %-10s %s".format(r.cycle, r.kind, r.ref, r.p, rate, est))
        }
        for (q in listOf(eTx, eRx) + msgQuantities.values.filter { it.values.isNotEmpty() }) {
            val dropped = q.used.indices.filter { !q.used[it] }
            val m = q.mean
            if (m != null) appendLine("%s = %.3f ± %.3f %s (стандартная ошибка %.1f %%, учтено %d из %d)%s".format(
                q.name, m * q.scale, (q.sd ?: 0.0) * q.scale, q.unit, 100 * (q.rse ?: 0.0), q.usedCount(), q.values.size,
                if (dropped.isEmpty()) "" else "; отброшены: " + dropped.joinToString { "№${it + 1} — ${q.reasons[it]}" }))
            else appendLine("${q.name}: недостаточно данных")
        }
        eMsgMax.rate?.let { appendLine("Максимальный темп обмена: %.1f сообщений/с (%.1f обменов/с)".format(it, it / 2)) }
        eMsgBurst.rate?.let { appendLine("Темп обмена пачками: %.1f сообщений/с".format(it)) }
        eBit?.let { appendLine("e_бит = %.3f нДж/бит (среднее передачи и приёма)".format(it * 1e9)) }
        val pts = msgQuantities.values.mapNotNull { q -> val m = q.mean; val r = q.rate; if (m != null && r != null) r to m else null }
        val sm = SessionModel.fit(pts)
        if (sm != null) append(sm.describe())
        else if (pts.size >= 2) appendLine("Модель сеанса: нужны не меньше трёх темпов обмена")
        if (eM != null) {
            appendLine("e_M (калибровка процессора) = %.4f мкДж".format(eM * 1e6))
            eBit?.let { appendLine("ρ = e_бит / e_M = %.4f".format(it / eM)) }
            eMsg20.mean?.let { appendLine("σ = e_с / e_M = %.0f (20 обменов/с)".format(it / eM)) }
            eMsg2.mean?.let { appendLine("σ = e_с / e_M = %.0f (2 обмена/с)".format(it / eM)) }
        } else appendLine("ρ и σ: нужна калибровка процессора на этом телефоне (e_M)")
        for (w in warnings) appendLine("Примечание: $w")
        for (f in fatal) appendLine("КАЛИБРОВКА НЕДЕЙСТВИТЕЛЬНА: $f")
        appendLine("ИТОГ: " + when {
            !valid -> "повторите калибровку"
            !precisionOk -> "точность недостаточна (e_бит — больше 10 %, e_с — больше 20 %) — повторите калибровку"
            else -> "калибровка годная"
        })
    }
}
