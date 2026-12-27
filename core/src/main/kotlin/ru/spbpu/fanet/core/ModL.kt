package ru.spbpu.fanet.core

import java.math.BigInteger

/**
 * Арифметика по модулю порядка группы точек Ed25519
 * L = 2²⁵² + 27742317777372353535851937790883648493 (обозначение q в отчёте).
 *
 * Модуль не имеет специального вида, поэтому используется умножение Монтгомери
 * (раздел 3.5, операция M_q). Значения хранятся в обычном (не монтгомеровском) виде.
 */
object ModL {
    @JvmField val L = longArrayOf(0x5812631a5cf5d3edL, 0x14def9dea2f79cd6L, 0L, 0x1000000000000000L)
    @JvmField val L_BIG: BigInteger = BigInteger.valueOf(2).pow(252).add(BigInteger("27742317777372353535851937790883648493"))

    /** −L⁻¹ mod 2⁶⁴. */
    private val N0: Long
    /** R² mod L и R³ mod L, R = 2²⁵⁶ (вычисляются один раз при загрузке). */
    private val R2: LongArray
    private val R3: LongArray
    private val ONE = longArrayOf(1, 0, 0, 0)

    init {
        var inv = 1L                         // L[0]⁻¹ mod 2^64 методом Ньютона
        repeat(6) { inv *= 2 - L[0] * inv }
        N0 = -inv
        R2 = fromBig(BigInteger.ONE.shiftLeft(512).mod(L_BIG))
        R3 = fromBig(BigInteger.ONE.shiftLeft(768).mod(L_BIG))
    }

    private fun ltu(a: Long, b: Long) = Fe.ltu(a, b)
    private fun umulh(a: Long, b: Long) = Fe.umulh(a, b)

    /** R = a·b·R⁻¹ mod L (CIOS); a < 2²⁵⁶, b < L. */
    private fun montMul(r: LongArray, a: LongArray, b: LongArray) {
        var t0 = 0L; var t1 = 0L; var t2 = 0L; var t3 = 0L; var t4 = 0L; var t5: Long
        for (i in 0 until 4) {
            val bi = b[i]
            // T += a · b_i
            var c = 0L
            var lo: Long; var hi: Long; var s: Long
            lo = a[0] * bi; hi = umulh(a[0], bi); s = t0 + lo; if (ltu(s, lo)) hi++; s += c; if (ltu(s, c)) hi++; t0 = s; c = hi
            lo = a[1] * bi; hi = umulh(a[1], bi); s = t1 + lo; if (ltu(s, lo)) hi++; s += c; if (ltu(s, c)) hi++; t1 = s; c = hi
            lo = a[2] * bi; hi = umulh(a[2], bi); s = t2 + lo; if (ltu(s, lo)) hi++; s += c; if (ltu(s, c)) hi++; t2 = s; c = hi
            lo = a[3] * bi; hi = umulh(a[3], bi); s = t3 + lo; if (ltu(s, lo)) hi++; s += c; if (ltu(s, c)) hi++; t3 = s; c = hi
            s = t4 + c; t5 = if (ltu(s, c)) 1 else 0; t4 = s
            // T = (t + m·L) / 2^64
            val m = t0 * N0
            lo = m * L[0]; hi = umulh(m, L[0]); s = t0 + lo; if (ltu(s, lo)) hi++; c = hi
            lo = m * L[1]; hi = umulh(m, L[1]); s = t1 + lo; if (ltu(s, lo)) hi++; s += c; if (ltu(s, c)) hi++; t0 = s; c = hi
            lo = m * L[2]; hi = umulh(m, L[2]); s = t2 + lo; if (ltu(s, lo)) hi++; s += c; if (ltu(s, c)) hi++; t1 = s; c = hi
            lo = m * L[3]; hi = umulh(m, L[3]); s = t3 + lo; if (ltu(s, lo)) hi++; s += c; if (ltu(s, c)) hi++; t2 = s; c = hi
            s = t4 + c; val k = if (ltu(s, c)) 1L else 0L; t3 = s
            t4 = t5 + k
        }
        r[0] = t0; r[1] = t1; r[2] = t2; r[3] = t3
        condSubL(r, t4)
    }

    /** Если (hiWord:r) ≥ L, вычесть L. */
    private fun condSubL(r: LongArray, hiWord: Long) {
        var bw: Long
        val d0 = r[0] - L[0]; bw = if (ltu(r[0], L[0])) 1 else 0
        var t = r[1] - L[1]; var b2 = if (ltu(r[1], L[1])) 1L else 0L
        val d1 = t - bw; bw = b2 + (if (ltu(t, bw)) 1 else 0)
        t = r[2] - L[2]; b2 = if (ltu(r[2], L[2])) 1L else 0L
        val d2 = t - bw; bw = b2 + (if (ltu(t, bw)) 1 else 0)
        t = r[3] - L[3]; b2 = if (ltu(r[3], L[3])) 1L else 0L
        val d3 = t - bw; bw = b2 + (if (ltu(t, bw)) 1 else 0)
        if (hiWord != 0L || bw == 0L) { r[0] = d0; r[1] = d1; r[2] = d2; r[3] = d3 }
    }

    private fun addRaw(r: LongArray, a: LongArray, b: LongArray) {
        var c: Long
        val s0 = a[0] + b[0]; c = if (ltu(s0, a[0])) 1 else 0
        var t = a[1] + b[1]; var c2 = if (ltu(t, a[1])) 1L else 0L
        val s1 = t + c; c = c2 + (if (ltu(s1, c)) 1 else 0)
        t = a[2] + b[2]; c2 = if (ltu(t, a[2])) 1L else 0L
        val s2 = t + c; c = c2 + (if (ltu(s2, c)) 1 else 0)
        val s3 = a[3] + b[3] + c
        r[0] = s0; r[1] = s1; r[2] = s2; r[3] = s3
        condSubL(r, 0)
    }

    /** R = a + b mod L (операция A_q); a, b < L. */
    @JvmStatic fun add(r: LongArray, a: LongArray, b: LongArray) {
        if (Counters.enabled) Counters.current().aq++
        addRaw(r, a, b)
    }

    /** R = a · b mod L (операция M_q); a, b < L. */
    @JvmStatic fun mul(r: LongArray, a: LongArray, b: LongArray) {
        if (Counters.enabled) Counters.current().mq++
        val t = LongArray(4)
        montMul(t, a, b)      // A·b·R⁻¹
        montMul(r, t, R2)     // A·b
    }

    /** Приведение 512-разрядного числа (64 байта little-endian, выход SHA-512) по модулю L (учитывается как M_q). */
    @JvmStatic fun reduce512(h: ByteArray): LongArray {
        if (Counters.enabled) Counters.current().mq++
        val lo = words(h, 0); val hi = words(h, 32)
        val u = LongArray(4); val v = LongArray(4); val w = LongArray(4); val r = LongArray(4)
        montMul(u, hi, R3)     // Hi·R²
        montMul(v, lo, R2)     // Lo·R
        addRaw(w, u, v)        // (hi·R + lo)·R
        montMul(r, w, ONE)     // Hi·2²⁵⁶ + lo
        return r
    }

    /** Приведение 256-разрядного числа (32 байта) по модулю L; используется только при подготовке ключей. */
    @JvmStatic fun reduce256(b: ByteArray): LongArray {
        val x = words(b, 0); val t = LongArray(4); val r = LongArray(4)
        montMul(t, x, R2); montMul(r, t, ONE)
        return r
    }

    private fun words(b: ByteArray, off: Int): LongArray {
        val r = LongArray(4)
        for (k in 0 until 4) {
            var v = 0L
            for (j in 7 downTo 0) v = (v shl 8) or (b[off + 8 * k + j].toLong() and 0xff)
            r[k] = v
        }
        return r
    }

    @JvmStatic fun toBytes(a: LongArray): ByteArray = Fe.toBytes(a)

    @JvmStatic fun fromBig(x: BigInteger): LongArray {
        val r = LongArray(4)
        for (k in 0 until 4) r[k] = x.shiftRight(64 * k).toLong()
        return r
    }

    @JvmStatic fun toBig(a: LongArray): BigInteger = Fe.toBig(a)
}
