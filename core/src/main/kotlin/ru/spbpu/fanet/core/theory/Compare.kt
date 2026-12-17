package ru.spbpu.fanet.core.theory

import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.theory.ResultFile.Companion.CONTINUOUS
import ru.spbpu.fanet.core.theory.ResultFile.Companion.NO_RADIO
import ru.spbpu.fanet.core.theory.ResultFile.Companion.names
import java.util.Locale

/**
 * Сравнение теории и эксперимента по разделу 2.7 отчёта.
 *
 * Модель — (13): Ê = V + ρb + σN_с; весь протокол — (34): Ê_Σ = Ê_Z + n·Ê_Y. Расчёт — уточнённый (κ, измеренные
 * на телефоне, и расходы программы); справочно — κ по (22).
 *
 * 1. Главный критерий — отношения энергий протоколов без радио (только вычисления): эксперимент / расчёт в пределах
 *    ±15 % (или двух стандартных ошибок замера). Протоколы, у которых вычислений меньше V_MIN умножений на узел, — вне
 *    применимости: их энергию определяют расходы программы, а не криптография.
 * 2. Поправочные множители γ = E_изм / E (10) каждого протокола и интервал (11): если γ протоколов лежат в γ̄ ± ε,
 *    отношение расчётных энергий отличается от измеренного не больше чем в (γ̄ + ε)/(γ̄ − ε) раз.
 * 3. С радио: (13) не учитывает энергию ожидания (раздел 2.4); разность «замер − расчёт» — её оценка (ограничение 7.1, п. 1).
 */
object Compare {
    private fun f(x: Double, d: Int = 2) = String.format(Locale("ru"), "%.${d}f", x)
    private fun big(x: Double) = when {
        x >= 1e6 -> String.format(Locale("ru"), "%.2f млн", x / 1e6)
        x >= 1e4 -> String.format(Locale("ru"), "%.0f тыс.", x / 1e3)
        else -> String.format(Locale("ru"), "%.0f", x)
    }

    /** Допуск, в котором отношение считается подтверждённым: ±15 % (или две стандартные ошибки замера, если больше). */
    const val TOL = 0.15
    /**
     * Граница применимости, умножений на узел: при меньших вычислениях энергию определяют расходы программы, которые
     * модель описывает грубо. Оценка по замеру парного протокола: не описанный моделью остаток —
     * около 30 умножений на узел за выполнение; чтобы он был не больше 15 %, вычислений нужно от 30 / 0,15 = 200.
     */
    const val V_MIN = 200.0

    private val byKind = object : Comparator<ResultFile.Row> {
        override fun compare(a: ResultFile.Row, b: ResultFile.Row): Int = Theory.KINDS.indexOf(a.kind).compareTo(Theory.KINDS.indexOf(b.kind))
    }

    /** Несколько файлов эксперимента (с радио и без) — в один: строки вместе, у одинаковых настроек — последний файл. */
    fun merge(exps: List<ResultFile>): ResultFile {
        if (exps.size == 1) return exps[0]
        val rows = LinkedHashMap<ResultFile.Key, ResultFile.Row>()
        for (e in exps) for (r in e.rows.filter { it.node != "Σ" }) rows[r.key] = r
        val meta = LinkedHashMap(exps.last().meta)
        meta["date"] = exps.joinToString(", ") { it.meta["date"] ?: "" }
        meta["preset"] = exps.joinToString("; ") { it.meta["preset"] ?: "" }
        return ResultFile(meta, rows.values.toList(), "")
    }

    fun run(theory: ResultFile, exp: ResultFile, date: String): String = buildString {
        val th = theory.rows.associateBy { it.key }
        appendLine("# FANET KE — сравнение теории и эксперимента")
        appendLine("type = compare")
        appendLine("date = $date")
        appendLine("theory = ${theory.meta["device"]}, расчёт ${theory.meta["date"]} (${theory.meta["params"]})")
        appendLine("experiment = ${exp.meta["device"]}, прогон ${exp.meta["date"]} (${exp.meta["preset"] ?: ""})")
        appendLine()
        appendLine("СРАВНЕНИЕ ТЕОРИИ И ЭКСПЕРИМЕНТА (раздел 2.7 отчёта)")
        appendLine("Модель (13): Ê = V + ρb + σN_с, весь протокол Ê_Σ = Ê_Z + n·Ê_Y. Расчёт — уточнённый: κ операций, измеренные на этом")
        appendLine("телефоне, и расходы программы ν₀ + ν·N_с; справочно — κ по (22). Энергия ожидания не учитывается (раздел 2.4).")
        val expRows = if (exp.rows.any { it.node == "Σ" }) exp.rows else exp.rows + Theory.sigma(exp.rows)
        val matched = expRows.filter { th.containsKey(it.key) }
        if (matched.isEmpty()) { appendLine("Нет общих настроек (протокол, узел, n, режим)."); return@buildString }
        val sigmaOnly = matched.any { it.node == "Σ" }
        val main = if (sigmaOnly) matched.filter { it.node == "Σ" } else matched
        /** Расчёт для строки: уточнённый, если есть, иначе по (22). */
        fun model(t: ResultFile.Row) = t.alt ?: t.e
        fun vModel(t: ResultFile.Row) = th[ResultFile.Key(t.kind, t.node, t.n, NO_RADIO)]?.let { model(it) } ?: t.v
        fun applicable(t: ResultFile.Row) = vModel(t) >= V_MIN * (if (t.node == "Σ") 1.0 + t.n else 1.0)

        var total = 0; var within = 0; var sameWinner = 0; var outside = 0
        val devs = ArrayList<Pair<Double, String>>()
        // С радио по модели радиомодуля — второй критерий; применимость не ограничивается: энергию определяет радио
        val radioModel = theory.meta["radio"] != null
        var rTotal = 0; var rWithin = 0; var rSame = 0
        val rDevs = ArrayList<Pair<Double, String>>()
        fun ratios(regime: String, counted: Boolean) {
            val groups = main.filter { it.regime == regime }.groupBy { it.node to it.n }.toSortedMap(object : Comparator<Pair<String, Int>> {
                override fun compare(a: Pair<String, Int>, b: Pair<String, Int>) = if (a.first != b.first) a.first.compareTo(b.first) else a.second.compareTo(b.second)
            })
            appendLine("   отношение                                   эксперимент     расчёт   эксп./расчёт  вывод «что дешевле»")
            for ((g, list) in groups) {
                if (list.size < 2) continue
                appendLine("   ${when (g.first) { "Σ" -> "весь протокол"; "Z" -> "узел Z"; else -> "узел Y₁" }}, n = ${g.second}:")
                val sorted = list.sortedWith(byKind)
                for (i in sorted.indices) for (j in i + 1 until sorted.size) {
                    var a = sorted[i]; var b = sorted[j]
                    var ta = th.getValue(a.key); var tb = th.getValue(b.key)
                    if (model(ta) < model(tb)) { val x = a; a = b; b = x; val y = ta; ta = tb; tb = y }
                    val re = a.e / b.e; val rm = model(ta) / model(tb); val r22 = ta.e / tb.e
                    val err = Math.sqrt((a.rse ?: 0.0).let { it * it } + (b.rse ?: 0.0).let { it * it })
                    val dev = re / rm - 1
                    val ok = Math.abs(dev) <= maxOf(TOL, 2 * err)
                    val win = (re > 1) == (rm > 1)
                    val inside = if (regime == CONTINUOUS && radioModel) true else applicable(ta) && applicable(tb)
                    val name = "${names[a.kind]} / ${names[b.kind]}"
                    if (counted && regime == CONTINUOUS) { rTotal++; if (ok) rWithin++; if (win) rSame++; rDevs.add(dev to "$name, n = ${g.second}") }
                    else if (counted) {
                        if (inside) { total++; if (ok) within++; if (win) sameWinner++; devs.add(dev to "$name, n = ${g.second}") } else outside++
                    }
                    appendLine("     %-40s %7s ± %2.0f %%  %7s   %6s %s  %s%s".format(name, f(re), 100 * err, f(rm), f(re / rm), if (ok) "✓" else "✗",
                        if (win) "совпал" else "НЕ СОВПАЛ (эксп.: дешевле ${names[if (re > 1) b.kind else a.kind]})",
                        if (!inside) "  (вне применимости: V < ${V_MIN.toInt()} на узел)" else ""))
                    if (ta.alt != null) appendLine("     %-40s %22s %7s   %6s   (κ по (22))".format("", "", f(r22), f(re / r22)))
                }
            }
        }

        // 1. Без радио — главный критерий
        val hasNoRadio = main.any { it.regime == NO_RADIO }
        appendLine()
        appendLine("1. Отношения энергий протоколов без радио (только вычисления) — главный критерий" + if (sigmaOnly) ", весь протокол Σ" else ", по узлу")
        if (hasNoRadio) ratios(NO_RADIO, true) else appendLine("   прогона без радио нет")

        // 2. Поправочные множители γ и интервал (11)
        appendLine()
        appendLine("2. Поправочные множители γ = E_изм / E (10), без радио" + (if (sigmaOnly) ", весь протокол Σ" else ""))
        val nr = main.filter { it.regime == NO_RADIO }.sortedWith(object : Comparator<ResultFile.Row> {
            override fun compare(a: ResultFile.Row, b: ResultFile.Row) = if (a.kind != b.kind) byKind.compare(a, b) else if (a.n != b.n) a.n.compareTo(b.n) else a.node.compareTo(b.node)
        })
        val gammas = ArrayList<Double>(); val gByN = java.util.TreeMap<Int, ArrayList<Double>>()
        if (nr.isEmpty()) appendLine("   прогона без радио нет") else {
            appendLine("   протокол           узел  n     E_изм          расчёт    γ        κ по (22)   γ (22)")
            for (r in nr) {
                val t = th.getValue(r.key); val g = r.e / model(t)
                if (applicable(t)) { gammas.add(g); gByN.getOrPut(r.n) { ArrayList() }.add(g) }
                appendLine("   %-20s %-4s %2d  %10s ± %2.0f %%  %10s  %6s     %10s  %6s%s".format(names[r.kind], r.node, r.n, big(r.e), 100 * (r.rse ?: 0.0),
                    big(model(t)), f(g), big(t.e), f(r.e / t.e), if (applicable(t)) "" else "   вне применимости"))
            }
            // Интервал (11): протоколы сравниваются при одном n, поэтому γ̄ и ε — по каждому n; справочно — по всем n
            fun bound(v: List<Double>): String {
                val gMin = v.min(); val gMax = v.max(); val gm = (gMin + gMax) / 2; val eps = (gMax - gMin) / 2
                return "γ ${f(gMin)}–${f(gMax)}, γ̄ = ${f(gm)}, ε = ${f(eps)} → по (11) не больше ±${f(100 * ((gm + eps) / (gm - eps) - 1), 0)} %"
            }
            if (gammas.size >= 2) {
                appendLine("   В пределах применимости, интервал (11) для отношений протоколов при одном n:")
                for ((n, v) in gByN) if (v.size >= 2) appendLine("     n = $n: ${bound(v)}")
                appendLine("     все n вместе (справочно): ${bound(gammas)}")
            }
        }

        // 3. С радио — энергия ожидания
        val radio = main.filter { it.regime == CONTINUOUS }
        if (radio.isNotEmpty() && radioModel) {
            appendLine()
            appendLine("3. С радио: модель радиомодуля (σ_р на сообщение, ρ_р на бит, бодрствование π_р·Σ min(пауза, τ), пробуждения) — второй критерий")
            appendLine("   протокол             узел  n     E_изм          расчёт   эксп./расчёт   длительность замер / расчёт, мс   бодрствование по расчёту, мс")
            for (r in radio.sortedWith(object : Comparator<ResultFile.Row> {
                override fun compare(a: ResultFile.Row, b: ResultFile.Row) = if (a.kind != b.kind) byKind.compare(a, b) else a.n.compareTo(b.n)
            })) {
                val t = th.getValue(r.key); val m = model(t)
                val z = matched.firstOrNull { it.kind == r.kind && it.n == r.n && it.regime == CONTINUOUS && it.node == "Z" }
                val tz = th[ResultFile.Key(r.kind, "Z", r.n, CONTINUOUS)]
                appendLine("   %-20s %-4s %2d  %10s ± %2.0f %%  %10s   %6s        %s        %s".format(names[r.kind], r.node, r.n, big(r.e), 100 * (r.rse ?: 0.0), big(m),
                    f(r.e / m), if (z != null && z.t > 0 && tz != null) "Z: %s / %s".format(f(z.t * 1e3, 1), f(tz.t * 1e3, 1)) else "",
                    tz?.tAlt?.let { "Z: " + f(it * 1e3, 1) } ?: ""))
            }
            appendLine("   Отношения с радио:")
            ratios(CONTINUOUS, true)
        } else if (radio.isNotEmpty()) {
            appendLine()
            appendLine("3. С радио: замер и расчёт по (13); разность — энергия ожидания, которую (13) не учитывает (раздел 2.4, ограничение 7.1, п. 1)")
            appendLine("   протокол           узел  n     E_изм          расчёт (13)   доля ожидания   длительность, мс: вычисления + ожидание")
            val shares = HashMap<ProtocolKind, ArrayList<Double>>()
            for (r in radio.sortedWith(object : Comparator<ResultFile.Row> {
                override fun compare(a: ResultFile.Row, b: ResultFile.Row) = if (a.kind != b.kind) byKind.compare(a, b) else a.n.compareTo(b.n)
            })) {
                val t = th.getValue(r.key); val m = model(t); val share = 1 - m / r.e
                shares.getOrPut(r.kind) { ArrayList() }.add(share)
                val z = matched.firstOrNull { it.kind == r.kind && it.n == r.n && it.regime == CONTINUOUS && it.node == "Z" }
                appendLine("   %-20s %-4s %2d  %10s ± %2.0f %%  %10s      %5s %%        %s".format(names[r.kind], r.node, r.n, big(r.e), 100 * (r.rse ?: 0.0), big(m),
                    f(100 * share, 0), z?.tWait?.let { w -> "узел Z: %s + %s".format(f((z.tOwn ?: 0.0) * 1e3, 1), f(w * 1e3, 1)) } ?: ""))
            }
            appendLine("   Отношения с радио (справочно: замер включает энергию ожидания, расчёт — нет):")
            ratios(CONTINUOUS, false)
            appendLine("   Доля ожидания по протоколам: " + shares.entries.sortedBy { Theory.KINDS.indexOf(it.key) }.joinToString("; ") { (k, v) ->
                "${names[k]} ${f(100 * v.min(), 0)}–${f(100 * v.max(), 0)} %" })
        }

        // 4. Выводы
        appendLine()
        appendLine("4. Выводы")
        if (total > 0) {
            appendLine("   Без радио, в пределах применимости: отношений $total; в пределах ±${(TOL * 100).toInt()} % (или 2 стандартных ошибок замера): $within; " +
                "вывод «какой протокол дешевле» совпал: $sameWinner из $total." + if (outside > 0) " Вне применимости (V < ${V_MIN.toInt()} умножений на узел): $outside." else "")
            val med = devs.map { Math.abs(it.first) }.sorted().let { it[it.size / 2] }
            appendLine("   Медиана расхождения отношений: ${f(100 * med, 0)} %.")
            val worst = devs.sortedByDescending { Math.abs(it.first) }.take(3).filter { Math.abs(it.first) > TOL }
            if (worst.isNotEmpty()) {
                appendLine("   Наибольшие расхождения:")
                worst.forEach { appendLine("     ${it.second}: эксп./расчёт − 1 = ${f(100 * it.first, 0)} %") }
            }
        } else if (hasNoRadio) appendLine("   Все сравненные протоколы — вне применимости (V < ${V_MIN.toInt()} умножений на узел).")
        if (radio.isNotEmpty() && radioModel && rTotal > 0) {
            val med = rDevs.map { Math.abs(it.first) }.sorted().let { it[it.size / 2] }
            appendLine("   С радио, модель радиомодуля: отношений $rTotal; в пределах ±${(TOL * 100).toInt()} % (или 2 стандартных ошибок): $rWithin; " +
                "вывод «какой протокол дешевле» совпал: $rSame из $rTotal; медиана расхождения ${f(100 * med, 0)} %.")
            val worst = rDevs.sortedByDescending { Math.abs(it.first) }.take(3).filter { Math.abs(it.first) > TOL }
            if (worst.isNotEmpty()) { appendLine("   Наибольшие расхождения с радио:"); worst.forEach { appendLine("     ${it.second}: эксп./расчёт − 1 = ${f(100 * it.first, 0)} %") } }
        } else if (radio.isNotEmpty()) appendLine("   С радио энергия замера включает ожидание (радиомодуль активен, пока узел ждёт и считает) — см. п. 3; модель (13) его не содержит.")
    }
}

/**
 * Сравнение в Markdown: итог, таблица энергий всего протокола (Σ), отношения протоколов; полный текст
 * сравнения — в свёрнутом блоке. preface — Markdown перед таблицами (стенд: телефоны и узлы).
 */
object CompareMd {
    private val f = ru.spbpu.fanet.core.meter.MdReport
    /** Краткая сводка последнего doc — для окна ноутбука и экрана телефона. */
    var lastBrief = ""; private set
    /** Отчёт последнего doc для окна ноутбука: таблицы простым текстом, строки до 72 знаков. */
    var lastConsole = ""; private set
    /** Короткие имена протоколов для таблиц в окне ноутбука. */
    val short = mapOf(ProtocolKind.GROUP to "групповой", ProtocolKind.PAIRWISE to "парный", ProtocolKind.PAIRWISE_INV to "парный обр.",
        ProtocolKind.DH25519 to "DH 25519", ProtocolKind.DHP256 to "DH P-256")
    fun doc(title: String, theory: ResultFile, exp: ResultFile, compareText: String, preface: String = "", tol: Double = 0.15, headline: String? = null): String = buildString {
        val thMap = theory.rows.associateBy { it.key }
        val expRows = if (exp.rows.any { it.node == "Σ" }) exp.rows else exp.rows + Theory.sigma(exp.rows)
        val sums = expRows.filter { it.node == "Σ" && thMap.containsKey(it.key) }
        fun calc(r: ResultFile.Row) = thMap.getValue(r.key).let { it.alt ?: it.e }
        val regimes = sums.map { it.regime }.distinct()
        // Отношения: внутри одного режима и n, все пары протоколов
        class Ratio(val a: ResultFile.Row, val b: ResultFile.Row) {
            val ex = b.e / a.e; val th = calc(b) / calc(a); val q = ex / th
            val err = Math.sqrt(Math.pow(a.rse ?: 0.0, 2.0) + Math.pow(b.rse ?: 0.0, 2.0))
            val winner = (ex > 1) == (th > 1)
            /** Замер не различает протоколы (отношение в пределах погрешности от 1) — «что дешевле» не судим. */
            val tie = Math.abs(ex - 1) <= maxOf(err, 0.01)
            fun cheaper() = when { tie -> "поровну (в пределах ошибки)"; winner -> "совпало"; else -> "НЕ совпало" }
        }
        val ratios = ArrayList<Ratio>()
        for (reg in regimes) for (n in sums.filter { it.regime == reg }.map { it.n }.distinct()) {
            val rs = sums.filter { it.regime == reg && it.n == n }
            for (i in rs.indices) for (j in i + 1 until rs.size) ratios.add(Ratio(rs[i], rs[j]))
        }
        val within = ratios.count { Math.abs(it.q - 1) <= tol }
        val wins = ratios.count { it.winner || it.tie }
        val worst0 = sums.mapNotNull { it.rse }.maxOrNull() ?: 0.0
        lastBrief = buildString {
            appendLine("Отношения протоколов в пределах ±${(tol * 100).toInt()} %: $within из ${ratios.size}; «что дешевле» совпало: $wins из ${ratios.size}")
            val w2 = sums.mapNotNull { it.rse }.maxOrNull() ?: 0.0
            if (w2 > 0.05) appendLine("Внимание: стандартная ошибка замера до ${f.f(100 * w2, 0)} % — сравнение ненадёжно")
            for (r in sums) appendLine("  %-22s n = %-2d %s  замер / расчёт %s".format(ResultFile.names[r.kind] ?: r.kind.name, r.n,
                if (r.regime == ResultFile.NO_RADIO) "без радио" else "с радио  ", f.f(r.e / calc(r))))
        }
        lastConsole = buildString {
            val bar = "-".repeat(72)
            appendLine(bar); appendLine("СРАВНЕНИЕ ЗАМЕРОВ И РАСЧЁТОВ"); appendLine(bar)
            for (reg in regimes) {
                val rows = sums.filter { it.regime == reg }
                appendLine("Весь протокол${if (reg == ResultFile.NO_RADIO) " (без радио)" else ""}:")
                appendLine("  %-12s %2s  %10s %6s  %10s  %8s".format("протокол", "n", "замер", "ошибка", "расчёт", "зам/расч"))
                for (r in rows) appendLine("  %-12s %2d  %10s %6s  %10s  %8s".format(short[r.kind] ?: r.kind.name, r.n, f.g(r.e), f.pct(r.rse), f.g(calc(r)), f.f(r.e / calc(r))))
                val q = rows.map { it.e / calc(it) }
                if (q.isNotEmpty()) appendLine("  замер / расчёт: от ${f.f(q.min())} до ${f.f(q.max())}, среднее ${f.f(q.average())}")
                val rr = ratios.filter { it.a.regime == reg }
                if (rr.isNotEmpty()) {
                    appendLine("Отношения протоколов (главный критерий, допуск ±${(tol * 100).toInt()} %):")
                    appendLine("  %-25s %10s %6s %6s    %s".format("отношение", "замер", "расчёт", "з/р", "дешевле"))
                    for (r in rr) appendLine("  %-25s %10s %6s %6s %s  %s".format("${short[r.b.kind]} / ${short[r.a.kind]}",
                        f.f(r.ex) + " " + f.pct(r.err), f.f(r.th), f.f(r.q), if (Math.abs(r.q - 1) <= tol) "✓" else "✗", r.cheaper()))
                }
            }
            appendLine("Итог: в допуске $within из ${ratios.size}; «что дешевле» совпало $wins из ${ratios.size}")
            if (worst0 > 0.05) appendLine("Внимание: стандартная ошибка замера до ${f.f(100 * worst0, 0)} % — сравнение ненадёжно")
        }
        appendLine("# $title")
        appendLine()
        // Главный итог стенда — по тихому узлу (headline); итог по сумме узлов — справочно
        if (headline != null) { appendLine(headline.trimEnd()); appendLine() }
        val sumHead = "Итог: отношений протоколов в пределах ±${(tol * 100).toInt()} % — $within из ${ratios.size}; «что дешевле» совпало — $wins из ${ratios.size}"
        if (headline == null) appendLine((if (ratios.isNotEmpty() && within == ratios.size) "✅ " else "⚠️ ") + "**$sumHead**")
        else appendLine("По сумме всех узлов (справочно; ошибка суммы — от шумных телефонов): " + sumHead.removePrefix("Итог: "))
        appendLine()
        // Шумный замер — сравнение ненадёжно
        val worst = sums.mapNotNull { it.rse }.maxOrNull() ?: 0.0
        if (worst > 0.05 && headline == null) appendLine("⚠️ Стандартная ошибка замера до ${f.f(100 * worst, 0)} % — сравнение ненадёжно: повторите замер в более спокойной сети.\n")
        append(f.table(listOf("Сведения", ""), listOf(
            listOf("Теория", "${theory.meta["device"]}, расчёт ${theory.meta["date"]}"),
            listOf("Эксперимент", "${exp.meta["device"]}, ${exp.meta["date"]} (${exp.meta["preset"] ?: ""})"),
            listOf("Версия", ru.spbpu.fanet.core.Version.NAME))))
        appendLine()
        if (preface.isNotBlank()) { append(preface.trimEnd()); appendLine(); appendLine() }
        for (reg in regimes) {
            appendLine("## Весь протокол — ${if (reg == ResultFile.NO_RADIO) "без радио" else "с радио"}")
            appendLine()
            append(f.table(listOf("Протокол", "n", "Замер", "Ст. ошибка", "Расчёт", "Замер / расчёт"),
                sums.filter { it.regime == reg }.map { r -> listOf(ResultFile.names[r.kind] ?: r.kind.name, r.n.toString(), f.g(r.e), f.pct(r.rse), f.g(calc(r)), f.f(r.e / calc(r))) },
                setOf(1, 2, 3, 4, 5)))
            appendLine()
            val rr = ratios.filter { it.a.regime == reg }
            if (rr.isNotEmpty()) {
                appendLine("### Отношения протоколов (главный критерий)")
                appendLine()
                append(f.table(listOf("Отношение", "n", "Замер", "Расчёт", "Замер / расчёт", "±${(tol * 100).toInt()} %", "Что дешевле"),
                    rr.map { r -> listOf("${ResultFile.names[r.b.kind]} / ${ResultFile.names[r.a.kind]}", r.a.n.toString(), f.f(r.ex) + " " + f.pct(r.err), f.f(r.th),
                        f.f(r.q), if (Math.abs(r.q - 1) <= tol) "✓" else "✗", r.cheaper().let { if (it == "НЕ совпало") "**не совпало**" else it }) }, setOf(1, 2, 3, 4)))
                appendLine()
            }
        }
        if (sums.isNotEmpty()) {
            val units = if (exp.meta["params"]?.contains("каждого телефона") == true || exp.meta["preset"]?.contains("стенд") == true) "мкДж" else "умножений поля"
            appendLine("Единицы энергии — $units.\n")
        }
        append(f.details("Полный текст сравнения", "```\n" + compareText.trimEnd() + "\n```"))
    }
}
