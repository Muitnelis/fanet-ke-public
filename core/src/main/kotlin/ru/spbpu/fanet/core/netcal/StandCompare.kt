package ru.spbpu.fanet.core.netcal

import ru.spbpu.fanet.core.meter.CalibFromReports
import ru.spbpu.fanet.core.meter.MdReport
import ru.spbpu.fanet.core.theory.Compare
import ru.spbpu.fanet.core.theory.Params
import ru.spbpu.fanet.core.theory.ResultFile
import ru.spbpu.fanet.core.theory.Theory
import ru.spbpu.fanet.core.proto.ProtocolKind
import java.io.File
import java.util.Locale

/**
 * Сравнение стенда из телефонов. Вход — архивы отчётов всех телефонов (первый — узел Z): в каждом калибровки
 * телефона и файл эксперимента стенда (exp_*, серия «Стенд…»).
 *
 * Телефоны могут быть разных моделей, поэтому энергия всего протокола сводится в джоулях:
 *   замер:  E_Σ = E_Z (телефон 1) + Σ_j E_Yj (телефоны 2…k) — каждый телефон мерит себя;
 *   расчёт: E_Σ = Σ_i e_M,i · Ê_i — модель (13) для узла телефона i по его собственной калибровке (e_M, κ, ρ, σ).
 * Дальше — то же сравнение (раздел 2.7): отношения протоколов, γ, доля ожидания. Единицы — мкДж.
 */
object StandCompare {
    /** Тихий узел, выбранный вручную в окне стенда (0 — Z, i — Yi); null — по наименьшей ошибке замера. */
    @Volatile var forcedQuiet: Int? = null
    /**
     * телефон без годной калибровки или без замера (датчик тока не годится, калибровку не делали) — участник:
     * его узел в сравнение не входит, время его ответов в расчёте — по калибровке узла Z (calibrated = false, p — подставные).
     */
    private class Phone(val zip: File, val device: String, var p: Params?, val exp: ResultFile?, var why: String? = null) {
        val calibrated get() = why == null
        /** Заряд на калибровке процессора и на стенде, %. */
        var calCharge: Int? = null; var standCharge: Int? = null
        /** Период keepalive калибровки радиомодуля и стенда, мс. */
        var kaCal: Long? = null; var kaStand: Long? = null
        /** Отчёт замера стенда этого телефона (сообщений и ожиданий на выполнение по настройкам). */
        var standMd: String? = null
        /** Вычисления DH узла Y при n = 1, измеренные калибровкой «DH как в протоколе», мкДж. */
        var dhMeas: Map<ru.spbpu.fanet.core.proto.ProtocolKind, Double> = emptyMap()
    }

    private fun read(zip: File): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        fun want(n: String) = ru.spbpu.fanet.core.meter.ReportName.isText(n) || (n.startsWith("radio_") || n.startsWith("cpu_")) && n.endsWith(".csv")
        if (zip.isDirectory) { zip.listFiles()?.filter { want(it.name) }?.forEach { m[it.name] = it.readText() } }
        else java.util.zip.ZipFile(zip).use { zf -> for (e in zf.entries()) if (!e.isDirectory && want(e.name.substringAfterLast('/')))
            m[e.name.substringAfterLast('/')] = zf.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }
        // Отчёты радиомодуля прежних версий — пересчёт текущей моделью по показаниям из архива
        return LinkedHashMap(ru.spbpu.fanet.core.meter.RadioRecalc.refresh(m).filterKeys { ru.spbpu.fanet.core.meter.ReportName.isText(it) })
    }

    private fun phone(zip: File): Phone {
        val files = read(zip)
        // Отчёты на телефоне могли удалить после калибровки — тогда калибровки берутся из прежних архивов этого
        // телефона в той же папке (программа ноутбука сохраняет их в reports)
        for (pre in listOf("cpu_", "radio_")) if (files.keys.none { it.startsWith(pre) && it.endsWith(".md") }) {
            val stem = Regex("""^(fanetke_.+)_\d{8}_\d{4,6}(_\d+)?\.zip$""").find(zip.name)?.groupValues?.get(1) ?: continue
            val other = zip.absoluteFile.parentFile?.listFiles { f -> f != zip && f.name.startsWith(stem + "_") && f.name.endsWith(".zip") }
                ?.sortedByDescending { it.name }?.firstOrNull { o -> try { read(o).keys.any { it.startsWith(pre) && it.endsWith(".md") } } catch (_: Exception) { false } } ?: continue
            for ((k, v) in read(other)) if (k.startsWith(pre)) files.putIfAbsent(k, v)
        }
        // κ операций, если их нет в отчётах процессора (телефон мерит их один раз), — из папки phone_params ноутбука
        val cpuKey = files.keys.filter { it.startsWith("cpu_") && it.endsWith(".md") }.sorted().lastOrNull()
        if (cpuKey != null && files.filterKeys { it.startsWith("cpu_") && it.endsWith(".md") }.values.let { v -> v.none { PhoneParams.hasOps(it) } || v.none { PhoneParams.hasNu(it) } }) {
            val base = zip.absoluteFile.parentFile
            PhoneParams.linesFor(listOfNotNull(File(base, PhoneParams.DIR), base.parentFile?.let { File(it, PhoneParams.DIR) }), files.getValue(cpuKey))?.let { (f, ls) ->
                files[cpuKey] = files.getValue(cpuKey) + "\n" + ls.joinToString("\n") { "$it [из ${f.name}]" } + "\n"
            }
        }
        val reports = files.filter { (k, _) -> (k.startsWith("cpu_") || k.startsWith("net_") || k.startsWith("radio_") || k.startsWith("wait_")) && !k.endsWith(".peer.txt") }.toList()
        val res = CalibFromReports.from(reports)
        val kaCal0 = CalibFromReports.lockKeepalive
        val expEntry = files.filter { (k, v) -> k.startsWith("exp_") && v.contains("Стенд") }.toSortedMap().entries.lastOrNull()
        val zipDevice = Regex("""^fanetke_(.+)_\d{8}_\d{4,6}""").find(zip.name)?.groupValues?.get(1)?.replace('_', ' ') ?: zip.name
        val cal = res.calib ?: return Phone(zip, expEntry?.let { ResultFile.read(it.value).meta["device"] } ?: zipDevice, null,
            expEntry?.let { ResultFile.read(it.value) }, "нет годных калибровок (${res.description})")
        if (expEntry == null) return Phone(zip, zipDevice, null, null, "нет файла эксперимента стенда (exp_*, серия «Стенд…»)")
        val expText = expEntry.value
        val exp = ResultFile.read(expText)
        val device = exp.meta["device"] ?: zip.name
        // Калибровка неполная (нет радиомодуля, e_A и т. п.) — участник
        val pp = try { Params.from(cal, device, exp.meta["date"] ?: "", reports.map { ru.spbpu.fanet.core.meter.ReportName.stem(it.first) }) }
            catch (e: IllegalArgumentException) { return Phone(zip, device, null, exp, e.message ?: "неполная калибровка") }
        return Phone(zip, device, pp, exp).apply {
            calCharge = files.filterKeys { it.startsWith("cpu_") && it.endsWith(".md") }.toSortedMap().values.lastOrNull()?.let { Hub.chargeIn(it) }
            val stamp = expEntry.key.removeSuffix(".txt").split('_').takeLast(2).joinToString("_")
            standCharge = files.filterKeys { (it.startsWith("proto_") || it.startsWith("stand_")) && it.endsWith("$stamp.md") }.values.firstOrNull()?.let { Hub.chargeIn(it) }
            // Период keepalive стенда и калибровок радиомодуля — должны совпадать
            kaCal = kaCal0
            dhMeas = dhMeasOf(files.filterKeys { it.startsWith("cpu_") && it.endsWith(".md") }.toSortedMap().values.toList())
            standMd = files.filterKeys { (it.startsWith("proto_") || it.startsWith("stand_")) && it.endsWith("$stamp.md") }.values.firstOrNull()
            kaStand = files.filterKeys { (it.startsWith("proto_") || it.startsWith("stand_")) && it.endsWith("$stamp.md") }.values.firstOrNull()?.let { CalibFromReports.keepaliveOf(it) }
        }
    }

    private fun f(x: Double) = String.format(Locale("ru"), "%.1f", x)

    private val comm = setOf(ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE, ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE_INV, ru.spbpu.fanet.core.proto.ProtocolKind.GROUP)
    private val shortName = mapOf(ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE to "парный", ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE_INV to "с обращением",
        ru.spbpu.fanet.core.proto.ProtocolKind.GROUP to "групповой", ru.spbpu.fanet.core.proto.ProtocolKind.DH25519 to "DH Curve25519", ru.spbpu.fanet.core.proto.ProtocolKind.DHP256 to "DH P-256")
    /** Пары протоколов для отношений — в порядке отчёта (как в блоках «замер / расчёт»): позднее / раннее. */
    private fun ratioPairs(kinds: List<ru.spbpu.fanet.core.proto.ProtocolKind>): List<Pair<Int, Int>> {
        val ix = kinds.indices.sortedBy { order.indexOf(kinds[it]) }
        return ix.indices.flatMap { a -> (a + 1 until ix.size).map { b -> ix[a] to ix[b] } }
    }
    private val order = listOf(ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE, ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE_INV, ru.spbpu.fanet.core.proto.ProtocolKind.GROUP,
        ru.spbpu.fanet.core.proto.ProtocolKind.DH25519, ru.spbpu.fanet.core.proto.ProtocolKind.DHP256)

    /**
     * вычисления одной пары DH — по ОТДЕЛЬНЫМ операциям калибровки процессора (режим вспышек, без протокола):
     * на пару у каждого узла 2 скалярных умножения (эфемерный ключ, общий секрет), подпись и проверка подписи
     * (Curve25519: X25519 + Ed25519; P-256: умножение точки + ECDSA). Прогон протокола целиком в калибровке не участвует.
     */
    internal fun dhMeasOf(cpuMds: List<String>): Map<ru.spbpu.fanet.core.proto.ProtocolKind, Double> {
        fun part(t: String, name: String) = Regex("DH как в протоколе — " + Regex.escape(name) + ": ([0-9 ,.]+) мкДж").find(t)
            ?.groupValues?.get(1)?.replace(" ", "")?.replace(',', '.')?.toDoubleOrNull()
        val parts = HashMap<ru.spbpu.fanet.core.proto.ProtocolKind, Double>()
        for (t in cpuMds) {
            val x = part(t, "одно скалярное умножение X25519"); val es = part(t, "подпись Ed25519 (44 байта)"); val ev = part(t, "проверка подписи Ed25519")
            if (x != null && es != null && ev != null) parts[ru.spbpu.fanet.core.proto.ProtocolKind.DH25519] = 2 * x + es + ev
            val pm = part(t, "скалярное умножение P-256 (с переходом к аффинным)"); val ps = part(t, "подпись ECDSA P-256 (76 байт)"); val pv = part(t, "проверка подписи ECDSA P-256")
            if (pm != null && ps != null && pv != null) parts[ru.spbpu.fanet.core.proto.ProtocolKind.DHP256] = 2 * pm + ps + pv
        }
        if (parts.size == 2) return parts
        val out = HashMap<ru.spbpu.fanet.core.proto.ProtocolKind, Double>()
        for (t in cpuMds) for ((key, kind) in listOf("DH Curve25519" to ru.spbpu.fanet.core.proto.ProtocolKind.DH25519, "DH P-256" to ru.spbpu.fanet.core.proto.ProtocolKind.DHP256))
            Regex("""DH как в протоколе — $key, узел Y, n = 1: ([0-9 ,.]+) мкДж""").find(t)?.let { m ->
                m.groupValues[1].replace(" ", "").replace(',', '.').toDoubleOrNull()?.let { out[kind] = it } }
        return out
    }

    /** Сообщений, ожиданий и время ожидания партнёров (с) на выполнение — из отчёта замера узла. */
    internal fun burstWaitOf(md: String?): Map<ru.spbpu.fanet.core.proto.ProtocolKind, Triple<Double, Double, Double>> {
        if (md == null) return emptyMap()
        val out = HashMap<ru.spbpu.fanet.core.proto.ProtocolKind, Triple<Double, Double, Double>>()
        var kind: ru.spbpu.fanet.core.proto.ProtocolKind? = null; var m: Double? = null
        fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
        for (l in md.lines()) {
            val h = Regex("""^== Настройка \d+: (.+?), n = \d+""").find(l.trim())
            if (h != null) { val t = h.groupValues[1]; m = null
                kind = when { t.startsWith("парный с обращением") -> ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE_INV; t.startsWith("парный") -> ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE
                    t.startsWith("групповой") -> ru.spbpu.fanet.core.proto.ProtocolKind.GROUP; t.contains("25519") -> ru.spbpu.fanet.core.proto.ProtocolKind.DH25519
                    t.contains("P-256") -> ru.spbpu.fanet.core.proto.ProtocolKind.DHP256; else -> null }; continue }
            val k = kind ?: continue
            Regex("""сообщений (\d+) \+ (\d+)""").find(l)?.let { m = it.groupValues[1].toDouble() + it.groupValues[2].toDouble() }
            Regex("""ожидание сообщений партнёров ([0-9.,]+) мс \(([0-9.,]+) ожиданий""").find(l)?.let { w -> val mm = m; val tw = num(w.groupValues[1]); val ww = num(w.groupValues[2])
                if (mm != null && ww != null && tw != null && !out.containsKey(k)) out[k] = Triple(mm, maxOf(1.0, ww), tw / 1000) }
        }
        return out
    }

    /** Итог стенда для окна ноутбука: тихий узел, пять протоколов, отношения по классам. */
    internal fun summary(phones: Int, device: String, role: String, err: Double, forced: Boolean,
                         own: List<Triple<ProtocolKind, Int, Double>>, fm: Final): String = buildString {
        val idx = own.indices.sortedBy { order.indexOf(own[it].first) }
        val ns = own.map { it.second }.distinct().sorted()
        val line = "═".repeat(66)
        appendLine(line)
        appendLine("ИТОГ СТЕНДА (телефонов: $phones, n = ${ns.joinToString(", ")})")
        appendLine("Тихий узел: $device ($role), ошибка замера ${MdReport.f(100 * err, 1)} %" + if (forced) ", выбран вручную" else "")
        appendLine("Модель: итоговая (уровень связи c = ${MdReport.f(fm.c)} по парному протоколу этого стенда)")
        appendLine()
        appendLine("Энергия одного выполнения у тихого узла, мкДж")
        appendLine("  %-15s %10s %10s %14s".format("протокол", "замер", "расчёт", "замер/расчёт"))
        for (j in idx) appendLine("  %-15s %10s %10s %14s".format(shortName[own[j].first], f(own[j].third), f(fm.a[j]), MdReport.f(own[j].third / fm.a[j])))
        appendLine()
        appendLine("Отношения протоколов: замер / расчёт, допуск 0,85–1,15")
        var g1 = 0; var t1 = 0; var g2 = 0; var t2 = 0
        for ((title, same) in listOf("одного класса" to true, "разных классов" to false)) {
            val lines = ArrayList<String>()
            for (a in idx.indices) for (b in a + 1 until idx.size) {
                val x = idx[a]; val y = idx[b]; if (own[x].second != own[y].second) continue
                val cx = own[x].first in comm; val cy = own[y].first in comm
                if ((cx == cy) != same) continue
                val k = (own[y].third / own[x].third) / (fm.a[y] / fm.a[x]); val ok = Math.abs(k - 1) <= 0.15
                if (same) { t1++; if (ok) g1++ } else { t2++; if (ok) g2++ }
                val cls = if (!same) "" else if (cx) "связь" else "вычисл."
                lines.add("    %-34s %-8s %6s  %s".format("${shortName[own[y].first]} / ${shortName[own[x].first]}", cls, MdReport.f(k), if (ok) "да" else "нет"))
            }
            if (lines.isNotEmpty()) { appendLine("  Протоколы $title:"); lines.forEach { appendLine(it) } }
        }
        appendLine()
        appendLine("Итог: в допуске ${g1 + g2} из ${t1 + t2} (одного класса — $g1 из $t1, разных классов — $g2 из $t2)")
        append(line)
    }

    /** Расчёт итоговой модели для узла: составляющие по протоколам, уровень связи c и число отношений в допуске. */
    class Final(val c: Double, val a: List<Double>, val comp: List<Double>, val wait: List<Double>, val radio: List<Double>,
                val ok: Int, val total: Int, val note: String)

    /**
     * Итоговая модель узла: E = k·V + P_ож·t_ож + c·R.
     *   V — вычисления по калибровке процессора; k = k_DH для DH (по операциям калибровки), k_кп для протоколов связи
     *   у ведущего и у ведомого при n ≤ 2, иначе 1;
     *   P_ож·t_ож — ожидание партнёров: мощность ожидания из калибровки радиомодуля, время — из замера узла;
     *   R — связь: цена сообщения в потоке протокола σ_прот(k)·N_с с двумя ценами (вплотную и после ожидания),
     *   цена бита — раздельная на приём и на отправку; c — уровень связи сети: R парного протокола этого стенда
     *   приравнивается замеру (парный — калибратор сети на месте), остальные протоколы — прогноз.
     */
    private fun finalModel(ph: Phone, i: Int, own: List<Triple<ProtocolKind, Int, Double>>,
                           given: Map<Pair<ProtocolKind, Int>, List<ru.spbpu.fanet.core.protorun.Timing.Result>>): Final? {
        val p = ph.p ?: return null
        if (!Theory.hasRadio(p) || p.d("radio_sigma_prot") == null) return null
        val node = if (i == 0) "Z" else "Y1"
        val p4 = Params(LinkedHashMap(p.values).also { it["radio_prot_use"] = "4" })
        val bw = burstWaitOf(ph.standMd); val bits = bitsOf(ph.standMd)
        if (own.any { bw[it.first] == null }) return null
        val q = p.d("radio_sigma_p")?.let { sp -> p.d("radio_sigma")?.takeIf { it > 0 }?.let { sp / it } } ?: 1.0
        fun cost(x: Triple<Double, Double, Double>) = (x.second + q * (x.first - x.second)) / x.first
        val c0 = cost(bw[ProtocolKind.PAIRWISE] ?: return null)
        val uj = p4.eM * 1e6
        val comp0 = ArrayList<Double>(); val radio = ArrayList<Double>()
        for ((kind, n, _) in own) {
            val r = ph.exp?.rows?.firstOrNull { it.kind == kind && it.n == n && it.node == node } ?: return null
            val th = Theory.rows(p4, listOf(n), hop = 1.0, given = given).firstOrNull { it.kind == kind && it.node == node && it.regime == r.regime } ?: return null
            val rd = (th.e - th.v) * uj
            comp0.add((th.alt ?: th.e) * uj - rd)
            radio.add(rd * cost(bw.getValue(kind)) / c0)
        }
        // Раздельная цена бита: единая цена ρ калибровки заменяется ценой приёма и отправки
        val rhoRx = p.d("radio_rho_rx"); val rhoTx = p.d("radio_rho_tx"); val rho = p.d("radio_rho") ?: 0.0
        val split = rhoRx != null && rhoTx != null && own.all { bits[it.first] != null }
        if (split) for (j in own.indices) { val (tx, rx) = bits.getValue(own[j].first)
            radio[j] = radio[j] - rho * uj * (tx + rx) + rhoRx!! * uj * rx + rhoTx!! * uj * tx }
        val kDh = HashMap<ProtocolKind, Double>()
        for ((kind, meas) in ph.dhMeas) {
            val th = Theory.rows(p4, listOf(1), hop = 1.0, kinds = listOf(kind)).firstOrNull { it.kind == kind && it.node == "Y1" && it.regime == ResultFile.NO_RADIO }
            th?.let { (it.alt ?: it.e) * uj }?.takeIf { it > 0 }?.let { kDh[kind] = meas / it } }
        val kcpDev = p.d("k_crit") ?: K_CRIT
        val kcp = if (i == 0 || own.all { it.second <= 2 }) kcpDev else 1.0
        val pw = (p.d("radio_pw") ?: 0.0) * uj
        val comp = own.indices.map { j -> comp0[j] * (kDh[own[j].first] ?: if (own[j].first in comm) kcp else 1.0) }
        val wait = own.map { pw * bw.getValue(it.first).third }
        val jp = own.indexOfFirst { it.first == ProtocolKind.PAIRWISE }; if (jp < 0 || radio[jp] <= 0) return null
        val c = (own[jp].third - comp[jp] - wait[jp]) / radio[jp]
        val a = own.indices.map { comp[it] + wait[it] + c * radio[it] }
        var ok = 0; var tot = 0
        for ((x, y) in ratioPairs(own.map { it.first })) { if (own[x].second != own[y].second) continue
            tot++; if (Math.abs((own[y].third / a[y]) / (own[x].third / a[x]) - 1) <= 0.15) ok++ }
        val note = "Уровень связи c = ${MdReport.f(c)} (по парному протоколу); k_кп = ${MdReport.f(kcp)}" +
            (if (kDh.isNotEmpty()) "; k_DH: " + kDh.entries.sortedBy { order.indexOf(it.key) }.joinToString(", ") { "${shortName[it.key]} ${MdReport.f(it.value)}" } else "; k_DH нет (нет калибровки DH) — 1") +
            "; P_ож = ${MdReport.f(pw / 1000, 1)} мВт" +
            (if (split) "; цена бита: приём ${MdReport.f(rhoRx!! * uj * 1000, 1)}, отправка ${MdReport.f(rhoTx!! * uj * 1000, 1)} нДж/бит" else "; цена бита — единая (раздельной в калибровке нет)") + "."
        return Final(c, a, comp, wait, radio, ok, tot, note)
    }

    /** Бит отправлено и принято на выполнение по протоколам — из отчёта замера узла. */
    internal fun bitsOf(md: String?): Map<ProtocolKind, Pair<Double, Double>> {
        if (md == null) return emptyMap()
        val out = HashMap<ProtocolKind, Pair<Double, Double>>(); var kind: ProtocolKind? = null
        fun num(x: String) = x.replace("\u00a0", "").replace(" ", "").replace(" ", "").toDoubleOrNull()
        for (l in md.lines()) {
            val h = Regex("""^== Настройка \d+: (.+?), n = \d+""").find(l.trim())
            if (h != null) { kind = kindOf(h.groupValues[1]); continue }
            val k = kind ?: continue
            Regex("""передано ([0-9   ]+) бит, принято ([0-9   ]+) бит""").find(l)?.let { m ->
                val tx = num(m.groupValues[1]); val rx = num(m.groupValues[2])
                if (tx != null && rx != null && !out.containsKey(k)) out[k] = tx to rx }
        }
        return out
    }

    private fun kindOf(t: String): ProtocolKind? = when { t.startsWith("парный с обращением") -> ProtocolKind.PAIRWISE_INV
        t.startsWith("парный") -> ProtocolKind.PAIRWISE; t.startsWith("групповой") -> ProtocolKind.GROUP
        t.contains("25519") -> ProtocolKind.DH25519; t.contains("P-256") -> ProtocolKind.DHP256; else -> null }

    /** K_кп по умолчанию: отдельный опыт с занятым ожиданием в парном протоколе (0,98 Вт против 0,476 Вт в калибровке). */
    const val K_CRIT = 2.06

    /** Сравнение по архивам; текст сохраняется рядом с первым архивом (compare_stand_*.txt) и возвращается. */
    fun fromZips(zips: List<File>, out: (String) -> Unit): String? {
        require(zips.size >= 2) { "нужны архивы не меньше двух телефонов" }
        val phones = zips.map { phone(it) }
        // Участники без калибровки или без замера не останавливают сравнение (узел Z — обязателен)
        if (!phones[0].calibrated || phones[0].exp == null) throw IllegalArgumentException("${zips[0].name} (узел Z): ${phones[0].why}")
        // Участник с калибровкой процессора, но без радиомодуля — тоже только участник
        if (Theory.hasRadio(phones[0].p!!)) for (ph in phones.drop(1)) if (ph.calibrated && !Theory.hasRadio(ph.p!!)) { ph.why = "нет калибровки радиомодуля"; ph.p = null }
        for (ph in phones.drop(1)) if (!ph.calibrated) out("Участник без сравнения: ${ph.device} — ${ph.why}; в расчёте время его ответов — по калибровке узла Z")
        for (ph in phones) if (ph.p == null) ph.p = phones[0].p
        val date = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(java.util.Date())
        val thRows = ArrayList<ResultFile.Row>(); val exRows = ArrayList<ResultFile.Row>()
        val nodeRows = ArrayList<MutableList<String>>()
        // Замер и расчёт каждого узла — для сравнения по тихому узлу
        class NodeE(val i: Int, val kind: ru.spbpu.fanet.core.proto.ProtocolKind, val n: Int, val e: Double, val rse: Double?, val a: Double)
        val nodeE = ArrayList<NodeE>()
        val perPhone = StringBuilder()
        perPhone.appendLine("Телефоны стенда (энергия одного выполнения у узла, мкДж; расчёт — модель (13) по калибровке этого телефона):")
        perPhone.appendLine("   телефон                          узел  протокол              n      замер          расчёт")
        // Строки участников: в файле эксперимента ведущего — узел Z, участника — Y1 (все Y симметричны)
        val kinds = phones[0].exp!!.rows.filter { it.node == "Z" }.map { it.kind to it.n }.distinct()
        // Паузы радиомодуля — по стенду целиком (каждый узел со скоростью своего телефона), а не так, будто все узлы —
        // копии этого телефона: быстрый телефон ждёт медленных
        val radioAll = phones.all { Theory.hasRadio(it.p!!) }
        // Проба стенда в файле эксперимента ведущего — stand_delay_j, с
        val delays = phones[0].exp!!.meta.filterKeys { it.startsWith("stand_delay_") }
            .mapNotNull { (k, v) -> k.removePrefix("stand_delay_").toIntOrNull()?.let { j -> v.toDoubleOrNull()?.let { j to it } } }.toMap()
        for (ph in phones) { val a = ph.kaCal; val b = ph.kaStand
            if (a != null && b != null && a != b) out("ВНИМАНИЕ: ${ph.device} — keepalive на стенде $b мс, в калибровке радиомодуля $a мс: калибровка не соответствует стенду") }
        for (ph in phones) { val a = ph.calCharge; val b = ph.standCharge
            if (a != null && b != null && Math.abs(a - b) > 15) out("ВНИМАНИЕ: ${ph.device} — заряд на стенде $b %, на калибровке $a %: показания тока зависят от заряда, замер / расчёт у этого телефона может быть сдвинут") }
        if (delays.isNotEmpty()) out("Проба стенда: доставка сообщения " + delays.entries.joinToString("; ") { (j, d) -> "Y$j %.2f мс".format(d * 1e3) })
        // Проба и после замера; в расчёте — меньшая из двух
        val m = phones[0].exp!!.meta
        val both = delays.keys.filter { m["stand_delay_pre_$it"] != null && m["stand_delay_post_$it"] != null }
        if (both.isNotEmpty()) out("  до / после замера: " + both.joinToString("; ") { j -> "Y$j %.2f / %.2f мс".format(
            (m["stand_delay_pre_$j"]!!.toDoubleOrNull() ?: 0.0) * 1e3, (m["stand_delay_post_$j"]!!.toDoubleOrNull() ?: 0.0) * 1e3) })
        val given = phones.map { HashMap<Pair<ru.spbpu.fanet.core.proto.ProtocolKind, Int>, List<ru.spbpu.fanet.core.protorun.Timing.Result>>() }
        if (radioAll) for ((kind, n) in kinds) if (n == phones.size - 1) {
            // Без добавки после пауз — средние пробы после пауз 50–100 мс неустойчивы (одна проба — 30 обменов)
            val t = Theory.standTimes(phones.map { it.p!! }, kind, delays)
            for (i in phones.indices) given[i][kind to n] = listOf(t[i], t[i])
        }
        for ((kind, n) in kinds) {
            var eSum = 0.0; var var2 = 0.0; var tSum = 0.0; var aSum = 0.0; var vSum = 0.0; var bSum = 0.0; var mSum = 0.0
            var ok = true; var regime = ""
            for ((i, ph) in phones.withIndex()) {
                val node = if (i == 0) "Z" else "Y1"
                // Нет строки у одного телефона — весь протокол не суммируется, но узлы остальных — в сравнении
                val r = if (!ph.calibrated) null else ph.exp?.rows?.firstOrNull { it.kind == kind && it.n == n && it.node == node }
                if (r == null) { ok = false; continue }
                regime = r.regime
                val pp = ph.p!!
                val th = Theory.rows(pp, listOf(n), hop = 1.0, given = given[i]).first { it.kind == kind && it.node == node && it.regime == r.regime }
                val eJ = r.eJ ?: r.e * pp.eM
                val e = eJ * 1e6; eSum += e; var2 += Math.pow(e * (r.rse ?: 0.0), 2.0)
                val t = th.e * pp.eM * 1e6; val a = (th.alt ?: th.e) * pp.eM * 1e6
                tSum += t; aSum += a; vSum += th.alt?.let { th.v } ?: th.v; bSum += th.b; mSum += th.msgs
                nodeE.add(NodeE(i, kind, n, e, r.rse, a))
                nodeRows.add(mutableListOf(ph.device, if (i == 0) "Z" else "Y$i", ResultFile.names[kind] ?: kind.name, n.toString(), f(e), f(a), MdReport.f(e / a)))
                perPhone.appendLine("   %-32s %-4s  %-20s %2d  %10s  %10s".format("${i + 1}. ${ph.device}", if (i == 0) "Z" else "Y$i",
                    ResultFile.names[kind], n, f(e), f(a)))
            }
            if (!ok) { out("Весь протокол «${ResultFile.names[kind]}, n = $n» не суммируется: нет замера или калибровки у части телефонов (узлы — в сравнении по тихому узлу)"); continue }
            val rse = Math.sqrt(var2) / eSum
            thRows.add(ResultFile.Row(kind, "Σ", n, regime, vSum, bSum, mSum, 0.0, tSum, null, aSum, tSum * 1e-6))
            exRows.add(ResultFile.Row(kind, "Σ", n, regime, vSum, bSum, mSum, 0.0, eSum, rse, null, eSum * 1e-6))
        }
        val meta = linkedMapOf("device" to phones.joinToString(" + ") { it.device }, "date" to date, "params" to "калибровки каждого телефона")
        val th = ResultFile(LinkedHashMap(meta).apply { put("type", "theory"); if (radioAll) put("radio", "модель радиомодуля") }, thRows, "")
        val ex = ResultFile(LinkedHashMap(meta).apply { put("type", "experiment"); put("preset", "стенд из ${phones.size} телефонов") }, exRows, "")
        val text = buildString {
            appendLine("# FANET KE — стенд из телефонов: сравнение теории и эксперимента")
            appendLine("Телефоны: " + phones.indices.joinToString("; ") { i -> val p = phones[i]; "${i + 1} — ${p.device} (${if (i == 0) "узел Z" else "узел Y$i"}, ${p.zip.name})" })
            appendLine("Единицы — мкДж: телефоны могут быть разных моделей, энергия всего протокола сводится в джоулях;")
            appendLine("расчёт каждого узла — модель (13) по калибровке его телефона (e_M, κ, ρ, σ).")
            appendLine()
            append(perPhone)
            appendLine()
            append(Compare.run(th, ex, date))
        }
        fun nodeConsole() = buildString {
            appendLine("Каждый узел, мкДж:")
            appendLine("  %-4s %-12s %-16s %10s %10s %8s".format("узел", "протокол", "телефон", "замер", "расчёт", "зам/расч"))
            for (r in nodeRows) appendLine("  %-4s %-12s %-16s %10s %10s %8s".format(r[1],
                ru.spbpu.fanet.core.theory.CompareMd.short.entries.firstOrNull { ResultFile.names[it.key] == r[2] }?.value ?: r[2],
                r[0].take(16), r[4], r[5], r[6]))
        }
        // Сравнение по тихому узлу — телефону с наименьшей ошибкой замера (медиана по протоколам). Его расчёт
        // зависит от соседей только через время ожидания (меряется точно), поэтому шумные телефоны — партнёры протокола,
        // а модель проверяется по тихому.
        // Тихий узел — среди узлов с наибольшим числом замеренных протоколов: узел с частью
        // протоколов не должен вытеснять узел со всеми пятью
        // Ошибка узла — среднеквадратичная по протоколам
        val cands = phones.indices.mapNotNull { i -> nodeE.filter { it.i == i }.mapNotNull { it.rse }.takeIf { it.isNotEmpty() }?.let { l -> Triple(i, Math.sqrt(l.sumOf { it * it } / l.size), nodeE.count { it.i == i }) } }
        val maxCnt = cands.maxOfOrNull { it.third } ?: 0
        val auto = cands.filter { it.third == maxCnt }.minByOrNull { it.second }?.let { it.first to it.second }
        val forced = forcedQuiet?.let { f -> cands.firstOrNull { it.first == f } }?.let { it.first to it.second }
        if (forcedQuiet != null && forced == null) out("Тихий узел, выбранный вручную, без замера — выбран по наименьшей ошибке")
        val quiet = forced ?: auto
        // Итоговая модель — для каждого узла с калибровкой и отчётом замера (c — по парному протоколу этого узла)
        val fin = HashMap<Int, Final>()
        for (i in phones.indices) { val own = nodeE.filter { it.i == i }; if (own.isEmpty() || !phones[i].calibrated) continue
            finalModel(phones[i], i, own.map { Triple(it.kind, it.n, it.e) }, given[i])?.let { fin[i] = it } }
        for (r in nodeRows) { val i = r[1].let { if (it == "Z") 0 else it.removePrefix("Y").toIntOrNull() ?: -1 }
            val kind = ResultFile.names.entries.firstOrNull { it.value == r[2] }?.key
            val j = nodeE.filter { it.i == i }.indexOfFirst { it.kind == kind && it.n.toString() == r[3] }
            val a = fin[i]?.a?.getOrNull(j); if (a != null) { r[5] = f(a); r[6] = MdReport.f(r[4].replace("\u00a0", "").replace(" ", "").replace(',', '.').toDouble() / a) } else { r[5] = "—"; r[6] = "—" } }
        var quietMd = ""; var quietHead: String? = null; var summaryText = ""
        if (quiet != null) {
            val qi = quiet.first; val ph = phones[qi]; val role = if (qi == 0) "Z" else "Y$qi"
            val own = nodeE.filter { it.i == qi }
            val fm = fin[qi]
            if (fm == null) quietHead = "Итоговая модель для ${ph.device} не рассчитана: нет калибровки радиомодуля или отчёта замера стенда."
            else {
                val ok = fm.ok; val tot = fm.total
                quietHead = "**Итоговая модель — ${ph.device} ($role), ошибка замера ${MdReport.f(100 * quiet.second, 1)} %" +
                    (if (forced != null) ", тихий узел выбран вручную" else "") + ": отношений протоколов в пределах ±15 % — $ok из $tot** (c = ${MdReport.f(fm.c)})" +
                    (if (quiet.second > 0.055) "\n\nОшибка замера тихого узла больше 5,5 %: стенд неточный, сравнение ненадёжно." else "")
                quietMd = "## Итоговая модель: тихий узел ${ph.device} ($role)\n\n" + fm.note + "\n\n" +
                    MdReport.table(listOf("Протокол", "n", "Замер", "Ст. ошибка", "Вычисления", "Ожидание", "Связь", "Расчёт", "Замер / расчёт"),
                        own.indices.map { j -> listOf(ResultFile.names[own[j].kind] ?: own[j].kind.name, own[j].n.toString(), f(own[j].e),
                            own[j].rse?.let { r -> "±" + MdReport.f(100 * r, 1) + " %" } ?: "—", f(fm.comp[j]), f(fm.wait[j]), f(fm.c * fm.radio[j]), f(fm.a[j]), MdReport.f(own[j].e / fm.a[j])) },
                        setOf(1, 2, 4, 5, 6, 7, 8)) + "\n"
                summaryText = summary(phones.size, ph.device, role, quiet.second, forced != null, own.map { Triple(it.kind, it.n, it.e) }, fm)
            }
        }
        val file = File(zips[0].absoluteFile.parentFile, "compare_stand_" + java.text.SimpleDateFormat("yyyyMMdd_HHmm").format(java.util.Date()) + ".md")
        val md = (if (summaryText.isNotEmpty()) "```\n$summaryText\n```\n\n" else "") + quietMd +
            MdReport.table(listOf("Телефон", "Узел", "Архив"), phones.indices.map { i -> listOf(phones[i].device, if (i == 0) "Z (ведущий)" else "Y$i", phones[i].zip.name) }) +
            "\n" + MdReport.details("Энергия у каждого узла (замер и расчёт итоговой модели по своему c, мкДж)", MdReport.table(listOf("Телефон", "Узел", "Протокол", "n", "Замер", "Расчёт", "Замер / расчёт"),
                nodeRows, setOf(3, 4, 5, 6)))
        file.writeText(ru.spbpu.fanet.core.theory.CompareMd.doc("Стенд из ${phones.size} телефонов: сравнение модели и эксперимента, $date", th, ex, text, md, headline = quietHead))
        if (summaryText.isNotEmpty()) out(summaryText) else out(ru.spbpu.fanet.core.theory.CompareMd.lastConsole.trimEnd().replace("Итог:", nodeConsole() + "Итог:"))
        out("Подробно: ${file.name}")
        return text
    }
}
