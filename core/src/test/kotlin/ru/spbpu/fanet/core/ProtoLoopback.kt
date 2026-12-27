package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.net.TaggedTransport
import ru.spbpu.fanet.core.netcal.NetCal
import ru.spbpu.fanet.core.proto.Model
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.SignedDhProtocol
import ru.spbpu.fanet.core.proto.createProtocol
import ru.spbpu.fanet.core.protorun.ProtoPhone
import ru.spbpu.fanet.core.protorun.ProtoRun
import java.io.DataInputStream
import java.net.ServerSocket
import java.security.SecureRandom

/**
 * Прогон протоколов на одном компьютере: сторона телефона (ProtoPhone) и программа ноутбука (NetPeer)
 * через localhost. Для каждого протокола и роли: настройка, прогон с подсчётом (сверка с моделью),
 * серия выполнений 1,5 с и сверка контрольных сумм ключей.
 * Аргумент "jvm" — запустить NetPeer в этом же процессе.
 */
object ProtoLoopback {
    @JvmStatic fun main(args: Array<String>) {
        val server = ServerSocket(NetCal.PORT)
        if (args.firstOrNull() == "jvm") Thread { ru.spbpu.fanet.core.netcal.NetPeer.main(arrayOf("127.0.0.1")) }.start()
        val s = server.accept()
        val hello = DataInputStream(s.getInputStream()).let { val t = it.readUnsignedByte(); val l = it.readInt(); ByteArray(l).also { b -> it.readFully(b) }; t }
        check(hello == 'H'.code)
        val ph = ProtoPhone(s); ph.start()
        SignedDhProtocol.tsWindowMs = Long.MAX_VALUE / 4
        var ok = true; var block = 0
        val cases = listOf(ProtocolKind.GROUP to 0, ProtocolKind.GROUP to 1, ProtocolKind.PAIRWISE to 0, ProtocolKind.PAIRWISE to 1, ProtocolKind.PAIRWISE_INV to 0, ProtocolKind.PAIRWISE_INV to 1,
            ProtocolKind.DH25519 to 0, ProtocolKind.DH25519 to 1, ProtocolKind.DHP256 to 0, ProtocolKind.DHP256 to 1)
        // Все настройки готовятся заранее (как), затем серии чередуются между настройками
        class Item(val cfg: Int, val kind: ProtocolKind, val n: Int, val self: Int, val proto: ru.spbpu.fanet.core.proto.KeyProtocol)
        val items = ArrayList<Item>(); var cfg = 0
        for ((kind, self) in cases) for (n in listOf(1, 4)) {
            cfg++
            ph.label("настройка $cfg: ${kind.name} n=$n узел $self")
            Counters.enabled = false
            items.add(Item(cfg, kind, n, self, createProtocol(kind, ph.configure(cfg, kind, n, self))))
        }
        val rnd = SecureRandom()
        for (round in 0 until 2) for (it in (if (round == 0) items else items.reversed())) {
            val net = ph.transport(it.self) { false }
            // Прогон с подсчётом (в первом проходе) или серия 0,5 с
            block++; ph.openBlock(block, it.cfg)
            val c = Counters(); val counting = round == 0
            if (counting) { Counters.bind(c); Counters.enabled = true }
            val d = ProtoPhone.KeyDigest(); var runs = 0
            val t0 = System.currentTimeMillis(); val w0 = ph.waitNs.get(); val ws0 = ph.waits.get()
            while (if (counting) runs < 3 else System.currentTimeMillis() - t0 < 500) { d.add(it.proto.run(TaggedTransport(net, ProtoRun.tag(block, runs)), rnd)); runs++ }
            Counters.enabled = false
            val a = ph.endBlock(block, runs)
            val keysOk = a == "ok ${d.hex()} $runs"
            // Время ноутбука (кадр T) и ожидание телефона
            val st = ph.peerStats()
            if (st == null) { ok = false; println("НЕТ КАДРА T") }
            val wall = (System.currentTimeMillis() - t0) / 1e3
            val timing = st?.let { " | ожидание %.1f мс/вып (%.1f раз), ноутбук: ответ %.2f мс, вычисления %.2f мс/вып".format(
                (ph.waitNs.get() - w0) / 1e6 / runs, (ph.waits.get() - ws0).toDouble() / runs, if (it[1] > 0) it[0] / 1e6 / it[1] else 0.0, it[2] / 1e6 / runs) } ?: ""
            var mism = emptyMap<String, Long>()
            if (counting) {
                val exp = Model.expected(it.kind, it.n, it.self == 0)
                val got = c.toMap().mapValues { v -> v.value / 3 } + mapOf("bits" to c.bits / 3, "msgs" to c.msgs / 3)
                mism = exp.filter { (k, v) -> it.kind != ProtocolKind.DH25519 && it.kind != ProtocolKind.DHP256 && k != "C" && got[k] != v }
            }
            ok = ok && keysOk && mism.isEmpty()
            println("%s настройка %2d %-8s n=%-2d узел %s: выполнений %5d, ключи %s%s".format(if (counting) "подсчёт" else "серия  ", it.cfg, it.kind.name, it.n,
                if (it.self == 0) "Z " else "Y1", runs, if (keysOk) "совпали" else "НЕ СОВПАЛИ ($a)",
                if (counting) (if (mism.isEmpty()) ", счётчики = модель" else ", счётчики ≠ модель $mism") else timing))
        }
        // Время обмена после паузы
        for (g in listOf(0L, 10L, 50L)) {
            val up = ph.echo(g, 5); val down = ph.delayedEcho(g, 5)
            println("пауза $g мс: отправка %s мс, приём %s мс".format(up.map { "%.2f".format(it * 1e3) }, down.map { "%.2f".format(it * 1e3) }))
            if (up.size != 5 || down.size != 5) ok = false
        }
        val lg = ph.requestPeerLog()
        println("журнал ноутбука: ${lg?.data?.size} байт")
        ph.close(); server.close()
        println(if (ok && ph.error == null) "PROTO LOOPBACK OK" else "PROTO LOOPBACK FAILED")
        System.exit(0)
    }
}
