package ru.spbpu.fanet.core.netcal

import ru.spbpu.fanet.core.meter.CalibFromReports
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.protorun.Timing
import ru.spbpu.fanet.core.theory.Params
import ru.spbpu.fanet.core.theory.ResultFile
import ru.spbpu.fanet.core.theory.Theory
import java.io.File

/**
 * Модель: расчёт энергии протоколов для сети из многих телефонов по калибровкам моделей телефонов.
 * Группа (Y) — модели и их количество, вступающий узел (Z) — одна модель; одна и та же модель может быть и в группе,
 * и вступающей. Расчёт — тот же, что у стенда (модель (13) с радиомодулем, время по виртуальному времени: каждый узел
 * со скоростью своего телефона, задержка доставки — delay, общий канал точки доступа — channel).
 *
 * До n = 1000. Порядок сообщений и операций (запись выполнений) зависит только от протокола и n — записи
 * запоминаются. Парный и DH записываются при любом n (время записи растёт как n). Групповой — нет: у узла группы
 * 2n³ умножений, запись растёт как n⁴ (n = 100 — 40 с); при n > GROUP_EXACT время выполнения, ожидание и
 * бодрствование берутся по кубической кривой через расчёты при n = 24, 36, 48, 60 (состав группы — в тех же долях),
 * операции и сообщения — точно по формулам (Model). Это экстраполяция — в результате отмечено.
 */
object ModelCalc {
    const val MAX_N = 1000
    const val GROUP_EXACT = 60
    private val GROUP_POINTS = listOf(24, 36, 48, 60)

    class Node(val name: String, val role: String, val count: Int, val eUJ: Double, val tMs: Double)
    class Proto(val kind: ProtocolKind, val n: Int, val totalUJ: Double, val tMs: Double, val nodes: List<Node>, val extrapolated: Boolean)

    class Cancelled : RuntimeException("расчёт остановлен")

    /** Записи выполнений: (протокол, n) → запись; не больше 12 (по n = 1000 — сотни тысяч событий). */
    private val traces = object : LinkedHashMap<Pair<ProtocolKind, Int>, Timing.Trace>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Pair<ProtocolKind, Int>, Timing.Trace>) = size > 12
    }

    /** Всегда 8 — при 4 установившийся участок короче паузы узла группы: бодрствование и пробуждения терялись (DH, n ≥ 30). */
    private fun execs(n: Int) = 8

    private fun trace(kind: ProtocolKind, n: Int, progress: (String) -> Unit): Timing.Trace {
        synchronized(traces) { traces[kind to n]?.let { return it } }
        progress("${names[kind]}: запись выполнений, n = $n")
        val t = Timing.record(kind, n, execs(n))
        synchronized(traces) { traces[kind to n] = t }
        return t
    }

    val names = mapOf(ProtocolKind.PAIRWISE to "парный", ProtocolKind.PAIRWISE_INV to "парный с обращением",
        ProtocolKind.GROUP to "групповой", ProtocolKind.DH25519 to "DH (Curve25519)", ProtocolKind.DHP256 to "DH (P-256)")

    /** Параметры телефона по его калибровкам в архивах папки (последние отчёты каждого имени — из более новых архивов). */
    fun params(dir: File, key: String): Pair<String, Params>? {
        val zips = dir.listFiles { f -> f.name.endsWith(".zip") }?.filter { z ->
            Regex("""^fanetke_(.+)_\d{8}_\d{4,6}(_\d+)?\.zip$""").find(z.name)?.groupValues?.get(1)?.let { Hub.norm(it) == key } == true
        }?.sortedBy { it.lastModified() } ?: return null
        if (zips.isEmpty()) return null
        val files = LinkedHashMap<String, String>()
        for (z in zips) try {
            java.util.zip.ZipFile(z).use { zf -> for (e in zf.entries()) {
                val n = e.name.substringAfterLast('/')
                if ((n.startsWith("cpu_") || n.startsWith("radio_") || n.startsWith("wait_")) && (n.endsWith(".md") || n.endsWith(".txt") || n.endsWith(".csv")) && !n.endsWith(".peer.txt"))
                    files[n] = zf.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) }
            } }
        } catch (_: Exception) {}
        val refreshed = ru.spbpu.fanet.core.meter.RadioRecalc.refresh(files).filterKeys { ru.spbpu.fanet.core.meter.ReportName.isText(it) }
        val reports = refreshed.toList()
        val cal = CalibFromReports.from(reports).calib ?: return null
        val name = Hub.verdicts(zips.last())?.name ?: key
        val p = Params.from(cal, name, "", reports.map { ru.spbpu.fanet.core.meter.ReportName.stem(it.first) })
        // Вычисления одной пары DH, мкДж — по частям калибровки процессора (как у стенда)
        val meas = StandCompare.dhMeasOf(files.filterKeys { it.startsWith("cpu_") && it.endsWith(".md") }.toSortedMap().values.toList())
        val v = LinkedHashMap(p.values)
        for ((kind, e) in meas) v["dh_pair_${kind.name}"] = e.toString()
        return name to Params(v)
    }

    /** Узлы сети: Z и модели группы с количеством. */
    /**
     * замеренная задержка доставки телефона, с, и откуда она: время обмена 72 Б с ноутбуком (медиана) из калибровки
     * радиомодуля — тот же путь, что у пробы стенда (телефон → ноутбук → телефон).
     */
    fun measuredDelay(p: Params): Pair<Double, String>? = p.d("radio_rtt")?.takeIf { it > 0 }?.let { it to "время обмена 72 Б из калибровки радиомодуля" }

    /** Параметры телефона с заданной задержкой доставки узла, с (в модели — у каждого узла своя). */
    fun withDelay(p: Params, delay: Double?): Params = if (delay == null) p else Params(LinkedHashMap(p.values).apply { this["node_delay"] = delay.toString() })

    private fun expand(z: Pair<String, Params>, ys: List<Triple<String, Params, Int>>): List<Params> {
        val list = ArrayList<Params>(); list.add(z.second)
        for ((_, p, c) in ys) repeat(c) { list.add(p) }
        return list
    }

    /** Состав группы из m узлов в тех же долях, что ys (каждая модель — хотя бы один узел). */
    fun scaled(ys: List<Triple<String, Params, Int>>, m: Int): List<Triple<String, Params, Int>> {
        val n = ys.sumOf { it.third }.toDouble()
        // M меньше числа моделей — первые m моделей по одному узлу
        if (m < ys.size) return ys.mapIndexed { k, y -> Triple(y.first, y.second, if (k < m) 1 else 0) }
        val c = ys.map { maxOf(1, Math.round(it.third * m / n).toInt()) }.toMutableList()
        var d = m - c.sum()
        var i = 0
        while (d != 0 && i < 10_000) { val k = i % c.size; if (d > 0) { c[k]++; d-- } else if (c[k] > 1) { c[k]--; d++ }; i++ }
        return ys.mapIndexed { k, y -> Triple(y.first, y.second, c[k]) }
    }

    /** Время узлов: Z и каждая модель группы (среднее по её узлам). */
    private class Times(val z: Timing.Result, val y: List<Timing.Result?>)

    private fun times(z: Pair<String, Params>, ys: List<Triple<String, Params, Int>>, kind: ProtocolKind, delay: Double, channel: Boolean,
                      progress: (String) -> Unit, cancel: () -> Boolean): Times {
        if (cancel()) throw Cancelled()
        val list = expand(z, ys); val n = list.size - 1
        val tr = trace(kind, n, progress)
        if (cancel()) throw Cancelled()
        progress("${names[kind]}: время выполнения, n = $n")
        val dl = (0..n).associateWith { list[it].d("node_delay") ?: delay }
        // Занятость общего канала — по самой быстрой доставке (как раньше: доставка / 4 на участок); добавленная к
        // узлу задержка (дальний узел) — ожидание, а не занятость канала
        val t = Theory.standTimes(list, kind, dl.filterKeys { it > 0 }, serve = if (channel) dl.values.minOrNull()!! / 4 else 0.0, trace = tr)
        var i = 1
        val y = ys.map { (_, _, c) ->
            if (c <= 0) null else {
                val r = (i until i + c).map { t[it] }; i += c
                Timing.Result(r.map { it.t }.average(), r.map { it.own }.average(), r.map { it.wait }.average(), r.map { it.netWait }.average(),
                    r.map { it.waits }.average(), r.map { it.active }.average(), r.map { it.wakes }.average(), r[0].events, r.map { it.rxE }.average())
            }
        }
        return Times(t[0], y)
    }

    /** Кубическая кривая через 4 точки (Лагранж), значение в x; не меньше 0. */
    private fun cubic(xs: List<Int>, ys: List<Double>, x: Int): Double {
        var s = 0.0
        for (i in xs.indices) {
            var l = 1.0
            for (j in xs.indices) if (j != i) l *= (x - xs[j]).toDouble() / (xs[i] - xs[j])
            s += ys[i] * l
        }
        return maxOf(0.0, s)
    }

    private fun extrapolate(pts: List<Pair<Int, Timing.Result>>, n: Int): Timing.Result {
        val xs = pts.map { it.first }
        fun f(g: (Timing.Result) -> Double) = cubic(xs, pts.map { g(it.second) }, n)
        val t = f { it.t }
        return Timing.Result(t, f { it.own }, f { it.wait }, f { it.netWait }, f { it.waits }, minOf(t, f { it.active }), f { it.wakes }, pts.last().second.events, f { it.rxE })
    }

    /** Составляющие итоговой модели у узла, мкДж: вычисления (DH — по частям калибровки, протоколы связи — по операциям), ожидание, связь (две цены, × c). */
    class Parts(val comp: Double, val wait: Double, val radio: Double, val c: Double) { val e get() = comp + wait + c * radio }

    private val COMM = setOf(ProtocolKind.PAIRWISE, ProtocolKind.PAIRWISE_INV, ProtocolKind.GROUP)

    /**
     * итоговая модель для прогноза — без замера. E = γ_в·E_выч + P_ож·t_ож + γ_с·R (в коде γ_с — c):
     * V — вычисления по калибровке процессора (DH — N_пар · (2 E_умн + E_подп + E_пров) по частям; протоколы связи —
     * × γ_в у ведущего в парных протоколах, групповой — плюс H_KEY умножений на ключ); R — связь по уточнённой модели σ_прот с двумя ценами (σ_п / σ_р из калибровки
     * радиомодуля), сообщения и пробуждения — из виртуального времени (у стенда — из замера); t_ож — время ожидания
     * партнёров из виртуального времени (у стенда — из замера); c — уровень связи сети (у стенда — из парного стенда,
     * здесь — задаётся: эталон сети).
     */
    fun finalParts(p: Params, node: String, n: Int, kind: ProtocolKind, r: Timing.Result, rPair: Timing.Result, c: Double): Parts {
        val p4 = Params(LinkedHashMap(p.values).also { it["radio_prot_use"] = "4" })
        fun row(k: ProtocolKind, rr: Timing.Result) = Theory.rows(p4, listOf(n), hop = 1.0, given = mapOf((k to n) to listOf(rr, rr)), kinds = listOf(k))
            .first { it.kind == k && it.node == node && it.regime != ResultFile.NO_RADIO }
        val th = row(kind, r)
        val a4 = (th.alt ?: th.e) * p4.eM * 1e6
        val radio = (th.e - th.v) * p4.eM * 1e6
        val comp = a4 - radio
        val q = p.d("radio_sigma_p")?.let { sp -> p.d("radio_sigma")?.takeIf { it > 0 }?.let { sp / it } } ?: 1.0
        fun cost(m: Double, w: Double) = if (m <= 0) 1.0 else (maxOf(1.0, w) + q * (m - maxOf(1.0, w))) / m
        val thp = if (kind == ProtocolKind.PAIRWISE) th else row(ProtocolKind.PAIRWISE, rPair)
        var radio5 = radio * cost(th.msgs, r.waits) / cost(thp.msgs, rPair.waits)
        // Энергия бит: из σ_прот вычитаются биты парного протокола, на которых она измерена, биты своего протокола добавляются
        val rhoRx = p.d("radio_rho_rx"); val rhoTx = p.d("radio_rho_tx")
        run { val uj = p4.eM * 1e6; val one = p.d("radio_rho") ?: 0.0; val split = rhoRx != null && rhoTx != null
            val eRx = (if (split) rhoRx!! else one) * uj; val eTx = (if (split) rhoTx!! else one) * uj
            val (tx, rx) = bitsTxRx(kind, n, node == "Z"); val (ptx, prx) = bitsTxRx(ProtocolKind.PAIRWISE, n, node == "Z")
            val pairRadio = (thp.e - thp.v) * uj
            if (pairRadio > 0) radio5 = radio5 * (1 - (eTx * ptx + eRx * prx) / pairRadio) + eTx * tx + eRx * rx }
        val pwW = (p.d("radio_pw") ?: 0.0) * p.eM * 1e6
        // γ_в — только у ведущего в парных протоколах; групповой — затраты на подтверждение ключей
        val commE = when {
            kind == ProtocolKind.GROUP -> comp + (p.d("h_key") ?: StandCompare.H_KEY) * p4.eM * 1e6 * (if (node == "Z") n else 1)
            node == "Z" -> comp * (p.d("k_crit") ?: StandCompare.K_CRIT)
            else -> comp }
        // DH — N_пар · (2 E_умн + E_подп + E_пров) по частям калибровки: у ведущего n пар, у ведомого одна
        val compE = p.d("dh_pair_${kind.name}")?.let { it * (if (node == "Z") n else 1) } ?: if (kind in COMM) commE else comp
        return Parts(compE, pwW * r.wait, radio5, c)
    }

    private val bitsCache = java.util.concurrent.ConcurrentHashMap<Triple<ProtocolKind, Int, Boolean>, Pair<Double, Double>>()
    /** Бит отправлено и принято узлом за выполнение: прогон протокола в памяти до n = 60, дальше — квадратичное продолжение (объём — многочлен не выше второй степени по n). */
    fun bitsTxRx(kind: ProtocolKind, n: Int, z: Boolean): Pair<Double, Double> {
        if (n > 60) { val xs = listOf(40, 50, 60); val ys = xs.map { bitsTxRx(kind, it, z) }
            fun q(f: (Pair<Double, Double>) -> Double): Double { var s = 0.0
                for (i in xs.indices) { var l = 1.0; for (j in xs.indices) if (j != i) l *= (n - xs[j]).toDouble() / (xs[i] - xs[j]); s += f(ys[i]) * l }
                return s }
            return q { it.first } to q { it.second } }
        return bitsCache.getOrPut(Triple(kind, n, z)) { ru.spbpu.fanet.core.protorun.Offline.bits(kind, n, if (z) 0 else 1) }
    }

    class FNode(val name: String, val role: String, val count: Int, val parts: Parts, val tMs: Double)
    class FProto(val kind: ProtocolKind, val n: Int, val totalUJ: Double, val tMs: Double, val nodes: List<FNode>, val extrapolated: Boolean)

    /** Прогноз итоговой моделью для сети (Z и модели группы с количеством); c — уровень связи сети. */
    fun runFinal(z: Pair<String, Params>, ys0: List<Triple<String, Params, Int>>, delay: Double, channel: Boolean, c: Double,
                 progress: (String) -> Unit = {}, cancel: () -> Boolean = { false }): List<FProto> {
        val ys = ys0.filter { it.third > 0 }
        val n = ys.sumOf { it.third }
        require(n in 1..MAX_N) { "в группе должно быть от 1 до $MAX_N телефонов" }
        fun tm(kind: ProtocolKind): Times = if (!(kind == ProtocolKind.GROUP && n > GROUP_EXACT)) times(z, ys, kind, delay, channel, progress, cancel) else {
            val pts = GROUP_POINTS.map { m -> m to times(z, scaled(ys, m), kind, delay, channel, progress, cancel) }
            Times(extrapolate(pts.map { it.first to it.second.z }, n), ys.indices.map { k -> extrapolate(pts.map { (m, tt) -> m to (tt.y[k] ?: tt.y.firstNotNullOf { it }) }, n) })
        }
        val pair = tm(ProtocolKind.PAIRWISE)
        return Theory.KINDS.map { kind ->
            val t = if (kind == ProtocolKind.PAIRWISE) pair else tm(kind)
            progress("${names[kind]}: итоговая модель, n = $n")
            val nodes = ArrayList<FNode>()
            val pz = finalParts(z.second, "Z", n, kind, t.z, pair.z, c)
            nodes.add(FNode(z.first, "Z", 1, pz, t.z.t * 1e3)); var total = pz.e
            for ((k, y) in ys.withIndex()) { val r = t.y[k] ?: continue; val rp = pair.y[k] ?: r
                val py = finalParts(y.second, "Y1", n, kind, r, rp, c); total += py.e * y.third; nodes.add(FNode(y.first, "Y", y.third, py, r.t * 1e3)) }
            FProto(kind, n, total, t.z.t * 1e3, nodes, kind == ProtocolKind.GROUP && n > GROUP_EXACT)
        }
    }

    /**
     * z — вступающий телефон; ys — модели группы с количеством; delay — доставка сообщения, с; channel — общий канал
     * (участки сообщений через точку доступа не идут одновременно).
     */
    fun run(z: Pair<String, Params>, ys0: List<Triple<String, Params, Int>>, delay: Double, channel: Boolean,
            kinds: List<ProtocolKind> = Theory.KINDS, progress: (String) -> Unit = {}, cancel: () -> Boolean = { false }): List<Proto> {
        val ys = ys0.filter { it.third > 0 }
        val n = ys.sumOf { it.third }
        require(n in 1..MAX_N) { "в группе должно быть от 1 до $MAX_N телефонов" }
        return kinds.map { kind ->
            val extra = kind == ProtocolKind.GROUP && n > GROUP_EXACT
            val tm = if (!extra) times(z, ys, kind, delay, channel, progress, cancel) else {
                val pts = GROUP_POINTS.map { m -> m to times(z, scaled(ys, m), kind, delay, channel, progress, cancel) }
                progress("${names[kind]}: экстраполяция на n = $n")
                Times(extrapolate(pts.map { it.first to it.second.z }, n),
                    ys.indices.map { k -> extrapolate(pts.map { (m, tt) -> m to (tt.y[k] ?: tt.y.firstNotNullOf { it }) }, n) })
            }
            fun energy(p: Params, node: String, r: Timing.Result): Double {
                val th = Theory.rows(p, listOf(n), hop = 1.0, given = mapOf((kind to n) to listOf(r, r)), kinds = listOf(kind))
                    .first { it.kind == kind && it.node == node && it.regime != ResultFile.NO_RADIO }
                return (th.alt ?: th.e) * p.eM * 1e6
            }
            val nodes = ArrayList<Node>()
            val ez = energy(z.second, "Z", tm.z)
            nodes.add(Node(z.first, "Z", 1, ez, tm.z.t * 1e3))
            var total = ez
            for ((k, y) in ys.withIndex()) {
                val r = tm.y[k] ?: continue
                val e = energy(y.second, "Y1", r)
                total += e * y.third
                nodes.add(Node(y.first, "Y", y.third, e, r.t * 1e3))
            }
            Proto(kind, n, total, tm.z.t * 1e3, nodes, extra)
        }
    }
}
