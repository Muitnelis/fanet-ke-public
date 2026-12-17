package ru.spbpu.fanet.core.protorun

import ru.spbpu.fanet.core.Counters
import ru.spbpu.fanet.core.net.TaggedTransport
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.createProtocol
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.security.SecureRandom

/**
 * Работа программы на сообщение: время, которое узел тратит на каждое сообщение сверх вычислений протокола —
 * упаковка, передача между потоками, запись в сокет и приём. Оно составляет десятые доли миллисекунды на сообщение
 * и не входит в пустой протокол: ν калибруется пустым протоколом в памяти, без сети.
 *
 * Замер: на самом телефоне партнёр (программа ноутбука, NetPeer) запускается в этом же процессе и соединяется через
 * петлю 127.0.0.1; узел Z парного протокола (n = 1) выполняется через настоящий сетевой стек (ProtoPhone). Собственное
 * время выполнения — длительность минус ожидание сообщения партнёра; на сообщение — делённое на 2 (отправка и приём).
 * Вычисления парного протокола (4 M + 6 A) в него входят — это меньше 5 % у всех телефонов стенда.
 */
object MsgCost {
    class Result(val perMsgSec: Double, val runs: Int)

    fun measure(warmupMs: Long = 1500, measureMs: Long = 4000): Result {
        // Явно 127.0.0.1 — на Android getLoopbackAddress() даёт ::1, а партнёр подключается к 127.0.0.1
        //
        val lo = InetAddress.getByName("127.0.0.1")
        val server = ServerSocket(0, 1, lo)
        server.soTimeout = 8_000
        val peer = Thread({ try { ru.spbpu.fanet.core.netcal.NetPeer.runLocal(server.localPort) } catch (_: Throwable) {} }, "msgcost-peer")
        peer.isDaemon = true; peer.start()
        val s = server.accept()
        val inp = DataInputStream(s.getInputStream())
        check(inp.readUnsignedByte() == 'H'.code); inp.readFully(ByteArray(inp.readInt()))
        val ph = ProtoPhone(s); ph.start()
        val saved = Counters.enabled
        Counters.enabled = false
        try {
            val proto = createProtocol(ProtocolKind.PAIRWISE, ph.configure(1, ProtocolKind.PAIRWISE, 1, 0))
            val net = ph.transport(0) { false }
            val rnd = SecureRandom()
            var block = 0
            fun series(ms: Long): Triple<Long, Long, Int> {
                block++; ph.openBlock(block, 1)
                var runs = 0; var busy = 0L; val w0 = ph.waitAllNs.get(); val t0 = System.currentTimeMillis()
                while (System.currentTimeMillis() - t0 < ms) {
                    val tr = System.nanoTime()
                    proto.run(TaggedTransport(net, ProtoRun.tag(block, runs)), rnd)
                    busy += System.nanoTime() - tr; runs++
                }
                ph.endBlock(block, runs)
                return Triple(busy, ph.waitAllNs.get() - w0, runs)
            }
            series(warmupMs)
            val (busy, wait, runs) = series(measureMs)
            return Result(maxOf(0L, busy - wait) / 1e9 / runs / 2.0, runs)
        } finally {
            Counters.enabled = saved
            try { ph.close() } catch (_: Exception) {}
            try { server.close() } catch (_: Exception) {}
        }
    }
}
