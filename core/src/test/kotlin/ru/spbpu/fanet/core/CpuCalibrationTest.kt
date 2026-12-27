package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.CpuCalibration
import ru.spbpu.fanet.core.meter.MeterSample
import java.util.Random
import kotlin.math.abs

/**
 * Проверка калибровки на синтетических показаниях с известным ответом:
 * простой 1 Вт, умножения 3 Вт при 5·10⁶ оп/с (e_M = 0,4 мкДж), сложения 2,8 Вт при 6·10⁷ оп/с
 * (e_A = 30 нДж), r = 2·0,4/(5·0,03) − 2 = 3,33. Ток: обновление 350 мс, шаг 781 мкА, знак «−»,
 * шум ±40 мВт, медленный дрейф простоя и всплеск фоновой активности в простое 2-го цикла.
 * Второй вариант — с блоком умножений P-256: 3,5 Вт при 3·10⁶ оп/с (e_Mp = 0,833 мкДж).
 * Третий — с блоками операций: SHA-256 2,2 Вт при 10⁶/с (κ = 5,5), SHA-512 2,0 Вт при 5·10⁵/с (κ = 10),
 * AES 1,8 Вт при 2·10⁶/с (κ = 2,25), KE 2,4 Вт при 2·10⁴/с (κ = 300), пустой протокол n = 1 — 1,6 Вт при 10⁵/с (40 умножений),
 * n = 16 — 1,6 Вт при 8·10³/с (500 умножений): ν = 460/30 = 15,33, ν₀ = 40 − 2ν = 9,33.
 */
object CpuCalibrationTest {
    @JvmStatic fun main(args: Array<String>) {
        val ok = scenario(false) && scenario(true) && scenario(true, ops = true) && scenarioLock()
        println(if (ok) "CPU CALIBRATION TEST OK" else "CPU CALIBRATION TEST FAILED")
        if (!ok) kotlin.system.exitProcess(1)
    }

    private fun scenario(withMp: Boolean, ops: Boolean = false): Boolean {
        val rnd = Random(1)
        val v = 3.8
        val blocks = ArrayList<CalBlock>()
        val cyc = if (ops) listOf("idle", "mul", "mulp", "h256", "h512", "idle", "add", "aes", "ke", "null1", "null16", "mulb")
            else if (withMp) listOf("idle", "mul", "mulp", "idle", "add") else listOf("idle", "mul", "idle", "add")
        val rate = mapOf("mul" to 5e6, "mulp" to 3e6, "add" to 6e7, "h256" to 1e6, "h512" to 5e5, "aes" to 2e6, "ke" to 2e4, "null1" to 1e5, "null16" to 8e3, "mulb" to 1.389e6 / 15)
        val dp = mapOf("mul" to 2.0, "mulp" to 2.5, "add" to 1.8, "h256" to 2.2, "h512" to 2.0, "aes" to 1.8, "ke" to 2.4, "null1" to 1.6, "null16" to 1.6, "mulb" to 0.0444)
        val kinds = cyc.let { c -> List(4) { c }.flatten() } + "idle"
        var t = 20_000L
        for (k in kinds) {
            // Вспышки: 10 000 умножений в 4 раза медленнее непрерывных (8 мс) и пауза 100 мс; энергия 1,2 e_M
            blocks.add(CalBlock(k, t, t + 15_000, ((rate[k] ?: 0.0) * 15).toLong(), busyMs = if (k == "mulb") 1111 else 0)); t += 15_000
        }
        fun truePower(tt: Long): Double {
            val b = blocks.firstOrNull { tt in it.t0 until it.t1 }
            val drift = 0.1 * tt / t                                   // Яркость/температура
            val base = 1.0 + drift
            val burst = if (b != null && b === blocks[cyc.size] && tt - b.t0 in 6000..12000) 1.5 else 0.0
            return base + (dp[b?.kind] ?: burst)
        }
        val samples = ArrayList<MeterSample>()
        var cur = 0L
        var tt = 0L
        while (tt < t) {
            if (tt % 350 < 100) {                                      // Обновление тока раз в 350 мс
                val p = truePower(tt) + rnd.nextGaussian() * 0.04
                cur = -(Math.round(p / v * 1e6 / 781) * 781)
            }
            // Счётчик операций (как): накопленное число операций к моменту tt
            var ops = 0L
            for (b in blocks) if (b.kind != "idle" && tt > b.t0) ops += b.ops * (minOf(tt, b.t1) - b.t0) / (b.t1 - b.t0)
            samples.add(MeterSample(tt, if (tt < 20_000) "settle" else "cal", null, cur, 3800, true, false, 300, ops))
            tt += 100
        }
        val c = CpuCalibration(samples, blocks)
        print(c.summary())
        val ok = c.valid && abs(c.eM!! / 0.4e-6 - 1) < 0.05 && abs(c.eA!! / 30e-9 - 1) < 0.08 && abs(c.r!! - 3.33) < 0.3 &&
            c.idleExcluded.size == 1 && c.cycles.all { it.used } &&
            (if (withMp) c.eMp != null && abs(c.eMp!! / 0.8333e-6 - 1) < 0.05 && abs(c.mpTimeRatio!! - 5.0 / 3) < 0.05 else c.eMp == null)
        if (!ops) return ok && c.ops.isEmpty()
        val eM = c.eM!!
        fun k(x: String) = c.ops.getValue(x).e / eM
        val nu = c.nu!!
        println("κ: H256 %.2f (5,5), H512 %.2f (10), AES %.2f (2,25), KE %.0f (300); ν₀ = %.2f (9,33), ν = %.2f (15,33); по времени H256 %.2f (5)".format(
            k("h256"), k("h512"), k("aes"), k("ke"), nu.first, nu.second, c.ops.getValue("h256").timeRatio))
        val b = c.burst
        println("вспышки: медленнее в %.2f (4), энергия %.2f e_M (1,2)".format(b?.get(0) ?: 0.0, b?.get(1) ?: 0.0))
        val parsed = ru.spbpu.fanet.core.meter.CalibFromReports.from(listOf("cpu_X.txt" to c.summary())).calib?.burstSlow
        println("разбор отчёта: burstSlow = $parsed")
        return ok && b != null && abs(b[0] / 4 - 1) < 0.05 && abs(b[1] / 1.2 - 1) < 0.15 && parsed != null && abs(parsed / b[0] - 1) < 0.01 &&
            abs(k("h256") / 5.5 - 1) < 0.06 && abs(k("h512") / 10 - 1) < 0.06 && abs(k("aes") / 2.25 - 1) < 0.06 &&
            abs(k("ke") / 300 - 1) < 0.06 && abs(nu.second / 15.33 - 1) < 0.08 && abs(c.ops.getValue("h256").timeRatio - 5.0) < 0.05
    }

    /**
     * чередование «простой — умножения» (10 пар по 8 с) и операции на всех ядрах (4 ядра) в первых двух циклах;
     * медленный фон ±0,3 Вт с периодом 50 с — e_M по чередованию точнее, чем по циклам.
     */
    private fun scenarioLock(): Boolean {
        val rnd = Random(3)
        val v = 3.8
        val blocks = ArrayList<CalBlock>()
        val rate = mapOf("mul" to 5e6, "add" to 6e7, "mulp" to 3e6, "h256" to 1e6, "lk_mul" to 5e6, "ed_sign" to 20.0, "x25519" to 400.0)
        val dp = mapOf("mul" to 2.0, "add" to 1.8, "mulp" to 2.5, "h256" to 2.2, "lk_mul" to 2.0, "ed_sign" to 0.5, "x25519" to 1.6)
        var t = 20_000L
        fun add(k: String, sec: Int) { blocks.add(CalBlock(k, t, t + sec * 1000L, ((rate[k] ?: 0.0) * sec).toLong())); t += sec * 1000L }
        for (j in 0 until 10) { add("lk_idle", 8); add("lk_mul", 8) }; add("lk_idle", 8)
        // Вспышки как в протоколе — 1 млн/с в среднем, 2 млн/с во вспышках, +0,2 Вт: 0,2 мкДж = 0,5 e_M
        // DH как в протоколе — 20 выполнений/с, +0,5 Вт: 25 мДж на выполнение; X25519 — 400/с, +1,6 Вт: 4 мДж
        for (j in 0 until 5) { add("dh_idle", 8); add("ed_sign", 8); add("dh_idle", 8); add("x25519", 8) }; add("dh_idle", 8)
        for (c in 1..4) {
            add("idle", 15); add("mul", 15); add("mulp", 15); add("h256", 15); add("idle", 15); add("add", 15)
        }
        add("idle", 15)
        fun truePower(tt: Long): Double {
            val b = blocks.firstOrNull { tt in it.t0 until it.t1 }
            return 1.0 + 0.3 * Math.sin(2 * Math.PI * tt / 50_000.0) + (dp[b?.kind] ?: 0.0)
        }
        val samples = ArrayList<MeterSample>()
        var cur = 0L; var tt = 0L
        while (tt < t) {
            val p = truePower(tt) + rnd.nextGaussian() * 0.04
            cur = -(Math.round(p / v * 1e6 / 781) * 781)
            var ops = 0L
            for (b in blocks) if (tt > b.t0 && b.ops > 0) ops += b.ops * (minOf(tt, b.t1) - b.t0) / (b.t1 - b.t0)
            samples.add(MeterSample(tt, if (tt < 20_000) "settle" else "cal", null, cur, 3800, true, false, 300, ops))
            tt += 100
        }
        val c = CpuCalibration(samples, blocks)
        print(c.summary())
        println("чередование: e_M %.4f мкДж ± %.1f %% (по циклам %.4f ± %.1f %%), в расчёт: %s".format(
            (c.eMLock ?: 0.0) * 1e6, 100 * (c.eMLockRse ?: 0.0), (c.eMCycles ?: 0.0) * 1e6, 100 * (c.eMCyclesRse ?: 0.0),
            if (c.eMFromLock) "чередование" else "циклы"))
        val dh = c.dhProto["ed_sign"]; val xx = c.dhProto["x25519"]
        println("Части DH: подпись Ed25519 %.2f мДж (25), X25519 %.2f мДж (4)".format((dh?.get(0) ?: 0.0) * 1e3, (xx?.get(0) ?: 0.0) * 1e3))
        if (dh == null || Math.abs(dh[0] / 25e-3 - 1) > 0.05 || xx == null || Math.abs(xx[0] / 4e-3 - 1) > 0.05) return false
        return c.eMLock != null && abs(c.eMLock!! / 0.4e-6 - 1) < 0.05 && c.eMFromLock && (c.eMLockRse ?: 1.0) < (c.eMCyclesRse ?: 0.0)
    }
}
