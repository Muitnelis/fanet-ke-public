package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.netcal.NetCal
import ru.spbpu.fanet.core.netcal.NetCalPhone
import java.net.ServerSocket

/**
 * Шаблоны калибровки радиомодуля через настоящий обмен с программой для ноутбука на этом компьютере:
 * шаблоны идут подряд без перерыва (как в калибровке), число пачек за 3 с должно соответствовать периоду.
 */
object RadioPatternLoopback {
    @JvmStatic fun main(args: Array<String>) {
        val srv = ServerSocket(0)
        // Программа ноутбука подключается к телефону: здесь «телефон» — сервер, «ноутбук» — эхо в отдельном потоке
        val echo = Thread {
            val s = java.net.Socket("127.0.0.1", srv.localPort); s.tcpNoDelay = true; val inp = java.io.DataInputStream(java.io.BufferedInputStream(s.getInputStream()))
            val out = java.io.DataOutputStream(java.io.BufferedOutputStream(s.getOutputStream()))
            NetCal.writeFrame(out, 'H', NetCal.HELLO.toByteArray()); out.flush()
            val buf = ByteArray(1 shl 20)
            try { while (true) { val (t, len) = NetCal.readFrame(inp, buf); if (t == 'M') { NetCal.writeFrame(out, 'M', buf, len); out.flush() } } } catch (_: Exception) {}
        }.apply { isDaemon = true; start() }
        val sock = srv.accept()
        val inp = java.io.DataInputStream(sock.getInputStream())
        inp.readUnsignedByte(); val len = inp.readInt(); inp.readFully(ByteArray(len))
        val ph = NetCalPhone(sock); ph.start()
        var ok = true
        for ((k, period, expect) in listOf(Triple(1, 0L, -1), Triple(1, 20L, 150), Triple(1, 100L, 30), Triple(1, 150L, 20), Triple(1, 500L, 6), Triple(4, 1000L, 3),
                Triple(-4, 1000L, 3), Triple(-4, 0L, -1))) {
            // K < 0 — пакет без ожидания ответа: |k| сообщений подряд, затем ответы
            ph.patK = Math.abs(k); ph.patSize = 72; ph.patGapMs = if (k < 0) -1 else 0; ph.patPeriodMs = period
            val m0 = ph.msgs.get()
            val n0 = ph.bursts.get(); ph.mode = 5
            Thread.sleep(3000)
            val n = ph.bursts.get() - n0
            val good = (expect < 0 && n > 100 || expect >= 0 && Math.abs(n - expect) <= maxOf(2, expect / 10)) &&
                ph.msgs.get() - m0 >= 2L * Math.abs(k) * (n - 1)
            println("шаблон $k × 72 Б, период $period мс: пакетов за 3 с $n (ожидается ${if (expect < 0) "много" else expect}) ${if (good) "верно" else "НЕВЕРНО"}")
            if (!good) ok = false
        }
        ph.mode = 0
        println(if (ok) "RADIO PATTERN LOOPBACK OK" else "RADIO PATTERN LOOPBACK FAILED")
        kotlin.system.exitProcess(if (ok) 0 else 1)
    }
}
