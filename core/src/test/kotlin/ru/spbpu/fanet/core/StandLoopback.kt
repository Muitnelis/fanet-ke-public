package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.net.TaggedTransport
import ru.spbpu.fanet.core.netcal.NetCal
import ru.spbpu.fanet.core.netcal.StandHub
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.SetupCodec
import ru.spbpu.fanet.core.proto.SignedDhProtocol
import ru.spbpu.fanet.core.proto.createProtocol
import ru.spbpu.fanet.core.protorun.Cancelled
import ru.spbpu.fanet.core.protorun.ProtoPhone
import ru.spbpu.fanet.core.protorun.ProtoRun
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Стенд из телефонов на одном компьютере: три «телефона» (ведущий Z и два участника) и координатор StandHub.
 * Ведущий задаёт настройки пяти протоколов (n = 2) и серии, как ProtoSession; участники — как StandFollower
 * (серия по O, конец по W после того же числа выполнений). Проверяется: ключи всех узлов совпадают, ответы участников
 * доходят до ведущего, сообщения протокола пересылаются между телефонами, отметки простоя и конец замера доходят.
 */
object StandLoopback {
    @JvmStatic fun main(args: Array<String>) {
        SignedDhProtocol.tsWindowMs = Long.MAX_VALUE / 4
        val k = 3
        val listen = args.firstOrNull() == "listen"
        val phones: List<ProtoPhone>
        val hub: Thread
        if (!listen) {
            val servers = (0 until k).map { ServerSocket(0) }
            hub = Thread { StandHub.main(servers.map { "127.0.0.1:${it.localPort}" }) }.apply { start() }
            phones = servers.map { srv ->
                val s = srv.accept(); val inp = java.io.DataInputStream(s.getInputStream())
                val t = inp.readUnsignedByte().toChar(); val len = inp.readInt(); val b = ByteArray(len); inp.readFully(b)
                check(t == 'H' && String(b) == NetCal.HELLO)
                ProtoPhone(s).also { it.start() }
            }
        } else {
            // Ноутбук ждёт k телефонов, телефоны подключаются сами (участник, ведущий, участник — порядок любой)
            hub = Thread { StandHub.main(listOf("$k")) }.apply { start() }
            fun connect(role: String): ProtoPhone {
                var s = java.net.Socket()
                for (i in 0 until 50) { try { s.connect(java.net.InetSocketAddress("127.0.0.1", NetCal.PORT), 1000); break } catch (_: Exception) { s = java.net.Socket(); Thread.sleep(100) } }
                val out = java.io.DataOutputStream(s.getOutputStream())
                NetCal.writeFrame(out, 'Q', "$role Тестовый телефон".toByteArray()); out.flush()
                val inp = java.io.DataInputStream(s.getInputStream())
                val t = inp.readUnsignedByte().toChar(); val len = inp.readInt(); val b = ByteArray(len); inp.readFully(b)
                check(t == 'H' && String(b) == NetCal.HELLO)
                return ProtoPhone(s).also { it.start() }
            }
            val y1 = connect("Y"); val z = connect("Z"); val y2 = connect("Y")
            phones = listOf(z, y1, y2)
        }
        var ok = true
        val idleMarks = java.util.concurrent.atomic.AtomicInteger()
        // Участники
        val followers = (1 until k).map { j ->
            Thread {
                val ph = phones[j]
                val role = ph.standRole(5000)!!
                check(role[0] == "follower" && role[1].toInt() == j)
                val protos = HashMap<Int, ru.spbpu.fanet.core.proto.KeyProtocol>()
                val rnd = SecureRandom()
                while (true) {
                    val (t, d) = ph.cmds.take()
                    when (t) {
                        'Y' -> { val bb = ByteBuffer.wrap(d); val hl = bb.int; val head = ByteArray(hl); bb.get(head); val body = ByteArray(bb.remaining()); bb.get(body)
                            val p = String(head).split(" "); protos[p[0].toInt()] = createProtocol(ProtocolKind.valueOf(p[1]), SetupCodec.decode(body)) }
                        'O' -> {
                            val bb = ByteBuffer.wrap(d); val b = bb.int; val cfg = bb.int
                            var r = 0; var target = Int.MAX_VALUE; var stop = false
                            val net = ph.transport(j) {
                                ph.cmds.peek()?.let { c -> if (c.first == 'W') { ph.cmds.poll(); stop = true; target = ByteBuffer.wrap(c.second, 4, 4).int } }
                                stop && r >= target }
                            val dg = ProtoPhone.KeyDigest()
                            while (!(stop && r >= target)) {
                                val keys = try { protos.getValue(cfg).run(TaggedTransport(net, ProtoRun.tag(b, r)), rnd) } catch (_: Cancelled) { break }
                                dg.add(mapOf(0 to keys[0]!!)); r++
                                ph.cmds.peek()?.let { c -> if (c.first == 'W') { ph.cmds.poll(); stop = true; target = ByteBuffer.wrap(c.second, 4, 4).int } }
                            }
                            ph.send('A', "f $j $r ${dg.hex()}".toByteArray())
                        }
                        'I' -> idleMarks.incrementAndGet()
                        'U' -> break
                    }
                }
                ph.close()
            }.apply { start() }
        }
        // Ведущий
        val ph = phones[0]
        val role = ph.standRole(5000)!!
        check(role[0] == "stand" && role[1].toInt() == k)
        // Проба стенда — сообщение каждому участнику через ноутбук и ответ
        for (y in 1 until k) { val d = ph.standPing(y, 2, 5); check(d.size == 5) { "проба стенда: нет ответа от Y$y" }
            println("проба стенда Y$y: %.3f мс".format(d.sorted()[2] * 1e3))
            val b = ph.standBurst(y, 10); check(b != null) { "пачка пробы: нет ответов от Y$y" }; println("пачка Y$y: %.3f мс".format(b!! * 1e3)) }
        val rnd = SecureRandom()
        var block = 0
        for ((ci, kind) in ProtocolKind.values().withIndex()) {
            val proto = createProtocol(kind, ph.configure(ci + 1, kind, k - 1, 0))
            for (rep in 0 until 2) {
                ph.send('I', "idle_start -1".toByteArray()); ph.send('I', "idle_end -1".toByteArray())
                val b = ++block
                ph.openBlock(b, ci + 1, rep == 0)
                val net = ph.transport(0) { false }
                val dp = HashMap<Int, ProtoPhone.KeyDigest>(); var r = 0
                val t0 = System.currentTimeMillis()
                while (System.currentTimeMillis() - t0 < 300) {
                    val keys = proto.run(TaggedTransport(net, ProtoRun.tag(b, r)), rnd)
                    for ((p, kk) in keys) dp.getOrPut(p) { ProtoPhone.KeyDigest() }.add(mapOf(0 to kk)); r++
                }
                val ans = ph.endBlock(b, r)!!.trim().split(" ")
                val good = ans[0] == "stand" && (0 until k - 1).all { i -> ans[1 + 2 * i] == r.toString() && ans[2 + 2 * i] == dp[i + 1]!!.hex() }
                println("%-13s серия %2d: выполнений %4d, участники %s — %s".format(kind, b, r, ans.drop(1).chunked(2).joinToString { it[0] }, if (good) "ключи совпали" else "НЕ СОВПАЛИ"))
                if (!good) ok = false
            }
        }
        ph.send('U', ByteArray(0)); ph.close()
        followers.forEach { it.join(10_000) }
        hub.join(15_000)
        if (idleMarks.get() != (k - 1) * 2 * 2 * ProtocolKind.values().size) { println("отметок простоя у участников: ${idleMarks.get()}"); ok = false }
        println(if (ok) "STAND LOOPBACK OK" else "STAND LOOPBACK FAILED")
        if (!ok) kotlin.system.exitProcess(1)
    }
}
