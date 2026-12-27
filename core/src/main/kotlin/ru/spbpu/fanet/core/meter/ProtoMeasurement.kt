package ru.spbpu.fanet.core.meter

import ru.spbpu.fanet.core.Counters
import kotlin.math.sqrt

/**
 * Калибровочные величины телефона (из калибровок процессора и сети), Дж.
 * eMsg20 / eMsg2 — энергия сообщения при 20 и 2 обменах в секунду (40 и 4 сообщения в секунду у узла).
 */
class Calib(
    val eM: Double, val eA: Double?,
    val eTx: Double?, val eRx: Double?,
    val eMsg20: Double?, val eMsg2: Double?,
    /** E_с при 10 и 5 обменах/с. */
    val eMsg10: Double? = null, val eMsg5: Double? = null,
    /** E_с при максимальном темпе и сам темп, сообщений в секунду. */
    val eMsgMax: Double? = null, val rateMax: Double? = null,
    /** Энергия умножения в поле P-256 по калибровке процессора. */
    val eMp: Double? = null,
    /** E_с при обмене пачками и темп, сообщений в секунду. */
    val eMsgBurst: Double? = null, val rateBurst: Double? = null,
    /** Скорость умножений в поле, умножений в секунду (калибровка процессора) — время вычислений для теории. */
    val vM: Double? = null,
    /** κ операций по энергии и по времени и расходы программы ν₀, ν в умножениях. */
    val kappaE: Map<String, Double> = emptyMap(), val kappaT: Map<String, Double> = emptyMap(),
    val nu0: Double? = null, val nu: Double? = null,
    /** Расходы программы по времени: ν₀ и ν в «умножениях по времени» (t / t_M). */
    val nu0T: Double? = null, val nuT: Double? = null,
    /**
     * Время обмена с ноутбуком после паузы g мс, с:
     * отправка после паузы и приём после паузы (без паузы ноутбука). Медианы, среднее по отчётам.
     */
    val rttUp: Map<Long, Double> = emptyMap(), val rttDown: Map<Long, Double> = emptyMap(),
    /**
     * Модель радиомодуля: σ — Дж на сообщение, ρ — Дж на бит, P — мощность бодрствования, Вт,
     * τ — тайм-аут засыпания, с, W — пробуждение, Дж, rtt — время обмена 72 байта с ответом ноутбука, с. null — калибровки нет.
     */
    val radio: DoubleArray? = null,
    /** Во сколько раз умножения во вспышках (как в протоколе) медленнее непрерывных. */
    val burstSlow: Double? = null,
    /** Работа программы на сообщение, умножений по времени. */
    val nuMsg: Double? = null,
    /** Добавка к доставке после тишины телефона, мс паузы → с. */
    val rxQuiet: Map<Long, Double> = emptyMap(),
    /** Энергия приёма после тишины сверх модели радиомодуля, мс паузы → Дж (калибровка радиомодуля). */
    val rxEnergy: Map<Long, Double> = emptyMap(),
    /** Во сколько раз умножения P-256 во вспышках медленнее непрерывных (калибровка процессора). */
    val burstSlowP: Double? = null,
) {
    /** R по (24) отчёта при s = 4. */
    val r: Double? get() = eA?.let { 2 * eM / (5 * it) - 2 }

    /** Калиброванные точки: сообщений в секунду у узла (2 на обмен) → e_с, по возрастанию темпа. */
    val msgPoints: List<Pair<Double, Double>> get() =
        listOfNotNull(eMsg2?.let { 4.0 to it }, eMsg5?.let { 10.0 to it }, eMsg10?.let { 20.0 to it }, eMsg20?.let { 40.0 to it },
            if (eMsgMax != null && rateMax != null) rateMax to eMsgMax else null,
            if (eMsgBurst != null && rateBurst != null) rateBurst to eMsgBurst else null).sortedBy { it.first }

    /** Модель сеанса по калиброванным точкам. */
    val session: SessionModel? by lazy { SessionModel.fit(msgPoints) }

}

/** Относительное энергопотребление операций (таблица 12 отчёта, формула (22)) при w = 64 и заданном r. */
object Kappa {
    fun of(r: Double): Map<String, Double> {
        val s = 4.0
        val nm = (s * s + s) * r + 2 * s * s + 2 * s
        fun k(nx: Double, np: Double) = (nx * r + np) / nm
        val mq = k(2 * s * s + s, 4 * s * s + 2 * s)
        val mp = k(s * s, 2 * s * s + 10 * s)
        return mapOf("M" to 1.0, "A" to k(0.0, 2 * s), "I" to 265.0, "Mp" to mp, "Ip" to 266 * mp, "Mq" to mq, "Aq" to k(0.0, 2 * s), "Iq" to 292 * mq,
            "H256" to k(0.0, 2296.0), "H512" to k(0.0, 2920.0), "AES" to k(0.0, 576.0), "KE" to k(0.0, 220.0))
    }
}

/**
 * Замер энергии протокола на телефоне: блоки «простой — серия выполнений протокола», как в калибровках.
 * В блоке proto: ops — число завершённых выполнений, bytesTx / bytesRx — полезные данные, msgs — сообщения узла.
 * Энергия одного выполнения E = (P − P_пр) / (выполнений в секунду) по каждому циклу; отбор циклов —
 * как для блоков сообщений калибровки сети. Прогноз модели (9): E = e_M·V + e_бит,пер·b_пер + e_бит,пр·b_пр + e_с·N_с,
 * V = Σ κ_X ν_X при r этого телефона, числа операций — из отдельного прогона с подсчётом (perRun).
 */
class ProtoMeasurement(
    samples: List<MeterSample>,
    val blocks: List<CalBlock>,
    /** Числа операций, бит и сообщений на одно выполнение (средние по прогону с подсчётом). */
    val perRun: Map<String, Double>?,
    val cal: Calib?,
    /** 0 — непрерывная серия; > 0 — одиночные выполнения с этим периодом, мс. */
    val periodMs: Long = 0,
    skipMs: Long = 3000,
    /** False — прогон вычислений без радио: сообщений нет, прогноз — только вычисления e_M·V. */
    val radio: Boolean = true,
) {
    private val ba = BlockAnalysis(samples, blocks, skipMs)
    val fatal get() = ba.fatal
    val warnings get() = ba.warnings

    class Row(val cycle: Int, val ref: Double, val p: Double, val runRate: Double, val msgRate: Double, val bitRate: Double, val e: Double, val used: Boolean, val why: String)
    val rows = ArrayList<Row>()
    var mean: Double? = null; private set
    var sd: Double? = null; private set
    var rse: Double? = null; private set
    var msgRate: Double? = null; private set
    var runRate: Double? = null; private set
    /** Среднее время одного выполнения у телефона, с. */
    var runSec: Double? = null; private set
    /** Из длительности выполнения: ожидание сообщений партнёров, с, и число ожиданий на выполнение. */
    var waitSec: Double? = null; private set
    var waitsPerRun: Double? = null; private set
    /** Ноутбук: вычисления всех виртуальных узлов на выполнение, с; время от сообщения телефона до ответа, с (среднее) и ответов на выполнение. */
    var peerBusySec: Double? = null; private set
    var peerReactSec: Double? = null; private set
    var peerReactsPerRun: Double? = null; private set
    /** Свои вычисления телефона на выполнение (длительность минус ожидание), с. */
    val ownSec: Double? get() { val r = runSec; val w = waitSec; return if (r != null && w != null) maxOf(0.0, r - w) else null }
    /** Часть ожидания, которую занимали ответы ноутбука (оценка сверху: не больше ожидания), с. */
    val peerPartSec: Double? get() { val w = waitSec ?: return null; val r = peerReactSec ?: return null; val k = peerReactsPerRun ?: return null
        return minOf(w, r * minOf(k, waitsPerRun ?: k)) }

    init {
        var cycle = 0
        val tmp = ArrayList<Row>()
        for ((i, b) in blocks.withIndex()) {
            if (b.kind != "proto") continue
            cycle++
            val p = ba.blockPower[i] ?: continue
            val ref = ba.idleRef(i) ?: continue
            val rr = ba.rate(i, 1) ?: (b.ops / b.sec)
            val br = ba.rate(i, 2) ?: (8.0 * (b.bytesTx + b.bytesRx) / b.sec)
            val mr = ba.rate(i, 3) ?: (b.msgs / b.sec)
            if (rr <= 0) continue
            // Проверка «всплеска внутри блока» для серий протокола не применяется: мощность внутри серии
            // законно меняется (вычисления и обмен чередуются), а проверка отбросила цикл DH, совпавший с соседним
            // с точностью 1,4 %. Выбросы отсеиваются по циклам.
            tmp.add(Row(cycle, ref, p, rr, mr, br, (p - ref) / rr, true, ""))
        }
        val o = BlockAnalysis.outliers(tmp.map { it.e }, 0.15)
        tmp.forEachIndexed { k, r -> rows.add(if (r.used && o[k]) Row(r.cycle, r.ref, r.p, r.runRate, r.msgRate, r.bitRate, r.e, false, "выброс") else r) }
        val u = rows.filter { it.used }
        if (u.size >= 2) {
            mean = u.map { it.e }.average(); sd = BlockAnalysis.sd(u.map { it.e }); rse = sd!! / sqrt(u.size.toDouble()) / mean!!
        }
        if (rows.isNotEmpty()) { msgRate = rows.map { it.msgRate }.average(); runRate = rows.map { it.runRate }.average() }
        val pb = blocks.filter { it.kind == "proto" && it.busyMs > 0 && it.ops > 0 }
        if (pb.isNotEmpty()) runSec = pb.sumOf { it.busyMs } / 1000.0 / pb.sumOf { it.ops }
        val pw = pb.filter { it.waits > 0 }
        if (pw.isNotEmpty()) { val ops = pw.sumOf { it.ops }.toDouble(); waitSec = pw.sumOf { it.waitUs } / 1e6 / ops; waitsPerRun = pw.sumOf { it.waits } / ops }
        val pp = pb.filter { it.peerReacts > 0 }
        if (pp.isNotEmpty()) { val ops = pp.sumOf { it.ops }.toDouble()
            peerBusySec = pp.sumOf { it.peerBusyUs } / 1e6 / ops
            peerReactSec = pp.sumOf { it.peerReactUs } / 1e6 / pp.sumOf { it.peerReacts }
            peerReactsPerRun = pp.sumOf { it.peerReacts } / ops }
        if (u.size < 2) fatal.add("годных серий меньше двух")
    }

    val valid get() = fatal.isEmpty()
    val precisionOk get() = rse != null && rse!! <= 0.10
    val enoughToStop get() = valid && precisionOk && rows.count { it.used } >= 3

    /**
     * Прогноз на одно выполнение, Дж (модель по коду — числа операций, подсчитанные при прогоне): вычисления + данные +
     * сообщения e_с·N_с + сеанс P_р·T_акт (модель сеанса; без неё связь не прогнозируется — калибровки).
     * T_акт: в непрерывной серии радиомодуль активен всё время — 1/(выполнений в секунду); при одиночных
     * выполнениях — время выполнения плюс хвост τ (не больше периода).
     */
    class Prediction(val v: Double, val comp: Double, val bits: Double?,
                     val msgsE: Double? = null, val sessionE: Double? = null, val tAct: Double? = null) {
        val comm get() = if (msgsE != null && sessionE != null) msgsE + sessionE else null
        val total get() = comm?.let { c -> bits?.let { comp + it + c } }
        /** Вычисления с измеренной e_Mp (только для протоколов на P-256). */
        var compMp: Double? = null
        val totalMp get() = compMp?.let { cm -> comm?.let { c -> bits?.let { cm + it + c } } }
    }

    val prediction: Prediction? get() {
        val c = cal ?: return null; val pr = perRun ?: return null
        val r = c.r ?: return null
        val k = Kappa.of(r)
        val v = k.entries.sumOf { (x, kx) -> kx * (pr[x] ?: 0.0) }
        // Вычисления с измеренной e_Mp: умножения и обращения P-256 — по e_Mp (обращение = 266 умножений), остальное — по модели
        val compMp = c.eMp?.takeIf { (pr["Mp"] ?: 0.0) > 0 }?.let { emp ->
            c.eM * k.entries.filter { it.key != "Mp" && it.key != "Ip" }.sumOf { (x, kx) -> kx * (pr[x] ?: 0.0) } +
                emp * ((pr["Mp"] ?: 0.0) + 266 * (pr["Ip"] ?: 0.0)) }
        val bits = if (c.eTx != null && c.eRx != null) c.eTx * (pr["bitsSent"] ?: 0.0) + c.eRx * (pr["bitsRecv"] ?: 0.0) else null
        val n = (pr["msgSent"] ?: 0.0) + (pr["msgRecv"] ?: 0.0)
        val sm = c.session
        val rr = runRate
        if (!radio) return Prediction(v, c.eM * v, 0.0, 0.0, 0.0).also { it.compMp = compMp }
        if (sm == null || rr == null) return Prediction(v, c.eM * v, bits).also { it.compMp = compMp }
        val tAct = if (periodMs <= 0) 1 / rr else minOf(periodMs / 1000.0, (runSec ?: 0.0) + sm.tau)
        return Prediction(v, c.eM * v, bits, sm.eC * n, sm.pR * tAct, tAct).also { it.compMp = compMp }
    }

    /**
     * Энергия одного сообщения по замеру: остаток энергии выполнения после вычислений и данных по модели,
     * делённый на число сообщений. Главная экспериментальная величина: её можно сравнивать между протоколами
     * при одинаковом темпе и с калибровкой сети.
     */
    /** Энергия связи по замеру: E выполнения минус вычисления и данные по модели. */
    val commMeasured: Double? get() {
        val m = mean ?: return null; val p = prediction ?: return null; val b = p.bits ?: return null
        return m - p.comp - b
    }

    val eMsgEff: Double? get() {
        val m = mean ?: return null; val p = prediction ?: return null; val b = p.bits ?: return null
        val n = (perRun?.get("msgSent") ?: 0.0) + (perRun?.get("msgRecv") ?: 0.0)
        return if (n > 0) (m - p.comp - b) / n else null
    }

    /** Длительность по частям: свои вычисления, ожидание; ожидание — ответы ноутбука и остальное (сеть). */
    fun timing(): String? {
        val r = runSec ?: return null; val w = waitSec ?: return null
        return buildString {
            appendLine("  из неё: свои вычисления и отправка %.2f мс, ожидание сообщений партнёров %.2f мс (%.1f ожиданий на выполнение)".format(
                (r - w) * 1e3, w * 1e3, waitsPerRun ?: 0.0))
            val pr = peerReactSec; val pb = peerBusySec; val pp = peerPartSec
            if (pr != null && pb != null && pp != null)
                appendLine("  ноутбук: вычисления виртуальных узлов %.2f мс на выполнение; от сообщения телефона до ответа ему — %.2f мс в среднем (%.1f ответов);".format(
                    pb * 1e3, pr * 1e3, peerReactsPerRun ?: 0.0) +
                    "\n  ожидание = ответы ноутбука ≤ %.2f мс + сеть и радиомодуль ≥ %.2f мс".format(pp * 1e3, (w - pp) * 1e3))
        }
    }

    /** WithModel = false — только замер. */
    fun summary(title: String, withModel: Boolean = true): String = buildString {
        appendLine("== $title ==")
        append(ba.header())
        perRun?.let { pr ->
            appendLine("На одно выполнение (прогон с подсчётом): " + listOf("M", "A", "I", "Mp", "Ip", "Mq", "Aq", "Iq", "H256", "H512", "AES", "KE", "C", "R")
                .filter { (pr[it] ?: 0.0) > 0 }.joinToString(", ") { "$it = %.1f".format(pr.getValue(it)) })
            appendLine("  передано %.0f бит, принято %.0f бит, сообщений %.0f + %.0f".format(
                pr["bitsSent"] ?: 0.0, pr["bitsRecv"] ?: 0.0, pr["msgSent"] ?: 0.0, pr["msgRecv"] ?: 0.0))
        }
        appendLine("Серии (мощность — Вт):")
        appendLine("  цикл  P_пр   P      выполн./с  сообщ./с  E выполнения")
        for (r in rows) appendLine("  %d     %.3f  %.3f  %-9.2f  %-8.1f  %.3f мДж%s".format(
            r.cycle, r.ref, r.p, r.runRate, r.msgRate, r.e * 1e3, if (r.used) "" else " — отброшено: ${r.why}"))
        val m = mean
        if (m != null) appendLine("E выполнения = %.3f ± %.3f мДж (стандартная ошибка %.1f %%, учтено %d из %d)".format(
            m * 1e3, (sd ?: 0.0) * 1e3, 100 * (rse ?: 0.0), rows.count { it.used }, rows.size))
        else appendLine("E выполнения: недостаточно данных")
        if (m != null && cal != null) appendLine("  в умножениях поля: E / e_M = %.0f%s".format(m / cal.eM,
            if (withModel) prediction?.total?.let { " (по модели %.0f)".format(it / cal.eM) } ?: "" else ""))
        val p = prediction
        if (!withModel) { runSec?.let { appendLine("Длительность выполнения: %.2f мс".format(it * 1e3)) }; timing()?.let { append(it) } }
        else if (p == null) appendLine("Прогноз модели: нет калибровок этого телефона (нужны калибровки процессора и сети)")
        else {
            appendLine("Прогноз модели (9) с калибровками этого телефона (r = %.2f): V = %.0f умножений".format(cal!!.r, p.v))
            appendLine("  вычисления e_M·V = %.3f мДж".format(p.comp * 1e3))
            if (radio) {
                p.bits?.let { appendLine("  данные e_бит·b = %.3f мДж".format(it * 1e3)) }
                val sm = cal.session
                if (p.msgsE != null && p.sessionE != null && sm != null) {
                    appendLine("  сообщения e_с·N_с = %.3f мДж (e_с = %.0f мкДж)".format(p.msgsE * 1e3, sm.eC * 1e6))
                    appendLine("  сеанс P_р·T_акт = %.3f мДж (P_р = %.0f мВт, T_акт = %.1f мс: %s)".format(p.sessionE * 1e3, sm.pR * 1e3, p.tAct!! * 1e3,
                        if (periodMs <= 0) "непрерывная серия — радиомодуль активен всё время, на выполнение приходится 1/(выполнений в секунду)"
                        else "одиночное выполнение %.1f мс + хвост τ = %.0f мс".format((runSec ?: 0.0) * 1e3, sm.tau * 1e3)))
                } else appendLine("  связь не прогнозируется: нет модели сеанса (нужна калибровка сети 0.7+)")
            } else appendLine("  связи нет (прогон вычислений без радио): прогноз — только вычисления")
            p.total?.let { t ->
                appendLine("  итого прогноз %.3f мДж".format(t * 1e3))
                m?.let { appendLine("Замер / прогноз = %.2f".format(it / t)) }
            }
            val cm = p.compMp; val tm = p.totalMp
            if (cm != null && tm != null) {
                appendLine("С измеренной энергией умножения P-256 (e_Mp = %.4f мкДж, калибровка процессора): вычисления %.3f мДж, итого %.3f мДж".format(
                    cal.eMp!! * 1e6, cm * 1e3, tm * 1e3))
                m?.let { appendLine("  замер / прогноз с измеренной e_Mp = %.2f".format(it / tm)) }
            }
            if (radio) commMeasured?.let { cm ->
                appendLine("Связь по замеру (E − вычисления − данные) = %.3f мДж%s".format(cm * 1e3,
                    p.comm?.let { "; по модели %s = %.3f мДж, замер / модель = %.2f".format(
                        if (p.msgsE != null) "сообщения + сеанс" else "сообщения", it * 1e3, cm / it) } ?: ""))
            }
            if (radio) eMsgEff?.let { e -> appendLine("  на одно сообщение (связь по замеру / N_с) = %.3f мДж при %.1f сообщ./с".format(e * 1e3, msgRate)) }
        }
        for (w in warnings) appendLine("Примечание: $w")
        for (f in fatal) appendLine("ЗАМЕР НЕДЕЙСТВИТЕЛЕН: $f")
    }

    companion object {
        fun perRunOf(c: Counters, runs: Int): Map<String, Double> {
            val m = c.toMap()
            return m.mapValues { it.value.toDouble() / runs }
        }
    }
}
