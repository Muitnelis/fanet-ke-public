package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.meter.Kappa
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.protorun.Timing

/**
 * Проверка расчёта длительности по виртуальному времени: без задержек и с нулевым временем партнёров
 * длительность = свои вычисления; T = свои + ожидание; в непрерывной серии Y₁ идёт в темпе Z.
 */
object TimingTest {
    @JvmStatic fun main(args: Array<String>) {
        var ok = true
        fun check(c: Boolean, s: String) { println((if (c) "ok   " else "FAIL ") + s); if (!c) ok = false }
        val tM = 7.6e-7
        val k = Kappa.of(1.18).mapValues { it.value * tM }
        val same = Timing.Cost(k)
        val zero = Timing.Cost(emptyMap())
        for (kind in ProtocolKind.values()) for (n in listOf(1, 2, 4)) {
            val tr = Timing.record(kind, n)
            // Партнёры мгновенны, сети нет: длительность = свои вычисления
            val r0 = Timing.evaluate(tr, { if (it == 0) same else zero }, Timing.Net(0.0))
            check(Math.abs(r0[0].second.t - r0[0].second.own) < 1e-9 && r0[0].second.wait < 1e-12, "$kind n=$n: Z без партнёров и сети — T = свои ${"%.3f".format(r0[0].second.t * 1e3)} мс")
            // Все узлы одинаковые, задержка 1 мс
            val r = Timing.evaluate(tr, { same }, Timing.Net(1e-3))
            val z = r[0].second; val y = r[1].second
            println("     $kind n=$n: Z T=%.2f (свои %.2f, ожид %.2f, сеть %.2f, ожиданий %.1f); Y1 T=%.2f (свои %.2f, ожид %.2f); разовое Z %.2f, Y1 %.2f мс".format(
                z.t * 1e3, z.own * 1e3, z.wait * 1e3, z.netWait * 1e3, z.waits, y.t * 1e3, y.own * 1e3, y.wait * 1e3, r[0].first.t * 1e3, r[1].first.t * 1e3))
            check(Math.abs(z.t - z.own - z.wait) < 1e-9, "$kind n=$n: T = свои + ожидание")
            if (kind == ProtocolKind.PAIRWISE) {
                // В парном оба узла сначала отправляют, потом принимают: Z ждёт от одной задержки до двух на партнёра
                val rn = Timing.evaluate(tr, { zero }, Timing.Net(1e-3))
                check(rn[0].second.t >= 1e-3 - 1e-9 && rn[0].second.t <= 2e-3 * n + 1e-9, "парный n=$n: Z с мгновенными вычислениями — от d до 2nd (${"%.3f".format(rn[0].second.t * 1e3)} мс)")
            }
            // В парных оба узла сначала отправляют — при трёх выполнениях средний период Y₁ может немного отличаться
            if (kind == ProtocolKind.GROUP || kind == ProtocolKind.DH25519 || kind == ProtocolKind.DHP256) check(y.t <= z.t * 1.02 + 1e-9, "$kind n=$n: период Y₁ не больше периода Z (в серии Y₁ идёт в темпе Z)")
        }
        println(if (ok) "TIMING TEST OK" else "TIMING TEST FAILED")
        if (!ok) kotlin.system.exitProcess(1)
    }
}
