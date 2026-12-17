package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.MeterSample
import ru.spbpu.fanet.core.meter.NetCalibration
import java.util.Random
import kotlin.math.abs

/**
 * Проверка калибровки сети на синтетических показаниях с известным ответом:
 * простой 1 Вт (дрейф +0,1 Вт), передача +1,2 Вт при 80 Мбит/с (e_бит,пер = 15 нДж/бит),
 * приём +0,8 Вт при 100 Мбит/с (8 нДж/бит); сообщения по 72 байта подряд (150 обменов/с) и при 20, 10, 5, 2 обменах/с,
 * энергия сообщения по модели сеанса e(R) = e_с + P_р·min(1/R, τ/2): e_с = 0,3 мДж, P_р = 0,2 Вт, τ = 250 мс
 * (R — сообщений в секунду); шум ±40 мВт, ток раз в 350 мс; e_M = 0,4 мкДж.
 */
object NetCalibrationTest {
    @JvmStatic fun main(args: Array<String>) {
        val rnd = Random(2)
        val v = 3.8
        val kinds = listOf("idle", "send", "idle", "recv", "idle", "msgmax", "idle", "msg20", "idle", "msg10", "idle", "msg5", "idle", "msg2").let { c -> List(3) { c }.flatten() } + "idle"
        val blocks = ArrayList<CalBlock>()
        var t = 20_000L
        for (k in kinds) {
            val b = when (k) {
                "send" -> CalBlock(k, t, t + 15_000, bytesTx = 80_000_000L / 8 * 15)
                "recv" -> CalBlock(k, t, t + 15_000, bytesRx = 100_000_000L / 8 * 15)
                "msgmax" -> CalBlock(k, t, t + 15_000, bytesTx = 72L * 150 * 15, bytesRx = 72L * 150 * 15, msgs = 2L * 150 * 15)
                "msg20", "msg10", "msg5", "msg2" -> { val x = k.removePrefix("msg").toLong()
                    CalBlock(k, t, t + 15_000, bytesTx = 72L * x * 15, bytesRx = 72L * x * 15, msgs = 2L * x * 15) }
                else -> CalBlock(k, t, t + 15_000)
            }
            blocks.add(b); t += 15_000
        }
        val tEnd = t
        val eBitAvg = (15e-9 + 8e-9) / 2
        fun eMsg(rate: Double) = 0.3e-3 + 0.2 * minOf(1 / rate, 0.125)
        fun msgPower(x: Double) = 2 * x * eMsg(2 * x) + eBitAvg * 8 * 72 * 2 * x
        fun truePower(tt: Long): Double {
            val b = blocks.firstOrNull { tt in it.t0 until it.t1 }
            val base = 1.0 + 0.1 * tt / tEnd
            return base + when (b?.kind) { "send" -> 1.2; "recv" -> 0.8; "msg20", "msg10", "msg5", "msg2" -> msgPower(b.kind.removePrefix("msg").toDouble()); "msgmax" -> msgPower(150.0); else -> 0.0 }
        }
        val samples = ArrayList<MeterSample>()
        var cur = 0L; var tt = 0L
        while (tt < tEnd) {
            if (tt % 350 < 100) cur = -(Math.round((truePower(tt) + rnd.nextGaussian() * 0.04) / v * 1e6 / 781) * 781)
            samples.add(MeterSample(tt, "x", null, cur, 3800, true, false, 300)); tt += 100
        }
        val c = NetCalibration(samples, blocks, eM = 0.4e-6)
        print(c.summary())
        val e20 = eMsg(40.0); val e2 = eMsg(4.0)
        val f = c.session()!!
        val ok = c.valid && abs(c.eTx.mean!! / 15e-9 - 1) < 0.05 && abs(c.eRx.mean!! / 8e-9 - 1) < 0.05 &&
            abs(c.eMsg20.mean!! / e20 - 1) < 0.15 && abs(c.eMsg2.mean!! / e2 - 1) < 0.3 && f.points.size == 5 &&
            abs(f.pR / 0.2 - 1) < 0.15 && abs(f.tau / 0.25 - 1) < 0.3 && abs(f.eC / 0.3e-3 - 1) < 0.5
        println("ожидалось: e_с = 300 мкДж, P_р = 200 мВт, τ = 250 мс")
        println("ожидалось: e_с(20) = %.1f мкДж, e_с(2) = %.1f мкДж".format(e20 * 1e6, e2 * 1e6))
        println(if (ok) "NET CALIBRATION TEST OK" else "NET CALIBRATION TEST FAILED")
        if (!ok) kotlin.system.exitProcess(1)
    }
}
