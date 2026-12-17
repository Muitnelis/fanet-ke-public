package ru.spbpu.fanet.core.protorun

import ru.spbpu.fanet.core.Counters
import ru.spbpu.fanet.core.net.BufferedTransport
import ru.spbpu.fanet.core.net.Frame
import ru.spbpu.fanet.core.net.TaggedTransport
import ru.spbpu.fanet.core.net.Transport
import ru.spbpu.fanet.core.netcal.NetCal
import ru.spbpu.fanet.core.proto.KeyProtocol
import ru.spbpu.fanet.core.proto.NodeSetup
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.SetupCodec
import ru.spbpu.fanet.core.proto.TrustedCenter
import ru.spbpu.fanet.core.proto.createProtocol
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Прогон протоколов: измеряемый телефон — один узел (Z или Y₁), остальные узлы — виртуальные,
 * на ноутбуке (программа fanet-peer.jar, та же, что для калибровки сети). Ноутбук — доверенный центр
 * (выдаёт телефону ключевой материал) и пересылает сообщения между телефоном и виртуальными узлами.
 * В сети Wi-Fi с точкой доступа все кадры телефона и так идут через точку доступа, поэтому для радиомодуля
 * телефона пересылка через ноутбук ничего не меняет: он передаёт и принимает те же сообщения протокола.
 * Широковещательная передача узла (шаг 1 группового протокола у Z) — один кадр, как в модели.
 *
 * Кадры (в дополнение к NetCal): C — телефон: настройка «вид n номер_узла»; P — ноутбук: ключевой материал узла;
 * O — телефон: начало серии выполнений (номер блока); R — сообщение протокола:
 *     от (4) ‖ число адресатов (2) ‖ адресаты (по 4) ‖ тип (4) ‖ данные;
 * W — телефон: конец серии (номер блока, число завершённых выполнений);
 * A — ноутбук: «ok <контрольная сумма ключей> <число выполнений>» или «err <текст>»;
 * T — ноутбук, сразу после A: время виртуальных узлов в серии — «t <ответы_нс> <число ответов> <вычисления_нс>»
 *     (ответы — от последнего сообщения телефона до сообщения телефону; вычисления — сумма по узлам без ожидания);
 * M — эхо: телефон шлёт, ноутбук сразу возвращает — задержка сети после паузы заданной длины;
 * Стенд из телефонов: J — ноутбук сообщает роль («stand k» — ведущий телефон, узел Z;
 * «follower j k» — участник, узел Y_j; k — всего телефонов); Y — ноутбук передаёт участнику настройку и его ключевой
 * материал; O и W от ноутбука участнику — начало и конец серии; A от участника — «f узел выполнений сумма»;
 * I — отметка простоя ведущего («idle_start g» / «idle_end g»), U — конец замера (ведущий → ноутбук → участники).
 * N — ответ с задержкой: телефон шлёт паузу, мс; ноутбук отвечает через неё (в ответе — фактическая пауза, нс).
 * Выполнения различаются пометкой типа сообщения (TaggedTransport), служебных сообщений между
 * выполнениями нет — в серии передаются только сообщения протокола.
 */
object ProtoRun {
    /** Пометка типа сообщения для выполнения run в блоке block. */
    fun tag(block: Int, run: Int): Int = ((block % 100) * 100_000 + run % 100_000) * 64

    fun encodeR(from: Int, to: List<Int>, type: Int, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(10 + 4 * to.size + payload.size).apply {
            putInt(from); putShort(to.size.toShort()); to.forEach { putInt(it) }; putInt(type); put(payload)
        }.array()

    class RMsg(val from: Int, val to: IntArray, val type: Int, val payload: ByteArray)

    fun decodeR(b: ByteArray, len: Int): RMsg {
        val bb = ByteBuffer.wrap(b, 0, len)
        val from = bb.int; val k = bb.short.toInt(); val to = IntArray(k) { bb.int }; val type = bb.int
        val p = ByteArray(len - 10 - 4 * k); bb.get(p)
        return RMsg(from, to, type, p)
    }

    /** Узлы, с которыми узел id вырабатывает ключи. */
    fun partners(n: Int, id: Int): List<Int> = if (id == 0) (1..n).toList() else listOf(0)

    fun hex(b: ByteArray, k: Int = 8) = b.take(k).joinToString("") { "%02x".format(it) }

    val kindNames = mapOf(ProtocolKind.GROUP to "групповой", ProtocolKind.PAIRWISE to "парный", ProtocolKind.PAIRWISE_INV to "парный с обращением",
        ProtocolKind.DH25519 to "DH с подписью (Curve25519)", ProtocolKind.DHP256 to "DH с подписью (P-256)")
}

class Cancelled : RuntimeException("cancelled")

/** Сторона телефона: соединение с ноутбуком, приём кадров в отдельном потоке. */
class ProtoPhone(private val sock: Socket) {
    companion object {
        /** Границы корзин промежутка между радиособытиями, мкс (корзин на одну больше). */
        @JvmField val GAP_BINS_US = longArrayOf(500, 1000, 2000, 4000, 8000)
        val GAP_TITLES = listOf("< 0,5", "0,5–1", "1–2", "2–4", "4–8", "≥ 8")
        /**
         * Точка корзины для цены сообщения, мс: первая (< 0,5 мс) — вплотную, как пакет калибровки с шагом 0 (кадры
     * подряд приходят через десятки мкс); остальные — середина;
         * последняя — 8 мс.
         */
        val GAP_MID_MS = doubleArrayOf(0.0, 0.75, 1.5, 3.0, 6.0, 8.0)
    }
    private val inp = DataInputStream(BufferedInputStream(sock.getInputStream(), 1 shl 16))
    private val out = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 1 shl 16))
    val incoming = LinkedBlockingQueue<Frame>()
    private val acks = LinkedBlockingQueue<String>()
    private val setups = LinkedBlockingQueue<ByteArray>()
    private val files = LinkedBlockingQueue<NetCal.FileData>()
    private val stats = LinkedBlockingQueue<String>()
    private val echoes = LinkedBlockingQueue<Long>()
    private val delayed = LinkedBlockingQueue<Pair<Long, Long>>()
    /** Команды стенда из телефонов: J, Y, O, W, I, U — тип кадра и содержимое. */
    val cmds = LinkedBlockingQueue<Pair<Char, ByteArray>>()
    /** Ответы тихого узла о точности замера (кадр E через ноутбук), у ведущего стенда. */
    val accs = LinkedBlockingQueue<String>()
    /** Ожидание сообщений партнёров: суммарное время, нс, и число ожиданий (дольше 50 мкс). */
    val waitNs = AtomicLong(); val waits = AtomicLong()
    /** Всё ожидание сообщений, и короче 50 мкс. */
    val waitAllNs = AtomicLong()
    /**
     * промежутки между радиособытиями канала протокола (отправка и приход кадра R): число событий по корзинам
     * промежутка до предыдущего события — < 0,5; 0,5–1; 1–2; 2–4; 4–8; ≥ 8 мс.
     */
    val gapHist = java.util.concurrent.atomic.AtomicLongArray(GAP_BINS_US.size + 1)
    private val lastEvNs = AtomicLong(0)
    fun radioEvent(now: Long = System.nanoTime()) {
        val prev = lastEvNs.getAndSet(now); if (prev == 0L) return
        val us = (now - prev) / 1000; var i = 0
        while (i < GAP_BINS_US.size && us >= GAP_BINS_US[i]) i++
        gapHist.incrementAndGet(i)
    }
    fun gapSnapshot(): LongArray = LongArray(gapHist.length()) { gapHist.get(it) }
    @Volatile var error: Throwable? = null
    @Volatile var closing = false
    /** Полезные данные и сообщения протокола телефона (без заголовков кадров) — для замера. */
    val bitsTx = AtomicLong(); val bitsRx = AtomicLong(); val msgs = AtomicLong()

    fun start() {
        sock.tcpNoDelay = true
        sock.soTimeout = 0
        Thread({
            val buf = ByteArray(1 shl 20)
            try {
                while (true) {
                    val (t, len) = NetCal.readFrame(inp, buf)
                    when (t) {
                        'R' -> { radioEvent(); val m = ProtoRun.decodeR(buf, len)
                            incoming.put(Frame(m.from, m.type, m.payload)) }
                        'A', 'K' -> acks.put(String(buf, 0, len, Charsets.UTF_8))
                        'P' -> setups.put(buf.copyOf(len))
                        'F' -> files.put(NetCal.readFileBody(inp, buf, buf.copyOf(len)))
                        'T' -> stats.put(String(buf, 0, len, Charsets.UTF_8))
                        'M' -> echoes.put(System.nanoTime())
                        'N' -> delayed.put(System.nanoTime() to ByteBuffer.wrap(buf, 0, len).long)
                        // Проба стенда — сообщение телефону через ноутбук и ответ (узел, флаг, отметка времени)
                        'V' -> { val bb = ByteBuffer.wrap(buf, 0, len); val peer = bb.int; val flag = bb.get(); val t0 = bb.long
                            if (flag.toInt() == 0) send('V', ByteBuffer.allocate(72).putInt(peer).put(1).putLong(t0).array())
                            else pings.put(System.nanoTime() - t0) }
                        'J', 'Y', 'O', 'W', 'I', 'U' -> cmds.put(t to buf.copyOf(len))
                        'E' -> accs.put(String(buf, 0, len, Charsets.UTF_8))
                    }
                }
            } catch (e: Throwable) { if (!closing) error = e }
        }, "proto-link").apply { isDaemon = true; start() }
    }

    fun send(type: Char, data: ByteArray) = synchronized(out) { NetCal.writeFrame(out, type, data); out.flush() }
    fun label(text: String) = try { send('L', text.toByteArray(Charsets.UTF_8)) } catch (_: Exception) {}

    /** Настройка номер cfg (ноутбук хранит все настройки серии, блок выбирает одну из них). */
    fun configure(cfg: Int, kind: ProtocolKind, n: Int, self: Int, replyDelayMs: Int = 0): NodeSetup {
        // Пятое поле — задержка ответа виртуальных узлов телефону, мс (опыт σ_прот_з; старая программа его не читает)
        send('C', ("$cfg ${kind.name} $n $self" + (if (replyDelayMs > 0) " $replyDelayMs" else "")).toByteArray())
        val b = setups.poll(60, TimeUnit.SECONDS)
            ?: throw IllegalStateException("ноутбук не прислал ключевой материал (нужна программа fanet-peer.jar)")
        return SetupCodec.decode(b)
    }

    /** Начало серии; counting — прогон с подсчётом операций. */
    fun openBlock(block: Int, cfg: Int, counting: Boolean = false) { incoming.clear(); acks.clear(); stats.clear()
        send('O', ByteBuffer.allocate(12).putInt(block).putInt(cfg).putInt(if (counting) 1 else 0).array()) }

    /** Роль в стенде (кадр J): «stand k» или «follower j k»; null — ноутбук не в режиме стенда. */
    fun standRole(timeoutMs: Long, cancel: () -> Boolean = { false }): List<String>? {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (cancel() || error != null) return null
            val c = cmds.poll(100, TimeUnit.MILLISECONDS) ?: continue
            if (c.first == 'J') return String(c.second, Charsets.UTF_8).trim().split(" ")
        }
        return null
    }

    /** Конец серии; ответ ноутбука «ok …» / «err …» или null (нет ответа). */
    fun endBlock(block: Int, runs: Int): String? {
        send('W', ByteBuffer.allocate(8).putInt(block).putInt(runs).array())
        return acks.poll(30, TimeUnit.SECONDS)
    }

    /** Время виртуальных узлов в последней серии (кадр T после A): ответы нс, число ответов, вычисления нс; null — старая программа. */
    fun peerStats(): LongArray? {
        val s = stats.poll(1, TimeUnit.SECONDS) ?: return null
        val p = s.trim().split(" ")
        return if (p.size >= 4 && p[0] == "t") longArrayOf(p[1].toLong(), p[2].toLong(), p[3].toLong()) else null
    }

    /**
     * Задержка сети после паузы: count раз — пауза gapMs без обмена, затем сообщение 72 байта (как в протоколе)
     * и ответ ноутбука. Возвращает времена обмена, с; пусто — ноутбук не ответил (старая программа).
     */
    fun echo(gapMs: Long, count: Int): List<Double> {
        val out = ArrayList<Double>()
        val payload = ByteArray(72)
        echoes.clear()
        for (i in 0 until count) {
            if (gapMs > 0) Thread.sleep(gapMs)
            val t0 = System.nanoTime()
            send('M', payload)
            val t1 = echoes.poll(2, TimeUnit.SECONDS) ?: return out
            out.add((t1 - t0) / 1e9)
        }
        return out
    }

    /**
     * Приём после паузы: count раз — сообщение 72 байта, ноутбук отвечает через gapMs (телефон в это время
     * ничего не передаёт и не принимает). Возвращает время обмена без паузы ноутбука, с; пусто — старая программа.
     */
    fun delayedEcho(gapMs: Long, count: Int): List<Double> {
        val out = ArrayList<Double>()
        delayed.clear()
        for (i in 0 until count) {
            Thread.sleep(5)
            val t0 = System.nanoTime()
            send('N', ByteBuffer.allocate(8).putLong(gapMs).array())
            val (t1, waited) = delayed.poll(gapMs + 2000, TimeUnit.MILLISECONDS) ?: return out
            out.add(maxOf(0L, t1 - t0 - waited) / 1e9)
        }
        return out
    }

    private val pings = LinkedBlockingQueue<Long>()

    /**
     * Проба стенда: count раз — пауза gapMs, сообщение 72 Б телефону-узлу peer через ноутбук и его ответ тем же
     * путём. Возвращает время доставки сообщения (половина обмена), с; пусто — ответа нет (старая программа).
     */
    fun standPing(peer: Int, gapMs: Long, count: Int): List<Double> {
        val out = ArrayList<Double>()
        pings.clear()
        for (i in 0 until count) {
            if (gapMs > 0) Thread.sleep(gapMs)
            send('V', ByteBuffer.allocate(72).putInt(peer).put(0).putLong(System.nanoTime()).array())
            val d = pings.poll(2, TimeUnit.SECONDS) ?: return out
            out.add(d / 2e9)
        }
        return out
    }

    /**
     * Пачка пробы стенда: count сообщений 72 Б узлу peer подряд, без ожидания ответов, затем все ответы.
     * Возвращает время от первой отправки до последнего ответа, с; null — ответы пришли не все.
     */
    fun standBurst(peer: Int, count: Int): Double? {
        pings.clear()
        val t0 = System.nanoTime()
        for (i in 0 until count) send('V', ByteBuffer.allocate(72).putInt(peer).put(0).putLong(System.nanoTime()).array())
        for (i in 0 until count) pings.poll(3, TimeUnit.SECONDS) ?: return null
        return (System.nanoTime() - t0) / 1e9
    }

    fun requestPeerLog(): NetCal.FileData? { send('G', ByteArray(0)); return files.poll(15, TimeUnit.SECONDS) }

    fun sendFile(name: String, data: ByteArray): String? {
        acks.clear()
        synchronized(out) { NetCal.sendFile(out, name, data) }
        return acks.poll(30, TimeUnit.SECONDS)
    }

    fun close() {
        closing = true
        try { send('Q', ByteArray(0)) } catch (_: Exception) {}
        try { sock.close() } catch (_: Exception) {}
    }

    /** Транспорт узла self: сообщения уходят на ноутбук кадрами R. */
    fun transport(self: Int, cancel: () -> Boolean): Transport = object : Transport {
        override val self = self
        private val pending = ArrayList<Frame>()
        private fun sent(p: ByteArray) {
            radioEvent(); bitsTx.addAndGet(8L * p.size); msgs.incrementAndGet()
            if (Counters.enabled) { val c = Counters.current(); c.msgSent++; c.bitsSent += 8L * p.size }
        }
        override fun send(to: Int, type: Int, payload: ByteArray) {
            send('R', ProtoRun.encodeR(self, listOf(to), type, payload)); sent(payload)
        }
        override fun broadcast(to: List<Int>, type: Int, payload: ByteArray) {
            send('R', ProtoRun.encodeR(self, to, type, payload)); sent(payload)
        }
        private fun got(p: ByteArray): ByteArray {
            bitsRx.addAndGet(8L * p.size); msgs.incrementAndGet()
            if (Counters.enabled) { val c = Counters.current(); c.msgRecv++; c.bitsRecv += 8L * p.size }
            return p
        }
        override fun recv(from: Int, type: Int): ByteArray {
            val it = pending.iterator()
            while (it.hasNext()) { val f = it.next(); if (f.from == from && f.type == type) { it.remove(); return got(f.payload) } }
            val t0 = System.nanoTime()
            while (true) {
                val f = incoming.poll(200, TimeUnit.MILLISECONDS)
                if (f == null) {
                    error?.let { throw IllegalStateException("связь с ноутбуком потеряна: ${it.message}") }
                    if (cancel()) throw Cancelled()
                    continue
                }
                if (f.from == from && f.type == type) {
                    val w = System.nanoTime() - t0
                    waitAllNs.addAndGet(w)
                    if (w > 50_000) { waitNs.addAndGet(w); waits.incrementAndGet() }
                    return got(f.payload)
                }
                pending.add(f)
            }
        }
    }

    /** Контрольная сумма ключей серии: по выполнениям, по партнёрам в порядке номеров. */
    class KeyDigest {
        private val md = MessageDigest.getInstance("SHA-256")
        private var done: String? = null
        fun add(keys: Map<Int, ByteArray>) { check(done == null); for (p in keys.keys.sorted()) md.update(keys.getValue(p)) }
        fun hex(): String = done ?: ProtoRun.hex(md.digest()).also { done = it }
    }
}

/**
 * Сторона ноутбука: виртуальные узлы. Создаётся по кадру C внутри программы-партнёра (NetPeer);
 * кадры пишутся в общий поток out под его блокировкой.
 */
class ProtoHost(private val out: DataOutputStream, private val log: (String) -> Unit) {
    /** Подготовленная настройка: виртуальные узлы и их очереди. */
    private class Cfg(val kind: ProtocolKind, val n: Int, val phone: Int, val protos: Map<Int, KeyProtocol>,
                      val queues: Map<Int, LinkedBlockingQueue<Frame>>, val delayNs: Long = 0)
    private val cfgs = java.util.concurrent.ConcurrentHashMap<Int, Cfg>()
    @Volatile private var active: Cfg? = null
    @Volatile private var cancel = false
    private var threads: List<Thread> = emptyList()
    private val completed = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    private val keys = java.util.concurrent.ConcurrentHashMap<Int, MutableList<ByteArray>>()
    @Volatile private var failure: String? = null
    val relayed = AtomicLong()
    /** Время виртуальных узлов в серии: от последнего сообщения телефона до ответа ему; вычисления узлов. */
    @Volatile private var lastPhoneNs = 0L
    private val reactNs = AtomicLong(); private val reacts = AtomicLong(); private val busyNs = AtomicLong()

    private fun write(type: Char, data: ByteArray) = synchronized(out) { NetCal.writeFrame(out, type, data); out.flush() }

    /** Кадр C: «номер вид n узел» или «вид n узел». */
    fun configure(text: String) {
        val p0 = text.trim().split(" ")
        val p = if (p0.size >= 4) p0 else listOf("0") + p0
        val id = p[0].toInt(); val kind = ProtocolKind.valueOf(p[1]); val n = p[2].toInt(); val phone = p[3].toInt()
        if (active != null && cfgs[id] === active) stop()
        ru.spbpu.fanet.core.proto.SignedDhProtocol.tsWindowMs = Long.MAX_VALUE / 4
        val setups = TrustedCenter.generate(n)
        val saved = Counters.enabled; Counters.enabled = false
        val protos = try { setups.filter { it.id != phone }.associate { it.id to createProtocol(kind, it) } } finally { Counters.enabled = saved }
        val delayMs = p0.getOrNull(4)?.toLongOrNull() ?: 0L
        cfgs[id] = Cfg(kind, n, phone, protos, (0..n).filter { it != phone }.associateWith { LinkedBlockingQueue<Frame>() }, delayMs * 1_000_000)
        write('P', SetupCodec.encode(setups[phone]))
        // В журнал — ничего: настройку и итог серии сообщает телефон
    }

    fun onMessage(m: ProtoRun.RMsg) {
        lastPhoneNs = System.nanoTime()
        relayed.incrementAndGet()
        val c = active ?: return
        for (t in m.to) c.queues[t]?.put(Frame(m.from, m.type, m.payload))
    }

    private inner class Endpoint(val c: Cfg, id: Int) : BufferedTransport(id) {
        var waitNs = 0L
        override fun deliver(to: Int, f: Frame) {
            if (to == c.phone) {
                // Ответ телефону — через c.delayNs (ожидание вращением: Thread.sleep на Windows — шаг до 15 мс)
                if (c.delayNs > 0) { val until = System.nanoTime() + c.delayNs; while (System.nanoTime() < until && !cancel) Thread.yield() }
                val l = lastPhoneNs
                if (l > 0) { reactNs.addAndGet(System.nanoTime() - l); reacts.incrementAndGet() }
                write('R', ProtoRun.encodeR(f.from, listOf(to), f.type, f.payload)); relayed.incrementAndGet()
            }
            else c.queues.getValue(to).put(f)
        }
        override fun nextFrame(): Frame {
            val t0 = System.nanoTime()
            try {
                while (true) {
                    if (cancel) throw Cancelled()
                    c.queues.getValue(self).poll(100, TimeUnit.MILLISECONDS)?.let { return it }
                }
            } finally { waitNs += System.nanoTime() - t0 }
        }
    }

    /** Кадр O: номер блока и номер настройки. */
    fun open(payload: ByteArray, len: Int) {
        val bb = ByteBuffer.wrap(payload, 0, len)
        val block = bb.int; val id = if (len >= 8) bb.int else 0
        stop()
        val c = cfgs[id] ?: run { log("ОШИБКА: настройка $id не задана"); return }
        cancel = false; failure = null
        c.queues.values.forEach { it.clear() }
        completed.clear(); keys.clear()
        reactNs.set(0); reacts.set(0); busyNs.set(0); lastPhoneNs = 0L
        active = c
        val phone = c.phone
        threads = c.protos.map { (id, proto) ->
            completed[id] = 0; keys[id] = java.util.Collections.synchronizedList(ArrayList())
            Thread({
                val ep = Endpoint(c, id); val rnd = SecureRandom(); var r = 0
                val t0 = System.nanoTime()
                try {
                    while (!cancel) {
                        val k = proto.run(TaggedTransport(ep, ProtoRun.tag(block, r)), rnd)
                        keys.getValue(id).add(k[phone] ?: ByteArray(0))
                        r++; completed[id] = r
                    }
                } catch (_: Cancelled) {
                } catch (t: Throwable) { failure = "узел $id: ${t.message ?: t.javaClass.simpleName}"; log("ОШИБКА в виртуальном узле $id: $t") }
                busyNs.addAndGet(maxOf(0L, System.nanoTime() - t0 - ep.waitNs))
            }, "virtual-$id").apply { isDaemon = true; start() }
        }
    }

    fun end(block: Int, runs: Int) {
        val t0 = System.currentTimeMillis()
        while (failure == null && System.currentTimeMillis() - t0 < 10_000 && completed.values.any { it < runs }) Thread.sleep(10)
        stop()
        val c = active
        val ans = when {
            c == null -> "err настройка не задана"
            failure != null -> "err $failure"
            completed.values.any { it < runs } -> "err виртуальные узлы не завершили $runs выполнений"
            else -> {
                val d = ProtoPhone.KeyDigest()
                for (r in 0 until runs) d.add(ProtoRun.partners(c.n, c.phone).associateWith { keys.getValue(it)[r] })
                "ok ${d.hex()} $runs"
            }
        }
        write('A', ans.toByteArray(Charsets.UTF_8))
        write('T', "t ${reactNs.get()} ${reacts.get()} ${busyNs.get()}".toByteArray(Charsets.UTF_8))
        // В журнал — только ошибка; совпадение ключей проверяет телефон и сообщает в итоге серии
        if (!ans.startsWith("ok")) log("ОШИБКА в серии: ${ans.removePrefix("err ")}")
    }

    fun stop() {
        cancel = true
        threads.forEach { it.join(5000) }
        threads = emptyList()
    }

}
