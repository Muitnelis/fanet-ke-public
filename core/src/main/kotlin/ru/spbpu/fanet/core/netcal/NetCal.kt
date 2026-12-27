package ru.spbpu.fanet.core.netcal

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong

/**
 * Обмен для калибровки сети между телефоном (сервер, порт 47000) и партнёром (ноутбук, клиент).
 * Телефон — сервер, чтобы на ноутбуке не требовалось разрешать входящие соединения в брандмауэре.
 *
 * Кадр: тип (1 байт) ‖ длина (4 байта, big-endian) ‖ данные.
 *   H — приветствие партнёра;  D — блок данных (64 КиБ);  S — партнёр, начни передачу D;
 *   X — партнёр, прекрати передачу;  E — партнёр закончил передачу;  M — сообщение (72 байта),
 *   партнёр отвечает таким же M;  L — текст для журнала партнёра (этап калибровки, UTF-8);  Q — завершение.
 *   передача файлов (журнал ноутбука на телефон, архив отчётов на ноутбук):
 *   G — телефон просит журнал ноутбука, ноутбук отвечает файлом;
 *   F — начало файла: длина имени (2 байта) ‖ имя (UTF-8) ‖ размер (8 байт) ‖ SHA-256 (32 байта);
 *   B — часть файла (до 64 КиБ);  Z — конец файла;  K — ответ получателя: «ok» или текст ошибки.
 *   Партнёр пропускает незнакомые типы кадров, поэтому старый партнёр работает с новым телефоном
 *   (телефон не дождётся журнала и ответа K и продолжит без них).
 */
object NetCal {
    const val PORT = 47000
    const val HELLO = "fanet-peer 1"
    const val CHUNK = 65536
    const val MSG = 72

    fun writeFrame(out: DataOutputStream, type: Char, data: ByteArray, len: Int = data.size) {
        out.writeByte(type.code); out.writeInt(len); out.write(data, 0, len)
    }

    /** Читает кадр в buf (размер ≥ CHUNK); возвращает тип и длину. */
    fun readFrame(inp: DataInputStream, buf: ByteArray): Pair<Char, Int> {
        val t = inp.readUnsignedByte().toChar(); val len = inp.readInt()
        require(len in 0..buf.size) { "bad frame length $len" }
        inp.readFully(buf, 0, len)
        return t to len
    }

    fun sha256(data: ByteArray): ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest(data)

    /** Отправляет файл кадрами F, B…, Z. */
    fun sendFile(out: DataOutputStream, name: String, data: ByteArray) {
        val nb = name.toByteArray(Charsets.UTF_8)
        val hdr = java.io.ByteArrayOutputStream()
        DataOutputStream(hdr).apply { writeShort(nb.size); write(nb); writeLong(data.size.toLong()); write(sha256(data)); flush() }
        writeFrame(out, 'F', hdr.toByteArray())
        var off = 0
        while (off < data.size) { val n = minOf(CHUNK, data.size - off); writeFrame(out, 'B', data.copyOfRange(off, off + n)); off += n }
        writeFrame(out, 'Z', ByteArray(0)); out.flush()
    }

    /** Принятый файл: имя, содержимое, совпали ли размер и SHA-256. */
    class FileData(val name: String, val data: ByteArray, val ok: Boolean)

    /** Разбирает заголовок F и читает кадры B до Z. */
    fun readFileBody(inp: DataInputStream, buf: ByteArray, hdr: ByteArray): FileData {
        val h = DataInputStream(java.io.ByteArrayInputStream(hdr))
        val nb = ByteArray(h.readUnsignedShort()); h.readFully(nb)
        val size = h.readLong(); val sha = ByteArray(32); h.readFully(sha)
        val acc = java.io.ByteArrayOutputStream(maxOf(0, minOf(size, 1L shl 26).toInt()))
        while (true) {
            val (t, len) = readFrame(inp, buf)
            when (t) { 'B' -> acc.write(buf, 0, len); 'Z' -> break }
        }
        val data = acc.toByteArray()
        return FileData(String(nb, Charsets.UTF_8), data, data.size.toLong() == size && sha256(data).contentEquals(sha))
    }

    /** Читает кадры до начала файла F (остальные пропускает) и принимает файл. */
    fun readFile(inp: DataInputStream, buf: ByteArray): FileData {
        while (true) {
            val (t, len) = readFrame(inp, buf)
            if (t == 'F') return readFileBody(inp, buf, buf.copyOf(len))
        }
    }

    /** Безопасное имя файла для сохранения: без каталогов и служебных символов. */
    fun safeName(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9_.-]"), "_").trimStart('.').ifEmpty { "file" }
}

/**
 * Сторона телефона: рабочий поток, выполняющий текущий режим и считающий байты и сообщения.
 * Режимы: 0 — простой, 1 — передача, 2 — приём, 3 — сообщения с темпом msgRate обменов в секунду,
 * 4 — пачки: burst сообщений подряд (каждое — отдельным кадром TCP, как сообщения протокола разным узлам),
 * затем burst ответов.
 */
class NetCalPhone(private val sock: Socket) {
    @Volatile var mode = 0
    @Volatile var msgRate = 20.0
    /**
     * Режим 5 — шаблон для калибровки радиомодуля: каждые patPeriodMs — пакет из patK обменов (сообщение
     * patSize байт и такой же ответ ноутбука), между обменами пакета — пауза patGapMs. bursts — пакетов, burstNs —
     * суммарная длительность пакетов (от первой отправки до последнего ответа).
     */
    @Volatile var patK = 1; @Volatile var patSize = 72; @Volatile var patGapMs = 0L; @Volatile var patPeriodMs = 1000L
    val bursts = AtomicLong(); val burstNs = AtomicLong()
    @Volatile var burst = BURST
    @Volatile var error: Throwable? = null
    val bytesTx = AtomicLong(); val bytesRx = AtomicLong(); val msgs = AtomicLong()
    /** Время обмена (сообщение и ответ), нс — последние значения для отчёта. */
    val rttNs = java.util.Collections.synchronizedList(ArrayList<Long>())
    /**
     * Режим 6: приём после тишины — телефон отправляет кадр N, ноутбук отвечает через rxGapMs мс; телефон всё
     * это время молчит. rxSamples — (пауза, мс; обмен минус пауза, с).
     */
    @Volatile var rxGapMs = 0L
    /** Остановиться сразу после ближайшего законченного обмена режима 6 (блок — целое число циклов). */
    @Volatile var stopAfterBurst = false
    /**
     * Режим 7: обмен для цены бита — запрос w7Req байт, ответ ноутбука w7Rep байт через w7Delay мс (кадр W).
     */
    @Volatile var w7Req = 16; @Volatile var w7Rep = 16; @Volatile var w7Delay = 2L
    /** Режим 7, опыт P_акт: занятое ожидание перед отправкой запроса, мкс, и пауза телефона после ответа, мс. */
    @Volatile var w7SpinUs = 0L; @Volatile var w7PauseMs = 0L
    /** Пауза телефона между обменами режима 6, мс (поток ожидания при калибровке — 0). */
    @Volatile var rxSleepMs = 3L
    /**
     * Режим 8: очередь калибровки радиомодуля на ноутбуке — телефон раз в 0,5 с спрашивает кадром T «radio?»,
     * ноутбук отвечает T: «0» — очередь этого телефона, иначе — сколько телефонов впереди. Пока ответа нет — -1.
     * Старый ноутбук кадр T не знает: через 3 с без ответа телефон считает очередь своей.
     */
    @Volatile var queueAhead = -1
    /** Очередь не подтверждена ноутбуком (нет ответа на T трижды подряд) — калибровка идёт без очереди. */
    @Volatile var queueFallback = false
    private var queueMisses = 0
    /** Освобождает очередь радиомодуля на ноутбуке (кадр T «release», без ответа). */
    fun releaseRadio() { labels.add('T' to "release") }
    val rxSamples = java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, Double>>()
    @Volatile private var stopped = false
    private var thread: Thread? = null
    /** Кадры для журнала партнёра: L — текст, V — режим вывода («quiet» / «net»,). */
    private val labels = java.util.concurrent.ConcurrentLinkedQueue<Pair<Char, String>>()

    /** Сообщение в журнал партнёра (отправляется рабочим потоком; на измерения не влияет — несколько байт за блок). */
    fun label(text: String) { labels.add('L' to text) }
    /**
     * Режим вывода ноутбука: quiet = true — телефон занят не обменом (калибровка процессора),
     * ноутбук не печатает строки «за 5 с»; false — печатает. Старый партнёр кадр V пропускает.
     */
    fun quiet(on: Boolean) { labels.add('V' to if (on) "quiet" else "net") }

    private val inp by lazy { DataInputStream(BufferedInputStream(sock.getInputStream(), 1 shl 17)) }
    private val out by lazy { DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 1 shl 17)) }
    private val fbuf = ByteArray(NetCal.CHUNK)

    fun start() {
        sock.tcpNoDelay = true
        sock.soTimeout = 10_000
        thread = Thread({ try { loop() } catch (t: Throwable) { if (!stopped) error = t } }, "netcal").apply { start() }
    }

    /** Останавливает рабочий поток; соединение остаётся открытым (журнал ноутбука, архив отчётов). */
    fun stopMeasuring() {
        stopped = true; mode = 0
        thread?.join(15_000); thread = null
    }

    /** Завершение: кадр Q и закрытие соединения. */
    fun stop() {
        stopMeasuring()
        try { NetCal.writeFrame(out, 'Q', ByteArray(0)); out.flush() } catch (_: Exception) {}
        try { sock.close() } catch (_: Exception) {}
    }

    /** Журнал ноутбука (имя файла и текст); null — партнёр старой версии или связь потеряна. */
    fun requestPeerLog(timeoutMs: Int = 10_000): NetCal.FileData? = try {
        sock.soTimeout = timeoutMs
        NetCal.writeFrame(out, 'G', ByteArray(0)); out.flush()
        NetCal.readFile(inp, fbuf)
    } catch (e: Exception) { null }

    /** Отправляет файл партнёру и ждёт подтверждения K; возвращает его текст («ok» — принят) или null. */
    fun sendFile(name: String, data: ByteArray, timeoutMs: Int = 30_000): String? = try {
        sock.soTimeout = timeoutMs
        NetCal.sendFile(out, name, data)
        var ans: String? = null
        while (ans == null) { val (t, len) = NetCal.readFrame(inp, fbuf); if (t == 'K') ans = String(fbuf, 0, len, Charsets.UTF_8) }
        ans
    } catch (e: Exception) { null }

    /** Текст в журнал партнёра сразу (без рабочего потока — до start() или после stopMeasuring()). */
    fun labelNow(text: String) = try { NetCal.writeFrame(out, 'L', text.toByteArray(Charsets.UTF_8)); out.flush() } catch (_: Exception) {}

    private fun loop() {
        val buf = ByteArray(NetCal.CHUNK)
        val chunk = ByteArray(NetCal.CHUNK) { it.toByte() }
        val msg = ByteArray(NetCal.MSG) { (it * 7).toByte() }
        val empty = ByteArray(0)
        var sourcing = false
        var lastMode = -1; var k = 0L; var tStart = 0L; var lastSig = ""
        while (!stopped) {
            while (true) { val l = labels.poll() ?: break; NetCal.writeFrame(out, l.first, l.second.toByteArray(Charsets.UTF_8)); out.flush() }
            val m = mode
            if (m != 2 && sourcing) {
                NetCal.writeFrame(out, 'X', empty); out.flush()
                while (true) { val (t, len) = NetCal.readFrame(inp, buf); if (t == 'E') break; if (t == 'D') bytesRx.addAndGet(len.toLong()) }
                sourcing = false
            }
            // Режим 5: смена шаблона без смены режима — отсчёт периода заново, иначе телефон ждёт по старому расписанию
            val sig = if (m == 5) "$patK:$patSize:$patGapMs:$patPeriodMs" else ""
            if (m != lastMode || sig != lastSig) { k = 0; tStart = System.nanoTime(); lastMode = m; lastSig = sig }
            when (m) {
                1 -> { NetCal.writeFrame(out, 'D', chunk); bytesTx.addAndGet(chunk.size.toLong()) }
                2 -> {
                    if (!sourcing) { NetCal.writeFrame(out, 'S', empty); out.flush(); sourcing = true }
                    val (t, len) = NetCal.readFrame(inp, buf)
                    if (t == 'D') bytesRx.addAndGet(len.toLong())
                }
                3 -> {
                    val periodNs = (1e9 / msgRate).toLong()
                    val due = tStart + k * periodNs
                    val wait = due - System.nanoTime()
                    if (wait > 0) { Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt()); continue }
                    k++
                    val t0 = System.nanoTime()
                    NetCal.writeFrame(out, 'M', msg); out.flush()
                    bytesTx.addAndGet(NetCal.MSG.toLong())
                    val (t, len) = NetCal.readFrame(inp, buf)
                    if (t == 'M') { bytesRx.addAndGet(len.toLong()); msgs.addAndGet(2); rttNs.add(System.nanoTime() - t0) }
                }
                4 -> {
                    val k = burst
                    for (j in 0 until k) { NetCal.writeFrame(out, 'M', msg); out.flush() }
                    bytesTx.addAndGet(k.toLong() * NetCal.MSG)
                    repeat(k) {
                        val (t, len) = NetCal.readFrame(inp, buf)
                        if (t == 'M') { bytesRx.addAndGet(len.toLong()); msgs.addAndGet(2) }
                    }
                }
                5 -> {
                    val periodNs = patPeriodMs * 1_000_000L
                    val due = tStart + k * periodNs
                    val wait = due - System.nanoTime()
                    if (wait > 0) { Thread.sleep(minOf(wait / 1_000_000, 20), if (wait < 20_000_000) (wait % 1_000_000).toInt() else 0); continue }
                    k++
                    val payload = if (patSize == NetCal.MSG) msg else ByteArray(patSize) { (it * 7).toByte() }
                    val t0 = System.nanoTime()
                    if (patGapMs < 0) {
                        // K сообщений подряд без ожидания ответа, затем k ответов (ноутбук отвечает на каждое)
                        for (j in 0 until patK) { NetCal.writeFrame(out, 'M', payload); out.flush() }
                        bytesTx.addAndGet(patK.toLong() * patSize)
                        repeat(patK) { val (t, len) = NetCal.readFrame(inp, buf); if (t == 'M') { bytesRx.addAndGet(len.toLong()); msgs.addAndGet(2) } }
                    } else for (j in 0 until patK) {
                        if (j > 0 && patGapMs > 0) Thread.sleep(patGapMs)
                        val tj = System.nanoTime()
                        NetCal.writeFrame(out, 'M', payload); out.flush()
                        bytesTx.addAndGet(patSize.toLong())
                        val (t, len) = NetCal.readFrame(inp, buf)
                        if (t == 'M') { bytesRx.addAndGet(len.toLong()); msgs.addAndGet(2); if (patSize == NetCal.MSG) rttNs.add(System.nanoTime() - tj) }
                    }
                    burstNs.addAndGet(System.nanoTime() - t0); bursts.incrementAndGet()
                }
                7 -> {
                    val req = maxOf(16, w7Req); val rep = maxOf(16, w7Rep)
                    val pl = ByteArray(req); java.nio.ByteBuffer.wrap(pl).putLong(w7Delay).putInt(rep)
                    val t0 = System.nanoTime()
                    if (w7SpinUs > 0) { val te = t0 + w7SpinUs * 1000; while (System.nanoTime() < te) { } }
                    NetCal.writeFrame(out, 'W', pl); out.flush()
                    var got = false
                    while (!got) { val (t, len) = NetCal.readFrame(inp, buf); if (t == 'W' && len >= 8) { got = true; bytesRx.addAndGet(len.toLong()) } }
                    val t1 = System.nanoTime()
                    burstNs.addAndGet(t1 - t0); bytesTx.addAndGet(req.toLong()); msgs.addAndGet(2)
                    if (stopAfterBurst) { stopAfterBurst = false; mode = 0 }
                    bursts.incrementAndGet()
                    if (w7PauseMs > 0 && mode == 7) Thread.sleep(w7PauseMs)
                }
                6 -> {
                    val g = rxGapMs
                    val t0 = System.nanoTime()
                    NetCal.writeFrame(out, 'N', java.nio.ByteBuffer.allocate(8).putLong(g).array()); out.flush()
                    var waited = -1L
                    while (waited < 0) { val (t, len) = NetCal.readFrame(inp, buf); if (t == 'N' && len >= 8) waited = java.nio.ByteBuffer.wrap(buf, 0, 8).long }
                    val t1 = System.nanoTime()
                    rxSamples.add(g to (t1 - t0 - waited) / 1e9)
                    burstNs.addAndGet(t1 - t0); bytesTx.addAndGet(8); bytesRx.addAndGet(8); msgs.addAndGet(2)
                    if (stopAfterBurst) { stopAfterBurst = false; mode = 0 }
                    bursts.incrementAndGet()
                    if (rxSamples.size > 10_000) rxSamples.poll()
                    if (rxSleepMs > 0 && mode == 6) Thread.sleep(rxSleepMs)
                }
                8 -> {
                    NetCal.writeFrame(out, 'T', "radio?".toByteArray(Charsets.UTF_8)); out.flush()
                    val to = sock.soTimeout
                    try {
                        sock.soTimeout = 3000
                        var ans = -1
                        while (ans < 0) { val (t, len) = NetCal.readFrame(inp, buf); if (t == 'T') ans = String(buf, 0, len, Charsets.UTF_8).trim().toIntOrNull() ?: 0 }
                        queueAhead = ans
                        queueMisses = 0
                    } catch (e: java.net.SocketTimeoutException) {
                        // Не сразу «очередь моя» — три попытки по 3 с (старая программа ноутбука без кадра T)
                        if (++queueMisses >= 3) { queueAhead = 0; queueFallback = true }
                    } finally { sock.soTimeout = to }
                    if (queueAhead > 0) Thread.sleep(500) else Thread.sleep(20)
                }
                else -> { out.flush(); Thread.sleep(20) }
            }
        }
        // Остановка во время приёма: партнёр должен прекратить передачу, иначе его данные смешаются с файлами
        if (sourcing) {
            NetCal.writeFrame(out, 'X', empty); out.flush()
            while (true) { val (t, len) = NetCal.readFrame(inp, buf); if (t == 'E') break; if (t == 'D') bytesRx.addAndGet(len.toLong()) }
        }
        while (true) { val l = labels.poll() ?: break; NetCal.writeFrame(out, l.first, l.second.toByteArray(Charsets.UTF_8)) }
        out.flush()
    }

    companion object {
        /** Сообщений в пачке: как у узла Z в парном протоколе при n = 4 (4 отправки, 4 приёма). */
        const val BURST = 4

        /** Ожидание партнёра: принимает соединение и проверяет приветствие. */
        fun accept(server: java.net.ServerSocket, timeoutMs: Int): NetCalPhone {
            server.soTimeout = timeoutMs
            val s = server.accept()
            s.soTimeout = 10_000
            val inp = DataInputStream(s.getInputStream())
            val buf = ByteArray(256)
            val t = inp.readUnsignedByte().toChar(); val len = inp.readInt()
            require(t == 'H' && len in 0..256) { "unexpected peer" }
            inp.readFully(buf, 0, len)
            require(String(buf, 0, len) == NetCal.HELLO) { "unexpected peer version" }
            return NetCalPhone(s)
        }
    }
}

/**
 * Партнёр для калибровки сети и прогона протоколов (ноутбук): подключается к телефону и выполняет его команды.
 * В прогоне протоколов (кадр C) — доверенный центр и виртуальные узлы (ProtoHost).
 * Запуск: java -jar fanet-peer.jar <IP телефона>
 * Пишет в окно и в журнал итоги этапов, которые присылает телефон (протокол или блок калибровки, условия, результат);
 * текущий этап и темп обмена — строкой состояния в окне. Журнал — fanet-peer_ГГГГММДД_ЧЧММСС.log в текущей папке (UTF-8).
 * : по запросу телефона отправляет ему этот журнал (он попадает в архив отчётов телефона)
 * и сохраняет в текущую папку архив отчётов, присланный телефоном.
 */
object NetPeer {
    private fun now() = java.text.SimpleDateFormat("HH:mm:ss").format(java.util.Date())
    private var file: java.io.PrintWriter? = null

    /**
     * Полный журнал ноутбука — внутрь сохранённых архивов отчётов. Телефон забирает журнал до конца сеанса,
     * и в архиве лежит его начало (<отчёт>.peer.log); здесь эта копия заменяется полным журналом, а если копии нет,
     * журнал добавляется под своим именем. После этого отдельный файл журнала удаляется.
     */
    internal fun putLogIntoZips(logFile: java.io.File, zips: List<java.io.File>, say: (String) -> Unit = { println(consoleFix(it)) }) {
        if (zips.isEmpty() || !logFile.exists()) return
        val full = logFile.readBytes()
        var ok = true
        for (z in zips) try {
            // ZipFile читает центральный каталог и отказывается от повреждённого архива (ZipInputStream молча
            // вернул бы пустой список, и архив был бы перезаписан одним журналом)
            val entries = LinkedHashMap<String, ByteArray>()
            java.util.zip.ZipFile(z).use { zf ->
                for (e in zf.entries()) if (!e.isDirectory) entries[e.name] = zf.getInputStream(e).use { it.readBytes() }
            }
            if (entries.isEmpty()) throw java.io.IOException("архив пуст или повреждён")
            val copy = entries.keys.filter { it.endsWith(".peer.log") }.lastOrNull { k ->
                val c = entries.getValue(k); c.isNotEmpty() && full.size >= c.size && full.copyOf(c.size).contentEquals(c)
            }
            entries[copy ?: logFile.name] = full
            val tmp = java.io.File(z.path + ".tmp")
            java.util.zip.ZipOutputStream(java.io.FileOutputStream(tmp)).use { zo ->
                for ((k, v) in entries) { zo.putNextEntry(java.util.zip.ZipEntry(k)); zo.write(v); zo.closeEntry() }
            }
            if (!z.delete() || !tmp.renameTo(z)) throw java.io.IOException("не удалось заменить ${z.name}")
            say("Полный журнал ноутбука добавлен в архив ${z.name}" + (copy?.let { " (вместо неполной копии $it)" } ?: ""))
        } catch (e: Exception) { ok = false; say("Не удалось добавить журнал в ${z.name}: ${e.message}; журнал остаётся в ${logFile.name}") }
        if (ok) logFile.delete()
    }
    /** В файл — полная строка, в окно — короткая (Console.compact). */
    @Synchronized private fun log(s: String) {
        val line = "[${now()}] $s"
        clearStatus()
        println(consoleFix("${now()}  ${Console.compact(s)}"))
        file?.let { it.println(line); it.flush() }
    }

    /** Длина строки состояния на экране (0 — её нет). */
    private var statusShown = 0
    /** Ширина окна в символах: строка состояния длиннее окна переносится, и \r тогда возвращает лишь на начало
     *  последней части — на экране копится много одинаковых строк. Обновляется не чаще раза в 3 с (окно могут сузить). */
    private var cols = 0; private var colsAt = 0L
    private fun width(): Int {
        val t = System.currentTimeMillis()
        if (cols > 0 && t - colsAt < 3000) return cols
        colsAt = t
        var w = System.getenv("COLUMNS")?.toIntOrNull() ?: 0
        if (w <= 0) w = try {
            val win = System.getProperty("os.name").lowercase().contains("win")
            val pb = if (win) ProcessBuilder("cmd", "/c", "mode con") else ProcessBuilder("sh", "-c", "stty size < /dev/tty")
            val pr = pb.redirectErrorStream(true).start()
            val out = pr.inputStream.readBytes().toString(Charsets.UTF_8); pr.waitFor()
            val nums = Regex("""\d+""").findAll(out).map { it.value.toInt() }.toList()
            // Windows: «Строки: 9001», «Столбцы: 120», …; stty size: «строк столбцов»
            if (nums.size >= 2) nums[1] else 0
        } catch (e: Exception) { 0 }
        cols = if (w in 20..1000) w else 80
        return cols
    }
    @Synchronized private fun drawStatus(text: String) {
        // Только однобайтовые знаки и запас 4 символа — «↔» и «…» окно Windows может рисовать в две клетки,
        // и строка ровно по ширине окна всё равно переносилась (повторялись строки «кодирование…», «расширение ключа…»)
        // Ширина окна определяется не везде (Windows Terminal с панелями — нет), поэтому строка не длиннее 56 знаков,
        // а из названия этапа убираются пояснения в скобках и «, 15 с»
        val max = minOf(width() - 4, 56)
        val short = text.replace(Regex(""" \([^)]*\)"""), "").replace(Regex(""", \d+ с(?=;|$)"""), "")
        val f = consoleFix(short.replace("↔", "<->").replace("…", "..").replace("—", "-").replace("·", "*"))
        val t = if (f.length > max) f.take(max - 2) + ".." else f
        print("\r" + t + " ".repeat(maxOf(0, statusShown - t.length))); System.out.flush()
        statusShown = t.length
    }
    @Synchronized private fun clearStatus() {
        if (statusShown > 0) { print("\r" + " ".repeat(statusShown) + "\r"); System.out.flush(); statusShown = 0 }
    }
    /** Вывод в окно, а не в файл или канал: только тогда строка состояния (с \r) уместна. */
    private fun isTerminal(): Boolean {
        val c = System.console() ?: return false
        return try { c.javaClass.getMethod("isTerminal").invoke(c) as Boolean } catch (e: Exception) { true }
    }

    /**
     * Без аргументов (java -jar fanet-peer.jar, двойной щелчок) — программа ноутбука с окном (Hub);
     * «console» — она же в консоли; «IP телефона» — прежнее подключение к одному телефону.
     */
    /**
     * Консоль Windows по умолчанию работает в кодировке OEM (cp866), где нет знаков ±, ≈, −, ₂ и т. п. — они
     * выводились как «?». Переключаем консоль на UTF-8 (chcp 65001, общая консоль с дочерним процессом) и
     * выводим в UTF-8; если не вышло, заменяем такие знаки на близкие (+-, ~, -), чтобы не было «?».
     */
    private fun setupConsole() {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return
        if (System.getProperty("stdout.encoding", "").equals("UTF-8", true)) return     // Кодировка уже задана при запуске
        val ok = try {
            ProcessBuilder("cmd", "/c", "chcp 65001 >nul").inheritIO().start().waitFor() == 0
        } catch (e: Exception) { false }
        if (ok) { System.setOut(java.io.PrintStream(java.io.FileOutputStream(java.io.FileDescriptor.out), true, "UTF-8")); return }
        val enc = try { java.nio.charset.Charset.forName(System.getProperty("stdout.encoding") ?: System.getProperty("sun.stdout.encoding") ?: "cp866").newEncoder() } catch (e: Exception) { null }
        consoleFix = { s ->
            if (enc == null) s else buildString {
                for (ch in s) append(if (enc.canEncode(ch)) ch.toString() else when (ch) {
                    '±' -> "+-"; '≈' -> "~"; '−', '–', '—' -> "-"; '…' -> "..."; '×' -> "x"; '·' -> "*"; '²' -> "^2"; '³' -> "^3"
                    '₀', '₁', '₂', '₃', '₄', '₅', '₆', '₇', '₈', '₉' -> ((ch - '₀') + '0'.code).toChar().toString()
                    else -> "?"
                })
            }
        }
    }
    internal var consoleFix: (String) -> String = { it }

    @JvmStatic fun main(args: Array<String>) {
        // Двойной щелчок (javaw, консоли нет) — кодировку консоли не трогаем: иначе мелькает окно cmd
        if (System.console() != null || args.isNotEmpty()) setupConsole()
        // Режимы расчёта: параметры, теория, сравнение — по слову-команде или по перетащенным файлам
        if (ru.spbpu.fanet.core.theory.Tool.isCommand(args)) {
            val dropped = args[0] !in setOf("params", "theory", "compare")
            try { ru.spbpu.fanet.core.theory.Tool.run(args) { println(consoleFix(it)) } }
            catch (e: Exception) { println(consoleFix("Ошибка: ${e.message ?: e.javaClass.simpleName}")) }
            if (dropped) { println("\nМожно закрыть окно (или нажмите Enter)."); try { readLine() } catch (_: Exception) {} }
            return
        }
        // Стенд из телефонов: java -jar fanet-peer.jar stand IP1 IP2 … (первый — узел Z) или stand <архивы…> — сравнение
        if (args.isNotEmpty() && args[0] == "stand") { StandHub.main(args.drop(1)); return }
        // Без параметров — одна программа на все телефоны (окно с таблицей телефонов; телефоны подключаются сами);
        // «console» — то же в консоли; «IP телефона» — прежний режим: ноутбук подключается к одному телефону
        if (args.isEmpty() || args[0] == "console") {
            // Окно — страница в браузере (Edge без адресной строки), сервер страницы — ru.spbpu.fanet.laptop.WebUi
            val gui = args.isEmpty() && try {
                Class.forName("ru.spbpu.fanet.laptop.WebUi").getMethod("main").invoke(null); true
            } catch (e: Throwable) { println(consoleFix("Окно программы не открылось (${(e.cause ?: e).message}) — работаю в консоли.")); false }
            if (!gui) ConsoleHub.run(Hub())
            return
        }
        run(args[0])
    }

    /** Партнёр на самом телефоне через петлю 127.0.0.1. */
    internal fun runLocal(port: Int) = run("127.0.0.1", port)

    private fun run(host: String, port: Int = NetCal.PORT) {
        val name = "fanet-peer_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(java.util.Date()) + ".log"
        var haveFile = false
        try {
            file = java.io.PrintWriter(java.io.OutputStreamWriter(java.io.FileOutputStream(name), Charsets.UTF_8))
            haveFile = true
            log("Журнал пишется в файл $name")
        } catch (e: Exception) { log("Не удалось создать файл журнала (${e.message}), вывод только в окно") }
        log("Подключение к $host:$port ...")
        val sock = Socket()
        try { sock.connect(InetSocketAddress(host, port), 15_000) }
        catch (e: Exception) {
            log("Не удалось подключиться: ${e.message}")
            log("Проверьте: IP-адрес телефона; телефон и ноутбук в одной сети Wi-Fi; на телефоне запущена")
            log("«Калибровка сети» и показано «Ожидание ноутбука»; сеть не гостевая (гостевые запрещают связь устройств).")
            file?.close()
            return
        }
        sock.tcpNoDelay = true
        val out = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 1 shl 17))
        NetCal.writeFrame(out, 'H', NetCal.HELLO.toByteArray()); out.flush()
        log("Подключено (ноутбук ${sock.localAddress.hostAddress}, телефон ${sock.inetAddress.hostAddress}).")
        log("Калибровка идёт на телефоне; не закрывайте это окно и не переводите ноутбук в сон.")
        val term = isTerminal()
        val saved = ArrayList<java.io.File>()
        PeerSession(sock, out, if (haveFile) java.io.File(name) else null, java.io.File("."), object : PeerSession.Sink {
            override fun log(s: String) = this@NetPeer.log(s)
            override fun status(stage: String, sec: Double, rate: String) {
                if (term) { if (stage.isEmpty()) clearStatus() else drawStatus("%3.0f с  $stage".format(sec) + if (rate.isEmpty()) "" else "; $rate") }
            }
            override fun zipSaved(f: java.io.File) { saved.add(f) }
        }).run()
        clearStatus()
        file?.close(); file = null
        if (haveFile) putLogIntoZips(java.io.File(name), saved)
    }
}
