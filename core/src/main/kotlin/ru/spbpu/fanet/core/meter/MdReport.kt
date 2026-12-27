package ru.spbpu.fanet.core.meter

import java.util.Locale

/**
 * Отчёты в Markdown. Строение отчёта:
 *   1. заголовок (вид, телефон, версия, дата) и таблица сведений;
 *   2. итог — одной строкой, сразу под заголовком;
 *   3. главные результаты — таблицы (собирает вызывающий по объектам результата);
 *   4. подробный журнал замера — в свёрнутом блоке, как был (по нему же программа читает отчёт).
 *
 * Первая строка содержит «версия X.Y.Z» (CalibFromReports.version), а строка «ИТОГ: …» и все величины журнала
 * остаются в подробном журнале — прежний разбор отчётов работает без изменений.
 */
object MdReport {
    private val ru = Locale("ru")
    fun f(x: Double, d: Int = 2) = String.format(ru, "%.${d}f", x)
    /** Три значащие цифры. */
    fun g(x: Double) = when {
        x == 0.0 -> "0"
        Math.abs(x) >= 1000 -> String.format(ru, "%,.0f", x).replace(' ', ' ')
        Math.abs(x) >= 100 -> f(x, 0)
        Math.abs(x) >= 10 -> f(x, 1)
        Math.abs(x) >= 1 -> f(x, 2)
        else -> String.format(ru, "%.3g", x)
    }
    fun pct(x: Double?) = x?.let { "±" + f(100 * it, if (it < 0.1) 1 else 0) + " %" } ?: ""

    fun table(head: List<String>, rows: List<List<String>>, right: Set<Int> = emptySet()): String = buildString {
        appendLine("| " + head.joinToString(" | ") + " |")
        appendLine("|" + head.indices.joinToString("|") { if (it in right) "---:" else "---" } + "|")
        for (r in rows) appendLine("| " + r.joinToString(" | ") { it.replace("|", "\\|") } + " |")
    }

    fun details(summary: String, body: String) = "<details><summary>$summary</summary>\n\n$body\n</details>\n"

    /** Сведения из шапки журнала: заголовок, телефон, условия (✓ / ✗ / •), «ИТОГ». */
    class Head(val title: String, val version: String, val date: String, val device: String, val conditions: List<Pair<Char, String>>,
               val duration: String?, val verdict: String?)

    fun head(log: String): Head {
        val lines = log.lines()
        val first = lines.firstOrNull() ?: ""
        val m = Regex("""^FANET KE, (.+), версия ([0-9.]+), (.+)$""").find(first)
        val device = lines.firstOrNull { it.startsWith("Устройство: ") }?.removePrefix("Устройство: ") ?: ""
        val cond = lines.mapNotNull { l -> val t = l.trim(); if (t.length > 2 && t[0] in "✓✗•" && t[1] == ' ') t[0] to t.substring(2) else null }
        val dur = lines.lastOrNull { it.startsWith("Длительность") }?.substringAfter(": ")
        val verdict = lines.lastOrNull { it.startsWith("ИТОГ: ") }?.removePrefix("ИТОГ: ")
            ?: lines.lastOrNull { it.startsWith("ЗАМЕР ОСТАНОВЛЕН") || it.startsWith("КАЛИБРОВКА НЕДЕЙСТВИТЕЛЬНА") }
        return Head(m?.groupValues?.get(1) ?: first, m?.groupValues?.get(2) ?: "", m?.groupValues?.get(3) ?: "", device, cond, dur, verdict)
    }

    /**
     * Документ: заголовок, сведения, итог, главные результаты (body, Markdown), журнал. good — итог годный (✅), иначе ⚠️;
     * null — без отметки (прогон протоколов).
     */
    fun doc(log: String, body: String, good: Boolean? = null, verdict: String? = null, title: String? = null): String = buildString {
        val h = head(log)
        val name = h.device.substringBefore(" (")
        appendLine("# ${(title ?: h.title).replaceFirstChar { it.uppercase() }} — $name, версия ${h.version}, ${h.date}")
        appendLine()
        val v = verdict ?: h.verdict
        if (v != null) appendLine((when (good) { true -> "✅ "; false -> "⚠️ "; null -> "" }) + "**Итог: ${v.replaceFirstChar { it.lowercase() }}**\n")
        val bad = h.conditions.filter { it.first == '✗' }
        val info = ArrayList<List<String>>()
        info.add(listOf("Телефон", h.device))
        h.duration?.let { info.add(listOf("Длительность", it)) }
        if (h.conditions.isNotEmpty()) info.add(listOf("Условия замера",
            if (bad.isEmpty()) "в порядке (${h.conditions.count { it.first == '✓' }} из ${h.conditions.size} проверок)"
            else "отклонения: " + bad.joinToString("; ") { it.second }))
        append(table(listOf("Сведения", ""), info))
        appendLine()
        append(body.trimEnd()).append("\n\n")
        append(details("Подробный журнал замера", "```\n" + log.trimEnd() + "\n```"))
    }

    // ── калибровка процессора ─────────────────────────────────────────────────────────────────────────────────────

    fun cpu(c: CpuCalibration): String = buildString {
        val eM = c.eM
        appendLine("## Результаты")
        appendLine()
        val rows = ArrayList<List<String>>()
        if (eM != null) {
            rows.add(listOf("e_M — умножение в поле", g(eM * 1e6) + " мкДж", pct(c.eMrse), "1"))
            c.eA?.let { rows.add(listOf("e_A — сложение в поле", g(it * 1e9) + " нДж", pct(c.eArse), g(it / eM))) }
            c.eMp?.let { rows.add(listOf("умножение в поле P-256", g(it * 1e6) + " мкДж", pct(c.eMpRse), g(it / eM))) }
            for ((kind, st) in c.ops) {
                val key = CpuCalibration.OP_KEYS[kind] ?: continue
                rows.add(listOf(CpuCalibration.OPS[kind] ?: key, g(st.e * 1e6) + " мкДж", pct(st.rse), g(st.e / eM)))
            }
            c.nu?.let { (n0, n1) -> rows.add(listOf("ν₀ — программа, на выполнение", "", "", g(n0))); rows.add(listOf("ν — программа, на сообщение в памяти", "", "", g(n1))) }
            c.nuMsg?.let { rows.add(listOf("ν_с — программа, на сообщение через сеть", g(c.msgCost!!.first * 1e6) + " мкс", "", g(it))) }
        }
        append(table(listOf("Операция", "Энергия", "Ст. ошибка", "в умножениях (κ)"), rows, setOf(1, 2, 3)))
        appendLine()
        c.burst?.let { b -> appendLine("**Вспышки вычислений** (${CpuCalibration.BURST_OPS} умножений, пауза ${CpuCalibration.BURST_PAUSE_MS} мс): " +
            "в ${f(b[0])} раза медленнее непрерывной нагрузки — множитель времени вычислений в протоколе.\n") }
        c.r?.let { appendLine("r = ${f(it)} (по циклам ${f(c.rLow ?: it)}…${f(c.rHigh ?: it)}).\n") }
        val cyc = table(listOf("Цикл", "P простоя, Вт", "P умн., Вт", "v умн., млн/с", "e_M, мкДж", "e_A, нДж", "учтён"),
            c.cycles.map { listOf(it.index.toString(), f(it.pIdleM, 3), f(it.pM, 3), f(it.rateM / 1e6, 3), f(it.eM * 1e6, 4), f(it.eA * 1e9, 1),
                if (it.used) "да" else "нет — ${it.reason}") }, setOf(1, 2, 3, 4, 5))
        append(details("Циклы калибровки", cyc + (if (c.warnings.isEmpty()) "" else "\n" + c.warnings.joinToString("\n") { "- $it" } + "\n")))
    }

    /** Итог калибровки процессора одной строкой — для экрана телефона. */
    fun cpuBrief(c: CpuCalibration): String = "Процессор: " + (if (!c.valid) "НЕ годная — " + (c.fatal.firstOrNull() ?: "повторите") else if (!c.precisionOk)
        "неточная — e_M ${pct(c.eMrse)}, e_A ${pct(c.eArse)}" else "годная") +
        (c.eM?.let { " · e_M ${g(it * 1e6)} мкДж ${pct(c.eMrse)}" } ?: "") + (c.burst?.let { " · вспышки ×${f(it[0])}" } ?: "") +
        (c.msgCost?.let { " · на сообщение ${f(it.first * 1e6, 0)} мкс" } ?: "")

    /** Итог калибровки радиомодуля одной строкой — для экрана телефона. */
    fun radioBrief(rc: RadioCalibration): String = "Радиомодуль: " + (if (!rc.valid) "НЕ годная — " + (rc.fatal.firstOrNull() ?: "параметры модели вне допустимых значений") else if (rc.maxSignificant > 0.3) "годная, но шумная" else "годная") +
        (if (rc.fitted && rc.lock) " · σ_р ${g(rc.sigma * 1e6)} мкДж · σ_п ${g(rc.sigmaP * 1e6)} мкДж · ρ_р ${f(rc.rho * 1e9)} нДж/бит" + (if (rc.hasWait) " · P_ож ${f(rc.pWait * 1e3, 1)} мВт" else "") + " · обмен 72 Б ${pct(rc.rseSum)}"
        else if (rc.fitted) " · σ_р ${g(rc.sigma * 1e6)} мкДж · σ_п ${g(rc.sigmaP * 1e6)} мкДж · P_акт ${f(rc.power, 3)} Вт · τ ${f(rc.tau * 1e3, 0)} мс" else "")

    /** Итог серии протокола одной строкой — для экрана телефона. */
    fun protoBrief(title: String, m: ProtoMeasurement): String = title.replace("DH с подписью ", "DH ") + ": " +
        (m.mean?.let { "E ${g(it * 1e6)} мкДж ${pct(m.rse)}" } ?: "замер не удался") + (m.runSec?.let { " · ${f(it * 1e3)} мс" } ?: "")

    // ── калибровка радиомодуля ────────────────────────────────────────────────────────────────────────────────────

    fun radio(rc: RadioCalibration, rtt: Double?): String = buildString {
        appendLine("## Модель радиомодуля")
        appendLine()
        if (!rc.fitted) { appendLine("Модель не подобрана: мало годных шаблонов.\n") } else {
            val eM = rc.eM
            fun inM(j: Double) = eM?.let { g(j / it) } ?: "—"
            val rows = ArrayList<List<String>>()
            fun se(x: Double?, u: Double, unit: String) = x?.let { " ± " + g(it * u) + unit } ?: ""
            rows.add(listOf("σ_р — сообщение после паузы", g(rc.sigma * 1e6) + " мкДж" + se(rc.seSigma, 1e6, ""), inM(rc.sigma)))
            if (rc.hasPipelined) rows.add(listOf("σ_п — сообщение вплотную (≤ 1 мс) к предыдущему", g(rc.sigmaP * 1e6) + " мкДж" + se(rc.seSigmaP, 1e6, ""), inM(rc.sigmaP)))
            rows.add(listOf("ρ_р — бит", g(rc.rho * 1e9) + " нДж" + se(rc.seRho, 1e9, ""), eM?.let { f(rc.rho / it, 3) } ?: "—"))
            if (rc.lock) {
                rc.sigmaProt?.let { rows.add(listOf("σ_прот — сообщение протокола (поток через сеть протокола)", g(it * 1e6) + " мкДж" + se(rc.seSigmaProt, 1e6, ""), inM(it))) }
                for (k in rc.protoDelayed.keys) rc.sigmaProtD(k)?.let { rows.add(listOf("σ_прот_з($k) — то же, ответ партнёра через ${"%.0f".format(rc.protoDelayed.getValue(k).delay * 1e3)} мс", g(it * 1e6) + " мкДж" + se(rc.seSigmaProtD(k), 1e6, ""), inM(it))) }
                for (k in rc.protoPatterns.keys) if (k > 1) rc.sigmaProtK(k)?.let { rows.add(listOf("σ_прот($k) — сообщение узла Z при $k партнёрах", g(it * 1e6) + " мкДж" + se(rc.seSigmaProtK(k), 1e6, ""), inM(it))) }
                rc.sigmaProtInf()?.let { (a, e, _) -> rows.add(listOf("σ∞ — предел цены сообщения узла Z при большом числе партнёров (подгонка)", g(a * 1e6) + " мкДж" + se(e, 1e6, ""), inM(a))) }
                for (k in rc.groupPatterns.keys) rc.eGroup(k)?.let { rows.add(listOf("E_гр($k) — выполнение группового протокола, узел Z, $k партнёров" +
                    (rc.groupMsgs[k]?.let { m -> " (%.1f сообщ.)".format(m) } ?: ""), g(it * 1e6) + " мкДж" + se(rc.seGroup(k), 1e6, ""), inM(it))) }
                for (k in rc.groupPatterns.keys) rc.sigmaGroup(k)?.let { rows.add(listOf("σ_гр($k) — сообщение узла Z в групповом протоколе, $k партнёров", g(it * 1e6) + " мкДж", inM(it))) }
                if (rc.hasWait) rows.add(listOf("P_ож — мощность ожидания ответа (сверх простоя)", f(rc.pWait * 1e3, 1) + " мВт" + se(rc.sePWait, 1e3, ""), ""))
                rc.msgDelay?.let { rows.add(listOf("время обмена 72 Б в потоке", f(it * 1e3) + " мс", "")) }
                rtt?.let { rows.add(listOf("время обмена 72 байта (медиана)", f(it * 1e3) + " мс", "")) }
                append(table(listOf("Параметр", "Значение", "в умножениях поля"), rows, setOf(1, 2)))
                appendLine()
                appendLine("Калибровка чередованием «простой — поток обменов»: Wi-Fi не засыпает (keepalive — пакет ноутбуку, как фоновый " +
                    "трафик FANET), бодрствование и пробуждение — часть фона (P_акт = 0, τ = 0, W = 0). Обмен 72 Б (σ_р + σ_п + биты) " +
                    "определён с погрешностью ${pct(rc.rseSum)}, ρ_р — ${pct(rc.rseRho)}.\n")
            } else {
            rows.add(listOf("P_акт — бодрствование без обмена", f(rc.power, 3) + " Вт", eM?.let { g(rc.power / it) + " в секунду" } ?: "—"))
            rows.add(listOf("τ — тайм-аут засыпания", f(rc.tau * 1e3, 0) + " мс (" + f(rc.tauRange.first * 1e3, 0) + "…" +
                (if (rc.tauRange.second.isInfinite()) "∞" else f(rc.tauRange.second * 1e3, 0)) + ")", ""))
            rows.add(listOf("W — пробуждение", g(rc.wake * 1e6) + " мкДж", inM(rc.wake)))
            rows.add(listOf("хвост долгой паузы P·τ + W", g(rc.tail * 1e6) + " мкДж", inM(rc.tail)))
            rtt?.let { rows.add(listOf("время обмена 72 байта", f(it * 1e3) + " мс", "")) }
            append(table(listOf("Параметр", "Значение", "в умножениях поля"), rows, setOf(1, 2)))
            appendLine()
            appendLine("Расхождение модели с шаблонами: наибольшее ${f(100 * rc.maxResidual, 0)} %, сверх погрешности замера — " +
                "${f(100 * rc.maxSignificant, 0)} %.\n")
            }
        }
        val pt = table(listOf(if (rc.lock) "Поток (пар)" else "Шаблон", "ΔP, мВт", "пакетов/с", "пакет, мс", "E пакета, мкДж", "модель − замер"),
            rc.patterns.map { p -> listOf(p.title + (if (rc.lock) " (${p.dp.size})" else ""), f(p.mean * 1e3, 1) + " ± " + f(p.se * 1e3, 1), f(p.f, 2), f(p.d * 1e3, 1), g(p.mean / p.f * 1e6),
                rc.residuals[p.key]?.let { "%+.0f %%".format(ru, -100 * it) } ?: "—") }, setOf(1, 2, 3, 4, 5))
        append(details(if (rc.lock) "Потоки" else "Шаблоны", pt + (if (rc.warnings.isEmpty()) "" else "\n" + rc.warnings.joinToString("\n") { "- $it" } + "\n")))
    }

    // ── прогон протоколов (телефон с виртуальными узлами или стенд) ──────────────────────────────────────────────

    class ProtoLine(val protocol: String, val n: Int, val node: String, val m: ProtoMeasurement)

    fun proto(items: List<ProtoLine>, eM: Double?, radio: Boolean, keysOk: Boolean): String = buildString {
        appendLine("## Энергия одного выполнения у узла")
        appendLine()
        val head = listOf("Протокол", "n", "Узел", "E, мкДж", "Ст. ошибка", "в умножениях", "длительность, мс", "свои / ожидание, мс") +
            (if (radio) listOf("сообщ./с") else emptyList())
        append(table(head, items.map { it ->
            val m = it.m
            listOf(it.protocol, it.n.toString(), it.node, m.mean?.let { e -> g(e * 1e6) } ?: "—", pct(m.rse),
                if (m.mean != null && eM != null) g(m.mean!! / eM) else "—", m.runSec?.let { f(it * 1e3) } ?: "—",
                if (m.ownSec != null && m.waitSec != null) f(m.ownSec!! * 1e3) + " / " + f(m.waitSec!! * 1e3) else "—") +
                (if (radio) listOf(m.msgRate?.let { f(it, 0) } ?: "—") else emptyList())
        }, setOf(1, 3, 4, 5, 6, 8)))
        appendLine()
        appendLine(if (keysOk) "Ключи совпали во всех сериях." else "⚠️ **Ключи не совпали** — см. подробный журнал.")
    }
}

/** Имена файлов отчётов: отчёты калибровок, прогонов и сравнений — .md, прежние — .txt. */
object ReportName {
    fun isText(n: String) = (n.endsWith(".txt") || n.endsWith(".md")) && !n.endsWith(".peer.txt")
    fun stem(n: String) = n.removeSuffix(".txt").removeSuffix(".md")
}
