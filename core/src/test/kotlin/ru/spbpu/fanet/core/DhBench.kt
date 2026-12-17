package ru.spbpu.fanet.core

import java.security.SecureRandom

/** Время одной стороны DH (P-256 и Curve25519) на этом компьютере — для оценки темпа на телефонах. */
object DhBench {
    @JvmStatic fun main(args: Array<String>) {
        Counters.enabled = false
        val rnd = SecureRandom()
        val kp = P256.KeyPair(P256.randomScalar(rnd)); val msg = ByteArray(76)
        repeat(300) { P256.verify(kp.qx, kp.qy, msg, P256.sign(kp, msg, rnd)) }
        var t = System.nanoTime(); val N = 300
        repeat(N) { val s = P256.sign(kp, msg, rnd); P256.verify(kp.qx, kp.qy, msg, s); P256.toAffine(P256.mulPoint(P256.randomScalar(rnd), kp.qx, kp.qy)); P256.toAffine(P256.mulPoint(P256.randomScalar(rnd), P256.gx, P256.gy)) }
        println("P-256: одна сторона ≈ %.2f мс".format((System.nanoTime() - t) / 1e6 / N))
        val a = LongArray(4).also { it[0] = 12345 }; val b = LongArray(4).also { it[0] = 777 }; val r = LongArray(4)
        repeat(200000) { P256.mul(r, a, b); Fe.mul(r, a, b) }
        t = System.nanoTime(); repeat(1000000) { P256.mul(a, a, b) }; val tp = (System.nanoTime() - t) / 1e6
        t = System.nanoTime(); repeat(1000000) { Fe.mul(a, a, b) }; val tf = (System.nanoTime() - t) / 1e6
        println("умножение: P-256 %.0f нс, 2^255−19 %.0f нс (отношение %.2f; в модели κ_Mp = 1,47 при r = 1)".format(tp, tf, tp / tf))
    }
}
