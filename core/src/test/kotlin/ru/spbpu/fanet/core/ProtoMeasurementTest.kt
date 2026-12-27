package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.Calib
import ru.spbpu.fanet.core.meter.CalibFromReports
import ru.spbpu.fanet.core.meter.MeterSample
import ru.spbpu.fanet.core.meter.ProtoMeasurement
import java.util.Random
import kotlin.math.abs

/**
 * Замер протокола на синтетических показаниях: простой 1 Вт с дрейфом, серия +0,25 Вт при 12,5 выполнения/с
 * (E = 20 мДж), шум ±40 мВт; счётчики c1–c3 в показаниях. Прогноз — по калибровке с известными величинами.
 * Плюс разбор калибровок из текстов отчётов (CalibFromReports).
 */
object ProtoMeasurementTest {
    @JvmStatic fun main(args: Array<String>) {
        val rnd = Random(3); val v = 3.8
        val kinds = List(4) { listOf("idle", "proto") }.flatten() + "idle"
        val blocks = ArrayList<CalBlock>(); var t = 20_000L
        for (k in kinds) { blocks.add(CalBlock(k, t, t + 15_000)); t += 15_000 }
        val tEnd = t
        fun inProto(tt: Long) = blocks.any { it.kind == "proto" && tt in it.t0 until it.t1 }
        val samples = ArrayList<MeterSample>()
        var cur = 0L; var tt = 0L; var runs = 0.0; var bits = 0.0; var msgs = 0.0
        while (tt < tEnd) {
            val p = 1.0 + 0.1 * tt / tEnd + (if (inProto(tt)) 0.25 else 0.0)
            if (tt % 350 < 100) cur = -(Math.round((p + rnd.nextGaussian() * 0.04) / v * 1e6 / 781) * 781)
            if (inProto(tt)) { runs += 1.25; bits += 1.25 * 3456; msgs += 1.25 * 4 }
            samples.add(MeterSample(tt, "x", null, cur, 3800, true, false, 300, runs.toLong(), bits.toLong(), msgs.toLong())); tt += 100
        }
        val perRun = mapOf("M" to 11500.0, "A" to 9500.0, "I" to 4.0, "bitsSent" to 1728.0, "bitsRecv" to 1728.0, "msgSent" to 2.0, "msgRecv" to 2.0)
        val cal = Calib(0.3e-6, 0.0235e-6, 33e-9, 19e-9, 4.6e-3, 22.2e-3)
        val m = ProtoMeasurement(samples, blocks, perRun, cal)
        print(m.summary("синтетика: E = 20 мДж"))
        val rep = listOf(
            "cpu_X_1.txt" to "e_M = 0,3048 ± 0,01 мкДж (среднее ± СКО по циклам; стандартная ошибка 1,4 %)\ne_A = 23,82 ± 0,25 нДж (стандартная ошибка 0,5 %)\nИТОГ: калибровка годная",
            "cpu_X_2.txt" to "e_M = 0,2952 ± 0,01 мкДж\ne_A = 23,20 ± 0,25 нДж\nИТОГ: калибровка годная",
            "net_X_1.txt" to "  ✓ Bluetooth: выключен\ne_бит, передача = 32,787 ± 3,618 нДж/бит (стандартная ошибка 6,4 %, учтено 3 из 3)\ne_бит, приём = 18,157 ± 0,434 нДж/бит (стандартная ошибка 1,4 %)\ne_с при 20 обменах/с = 4699,974 ± 51,471 мкДж (стандартная ошибка 0,6 %)\ne_с при 2 обменах/с = 20224,085 ± 1392,156 мкДж (стандартная ошибка 4,0 %)\nИТОГ: калибровка годная",
            "net_X_0.txt" to "e_бит, передача = 99 ± 1 нДж/бит\nИТОГ: калибровка годная",
            "net_X_2.txt" to "  ✓ Bluetooth: выключен\ne_бит, передача = 30 ± 1 нДж/бит\ne_бит, приём = 20 ± 1 нДж/бит\ne_с при 20 обменах/с = 4500 ± 1 мкДж (стандартная ошибка 5,0 %)\ne_с при 2 обменах/с = 9000 ± 1 мкДж (стандартная ошибка 44,5 %)\nИТОГ: калибровка годная",
        )
        val rep9 = rep + ("cpu_X_3.txt" to "e_M = 0,3000 ± 0,01 мкДж\ne_A = 23,51 ± 0,25 нДж\nκ_H256 = 2,51 по энергии ± 3 %; по времени 2,40; по (22) 24,8 — x\nκ_KE = 1,23e+02 по энергии ± 30 %; по времени 98,0; по (22) 2,38 — x\nν₀ = 12,3 умножений на выполнение; ν = 4,56 умножений на сообщение (по энергии); по времени ν₀ 10, ν 4\nИТОГ: калибровка годная")
        val c9 = CalibFromReports.from(rep9).calib!!
        val okOps = abs(c9.kappaE.getValue("H256") - 2.51) < 1e-9 && "KE" !in c9.kappaE && abs(c9.kappaT.getValue("KE") - 98.0) < 1e-9 &&
            abs(c9.nu0!! - 12.3) < 1e-9 && abs(c9.nu!! - 4.56) < 1e-9
        println("операции из отчёта: κ по энергии ${c9.kappaE}, по времени ${c9.kappaT}, ν₀ = ${c9.nu0}, ν = ${c9.nu}: ${if (okOps) "верно" else "НЕВЕРНО"}")
        val cr = CalibFromReports.from(rep)
        println(cr.description)
        val c = cr.calib!!
        val okCal = abs(c.eM - 0.3e-6) < 1e-9 && abs(c.eTx!! - 31.3935e-9) < 1e-12 && abs(c.eMsg20!! - 4.599987e-3) < 1e-8 && abs(c.eMsg2!! - 20.224085e-3) < 1e-8
        // Прогноз по модели сеанса: калибровка на пяти темпах по e(R) = e_с + P_р·min(1/R, τ/2), e_с = 0,3 мДж, P_р = 0,2 Вт, τ = 0,25 с
        fun e(r: Double) = 0.3e-3 + 0.2 * minOf(1 / r, 0.125)
        val cal5 = Calib(0.3e-6, 0.0235e-6, 33e-9, 19e-9, e(40.0), e(4.0), e(20.0), e(10.0), e(300.0), 300.0)
        val ms = ProtoMeasurement(samples, blocks, perRun, cal5)
        val pp = ms.prediction!!
        println("модель сеанса: τ = %.0f мс; сообщения %.2f мДж (ожид. 1,20), сеанс %.2f мДж (ожид. 0,2/12,5 = 16,0)".format(
            cal5.session!!.tau * 1e3, pp.msgsE!! * 1e3, pp.sessionE!! * 1e3))
        val okSess = abs(pp.msgsE!! / 1.2e-3 - 1) < 0.1 && abs(pp.sessionE!! / 16e-3 - 1) < 0.05
        val m1 = ProtoMeasurement(samples, blocks, perRun, cal5, periodMs = 1000)
        println("одиночные (период 1 с, время выполнения неизвестно): T_акт = %.0f мс (ожид. τ = 250)".format(m1.prediction!!.tAct!! * 1e3))
        // Прогон без радио: прогноз — только вычисления
        val m0 = ProtoMeasurement(samples, blocks, perRun, cal5, radio = false)
        val okOff = abs(m0.prediction!!.total!! - m0.prediction!!.comp) < 1e-12
        print(m0.summary("без радио"))
        // Длительность по частям, время по калибровке (A, Mp, ν), время обмена после паузы, теория для стенда
        val tb = blocks.map { b -> if (b.kind != "proto") b else CalBlock(b.kind, b.t0, b.t1, ops = 187, busyMs = 12_400, waitUs = 187L * 43_000, waits = 374,
            peerBusyUs = 187L * 1_500, peerReactUs = 374L * 1_000, peerReacts = 374) }
        val dh = mapOf("M" to 22841.0, "A" to 18632.0, "I" to 8.0, "Mq" to 8.0, "Aq" to 2.0, "H256" to 2.0, "H512" to 6.0, "C" to 14.0,
            "bitsSent" to 1728.0, "bitsRecv" to 1728.0, "msgSent" to 2.0, "msgRecv" to 2.0)
        val mt = ProtoMeasurement(samples, tb, dh, cal5)
        print(mt.timing() ?: "НЕТ ДЛИТЕЛЬНОСТИ ПО ЧАСТЯМ\n")
        val okT = abs(mt.waitSec!! - 0.043) < 1e-9 && abs(mt.ownSec!! - (12.4 / 187 - 0.043)) < 1e-6 && abs(mt.peerPartSec!! - 0.002) < 1e-9
        val rep10 = listOf("cpu_X_4.txt" to "FANET KE, калибровка процессора, версия 0.10.1, 2026-12-04 14:46\nЦиклы (мощность — Вт, скорость — млн операций в секунду, энергия — мкДж для M, нДж для A):\n" +
            "  №  P_пр   P_M    v_M    e_M     P_пр   P_A    v_A     e_A     r     учтён\n  2  0,931  1,269  1,320  0,2564  0,931  1,275  8,89  38,69  0,65  да\n" +
            "e_M = 0,3102 ± 0,0529 мкДж (стандартная ошибка 8,5 %)\ne_A = 39,07 ± 0,76 нДж (стандартная ошибка 1,0 %)\n" +
            "e_Mp / e_M = 0,88 (κ_Mp по энергии); по времени 0,97; в модели (22) при r = 1,18 κ_Mp = 1,43\n" +
            "ν₀ = 4,61 умножений на выполнение; ν = 3,54 умножений на сообщение (по энергии); по времени ν₀ 2,97, ν 1,99\nИТОГ: калибровка годная",
            "proto_X_5.txt" to "Время обмена…, мс (медиана; 90 % — до):\n  пауза, мс   отправка после паузы      приём после паузы\n" +
            "      0         1,00;   2,00 (20)        4,00;   6,00 (20)\n     20         3,00;   5,00 (20)       24,00;  30,00 (20)\n\nдальше")
        val c10 = CalibFromReports.from(rep10).calib!!
        val okP = abs(c10.kappaT.getValue("A") - 1.320 / 8.89) < 1e-9 && abs(c10.kappaT.getValue("Mp") - 0.97) < 1e-9 && abs(c10.nu0T!! - 2.97) < 1e-9 &&
            abs(c10.rttUp.getValue(20L) - 0.003) < 1e-12 && abs(c10.rttDown.getValue(0L) - 0.004) < 1e-12 && abs(c10.rttDown.getValue(20L) - 0.024) < 1e-12
        println("0.10.1 из отчётов: κ по времени ${c10.kappaT}, ν₀ по времени ${c10.nu0T}, обмен после паузы ${c10.rttUp} / ${c10.rttDown}: ${if (okP) "верно" else "НЕВЕРНО"}")
        val prm = ru.spbpu.fanet.core.theory.Params(mapOf("r" to "1.18", "rho" to "0.106", "sigma" to "158", "pi" to "869634", "tau" to "0.184",
            "t_M" to "7.58e-7", "t_msg" to "6.4e-4", "e_M" to "3.1e-7", "kappa_e_H256" to "8.7", "kappa_e_H512" to "9.71", "kappa_e_C" to "0.513",
            "kappa_e_Mp" to "0.88", "kappa_t_H256" to "6.62", "kappa_t_H512" to "8.0", "nu0" to "4.61", "nu" to "3.54", "nu0_t" to "2.97", "nu_t" to "1.99"))
        val ef = ru.spbpu.fanet.core.theory.Experiment.file(listOf(ru.spbpu.fanet.core.theory.Experiment.Item(
            ru.spbpu.fanet.core.proto.ProtocolKind.DH25519, "Z", 2, 0, true, mt)), prm, 3.1e-7,
            mapOf("rtt_up_0" to "0.004", "rtt_down_0" to "0.004", "rtt_down_20" to "0.024", "rtt_down_100" to "0.05"))
        val row = ef.rows.first()
        println("модель (13) по коду: E = %.0f умножений (замер %.0f); свои %.1f, ожидание %.1f, сеть %.1f мс".format(
            row.alt ?: 0.0, row.e, (row.tOwn ?: 0.0) * 1e3, (row.tWait ?: 0.0) * 1e3, (row.tNet ?: 0.0) * 1e3))
        val back = ru.spbpu.fanet.core.theory.ResultFile.read(ef.write()).rows.first()
        val okStand = row.alt != null && row.alt!! > 20000 && abs(back.tNet!! / row.tNet!! - 1) < 1e-5
        val ok = m.valid && abs(m.mean!! / 20e-3 - 1) < 0.05 && okCal && okSess && abs(m1.prediction!!.tAct!! - 0.25) < 0.02 && okOff && okOps &&
            okT && okP && okStand
        println(if (ok) "PROTO MEASUREMENT TEST OK" else "PROTO MEASUREMENT TEST FAILED")
        if (!ok) kotlin.system.exitProcess(1)
    }
}
