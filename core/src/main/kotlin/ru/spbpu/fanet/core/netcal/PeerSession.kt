package ru.spbpu.fanet.core.netcal

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Работа ноутбука с одним телефоном (калибровка или прогон протоколов) после установки соединения: одна программа ноутбука
 * обслуживает сразу несколько телефонов. Кто к кому подключился и кто
 * прислал приветствие — забота вызывающего; здесь — кадры телефона: этапы и итоги (L), источник и приём данных
 * (S/X/D), эхо (M, N), журнал (G), архив отчётов (F), прогон протоколов (C/R/O/W), конец (Q).
 *
 * logFile — полный журнал этого телефона (его отправляют телефону по запросу G); dir — куда сохранять архивы отчётов.
 */
class PeerSession(private val sock: Socket, private val out: DataOutputStream, private val logFile: File?,
                  private val dir: File, private val sink: Sink) {
    interface Sink {
        /** Строка-итог (этап, результат) — в журнал и в окно. */
        fun log(s: String)
        /** Текущий этап раз в секунду: название (пусто — этапа нет), сколько секунд идёт, темп обмена. */
        fun status(stage: String, sec: Double, rate: String)
        /** Архив отчётов телефона сохранён. */
        fun zipSaved(f: File)
        /** Примерное оставшееся время калибровки по оценке телефона, с. */
        fun eta(sec: Double) {}
    }

    fun run() {
        val inp = DataInputStream(BufferedInputStream(sock.getInputStream(), 1 shl 17))
        sock.soTimeout = 0
        val buf = ByteArray(NetCal.CHUNK)
        val chunk = ByteArray(NetCal.CHUNK) { (it * 3).toByte() }
        val sourceStop = AtomicBoolean(false)
        var source: Thread? = null
        var protoHost: ru.spbpu.fanet.core.protorun.ProtoHost? = null
        val rx = AtomicLong(); val tx = AtomicLong(); val nMsg = AtomicLong()
        val done = AtomicBoolean(false)
        // Этап задаёт телефон кадром L с «~» в начале; итог этапа телефон присылает обычной строкой L
        val st = object {
            var name = ""; var seg = System.nanoTime(); var quiet = false
            var last = seg; var r0 = 0L; var t0 = 0L; var m0 = 0L; var p0 = 0L; var rate = ""
        }
        fun tick() = synchronized(st) {
            val now = System.nanoTime(); val sec = (now - st.last) / 1e9
            val r = rx.get(); val t = tx.get(); val m = nMsg.get(); val p = protoHost?.relayed?.get() ?: 0L
            if (sec >= 0.5) {
                val parts = ArrayList<String>()
                if (r > st.r0) parts.add("от телефона %.1f Мбит/с".format((r - st.r0) * 8 / sec / 1e6))
                if (t > st.t0) parts.add("на телефон %.1f Мбит/с".format((t - st.t0) * 8 / sec / 1e6))
                if (m > st.m0) parts.add("%.0f обменов/с".format((m - st.m0) / sec))
                if (p > st.p0) parts.add("%.0f сообщ./с".format((p - st.p0) / sec))
                st.rate = if (st.quiet) "" else if (parts.isEmpty()) "обмена нет" else parts.joinToString(", ")
                st.last = now; st.r0 = r; st.t0 = t; st.m0 = m; st.p0 = p
            }
            sink.status(st.name, (now - st.seg) / 1e9, st.rate)
        }
        val status = Thread {
            while (!done.get()) {
                try { Thread.sleep(1000) } catch (_: InterruptedException) { break }
                if (!done.get()) tick()
            }
        }.apply { isDaemon = true; start() }
        try {
            while (true) {
                val (t, len) = NetCal.readFrame(inp, buf)
                when (t) {
                    'D' -> rx.addAndGet(len.toLong())
                    'L' -> {
                        val text = String(buf, 0, len, Charsets.UTF_8)
                        if (text.startsWith("~~eta ")) text.removePrefix("~~eta ").trim().toDoubleOrNull()?.let { sink.eta(it) }
                        else if (text.startsWith("~")) synchronized(st) { st.name = text.substring(1); st.seg = System.nanoTime(); st.rate = "" }
                        else {
                            // Строка верхнего уровня (цикл, итог замера) — прежний этап кончился
                            if (!text.startsWith(" ")) synchronized(st) { st.name = ""; sink.status("", 0.0, "") }
                            sink.log(text)
                        }
                    }
                    'V' -> synchronized(st) { st.quiet = String(buf, 0, len, Charsets.UTF_8) == "quiet"; st.rate = "" }
                    'S' -> {
                        sourceStop.set(false)
                        source = Thread {
                            try { while (!sourceStop.get()) { synchronized(out) { NetCal.writeFrame(out, 'D', chunk) }; tx.addAndGet(chunk.size.toLong()) } }
                            catch (_: Exception) {}
                        }.apply { start() }
                    }
                    'X' -> { sourceStop.set(true); source?.join(); source = null
                        synchronized(out) { NetCal.writeFrame(out, 'E', ByteArray(0)); out.flush() } }
                    'M' -> { synchronized(out) { NetCal.writeFrame(out, 'M', buf, len); out.flush() }; nMsg.incrementAndGet() }
                    // Ответ с задержкой: ожидание по часам с занятым циклом (Thread.sleep в Windows неточен)
                    // Опыт «хвосты»: задержка (8 Б, мс) и размер ответа (4 Б); ответ W нужного размера, первые 8 Б — ожидание, нс
                    'W' -> {
                        val bb = java.nio.ByteBuffer.wrap(buf, 0, len)
                        val gapNs = bb.long * 1_000_000L; val rep = maxOf(16, minOf(65_000, bb.int))
                        val t0 = System.nanoTime()
                        Thread {
                            while (System.nanoTime() - t0 < gapNs - 2_000_000) Thread.sleep(1)
                            while (System.nanoTime() - t0 < gapNs) Thread.yield()
                            val ans = ByteArray(rep); java.nio.ByteBuffer.wrap(ans).putLong(System.nanoTime() - t0)
                            synchronized(out) { NetCal.writeFrame(out, 'W', ans); out.flush() }
                        }.apply { isDaemon = true; start() }
                        nMsg.incrementAndGet()
                    }
                    'N' -> {
                        val gapNs = java.nio.ByteBuffer.wrap(buf, 0, len).long * 1_000_000L
                        val t0 = System.nanoTime()
                        Thread {
                            while (System.nanoTime() - t0 < gapNs - 2_000_000) Thread.sleep(1)
                            while (System.nanoTime() - t0 < gapNs) Thread.yield()
                            val waited = System.nanoTime() - t0
                            synchronized(out) { NetCal.writeFrame(out, 'N', java.nio.ByteBuffer.allocate(8).putLong(waited).array()); out.flush() }
                        }.apply { isDaemon = true; start() }
                        nMsg.incrementAndGet()
                    }
                    'G' -> {
                        sink.log("Телефон запросил журнал ноутбука — отправляю (он попадёт в архив отчётов телефона).")
                        val data = try { logFile?.readBytes() } catch (_: Exception) { null } ?: ByteArray(0)
                        synchronized(out) { NetCal.sendFile(out, logFile?.name ?: "fanet-peer.log", data) }
                    }
                    'F' -> {
                        val f = NetCal.readFileBody(inp, buf, buf.copyOf(len))
                        val ans = if (!f.ok) {
                            sink.log("Файл ${f.name} принят с ошибкой (не совпали размер или контрольная сумма) — не сохранён.")
                            "ошибка: файл повреждён при передаче"
                        } else try {
                            val target = uniqueFile(dir, NetCal.safeName(f.name))
                            target.writeBytes(f.data)
                            sink.log("Архив отчётов сохранён: ${target.path} (%.1f КБ, контрольная сумма совпала)".format(f.data.size / 1024.0))
                            sink.zipSaved(target)
                            "ok"
                        } catch (e: Exception) { sink.log("Не удалось сохранить ${f.name}: ${e.message}"); "ошибка: ${e.message}" }
                        synchronized(out) { NetCal.writeFrame(out, 'K', ans.toByteArray(Charsets.UTF_8)); out.flush() }
                    }
                    'C' -> {
                        val h = protoHost ?: ru.spbpu.fanet.core.protorun.ProtoHost(out) { sink.log(it) }.also { protoHost = it }
                        h.configure(String(buf, 0, len, Charsets.UTF_8))
                    }
                    'R' -> protoHost?.onMessage(ru.spbpu.fanet.core.protorun.ProtoRun.decodeR(buf, len))
                    'O' -> protoHost?.open(buf, len)
                    'W' -> { val bb = java.nio.ByteBuffer.wrap(buf, 0, len); protoHost?.end(bb.int, bb.int) }
                    // Очередь калибровки радиомодуля — один телефон за раз (потоки не делят канал)
                    'T' -> {
                        val q = String(buf, 0, len, Charsets.UTF_8).trim()
                        if (q == "release") RadioQueue.release(this)
                        else { val a = RadioQueue.ahead(this); synchronized(out) { NetCal.writeFrame(out, 'T', a.toString().toByteArray(Charsets.UTF_8)); out.flush() } }
                    }
                    'Q' -> break
                }
            }
            sink.log("Телефон завершил работу.")
        } catch (e: java.io.EOFException) {
            sink.log("Телефон закрыл соединение.")
        } catch (e: Exception) {
            sink.log("Связь с телефоном прервана: ${e.message}")
        }
        RadioQueue.release(this)
        protoHost?.stop()
        done.set(true); status.interrupt()
        sourceStop.set(true)
        sink.status("", 0.0, "")
        val relayed = protoHost?.relayed?.get() ?: 0L
        sink.log(if (relayed > 0) "Завершено: сообщений протокола переслано %d, обменов эхо %d".format(relayed, nMsg.get())
            else "Завершено: принято %.1f МБ, передано %.1f МБ, сообщений %d".format(rx.get() / 1e6, tx.get() / 1e6, nMsg.get()))
        try { sock.close() } catch (_: Exception) {}
    }

    /**
     * очередь калибровки радиомодуля — общая для всех телефонов программы. Первый спросивший получает очередь,
     * остальные ждут в порядке первого вопроса. Очередь освобождается кадром T «release», при обрыве связи и через
     * 20 мин без освобождения (зависший телефон не держит остальных).
     */
    object RadioQueue {
        private val waiting = ArrayList<Any>(); private var holder: Any? = null; private var since = 0L
        private val seen = HashMap<Any, Long>()
        @Synchronized fun ahead(who: Any): Int {
            val now = System.nanoTime()
            seen[who] = now
            if (holder != null && holder !== who && now - since > 20 * 60_000_000_000L) holder = null
            // Ждущие, которые давно не спрашивали (телефон отключился), — из очереди
            waiting.removeAll { it !== who && now - (seen[it] ?: 0L) > 10_000_000_000L }
            if (holder === who) return 0
            if (who !in waiting) waiting.add(who)
            if (holder == null && waiting.first() === who) { waiting.removeAt(0); holder = who; since = now; return 0 }
            return waiting.indexOf(who) + (if (holder != null) 1 else 0)
        }
        @Synchronized fun release(who: Any) { if (holder === who) holder = null; waiting.remove(who); seen.remove(who) }
    }

    companion object {
        /** Имя без совпадений: «x.zip», иначе «x_1.zip», «x_2.zip», … */
        fun uniqueFile(dir: File, name: String): File {
            dir.mkdirs()
            var target = File(dir, name); var k = 1
            while (target.exists()) { target = File(dir, name.substringBeforeLast('.') + "_$k." + name.substringAfterLast('.', "zip")); k++ }
            return target
        }
    }
}
