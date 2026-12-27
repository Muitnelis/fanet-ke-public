package ru.spbpu.fanet.core.meter

import java.util.Locale

/**
 * Калибровка радиомодуля: модель радиомодуля с состояниями (конечный автомат, как в моделях энергопотребления
 * Wi-Fi смартфонов: Serrano и др., Garcia-Saavedra и др. — «перекрёстный множитель» на кадр; тайм-аут засыпания).
 *
 * Энергия пакета из k обменов (сообщение s байт и ответ такого же размера), паузы между обменами g, тишина после пакета S:
 *
 *   E = 2k·σ + 16·k·s·ρ + P·[(k − 1)·min(g, τ) + min(S, τ)] + W·[(k − 1)·1(g > τ) + 1(S > τ)]
 *
 *   σ — энергия на одно сообщение (отправку или приём) сверх бит: «перекрёстный множитель» — проход кадра через систему,
 *       драйвер и радиомодуль, включая активное время самого обмена;
 *   ρ — энергия на бит;
 *   P — мощность радиомодуля в состоянии «бодрствует без обмена» (после последнего кадра он не засыпает сразу);
 *   τ — тайм-аут засыпания: после τ без обмена радиомодуль засыпает (дальше тишина ничего не стоит);
 *   W — плата за пробуждение после сна.
 *
 * сообщение «вплотную» к предыдущему событию радиомодуля (отправка сразу после приёма, сообщения пакета без
 * ожидания ответа — промежуток меньше DELTA = 1 мс) стоит σ_п, а не σ: радиомодуль уже в активном состоянии, кадры
 * могут уйти вместе (групповой протокол, где почти все сообщения участника идут вплотную, с σ на каждое сообщение
 * получается заметно дороже замера). Шаблон с g = −1 — k сообщений подряд без ожидания ответа
 * (ноутбук отвечает на каждое), затем ответы.
 *
 * Шаблоны блоков (BlockAnalysis: прирост мощности над простоем) — «r:k:s:g:T» (T — период пакетов, мс). Для каждого
 * шаблона прирост мощности ΔP = f·E (f — пакетов в секунду по замеру); σ, ρ, P, W — взвешенный МНК при каждом τ
 * из сетки, τ — по наименьшей сумме квадратов.
 */
class RadioCalibration(samples: List<MeterSample>, val blocks: List<CalBlock>, val eM: Double?, skipMs: Long = 3000) {
    private val ba = BlockAnalysis(samples, blocks, skipMs)
    val fatal get() = ba.fatal
    val warnings get() = ba.warnings

    /** Шаблон: k обменов, s байт, пауза g (с), период T (с). */
    class Pattern(val key: String, val k: Int, val size: Int, val gap: Double, val period: Double, val delay: Double = 0.0) {
        val dp = ArrayList<Double>()          // Прирост мощности по циклам, Вт
        val rate = ArrayList<Double>()        // Пакетов в секунду
        val dur = ArrayList<Double>()         // Длительность пакета, с
        var mean = 0.0; var se = 0.0; var f = 0.0; var d = 0.0
        /** Пар чередования, отброшенных из-за медленного потока (занятый канал). */
        var slowDropped = 0
        val silence get() = maxOf(0.0, 1 / f - d)
        val pipelined get() = gap < 0
        val title get() = (if (period == 0.0 && key.startsWith(LOCK_PREFIX)) "поток: " else "") + "%d × %d Б".format(k, size) +
        (if (delay > 0) ", ответ через %.0f мс".format(delay * 1e3) else "") + (if (pipelined) " без ожидания ответа" else if (k > 1) ", пауза %.0f мс".format(gap * 1e3) else "") +
            (if (period > 0) ", период %.0f мс".format(period * 1e3) else ", подряд")
    }

    val patterns: List<Pattern>
    var sigma = 0.0; var rho = 0.0; var power = 0.0; var tau = 0.0; var wake = 0.0
    /**
     * Мощность ожидания P_ож, Вт — сверх простоя, пока телефон ждёт ответа (без неё избыток замера над расчётом
     * растёт с временем ожидания). Мерится потоком обменов, где ноутбук
     * задерживает ответ (LOCK_WAIT), против потока 72 Б; в σ_р, σ_п, ρ_р ожидание уже не входит.
     */
    var pWait = 0.0; var sePWait: Double? = null
    val hasWait get() = lock && patterns.any { it.delay > 0 }
    /**
     * поток выполнений парного протокола (n = 1) через сеть протокола — телефон узел Z, партнёр — ноутбук; путь
     * сообщения тот же, что на стенде. σ_прот = энергия выполнения / 2 сообщения (72 Б каждое; вычисления узла — 4
     * умножения и 6 сложений, ≈ 1 % — не вычитаются). Сравнивается с σ_р + ν_с (ν_с — из калибровки процессора).
     */
    var protoPattern: Pattern? = null
    val sigmaProt get() = protoPattern?.let { it.mean / it.f / 2 }
    val seSigmaProt get() = protoPattern?.let { it.se / it.f / 2 }
    /**
     * потоки протокола с k партнёрами (k = 1, 2, 4; телефон — узел Z парного протокола, партнёры — виртуальные узлы
     * ноутбука): цена сообщения σ_прот(k) = энергия выполнения / 2k. У Z с несколькими партнёрами сообщение
     * дешевле, чем с одним; σ_прот(k) — эта зависимость, измеренная напрямую.
     */
    val protoPatterns = java.util.TreeMap<Int, Pattern>()
    /**
     * поток группового протокола («rg:k:0:0»): телефон — узел Z, k партнёров — виртуальные узлы ноутбука. Энергия
     * выполнения E_гр(k) = ΔP / (выполнений/с) и сообщений узла Z на выполнение (отправлено + принято, рассылка — одно).
     * Нужен для цены сообщения рассылки у Z.
     */
    val groupPatterns = java.util.TreeMap<Int, Pattern>()
    /**
     * Цена бита на приём и на отправку: потоки «rw:2:0:0:0:req:rep» — запрос req байт, ответ ноутбука rep байт через 2 мс.
     * ρ_приём — по разности энергии обмена с ответом 256 и 1400 Б, ρ_отправка — с запросом 256 и 1400 Б (оба в одном кадре Wi-Fi).
     */
    val waitPatterns = java.util.LinkedHashMap<String, Pattern>()
    private fun eW(p: Pattern) = p.mean / p.f
    private fun sW(p: Pattern) = p.se / p.f
    private fun rhoOf(a: String, b: String): Pair<Double, Double>? {
        val pa = waitPatterns[a] ?: return null; val pb = waitPatterns[b] ?: return null
        val bits = (RHO_SIZES[1] - RHO_SIZES[0]) * 8.0
        return (eW(pb) - eW(pa)) / bits to Math.sqrt(sW(pa) * sW(pa) + sW(pb) * sW(pb)) / bits
    }
    /**
     * мощность активного телефона на критическом пути: обмен с паузой 20 мс (как на стенде), в потоке ACT_SPIN перед
     * каждой отправкой занятое ожидание ACT_US мкс — ноутбук отвечает только на запрос, ожидание удлиняет цикл.
     * P_акт = (E цикла с ожиданием − без него) / ACT_US. Второе — удлинение цикла, с (проверка постановки).
     */
    val pAct: Triple<Double, Double, Double>? get() {
        val a = waitPatterns[ACT_BASE] ?: return null; val b = waitPatterns[ACT_SPIN] ?: return null
        val t = ACT_US * 1e-6
        return Triple((eW(b) - eW(a)) / t, Math.sqrt(sW(a) * sW(a) + sW(b) * sW(b)) / t, 1 / b.f - 1 / a.f)
    }
    /** ρ_приём и его стандартная ошибка, Дж/бит. */
    val rhoRx get() = rhoOf(rhoKey(rep = RHO_SIZES[0]), rhoKey(rep = RHO_SIZES[1]))
    /** ρ_отправка и его стандартная ошибка, Дж/бит. */
    val rhoTx get() = rhoOf(rhoKey(req = RHO_SIZES[0]), rhoKey(req = RHO_SIZES[1]))
    val groupMsgs = java.util.TreeMap<Int, Double>()
    fun eGroup(k: Int) = groupPatterns[k]?.let { it.mean / it.f }
    fun seGroup(k: Int) = groupPatterns[k]?.let { it.se / it.f }
    fun sigmaGroup(k: Int) = eGroup(k)?.let { e -> groupMsgs[k]?.takeIf { it > 0 }?.let { e / it } }
    /** Все потоки протокола по ключу (rp:k:72:0[:задержка ответа, мс]). */
    val protoByKey = LinkedHashMap<String, Pattern>()
    /** Потоки протокола с ответом партнёра через d мс (опыт: пауза между сообщениями, как на стенде). */
    val protoDelayed = java.util.TreeMap<Int, Pattern>()
    fun sigmaProtD(k: Int) = protoDelayed[k]?.let { it.mean / it.f / (2 * k) }
    fun seSigmaProtD(k: Int) = protoDelayed[k]?.let { it.se / it.f / (2 * k) }
    fun sigmaProtK(k: Int) = protoPatterns[k]?.let { it.mean / it.f / (2 * k) }
    fun seSigmaProtK(k: Int) = protoPatterns[k]?.let { it.se / it.f / (2 * k) }
    /** Точки кривой σ_прот(k): k, σ, ошибка (k = 1 — поток с одним партнёром). */
    fun protCurve(): List<Triple<Int, Double, Double>> {
        val pts = ArrayList<Triple<Int, Double, Double>>()
        sigmaProt?.let { pts += Triple(1, it, seSigmaProt ?: 0.0) }
        for (k in protoPatterns.keys) if (k > 1) pts += Triple(k, sigmaProtK(k)!!, seSigmaProtK(k) ?: 0.0)
        return pts
    }
    /**
     * предел цены сообщения σ∞ при большом числе партнёров — подгонка σ(k) = a + c/k^β (взвешенный МНК, β — перебором
     * 0,02…2; ошибка точки не меньше 2 % — чтобы одна точка с малым разбросом не тянула всё). Нужно ≥ 5 точек и k ≥ 64.
     * Возвращает a, ошибку a (с поправкой на χ²), β; null — если кривая не годится (a ≤ 0 или выше последней точки).
     */
    fun sigmaProtInf(): Triple<Double, Double, Double>? {
        val pts = protCurve()
        if (pts.size < 5 || pts.last().first < 64) return null
        var best: DoubleArray? = null
        var b = 0.02
        while (b <= 2.0001) {
            var sw = 0.0; var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
            for ((k, y, e) in pts) { val w = 1 / Math.pow(maxOf(e, 0.02 * y), 2.0); val x = Math.pow(k.toDouble(), -b)
                sw += w; sx += w * x; sy += w * y; sxx += w * x * x; sxy += w * x * y }
            val det = sw * sxx - sx * sx
            if (det > 0) {
                val c = (sw * sxy - sx * sy) / det; val a = (sy - c * sx) / sw
                var chi = 0.0
                for ((k, y, e) in pts) { val r = (y - a - c * Math.pow(k.toDouble(), -b)) / maxOf(e, 0.02 * y); chi += r * r }
                if (best == null || chi < best[0]) best = doubleArrayOf(chi, a, Math.sqrt(sxx / det), b)
            }
            b += 0.005
        }
        val r = best ?: return null
        val a = r[1]
        if (a <= 0 || a > pts.last().second * 1.1) return null
        val scale = maxOf(1.0, Math.sqrt(r[0] / (pts.size - 3)))
        return Triple(a, r[2] * scale, r[3])
    }
    /** σ_п — сообщение вплотную к предыдущему; при отсутствии шаблонов без ожидания ответа — равно σ. */
    var sigmaP = 0.0
    /** Есть ли шаблоны без ожидания ответа (тогда σ_п подбирается отдельно). */
    val hasPipelined get() = patterns.any { it.pipelined }
    var fitted = false; private set
    /** Энергия долгой паузы (длиннее τ): P·τ + W — хвост и пробуждение; τ и W по отдельности определены хуже (см. tauRange). */
    val tail get() = power * tau + wake
    /** Пределы τ: наибольшая тишина короче τ и наименьшая длиннее τ среди шаблонов (внутри них модель одинаково хороша). */
    val tauRange: Pair<Double, Double> get() {
        val g = patterns.flatMap { p -> listOf(p.silence) + (if (p.k > 1 && !p.pipelined) listOf(p.gap) else emptyList()) }
        return (g.filter { it < tau }.maxOrNull() ?: 0.0) to (g.filter { it > tau }.minOrNull() ?: Double.POSITIVE_INFINITY)
    }
    /** Остатки модели по шаблонам: (замер − модель) / замер. */
    val residuals = LinkedHashMap<String, Double>()
    /** Остатки в долях погрешности шаблона: (замер − модель) / √(se² + (5 % замера)²). */
    val zScores = LinkedHashMap<String, Double>()

    /**
     * калибровка чередованием «простой — поток обменов» по LOCK_SEC с (как e_M процессора): Wi-Fi не засыпает
     * (keepalive раз в 40 мс, как фоновый трафик FANET), прирост мощности потока над соседними простоями — цена обменов
     * без бодрствования и засыпания (P = W = τ = 0). Потоки: 72 Б подряд (σ + σ_п), 8 КБ подряд (ρ), 4 × 72 Б без
     * ожидания ответа подряд (σ_п).
     */
    val lock = blocks.any { it.kind.startsWith(LOCK_PREFIX) || it.kind.startsWith(WAIT_PREFIX) }
    /** Стандартные ошибки параметров чередования, Дж (σ, σ_п, ρ, σ + σ_п); null — не определены. */
    var seSigma: Double? = null; var seSigmaP: Double? = null; var seRho: Double? = null; var seSum: Double? = null
    val rseSum get() = seSum?.let { it / maxOf(sigma + sigmaP, 1e-12) }
    val rseRho get() = seRho?.let { it / maxOf(rho, 1e-15) }
    /** Пар «простой — поток» по видам потоков. */
    val lockPairs get() = patterns.associate { it.key to it.dp.size }

    init {
        val map = LinkedHashMap<String, Pattern>()
        if (lock) for ((i, b) in blocks.withIndex()) {
            if (!b.kind.startsWith(LOCK_PREFIX) && !b.kind.startsWith(PROTO_PREFIX) && !b.kind.startsWith(GROUP_PREFIX) && !b.kind.startsWith(WAIT_PREFIX)) continue
            val p = b.kind.split(":")
            val pat = map.getOrPut(b.kind) { if (b.kind.startsWith(WAIT_PREFIX)) Pattern(b.kind, 1, 8, 0.0, 0.0, p[1].toDouble() / 1000)
                else Pattern(b.kind, p[1].toInt(), p[2].toInt(), p[3].toDouble() / 1000, 0.0, (p.getOrNull(4)?.toDouble() ?: 0.0) / 1000) }
            val before = (i - 1 downTo 0).firstOrNull { blocks[it].kind == "idle" }
            val after = (i + 1 until blocks.size).firstOrNull { blocks[it].kind == "idle" }
            val ps = listOfNotNull(before, after).mapNotNull { ba.blockPower[it] }
            val pw = ba.blockPower[i] ?: continue
            val sec = (b.t1 - b.t0) / 1000.0
            if (ps.isEmpty() || b.ops <= 0 || sec <= 0) continue
            pat.dp.add(pw - ps.average()); pat.rate.add(b.ops / sec); pat.dur.add(b.busyMs / 1000.0 / b.ops)
        }
        // Пары, где поток шёл медленнее половины медианы (канал занят чужим трафиком), — не в счёт
        if (lock) for (pat in map.values) if (pat.rate.size >= 4) {
            val med = pat.rate.sorted()[pat.rate.size / 2]
            val keep = pat.rate.indices.filter { pat.rate[it] >= 0.5 * med }
            pat.slowDropped = pat.rate.size - keep.size
            if (pat.slowDropped > 0 && keep.size >= 3) {
                val d = keep.map { pat.dp[it] }; val r = keep.map { pat.rate[it] }; val u = keep.map { pat.dur[it] }
                pat.dp.clear(); pat.dp.addAll(d); pat.rate.clear(); pat.rate.addAll(r); pat.dur.clear(); pat.dur.addAll(u)
            }
        }
        if (lock) for (pat in map.values) if (pat.dp.size >= 4) {
            val o = BlockAnalysis.outliers(pat.dp, 0.25)
            val keep = pat.dp.indices.filter { !o[it] }
            if (keep.size >= 3 && keep.size < pat.dp.size) {
                val d = keep.map { pat.dp[it] }; val r = keep.map { pat.rate[it] }; val u = keep.map { pat.dur[it] }
                pat.dp.clear(); pat.dp.addAll(d); pat.rate.clear(); pat.rate.addAll(r); pat.dur.clear(); pat.dur.addAll(u)
            }
        }
        for ((i, b) in blocks.withIndex()) {
            if (lock || !b.kind.startsWith("r:")) continue
            val p = b.kind.split(":")
            val pat = map.getOrPut(b.kind) { Pattern(b.kind, p[1].toInt(), p[2].toInt(), p[3].toDouble() / 1000, p[4].toDouble() / 1000) }
            val pw = ba.blockPower[i] ?: continue; val ref = ba.idleRef(i) ?: continue
            val sec = (b.t1 - b.t0) / 1000.0
            if (b.ops <= 0 || sec <= 0) continue
            pat.dp.add(pw - ref); pat.rate.add(b.ops / sec); pat.dur.add(b.busyMs / 1000.0 / b.ops)
        }
        // Поток протокола («rp:…») — не в подбор σ, σ_п, ρ, P_ож, а отдельно: σ_прот
        for (pp in map.values) if (pp.key.startsWith(PROTO_PREFIX) && pp.dp.size >= 2) {
            pp.mean = pp.dp.average(); pp.se = BlockAnalysis.sd(pp.dp) / Math.sqrt(pp.dp.size.toDouble()); pp.f = pp.rate.average(); pp.d = pp.dur.average()
            protoByKey[pp.key] = pp
            if (pp.delay > 0) protoDelayed[pp.k] = pp else protoPatterns[pp.k] = pp }
        for (gp in map.values) if (gp.key.startsWith(GROUP_PREFIX) && gp.dp.size >= 2) {
            gp.mean = gp.dp.average(); gp.se = BlockAnalysis.sd(gp.dp) / Math.sqrt(gp.dp.size.toDouble()); gp.f = gp.rate.average(); gp.d = gp.dur.average()
            groupPatterns[gp.k] = gp
            val bs = blocks.filter { it.kind == gp.key && it.ops > 0 }
            if (bs.isNotEmpty()) groupMsgs[gp.k] = bs.sumOf { it.msgs }.toDouble() / bs.sumOf { it.ops } }
        for (wp in map.values) if (wp.key.startsWith(WAIT_PREFIX) && wp.dp.size >= 2) {
            wp.mean = wp.dp.average(); wp.se = BlockAnalysis.sd(wp.dp) / Math.sqrt(wp.dp.size.toDouble()); wp.f = wp.rate.average(); wp.d = wp.dur.average()
            waitPatterns[wp.key] = wp }
        protoPattern = protoPatterns[1]
        patterns = map.values.filter { it.dp.size >= 2 && !it.key.startsWith(PROTO_PREFIX) && !it.key.startsWith(GROUP_PREFIX) && !it.key.startsWith(WAIT_PREFIX) }
        protoPattern?.let { p -> p.mean = p.dp.average(); p.se = BlockAnalysis.sd(p.dp) / Math.sqrt(p.dp.size.toDouble()); p.f = p.rate.average(); p.d = p.dur.average() }
        for (p in patterns) {
            p.mean = p.dp.average(); p.se = BlockAnalysis.sd(p.dp) / Math.sqrt(p.dp.size.toDouble())
            p.f = p.rate.average(); p.d = p.dur.average()
        }
        if (lock) { if (patterns.size >= 2 && patterns.any { it.size > 1000 }) fit() else ba.fatal.add("мало пар «простой — поток» (нужно не меньше 3 на каждый поток)") }
        else if (patterns.size >= 5) fit()
    }

    /** Строка признаков шаблона при заданном τ: коэффициенты при σ, σ_п, ρ, P, W (энергия пакета). */
    private fun row(p: Pattern, t: Double): DoubleArray {
        val (full, packed) = counts(p.k, p.gap, p.silence)
        // При чередовании столбец 3 — время ожидания ответа на пакет (весь обмен: от отправки до последнего ответа)
        if (lock) return doubleArrayOf(full, packed, 16.0 * p.k * p.size, if (hasWait) p.d else 0.0, 0.0)
        val g = maxOf(p.gap, 0.0)
        // Бодрствование — и время самого обмена (от отправки до ответа), как в расчёте времени протокола (Timing
        // считает Σ min(промежуток, τ) по всем событиям узла, в том числе от отправки до ответа); раньше это время уходило в σ
        val inPacket = if (p.pipelined) p.d else maxOf(0.0, p.d - (p.k - 1) * g)
        return doubleArrayOf(full, packed, 16.0 * p.k * p.size,
            minOf(inPacket, t) + (if (p.pipelined) 0.0 else (p.k - 1) * minOf(g, t)) + minOf(p.silence, t),
            (if (p.pipelined) 0.0 else (p.k - 1) * (if (g > t) 1.0 else 0.0)) + (if (p.silence > t) 1.0 else 0.0))
    }

    private fun fit() {
        var best = Double.MAX_VALUE; var bestX: DoubleArray? = null; var bestT = 0.0; var bestFree: List<Int> = emptyList()
        var bestA: List<DoubleArray> = emptyList(); var bestW: List<Double> = emptyList()
        var t = if (lock) 0.0 else 0.02
        while (t <= (if (lock) 0.0 else 0.6) + 1e-9) {
            // ΔP = f·(row·x); веса 1/(se² + (5 % ΔP)²) — не давать решать одному точному блоку
            val a = patterns.map { p -> row(p, t).map { it * p.f }.toDoubleArray() }
            val w = patterns.map { p -> 1.0 / (p.se * p.se + Math.pow(0.05 * Math.abs(p.mean), 2.0) + 1e-12) }
            // Без шаблонов «без ожидания ответа» σ_п не отделить — σ_п = σ (столбцы складываются)
            val aa = if (hasPipelined) a else a.map { r -> doubleArrayOf(r[0] + r[1], 0.0, r[2], r[3], r[4]) }
            // ρ ≥ 0, W ≥ 0 и σ_п ≥ 0 — физические ограничения; при нарушении — подбор с этим параметром, равным нулю
            // и P ≥ 0 — без энергосбережения Wi-Fi радиомодуль не засыпает, прибавка бодрствования может быть нулевой
            // при чередовании P = W = 0 (радиомодуль бодрствует и в простое, и в потоке)
            val base = (if (hasPipelined) emptyList() else listOf(1)) + (if (lock) (if (hasWait) listOf(4) else listOf(3, 4)) else emptyList())
            val opt = (0 until 5).filter { it !in base }
            for (mask in 0 until (1 shl opt.size)) {
                val fixed = base + opt.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
                val free = (0 until 5).filter { it !in fixed }
                val xs = lsq(aa.map { r -> DoubleArray(free.size) { r[free[it]] } }, patterns.map { it.mean }, w) ?: continue
                val x = DoubleArray(5); for ((k, j) in free.withIndex()) x[j] = xs[k]
                // И σ_р ≥ 0
                if (x[0] < 0 || x[1] < 0 || x[2] < 0 || x[3] < 0 || x[4] < 0) continue
                val chi = patterns.indices.sumOf { i -> val r = patterns[i].mean - aa[i].indices.sumOf { j -> aa[i][j] * x[j] }; w[i] * r * r }
                if (chi < best) { best = chi; bestX = x; bestT = t; bestFree = free; bestA = aa; bestW = w }
            }
            t += 0.005
        }
        val x = bestX ?: return
        // Стандартные ошибки — x линейно зависит от замеров: dx/dy_i = МНК по единичному вектору
        if (lock && bestFree.isNotEmpty()) {
            val va = DoubleArray(5); var vs = 0.0
            for (i in patterns.indices) {
                val e = patterns.indices.map { if (it == i) 1.0 else 0.0 }
                val d = lsq(bestA.map { r -> DoubleArray(bestFree.size) { r[bestFree[it]] } }, e, bestW) ?: continue
                val dx = DoubleArray(5); for ((k, j) in bestFree.withIndex()) dx[j] = d[k]
                val se2 = patterns[i].se * patterns[i].se
                for (j in 0 until 5) va[j] += dx[j] * dx[j] * se2
                val ds = dx[0] + (if (hasPipelined) dx[1] else dx[0]); vs += ds * ds * se2
            }
            seSigma = Math.sqrt(va[0]); seSigmaP = if (hasPipelined) Math.sqrt(va[1]) else seSigma; seRho = Math.sqrt(va[2]); seSum = Math.sqrt(vs)
            if (hasWait) sePWait = Math.sqrt(va[3])
        }
        sigma = x[0]; sigmaP = if (hasPipelined) x[1] else x[0]; rho = x[2]; power = x[3]; wake = x[4]; tau = bestT; fitted = true
        if (lock) { pWait = x[3]; power = 0.0 }
        for (p in patterns) {
            val m = p.f * row(p, tau).let { r -> r[0] * sigma + r[1] * sigmaP + r[2] * rho + r[3] * (if (lock) pWait else power) + r[4] * wake }
            residuals[p.key] = (p.mean - m) / p.mean
            zScores[p.key] = (p.mean - m) / Math.sqrt(p.se * p.se + Math.pow(0.05 * p.mean, 2.0) + 1e-12)
        }
    }

    /**
     * энергия приёма после тишины сверх модели. Блоки «q:g» — ноутбук отвечает на сообщение телефона через g мс,
     * телефон через 3 мс шлёт следующее (на стенде так ждёт узел группы: тишина, затем приём). За цикл T модель даёт
     * 2σ (приём и отправка) + ρ·2·72·8 + P·min(T, τ) + W·1(T > τ); добавка — замер минус модель.
     */
    val rxEnergy: Map<Long, List<Double>> by lazy {
        val out = java.util.TreeMap<Long, ArrayList<Double>>()
        if (fitted) for ((i, b) in blocks.withIndex()) {
            if (!b.kind.startsWith("q:")) continue
            val g = b.kind.removePrefix("q:").toLongOrNull() ?: continue
            val pw = ba.blockPower[i] ?: continue; val ref = ba.idleRef(i) ?: continue
            val sec = (b.t1 - b.t0) / 1000.0
            if (b.ops < 3 || sec <= 0) continue
            val t = sec / b.ops
            val model = 2 * sigma + rho * 16.0 * 72 + power * minOf(t, tau) + (if (t > tau) wake else 0.0)
            out.getOrPut(g) { ArrayList() }.add((pw - ref) * t - model)
        }
        out
    }

    /** Взвешенный МНК: нормальные уравнения, метод Гаусса. */
    private fun lsq(a: List<DoubleArray>, y: List<Double>, w: List<Double>): DoubleArray? {
        val n = a[0].size
        val m = Array(n) { DoubleArray(n + 1) }
        for (i in a.indices) for (j in 0 until n) { for (l in 0 until n) m[j][l] += w[i] * a[i][j] * a[i][l]; m[j][n] += w[i] * a[i][j] * y[i] }
        for (c in 0 until n) {
            val piv = (c until n).maxByOrNull { Math.abs(m[it][c]) } ?: return null
            if (Math.abs(m[piv][c]) < 1e-30) return null
            val tmp = m[c]; m[c] = m[piv]; m[piv] = tmp
            for (r in 0 until n) if (r != c) { val k = m[r][c] / m[c][c]; for (l in c..n) m[r][l] -= k * m[c][l] }
        }
        return DoubleArray(n) { m[it][n] / m[it][it] }
    }

    val valid get() = fatal.isEmpty() && fitted && sigma >= 0 && power >= 0 && rho >= 0 && wake >= -1e-6
    /**
     * Время доставки сообщения в протоколе: медиана длительности одиночного обмена 72 Б в шаблонах, где тишина
     * перед обменом короче τ (радиомодуль не спит) — как у сообщений протокола. Медиана обменов подряд меньше, и по ней
     * расчёт занижал ожидание и энергию.
     */
    val msgDelay: Double? get() = if (lock) patterns.firstOrNull { it.k == 1 && it.size == 72 && it.d > 0 }?.d else patterns.filter { it.k == 1 && it.size == 72 && it.period > 0 && it.silence < tau && it.d > 0 }
        .map { it.d }.sorted().let { if (it.isEmpty()) null else if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }

    val maxResidual get() = residuals.values.maxOfOrNull { Math.abs(it) } ?: 1.0
    /**
     * Наибольшее расхождение среди шаблонов, где оно больше погрешности замера (|z| > 2) — по нему решается, нужны ли
     * ещё циклы и шумная ли калибровка. Шаблон с малым приростом и большой погрешностью (редкий обмен на
     * шумном телефоне) может расходиться на сотни процентов, не противореча модели.
     */
    val maxSignificant get() = if (!fitted) 1.0 else residuals.entries.filter { Math.abs(zScores[it.key] ?: 0.0) > 2 }
        .maxOfOrNull { Math.abs(it.value) } ?: 0.0

    private fun f(x: Double, d: Int = 2) = String.format(Locale("ru"), "%.${d}f", x)

    companion object {
        /** Сообщение ближе DELTA к предыдущему событию радиомодуля — «вплотную» (σ_п), с. */
        const val DELTA = 0.001
        /** Блоки потока при калибровке чередованием — «rl:k:s:g» (k обменов по s байт, g < 0 — без ожидания ответа). */
        const val LOCK_PREFIX = "rl:"
        /** Поток протокола (σ_прот) — «rp:1:72:0». */
        const val PROTO_PREFIX = "rp:"
        /** Поток группового протокола, телефон — Z, k виртуальных партнёров. */
        const val GROUP_PREFIX = "rg:"
        /** Потоки цены бита: «rw:D:0:0:0:запрос:ответ» — обмен с ответом ноутбука через D мс. */
        const val WAIT_PREFIX = "rw:"
        const val WAIT_BASE = 16
        val RHO_SIZES = listOf(256, 1400)
        fun rhoKey(req: Int = WAIT_BASE, rep: Int = WAIT_BASE) = "rw:2:0:0:0:$req:$rep"
        /** Опыт P_акт: обмен 16 Б с ответом через 2 мс и паузой 20 мс; второй — с занятым ожиданием ACT_US мкс перед отправкой. */
        const val ACT_US = 500
        const val ACT_BASE = "rw:2:0:0:0:16:16:20:0"
        const val ACT_SPIN = "rw:2:0:0:0:16:16:20:$ACT_US"
        val RHO_STREAMS = RHO_SIZES.map { rhoKey(rep = it) } + RHO_SIZES.map { rhoKey(req = it) }
        val GROUP_KS = listOf(1, 2, 4, 8, 16)
        val GROUP_STREAMS = GROUP_KS.map { "rg:$it:0:0" }
        const val LOCK_PROTO = "rp:1:72:0"
        /** Потоки протокола с 2 и 4 партнёрами (телефон — Z парного протокола). */
        const val LOCK_PROTO2 = "rp:2:72:0"
        const val LOCK_PROTO4 = "rp:4:72:0"
        /** С ответом партнёров через 3 мс. */
        const val LOCK_PROTO_D = "rp:1:72:0:3"
        const val LOCK_PROTO2_D = "rp:2:72:0:3"
        /** И 8, 16, 32 партнёра — зависимость σ_прот(k) до n*. */
        const val LOCK_PROTO8 = "rp:8:72:0"
        const val LOCK_PROTO16 = "rp:16:72:0"
        const val LOCK_PROTO32 = "rp:32:72:0"
        /** K = 1, 2, 4, …, 1024 — асимптота цены сообщения при пакетной обработке. */
        val PROTO_KS = (0..10).map { 1 shl it }
        val PROTO_STREAMS = PROTO_KS.map { "rp:$it:72:0" }
        const val LOCK_72 = "rl:1:72:0"
        const val LOCK_8K = "rl:1:8192:0"
        const val LOCK_PIPE = "rl:4:72:-1"
        /** Обмен 8 Б, ноутбук отвечает через 20 мс — мощность ожидания. */
        const val LOCK_WAIT = "rl:1:8:0:20"
        /** Поток с ответом через 300 мс — мощность ожидания P_ож на длинных паузах (узел Y в DH ждёт до секунды;
         * по одному потоку 20 мс P_ож определяется плохо). */
        const val LOCK_WAIT_LONG = "rl:1:8:0:300"

        /**
         * Сообщения пакета: (полных σ, вплотную σ_п). k обменов: отправка — после паузы g (вплотную, если g = 0: сразу
         * после ответа на предыдущий), ответ — через время обмена (полный); g < 0 — k отправок подряд и k ответов подряд:
         * полные — первая отправка и первый ответ. Первая отправка пакета вплотную, если тишина перед ней меньше DELTA.
         */
        fun counts(k: Int, gap: Double, silence: Double): Pair<Double, Double> {
            val firstFull = if (silence >= DELTA) 1.0 else 0.0
            return if (gap < 0) (firstFull + 1) to (2.0 * k - 1 - firstFull)
            else if (gap >= DELTA) (2.0 * k - 1 + firstFull) to (1 - firstFull)
            else (k + firstFull) to (k - firstFull)
        }

        /** То же для моментов событий узла за период (Timing): промежуток к предыдущему (по кругу) меньше DELTA — вплотную. */
        /**
         * rx — моменты приходов: приём всегда стоит σ (несколько приёмов подряд у узла Y группового
     * с ценой σ_п давали расчёт заметно ниже замера). σ_п калибровки — отправка
         * сразу после приёма (поток 72 Б) и отправки подряд (4 × 72 Б без ожидания).
         */
        fun counts(events: DoubleArray, period: Double, rx: DoubleArray = DoubleArray(0)): Pair<Double, Double> {
            if (events.isEmpty()) return 0.0 to 0.0
            val e = events.sorted()
            var packed = 0.0
            val rxLeft = rx.sorted().toMutableList()
            val isRx = BooleanArray(e.size) { i -> rxLeft.indexOfFirst { Math.abs(it - e[i]) < 1e-12 }.let { j -> if (j >= 0) { rxLeft.removeAt(j); true } else false } }
            // Вплотную (σ_п) — только отправка сразу за отправкой (одна запись подряд — как поток 4 × 72 Б калибровки);
            // отправка сразу после приёма и любой приём — после паузы (σ). Без rx — как раньше (по времени).
            for (i in e.indices) {
                val prev = if (i == 0) e.size - 1 else i - 1
                val g = if (i == 0) e[0] + period - e.last() else e[i] - e[i - 1]
                if (g < DELTA && (rx.isEmpty() || (!isRx[i] && !isRx[prev]))) packed++ }
            return (e.size - packed) to packed
        }
    }

    fun summary(rtt: Double?): String = buildString {
        appendLine("КАЛИБРОВКА РАДИОМОДУЛЯ")
        fatal.forEach { appendLine("НЕ ГОДИТСЯ: $it") }
        warnings.forEach { appendLine("Предупреждение: $it") }
        if (lock) appendLine("Чередование «простой — поток обменов» (Wi-Fi не засыпает: keepalive); пар: " +
            patterns.joinToString(", ") { "${it.title} — ${it.dp.size}" + (if (it.slowDropped > 0) " (медленных отброшено ${it.slowDropped})" else "") })
        appendLine(if (lock) "Потоки (прирост мощности над соседними простоями по парам; энергия пакета = ΔP / пакетов в секунду):"
            else "Шаблоны (прирост мощности над простоем по циклам; энергия пакета = ΔP / пакетов в секунду):")
        appendLine("   шаблон                                           ΔP, мВт       пакетов/с  пакет, мс   E пакета, мкДж   модель − замер (в погрешностях)")
        for (p in patterns) appendLine("   %-46s %7s ± %4s   %7s   %8s   %10s   %s".format(p.title, f(p.mean * 1e3, 1), f(p.se * 1e3, 1), f(p.f, 2),
            f(p.d * 1e3, 1), f(p.mean / p.f * 1e6, 0), residuals[p.key]?.let { "%+.0f %%".format(-100 * it) + (zScores[p.key]?.let { z -> " (%+.1f)".format(-z) } ?: "") } ?: "—"))
        pAct?.let { (p, se, dt) -> val a = waitPatterns.getValue(ACT_BASE); val b = waitPatterns.getValue(ACT_SPIN)
            appendLine("P_акт = ${f(p * 1e3, 1)} ± ${f(se * 1e3, 1)} мВт (мощность активного телефона на критическом пути: занятое ожидание $ACT_US мкс " +
                "перед отправкой; цикл длиннее на ${f(dt * 1e3, 2)} мс; ${a.dp.size} и ${b.dp.size} пар; E цикла ${f(eW(a) * 1e6, 1)} и ${f(eW(b) * 1e6, 1)} мкДж" +
                (eM?.let { "" } ?: "") + ")") }
        if (!fitted) { appendLine("Модель не подобрана (мало шаблонов)."); return@buildString }
        appendLine("Модель радиомодуля: σ_р = ${f(sigma * 1e6, 1)} мкДж на сообщение; ρ_р = ${f(rho * 1e9, 2)} нДж/бит; " +
            "P_акт = ${f(power, 3)} Вт; τ = ${f(tau * 1e3, 0)} мс; E_проб = ${f(wake * 1e6, 0)} мкДж")
        if (hasPipelined) appendLine("Сообщение вплотную к предыдущему (≤ ${f(DELTA * 1e3, 0)} мс: отправка сразу после приёма, пакет без ожидания " +
            "ответа): σ_п = ${f(sigmaP * 1e6, 1)} мкДж" + (eM?.let { "; в умножениях поля ${f(sigmaP / it, 0)}" } ?: ""))
        eM?.let { appendLine("В умножениях поля (e_M = ${f(it * 1e6, 4)} мкДж): σ = ${f(sigma / it, 0)}; ρ = ${f(rho / it, 3)}; " +
            "π = ${f(power / it, 0)} в секунду; E_проб = ${f(wake / it, 0)}") }
        sigmaProt?.let { sp -> appendLine("Цена сообщения протокола (поток парного протокола через сеть, ${protoPattern!!.dp.size} пар, " +
            "${f(protoPattern!!.f, 1)} выполнений/с): σ_прот = ${f(sp * 1e6, 1)} мкДж ± ${f((seSigmaProt ?: 0.0) * 1e6, 1)} на сообщение " +
            "(сравнить с σ_р + ν_с; σ_р + ρ·576 = ${f((sigma + rho * 576) * 1e6, 1)} мкДж)") }
        for (k in protoPatterns.keys) if (k > 1) { val pk = protoPatterns.getValue(k)
            appendLine("Цена сообщения протокола при $k партнёрах (узел Z, ${pk.dp.size} пар, ${f(pk.f, 1)} выполнений/с, ${2 * k} сообщений на выполнение): " +
                "σ_прот($k) = ${f(sigmaProtK(k)!! * 1e6, 1)} мкДж ± ${f((seSigmaProtK(k) ?: 0.0) * 1e6, 1)}" +
                (sigmaProt?.let { "; к одному партнёру — ${f(sigmaProtK(k)!! / it, 2)}" } ?: "")) }
        sigmaProtInf()?.let { (a, se, b) -> val last = protoPatterns.lastEntry()
            val tail = protCurve().takeLast(3).map { it.second }
            appendLine("Предел цены сообщения при большом числе партнёров (подгонка σ = σ∞ + c/k^β по ${protCurve().size} точкам): " +
                "σ∞ = ${f(a * 1e6, 1)} мкДж ± ${f(se * 1e6, 1)}, β = ${f(b, 2)}" +
                (sigmaProt?.let { "; к одному партнёру — ${f(a / it, 2)}" } ?: "") +
                "; среднее трёх последних точек — ${f(tail.average() * 1e6, 1)} мкДж" +
                "; темп при ${last.key} партнёрах — ${f(last.value.f * 2 * last.key, 0)} сообщений/с" +
                (eM?.let { "; σ∞ в умножениях поля — ${f(a / it, 0)}" } ?: "")) }
        for (k in groupPatterns.keys) { val gk = groupPatterns.getValue(k)
            appendLine("Групповой протокол, узел Z, $k партнёров (${gk.dp.size} пар, ${f(gk.f, 1)} выполнений/с): E_гр($k) = ${f(eGroup(k)!! * 1e6, 1)} мкДж ± " +
                "${f((seGroup(k) ?: 0.0) * 1e6, 1)} на выполнение" + (groupMsgs[k]?.let { m -> "; сообщений узла Z ${f(m, 1)}, σ_гр($k) = ${f(sigmaGroup(k)!! * 1e6, 1)} мкДж на сообщение" +
                (sigmaProtK(k)?.let { sp -> " (к σ_прот($k) — ${f(sigmaGroup(k)!! / sp, 2)})" } ?: "") } ?: "")) }
        for (k in protoDelayed.keys) { val pk = protoDelayed.getValue(k)
            appendLine("Цена сообщения протокола при $k партнёрах, ответ партнёра через ${f(pk.delay * 1e3, 0)} мс (${pk.dp.size} пар, ${f(pk.f, 1)} выполнений/с): " +
                "σ_прот_з($k) = ${f(sigmaProtD(k)!! * 1e6, 1)} мкДж ± ${f((seSigmaProtD(k) ?: 0.0) * 1e6, 1)}" +
                (sigmaProtK(k)?.let { "; к ответу без задержки — ${f(sigmaProtD(k)!! / it, 2)}" } ?: "")) }
        if (hasWait) appendLine("Мощность ожидания ответа: P_ож = ${f(pWait * 1e3, 1)} мВт ± ${f((sePWait ?: 0.0) * 1e3, 1)} " +
            "(сверх простоя; σ_р, σ_п, ρ_р — без ожидания)")
        rhoRx?.let { appendLine("ρ_приём = ${f(it.first * 1e9, 2)} ± ${f(it.second * 1e9, 2)} нДж/бит (ответ ${RHO_SIZES[0]} и ${RHO_SIZES[1]} Б)") }
        rhoTx?.let { appendLine("ρ_отправка = ${f(it.first * 1e9, 2)} ± ${f(it.second * 1e9, 2)} нДж/бит (запрос ${RHO_SIZES[0]} и ${RHO_SIZES[1]} Б)") }
        if (lock) appendLine("Погрешность (стандартная ошибка): σ_р ± ${f((seSigma ?: 0.0) * 1e6, 1)} мкДж; σ_п ± ${f((seSigmaP ?: 0.0) * 1e6, 1)} мкДж; " +
            "σ_р + σ_п (обмен 72 Б) ± ${f(100 * (rseSum ?: 0.0), 1)} %; ρ_р ± ${f(100 * (rseRho ?: 0.0), 1)} %")
        if (!lock) appendLine("Энергия долгой паузы (хвост P·τ + пробуждение W): ${f(tail * 1e6, 0)} мкДж; τ — между ${f(tauRange.first * 1e3, 0)} и " +
            "${f(tauRange.second * 1e3, 0)} мс (точнее шаблоны не различают; для пауз протоколов важны P и этот хвост)")
        rtt?.let { appendLine("Время обмена (72 байта, ответ ноутбука): медиана ${f(it * 1e3, 2)} мс") }
        msgDelay?.let { appendLine("Время обмена после паузы короче τ (как у сообщений протокола): ${f(it * 1e3, 2)} мс") }
        if (rxEnergy.isNotEmpty()) appendLine("Энергия приёма после тишины (сверх модели), мкДж: " + rxEnergy.entries.joinToString("; ") { (g, v) ->
            "$g — ${f(v.average() * 1e6, 0)}" } + " (замер минус модель радиомодуля за цикл «тишина, приём, отправка»; блоков: " +
            rxEnergy.entries.joinToString(", ") { "${it.key} мс — ${it.value.size}" } + ")")
        appendLine("Наибольшее расхождение модели с замером по шаблонам: ${f(100 * maxResidual, 0)} %; " +
            "больше погрешности замера (|z| > 2): ${f(100 * maxSignificant, 0)} %")
        val bad = residuals.keys.filter { Math.abs(zScores[it] ?: 0.0) > 2 && Math.abs(residuals[it] ?: 0.0) > 0.3 }
        if (bad.isNotEmpty()) appendLine("Шаблоны, расходящиеся с моделью сверх погрешности: " + patterns.filter { it.key in bad }.joinToString("; ") { it.title })
        if (valid && sigma < 0.05 * maxOf(sigmaP, 1e-12) + 1e-6) appendLine("Примечание: σ_р ≈ 0 — цена сообщения после паузы не отделилась " +
            "от бодрствования во время обмена (P_акт·время обмена); для протоколов важна их сумма, она определена")
        if (valid && maxSignificant > 0.3) appendLine("Внимание: модель расходится с замером больше чем на 30 % — шаблоны шумные (фоновая активность, " +
            "мало циклов); параметры годятся для оценки, но калибровку лучше повторить")
        appendLine(if (valid) "ИТОГ: калибровка радиомодуля годная" else "ИТОГ: калибровка радиомодуля НЕ годная (параметры модели вне допустимых значений)")
    }
}
