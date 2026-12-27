package ru.spbpu.fanet.core.netcal

import ru.spbpu.fanet.core.Counters
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.SetupCodec
import ru.spbpu.fanet.core.proto.TrustedCenter
import ru.spbpu.fanet.core.protorun.ProtoRun
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Стенд из телефонов: ноутбук — координатор, все узлы протокола — настоящие телефоны, виртуальных узлов нет.
 *
 *   java -jar fanet-peer.jar stand IP1 IP2 IP3      — первый телефон — узел Z (ведущий: на нём «Стенд: ведущий»),
 *                                                     остальные — узлы Y₁, Y₂, … (на них «Стенд: участник»); n = телефонов − 1
 *   java -jar fanet-peer.jar stand a.zip b.zip c.zip — сравнение по архивам отчётов телефонов (первый — узел Z)
 *
 * Ведущий телефон ведёт замер как обычно (настройки, блоки, простои); ноутбук раздаёт ключевой материал всем телефонам,
 * пересылает сообщения протокола между ними, передаёт участникам начало и конец каждой серии и отметки простоя;
 * в конце серии собирает от участников число выполнений и контрольные суммы ключей и передаёт ведущему для сверки.
 * Каждый телефон мерит свою энергию в тех же блоках и присылает архив своих отчётов; по ним ноутбук сводит энергию
 * всего протокола (StandCompare).
 */
object StandHub {
    private class Link(val idx: Int, val host: String, val sock: Socket) {
        val inp = DataInputStream(BufferedInputStream(sock.getInputStream(), 1 shl 17))
        val out = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 1 shl 17))
        @Volatile var zip: File? = null
        fun write(t: Char, data: ByteArray, len: Int = data.size) = synchronized(out) { NetCal.writeFrame(out, t, data, len); out.flush() }
        val role get() = if (idx == 0) "Z" else "Y$idx"
    }

    /**
     * тихий узел, выбранный вручную (1…k−1 — Y_i), — ведущему в роли «stand k q»: добавочные циклы стенда решаются
     * по точности замера тихого узла, а не ведущего. null, 0 — как раньше.
     */
    @Volatile var quietIdx: Int? = null
    private fun zRole(k: Int) = "stand $k" + (quietIdx?.takeIf { it in 1 until k }?.let { " $it" } ?: "")
    /** Открытая серия ведущего (номер, настройка, время начала) и время выполнения по сериям каждой настройки. */
    @Volatile private var openBlk: Triple<Int, Int, Long>? = null
    private val runMs = java.util.concurrent.ConcurrentHashMap<Int, ArrayList<Double>>()
    private fun roleOf(l: Link, k: Int): String = if (l.idx == 0) zRole(k) else "follower ${l.idx} $k"

    private var logFile: java.io.PrintWriter? = null
    /**
     * Окно программы ноутбука: say — строка-событие узла (who — Z, Y1, … или пусто), stage — текущий этап узла
     * (кадр L с «~»; пусто — этапа нет), text — сравнение стенда в конце; dir — папка архивов и журнала.
     * null — вывод в консоль, как раньше.
     */
    var say: ((who: String, s: String) -> Unit)? = null
    var stage: ((idx: Int, s: String) -> Unit)? = null
    var text: ((String) -> Unit)? = null
    var dir: File = File(".")
    private fun print(s: String) { text?.invoke(s) ?: println(NetPeer.consoleFix(s)) }

    /** В файл — полная строка; в окно — «чч:мм:сс  узел  событие» коротко. who — узел (Z, Y1, …) или пусто. */
    @Synchronized private fun log(s: String, who: String = "") {
        val time = java.text.SimpleDateFormat("HH:mm:ss").format(java.util.Date())
        val line = "[$time] " + (if (who.isEmpty()) "" else "тел. $who: ") + s
        say?.invoke(who, s) ?: println(NetPeer.consoleFix("$time  " + (if (who.isEmpty()) "" else "%-3s ".format(who)) + Console.compact(s)))
        logFile?.let { it.println(line); it.flush() }
    }

    /**
     * Стенд из подключившихся телефонов: z — ведущий, ys — участники по порядку;
     * приветствие (H) уже отправлено. Роли (J) и замер — как в режиме «stand N».
     */
    /** Стенд, который идёт сейчас, и признак остановки кнопкой на ноутбуке. */
    @Volatile private var live: List<Link>? = null
    @Volatile var stopped = false; private set
    /** Остановить стенд — закрыть соединения стенда; телефоны сами подключатся снова. */
    fun stop(): Boolean { val ls = live ?: return false; stopped = true
        log("Стенд остановлен кнопкой на ноутбуке — соединения стенда закрыты; телефоны подключатся снова сами")
        for (l in ls) try { l.sock.close() } catch (_: Exception) {}
        return true }

    fun runGroup(z: Pair<Socket, String>, ys: List<Pair<Socket, String>>) {
        val name = File(dir.also { it.mkdirs() }, "fanet-stand_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(java.util.Date()) + ".log").path
        try { logFile = java.io.PrintWriter(java.io.OutputStreamWriter(java.io.FileOutputStream(name), Charsets.UTF_8)) } catch (_: Exception) {}
        val links = ArrayList<Link>()
        links.add(Link(0, z.second, z.first))
        for ((i, y) in ys.withIndex()) links.add(Link(i + 1, y.second, y.first))
        for (l in links) l.write('J', roleOf(l, links.size).toByteArray())
        measure(links, name)
    }

    fun main(args: List<String>) {
        if (args.isNotEmpty() && args.all { it.endsWith(".zip", true) || File(it).isDirectory }) {
            try { StandCompare.fromZips(args.map { File(it) }) { println(NetPeer.consoleFix(it)) } }
            catch (e: Exception) { println(NetPeer.consoleFix("Ошибка: ${e.message ?: e.javaClass.simpleName}")) }
            return
        }
        // «stand N» — ноутбук ждёт N телефонов, они подключаются сами (на телефоне — IP ноутбука)
        args.singleOrNull()?.toIntOrNull()?.let { n ->
            if (n !in 2..32) { println("Число телефонов стенда — от 2 до 32"); return }
            listen(n); return
        }
        if (args.size < 2) { println("Запуск стенда: java -jar fanet-peer.jar stand N (N — число телефонов; телефоны подключаются к ноутбуку сами)"); return }
        run(args)
    }

    /** IPv4-адреса ноутбука в локальных сетях — показываются, чтобы ввести на телефонах. */
    fun localIps(): List<String> = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<java.net.Inet4Address>().filter { it.isSiteLocalAddress }.map { it.hostAddress }
    } catch (_: Exception) { emptyList() }

    /**
     * Стенд с подключением телефонов к ноутбуку: ноутбук слушает порт, каждый телефон после подключения
     * сообщает роль (кадр Q: «Z модель» или «Y модель»). Участники нумеруются по порядку подключения. Когда подключены
     * ведущий и N − 1 участников — всем роли (J) и замер, как в прежнем режиме.
     */
    private fun listen(n: Int) {
        val name = "fanet-stand_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(java.util.Date()) + ".log"
        try { logFile = java.io.PrintWriter(java.io.OutputStreamWriter(java.io.FileOutputStream(name), Charsets.UTF_8)) } catch (_: Exception) {}
        val server = java.net.ServerSocket()
        try { server.reuseAddress = true; server.bind(InetSocketAddress(NetCal.PORT)) }
        catch (e: Exception) { log("Порт ${NetCal.PORT} занят (${e.message}) — закройте другие окна fanet-peer и повторите."); logFile?.close(); return }
        val ips = localIps()
        log("Стенд: ждём телефонов $n (ведущий и ${n - 1} участн.), n = ${n - 1}. Журнал: $name")
        log("IP ноутбука для телефонов: " + (if (ips.isEmpty()) "не определён (ipconfig)" else ips.joinToString(" или ")))
        log("Если Windows спросит разрешение для Java — разрешите доступ в частных сетях.")
        var z: Pair<Socket, String>? = null
        val ys = ArrayList<Pair<Socket, String>>()
        val buf = ByteArray(4096)
        try {
            while (z == null || ys.size < n - 1) {
                val s = server.accept()
                try {
                    s.soTimeout = 10_000; s.tcpNoDelay = true
                    val inp = DataInputStream(s.getInputStream())
                    val (t, len) = NetCal.readFrame(inp, buf)
                    val q = String(buf, 0, len, Charsets.UTF_8).trim()
                    if (t != 'Q') { s.close(); continue }
                    val role = q.substringBefore(' '); val model = q.substringAfter(' ', "телефон")
                    val ip = s.inetAddress.hostAddress
                    val out = DataOutputStream(s.getOutputStream())
                    when {
                        role == "Z" && z == null -> { z = s to model; log("подключился ведущий: $model ($ip)", "Z") }
                        role == "Y" && ys.size < n - 1 -> { ys.add(s to model); log("подключился участник: $model ($ip)", "Y${ys.size}") }
                        else -> {
                            NetCal.writeFrame(out, 'L', (if (role == "Z") "ведущий уже подключён" else "участников уже ${n - 1}").toByteArray()); out.flush()
                            log("отклонён $model ($ip): " + (if (role == "Z") "ведущий уже есть" else "участников уже ${n - 1}")); s.close(); continue
                        }
                    }
                    s.soTimeout = 0
                    NetCal.writeFrame(out, 'H', NetCal.HELLO.toByteArray()); out.flush()
                    val left = (if (z == null) 1 else 0) + (n - 1 - ys.size)
                    if (left > 0) log("ждём ещё: $left" + (if (z == null) " (в том числе ведущего)" else ""))
                } catch (e: Exception) { log("подключение не удалось: ${e.message}"); try { s.close() } catch (_: Exception) {} }
            }
        } finally { try { server.close() } catch (_: Exception) {} }
        val zz = z!!
        val links = ArrayList<Link>()
        links.add(Link(0, zz.second, zz.first))
        for ((i, y) in ys.withIndex()) links.add(Link(i + 1, y.second, y.first))
        for (l in links) l.write('J', roleOf(l, links.size).toByteArray())
        measure(links, name)
    }

    private fun run(hosts: List<String>) {
        val name = "fanet-stand_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(java.util.Date()) + ".log"
        try { logFile = java.io.PrintWriter(java.io.OutputStreamWriter(java.io.FileOutputStream(name), Charsets.UTF_8)) } catch (_: Exception) {}
        log("Стенд: телефонов ${hosts.size}, n = ${hosts.size - 1}. Журнал: $name")
        val links = ArrayList<Link>()
        for ((i, h) in hosts.withIndex()) {
            log("подключение: $h" + (if (i == 0) " (ведущий)" else ""), if (i == 0) "Z" else "Y$i")
            val s = Socket()
            // «IP» или «IP:порт» (порт — для проверки на одном компьютере)
            val hp = h.split(':'); val port = hp.getOrNull(1)?.toIntOrNull() ?: NetCal.PORT
            try { s.connect(InetSocketAddress(hp[0], port), 15_000) } catch (e: Exception) {
                log("Не удалось подключиться к $h: ${e.message}. На телефоне должен быть запущен режим стенда и показано «Ожидание ноутбука».")
                links.forEach { try { it.sock.close() } catch (_: Exception) {} }; logFile?.close(); return
            }
            s.tcpNoDelay = true
            val l = Link(i, h, s)
            l.write('H', NetCal.HELLO.toByteArray())
            l.write('J', (if (i == 0) "stand ${hosts.size}" else "follower $i ${hosts.size}").toByteArray())
            links.add(l)
        }
        measure(links, name)
    }

    private fun measure(links: List<Link>, name: String) {
        log("Все телефоны подключены. Замер ведёт узел Z; телефоны не трогать.")
        runMs.clear(); openBlk = null
        val answers = LinkedBlockingQueue<Pair<Int, String>>()
        stopped = false; live = links
        val threads = links.map { l -> Thread({ serve(l, links, answers, name) }, "stand-${l.idx}").apply { start() } }
        threads.forEach { it.join() }
        live = null
        if (stopped) { log("Стенд остановлен: архивы и сравнение не собираются."); logFile?.close(); logFile = null; return }
        log("Замер окончен: все телефоны завершили работу.")
        logFile?.close(); logFile = null
        val zips = links.map { it.zip }
        NetPeer.putLogIntoZips(File(name), zips.filterNotNull()) { print(it) }
        if (zips.all { it != null }) {
            try {
                val text = StandCompare.fromZips(zips.map { it!! }) { print(it) }
                if (text == null) print("Сравнение стенда не выполнено.")
            } catch (e: Exception) { print("Сравнение стенда не выполнено: ${e.message}") }
        } else print("Архивы получены не от всех телефонов — сравнение стенда: java -jar fanet-peer.jar stand <архивы>")
    }

    private fun serve(l: Link, links: List<Link>, answers: LinkedBlockingQueue<Pair<Int, String>>, logName: String) {
        val buf = ByteArray(1 shl 20)
        val tag = l.role
        val followers = links.drop(1)
        val answering = followers
        try {
            frames@ while (true) {
                val (t, len) = NetCal.readFrame(l.inp, buf)
                when (t) {
                    'L' -> { val text = String(buf, 0, len, Charsets.UTF_8)
                        if (!text.startsWith("~")) { if (!text.startsWith(" ")) stage?.invoke(l.idx, ""); log(text, tag) } else stage?.invoke(l.idx, text.substring(1)) }
                    'M' -> l.write('M', buf, len)
                    // Проба стенда — телефону-узлу (первые 4 байта — кому), ему — от кого
                    'V' -> { val to = ByteBuffer.wrap(buf, 0, 4).int; ByteBuffer.wrap(buf, 0, 4).putInt(l.idx); links.getOrNull(to)?.write('V', buf, len) }
                    'N' -> {
                        val gapNs = ByteBuffer.wrap(buf, 0, len).long * 1_000_000L
                        val t0 = System.nanoTime()
                        Thread {
                            while (System.nanoTime() - t0 < gapNs - 2_000_000) Thread.sleep(1)
                            while (System.nanoTime() - t0 < gapNs) Thread.yield()
                            l.write('N', ByteBuffer.allocate(8).putLong(System.nanoTime() - t0).array())
                        }.apply { isDaemon = true; start() }
                    }
                    'R' -> {
                        // Сообщение протокола: узел j — телефон j (Z — ведущий, Y_j — участник j)
                        val m = ProtoRun.decodeR(buf, len)
                        for (to in m.to) links.getOrNull(to)?.write('R', buf, len)
                    }
                    'C' -> {
                        // Настройка ведущего «номер вид n узел»: ключевой материал всем телефонам
                        val p = String(buf, 0, len, Charsets.UTF_8).trim().split(" ")
                        val id = p[0].toInt(); val kind = ProtocolKind.valueOf(p[1]); val n = p[2].toInt()
                        if (n != links.size - 1) log("ВНИМАНИЕ: настройка с n = $n, а телефонов ${links.size} (n = ${links.size - 1})")
                        val saved = Counters.enabled; Counters.enabled = false
                        val setups = try { TrustedCenter.generate(n) } finally { Counters.enabled = saved }
                        for (f in followers) if (f.idx <= n) {
                            val head = "$id ${kind.name} $n ${f.idx}".toByteArray(Charsets.UTF_8)
                            val body = SetupCodec.encode(setups[f.idx])
                            f.write('Y', ByteBuffer.allocate(4 + head.size + body.size).putInt(head.size).put(head).put(body).array())
                        }
                        l.write('P', SetupCodec.encode(setups[0]))
                    }
                    'O', 'I', 'U' -> { val d = buf.copyOf(len); followers.forEach { it.write(t, d) }
                        if (t == 'O') { answers.clear()
                            // Отметка о сбое сети — время выполнения серии против обычного для этой настройки
                            if (len >= 8) { val bb = ByteBuffer.wrap(buf, 0, len); val b = bb.int; val cfg = bb.int
                                val counting = len >= 12 && bb.int == 1
                                openBlk = if (counting) null else Triple(b, cfg, System.currentTimeMillis()) } } }
                    'W' -> {
                        // Конец серии: участникам — W; их ответы (выполнений, сумма ключей с Z) — ведущему одной строкой
                        val d = buf.copyOf(len); followers.forEach { it.write('W', d) }
                        openBlk?.let { (b, cfg, t0) -> if (len >= 8) {
                            val runs = ByteBuffer.wrap(buf, 0, len).let { it.int; it.int }
                            if (runs > 0) {
                                val ms = (System.currentTimeMillis() - t0).toDouble() / runs
                                val h = runMs.getOrPut(cfg) { ArrayList() }
                                if (h.size >= 2) { val med = h.sorted()[h.size / 2]
                                    if (ms > 1.5 * med) log("ВНИМАНИЕ: серия $b (настройка $cfg) — выполнение %.1f мс против обычных %.1f: возможен сбой сети, серию стоит учесть с осторожностью".format(ms, med)) }
                                h.add(ms)
                            } } }
                        openBlk = null
                        val got = HashMap<Int, String>()
                        val end = System.currentTimeMillis() + 30_000
                        while (answering.any { !got.containsKey(it.idx) } && System.currentTimeMillis() < end) {
                            val a = answers.poll(200, TimeUnit.MILLISECONDS) ?: continue
                            got[a.first] = a.second
                        }
                        l.write('A', ("stand " + answering.joinToString(" ") { f ->
                            got[f.idx]?.trim()?.split(" ")?.let { p -> if (p.size >= 4) "${p[2]} ${p[3]}" else "-1 -" } ?: "-1 -" }).toByteArray())
                    }
                    'A' -> answers.put(l.idx to String(buf, 0, len, Charsets.UTF_8))
                    // Точность замера тихого узла — ведущему (ответ на «acc_req»)
                    'E' -> links.getOrNull(0)?.write('E', buf.copyOf(len))
                    'G' -> { val data = try { File(logName).readBytes() } catch (_: Exception) { ByteArray(0) }; synchronized(l.out) { NetCal.sendFile(l.out, logName, data) } }
                    'F' -> {
                        val f = NetCal.readFileBody(l.inp, buf, buf.copyOf(len))
                        val ans = if (!f.ok) "ошибка: файл повреждён при передаче" else try {
                            val target = PeerSession.uniqueFile(dir, NetCal.safeName(f.name))
                            target.writeBytes(f.data); l.zip = target
                            log("архив отчётов сохранён — ${target.name} (%.1f КБ)".format(f.data.size / 1024.0), tag); "ok"
                        } catch (e: Exception) { "ошибка: ${e.message}" }
                        l.write('K', ans.toByteArray(Charsets.UTF_8))
                    }
                    'Q' -> break
                }
            }
            log("завершил работу", tag)
        } catch (e: java.io.EOFException) { log("закрыл соединение", tag)
        } catch (e: Exception) { log("связь прервана (${e.message})", tag) }
        try { l.sock.close() } catch (_: Exception) {}
    }
}
