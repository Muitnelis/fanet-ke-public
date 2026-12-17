package ru.spbpu.fanet.core.netcal

import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Программа ноутбука: одна на все телефоны. Ноутбук слушает порт, телефоны подключаются сами (на телефоне —
 * IP ноутбука) и первым кадром Q сообщают, зачем пришли:
 *
 *   «C cal=cpu|radio|fast …» — калибровка (процессор, радиомодуль или оба): дальше — PeerSession;
 *   «S …»  — телефон готов к стенду: ждёт, пока на ноутбуке соберут группу (Y) и выберут вступающий телефон (Z);
 *            пока ждёт, раз в 4 с присылает кадр k; роли (J) и замер — StandHub;
 *   «P»    — проверка связи с экрана телефона: ответ — версия программы.
 *
 * Поля после режима: bat=N (заряд сейчас, %), calbat=N (заряд на последней калибровке процессора), cal=…; остальное —
 * модель телефона. Телефон — одна запись (по модели): итоги калибровок процессора и радиомодуля (из архивов в папке
 * reports — и прежних, при запуске), текущее действие и этап, журнал всех его действий. Окно (веб-страница или консоль)
 * только показывает состояние и запускает стенд (startStand).
 */
class Hub(val dir: File = File("reports")) {
    class Res(val text: String, val ok: Boolean, val time: String)

    class Device(val key: String, var name: String) {
        var cpu: Res? = null; var radio: Res? = null
        /** Текущее действие: cpu, radio (калибровка), stand; null — нет. */
        var busy: String? = null
        var stage = ""; var stageSince = System.nanoTime()
        /** Когда, по оценке телефона, кончится калибровка (System.nanoTime); null — оценки нет. */
        @Volatile var etaEnd: Long? = null
        var bat: Int? = null; var calBat: Int? = null
        /** Подключён и ждёт стенда. */
        @Volatile var ready: Ready? = null
        var role = ""
        /** Номер на время подключения: виден на телефоне и в окне; после отключения освобождается. */
        var id: Int? = null
        val log = ArrayList<String>()
    }

    class Ready(val sock: Socket, val out: DataOutputStream, val since: Long) {
        @Volatile var handover = false
        var reader: Thread? = null
    }

    /** Строка события для консоли: (имя телефона или пусто, текст). */
    var onEvent: (String, String) -> Unit = { _, _ -> }

    private val devices = LinkedHashMap<String, Device>()
    val general = ArrayList<String>()
    @Volatile var standRunning = false; private set
    /** Когда, по оценке телефона Z, кончится стенд (System.nanoTime); null — оценки нет. */
    @Volatile var standEtaEnd: Long? = null
    /** Отчёт сравнения последнего стенда (для окна). */
    @Volatile var lastCompare = ""; private set
    private val tf = java.text.SimpleDateFormat("HH:mm:ss")

    /**
     * IP ноутбука — из запаса, обновляется в фоне раз в 5 с. Перебор сетевых адаптеров Windows бывает медленным и
     * с ошибкой, а окно спрашивает состояние каждую секунду — строка IP менялась на «программа закрыта».
     */
    @Volatile private var ipCache: List<String> = emptyList()
    @Volatile private var ipThread: Thread? = null
    fun ips(): List<String> {
        if (ipThread == null) synchronized(this) {
            if (ipThread == null) {
                ipCache = StandHub.localIps()
                ipThread = Thread({ while (true) { try { Thread.sleep(5000); ipCache = StandHub.localIps() } catch (_: InterruptedException) { break } catch (_: Throwable) {} } }, "ips")
                    .apply { isDaemon = true; start() }
            }
        }
        return ipCache
    }

    fun devicesCopy(): List<Device> = synchronized(this) { devices.values.toList() }

    private fun dev(name: String): Device = synchronized(this) { devices.getOrPut(norm(name)) { Device(norm(name), name) } }

    /** Событие общего журнала. */
    fun info(s: String) {
        synchronized(this) { for (l in s.lines()) general.add("${tf.format(java.util.Date())}  $l"); while (general.size > 5000) general.removeAt(0) }
        onEvent("", s)
    }

    /** Строка журнала телефона. */
    fun log(d: Device, s: String) {
        synchronized(this) { for (l in s.lines()) d.log.add("${tf.format(java.util.Date())}  $l"); while (d.log.size > 20000) d.log.removeAt(0) }
        onEvent(d.name, s)
    }

    /**
     * Номер подключившемуся телефону — наименьший свободный среди подключённых: к новому стенду телефоны
     * подключаются заново и получают номера 1, 2, 3… в порядке подключения.
     */
    private fun assignId(d: Device): Int = synchronized(this) {
        d.id?.let { return it }
        val used = devices.values.mapNotNull { it.id }.toSet()
        var id = 1
        while (id in used) id++
        d.id = id; id
    }

    private fun hello(h: Hello, id: Int) { NetCal.writeFrame(h.out, 'H', (NetCal.HELLO + " id=$id").toByteArray()); h.out.flush() }

    private fun stage(d: Device, s: String, sec: Double = 0.0) = synchronized(this) {
        if (d.stage != s) { d.stage = s; d.stageSince = System.nanoTime() - (maxOf(sec, 0.0) * 1e9).toLong() }
    }

    /** Строка телефона «Процессор: годная · …» / «Радиомодуль: НЕ годная — …» — итог в таблицу сразу. */
    private fun earlyVerdict(d: Device, s: String) {
        for (l in s.lines()) {
            val t = l.trim()
            val key = when { t.startsWith("Процессор: ") -> "cpu"; t.startsWith("Радиомодуль: ") -> "radio"; else -> continue }
            val v = t.substringAfter(": ").substringBefore(" · ").trim()
            if (!Regex("^(годная|неточная|НЕ годная|не годная|калибровка)").containsMatchIn(v)) continue
            val res = Res(v, v.startsWith("годная"), java.text.SimpleDateFormat("dd.MM HH:mm").format(java.util.Date()))
            synchronized(this) { if (key == "cpu") d.cpu = res else d.radio = res }
        }
    }

    /** Итоги прежних калибровок — из архивов в папке reports (по времени изменения: последний — главный). */
    fun loadReports() {
        val zips = dir.listFiles { f -> f.name.endsWith(".zip") }?.sortedBy { it.lastModified() } ?: return
        for (z in zips) applyZip(z, null)
        // Папка phone_params — из всех архивов (по времени; более новый отчёт телефона не затирается старым)
        val pp = PhoneParams.dirFor(dir); for (z in zips) PhoneParams.learnZip(pp, z)
        val n = synchronized(this) { devices.size }
        if (n > 0) info("Из папки reports прочитаны калибровки телефонов: $n")
    }

    /** Итоги калибровок из архива; d0 — телефон, от которого архив (null — по имени в отчётах). */
    private fun applyZip(zip: File, d0: Device?) {
        val v = verdicts(zip) ?: return
        val d = d0 ?: v.name?.let { dev(it) } ?: return
        synchronized(this) {
            v.cpu?.let { d.cpu = it }; v.radio?.let { d.radio = it }
            v.calBat?.let { d.calBat = it }
        }
    }

    /** Слушает порт до закрытия программы; false — порт занят. */
    fun run(): Boolean {
        val server = java.net.ServerSocket()
        try { server.reuseAddress = true; server.bind(InetSocketAddress(NetCal.PORT)) }
        catch (e: Exception) { info("Порт ${NetCal.PORT} занят (${e.message}) — программа уже запущена?"); return false }
        dir.mkdirs()
        // Пакеты «поддержания бодрствования» телефонов (UDP, 47002) — принять и выбросить, чтобы ноутбук не отвечал
        // «порт недоступен» лишними кадрами
        Thread({ try { java.net.DatagramSocket(47002).use { u -> val b = ByteArray(64); val p = java.net.DatagramPacket(b, b.size)
            while (true) u.receive(p) } } catch (_: Exception) {} }, "keepawake-sink").apply { isDaemon = true; start() }
        val ips = ips()
        info("FANET KE ${ru.spbpu.fanet.core.Version.NAME}: ждём телефоны. IP ноутбука: " + (if (ips.isEmpty()) "не определён (ipconfig)" else ips.joinToString(" или ")))
        info("Архивы отчётов, журналы и сравнения — в папке ${dir.absolutePath}")
        StandHub.dir = dir
        while (true) {
            val s = try { server.accept() } catch (e: Exception) { info("Ошибка приёма подключения: ${e.message}"); continue }
            Thread({ greet(s) }, "hub-greet").apply { isDaemon = true; start() }
        }
    }

    private class Hello(val sock: Socket, val out: DataOutputStream, val role: String, val model: String,
                        val bat: Int?, val calBat: Int?, val cal: String?)

    private fun greet(s: Socket) {
        try {
            s.soTimeout = 10_000; s.tcpNoDelay = true
            val inp = DataInputStream(s.getInputStream())
            val buf = ByteArray(4096)
            val (t, len) = NetCal.readFrame(inp, buf)
            val out = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 1 shl 17))
            if (t != 'Q') { s.close(); return }
            val words = String(buf, 0, len, Charsets.UTF_8).trim().split(Regex("\\s+"))
            val role = words.firstOrNull() ?: ""
            fun field(k: String) = words.firstOrNull { it.startsWith("$k=") }?.substringAfter('=')
            val model = words.drop(1).filter { !Regex("^[a-z]+=").containsMatchIn(it) }.joinToString(" ").ifEmpty { "телефон" }
            val h = Hello(s, out, role, model, field("bat")?.toIntOrNull(), field("calbat")?.toIntOrNull(), field("cal"))
            when (role) {
                "P" -> { NetCal.writeFrame(out, 'K', "FANET KE ${ru.spbpu.fanet.core.Version.NAME}".toByteArray(Charsets.UTF_8)); out.flush(); s.close() }
                "C" -> calibration(h)
                "S" -> standReady(h)
                // Второй канал телефона во время калибровки радиомодуля — партнёр по протоколу (σ_прот)
                "A" -> protoAux(h)
                else -> reject(h, "режим «$role» не поддерживается — обновите приложение на телефоне")
            }
        } catch (e: Exception) { info("Подключение не удалось: ${e.message}"); try { s.close() } catch (_: Exception) {} }
    }

    /**
     * канал протокола для калибровки радиомодуля: ноутбук — виртуальный партнёр (ProtoHost), телефон выполняет
     * протокол через настоящий сетевой путь (ProtoPhone: сборка, потоки, сокет, драйвер, радио) — цена сообщения протокола
     * одним замером. Без записи в таблицу телефонов: основной канал калибровки — отдельно.
     */
    private fun protoAux(h: Hello) {
        hello(h, 0)
        h.sock.soTimeout = 0
        val host = ru.spbpu.fanet.core.protorun.ProtoHost(h.out) { }
        val inp = DataInputStream(java.io.BufferedInputStream(h.sock.getInputStream(), 1 shl 16))
        val buf = ByteArray(1 shl 20)
        try {
            loop@ while (true) {
                val (t, len) = NetCal.readFrame(inp, buf)
                when (t) {
                    'C' -> host.configure(String(buf, 0, len, Charsets.UTF_8))
                    'R' -> host.onMessage(ru.spbpu.fanet.core.protorun.ProtoRun.decodeR(buf, len))
                    'O' -> host.open(buf, len)
                    'W' -> { val bb = java.nio.ByteBuffer.wrap(buf, 0, len); host.end(bb.int, bb.int) }
                    'Q' -> break@loop
                }
            }
        } catch (_: Exception) {
        } finally { host.stop(); try { h.sock.close() } catch (_: Exception) {} }
    }

    private fun reject(h: Hello, why: String) {
        try { NetCal.writeFrame(h.out, 'L', why.toByteArray(Charsets.UTF_8)); h.out.flush(); h.sock.close() } catch (_: Exception) {}
        info("Отклонён ${h.model} (${h.sock.inetAddress.hostAddress}): $why")
    }

    private fun time() = java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(java.util.Date())

    /** Калибровка одного телефона — в своём потоке, журнал — в его записи и в файле. */
    private fun calibration(h: Hello) {
        val d = dev(h.model)
        val kind = when (h.cal) { "cpu" -> "cpu"; "radio" -> "radio"; else -> "both" }
        synchronized(this) {
            if (d.busy != null) { reject(h, "этот телефон уже занят"); return }
            d.busy = if (kind == "radio") "radio" else "cpu"
            d.bat = h.bat ?: d.bat
            d.ready = null
        }
        stage(d, "подключение")
        val id = assignId(d)
        val what = mapOf("cpu" to "процессор", "radio" to "радиомодуль", "both" to "процессор и радиомодуль")[kind]
        info("№$id ${h.model}: калибровка ($what), заряд ${h.bat ?: "?"} %")
        log(d, "── Подключился как №$id (${h.sock.inetAddress.hostAddress}): калибровка — $what, заряд ${h.bat ?: "?"} %")
        hello(h, id)
        val logFile = File(dir, "fanet-peer_" + NetCal.safeName(h.model.replace(' ', '_')) + "_" + time() + ".log")
        val w = try { java.io.PrintWriter(java.io.OutputStreamWriter(java.io.FileOutputStream(logFile), Charsets.UTF_8)) } catch (_: Exception) { null }
        val saved = ArrayList<File>()
        try {
            PeerSession(h.sock, h.out, if (w != null) logFile else null, dir, object : PeerSession.Sink {
                override fun log(s: String) {
                    log(d, s)
                    // Итог процессора и радиомодуля — сразу, по строке телефона (в «оба» процессор не ждёт радиомодуля)
                    earlyVerdict(d, s)
                    if (kind == "both" && s.startsWith("Часть 2")) synchronized(this@Hub) { d.busy = "radio" }
                    synchronized(this) { w?.println("[${tf.format(java.util.Date())}] $s"); w?.flush() }
                }
                override fun status(stage: String, sec: Double, rate: String) = stage(d, stage, sec)
                override fun eta(sec: Double) { d.etaEnd = System.nanoTime() + (sec * 1e9).toLong() }
                override fun zipSaved(f: File) {
                    saved.add(f)
                    applyZip(f, d)
                    // κ операций — в постоянную папку phone_params
                    if (PhoneParams.learnZip(PhoneParams.dirFor(dir), f) > 0) info("${h.model}: параметры операций сохранены в ${PhoneParams.DIR}")
                    val parts = listOfNotNull(d.cpu?.let { "процессор — ${it.text}" }.takeIf { kind != "radio" },
                        d.radio?.let { "радиомодуль — ${it.text}" }.takeIf { kind != "cpu" })
                    if (parts.isNotEmpty()) info("${h.model}: " + parts.joinToString(" · "))
                }
            }).run()
        } finally {
            w?.close()
            if (w != null) NetPeer.putLogIntoZips(logFile, saved) { log(d, it) }
            synchronized(this) { d.busy = null; d.stage = ""; d.id = null; d.etaEnd = null }
            log(d, "── Отключился")
        }
    }

    /** Телефон готов к стенду: держим соединение (кадры k раз в 4 с), пока стенд не начнут или телефон не уйдёт. */
    private fun standReady(h: Hello) {
        val d = dev(h.model)
        synchronized(this) {
            if (d.busy != null) { reject(h, "этот телефон уже занят"); return }
            d.ready?.let { try { it.sock.close() } catch (_: Exception) {} }
        }
        val id = assignId(d)
        hello(h, id)
        val r = Ready(h.sock, h.out, System.currentTimeMillis())
        synchronized(this) { d.ready = r; d.bat = h.bat ?: d.bat; h.calBat?.let { d.calBat = it } }
        info("№$id ${h.model}: готов к стенду, заряд ${h.bat ?: "?"} %")
        log(d, "── Готов к стенду как №$id (${h.sock.inetAddress.hostAddress}), заряд ${h.bat ?: "?"} %")
        val cal = d.calBat
        if (h.bat != null && cal != null && Math.abs(h.bat - cal) > 15)
            info("ВНИМАНИЕ: ${h.model} — заряд ${h.bat} %, на калибровке был $cal %. Показания тока зависят от заряда: " +
                "калибровку и стенд лучше проводить при близком заряде (разница до 15 %).")
        r.reader = Thread {
            // Кадры k без буфера (байт в байт): после передачи стенду поток читает StandHub
            val inp = DataInputStream(h.sock.getInputStream())
            val buf = ByteArray(4096)
            try {
                h.sock.soTimeout = 15_000
                while (!r.handover) NetCal.readFrame(inp, buf)
            } catch (e: Exception) {
                if (!r.handover) {
                    synchronized(this) { if (d.ready === r) { d.ready = null; d.id = null } }
                    log(d, "── Отключился, не дождавшись стенда (${e.message ?: "связь прервана"})")
                    info("${h.model}: больше не на связи")
                    try { h.sock.close() } catch (_: Exception) {}
                }
            }
        }.apply { isDaemon = true; start() }
    }

    /** Начать стенд: z — вступающий в группу телефон, ys — группа (у них ключи уже распределены). null — начат, иначе — почему нет. */
    fun startStand(z: String, ys: List<String>, quiet: String? = null): String? {
        val all = listOf(z) + ys
        val ds = synchronized(this) {
            if (standRunning) return "стенд уже идёт"
            if (ys.isEmpty()) return "в группе нет телефонов"
            if (all.toSet().size != all.size) return "телефон выбран дважды"
            val ds = all.map { devices[it] ?: return "телефон не найден" }
            val off = ds.filter { it.ready == null }
            if (off.isNotEmpty()) return "не на связи: " + off.joinToString { it.name } + " — нажмите на нём «Стенд»"
            standRunning = true
            for ((i, d) in ds.withIndex()) { d.busy = "stand"; d.role = if (i == 0) "Z" else "Y$i" }
            ds
        }
        lastCompare = ""
        // Тихий телефон, выбранный вручную (индекс узла: 0 — Z, i — Yi); null — выбор по ошибке замера
        StandCompare.forcedQuiet = quiet?.let { q -> all.indexOf(q).takeIf { it >= 0 } }
        StandHub.quietIdx = StandCompare.forcedQuiet
        Thread({ runStand(ds) }, "hub-stand").apply { isDaemon = true; start() }
        return null
    }

    private fun runStand(ds: List<Device>) {
        try {
            val rs = ds.map { it.ready ?: throw IllegalStateException("${it.name} отключился") }
            for (r in rs) r.handover = true
            for (r in rs) r.reader?.join(6000)            // Поток k выходит после очередного кадра (≤ 4 с)
            for (r in rs) r.sock.soTimeout = 0
            synchronized(this) { for (d in ds) d.ready = null }
            info("Стенд из ${ds.size} телефонов: Z — №${ds[0].id} ${ds[0].name}; группа — " + ds.drop(1).joinToString { "${it.role} №${it.id} ${it.name}" })
            for (d in ds) { log(d, "── Стенд: узел ${d.role}"); stage(d, "стенд") }
            StandHub.say = { who, s ->
                val idx = if (who == "Z") 0 else who.removePrefix("Y").toIntOrNull()
                if (idx != null && idx < ds.size) log(ds[idx], s) else info(s)
            }
            StandHub.stage = { idx, s ->
                // Оценка оставшегося времени от телефона Z — «~~eta N» (StandHub отрезает первую «~»)
                if (s.startsWith("~eta ")) s.removePrefix("~eta ").trim().toDoubleOrNull()?.let { standEtaEnd = System.nanoTime() + (it * 1e9).toLong() }
                else if (idx < ds.size) stage(ds[idx], s.ifEmpty { "стенд" }) }
            val cmp = StringBuilder()
            StandHub.text = { cmp.append(it).append('\n'); info(it) }
            StandHub.runGroup(rs[0].sock to ds[0].name, rs.drop(1).zip(ds.drop(1)).map { (r, d) -> r.sock to d.name })
            lastCompare = cmp.toString()
        } catch (e: Exception) { info("Стенд прерван: ${e.message}") }
        finally {
            synchronized(this) { for (d in ds) { d.busy = null; d.stage = ""; d.role = ""; d.id = null }; standRunning = false; standEtaEnd = null }
            info("Стенд окончен. Телефоны сами подключатся снова через несколько секунд — можно собирать следующий стенд.")
        }
    }

    /** Остановить идущий стенд (кнопка на ноутбуке). null — остановлен, иначе — почему нет. */
    fun stopStand(): String? { if (!synchronized(this) { standRunning }) return "стенд не идёт"
        return if (StandHub.stop()) null else "стенд ещё не начался — подождите несколько секунд" }

    /** Есть ли работа (калибровка, стенд или телефоны на связи). */
    fun active(): Boolean = synchronized(this) { standRunning || devices.values.any { it.busy != null || it.ready != null } }

    class Verdicts(val name: String?, val cpu: Res?, val radio: Res?, val calBat: Int?)

    companion object {
        /** Ключ телефона: модель без регистра, «_» и лишних пробелов. */
        fun norm(s: String) = s.replace('_', ' ').trim().replace(Regex("\\s+"), " ").lowercase()

        /** Итоги последних калибровок процессора и радиомодуля в архиве. */
        fun verdicts(zip: File): Verdicts? = try {
            val texts = HashMap<String, String>()
            java.util.zip.ZipFile(zip).use { zf -> for (e in zf.entries()) {
                val n = e.name.substringAfterLast('/')
                if ((n.startsWith("cpu_") || n.startsWith("radio_")) && n.endsWith(".md")) texts[n] = zf.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) }
            } }
            var name: String? = null; var calBat: Int? = null
            fun res(pre: String, key: String): Res? {
                val e = texts.filterKeys { it.startsWith(pre) }.toSortedMap().entries.lastOrNull() ?: return null
                name = name ?: Regex("""(?m)^# .+? — (.+?), версия""").find(e.value)?.groupValues?.get(1)
                if (pre == "cpu_") calBat = chargeIn(e.value)
                val l = e.value.lines().lastOrNull { it.startsWith(key) && !it.startsWith(key + "цикл") && !it.startsWith(key + "круг") && !it.startsWith(key + "обмен") } ?: return null
                val v = l.removePrefix(key).substringBefore(" · ").trim()
                val m = Regex("""(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})""").find(e.key)
                val stamp = m?.destructured?.let { (_, mo, dd, hh, mi) -> "$dd.$mo $hh:$mi" } ?: ""
                return Res(v, v.startsWith("годная"), stamp)
            }
            val cpu = res("cpu_", "Процессор: "); val radio = res("radio_", "Радиомодуль: ")
            if (cpu == null && radio == null) null else Verdicts(name, cpu, radio, calBat)
        } catch (_: Exception) { null }

        fun chargeIn(text: String): Int? = Regex("""Заряд:? (\d+) %""").find(text)?.groupValues?.get(1)?.toIntOrNull()
    }
}

/** Консоль (java -jar fanet-peer.jar console, или если окно не открылось): события строками, стенд — номерами. */
object ConsoleHub {
    fun run(hub: Hub) {
        val tf = java.text.SimpleDateFormat("HH:mm:ss")
        hub.onEvent = { who, s -> synchronized(this) { for (l in s.lines()) println(NetPeer.consoleFix("${tf.format(java.util.Date())}  ${if (who.isEmpty()) "" else "$who  "}${Console.compact(l)}")) } }
        println(NetPeer.consoleFix("Стенд: когда телефоны нажали «Стенд», Enter — список; затем номера: первый — вступающий (Z), остальные — группа, например  1 2 3"))
        Thread {
            while (true) {
                val l = readLine() ?: break
                val nums = l.trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
                val ds = hub.devicesCopy()
                if (nums.isEmpty()) { ds.forEachIndexed { i, d -> println(NetPeer.consoleFix("${i + 1}. ${d.name}" + (if (d.ready != null) " — готов к стенду" else ""))) }; continue }
                val keys = nums.mapNotNull { ds.getOrNull(it - 1)?.key }
                if (keys.size < 2) { println(NetPeer.consoleFix("Нужны номера: Z и хотя бы один Y")); continue }
                println(NetPeer.consoleFix(hub.startStand(keys[0], keys.drop(1)) ?: "Стенд начат"))
            }
        }.apply { isDaemon = true; start() }
        hub.loadReports()
        hub.run()
    }
}
