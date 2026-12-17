package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.netcal.NetCal
import ru.spbpu.fanet.core.netcal.NetCalPhone
import java.net.ServerSocket

/**
 * Проверка обмена калибровки сети на одном компьютере: телефонная сторона (сервер) и партнёр.
 * Аргумент: "jvm" — партнёр NetPeer в этом же процессе; иначе ждёт внешнего партнёра (python).
 */
object NetCalLoopback {
    @JvmStatic fun main(args: Array<String>) {
        val server = ServerSocket(NetCal.PORT)
        if (args.firstOrNull() == "jvm") Thread { ru.spbpu.fanet.core.netcal.NetPeer.main(arrayOf("127.0.0.1")) }.start()
        val ph = NetCalPhone.accept(server, 60_000)
        ph.start()
        fun run(mode: Int, ms: Long, rate: Double = 20.0): String {
            ph.msgRate = rate
            ph.label("~проверка: режим $mode, ${ms} мс")
            val tx0 = ph.bytesTx.get(); val rx0 = ph.bytesRx.get(); val m0 = ph.msgs.get()
            ph.mode = mode; Thread.sleep(ms); ph.mode = 0
            val tx = ph.bytesTx.get() - tx0; val rx = ph.bytesRx.get() - rx0; val m = ph.msgs.get() - m0
            ph.label("  режим $mode: итог")
            return "режим $mode: передано %.1f Мбит/с, принято %.1f Мбит/с, сообщений %d".format(tx * 8e-6 / (ms / 1000.0), rx * 8e-6 / (ms / 1000.0), m)
        }
        println(run(1, 1500)); Thread.sleep(300)
        println(run(2, 1500)); Thread.sleep(300)
        println(run(3, 2000, 20.0)); Thread.sleep(300)
        println(run(3, 2000, 2.0)); Thread.sleep(300)
        println(run(4, 2000)); Thread.sleep(500)      // Пачки
        ph.label("простой 6 с"); Thread.sleep(6000)
        val rtt = ph.rttNs.sorted(); println("время обмена: медиана %.2f мс".format(rtt[rtt.size / 2] / 1e6))
        ph.error?.let { println("ОШИБКА: $it") }
        ph.label("замер окончен"); ph.mode = 2; Thread.sleep(300)   // Остановка во время приёма
        ph.stopMeasuring()
        val lg = ph.requestPeerLog()
        println("журнал ноутбука: " + (lg?.let { "${it.name}, ${it.data.size} байт, целый: ${it.ok}" } ?: "не получен"))
        // Настоящий архив, как на телефоне: отчёт и неполная копия журнала ноутбука
        val bo = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bo).use { zo ->
            zo.putNextEntry(java.util.zip.ZipEntry("net_TEST.txt")); zo.write(ByteArray(300_000).also { java.util.Random(1).nextBytes(it) }); zo.closeEntry()
            zo.putNextEntry(java.util.zip.ZipEntry("net_TEST.peer.log")); zo.write(lg?.data ?: ByteArray(0)); zo.closeEntry()
        }
        val data = bo.toByteArray()
        val ans = ph.sendFile("fanetke_TEST_loopback.zip", data)
        println("архив на ноутбук: $ans")
        ph.stop(); server.close()
        Thread.sleep(3000)   // Ноутбук дописывает журнал в архив после завершения
        val saved = java.io.File("fanetke_TEST_loopback.zip")
        val names = java.util.zip.ZipFile(saved).use { z -> z.entries().toList().associate { it.name to z.getInputStream(it).readBytes() } }
        val full = names["net_TEST.peer.log"]
        val logInside = full != null && lg != null && full.size > lg.data.size && full.copyOf(lg.data.size).contentEquals(lg.data)
        val standalone = java.io.File(".").listFiles()!!.filter { it.name.startsWith("fanet-peer_") }
        println("в архиве: ${names.keys}; полный журнал внутри: $logInside; отдельных журналов: ${standalone.size}")
        val same = names["net_TEST.txt"]?.size == 300_000 && logInside && standalone.isEmpty()
        println(if (ph.error == null && lg?.ok == true && ans == "ok" && same) "LOOPBACK OK" else "LOOPBACK FAILED")
    }
}
