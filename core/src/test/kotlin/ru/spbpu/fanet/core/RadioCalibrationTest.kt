package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.CalibFromReports
import ru.spbpu.fanet.core.meter.MeterSample
import ru.spbpu.fanet.core.meter.RadioCalibration
import java.util.Random

/**
 * Калибровка радиомодуля на синтетических показаниях: мощность простоя 0,9 Вт с дрейфом и шумом, в блоках
 * шаблонов — прирост по модели с известными σ = 60 мкДж, ρ = 30 нДж/бит, P = 0,25 Вт, τ = 180 мс, W = 8 мДж.
 * Проверяется, что подбор восстанавливает параметры, а отчёт разбирается в параметры для теории (CalibFromReports).
 */
object RadioCalibrationTest {
    @JvmStatic fun main(args: Array<String>) {
        val full = listOf("r:1:72:0:0", "r:1:8192:0:0", "r:1:72:0:20", "r:1:72:0:50", "r:1:72:0:100", "r:1:72:0:150", "r:1:72:0:200", "r:1:72:0:300",
            "r:1:72:0:500", "r:1:72:0:1000", "r:4:72:0:1000", "r:4:8192:0:1000", "r:4:72:20:1000", "r:2:72:300:1500",
            "r:4:72:-1:0", "r:4:72:-1:1000")
        // Быстрая калибровка: 11 шаблонов, 3 цикла, порядок перемешан
        val fast = listOf("r:1:72:0:0", "r:1:8192:0:0", "r:1:72:0:20", "r:1:72:0:50", "r:1:72:0:100", "r:1:72:0:150",
            "r:1:72:0:200", "r:1:72:0:500", "r:1:72:0:1000", "r:4:72:20:1000", "r:2:72:300:1500",
            "r:4:72:-1:0", "r:4:72:-1:1000")
        println("— полная калибровка (14 шаблонов, 4 цикла) —")
        var ok = check(full, 4, false)
        println("— быстрая калибровка (11 шаблонов, 3 цикла, перемешаны) —")
        ok = check(fast, 3, true) && ok
        println("— 0.18: чередование «простой — поток», 8 кругов, медленный дрейф фона и шум —")
        ok = checkLock() && ok
        println(if (ok) "RADIO CALIBRATION TEST OK" else "RADIO CALIBRATION TEST FAILED")
        if (!ok) kotlin.system.exitProcess(1)
    }

    private fun check(pats: List<String>, cycles: Int, shuffle: Boolean): Boolean {
        val sigmaP = 15e-6; val sigma = 60e-6; val rho = 30e-9; val pw = 0.25; val tau = 0.18; val wake = 8e-3; val rtt = 0.004
        val shRnd = Random(11)
        val kinds = ArrayList<String>().apply { add("idle"); repeat(cycles) { val order = if (shuffle) pats.shuffled(shRnd) else pats
            for ((i, p) in order.withIndex()) { add(p); if (i % 3 == 2) add("idle") } }; if (last() != "idle") add("idle") }
        val rnd = Random(5); val v = 3.8
        val blocks = ArrayList<CalBlock>(); var t = 20_000L
        fun dur(k: Int, s: Int, g: Double) = if (g < 0) rtt + k * s / 2e6 else k * (rtt + s / 2e6) + (k - 1) * g
        fun burstEnergyAndDur(k: Int, s: Int, g: Double, period: Double): Pair<Double, Double> {
            val dur = dur(k, s, g); val sil = maxOf(0.0, period - dur); val gg = maxOf(g, 0.0)
            val (full, packed) = RadioCalibration.counts(k, g, sil)
            // Бодрствование и во время самих обменов (от отправки до ответа)
            val inPacket = if (g < 0) dur else dur - (k - 1) * gg
            val e = full * sigma + packed * sigmaP + 16.0 * k * s * rho + pw * (inPacket + (if (g < 0) 0.0 else (k - 1) * minOf(gg, tau)) + minOf(sil, tau)) +
                wake * ((if (g < 0) 0 else (k - 1) * (if (gg > tau) 1 else 0)) + (if (sil > tau) 1 else 0))
            return e to dur
        }
        val extra = HashMap<Long, Double>()
        for (k in kinds) {
            if (k == "idle") { blocks.add(CalBlock(k, t, t + 15_000)) } else {
                val p = k.split(":"); val kk = p[1].toInt(); val sz = p[2].toInt(); val g = p[3].toDouble() / 1000
                val dur = dur(kk, sz, g)          // 8 КБ дольше: ≈ 2 МБ/с
                val period = maxOf(p[4].toDouble() / 1000, dur)
                val (e, _) = burstEnergyAndDur(kk, sz, g, period)
                val n = (15.0 / period).toLong()
                blocks.add(CalBlock(k, t, t + 15_000, ops = n, busyMs = (n * dur * 1000).toLong()))
                extra[t] = e / period
            }
            t += 15_000
        }
        val tEnd = t
        val samples = ArrayList<MeterSample>(); var tt = 0L; var cur = 0L
        while (tt < tEnd) {
            val b = blocks.firstOrNull { tt in it.t0 until it.t1 }
            val p = 0.9 + 0.05 * tt / tEnd + (b?.let { extra[it.t0] } ?: 0.0)
            if (tt % 350 < 100) cur = -(Math.round((p + rnd.nextGaussian() * 0.01) / v * 1e6 / 781) * 781)
            samples.add(MeterSample(tt, "x", null, cur, 3800, true, false, 300)); tt += 100
        }
        val rc = RadioCalibration(samples, blocks, 0.3e-6)
        val text = rc.summary(rtt)
        print(text)
        fun near(a: Double, b: Double, tol: Double) = Math.abs(a / b - 1) <= tol
        // τ и W по отдельности шаблоны различают только в пределах соседних пауз; проверяется хвост P·τ + W и пределы τ
        println("σ_п: ${"%.1f".format(rc.sigmaP * 1e6)} мкДж (${"%.0f".format(sigmaP * 1e6)})")
        var ok = rc.valid && near(rc.sigma, sigma, 0.25) && Math.abs(rc.sigmaP - sigmaP) < 8e-6 && near(rc.power, pw, 0.15) && near(rc.rho, rho, 0.3) &&
            near(rc.tail, pw * tau + wake, 0.1) && tau >= rc.tauRange.first && tau <= rc.tauRange.second
        println("подбор: σ ${"%.1f".format(rc.sigma * 1e6)} мкДж, ρ ${"%.1f".format(rc.rho * 1e9)} нДж/бит, P ${"%.3f".format(rc.power)} Вт, " +
            "τ ${"%.0f".format(rc.tau * 1e3)} мс, W ${"%.1f".format(rc.wake * 1e3)} мДж — ${if (ok) "верно" else "НЕВЕРНО"}")
        val c = CalibFromReports.from(listOf("cpu_X.txt" to "e_M = 0,3 ± 0,01 мкДж\ne_A = 23 ± 1 нДж\nИТОГ: калибровка годная", "radio_X.txt" to text)).calib
        val r = c?.radio
        val okParse = r != null && r.size >= 7 && near(r[6], rc.sigmaP, 0.02) && near(r[0], rc.sigma, 0.01) && near(r[2], rc.power, 0.01) && near(r[3], rc.tau, 0.01) && near(r[5], rtt, 0.01)
        println("разбор отчёта: ${r?.joinToString { "%.3g".format(it) }} — ${if (okParse) "верно" else "НЕВЕРНО"}")
        return ok && okParse
    }

    /** Калибровка чередованием — P = W = 0 (радиомодуль бодрствует всё время), потоки 72 Б, 8 КБ и 4 × 72 Б без ожидания. */
    private fun checkLock(): Boolean {
        val sigma = 190e-6; val sigmaP = 160e-6; val rho = 15e-9; val rtt = 0.004; val pw = 0.043
        val streams = listOf(RadioCalibration.LOCK_72, RadioCalibration.LOCK_8K, RadioCalibration.LOCK_PIPE, RadioCalibration.LOCK_WAIT, RadioCalibration.LOCK_PROTO, RadioCalibration.LOCK_PROTO2)
        val sProt = 300e-6; var eProt = 0.0
        val kinds = ArrayList<String>().apply { add("idle"); val r = Random(3); repeat(8) { for (k in streams.shuffled(r)) { add(k); add("idle") } } }
        val blocks = ArrayList<CalBlock>(); var t = 20_000L; val extra = HashMap<Long, Double>()
        for (k in kinds) {
            if (k == "idle") blocks.add(CalBlock(k, t, t + 8_000)) else {
                val p = k.split(":"); val kk = p[1].toInt(); val sz = p[2].toInt(); val g = p[3].toDouble()
                val dl = (p.getOrNull(4)?.toDouble() ?: 0.0) / 1000
                val dur = (if (g < 0) rtt + kk * sz / 2e6 else rtt + sz / 2e6) + dl
                val period = dur + 0.0003            // Обработка телефона между пакетами — меньше 1 мс: отправка вплотную
                val (full, packed) = RadioCalibration.counts(kk, g / 1000, period - dur)
                val e = if (k == RadioCalibration.LOCK_PROTO) (2 * sProt).also { eProt = it / 2 } else if (k == RadioCalibration.LOCK_PROTO2) 4 * 0.6 * sProt else full * sigma + packed * sigmaP + 16.0 * kk * sz * rho + pw * dur
                val n = (8.0 / period).toLong()
                blocks.add(CalBlock(k, t, t + 8_000, ops = n, busyMs = (n * dur * 1000).toLong()))
                extra[t] = e / period
            }
            t += 8_000
        }
        val tEnd = t; val rnd = Random(9); val v = 3.8
        val samples = ArrayList<MeterSample>(); var tt = 0L; var cur = 0L
        while (tt < tEnd) {
            val b = blocks.firstOrNull { tt in it.t0 until it.t1 }
            // Медленный фон: дрейф и волна с периодом 3 мин амплитудой 40 мВт — чередование его вычитает
            val p = 0.9 + 0.05 * tt / tEnd + 0.04 * Math.sin(tt / 180_000.0 * 2 * Math.PI) + (b?.let { extra[it.t0] } ?: 0.0)
            if (tt % 350 < 100) cur = -(Math.round((p + rnd.nextGaussian() * 0.02) / v * 1e6 / 781) * 781)
            samples.add(MeterSample(tt, "x", null, cur, 3800, true, false, 300)); tt += 100
        }
        val rc = RadioCalibration(samples, blocks, 0.3e-6)
        val text = rc.summary(rtt)
        print(text)
        fun near(a: Double, b: Double, tol: Double) = Math.abs(a / b - 1) <= tol
        val ok = rc.lock && rc.valid && near(rc.sigma + rc.sigmaP, sigma + sigmaP, 0.10) && near(rc.rho, rho, 0.07) && near(rc.sigmaP, sigmaP, 0.3) &&
            near(rc.pWait, pw, 0.15) && rc.power == 0.0 && rc.wake == 0.0 && (rc.rseSum ?: 1.0) < 0.07 && (rc.sigmaProt?.let { near(it, eProt, 0.1) } ?: false) && (rc.sigmaProtK(2)?.let { near(it, 0.6 * sProt, 0.1) } ?: false)
        println("чередование: σ ${"%.1f".format(rc.sigma * 1e6)}, σ_п ${"%.1f".format(rc.sigmaP * 1e6)} мкДж, ρ ${"%.2f".format(rc.rho * 1e9)} нДж/бит, " +
            "P_ож ${"%.1f".format(rc.pWait * 1e3)} мВт, σ_прот ${"%.1f".format((rc.sigmaProt ?: 0.0) * 1e6)} (задано ${"%.1f".format(eProt * 1e6)}), погрешность обмена ${"%.1f".format(100 * (rc.rseSum ?: 0.0))} %, ρ ${"%.1f".format(100 * (rc.rseRho ?: 0.0))} % — ${if (ok) "верно" else "НЕВЕРНО"}")
        // Разбор: старый отчёт (с засыпанием) и новый — берётся только новый, задержки приёма после тишины старого — нет
        val old = "Модель радиомодуля: σ_р = 999,0 мкДж на сообщение; ρ_р = 99,00 нДж/бит; P_акт = 0,500 Вт; τ = 200 мс; E_проб = 500 мкДж\n" +
            "Приём после тишины (ответ), мс: 300 — 120,0\nИТОГ: калибровка радиомодуля годная\n"
        val res = CalibFromReports.from(listOf("cpu_X.txt" to "e_M = 0,3 ± 0,01 мкДж\ne_A = 23 ± 1 нДж\nИТОГ: калибровка годная",
            "radio_A.txt" to old, "radio_B.txt" to text)).calib
        val r = res?.radio
        val okParse = r != null && near(r[0], rc.sigma, 0.02) && near(r[1], rc.rho, 0.02) && r[2] == 0.0 && res.rxQuiet.isEmpty() && near(r[8], rc.pWait, 0.02)
        println("разбор: ${r?.joinToString { "%.3g".format(it) }}, приём после тишины ${res?.rxQuiet} — ${if (okParse) "верно" else "НЕВЕРНО"}")
        return ok && okParse
    }
}
