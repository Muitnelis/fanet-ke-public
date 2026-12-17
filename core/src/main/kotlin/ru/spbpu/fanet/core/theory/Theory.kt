package ru.spbpu.fanet.core.theory

import ru.spbpu.fanet.core.meter.Kappa
import ru.spbpu.fanet.core.proto.Model
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.theory.ResultFile.Companion.CONTINUOUS
import ru.spbpu.fanet.core.theory.ResultFile.Companion.NO_RADIO
import ru.spbpu.fanet.core.theory.ResultFile.Companion.names
import java.util.Locale

/**
 * Теоретический расчёт: энергия одного выполнения протокола у узла в умножениях поля,
 * приведённая форма (13):
 *
 *   Ê = V + ρ·b + σ·N_с,   V = Σ κ_i·ν_i,
 *
 * и для всего протокола (34)–(40): Ê_Σ = Ê_Z + n·Ê_Y. Энергия ожидания не учитывается (раздел 2.4 отчёта: E_ож = 0).
 * Числа операций ν_i, бит b и сообщений N_с — по формулам отчёта (Model, раздел 4), кодирования элемента поля C —
 * по коду (в отчёте их нет). Режимы: «без радио» — Ê = V (только вычисления); «непрерывный» (прогон с радио) — (13).
 *
 * Основной вариант — κ по (22) при r телефона (раздел 3 отчёта). Уточнённый — κ, измеренные на телефоне по энергии
 * (раздел 2.6: параметры устройства «подлежат измерению»), плюс расходы программы ν₀ + ν·N_с — одна из причин γ ≠ 1,
 * названных в разделе 2.6. в теорию входил член π·T (активный радиомодуль × длительность) и моделирование
 * длительности (Timing) — это энергия ожидания, которую отчёт сознательно не учитывает.
 *
 * , если есть калибровка радиомодуля, режим с радио считается по модели радиомодуля (конечный автомат состояний):
 *
 *   Ê = V + σ_р·N_с + ρ_р·b + π_р·A + W·N_проб,
 *
 * A — время бодрствования радиомодуля за выполнение: Σ по паузам между сообщениями узла min(пауза, τ); N_проб — пауз
 * длиннее τ (пробуждений). Паузы — по виртуальному времени (Timing): все узлы выполняют протокол (порядок шагов — по коду),
 * время операций — κ по времени × t_M, задержка сообщения — половина времени обмена (прямая связь через точку доступа)
 * или всё время обмена (стенд из телефонов: через ноутбук). Узлы одинаковые — сеть одинаковых устройств.
 */
object Theory {
    val NS = (1..16).toList()
    val KINDS = listOf(ProtocolKind.PAIRWISE, ProtocolKind.PAIRWISE_INV, ProtocolKind.GROUP, ProtocolKind.DH25519, ProtocolKind.DHP256)

    private val notOps = setOf("bits", "msgs", "bitsSent", "bitsRecv", "msgSent", "msgRecv")
    /** V = Σ κ_X·ν_X; ключи, которых нет в κ (служебные), пропускаются. */
    fun v(counts: Map<String, Number>, k: Map<String, Double>) =
        counts.entries.filter { it.key !in notOps }.sumOf { (x, c) -> (k[x] ?: 0.0) * c.toDouble() }

    /** Энергия по (13), умножений: без радио — V; с радио — V + ρb + σN_с. Вторая величина — длительность вычислений V·t_M, с. */
    fun energy(p: Params, k: Map<String, Double>, self: Map<String, Number>, @Suppress("UNUSED_PARAMETER") partner: Map<String, Number>,
               b: Double, msgs: Double, regime: String): Pair<Double, Double> {
        val vs = v(self, k)
        return (if (regime == NO_RADIO) vs else vs + p.rho * b + p.sigma * msgs) to vs * p.tM
    }

    /** κ уточнённой теории: измеренные по энергии, иначе только измеренный κ_Mp; null — измерений нет. */
    fun kappaRefined(p: Params): Map<String, Double>? {
        val k = Kappa.of(p.r); val kt = p.kappaEnergy()
        return if (kt.isNotEmpty()) k + kt else p.kappaMpMeas?.let { km -> k + mapOf("Mp" to km, "Ip" to 266 * km) }
    }

    /** Есть ли в параметрах модель радиомодуля (калибровка радиомодуля). */
    fun hasRadio(p: Params) = p.d("radio_sigma") != null && p.d("radio_pi") != null && p.d("radio_tau") != null

    /**
     * Время бодрствования радиомодуля и пробуждения за выполнение (непрерывная серия) для узлов Z и Y₁ — по виртуальному
     * времени; hop — задержка сообщения в долях времени обмена (0,5 — напрямую, 1 — через ноутбук).
     */
    /** Время операций узла по параметрам телефона: κ по времени × t_M и расходы программы. */
    fun timeCost(p: Params): ru.spbpu.fanet.core.protorun.Timing.Cost {
        val k = kappaRefined(p) ?: Kappa.of(p.r)
        val kt = k + p.kappaTime()
        // Время операций — как во вспышках вычислений (протокол), если калибровка процессора их мерила
        val tM = p.tM * (p.d("burst_slow") ?: 1.0)
        // Умножения и обращения P-256 — со своим множителем вспышек, если калибровка его мерила
        // множитель P-256 — только при burst_slow_p_use = 1: короткие вспышки P-256 идут на медленных ядрах,
        // и множитель по ним завышает время DH P-256
        val tMp = if (p.d("burst_slow_p_use") == 1.0) p.d("burst_slow_p")?.let { p.tM * it } ?: tM else tM
        // Работа программы на сообщение — по замеру через сетевой стек (nu_msg), если он есть
        return ru.spbpu.fanet.core.protorun.Timing.Cost(kt.mapValues { (k, v) -> v * (if (k == "Mp" || k == "Ip") tMp else tM) }, (p.d("nu0_t") ?: p.d("nu0") ?: 0.0) * tM,
            // ν_с измерена при обмене сообщениями (частота процессора как в протоколе) — без множителя вспышек
            p.d("nu_msg")?.let { it * p.tM } ?: ((p.d("nu_t") ?: p.d("nu") ?: 0.0) * tM))
    }

    /** Время обмена с ноутбуком (калибровка радиомодуля); на стенде — по пробе стенда (standTimes). */
    fun rttOf(p: Params) = p.d("radio_rtt") ?: (2 * p.tMsg)

    /**
     * Стенд: узлы — разные телефоны. phones[i] — параметры телефона узла i (0 — Z, j — Y_j). Каждый узел
     * считает со своей скоростью (ожидание задаёт самый медленный партнёр), сообщение идёт через ноутбук:
     * задержка (rtt_от + rtt_к) / 2. Результат — для каждого узла (непрерывная серия), бодрствование — по τ его телефона.
     */
    /**
     * delays — проба стенда: время доставки сообщения от Z узлу Y_j через ноутбук (замер перед протоколами, тем
     * же путём); между участниками — среднее их значений. Без пробы — по калибровке радиомодуля (rtt_от + rtt_к)/2.
     */
    fun standTimes(phones: List<Params>, kind: ProtocolKind, delays: Map<Int, Double> = emptyMap(), serve: Double? = null,
                   trace: ru.spbpu.fanet.core.protorun.Timing.Trace? = null): List<ru.spbpu.fanet.core.protorun.Timing.Result> {
        val n = phones.size - 1
        val costs = phones.map { timeCost(it) }
        val rtts = phones.map { rttOf(it) }
        // Задержка доставки — своя у каждого узла (node_delay в параметрах, модель на ноутбуке): от a к b — среднее двух
        val nd = phones.map { it.d("node_delay") }
        fun pair(a: Int, b: Int): Double {
            val na = nd[a]; val nb = nd[b]
            if (na != null || nb != null) return ((na ?: nb!!) + (nb ?: na!!)) / 2
            if (delays.isEmpty()) return (rtts[a] + rtts[b]) / 2
            val da = if (a == 0) null else delays[a]; val db = if (b == 0) null else delays[b]
            return when { da != null && db != null -> (da + db) / 2; da != null -> da; db != null -> db; else -> (rtts[a] + rtts[b]) / 2 }
        }
        // Задержка приёма после тишины — у каждого телефона своя, по калибровке радиомодуля (radio_rx_g)
        val rx = phones.map { rxExtra(it) }
        // Энергия приёма после тишины (сверх модели радиомодуля) — в умножениях телефона получателя
        val rxe = phones.map { rxEnergy(it) }
        val net = ru.spbpu.fanet.core.protorun.Timing.Net(rtts.average(), baseOf = { a, b -> pair(a, b) },
            extraOf = if (rx.all { it == null }) null else { i, g -> rx[i]?.invoke(g) ?: 0.0 },
            rxEnergyOf = if (rxe.all { it == null }) null else { i, g -> rxe[i]?.invoke(g) ?: 0.0 })
        val tr = trace ?: ru.spbpu.fanet.core.protorun.Timing.record(kind, n, execs = 8)
        // Бодрствование зависит от τ телефона узла: одно вычисление на каждое τ (модель: много одинаковых телефонов)
        val byTau = HashMap<Double, List<Pair<ru.spbpu.fanet.core.protorun.Timing.Result, ru.spbpu.fanet.core.protorun.Timing.Result>>>()
        val res = phones.indices.map { i ->
            val tau = phones[i].d("radio_tau") ?: 0.0
            byTau.getOrPut(tau) { ru.spbpu.fanet.core.protorun.Timing.evaluate(tr, { costs[it] }, net, tau) }[i].second
        }
        // Пропускная способность сети стенда. Сообщение идёт двумя участками (к ноутбуку и от него), участки
        // через точку доступа не идут параллельно: на участок — serve (по пробе стенда; без неё — четверть времени доставки,
        // по замеру стенда время выполнения равно числу участков × время участка). Период выполнения —
        // не меньше участков × serve; добавка — ожидание с бодрствующим радиомодулем (паузы короче τ).
        val sv = serve ?: if (delays.isEmpty()) return res else delays.values.average() / 4
        val legs = tr.ev.sumOf { l -> l.count { it.kind == 'S' || it.kind == 'R' } }.toDouble() / tr.execs
        val tMin = legs * sv
        return res.mapIndexed { i, r ->
            if (tMin <= r.t) r else {
                val x = tMin - r.t; val f = tMin / r.t
                val ev = DoubleArray(r.events.size) { r.events[it] * f }
                // Бодрствование — по паузам между событиями растянутого выполнения: Σ min(пауза, τ), пробуждения —
                // паузы длиннее τ (большая сеть: узел ждёт своей очереди и засыпает); при паузах короче τ — как раньше (+x)
                val tau = phones[i].d("radio_tau")
                val (act, wk) = if (tau == null || ev.size < 1) (r.active + x) to r.wakes else {
                    val e = ev.sorted(); var a = 0.0; var w = 0.0
                    for (k in e.indices) { val g = if (k + 1 < e.size) e[k + 1] - e[k] else tMin - e[k] + e[0]; a += minOf(g, tau); if (g > tau) w++ }
                    a to w
                }
                ru.spbpu.fanet.core.protorun.Timing.Result(tMin, r.own, r.wait + x, r.netWait + x, r.waits, act, wk, ev, r.rxE, DoubleArray(r.rxEvents.size) { r.rxEvents[it] * f })
            }
        }
    }

    /**
     * Ступенька «засыпания» после тишины: p(g) = 1 / (1 + e^(−(g − g₀)/w)), амплитуда A — МНК по точкам (g, v).
     * Подбор g₀ и w по сетке. Точки калибровки шумные и немонотонные, линейная интерполяция между ними давала резкий скачок: паузы чуть короче 300 мс — без добавки, чуть
     * длиннее — с полной.
     */
    class Step(val g0: Double, val w: Double, val a: Double) {
        fun p(g: Double) = 1.0 / (1.0 + Math.exp(-(g - g0) / w))
        operator fun invoke(g: Double) = a * p(g)
        /** Та же ступенька с другой амплитудой — МНК по точкам (энергия приёма: та же причина, глубокий сон). */
        fun scaledTo(pts: List<Pair<Double, Double>>): Step? {
            val pp = pts.map { p(it.first) }; val den = pp.sumOf { it * it }
            if (den < 1e-9) return null
            return Step(g0, w, maxOf(0.0, pts.indices.sumOf { pts[it].second * pp[it] } / den))
        }
        companion object {
            fun fit(pts: List<Pair<Double, Double>>): Step? {
                if (pts.size < 3) return null
                var best = Double.MAX_VALUE; var bs: Step? = null
                var g0 = 0.1
                while (g0 <= 0.8 + 1e-9) {
                    var w = 0.01
                    while (w <= 0.15 + 1e-9) {
                        val st = Step(g0, w, 1.0).scaledTo(pts)
                        if (st != null) {
                            val ss = pts.sumOf { (g, v) -> (v - st(g)).let { it * it } }
                            if (ss < best) { best = ss; bs = st }
                        }
                        w += 0.01
                    }
                    g0 += 0.005
                }
                return bs
            }
        }
    }

    private fun points(p: Params, pre: String) = p.keys().filter { it.startsWith(pre) && it.removePrefix(pre).toLongOrNull() != null }
        .mapNotNull { k -> p.d(k)?.let { k.removePrefix(pre).toLong() / 1000.0 to it } }.sortedBy { it.first }

    /** Добавка к доставке после тишины получателя g, с — плавная ступенька по калибровке радиомодуля (radio_rx_<мс>); null — нет замера. */
    fun rxExtraStep(p: Params): Step? = Step.fit(points(p, "radio_rx_"))
    fun rxExtra(p: Params): ((Double) -> Double)? = rxExtraStep(p)?.let { st -> { g: Double -> st(g) } }

    /** Энергия приёма после тишины g сверх модели радиомодуля, умножений — та же ступенька, амплитуда по radio_rxe_<мс>. */
    fun rxEnergy(p: Params): ((Double) -> Double)? {
        // В расчёт не входит: замер энергии приёма после тишины неустойчив (фон меняется посреди блоков)
        if (p.d("radio_rxe_use") != 1.0) return null
        val pts = points(p, "radio_rxe_"); if (pts.size < 2) return null
        val st = rxExtraStep(p)?.scaledTo(pts) ?: return null
        return { g -> st(g) }
    }

    fun radioTimes(p: Params, kind: ProtocolKind, n: Int, hop: Double): List<ru.spbpu.fanet.core.protorun.Timing.Result> {
        val cost = timeCost(p)
        val rtt = rttOf(p)
        val tr = ru.spbpu.fanet.core.protorun.Timing.record(kind, n, execs = 8)
        val r = ru.spbpu.fanet.core.protorun.Timing.evaluate(tr, { cost }, ru.spbpu.fanet.core.protorun.Timing.Net(hop * rtt), p.d("radio_tau")!!)
        return listOf(r[0].second, r[1].second)
    }

    /** Given — готовые времена узлов (стенд): (вид, n) → [Z, Y₁]; иначе — по radioTimes этого телефона. */
    fun rows(p: Params, ns: List<Int> = NS, progress: ((String) -> Unit)? = null, hop: Double = 0.5,
             given: Map<Pair<ProtocolKind, Int>, List<ru.spbpu.fanet.core.protorun.Timing.Result>>? = null,
             kinds: List<ProtocolKind> = KINDS): List<ResultFile.Row> {
        val k = Kappa.of(p.r)
        val radioModel = hasRadio(p)
        // Radio_prot_use = 1 — цена сообщения протокола одним замером (σ_прот): σ = σ_п = σ_прот, работа программы
        // на сообщение (ν_с) в энергию не входит (она уже в σ_прот); по умолчанию — как раньше (σ, σ_п, ν_с)
        val protUse = p.d("radio_prot_use") ?: 0.0
        val prot = if (protUse == 1.0 || protUse == 2.0 || protUse == 4.0) p.d("radio_sigma_prot") else null
        // Radio_prot_use = 3 — прежний расчёт (σ, σ_п, ν_с), но у узла Z с n ≥ 2 партнёрами цена сообщения и работа
        // программы на сообщение умножаются на σ_прот(n) / σ_прот(1) (поток протокола с k партнёрами-ноутбуком); без потоков
        // протокола в калибровке — 1 − 0,15·log₂ n (не меньше 0,5)
        val ratioK = if (protUse == 3.0) p.d("radio_sigma_prot")?.let { s1 -> (sortedMapOf(1 to 1.0) + listOf(2, 4, 8, 16, 32, 64, 128, 256, 512, 1024).mapNotNull { k ->
            p.d("radio_sigma_prot_$k")?.let { k to it / s1 } }).toSortedMap() } else null
        fun zFactor(n: Int): Double {
            if (protUse != 3.0 || n <= 1) return 1.0
            val r = ratioK
            if (r == null || r.size < 2) return Math.max(0.5, 1 - 0.15 * Math.log(n.toDouble()) / Math.log(2.0))
            r[n]?.let { return it }
            val ks = r.keys.toList(); val hi = ks.firstOrNull { it > n } ?: return r.getValue(ks.last())
            val lo = ks.last { it < n }
            val x = (Math.log(n.toDouble()) - Math.log(lo.toDouble())) / (Math.log(hi.toDouble()) - Math.log(lo.toDouble()))
            return r.getValue(lo) + x * (r.getValue(hi) - r.getValue(lo))
        }
        // Radio_prot_use = 2 — цена сообщения зависит от числа партнёров узла (поток протокола с k партнёрами-ноутбуком,
        // σ_прот(k), k = 1, 2, 4): узел Z с n партнёрами — σ_прот(n) (между замеренными k — линейно по log₂ k, за последним —
        // как у последнего), узлы Y — σ_прот(1). Уточнение (34) отчёта: σ своя у каждого узла (σ_j N_с,j)
        val protK = if ((protUse == 2.0 || protUse == 4.0) && prot != null) (sortedMapOf(1 to prot) + listOf(2, 4, 8, 16, 32, 64, 128, 256, 512, 1024).mapNotNull { k -> p.d("radio_sigma_prot_$k")?.let { k to it } }).toSortedMap() else null
        fun protFor(z: Boolean, n: Int): Double? {
            if (protK == null) return prot
            if (!z || n <= 1) return protK.getValue(1)
            protK[n]?.let { return it }
            val ks = protK.keys.toList(); val hi = ks.firstOrNull { it > n } ?: return protK.getValue(ks.last())
            val lo = ks.last { it < n }
            val x = (Math.log(n.toDouble()) - Math.log(lo.toDouble())) / (Math.log(hi.toDouble()) - Math.log(lo.toDouble()))
            return protK.getValue(lo) + x * (protK.getValue(hi) - protK.getValue(lo))
        }
        val rs0 = prot ?: p.d("radio_sigma") ?: 0.0; val rr = p.d("radio_rho") ?: 0.0; val rp = p.d("radio_pi") ?: 0.0; val rw = p.d("radio_wake") ?: 0.0
        val times = HashMap<Pair<ProtocolKind, Int>, List<ru.spbpu.fanet.core.protorun.Timing.Result>>()
        if (radioModel) for (kind in kinds) for (n in ns) {
            if (n == ns.first()) progress?.invoke("паузы радиомодуля: ${names[kind]}")
            times[kind to n] = given?.get(kind to n) ?: radioTimes(p, kind, n, hop)
        }
        val full = p.kappaEnergy().isNotEmpty()
        val kMeas = kappaRefined(p)
        // Работа программы на сообщение: без радио (обмен в памяти) — ν пустого протокола; с радио — ν_с, замер через
        // сетевой стек
        val nu0 = p.d("nu0") ?: 0.0; val nu = p.d("nu") ?: 0.0; val nuNet = p.d("nu_msg") ?: nu
        val out = ArrayList<ResultFile.Row>()
        for (node in listOf("Z", "Y1")) for (kind in kinds) for (n in ns) {
            // Кодирования элемента поля C — по коду (в отчёте их нет); в основной теории κ_C нет — вклад 0
            val self: Map<String, Long> = Model.expected(kind, n, node == "Z") + ("C" to Model.encodings(kind, n, node == "Z")) + ("R" to Model.randoms(kind, n, node == "Z"))
            val b = self.getValue("bits").toDouble(); val msgs = self.getValue("msgs").toDouble()
            // Радио: модель радиомодуля или (13)
            val tm = times[kind to n]?.get(if (node == "Z") 0 else 1)
            // Сообщения вплотную к предыдущему событию (≤ 1 мс по виртуальному времени) — σ_п; события — из расчёта времени
            // σ_п — только при radio_sigma_p_use = 1: для группового с σ_п у всех сообщений расчёт заметно ниже замера.
            // σ_п калибровки — отправки подряд одним потоком записи (4 × 72 Б без ожидания), в протоколе их нет.
            // σ_п снова в расчёте — но только для отправки сразу за отправкой (counts с rxEvents):
            // у Z две отправки подряд к разным Y идут вплотную; узлы Y (отправка после приёма — σ) не меняются
            val protN = protFor(node == "Z", n)
            val zf = if (node == "Z") zFactor(n) else 1.0
            val rs = (protN ?: rs0) * zf
            val rsp = if (protN != null) protN else if (p.d("radio_sigma_p_use") == 0.0) p.d("radio_sigma_p")?.let { rs } else p.d("radio_sigma_p")?.let { it * zf }
            val msgCost = if (tm != null && rsp != null && tm.events.isNotEmpty()) {
                val (full, packed) = ru.spbpu.fanet.core.meter.RadioCalibration.counts(tm.events, tm.t, tm.rxEvents)
                // Событий может быть меньше сообщений: рассылка — одна отправка, остальные её кадры идут следом (вплотную)
                val extra = msgs - (full + packed)
                // Рассылка — один кадр отправителя (ProtoPhone.broadcast → один кадр R, копии раздаёт ноутбук; в FANET —
                // одна широковещательная передача): копии сверх событий отправителю ничего не стоят;
                // получатели платят σ за каждый приход (событие)
                if (extra >= 0) rs * full + rsp * packed else (rs * full + rsp * packed) * msgs / (full + packed)
            } else rs * msgs
            // Мощность ожидания × время ожидания сообщений партнёров (σ, ρ при калибровке с ожиданием его не содержат)
            val pw = p.d("radio_pw") ?: 0.0
            // Radio_prot_use = 4 — уточнённая модель: вся энергия связи узла — σ_прот(k)·N_с, где σ_прот(k) — цена
            // сообщения в потоке настоящего протокола с k партнёрами (Z — k = n, Y — k = 1). В ней уже бит, бодрствование,
            // ожидание и работа программы на сообщение. Расчёт по σ_р, σ_п, ρ, π занижает
            // энергию группового у Z с ростом k: цена сообщения в нём почти постоянна
            val radio = if (protUse == 4.0 && protN != null) protN * msgs
                else if (tm != null) msgCost + rr * b + rp * tm.active + rw * tm.wakes + tm.rxE + pw * tm.wait else p.rho * b + p.sigma * msgs
            val vs = v(self, k)
            val va = if (kMeas == null) null else if (full) v(self, kMeas) + nu0 + nu * msgs
                else if (kind == ProtocolKind.DHP256) v(self, kMeas) else null
            out.add(ResultFile.Row(kind, node, n, NO_RADIO, vs, b, msgs, vs * p.tM, vs, null, va, vs * p.eM))
            val vaNet = va?.let { it + (if (prot != null) 0.0 else (nuNet * zf - nu)) * msgs }
            out.add(ResultFile.Row(kind, node, n, CONTINUOUS, vs, b, msgs, tm?.t ?: vs * p.tM, vs + radio, null, vaNet?.let { it + radio }, (vs + radio) * p.eM,
                tm?.own, tm?.wait, null, tm?.active))
        }
        return out + sigma(out)
    }

    /**
     * Весь протокол (узел «Σ»): E_Σ = E_Z + n·E_Y — все n узлов Y симметричны (раздел 5 отчёта, (34)–(40)).
     * Так же сводятся строки эксперимента (Compare). Длительность — как у узла Z.
     */
    fun sigma(rows: List<ResultFile.Row>): List<ResultFile.Row> {
        val by = rows.associateBy { it.key }
        return rows.filter { it.node == "Z" }.mapNotNull { z ->
            val y = by[ResultFile.Key(z.kind, "Y1", z.n, z.regime)] ?: return@mapNotNull null
            val n = z.n.toDouble()
            val rse = if (z.rse == null && y.rse == null) null
                else Math.sqrt(Math.pow(z.e * (z.rse ?: 0.0), 2.0) + Math.pow(n * y.e * (y.rse ?: 0.0), 2.0)) / (z.e + n * y.e)
            val alt = if (z.alt != null && y.alt != null) z.alt + n * y.alt else null
            ResultFile.Row(z.kind, "Σ", z.n, z.regime, z.v + n * y.v, z.b + n * y.b, z.msgs + n * y.msgs, z.t,
                z.e + n * y.e, rse, alt, if (z.eJ != null && y.eJ != null) z.eJ + n * y.eJ else null, z.tOwn, z.tWait, z.tNet, z.tAlt)
        }
    }

    fun file(p: Params, date: String, progress: ((String) -> Unit)? = null): ResultFile {
        val rows = rows(p, progress = progress)
        val meta = linkedMapOf("type" to "theory", "device" to p.s("device"), "date" to date,
            "params" to "калибровка ${p.s("date")} (${p.s("sources")})",
            "r" to p.s("r"), "rho" to p.s("rho"), "sigma" to p.s("sigma"), "pi" to p.s("pi"), "tau" to p.s("tau"),
            "t_M" to p.s("t_M"), "t_msg" to p.s("t_msg"), "kappa_Mp_meas" to p.s("kappa_Mp_meas"), "e_M" to p.s("e_M"))
        if (hasRadio(p)) meta["radio"] = "модель радиомодуля"
        return ResultFile(meta, rows, text(p, rows))
    }

    private fun f(x: Double) = String.format(Locale("ru"), "%.3g", x)
    private fun big(x: Double) = when {
        x >= 1e6 -> String.format(Locale("ru"), "%.2f млн", x / 1e6)
        x >= 1e4 -> String.format(Locale("ru"), "%.0f тыс.", x / 1e3)
        else -> String.format(Locale("ru"), "%.0f", x)
    }

    /** Текст: параметры, формулы, энергия всего протокола и узлов, что дешевле, перебор σ (как таблица 26 отчёта). */
    fun text(p: Params, rows: List<ResultFile.Row>): String = buildString {
        appendLine()
        appendLine("ТЕОРЕТИЧЕСКИЙ РАСЧЁТ — ${p.s("device")}")
        appendLine("Модель отчёта, приведённая форма (13): Ê = V + ρ·b + σ·N_с, V = Σ κ_i·ν_i; весь протокол — (34): Ê_Σ = Ê_Z + n·Ê_Y.")
        if (!hasRadio(p)) appendLine("Энергия ожидания не учитывается (раздел 2.4). Режимы: «без радио» — Ê = V; «непрерывный» (с радио) — (13).")
        else {
            appendLine("С радио — модель радиомодуля (калибровка радиомодуля): Ê = V + σ_р·N_с + ρ_р·b + π_р·A + W·N_проб, A = Σ min(пауза, τ) —")
            appendLine("бодрствование радиомодуля между сообщениями узла, N_проб — паузы длиннее τ; паузы — по порядку шагов протокола (код),")
            appendLine("времени операций и задержке сообщения (половина времени обмена); узлы одинаковые. Параметры: σ_р = ${f(p.d("radio_sigma")!!)}, " +
                "ρ_р = ${f(p.d("radio_rho") ?: 0.0)}, π_р = ${f(p.d("radio_pi")!!)} в секунду, τ = ${f(p.d("radio_tau")!! * 1e3)} мс, W = ${f(p.d("radio_wake") ?: 0.0)}" +
                (p.d("radio_rtt")?.let { ", время обмена ${f(it * 1e3)} мс" } ?: "") +
                (p.d("radio_pw")?.let { ", P_ож = ${f(it)} в секунду ожидания" } ?: ""))
        }
        appendLine("Параметры телефона (калибровка ${p.s("date")}), в умножениях поля e_M = ${f(p.eM * 1e6)} мкДж:")
        appendLine("  r = ${f(p.r)} (κ по (22)); ρ = ${f(p.rho)} на бит; σ = ${f(p.sigma)} на сообщение" +
            (p.kappaMpMeas?.let { "; κ_Mp измерен = ${f(it)} (по (22) — ${f(Kappa.of(p.r).getValue("Mp"))})" } ?: ""))
        val kt = p.kappaEnergy()
        if (kt.isNotEmpty()) {
            val k = Kappa.of(p.r)
            appendLine("Уточнённая теория: κ операций — измеренные на телефоне по энергии (вместо (22)), плюс расходы программы")
            appendLine("ν₀ = ${f(p.d("nu0") ?: 0.0)} умножений на выполнение и ν = ${f(p.d("nu") ?: 0.0)} на сообщение. κ по (22) → по замеру:")
            appendLine("  " + kt.entries.joinToString("; ") { (x, v) -> "$x ${f(k[x] ?: 0.0)} → ${f(v)}" })
        }
        for (node in listOf("Σ", "Z", "Y1")) for (regime in listOf(NO_RADIO, CONTINUOUS)) {
            val rs = rows.filter { it.node == node && it.regime == regime }
            appendLine()
            appendLine((when (node) { "Σ" -> "ВЕСЬ ПРОТОКОЛ (Z + n·Y)"; "Z" -> "Узел Z (новый)"; else -> "Узел Y₁ (каждый из n действующих)" }) +
                ", ${if (regime == NO_RADIO) "без радио, Ê = V" else if (hasRadio(p)) "с радио, модель радиомодуля" else "с радио, Ê = V + ρb + σN_с"}: умножений поля")
            val ns = if (node == "Σ") NS else listOf(1, 2, 4, 8, 16)
            appendLine("   n  " + KINDS.joinToString("") { "%21s".format(names[it]) })
            for (n in ns) appendLine("%4d  ".format(n) + KINDS.joinToString("") { k -> "%21s".format(big(rs.first { it.kind == k && it.n == n }.e)) })
            if (rs.any { it.alt != null && it.kind != ProtocolKind.DHP256 }) {
                appendLine("  уточнённая теория:")
                for (n in listOf(1, 4, 16)) appendLine("%4d  ".format(n) + KINDS.joinToString("") { kk -> "%21s".format(rs.first { it.kind == kk && it.n == n }.alt?.let { big(it) } ?: "—") })
            } else {
                val pm = rs.filter { it.kind == ProtocolKind.DHP256 && it.alt != null }
                if (pm.isNotEmpty()) appendLine("  DH (P-256) с измеренным κ_Mp: " + listOf(1, 4, 16).joinToString("; ") { n -> "n = $n — ${big(pm.first { it.n == n }.alt!!)}" })
            }
            if (node != "Σ") continue
            appendLine("  Какой протокол дешевле (весь протокол):")
            for (i in KINDS.indices) for (j in i + 1 until KINDS.size) {
                val a = KINDS[i]; val b = KINDS[j]
                appendLine("    ${names[a]} / ${names[b]}: " + winners(rs, a, b))
            }
        }
        append(sweep(p))
    }

    /**
     * Перебор σ (как таблица 26 отчёта) при ρ телефона: наибольшее n, при котором групповой дешевле DH (n*), и отношение
     * DH / парный при n = 4 — по уточнённой теории (если есть), иначе по основной. σ телефона — по калибровке; при редком
     * обмене к сообщению добавляется активный радиомодуль (σ_эфф = σ + π·min(1/R, τ/2), модель сеанса) — справочно.
     */
    fun sweep(p: Params): String = buildString {
        val kk = kappaRefined(p)?.takeIf { p.kappaEnergy().isNotEmpty() }
        val k = kk ?: Kappa.of(p.r)
        val nu0 = if (kk != null) p.d("nu0") ?: 0.0 else 0.0; val nu = if (kk != null) p.d("nu") ?: 0.0 else 0.0
        fun sum(kind: ProtocolKind, n: Int, s: Double): Double {
            fun one(z: Boolean): Double {
                val self: Map<String, Long> = Model.expected(kind, n, z) + ("C" to Model.encodings(kind, n, z)) + ("R" to Model.randoms(kind, n, z))
                val b = self.getValue("bits").toDouble(); val m = self.getValue("msgs").toDouble()
                return v(self, k) + nu0 + nu * m + p.rho * b + s * m
            }
            return one(true) + n * one(false)
        }
        fun nStar(dh: ProtocolKind, s: Double): Int { var last = 0; for (n in 1..64) if (sum(ProtocolKind.GROUP, n, s) < sum(dh, n, s)) last = n; return last }
        val sigmas = linkedMapOf("0" to 0.0, "100" to 100.0, "σ телефона ${f(p.sigma)}" to p.sigma, "1000" to 1000.0, "3000" to 3000.0,
            "10⁴" to 1e4, "σ_эфф, 20 обм./с ${big(p.sigma + p.pi * minOf(1 / 20.0, p.tau / 2))}" to p.sigma + p.pi * minOf(1 / 20.0, p.tau / 2),
            "σ_эфф, 2 обм./с ${big(p.sigma + p.pi * minOf(1 / 2.0, p.tau / 2))}" to p.sigma + p.pi * minOf(1 / 2.0, p.tau / 2))
        appendLine()
        appendLine("ПЕРЕБОР σ (как таблица 26 отчёта), ρ = ${f(p.rho)} телефона, ${if (kk != null) "уточнённая теория" else "κ по (22)"}:")
        appendLine("  σ                                      n*: групповой дешевле DH до n =      DH / парный, Σ при n = 4    DH / парный с обращением")
        appendLine("                                         Curve25519      P-256                Curve25519      P-256    Curve25519      P-256")
        for ((name, s) in sigmas) appendLine("  %-36s %10d %10d          %10s %10s %10s %10s".format(name, nStar(ProtocolKind.DH25519, s), nStar(ProtocolKind.DHP256, s),
            f(sum(ProtocolKind.DH25519, 4, s) / sum(ProtocolKind.PAIRWISE, 4, s)), f(sum(ProtocolKind.DHP256, 4, s) / sum(ProtocolKind.PAIRWISE, 4, s)),
            f(sum(ProtocolKind.DH25519, 4, s) / sum(ProtocolKind.PAIRWISE_INV, 4, s)), f(sum(ProtocolKind.DHP256, 4, s) / sum(ProtocolKind.PAIRWISE_INV, 4, s))))
        appendLine("  σ_эфф — цена сообщения с активным радиомодулем при редком обмене (модель сеанса, справочно): это энергия")
        appendLine("  ожидания, которую (13) не учитывает; показывает, как сильно она может менять выводы.")
    }

    /** Диапазоны n, где дешевле a или b, и отношения E_a/E_b при n = 1, 4, 16. */
    fun winners(rs: List<ResultFile.Row>, a: ProtocolKind, b: ProtocolKind): String {
        val ratio = NS.associateWith { n -> rs.first { it.kind == a && it.n == n }.e / rs.first { it.kind == b && it.n == n }.e }
        val parts = ArrayList<String>()
        var start = NS.first(); var cheaperA = ratio.getValue(start) < 1
        for (n in NS.drop(1) + listOf(Int.MAX_VALUE)) {
            val c = if (n == Int.MAX_VALUE) !cheaperA else ratio.getValue(n) < 1
            if (c != cheaperA) {
                val end = if (n == Int.MAX_VALUE) NS.last() else n - 1
                parts.add("${if (cheaperA) names[a] else names[b]} при n = ${if (start == end) "$start" else "$start–$end"}")
                start = n; cheaperA = c
            }
        }
        return parts.joinToString(", ") + "; E_a/E_b: " + listOf(1, 4, 16).joinToString(", ") { "n = $it — ${f(ratio.getValue(it))}" }
    }
}
