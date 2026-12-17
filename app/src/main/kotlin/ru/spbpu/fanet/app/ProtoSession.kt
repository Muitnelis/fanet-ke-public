package ru.spbpu.fanet.app

import android.os.Build
import android.os.SystemClock
import ru.spbpu.fanet.core.Counters
import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.CalibFromReports
import ru.spbpu.fanet.core.meter.ProtoMeasurement
import ru.spbpu.fanet.core.net.TaggedTransport
import ru.spbpu.fanet.core.proto.KeyProtocol
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.SignedDhProtocol
import ru.spbpu.fanet.core.proto.createProtocol
import ru.spbpu.fanet.core.protorun.Cancelled
import ru.spbpu.fanet.core.protorun.Offline
import ru.spbpu.fanet.core.protorun.ProtoPhone
import ru.spbpu.fanet.core.protorun.ProtoRun
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

/**
 * Прогон протоколов: телефон — измеряемый узел, остальные узлы — виртуальные на ноутбуке.
 * Настройки (протокол, n) объединены в группы; в цикле группы на один простой приходятся серии всех её
 * настроек: «простой — серия 1 — серия 2 — серия 3», порядок серий сдвигается в каждом цикле
 * (не всегда одна и та же настройка сразу после простоя). Опорный уровень простоя — прямая Тейла — Сена
 * по всем простоям группы, как в калибровках.
 *
 * прогон вычислений без радио (Preset.offline): ноутбук не нужен; виртуальные узлы выполняют протокол
 * в памяти телефона до замера (запись), в замере телефон повторяет только свои вычисления по записи (core Offline).
 * отчёт прогона — только замер (энергия, числа операций, длительность) и файл эксперимента exp_*; сравнение с теорией
 * и выводы — режим «Сравнение теории и эксперимента». Одиночные выполнения («Плата за сеанс») убраны: плата за сеанс
 * разностью прогонов не измеряется (два режима драйвера Wi-Fi), её даёт калибровка сети.
 */
object ProtoSession {
    /**
     * Настройка серии: протокол, n и роль телефона (0 — новый узел Z, 1 — действующий узел Y₁); серия непрерывная.
     * в одном прогоне — обе роли: энергия всего протокола E_Σ = E_Z + n·E_Y (все узлы Y симметричны),
     * как в разделе 5 отчёта (34)–(40).
     */
    class Cfg(val kind: ProtocolKind, val n: Int, val node: Int = 0)
    /** Stand: 1 — стенд из телефонов, этот телефон — ведущий (узел Z); 2 — участник (узел Y, StandFollower). */
    class Preset(val title: String, val groups: List<List<Cfg>>, val minCycles: Int, val maxCycles: Int,
                 val offline: Boolean = false, val stand: Int = 0)

    /** Пять протоколов: и парный с вычислением λ во время выполнения (раздел 5.4 отчёта). */
    private val ALL = listOf(ProtocolKind.PAIRWISE, ProtocolKind.PAIRWISE_INV, ProtocolKind.DH25519, ProtocolKind.DHP256, ProtocolKind.GROUP)
    /** Группа на каждое n: пять протоколов × две роли, вперемешку. */
    private fun both(vararg ns: Int) = ns.map { n -> ALL.flatMap { listOf(Cfg(it, n, 0), Cfg(it, n, 1)) } }
    val presets = listOf(
        // «Без радио» — offlinePreset(n)
        Preset("Стенд из телефонов: этот телефон — узел Z, ведущий (пять протоколов, n = телефонов − 1, ≈ 15–25 мин; IP ноутбука и число телефонов — вверху экрана)", emptyList(), 4, 8, stand = 1),
        Preset("Стенд из телефонов: этот телефон — участник, узел Y (IP ноутбука — вверху экрана)", emptyList(), 0, 0, stand = 2),
    )
    private fun word(n: Long, one: String, few: String, many: String): String {
        val a = n % 100; val b = n % 10
        return if (a in 11..14) many else when (b) { 1L -> one; 2L, 3L, 4L -> few; else -> many }
    }

    /** Длина серии, с. */
    const val BLOCK_SEC = 15
    /** Пауза ведущего после каждого выполнения на стенде, мс: без неё стенд сам нагружает канал. */
    const val RUN_PAUSE_MS = 20L
    /** Разогрев стенда перед циклами, с на настройку. */
    const val WARM_SEC = 8
    const val SETTLE_SEC = 60
    const val NOISE_SEC = 30
    /** Записей выполнений на настройку в прогоне без радио (повторяются по кругу). */
    const val TRANSCRIPTS = 8

    /**
     * Среднее, у которого 10 % самых долгих значений заменены 90-м процентилем: долгие обмены учитываются,
     * но один обмен 300 мс из 15 не сдвигает среднее на 20 мс.
     */
    fun robustMean(v: List<Double>): Double {
        if (v.size < 5) return v.average()
        val s = v.sorted(); val cap = s[(s.size * 0.9).toInt().coerceAtMost(s.size - 1)]
        return s.map { minOf(it, cap) }.average()
    }

    /** Pre — стенд: соединение с ноутбуком и роль уже есть (CalibrationService.runStand). */
    /**
     * «Вычисления без радио» — одно n за прогон (вводится на экране): пять протоколов, роли Z и Y₁. В повторе узел
     * тратит работу настоящего ПДСЧ (Offline.SeededRandom.real) — энергия ПДСЧ как в протоколе.
     */
    fun offlinePreset(n: Int) = Preset("Вычисления без радио: пять протоколов, n = $n, роли Z и Y₁ (ноутбук нужен только для отправки отчётов)",
        both(n), 3, 3, offline = true)

    fun run(svc: CalibrationService, presetNo: Int, pre: Pair<ProtoPhone, List<String>>? = null) = runPreset(svc, presets[presetNo], pre)

    fun runPreset(svc: CalibrationService, preset: Preset, pre: Pair<ProtoPhone, List<String>>? = null) {
        if (preset.stand == 2) { StandFollower.run(svc, preset.title, pre); return }
        val stand = preset.stand == 1
        val offline = preset.offline
        val probe = BatteryProbe(svc)
        val sb = StringBuilder()
        fun line(s: String) { sb.append(s).append('\n'); CalState.add(s) }
        /** Только в отчёт (подробный журнал), не на экран. */
        fun detail(s: String) { sb.append(s).append('\n') }
        line("FANET KE, ${if (offline) "прогон вычислений без радио" else "прогон протоколов"}, версия ${MainActivity.APP_VERSION}, " +
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()))
        line("Устройство: ${DevName.full} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
        line(wifiPsLine())
        line("Серия: ${preset.title}")
        if (offline) line("Сообщений нет: виртуальные узлы выполняют протокол на телефоне до замера, в замере телефон повторяет только свои вычисления.")
        if (probe.isPlugged()) line("ВНИМАНИЕ: подключено зарядное устройство — замер будет недействителен.")
        conditions(Conditions.check(svc, !offline, if (offline) null else svc.localIp()), ::line, ::detail)
        val calRes = CalibFromReports.from(Reports.all(svc).filter { ru.spbpu.fanet.core.meter.ReportName.isText(it.name) }.map { it.name to it.readText() })
        detail(calRes.description)
        Counters.enabled = false
        SignedDhProtocol.tsWindowMs = Long.MAX_VALUE / 4

        val ph: ProtoPhone? = pre?.first ?: if (offline) null else ((if (stand) svc.connectToLaptop(::line, "Z") else svc.waitProtoPeer(::line)) ?: return)
        if (pre == null) ph?.start()
        // Стенд: ноутбук сообщает число телефонов; n = телефонов − 1, все узлы — телефоны
        var groups = preset.groups
        var standPhones = 0
        var standQuiet = 0   // Тихий узел Y_q, выбранный на ноутбуке; 0 — добавочные циклы по своему замеру
        if (stand) {
            val role = pre?.second ?: ph!!.standRole(15 * 60_000L) { CalState.cancel }
            if (role == null || role.size < 2 || role[0] != "stand") {
                line("Замер стенда не начался: остальные телефоны не подключились за 15 мин, связь прервана или замер остановлен."); ph?.close(); return }
            val k = role[1].toInt()
            standPhones = k
            standQuiet = role.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1 until k } ?: 0
            line("Пауза ведущего после каждого выполнения: $RUN_PAUSE_MS мс.")
            if (standQuiet > 0) line("Добавочные циклы — по точности замера тихого узла Y$standQuiet (выбран на ноутбуке).")
            groups = listOf(ALL.map { Cfg(it, k - 1, 0) })
            line("Стенд из $k телефонов: этот телефон — узел Z, остальные — узлы Y₁…Y${k - 1} (n = ${k - 1}); виртуальных узлов нет.")
        }
        line(if (ph != null) "Ноутбук подключён. Дальше телефон не трогайте." else "Ноутбук не нужен. Дальше телефон не трогайте.")
        /** Строка в журнал ноутбука (итог этапа) и строка состояния в его окне (текущий этап, «~», в журнал не пишется). */
        fun label(s: String) { ph?.label(s) }
        fun status(s: String) { ph?.label("~$s") }

        val samples = ArrayList<BatteryProbe.Sample>()
        val blocks = ArrayList<Pair<Int, CalBlock>>()           // Номер настройки (0 — простой группы) → блок
        val countsCsv = StringBuilder("cfg,protocol,n,node,runs,M,A,I,Mp,Ip,Mq,Aq,Iq,H256,H512,AES,KE,C,bitsSent,bitsRecv,msgSent,msgRecv\n")
        val runsTotal = AtomicLong()
        val busyNs = AtomicLong()        // Суммарное время выполнений (для сеанса одиночных выполнений)
        val t0 = SystemClock.elapsedRealtime()
        var k = 0
        var base = t0

        val st = Shared()
        val keyProblems = ArrayList<String>()
        val worker = Thread({
            val rnd = SecureRandom()
            try {
                while (!st.stopAll) {
                    if (!st.active && !st.countReq) { Thread.sleep(5); continue }
                    // Настройка читается после флага начала: основной поток записывает её раньше флага
                    val counting = st.countReq
                    val p = st.proto ?: continue
                    val prep = st.prep
                    val cfg = st.cfgId
                    val self = st.self
                    val b = ++st.blockNo
                    val net = if (ph != null) { ph.openBlock(b, cfg, counting); ph.transport(self) { st.stopAll } } else null
                    val d = ProtoPhone.KeyDigest(); var r = 0; var bad = 0
                    val dp = HashMap<Int, ProtoPhone.KeyDigest>()      // Стенд: суммы ключей с каждым участником
                    val countRuns = if (prep != null) prep.transcripts.size else 3
                    val c = Counters()
                    if (counting) { Counters.bind(c); Counters.enabled = true }
                    val ts = System.currentTimeMillis()
                    try {
                        while (!st.stopAll && if (counting) (r < countRuns && (r == 0 || prep != null || System.currentTimeMillis() - ts < 3000)) else st.active) {
                            val tr = System.nanoTime()
                            if (net != null) { val keys = p.run(TaggedTransport(net, ProtoRun.tag(b, r)), rnd); d.add(keys)
                                if (stand) for ((pp, kk) in keys) dp.getOrPut(pp) { ProtoPhone.KeyDigest() }.add(mapOf(0 to kk)) }
                            else if (!prep!!.run(r)) bad++
                            r++
                            if (!counting) { busyNs.addAndGet(System.nanoTime() - tr); runsTotal.incrementAndGet()
                                // Пауза вне времени выполнения (busyNs) — темп выполнений и сообщений ниже
                                if (RUN_PAUSE_MS > 0 && stand && st.active) Thread.sleep(RUN_PAUSE_MS) }
                        }
                    } finally { Counters.enabled = false }
                    val keysOk: Boolean
                    if (ph != null) {
                        val ans = ph.endBlock(b, r)
                        keysOk = if (!stand) ans == "ok ${d.hex()} $r" else {
                            // Стенд: «stand r1 d1 r2 d2 …» — у каждого участника столько же выполнений и та же сумма ключей с Z
                            val t = ans?.trim()?.split(" ") ?: emptyList()
                            t.firstOrNull() == "stand" && (t.size - 1) / 2 >= 1 && (0 until (t.size - 1) / 2).all { i ->
                                t[1 + 2 * i] == r.toString() && t[2 + 2 * i] == (dp[i + 1]?.hex() ?: "") }
                        }
                        // Время виртуальных узлов ноутбука в серии
                        if (!counting && !stand) ph.peerStats()?.let { s -> st.peerReactNs.addAndGet(s[0]); st.peerReacts.addAndGet(s[1]); st.peerBusyNs.addAndGet(s[2]) }
                        // Контрольные суммы ключей — только при расхождении: телефон и ноутбук
                        if (!keysOk) synchronized(keyProblems) { keyProblems.add("серия $b: телефон ${d.hex()} ($r выполнений), " +
                            (if (stand) "участники: " else "ноутбук: ") + (ans ?: "нет ответа")) }
                    } else {
                        keysOk = bad == 0
                        if (!keysOk) synchronized(keyProblems) { keyProblems.add("серия $b: ключи не совпали с записью в $bad выполнениях из $r") }
                    }
                    st.lastKeysOk = keysOk
                    if (counting) { st.countDone = ProtoMeasurement.perRunOf(c, maxOf(r, 1)); st.countReq = false }
                    st.busy = false
                }
            } catch (_: Cancelled) {
            } catch (t: Throwable) { st.workerError = t.message ?: t.javaClass.simpleName }
        }, "proto-worker").apply { start() }

        // Пауза опроса проверяется внутри одного вызова: между блоками и настройками (выдача ключей, расчёт)
        // Опрос законно прерывается на доли секунды, и это вне блоков замера.
        fun pollUntil(tEnd: Long, phase: String, until: (() -> Boolean)? = null) {
            var prev: BatteryProbe.Sample? = null
            k = 0; base = SystemClock.elapsedRealtime()
            while (SystemClock.elapsedRealtime() < tEnd && (until == null || !until())) {
                val smp = probe.sample(phase, withBattery = k % 10 == 0, c1 = runsTotal.get(),
                    c2 = ph?.let { it.bitsTx.get() + it.bitsRx.get() } ?: 0L, c3 = ph?.msgs?.get() ?: 0L)
                samples.add(smp)
                k++
                if (!smp.interactive) throw Abort("экран выключился")
                if (prev != null && smp.tMs - prev.tMs > 2000)
                    throw Abort("система приостановила приложение на %.0f с".format((smp.tMs - prev.tMs) / 1000.0))
                if (smp.plugged == true) throw Abort("подключено зарядное устройство")
                if (CalState.cancel) throw Abort("остановлено кнопкой «Остановить замер»")
                ph?.error?.let { throw Abort("связь с ноутбуком потеряна (${it.message ?: it.javaClass.simpleName})") }
                st.workerError?.let { throw Abort("ошибка протокола: $it") }
                prev = smp
                val wait = base + 100L * k - SystemClock.elapsedRealtime()
                if (wait > 0) SystemClock.sleep(wait)
            }
        }
        /** Блок: idle — простой группы (cfg = −номер группы), proto — серия настройки cfg. */
        fun block(kind: String, cfg: Int, proto: KeyProtocol? = null, prep: Offline.Prepared? = null, title: String = "простой", self: Int = 0, secs: Int = BLOCK_SEC) {
            // Предыдущая серия должна быть закрыта (ответ ноутбука получен) — это начало блока, до окна замера
            pollUntil(SystemClock.elapsedRealtime() + 10_000, "wait") { !st.busy }
            status("$title, $secs с")
            val bitsTx0 = ph?.bitsTx?.get() ?: 0L; val bitsRx0 = ph?.bitsRx?.get() ?: 0L; val m0 = ph?.msgs?.get() ?: 0L
            val r0 = runsTotal.get(); val bz0 = busyNs.get()
            val w0 = ph?.waitNs?.get() ?: 0L; val ws0 = ph?.waits?.get() ?: 0L; val g0 = ph?.gapSnapshot()
            val pr0 = st.peerReactNs.get(); val prs0 = st.peerReacts.get(); val pb0 = st.peerBusyNs.get()
            if (kind == "proto") { st.proto = proto; st.prep = prep; st.cfgId = cfg; st.self = self; st.busy = true; st.active = true }
            if (stand && kind == "idle") ph?.send('I', "idle_start $cfg".toByteArray())
            val b0 = SystemClock.elapsedRealtime()
            // Опыт «блоки стенда по обновлениям ODPM» (узел Z, Android 15+): блок длится до второго обновления
            // показаний ODPM после начала — в каждом блоке целиком лежит хотя бы один интервал ODPM (≈ 20 с); блок 20–40 с
            pollUntil(b0 + secs * 1000L, kind)
            val b1 = SystemClock.elapsedRealtime()
            if (stand && kind == "idle") ph?.send('I', "idle_end $cfg".toByteArray())
            st.active = false
            // Время выполнений — после завершения последнего выполнения серии (оно идёт уже за концом блока)
            if (kind == "proto") pollUntil(SystemClock.elapsedRealtime() + 10_000, "wait") { !st.busy }
            val runs = runsTotal.get() - r0; val msgs = (ph?.msgs?.get() ?: 0L) - m0
            blocks.add(cfg to CalBlock(kind, b0, b1, ops = runs, bytesTx = ((ph?.bitsTx?.get() ?: 0L) - bitsTx0) / 8,
                bytesRx = ((ph?.bitsRx?.get() ?: 0L) - bitsRx0) / 8, msgs = msgs, busyMs = (busyNs.get() - bz0) / 1_000_000,
                waitUs = ((ph?.waitNs?.get() ?: 0L) - w0) / 1000, waits = (ph?.waits?.get() ?: 0L) - ws0,
                peerBusyUs = (st.peerBusyNs.get() - pb0) / 1000, peerReactUs = (st.peerReactNs.get() - pr0) / 1000, peerReacts = st.peerReacts.get() - prs0,
                gaps = ph?.gapSnapshot()?.let { g1 -> LongArray(g1.size) { g1[it] - (g0?.getOrNull(it) ?: 0L) } } ?: LongArray(0)))
            val sec = (b1 - b0) / 1000.0
            label(if (kind != "proto") "  простой, %.0f с".format(sec)
                else "  $title: $runs ${word(runs, "выполнение", "выполнения", "выполнений")} за %.0f с".format(sec) +
                    (if (msgs > 0) ", %.0f сообщ./с".format(msgs / sec) else "") +
                    if (st.lastKeysOk) ", ключи совпали" else ", КЛЮЧИ НЕ СОВПАЛИ")
        }
        fun analyze(group: Int, members: Set<Int>, cfg: Int, perRun: Map<String, Double>): ProtoMeasurement {
            val bs = blocks.filter { it.first == -group || it.first == cfg }.map { it.second }
            val all = blocks.filter { it.first == -group || it.first in members }.map { it.second }
            val a = all.minOf { it.t0 }; val z = all.maxOf { it.t1 }
            return ProtoMeasurement(samples.filter { it.tMs in a..z }.map { BatteryProbe.toMeter(it) }, bs, perRun, calRes.calib, 0, radio = !offline)
        }

        /**
         * Задержка сети после паузы, два замера с сообщением 72 байта:
         *   отправка после паузы — телефон g мс ничего не передаёт, затем сообщение, ноутбук сразу отвечает;
         *   приём после паузы — телефон отправляет, ноутбук отвечает через g мс (телефон всё это время ждёт);
         *   время обмена — без паузы ноутбука.
         * Если радиомодуль Wi-Fi (или процессор) засыпает, пока телефон долго считает или ждёт, время растёт с паузой.
         * Обмен — в отдельном потоке, основной поток продолжает опрос (иначе проверка пропусков опроса остановит замер).
         */
        val standDelay = java.util.TreeMap<Int, Double>(); val standMeta = java.util.TreeMap<String, String>()
        val standPre = java.util.TreeMap<Int, Double>()
        // Проба стенда — медиана доставки сообщения узлу Y через ноутбук после коротких пауз;
        // и после замера
        fun standProbe(ph: ru.spbpu.fanet.core.protorun.ProtoPhone, whenTxt: String): Map<Int, Double> {
            status("проба стенда ($whenTxt)"); label("Проба стенда ($whenTxt): время доставки сообщения узлам Y")
            val fin = java.util.concurrent.atomic.AtomicBoolean(false)
            // Только короткие паузы — задержка доставки; задержки после тишины меряет калибровка радиомодуля
            val gapsP = listOf(2L, 5L, 10L, 20L)
            val res = java.util.TreeMap<Int, List<Double>>()
            Thread {
                try { for (y in 1 until standPhones) { val v = ArrayList<Double>()
                    for (g in gapsP) v.addAll(ph.standPing(y, g, 10))
                    synchronized(res) { res[y] = v } } } catch (_: Throwable) {}
                fin.set(true)
            }.apply { isDaemon = true; start() }
            pollUntil(SystemClock.elapsedRealtime() + 60_000L, "probe") { fin.get() }
            val out = java.util.TreeMap<Int, Double>()
            synchronized(res) { for ((y, v) in res) if (v.size >= 10) out[y] = v.sorted()[v.size / 2] }
            line(if (out.isEmpty()) "Проба стенда ($whenTxt): ответа нет"
                else "Проба стенда ($whenTxt), доставка сообщения через ноутбук (медиана): " + out.entries.joinToString("; ") { (y, d) -> "Y$y — %.2f мс".format(d * 1e3) })
            return out
        }
        val rttUp = java.util.TreeMap<Long, MutableList<Double>>(); val rttDown = java.util.TreeMap<Long, MutableList<Double>>()
        val gaps = listOf(0L to 20, 2L to 20, 5L to 20, 10L to 20, 20L to 20, 50L to 15, 100L to 10)
        fun latencyProbe(title: String, store: Boolean) {
            if (ph == null) return
            // Таблица — своя у каждого замера; в файл эксперимента — первый (до замера)
            val upL = java.util.TreeMap<Long, MutableList<Double>>(); val downL = java.util.TreeMap<Long, MutableList<Double>>()
            status("время обмена после паузы")
            val finished = java.util.concurrent.atomic.AtomicBoolean(false)
            val th = Thread {
                try {
                    for ((g, cnt) in gaps) { val r = ph.echo(g, cnt); if (r.isEmpty()) break
                        synchronized(upL) { upL.getOrPut(g) { ArrayList() }.addAll(r) } }
                    for ((g, cnt) in gaps) { val r = ph.delayedEcho(g, cnt); if (r.isEmpty()) break
                        synchronized(upL) { downL.getOrPut(g) { ArrayList() }.addAll(r) } }
                } catch (_: Throwable) {}
                finished.set(true)
            }.apply { isDaemon = true; start() }
            pollUntil(SystemClock.elapsedRealtime() + 60_000L, "echo") { finished.get() }
            th.join(3000)
            line("\n$title, мс (медиана; 90 % — до):")
            synchronized(upL) {
                if (upL.isEmpty()) { line("  ноутбук не ответил"); return }
                fun q(v: List<Double>, x: Double) = v.sorted().let { it[minOf(it.size - 1, (it.size * x).toInt())] } * 1e3
                line("  пауза, мс   отправка после паузы      приём после паузы")
                for ((g, _) in gaps) {
                    val u = upL[g]; val d = downL[g]
                    if (u == null && d == null) continue
                    line("  %5d       %s      %s".format(g, u?.let { "%6.2f; %6.2f (%2d)".format(q(it, 0.5), q(it, 0.9), it.size) } ?: "          —        ",
                        d?.let { "%6.2f; %6.2f (%2d)".format(q(it, 0.5), q(it, 0.9), it.size) } ?: "—"))
                }
            }
            if (store) synchronized(rttUp) { rttUp.putAll(upL); rttDown.putAll(downL) }
        }
        class Done(val cfg: Cfg, val title: String, val m: ProtoMeasurement)
        val done = ArrayList<Done>()
        var aborted: String? = null
        val total = groups.sumOf { it.size }
        // Примерное оставшееся время — на экран телефона и ноутбуку (стенд: «В процессе» и время)
        fun groupSec(n: Int, cycles: Int) = n * (WARM_SEC + 4.0) + cycles * BLOCK_SEC * (n + 1.0) + BLOCK_SEC
        val postSec = 15.0 + if (stand) 8.0 * maxOf(1, standPhones - 1) else 0.0
        if (ph != null) CalState.etaSink = { ph.label(it) }
        CalState.eta(SETTLE_SEC + 15.0 + (if (stand) 8.0 * maxOf(1, standPhones - 1) else 0.0) +
            groups.sumOf { groupSec(it.size, preset.minCycles) } + postSec)
        try {
            // Пауза и тест шума — одно и то же время: шум считается по последним NOISE_SEC с паузы.
            line("\nПауза $SETTLE_SEC с (последние $NOISE_SEC с — тест шума простоя)")
            label("Пауза $SETTLE_SEC с перед замером (последние $NOISE_SEC с — тест шума)"); status("пауза $SETTLE_SEC с")
            pollUntil(SystemClock.elapsedRealtime() + (SETTLE_SEC - NOISE_SEC) * 1000L, "settle")
            pollUntil(SystemClock.elapsedRealtime() + NOISE_SEC * 1000L, "noise")
            val nv = svc.noiseVerdict(samples, !offline); line(nv); label(nv)
            latencyProbe("Время обмена сообщением (72 байта) с ноутбуком после паузы без обмена (до замера)", true)
            // Проба стенда — время доставки сообщения узлу Y через ноутбук, тем же путём, что у протоколов
            if (stand && ph != null) {
                standPre.putAll(standProbe(ph, "до замера"))
                standDelay.putAll(standPre)
            }
            var cfgNo = 0
            for ((gi, group) in groups.withIndex()) {
                val g = gi + 1
                // Настройки группы: ключевой материал (или запись выполнений), протокол, прогон с подсчётом
                class Item(val no: Int, val cfg: Cfg, val proto: KeyProtocol, val prep: Offline.Prepared?, val perRun: Map<String, Double>, val title: String)
                val items = ArrayList<Item>()
                var countOk = true
                for (c in group) {
                    cfgNo++
                    val self = c.node
                    val title = "${ProtoRun.kindNames[c.kind]}, n = ${c.n}, узел ${if (self == 0) "Z" else "Y₁"}"
                    detail("Настройка $cfgNo из $total: $title")
                    status(if (offline) "запись выполнений: $title" else "подсчёт операций: $title")
                    val prep: Offline.Prepared?; val proto: KeyProtocol
                    if (offline) {
                        prep = try { Offline.prepare(c.kind, c.n, self, TRANSCRIPTS) } catch (e: Exception) { throw Abort("запись выполнений: ${e.message}") }
                        proto = prep.proto
                    } else {
                        prep = null
                        proto = createProtocol(c.kind, ph!!.configure(cfgNo, c.kind, c.n, self))
                    }
                    st.proto = proto; st.prep = prep; st.cfgId = cfgNo; st.self = self; st.countDone = null; st.busy = true; st.countReq = true
                    pollUntil(SystemClock.elapsedRealtime() + 30_000L, "count") { st.countDone != null }
                    val perRun = st.countDone ?: throw Abort("прогон с подсчётом не завершился за 30 с")
                    if (!st.lastKeysOk) countOk = false
                    val runs = prep?.transcripts?.size ?: 3
                    countsCsv.append("$cfgNo,${c.kind.name},${c.n},$self,$runs," + listOf("M", "A", "I", "Mp", "Ip", "Mq", "Aq", "Iq", "H256", "H512", "AES", "KE", "C",
                        "bitsSent", "bitsRecv", "msgSent", "msgRecv").joinToString(",") { "%.3f".format(java.util.Locale.US, perRun[it] ?: 0.0) } + "\n")
                    items.add(Item(cfgNo, c, proto, prep, perRun, title))
                }
                val ns = group.map { it.n }.distinct().joinToString(", ")
                label("Подсчёт операций, n = $ns: ${items.size} ${word(items.size.toLong(), "настройка", "настройки", "настроек")} по " +
                    "${if (offline) TRANSCRIPTS else 3} выполнения" + if (countOk) ", ключи совпали" else ", КЛЮЧИ НЕ СОВПАЛИ")
                detail("Группа $g: " + items.joinToString("; ") { it.title })
                val members = items.map { it.no }.toSet()
                // Разогрев — каждая настройка WARM_SEC с, в замер не входит: после долгого простоя сообщения первого цикла
                // идут в несколько раз медленнее
                if (stand) {
                    label("Разогрев: каждая настройка $WARM_SEC с (в замер не входит)")
                    val from = blocks.size
                    ph?.send('I', "warm_start $g".toByteArray())
                    for (it in items) block("proto", it.no, it.proto, it.prep, it.title, it.cfg.node, secs = WARM_SEC)
                    ph?.send('I', "warm_end $g".toByteArray())
                    while (blocks.size > from) blocks.removeAt(blocks.size - 1)
                }
                var c = 0
                // Первые minCycles циклов — все настройки вперемешку с простоем (дрейф ложится на все поровну); добавочные
                // циклы — простой и только настройки, которым ещё не хватает точности (как добавочные циклы калибровок)
                var cycleItems: List<Item> = items
                // Прогноз сходимости (Convergence) — настройку, точность которой не дойдёт до 10 % за оставшиеся циклы
                // или не улучшается два добавочных цикла, больше не повторяем
                val hist = HashMap<Int, ArrayList<ru.spbpu.fanet.core.meter.Convergence.Point>>()
                val given = HashSet<Int>()
                // С тихим узлом (выбран на ноутбуке) — порог 5 % вместо 10 %, до 12 циклов; протокол, однажды
                // дошедший до порога, больше не повторяется
                val target = if (stand && standQuiet > 0) 0.05 else 0.10
                // Предел — не число циклов, а 5 мин чистого замера на протокол (при 15 с — 20 циклов, при 5 с — 60);
                // раньше прекращают сходимость до 5 % и прогноз «не достижимо / не снижается»
                val maxC = if (stand && standQuiet > 0) (300 + BLOCK_SEC - 1) / BLOCK_SEC else preset.maxCycles
                // Минимум — не меньше 60 с чистого замера на протокол: оценка ошибки по нескольким коротким сериям ненадёжна
                val minC = if (stand) maxOf(preset.minCycles, (60 + BLOCK_SEC - 1) / BLOCK_SEC) else preset.minCycles
                val doneCfg = HashSet<Int>()
                while (true) {
                    c++
                    line("  цикл $c" + if (cycleItems.size < items.size) " (добавочный: " + cycleItems.joinToString { ru.spbpu.fanet.core.protorun.ProtoRun.kindNames[it.cfg.kind] ?: it.title } + ")" else "")
                    label("Цикл $c" + (if (groups.size > 1) " (n = $ns)" else "") + if (cycleItems.size < items.size) " — только неточные: " + cycleItems.joinToString { ru.spbpu.fanet.core.protorun.ProtoRun.kindNames[it.cfg.kind] ?: it.title } else "")
                    CalState.eta(maxOf(minC - c + 1, 1) * BLOCK_SEC * (cycleItems.size + 1.0) + BLOCK_SEC +
                        groups.drop(gi + 1).sumOf { groupSec(it.size, preset.minCycles) } + postSec)
                    block("idle", -g)
                    val rot = cycleItems.indices.map { j -> cycleItems[(j + c - 1) % cycleItems.size] }
                    for (it in rot) block("proto", it.no, it.proto, it.prep, it.title, it.cfg.node)
                    if (c >= minC) {
                        if (c >= maxC) break
                        // Точность тихого узла Y_q — его ответ через ноутбук «acc c no:valid:enough:used:rse;…»
                        var quietAcc: Map<Int, List<String>>? = null
                        if (stand && standQuiet > 0 && ph != null) {
                            ph.accs.clear(); ph.send('I', "acc_req $c $standQuiet".toByteArray())
                            val ans = ph.accs.poll(20, java.util.concurrent.TimeUnit.SECONDS)
                            quietAcc = ans?.trim()?.split(" ")?.getOrNull(2)?.split(";")?.mapNotNull { e ->
                                val f = e.split(":"); f[0].toIntOrNull()?.let { it to f } }?.toMap()
                            if (quietAcc == null) line("  тихий узел Y$standQuiet не ответил о точности — цикл решается по замеру этого телефона")
                            else { val qs = "  точность тихого узла Y$standQuiet (цикл $c): " + items.joinToString("; ") { item ->
                                val f = quietAcc[item.no]; (ru.spbpu.fanet.core.protorun.ProtoRun.kindNames[item.cfg.kind] ?: item.title) + " " +
                                    (f?.getOrNull(4)?.toDoubleOrNull()?.takeIf { it >= 0 }?.let { "%.1f %%".format(100 * it) } ?: "—") }
                                line(qs); label(qs) }   // И на ноутбук
                        }
                        val left = items.filter { it.no !in given && it.no !in doneCfg }.filter { item ->
                            val q = quietAcc?.get(item.no)
                            val enough: Boolean; val valid: Boolean; val used: Int; val rse: Double?
                            if (quietAcc != null) {
                                valid = q?.getOrNull(1) == "1"
                                used = q?.getOrNull(3)?.toIntOrNull() ?: 0; rse = q?.getOrNull(4)?.toDoubleOrNull()?.takeIf { it >= 0 }
                                enough = valid && used >= 3 && rse != null && rse <= target
                            } else {
                                val m = analyze(g, members, item.no, item.perRun)
                                valid = m.valid; enough = m.enoughToStop; used = m.rows.count { r -> r.used }; rse = m.rse
                            }
                            if (enough) { doneCfg.add(item.no); return@filter false }
                            if (!valid) return@filter true
                            val h = hist.getOrPut(item.no) { ArrayList() }; h.add(ru.spbpu.fanet.core.meter.Convergence.Point(used, rse))
                            val nMax = used + (maxC - c)
                            val v = ru.spbpu.fanet.core.meter.Convergence.verdict(h, target, nMax)
                            if (v == ru.spbpu.fanet.core.meter.Convergence.Verdict.UNREACHABLE || v == ru.spbpu.fanet.core.meter.Convergence.Verdict.STAGNANT) {
                                given.add(item.no)
                                line("  ${item.title}: " + ru.spbpu.fanet.core.meter.Convergence.why(v, h.last(), target, nMax) + "; больше не повторяю")
                                false
                            } else true
                        }
                        if (left.isEmpty()) break
                        cycleItems = left
                    }
                }
                block("idle", -g)
                for (it in items) {
                    val m = analyze(g, members, it.no, it.perRun)
                    for (l in m.summary("Настройка ${it.no}: ${it.title}", withModel = false).trimEnd().lines()) detail(l)
                    line(ru.spbpu.fanet.core.meter.MdReport.protoBrief(it.title, m))
                    done.add(Done(it.cfg, it.title, m))
                }
            }
            CalState.eta(postSec)
            latencyProbe("Время обмена после паузы (после замера)", false)
            if (stand && ph != null && aborted == null) {
                val post = standProbe(ph, "после замера")
                // Задержка в расчёте — меньшая из двух проб: большая бывает от временного затора в сети
                for ((y, d) in post) {
                    standMeta["stand_delay_post_$y"] = String.format(java.util.Locale.US, "%.4g", d)
                    val pre = standPre[y]
                    if (pre != null) standMeta["stand_delay_pre_$y"] = String.format(java.util.Locale.US, "%.4g", pre)
                    standDelay[y] = if (pre == null) d else minOf(pre, d)
                    if (pre != null && maxOf(pre, d) > 1.5 * minOf(pre, d))
                        line("ВНИМАНИЕ: проба стенда до и после замера для Y$y различается: %.1f и %.1f мс — в расчёт идёт меньшая".format(pre * 1e3, d * 1e3))
                }
            }
        } catch (e: Abort) {
            aborted = e.message; label("Замер остановлен: ${e.message}")
        } catch (e: Throwable) {
            // Любая ошибка (в том числе Error, как NoSuchMethodError) — замер останавливается, данные сохраняются
            aborted = e.message ?: e.javaClass.simpleName
        } finally {
            st.stopAll = true; st.active = false; worker.join(5000)
            // Стенд: участникам — конец замера (они сводят свои отчёты и присылают архивы)
            CalState.etaSink = null
            if (stand) try { ph?.send('U', ByteArray(0)) } catch (_: Exception) {}
        }
        line("\nДлительность: %.1f мин".format((SystemClock.elapsedRealtime() - t0) / 60000.0))
        if (aborted == null) label("Замер окончен, телефон считает результат")
        // Энергия одного выполнения — сводка замера (сравнение с теорией — режим «Сравнение теории и эксперимента»)
        val eM = calRes.calib?.eM
        if (done.any { it.m.mean != null }) {
            line("\nЭнергия одного выполнения у узла (замер) и всего протокола E_Σ = E_Z + n·E_Y:")
            line("протокол                       n   узел  E, мДж               в умножениях поля" + if (offline) "" else "  сообщ./с")
            for (d in done) line("%-28s %3d  %-4s  %s  %s  %s".format(ProtoRun.kindNames[d.cfg.kind], d.cfg.n, if (d.cfg.node == 0) "Z" else "Y₁",
                d.m.mean?.let { "%9.3f ± %4.1f %%".format(it * 1e3, 100 * (d.m.rse ?: 0.0)) } ?: "        —        ",
                if (d.m.mean != null && eM != null) "%12.0f".format(d.m.mean!! / eM) else "           —",
                if (offline) "" else d.m.msgRate?.let { "%6.1f".format(it) } ?: "     —"))
            // Весь протокол: Z и Y₁ одной настройки (протокол, n)
            for ((key, pair) in done.groupBy { it.cfg.kind to it.cfg.n }) {
                val z = pair.firstOrNull { it.cfg.node == 0 }?.m; val y = pair.firstOrNull { it.cfg.node == 1 }?.m
                val ez = z?.mean ?: continue; val ey = y?.mean ?: continue
                val n = key.second; val sum = ez + n * ey
                val err = Math.sqrt(Math.pow(ez * (z.rse ?: 0.0), 2.0) + Math.pow(n * ey * (y.rse ?: 0.0), 2.0)) / sum
                line("%-28s %3d  %-4s  %9.3f ± %4.1f %%  %s".format(ProtoRun.kindNames[key.first], n, "Σ", sum * 1e3, 100 * err,
                    if (eM != null) "%12.0f".format(sum / eM) else "           —"))
            }
        }
        synchronized(keyProblems) {
            if (keyProblems.isEmpty()) line(if (offline) "Ключи узла совпали с записью во всех сериях." else if (stand) "Ключи всех телефонов стенда совпали во всех сериях."
                else "Ключи телефона и виртуальных узлов совпали во всех сериях.")
            else { line("ВНИМАНИЕ: расхождение ключей:"); keyProblems.take(10).forEach { line("  $it") } }
        }
        if (aborted != null) line("\nЗАМЕР ОСТАНОВЛЕН: $aborted")

        val csv = StringBuilder().append(BatteryProbe.CSV_HEADER).append('\n')
        for (s in samples) csv.append(BatteryProbe.csv(s)).append('\n')
        val bcsv = StringBuilder("cfg,kind,t0_ms,t1_ms,runs,bytes_tx,bytes_rx,msgs,busy_ms,period_ms,wait_us,waits,peer_busy_us,peer_react_us,peer_reacts,gaps\n")
        val periods = groups.flatten().let { all -> (1..all.size).associateWith { 0L } }
        for ((cfg, b) in blocks) bcsv.append("$cfg,${b.kind},${b.t0},${b.t1},${b.ops},${b.bytesTx},${b.bytesRx},${b.msgs},${b.busyMs},${periods[cfg] ?: 0}," +
            "${b.waitUs},${b.waits},${b.peerBusyUs},${b.peerReactUs},${b.peerReacts},${b.gaps.joinToString(";")}\n")
        val md = ru.spbpu.fanet.core.meter.MdReport.doc(sb.toString(), ru.spbpu.fanet.core.meter.MdReport.proto(done.map {
            ru.spbpu.fanet.core.meter.MdReport.ProtoLine(ProtoRun.kindNames[it.cfg.kind] ?: it.cfg.kind.name, it.cfg.n, if (it.cfg.node == 0) "Z" else "Y₁", it.m) },
            eM, !offline, synchronized(keyProblems) { keyProblems.isEmpty() }), if (aborted == null) null else false, aborted?.let { "замер остановлен — $it" })
        val files = Reports.save(svc, if (offline) "comp" else "proto", sb.toString(),
            mapOf("csv" to csv.toString(), "blocks.csv" to bcsv.toString(), "counts.csv" to countsCsv.toString()), md)
        // Файл эксперимента — того же формата, что теоретический расчёт; вход сравнения
        val expFiles = try {
            val cal = calRes.calib
            if (cal == null || done.none { it.m.mean != null }) emptyList() else {
                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
                val p = try { ru.spbpu.fanet.core.theory.Params.from(cal, "${DevName.full}", stamp, emptyList()) } catch (_: Exception) { null }
                val rf = ru.spbpu.fanet.core.theory.Experiment.file(done.map {
                    ru.spbpu.fanet.core.theory.Experiment.Item(it.cfg.kind, if (it.cfg.node == 0) "Z" else "Y1", it.cfg.n, 0L, !offline, it.m) },
                    p, cal.eM, linkedMapOf("device" to "${DevName.full}", "date" to stamp, "preset" to preset.title,
                        "e_M" to String.format(java.util.Locale.US, "%.6g", cal.eM), "report" to files.first().name) +
                        synchronized(rttUp) { rttUp.entries.associate { (g, v) -> "rtt_up_$g" to String.format(java.util.Locale.US, "%.4g", v.sorted()[v.size / 2]) } +
                            rttDown.entries.associate { (g, v) -> "rtt_down_$g" to String.format(java.util.Locale.US, "%.4g", v.sorted()[v.size / 2]) } } +
                        standDelay.entries.associate { (y, d) -> "stand_delay_$y" to String.format(java.util.Locale.US, "%.4g", d) } + standMeta)
                Reports.save(svc, "exp", rf.write(), emptyMap()).also {
                    line("\nФайл эксперимента: ${it.first().name} — для кнопки «Сравнение теории и эксперимента»") }
            }
        } catch (e: Throwable) { line("Файл эксперимента не создан: $e"); emptyList() }
        val allFiles = files + expFiles
        CalState.files = allFiles
        if (ph != null) {
            svc.exchangeWithProtoPeer(ph, allFiles)
            CalState.add("\nГотово. Архив отправлен на ноутбук; его можно отправить и в мессенджер.")
        } else CalState.add("\nГотово. Нажмите «Отправить все отчёты (zip)».")
    }

    /** Общие флаги основного и рабочего потоков. */
    private class Shared {
        @Volatile var active = false
        @Volatile var busy = false
        @Volatile var stopAll = false
        @Volatile var countReq = false
        @Volatile var countDone: Map<String, Double>? = null
        @Volatile var proto: KeyProtocol? = null
        @Volatile var prep: Offline.Prepared? = null
        @Volatile var cfgId = 0
        @Volatile var workerError: String? = null
        @Volatile var blockNo = 0
        @Volatile var lastKeysOk = true
        @Volatile var self = 0
        val peerReactNs = AtomicLong(); val peerReacts = AtomicLong(); val peerBusyNs = AtomicLong()
    }
}
