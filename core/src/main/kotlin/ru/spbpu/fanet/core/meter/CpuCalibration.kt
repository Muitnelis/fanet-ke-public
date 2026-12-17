package ru.spbpu.fanet.core.meter

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Калибровка процессора: энергия умножения e_M и сложения e_A в поле и коэффициент r.
 *
 * Схема замера: циклы «простой — умножения — простой — сложения», в конце ещё один простой.
 * Из мощности блока вычитается опорный уровень простоя (BlockAnalysis: устойчивая прямая по всем
 * блокам простоя, учитывает дрейф: яркость, температура, заряд).
 *   e_X = (P_X − P_простой(t)) / (число операций X в секунду)
 *   r   = 2·e_M / ((s + 1)·e_A) − 2                    (формула (24) отчёта, s = 4)
 * Оценки по циклам сводятся устойчиво: цикл со всплеском внутри блока нагрузки или с выбросом e_M
 * либо e_A (больше max(3·MAD, 10 %) от медианы) отбрасывается; результат действителен, если осталось
 * не меньше 3 циклов; точность — стандартная ошибка e_M и e_A не больше 10 %.
 *
 * после блока умножений идёт блок умножений в поле P-256 («mulp»): e_Mp — прямой замер энергии умножения
 * P-256 и её отношение к e_M (κ_Mp по энергии) для сравнения с κ_Mp модели (22) и с отношением по времени.
 * На годность калибровки e_Mp не влияет (старые отчёты без этого блока разбираются как раньше).
 *
 * в цикле ещё блоки операций (OPS): функции сжатия SHA-256 и SHA-512, блок AES, расширение ключа AES и «пустой
 * протокол» (сообщения без криптографии) при n = 1 и 16. Для каждой — энергия по тем же правилам, κ_X = e_X / e_M
 * (по энергии — для уточнённой теории) и t_X / t_M (по времени — справочно: где они расходятся, мощность операции
 * отличается от мощности умножения). Пустой протокол даёт расходы программы: ν — на сообщение, ν₀ — на выполнение
 * (по двум точкам: 2 и 32 сообщения). На годность калибровки блоки операций не влияют.
 */
class CpuCalibration(
    samples: List<MeterSample>,
    val blocks: List<CalBlock>,
    /** Не учитывать начало каждого блока (переходный процесс), мс. */
    private val skipMs: Long = 3000,
    private val s: Int = 4,
) {
    private val ba = BlockAnalysis(samples, blocks, skipMs)
    val series get() = ba.series
    val fatal get() = ba.fatal
    val warnings get() = ba.warnings
    val subPower get() = ba.subPower
    val blockPower get() = ba.blockPower
    val idleExcluded get() = ba.idleExcluded
    val noise3 get() = ba.noise3
    val tempRange get() = ba.tempRange

    class Cycle(
        val index: Int,
        val pIdleM: Double, val pM: Double, val rateM: Double, val eM: Double,
        val pIdleA: Double, val pA: Double, val rateA: Double, val eA: Double,
    ) {
        /**
         * годность — по элементам, а не циклом: e_M цикла (блок умножений) и e_A (блок сложений) отбраковываются
         * отдельно; умножения P-256, операции, пустой протокол, вспышки — каждый своим отсевом, независимо от e_M и e_A
         * цикла (раньше всплеск в сложениях выбрасывал и годные умножения P-256 и операции этого цикла).
         */
        var usedM = true
        var usedA = true
        var reasonM = ""
        var reasonA = ""
        /** Цикл годен целиком (для таблиц): и e_M, и e_A. */
        val used get() = usedM && usedA
        val reason get() = listOfNotNull(reasonM.takeIf { it.isNotEmpty() }?.let { "e_M — $it" }, reasonA.takeIf { it.isNotEmpty() }?.let { "e_A — $it" }).joinToString("; ")
        /** Блок умножений P-256 этого цикла: мощность, скорость, энергия умножения. */
        var pMp: Double? = null; var rateMp: Double? = null; var eMp: Double? = null; var pIdleMp: Double? = null
        /** Блок вспышек умножений: скорость во вспышке (по времени вспышек), энергия умножения. */
        var burst: DoubleArray? = null
        var usedMp = true
        /** Блоки операций этого цикла: вид → (мощность, опорный простой, скорость, энергия на операцию). */
        val ops = LinkedHashMap<String, DoubleArray>()
        val opsUnstable = HashSet<String>()
    }

    /** Итог по операции: энергия (Дж), СКО, стандартная ошибка, отношение времени к умножению, число циклов. */
    class OpStat(val kind: String, val e: Double, val sd: Double, val rse: Double, val timeRatio: Double, val count: Int)

    val cycles = ArrayList<Cycle>()
    /** Годных замеров умножений (e_M по циклам) и сложений (e_A). */
    var goodM = 0; private set
    var goodA = 0; private set
    /**
     * что ещё неточно — для адаптивных добавочных циклов (в них — только блоки неточных параметров): «add» (e_A),
     * «mulp» (e_Mp), «ops» (малые операции), «null» (ν), «burst» (множитель вспышек), «lock» (e_M).
     */
    fun needs(opsWanted: Boolean, nullWanted: Boolean, targetEm: Double): Set<String> {
        val n = LinkedHashSet<String>()
        if ((eMrse ?: 1.0) > targetEm) n.add("lock")
        if (goodA < 4 || (eArse ?: 1.0) > precisionLimitA) n.add("add")
        if (mpCount < 3 || (eMpRse ?: 1.0) > 0.10) n.add("mulp")
        if (opsWanted && OP_KINDS_SMALL.any { k -> ops[k]?.let { it.rse > 0.20 || it.count < 2 } ?: true }) n.add("ops")
        if (nullWanted && listOf("null1", "null16").any { k -> ops[k]?.let { it.rse > 0.20 || it.count < 2 } ?: true }) n.add("null")
        if ((burst?.getOrNull(3) ?: 0.0) < 2.0) n.add("burst")
        return n
    }
    /** E_M по циклам и по чередованию (Дж, относительная стандартная ошибка); в расчёт — с меньшей ошибкой. */
    val eMCycles: Double?
    val eMCyclesRse: Double?
    val eMLock: Double?
    val eMLockRse: Double?
    val lockCount: Int
    var lockAll: List<Double> = emptyList(); private set
    /** Энергия умножения во вспышках как в протоколе (Дж), её стандартная ошибка (доля), пар, скорость во вспышках. */
    /** DH как в протоколе: вид → [энергия выполнения, Дж; стандартная ошибка (доля); пар; выполнений в секунду]. */
    val dhProto = LinkedHashMap<String, DoubleArray>()
    val eMFromLock: Boolean
    val eM: Double?
    val eA: Double?
    val eMsd: Double?
    val eAsd: Double?
    val r: Double?
    val rLow: Double?
    val rHigh: Double?
    /** Относительная стандартная ошибка среднего по циклам (СКО / √n / среднее). */
    val eMrse: Double?
    val eArse: Double?
    /** Умножение в поле P-256: энергия, СКО, стандартная ошибка; отношение времени умножений P-256 и 2²⁵⁵ − 19. */
    val eMp: Double?
    val eMpSd: Double?
    val eMpRse: Double?
    val mpTimeRatio: Double?
    val mpCount: Int
    /** Операции: вид блока → итог. */
    val ops: Map<String, OpStat>
    /** Расходы программы в умножениях (по пустому протоколу): ν₀ — на выполнение, ν — на сообщение; по энергии и по времени. */
    val nu: Pair<Double, Double>? get() = nuOf(false)
    val nuTime: Pair<Double, Double>? get() = nuOf(true)
    private fun nuOf(time: Boolean): Pair<Double, Double>? {
        val a = ops["null1"] ?: return null; val b = ops["null16"] ?: return null; val m = eM ?: return null
        val ea = if (time) a.timeRatio else a.e / m; val eb = if (time) b.timeRatio else b.e / m
        val nu = (eb - ea) / (NULL_MSGS16 - NULL_MSGS1)
        return (ea - NULL_MSGS1 * nu) to nu
    }
    /** κ_Mp модели (22) при измеренном r. */
    val kappaMpModel: Double? get() = r?.let { Kappa.of(it)["Mp"] }
    /** Порог точности: стандартная ошибка e_M и e_A не больше 10 %. */
    val precisionLimit = 0.10
    /**
     * Сложение e_A — доли процента энергии протоколов, для него хватает ±25 %.
     */
    val precisionLimitA = 0.25
    val precisionOk: Boolean get() = eMrse != null && eArse != null && eMrse <= precisionLimit && eArse <= precisionLimitA

    fun rOf(em: Double, ea: Double) = 2 * em / ((s + 1) * ea) - 2

    companion object {
        /** Малые операции (κ один раз на телефон). */
        val OP_KINDS_SMALL = listOf("h256", "h512", "aes", "ke", "enc", "rng")
        /** Блоки операций: вид → (название, ключ операции модели или null для пустого протокола). */
        val OPS = linkedMapOf("h256" to "функция сжатия SHA-256", "h512" to "функция сжатия SHA-512", "aes" to "блок AES-128",
            "ke" to "расширение ключа AES-128 (с созданием шифра)", "enc" to "кодирование элемента поля (32 байта ↔ число)",
            "rng" to "ПДСЧ: 32 случайных байта", "null1" to "пустой протокол, 1 партнёр", "null16" to "пустой протокол, 16 партнёров")
        val OP_KEYS = mapOf("h256" to "H256", "h512" to "H512", "aes" to "AES", "ke" to "KE", "enc" to "C", "rng" to "R")
        /** Сообщений узла Z за выполнение пустого протокола при n = 1 и 16 (отправка и приём на каждого партнёра). */
        const val NULL_MSGS1 = 2.0
        const val NULL_MSGS16 = 32.0
        /**
         * Вспышки умножений: BURST_OPS умножений, затем пауза BURST_PAUSE_MS — как вычисления узла в протоколе
         * между сообщениями. На стенде узлы считают в несколько раз медленнее, чем при непрерывной нагрузке
         * калибровки (частота процессора при коротких вспышках ниже) — отсюда множитель времени для расчёта длительности.
         */
        const val BURST = "mulb"
        const val BURST_OPS = 10_000
        const val BURST_PAUSE_MS = 100L
        /** E_M чередованием «простой — умножения» короткими блоками (медленный фон вычитается). */
        const val LOCK_IDLE = "lk_idle"
        const val LOCK_MUL = "lk_mul"
        /**
         * DH как в протоколе — вычисления узла Y при n = 1 тем же кодом, что на стенде (прогон по записи, как
         * «без радио»: ключ, скалярные умножения, подпись и её проверка, выделение памяти), и отдельно одно скалярное
         * умножение X25519. Чередование с простоем. Энергия выполнения сравнивается с расчётом V·e_M: отношение — множитель
         * k_DH (подпись, проверка, выделение памяти, которых нет в калибровке умножений).
         */
        const val DH_IDLE = "dh_idle"
        const val DH25 = "dh25519"
        const val DHP = "dhp256"
        const val X25 = "x25519"
        /** Части DH по отдельности — подпись и проверка Ed25519, скалярное умножение P-256, подпись и проверка ECDSA. */
        const val ED_SIGN = "ed_sign"
        const val ED_VER = "ed_verify"
        const val P_MUL = "p_mul"
        const val P_SIGN = "p_sign"
        const val P_VER = "p_verify"
        val DH_KINDS = listOf(DH25, DHP, X25, ED_SIGN, ED_VER, P_MUL, P_SIGN, P_VER)
    }

    init {
        fun median(x: List<Double>) = BlockAnalysis.median(x)
        fun idleAround(i: Int) = ba.idleRef(i)
        var idx = 0
        var i = 0
        while (i < blocks.size) {
            if (blocks[i].kind == "mul") {
                val j = (i + 1 until blocks.size).firstOrNull { blocks[it].kind == "add" }
                if (j != null) {
                    val pm = blockPower[i]; val pa = blockPower[j]; val im = idleAround(i); val ia = idleAround(j)
                    val bm = blocks[i]; val bAdd = blocks[j]
                    // Скорость — по окну мощности, иначе — по всему блоку
                    val rm = ba.rate(i, 1) ?: (bm.ops * 1000.0 / (bm.t1 - bm.t0))
                    val ra = ba.rate(j, 1) ?: (bAdd.ops * 1000.0 / (bAdd.t1 - bAdd.t0))
                    if (pm != null && pa != null && im != null && ia != null && rm > 0 && ra > 0) {
                        idx++
                        val c = Cycle(idx, im, pm, rm, (pm - im) / rm, ia, pa, ra, (pa - ia) / ra)
                        // Стабильность блоков нагрузки: всплеск внутри блока — цикл не учитывается
                        if (ba.unstable(i, im)) { c.usedM = false; c.reasonM = "всплеск внутри блока" }
                        if (ba.unstable(j, ia)) { c.usedA = false; c.reasonA = "всплеск внутри блока" }
                        val kp = (i + 1 until j).firstOrNull { blocks[it].kind == "mulp" }
                        if (kp != null) {
                            val pp = blockPower[kp]; val ip = idleAround(kp); val bp = blocks[kp]
                            val rp = ba.rate(kp, 1) ?: (bp.ops * 1000.0 / (bp.t1 - bp.t0))
                            if (pp != null && ip != null && rp > 0) {
                                c.pMp = pp; c.pIdleMp = ip; c.rateMp = rp; c.eMp = (pp - ip) / rp
                                if (ba.unstable(kp, ip)) c.usedMp = false
                            }
                        }
                        // Блоки операций — до следующего блока умножений
                        val end = (j + 1 until blocks.size).firstOrNull { blocks[it].kind == "mul" } ?: blocks.size
                        for (k in i + 1 until end) {
                            val kind = blocks[k].kind
                            if (kind == BURST) {
                                val pk = blockPower[k]; val ik = idleAround(k); val bk = blocks[k]
                                // Скорость во вспышках от мощности не зависит — берётся всегда; мощность вспышек по природе
                                // неровная, энергия — только если блок ровный
                                if (bk.ops > 0 && bk.busyMs > 0)
                                    c.burst = doubleArrayOf(bk.ops * 1000.0 / bk.busyMs,
                                        if (pk != null && ik != null && !ba.unstable(k, ik)) (pk - ik) / (bk.ops * 1000.0 / (bk.t1 - bk.t0)) else Double.NaN)
                                continue
                            }
                            if (kind !in OPS) continue
                            val pk = blockPower[k]; val ik = idleAround(k); val bk = blocks[k]
                            val rk = ba.rate(k, 1) ?: (bk.ops * 1000.0 / (bk.t1 - bk.t0))
                            if (pk != null && ik != null && rk > 0) {
                                c.ops[kind] = doubleArrayOf(pk, ik, rk, (pk - ik) / rk)
                                if (ba.unstable(k, ik)) c.opsUnstable.add(kind)
                            }
                        }
                        cycles.add(c)
                    }
                    i = j
                }
            }
            i++
        }
        // Устойчивое сведение по циклам: отклонение больше max(3·MAD, 10 % медианы) — цикл отбрасывается
        if (cycles.isNotEmpty()) {
            fun outliers(x: List<Double>) = BlockAnalysis.outliers(x)
            val oM = outliers(cycles.map { it.eM }); val oA = outliers(cycles.map { it.eA })
            cycles.forEachIndexed { n, c ->
                if (c.usedM && oM[n]) { c.usedM = false; c.reasonM = "выброс" }
                if (c.usedA && oA[n]) { c.usedA = false; c.reasonA = "выброс" } }
        }
        val withMp = cycles.filter { it.eMp != null }
        if (withMp.isNotEmpty()) {
            val o = BlockAnalysis.outliers(withMp.map { it.eMp!! })
            withMp.forEachIndexed { n, c -> if (o[n]) c.usedMp = false }
        }
        val okMp = withMp.filter { it.usedMp }
        if (okMp.size >= 2) {
            eMp = okMp.map { it.eMp!! }.average(); eMpSd = BlockAnalysis.sd(okMp.map { it.eMp!! })
            eMpRse = eMpSd / sqrt(okMp.size.toDouble()) / eMp
            mpTimeRatio = okMp.map { it.rateM / it.rateMp!! }.average()
            mpCount = okMp.size
        } else { eMp = null; eMpSd = null; eMpRse = null; mpTimeRatio = null; mpCount = 0 }
        val opStats = LinkedHashMap<String, OpStat>()
        for (kind in OPS.keys) {
            val w = cycles.filter { it.ops.containsKey(kind) && kind !in it.opsUnstable }
            if (w.size < 2) continue
            val o = BlockAnalysis.outliers(w.map { it.ops.getValue(kind)[3] })
            val g = w.filterIndexed { n, _ -> !o[n] }
            if (g.size < 2) continue
            val es = g.map { it.ops.getValue(kind)[3] }
            val m = es.average(); val sdv = BlockAnalysis.sd(es)
            opStats[kind] = OpStat(kind, m, sdv, sdv / sqrt(g.size.toDouble()) / Math.abs(m), g.map { it.rateM / it.ops.getValue(kind)[2] }.average(), g.size)
        }
        this.ops = opStats
        val okM = cycles.filter { it.usedM }; val okA = cycles.filter { it.usedA }
        val ok = cycles.filter { it.used }
        val dropped = cycles.count { !it.used }
        if (dropped > 0) warnings.add("отброшены отдельные замеры циклов: " +
            cycles.filter { !it.used }.joinToString { "№${it.index} (${it.reason})" } + "; остальные замеры этих циклов учтены")
        goodA = okA.size; goodM = okM.size
        fun sd(x: List<Double>) = BlockAnalysis.sd(x)
        // E_M чередованием — разность соседних блоков «умножения» и «простой» (до и после)
        val lk = ArrayList<Double>()
        for ((i, b) in blocks.withIndex()) {
            if (b.kind != LOCK_MUL) continue
            val before = (i - 1 downTo 0).firstOrNull { blocks[it].kind == LOCK_IDLE }
            val after = (i + 1 until blocks.size).firstOrNull { blocks[it].kind == LOCK_IDLE }
            val ps = listOfNotNull(before, after).mapNotNull { blockPower[it] }
            val pm = blockPower[i]; val rate = b.ops * 1000.0 / (b.t1 - b.t0)
            if (pm != null && ps.isNotEmpty() && rate > 0) lk.add((pm - ps.average()) / rate)
        }
        lockAll = lk
        val lkOk = if (lk.size >= 4) { val o = BlockAnalysis.outliers(lk); lk.filterIndexed { n, _ -> !o[n] } } else lk
        if (lkOk.size >= 4) { val m = lkOk.average(); val sdv = sd(lkOk); eMLock = m; eMLockRse = sdv / sqrt(lkOk.size.toDouble()) / m; lockCount = lkOk.size }
        else { eMLock = null; eMLockRse = null; lockCount = 0 }
        // Годность: e_A — не меньше 3 замеров; e_M — по чередованию (не меньше 4 пар) или не меньше 3 циклов
        if (okA.size < 3) fatal.add("годных замеров сложений меньше трёх (${okA.size} из ${cycles.size})")
        if (okM.size < 3 && lockCount < 4) fatal.add("годных замеров умножений меньше трёх (${okM.size} из ${cycles.size}) и чередования нет")
        if ((okM.size >= 2 || (eMLock != null && eMLock > 0)) && okA.size >= 2) {
            eMCycles = if (okM.size >= 2) okM.map { it.eM }.average() else null; eA = okA.map { it.eA }.average()
            eMCyclesRse = if (okM.size >= 2) sd(okM.map { it.eM }) / sqrt(okM.size.toDouble()) / eMCycles!! else null
            // В расчёт — e_M с меньшей стандартной ошибкой: по циклам или по чередованию
            val useLock = eMLock != null && eMLockRse != null && eMLock > 0 && (eMCyclesRse == null || eMLockRse < eMCyclesRse)
            eMFromLock = useLock
            eM = if (useLock) eMLock!! else eMCycles!!
            eMrse = if (useLock) eMLockRse!! else eMCyclesRse!!
            eMsd = eMrse * eM * sqrt(if (useLock) lockCount.toDouble() else okM.size.toDouble()); eAsd = sd(okA.map { it.eA })
            eArse = eAsd / sqrt(okA.size.toDouble()) / eA
            r = rOf(eM, eA)
            val rs = okA.map { rOf(eM, it.eA) }
            rLow = rs.min(); rHigh = rs.max()
            // Снижение частоты: скорость умножений в последнем цикле заметно ниже, чем в первом
            val r0 = cycles.first().rateM; val r1 = cycles.last().rateM
            if (r1 < 0.85 * r0) warnings.add("скорость умножений снизилась на %.0f %% к концу замера (нагрев, снижение частоты)".format(100 * (1 - r1 / r0)))
        } else { eM = null; eA = null; eMsd = null; eAsd = null; r = null; rLow = null; rHigh = null; eMrse = null; eArse = null
            eMCycles = null; eMCyclesRse = null; eMFromLock = false }
        // DH как в протоколе — энергия одного выполнения (Дж) по разности с соседними блоками простоя
        for (kind in DH_KINDS) {
            val es = ArrayList<Double>()
            for ((i, b) in blocks.withIndex()) {
                if (b.kind != kind) continue
                val before = (i - 1 downTo 0).firstOrNull { blocks[it].kind == DH_IDLE }
                val after = (i + 1 until blocks.size).firstOrNull { blocks[it].kind == DH_IDLE }
                val ps = listOfNotNull(before, after).mapNotNull { blockPower[it] }
                val pm = blockPower[i]; val rate = b.ops * 1000.0 / (b.t1 - b.t0)
                if (pm != null && ps.isNotEmpty() && rate > 0) es.add((pm - ps.average()) / rate)
            }
            val ok = if (es.size >= 4) { val o = BlockAnalysis.outliers(es); es.filterIndexed { n, _ -> !o[n] } } else es
            if (ok.size >= 2) dhProto[kind] = doubleArrayOf(ok.average(), BlockAnalysis.sd(ok) / sqrt(ok.size.toDouble()) / Math.abs(ok.average()), ok.size.toDouble(),
                blocks.filter { it.kind == kind }.let { l -> l.sumOf { it.ops } * 1000.0 / l.sumOf { it.t1 - it.t0 }.coerceAtLeast(1) })
        }
        for (n in series.notes) warnings.add(n)
    }

    val valid get() = fatal.isEmpty()

    /** Работа программы на сообщение (MsgCost): секунд на сообщение и выполнений в замере; задаёт вызывающий. */
    var msgCost: Pair<Double, Int>? = null

    /** То же в умножениях по времени (t / t_M при непрерывной нагрузке). */
    val nuMsg: Double? get() = msgCost?.let { (t, _) -> cycles.filter { it.usedM }.map { it.rateM }.takeIf { it.isNotEmpty() }?.average()?.let { t * it } }

    /** Вспышки: (t_M во вспышках / t_M непрерывно, e_M во вспышках / e_M, скорость во вспышках, циклов) или null. */
    val burst: DoubleArray? get() {
        // Скорость во вспышках от мощности не зависит — все циклы со вспышками, и отброшенные по энергии;
        // вспышки только в двух циклах, и при одном отброшенном множитель пропадал
        val w = cycles.filter { it.burst != null }
        if (w.isEmpty()) return null
        val slow = w.map { it.rateM / it.burst!![0] }; val e = w.filter { it.usedM }.map { it.burst!![1] / it.eM }.filter { !it.isNaN() }
        return doubleArrayOf(slow.average(), if (e.isEmpty()) Double.NaN else e.average(), w.map { it.burst!![0] }.average(), w.size.toDouble(),
            if (w.size > 1) BlockAnalysis.sd(slow) / Math.sqrt(w.size.toDouble()) else Double.NaN)
    }

    fun summary(): String = buildString {
        append(ba.header())
        appendLine("Циклы (мощность — Вт, скорость — млн операций в секунду, энергия — мкДж для M, нДж для A):")
        appendLine("  №  P_пр   P_M    v_M    e_M     P_пр   P_A    v_A     e_A     r     учтён")
        for (c in cycles) appendLine("  %d  %.3f  %.3f  %.3f  %.4f  %.3f  %.3f  %.2f  %.2f  %.2f  %s".format(
            c.index, c.pIdleM, c.pM, c.rateM / 1e6, c.eM * 1e6, c.pIdleA, c.pA, c.rateA / 1e6, c.eA * 1e9, rOf(c.eM, c.eA),
            if (c.used) "да" else "нет"))
        if (eM != null && eA != null && r != null) {
            appendLine("e_M = %.4f ± %.4f мкДж (среднее ± СКО по ${if (eMFromLock) "парам чередования" else "циклам"}; стандартная ошибка %.1f %%)".format(eM * 1e6, (eMsd ?: 0.0) * 1e6, 100 * (eMrse ?: 0.0)))
            appendLine("e_A = %.2f ± %.2f нДж (стандартная ошибка %.1f %%)".format(eA * 1e9, (eAsd ?: 0.0) * 1e9, 100 * (eArse ?: 0.0)))
            appendLine("e_A / e_M = %.4f (κ_A в модели)".format(eA / eM))
            appendLine("r = %.2f (по циклам от %.2f до %.2f; модель: 1 ≤ r ≤ w = 64)".format(r, rLow, rHigh))
        }
        if (cycles.any { it.eMp != null }) {
            appendLine("Умножения в поле P-256 (мощность — Вт, скорость — млн умножений в секунду, энергия — мкДж):")
            appendLine("  №  P_пр   P_Mp   v_Mp   e_Mp    учтён")
            for (c in cycles) if (c.eMp != null) appendLine("  %d  %.3f  %.3f  %.3f  %.4f  %s".format(
                c.index, c.pIdleMp, c.pMp, c.rateMp!! / 1e6, c.eMp!! * 1e6, if (c.used && c.usedMp) "да" else "нет"))
            if (eMp != null && eM != null) {
                appendLine("e_Mp = %.4f ± %.4f мкДж (стандартная ошибка %.1f %%, учтено %d)".format(eMp * 1e6, (eMpSd ?: 0.0) * 1e6, 100 * (eMpRse ?: 0.0), mpCount))
                appendLine("e_Mp / e_M = %.2f (κ_Mp по энергии); по времени %.2f; в модели (22) при r = %.2f κ_Mp = %.2f".format(
                    eMp / eM, mpTimeRatio ?: 0.0, r ?: 0.0, kappaMpModel ?: 0.0))
            } else appendLine("e_Mp: недостаточно годных блоков")
        }
        if (ops.isNotEmpty() && eM != null) {
            val k = r?.let { Kappa.of(it) }
            appendLine("Операции (энергия на операцию; κ = e_X / e_M — по энергии; по времени t_X / t_M — справочно):")
            for ((kind, st) in ops) {
                val key = OP_KEYS[kind] ?: continue
                appendLine("κ_%s = %.3g по энергии ± %.0f %%; по времени %.3g; по (22) %.3g — %s, e = %.3g мкДж, учтено %d".format(
                    key, st.e / eM, 100 * st.rse, st.timeRatio, k?.get(key) ?: 0.0, OPS[kind], st.e * 1e6, st.count))
            }
            ops["null1"]?.let { appendLine("Пустой протокол, 1 партнёр (2 сообщения): %.4g мкДж на выполнение (%.3g умножений) ± %.0f %%".format(it.e * 1e6, it.e / eM, 100 * it.rse)) }
            ops["null16"]?.let { appendLine("Пустой протокол, 16 партнёров (32 сообщения): %.4g мкДж на выполнение (%.3g умножений) ± %.0f %%".format(it.e * 1e6, it.e / eM, 100 * it.rse)) }
            nu?.let { (n0, n1) -> appendLine("ν₀ = %.3g умножений на выполнение; ν = %.3g умножений на сообщение (по энергии)".format(n0, n1) +
                (nuTime?.let { (t0, t1) -> "; по времени ν₀ %.3g, ν %.3g".format(t0, t1) } ?: "")) }
        }
        if (dhProto.isNotEmpty()) {
            val nm = mapOf(DH25 to "DH Curve25519, узел Y, n = 1", DHP to "DH P-256, узел Y, n = 1", X25 to "одно скалярное умножение X25519",
                ED_SIGN to "подпись Ed25519 (44 байта)", ED_VER to "проверка подписи Ed25519", P_MUL to "скалярное умножение P-256 (с переходом к аффинным)",
                P_SIGN to "подпись ECDSA P-256 (76 байт)", P_VER to "проверка подписи ECDSA P-256")
            for ((k, v) in dhProto) {
                val sb = StringBuilder("DH как в протоколе — ${nm[k]}: ")
                sb.append("%.1f мкДж на выполнение, стандартная ошибка %.1f %%, = %.0f умножений (E / e_M); учтено %d пар; %.1f выполнений/с".format(
                    v[0] * 1e6, 100 * v[1], v[0] / (eM ?: Double.NaN), v[2].toInt(), v[3]))
                appendLine(sb.toString().replace('.', ','))
            }
        }
        if (eMLock != null) appendLine(("e_M чередованием «простой — умножения» (%d пар блоков): %.4f мкДж, стандартная ошибка %.1f %%; " +
            "по циклам: %.4f мкДж, %.1f %% — в расчёт идёт %s").format(lockCount, eMLock * 1e6, 100 * (eMLockRse ?: 0.0),
            (eMCycles ?: 0.0) * 1e6, 100 * (eMCyclesRse ?: 0.0), if (eMFromLock) "чередование" else "по циклам").replace('.', ','))
        else if (lockAll.isNotEmpty()) appendLine("e_M чередованием: мало годных пар (${lockAll.size}) — в расчёт идёт e_M по циклам")
        burst?.let { b -> appendLine(("Вспышки умножений (%d умножений, пауза %d мс): скорость %.3f млн/с — медленнее непрерывной в %.2f раза " +
            "± %.2f (множитель времени вычислений в протоколе); энергия умножения %.2f e_M; учтено %d").format(
            BURST_OPS, BURST_PAUSE_MS, b[2] / 1e6, b[0], b[4], b[1], b[3].toInt()).replace('.', ',')) }
        msgCost?.let { (t, runs) -> nuMsg?.let { nm -> appendLine(("Работа программы на сообщение: %.1f мкс = %.0f умножений по времени " +
            "(ν_с; петля через сетевой стек телефона, %d выполнений)").format(t * 1e6, nm, runs).replace('.', ',')) } }
        for (w in warnings) appendLine("Примечание: $w")
        for (f in fatal) appendLine("КАЛИБРОВКА НЕДЕЙСТВИТЕЛЬНА: $f")
        appendLine("ИТОГ: " + when {
            !valid -> "повторите калибровку"
            !precisionOk -> "точность недостаточна (стандартная ошибка e_M больше %.0f %% или e_A больше %.0f %%) — повторите калибровку".format(100 * precisionLimit, 100 * precisionLimitA)
            else -> "калибровка годная"
        })
    }
}
