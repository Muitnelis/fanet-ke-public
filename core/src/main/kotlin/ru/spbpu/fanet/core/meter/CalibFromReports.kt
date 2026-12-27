package ru.spbpu.fanet.core.meter

/**
 * Калибровочные величины телефона — среднее по всем годным отчётам калибровок (cpu_*.txt, net_*.txt).
 * Калибровки сети учитываются только с выключенным Bluetooth:
 * при включённом Bluetooth e_бит и e_с на части телефонов занижены в 2–3 раза (docs/phones).
 * e_с при 2 обменах/с учитывается, только если её стандартная ошибка не больше 20 %.
 */
object CalibFromReports {
    class Result(val calib: Calib?, val description: String)

    private fun num(s: String) = s.replace(" ", "").replace(',', '.').toDoubleOrNull()
    /** «ρ_приём = 4,30 ± 1,70 нДж/бит» → Дж/бит; NaN — строки нет. */
    private fun rhoLine(text: String, what: String) =
        Regex("ρ_$what = (-?[0-9 ,.]+) ± [0-9 ,.]+ нДж/бит").find(text)?.let { num(it.groupValues[1]) }?.let { it * 1e-9 } ?: Double.NaN

    /** Значение и стандартная ошибка (%) из строки вида «name = 0,4396 ± 0,0294 … (стандартная ошибка 3,9 %…». */
    private fun value(text: String, name: String): Pair<Double, Double?>? {
        val line = text.lines().firstOrNull { it.startsWith("$name = ") } ?: return null
        val v = num(line.removePrefix("$name = ").substringBefore(" ±").substringBefore(" ")) ?: return null
        val rse = Regex("стандартная ошибка ([0-9 ,.]+) %").find(line)?.groupValues?.get(1)?.let { num(it) }
        return v to rse
    }

    /**
     * Скорость умножений v_M (умножений в секунду) — среднее по учтённым циклам таблицы «Циклы» отчёта процессора:
     * строки «№ P_пр P_M v_M e_M …», v_M — в млн/с, учтённые циклы оканчиваются на «да».
     */
    /** Скорость сложений v_A (в секунду) — по тем же строкам таблицы циклов (столбец v_A, млн/с). */
    private fun speedA(text: String): Double? {
        val sec = text.substringAfter("Циклы (", "").substringBefore("e_M = ")
        val v = sec.lines().filter { it.trimEnd().endsWith("да") }.mapNotNull { l ->
            val p = l.trim().split(Regex("\\s+")); p.getOrNull(7)?.let { num(it) } }
        return if (v.isEmpty()) null else v.average() * 1e6
    }

    private fun speed(text: String): Double? {
        val sec = text.substringAfter("Циклы (", "").substringBefore("e_M = ")
        val v = sec.lines().filter { it.trimEnd().endsWith("да") }.mapNotNull { l ->
            val p = l.trim().split(Regex("\\s+")); p.getOrNull(3)?.let { num(it) } }
        return if (v.isEmpty()) null else v.average() * 1e6
    }

    /** Версия приложения из первой строки отчёта как 0·10⁴ + 8·100 + 1; 0 — не найдена. */
    fun version(text: String): Int = Regex("версия (\\d+)\\.(\\d+)(?:\\.(\\d+))?").find(text.lineSequence().firstOrNull() ?: "")
        ?.groupValues?.let { it[1].toInt() * 10000 + it[2].toInt() * 100 + (it[3].toIntOrNull() ?: 0) } ?: 0

    /** Период keepalive из заголовка отчёта («пакет ноутбуку каждые N мс»), мс; null — нет. */
    fun keepaliveOf(text: String): Long? = Regex("пакет ноутбуку каждые (\\d+) мс").find(text)?.groupValues?.get(1)?.toLongOrNull()
    /** Период keepalive калибровок радиомодуля, взятых последним from() (для сверки со стендом). */
    @Volatile var lockKeepalive: Long? = null

    fun from(reports: List<Pair<String, String>>): Result {
        val eM = ArrayList<Double>(); val eA = ArrayList<Double>(); val eMp = ArrayList<Double>(); val vM = ArrayList<Double>()
        val kE = HashMap<String, ArrayList<Double>>(); val kT = HashMap<String, ArrayList<Double>>()
        val nu0 = ArrayList<Double>(); val nu = ArrayList<Double>(); val nu0t = ArrayList<Double>(); val nut = ArrayList<Double>()
        val up = HashMap<Long, ArrayList<Double>>(); val down = HashMap<Long, ArrayList<Double>>()
        val rhoRx = ArrayList<Double>(); val rhoTx = ArrayList<Double>()
        val radio = ArrayList<DoubleArray>(); val radioLock = ArrayList<DoubleArray>(); val lockNet = ArrayList<String>(); val bslowP = ArrayList<Double>(); val bslow = ArrayList<Double>(); val numsg = ArrayList<Double>(); val rxq = HashMap<Long, ArrayList<Double>>(); val rxe = HashMap<Long, ArrayList<Double>>()
        val tx = ArrayList<Double>(); val rx = ArrayList<Double>(); val m20 = ArrayList<Double>(); val m2 = ArrayList<Double>()
        val m10 = ArrayList<Double>(); val m5 = ArrayList<Double>(); val mMax = ArrayList<Double>(); val rMax = ArrayList<Double>()
        val mB = ArrayList<Double>(); val rB = ArrayList<Double>()
        val used = ArrayList<String>()
        for ((name, text) in reports.sortedBy { it.first }) {
            // Время обмена после паузы — из отчётов прогона протоколов: таблица «пауза, мс   отправка … приём …»
            if (name.startsWith("proto_")) {
                var inTable = false
                for (l in text.lines()) {
                    if (l.trim().startsWith("пауза, мс")) { inTable = true; continue }
                    if (!inTable) continue
                    val m = Regex("^\\s+(\\d+)\\s+([0-9.,]+);\\s*[0-9.,]+\\s*\\(\\s*\\d+\\)\\s+(?:([0-9.,]+);\\s*[0-9.,]+\\s*\\(\\s*\\d+\\))?").find(l)
                    if (m == null) { inTable = false; continue }
                    val g = m.groupValues[1].toLong()
                    num(m.groupValues[2])?.let { up.getOrPut(g) { ArrayList() }.add(it * 1e-3) }
                    m.groupValues[3].takeIf { it.isNotEmpty() }?.let { num(it) }?.let { down.getOrPut(g) { ArrayList() }.add(it * 1e-3) }
                }
                continue
            }
            // Цена бита на приём и отправку из отдельного замера (отчёт wait_*)
            if (name.startsWith("wait_")) { rhoRx.add(rhoLine(text, "приём")); rhoTx.add(rhoLine(text, "отправка")); continue }
            // Модель радиомодуля
            if (name.startsWith("radio_")) {
                if (!text.contains("ИТОГ: калибровка радиомодуля годная")) continue
                val m = Regex("σ_р = ([0-9 ,.-]+) мкДж на сообщение; ρ_р = ([0-9 ,.-]+) нДж/бит; P_акт = ([0-9 ,.-]+) Вт; τ = ([0-9 ,.-]+) мс; E_проб = ([0-9 ,.-]+) мкДж").find(text)
                val r = Regex("Время обмена \\(72 байта, ответ ноутбука\\): медиана ([0-9 ,.]+) мс").find(text)
                if (m != null) {
                    val v = (1..5).map { num(m.groupValues[it]) }
                    val dl = Regex("Время обмена после паузы короче τ[^:]*: ([0-9 ,.]+) мс").find(text)?.let { num(it.groupValues[1]) }
                    // «Приём после тишины …, мс: 20 — 0,4; 50 — 1,2; …»
                    Regex("Приём после тишины[^:]*, мс: ([^\n(]+)").find(text)?.let { mm ->
                        for (pp in mm.groupValues[1].split(';')) { val q = pp.trim().split('—').map { it.trim() }
                            if (q.size == 2) { val g = q[0].toLongOrNull(); val v = num(q[1]); if (g != null && v != null) rxq.getOrPut(g) { ArrayList() }.add(v * 1e-3) } } }
                    // «Энергия приёма после тишины (сверх модели), мкДж: 200 — 1 200; 300 — 15 400; …»
                    Regex("Энергия приёма после тишины[^:]*, мкДж: ([^\n(]+)").find(text)?.let { mm ->
                        for (pp in mm.groupValues[1].split(';')) { val q = pp.trim().split('—').map { it.trim() }
                            if (q.size == 2) { val g = q[0].toLongOrNull(); val v = num(q[1]); if (g != null && v != null) rxe.getOrPut(g) { ArrayList() }.add(v * 1e-6) } } }
                    val sp = Regex("σ_п = ([0-9 ,.-]+) мкДж").find(text)?.let { num(it.groupValues[1]) }
                    // Калибровки чередованием (Wi-Fi не засыпает) — отдельно: если они есть, старые (с засыпанием) не смешиваются
                    val isLock = text.contains("Чередование «простой — поток обменов»")
                    // И тот же период keepalive (опыт 40 / 20 / 10 мс): калибровки с разным периодом не смешиваются
                    if (v.all { it != null } && isLock) lockNet.add((Regex("""Wi-Fi: (\d+\.\d+\.\d+)\.\d+""").find(text)?.groupValues?.get(1) ?: "") + "|" + keepaliveOf(text))
                    if (v.all { it != null }) (if (isLock) radioLock else radio).add(doubleArrayOf(v[0]!! * 1e-6, v[1]!! * 1e-9, v[2]!!, v[3]!! * 1e-3, v[4]!! * 1e-6,
                        r?.let { num(it.groupValues[1]) }?.let { it * 1e-3 } ?: Double.NaN, sp?.let { it * 1e-6 } ?: Double.NaN, dl?.let { it * 1e-3 } ?: Double.NaN,
                        // Мощность ожидания ответа
                        Regex("P_ож = ([0-9 ,.-]+) мВт").find(text)?.let { num(it.groupValues[1]) }?.let { it * 1e-3 } ?: Double.NaN,
                        // Цена сообщения протокола одним замером
                        Regex("σ_прот = ([0-9 ,.-]+) мкДж").find(text)?.let { num(it.groupValues[1]) }?.let { it * 1e-6 } ?: Double.NaN,
                        // И при 2, 4 партнёрах (узел Z)
                        Regex("σ_прот\\(2\\) = ([0-9 ,.-]+) мкДж").find(text)?.let { num(it.groupValues[1]) }?.let { it * 1e-6 } ?: Double.NaN,
                        Regex("σ_прот\\(4\\) = ([0-9 ,.-]+) мкДж").find(text)?.let { num(it.groupValues[1]) }?.let { it * 1e-6 } ?: Double.NaN,
                        // 8, 16, …, 1024 партнёра (индексы 12–19)
                        *listOf(8, 16, 32, 64, 128, 256, 512, 1024).map { k -> Regex("σ_прот\\($k\\) = ([0-9 ,.-]+) мкДж").find(text)?.let { num(it.groupValues[1]) }?.let { it * 1e-6 } ?: Double.NaN }.toDoubleArray(),
                        Regex("σ∞ = ([0-9 ,.-]+) мкДж").find(text)?.let { num(it.groupValues[1]) }?.let { it * 1e-6 } ?: Double.NaN,
                        rhoLine(text, "приём"), rhoLine(text, "отправка")))
                }
                continue
            }
            if (!text.contains("ИТОГ: калибровка годная")) continue
            if (name.startsWith("cpu_")) {
                val m = value(text, "e_M") ?: continue
                eM.add(m.first * 1e-6); value(text, "e_A")?.let { eA.add(it.first * 1e-9) }
                // E_Mp — только реализации P-256: прежняя была в 3 раза дороже (κ_Mp 1,9 против 0,59),
                // и среднее по всем отчётам смешивало две разные реализации
                if (version(text) >= 801) value(text, "e_Mp")?.let { if ((it.second ?: 100.0) <= 10) eMp.add(it.first * 1e-6) }
                speed(text)?.let { vM.add(it) }
                Regex("медленнее непрерывной в ([0-9 ,.]+) раза").find(text)?.let { m -> num(m.groupValues[1].trim())?.let { bslow.add(it) } }
                Regex("медленнее непрерывных P-256 в ([0-9 ,.]+) раза").find(text)?.let { m -> num(m.groupValues[1].trim())?.let { bslowP.add(it) } }
                Regex("Работа программы на сообщение: [0-9 ,.]+ мкс = ([0-9 ,.]+) умножений").find(text)?.let { m -> num(m.groupValues[1].trim())?.let { numsg.add(it) } }
                // По времени: сложение — по скоростям в таблице циклов, умножение P-256 — из строки e_Mp / e_M
                speedA(text)?.let { va -> speed(text)?.let { vm -> kT.getOrPut("A") { ArrayList() }.add(vm / va) } }
                if (version(text) >= 801) Regex("e_Mp / e_M = [0-9 ,.]+ \\(κ_Mp по энергии\\); по времени ([0-9 ,.]+)").find(text)?.let { m ->
                    num(m.groupValues[1].trim())?.let { kT.getOrPut("Mp") { ArrayList() }.add(it) } }
                Regex("по времени ν₀ ([0-9 ,.eE+-]+), ν ([0-9 ,.eE+-]+)").find(text)?.let { m ->
                    num(m.groupValues[1])?.let { nu0t.add(it) }; num(m.groupValues[2])?.let { nut.add(it) } }
                // Операции: «κ_H256 = 2,51 по энергии ± 3 %; по времени 2,40; …» — только с точностью ≤ 20 %
                for (l in text.lines()) {
                    val m = Regex("^κ_(\\w+) = ([0-9 ,.eE+-]+) по энергии ± ([0-9 ,.]+) %; по времени ([0-9 ,.eE+-]+);").find(l) ?: continue
                    val key = m.groupValues[1]; val e = num(m.groupValues[2]); val rse = num(m.groupValues[3]); val t = num(m.groupValues[4])
                    if (e != null && rse != null && rse <= 20) kE.getOrPut(key) { ArrayList() }.add(e)
                    if (t != null) kT.getOrPut(key) { ArrayList() }.add(t)
                }
                text.lines().firstOrNull { it.startsWith("ν₀ = ") }?.let { l ->
                    Regex("ν₀ = ([0-9 ,.eE+-]+) умножений на выполнение; ν = ([0-9 ,.eE+-]+) умножений").find(l)?.let { m ->
                        num(m.groupValues[1])?.let { nu0.add(it) }; num(m.groupValues[2])?.let { nu.add(it) } }
                }
                used.add(name)
            } else if (name.startsWith("net_") && text.contains("Bluetooth: выключен")) {
                value(text, "e_бит, передача")?.let { tx.add(it.first * 1e-9) }
                value(text, "e_бит, приём")?.let { rx.add(it.first * 1e-9) }
                value(text, "e_с при 20 обменах/с")?.let { if ((it.second ?: 100.0) <= 20) m20.add(it.first * 1e-6) }
                value(text, "e_с при 2 обменах/с")?.let { if ((it.second ?: 100.0) <= 20) m2.add(it.first * 1e-6) }
                value(text, "e_с при 10 обменах/с")?.let { if ((it.second ?: 100.0) <= 20) m10.add(it.first * 1e-6) }
                value(text, "e_с при 5 обменах/с")?.let { if ((it.second ?: 100.0) <= 20) m5.add(it.first * 1e-6) }
                val rate = text.lines().firstOrNull { it.startsWith("Максимальный темп обмена: ") }
                    ?.removePrefix("Максимальный темп обмена: ")?.substringBefore(" ")?.let { num(it) }
                value(text, "e_с при максимальном темпе")?.let { if ((it.second ?: 100.0) <= 20 && rate != null) { mMax.add(it.first * 1e-6); rMax.add(rate) } }
                val rateB = text.lines().firstOrNull { it.startsWith("Темп обмена пачками: ") }
                    ?.removePrefix("Темп обмена пачками: ")?.substringBefore(" ")?.let { num(it) }
                value(text, "e_с пачками")?.let { if ((it.second ?: 100.0) <= 20 && rateB != null) { mB.add(it.first * 1e-6); rB.add(rateB) } }
                used.add(name)
            }
        }
        fun avg(x: List<Double>) = if (x.isEmpty()) null else x.average()
        lockKeepalive = lockNet.lastOrNull()?.substringAfter('|')?.toLongOrNull()
        val lockOnly = radioLock.isNotEmpty()
        // Калибровки чередованием — только из той же сети (подсеть Wi-Fi), что и последняя: калибровки в разных
        // сетях не усредняются
        if (lockOnly) { val net = lockNet.last(); radio.clear(); radio.addAll(radioLock.filterIndexed { i, _ -> lockNet[i] == net }); rxq.clear(); rxe.clear() }
        // Цена бита из отдельного замера — где в калибровке радиомодуля её нет
        val wRx = rhoRx.filter { !it.isNaN() }; val wTx = rhoTx.filter { !it.isNaN() }
        for (r in radio) { if (r.size > 21 && r[21].isNaN() && wRx.isNotEmpty()) r[21] = wRx.average(); if (r.size > 22 && r[22].isNaN() && wTx.isNotEmpty()) r[22] = wTx.average() }
        val c = avg(eM)?.let { Calib(it, avg(eA), avg(tx), avg(rx), avg(m20), avg(m2), avg(m10), avg(m5), avg(mMax), avg(rMax), avg(eMp), avg(mB), avg(rB), avg(vM),
            kE.mapValues { it.value.average() }, kT.mapValues { it.value.average() }, avg(nu0), avg(nu), avg(nu0t), avg(nut),
            up.mapValues { it.value.average() }.toSortedMap(), down.mapValues { it.value.average() }.toSortedMap(),
            if (radio.isEmpty()) null else DoubleArray(23) { i -> radio.map { it.getOrElse(i) { Double.NaN } }.filter { !it.isNaN() }.let { l -> if (l.isEmpty()) Double.NaN else l.average() } },
            avg(bslow), avg(numsg), rxq.mapValues { it.value.average() }.toSortedMap(), rxe.mapValues { it.value.average() }.toSortedMap(), avg(bslowP)) }
        val d = buildString {
            append("Калибровки этого телефона (среднее по годным отчётам): ")
            if (c == null) { append("нет годной калибровки процессора — прогноз модели не вычисляется"); return@buildString }
            append("процессор — ${eM.size}, сеть с выключенным Bluetooth — ${tx.size}\n")
            append("  e_M = %.4f мкДж".format(c.eM * 1e6))
            c.eA?.let { append(", e_A = %.2f нДж, r = %.2f".format(it * 1e9, c.r)) }
            c.eMp?.let { append(", e_Mp = %.4f мкДж (P-256, %d калибр.)".format(it * 1e6, eMp.size)) }
            if (c.kappaE.isNotEmpty()) append(", κ по энергии: " + c.kappaE.entries.joinToString { "%s %.3g".format(it.key, it.value) })
            if (c.nu != null) append(", ν₀ = %.3g, ν = %.3g".format(c.nu0 ?: 0.0, c.nu))
            if (c.eTx != null && c.eRx != null) append(", e_бит передача / приём = %.1f / %.1f нДж/бит".format(c.eTx * 1e9, c.eRx * 1e9))
            c.eMsg20?.let { append(", e_с(20 обм/с) = %.2f мДж".format(it * 1e3)) }
            c.eMsg10?.let { append(", e_с(10 обм/с) = %.2f мДж".format(it * 1e3)) }
            c.eMsg5?.let { append(", e_с(5 обм/с) = %.2f мДж".format(it * 1e3)) }
            c.eMsg2?.let { append(", e_с(2 обм/с) = %.1f мДж".format(it * 1e3)) }
            if (c.eMsgMax != null && c.rateMax != null) append(", e_с(макс., %.0f сообщ./с) = %.2f мДж".format(c.rateMax, c.eMsgMax * 1e3))
            if (c.eMsgBurst != null && c.rateBurst != null) append(", e_с(пачками, %.0f сообщ./с) = %.2f мДж".format(c.rateBurst, c.eMsgBurst * 1e3))
            if (tx.isEmpty()) append("\n  калибровки сети с выключенным Bluetooth нет — прогноз только для вычислений")
        }
        return Result(c, d)
    }
}
