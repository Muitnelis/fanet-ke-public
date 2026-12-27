package ru.spbpu.fanet.core

/**
 * Арифметика поля 𝔽ₚ, p = 2²⁵⁵ − 19, на четырёх 64-разрядных словах (s = 4, w = 64).
 *
 * Элемент — LongArray(4), слова в порядке от младшего к старшему, значение всегда
 * приведено: 0 ≤ x < p. Результат записывается в первый аргумент; он может совпадать
 * с операндами.
 *
 * Алгоритмы соответствуют разделу 3.5 отчёта:
 *  - M: умножение «в столбик» (s² умножений слов, накопление по столбцам)
 *       и приведение по 2²⁵⁶ ≡ 38 (mod p);
 *  - A: сложение (вычитание) с переносом и условное вычитание (прибавление) p;
 *  - I: возведение в степень p − 2 цепочкой из 254 квадратов и 11 умножений.
 */
object Fe {
    private const val MASK63 = Long.MAX_VALUE

    @JvmField val P = longArrayOf(-19L, -1L, -1L, MASK63)   // 2^255 - 19

    fun zero() = LongArray(4)
    fun one() = longArrayOf(1, 0, 0, 0)
    fun of(v: Long) = longArrayOf(v, 0, 0, 0)
    fun copy(a: LongArray) = a.copyOf()

    // ---- машинные операции над словами ----

    /** A < b как беззнаковые 64-разрядные числа. */
    @JvmStatic fun ltu(a: Long, b: Long): Boolean = (a xor Long.MIN_VALUE) < (b xor Long.MIN_VALUE)

    /**
     * Есть ли Math.multiplyHigh (JDK 9+, Android 12+). Вызов вынесен в отдельный класс MulHigh:
     * если бы ссылка на отсутствующий метод стояла здесь, проверка байт-кода ART на Android 10–11
     * забраковала бы весь класс Fe, и он исполнялся бы интерпретатором (в 150–500 раз медленнее).
     */
    @JvmField val hasMultiplyHigh: Boolean = try {
        MulHigh.signed(3L, 5L) == 0L
    } catch (t: Throwable) { false }

    /** Старшие 64 разряда беззнакового произведения 64 × 64. */
    @JvmStatic fun umulh(a: Long, b: Long): Long =
        if (hasMultiplyHigh) MulHigh.signed(a, b) + ((a shr 63) and b) + ((b shr 63) and a)
        else umulhPortable(a, b)

    @JvmStatic fun umulhPortable(a: Long, b: Long): Long {
        val a0 = a and 0xffffffffL; val a1 = a ushr 32
        val b0 = b and 0xffffffffL; val b1 = b ushr 32
        val p00 = a0 * b0; val p01 = a0 * b1; val p10 = a1 * b0; val p11 = a1 * b1
        val mid = (p00 ushr 32) + (p01 and 0xffffffffL) + (p10 and 0xffffffffL)
        return p11 + (p01 ushr 32) + (p10 ushr 32) + (mid ushr 32)
    }

    // ---- служебное ----

    /** R = a − P, если a ≥ P (a < 2P). */
    private fun condSubP(r: LongArray) {
        var borrow = 0L
        val d0 = r[0] - P[0]; borrow = if (ltu(r[0], P[0])) 1 else 0
        val t1 = r[1] - P[1]; val d1 = t1 - borrow
        borrow = if (ltu(r[1], P[1]) || ltu(t1, borrow)) 1 else 0
        val t2 = r[2] - P[2]; val d2 = t2 - borrow
        borrow = if (ltu(r[2], P[2]) || ltu(t2, borrow)) 1 else 0
        val t3 = r[3] - P[3]; val d3 = t3 - borrow
        borrow = if (ltu(r[3], P[3]) || ltu(t3, borrow)) 1 else 0
        if (borrow == 0L) { r[0] = d0; r[1] = d1; r[2] = d2; r[3] = d3 }
    }

    // ---- операции поля ----

    /** R = a + b mod p (операция A). */
    @JvmStatic fun add(r: LongArray, a: LongArray, b: LongArray) {
        if (Counters.enabled) Counters.current().a++
        var c: Long
        val s0 = a[0] + b[0]; c = if (ltu(s0, a[0])) 1 else 0
        var t = a[1] + b[1]; var c2 = if (ltu(t, a[1])) 1L else 0L
        val s1 = t + c; c = c2 + (if (ltu(s1, c)) 1 else 0)
        t = a[2] + b[2]; c2 = if (ltu(t, a[2])) 1L else 0L
        val s2 = t + c; c = c2 + (if (ltu(s2, c)) 1 else 0)
        val s3 = a[3] + b[3] + c            // A,b < 2^255: переноса за 2^256 нет
        r[0] = s0; r[1] = s1; r[2] = s2; r[3] = s3
        condSubP(r)
    }

    /** R = a − b mod p (операция A). */
    @JvmStatic fun sub(r: LongArray, a: LongArray, b: LongArray) {
        if (Counters.enabled) Counters.current().a++
        var bw: Long
        val d0 = a[0] - b[0]; bw = if (ltu(a[0], b[0])) 1 else 0
        var t = a[1] - b[1]; var b2 = if (ltu(a[1], b[1])) 1L else 0L
        val d1 = t - bw; bw = b2 + (if (ltu(t, bw)) 1 else 0)
        t = a[2] - b[2]; b2 = if (ltu(a[2], b[2])) 1L else 0L
        val d2 = t - bw; bw = b2 + (if (ltu(t, bw)) 1 else 0)
        t = a[3] - b[3]; b2 = if (ltu(a[3], b[3])) 1L else 0L
        val d3 = t - bw; bw = b2 + (if (ltu(t, bw)) 1 else 0)
        if (bw == 0L) { r[0] = d0; r[1] = d1; r[2] = d2; r[3] = d3; return }
        // Прибавить p
        val e0 = d0 + P[0]; var c = if (ltu(e0, d0)) 1L else 0L
        t = d1 + P[1]; var c2 = if (ltu(t, d1)) 1L else 0L
        val e1 = t + c; c = c2 + (if (ltu(e1, c)) 1 else 0)
        t = d2 + P[2]; c2 = if (ltu(t, d2)) 1L else 0L
        val e2 = t + c; c = c2 + (if (ltu(e2, c)) 1 else 0)
        val e3 = d3 + P[3] + c
        r[0] = e0; r[1] = e1; r[2] = e2; r[3] = e3
    }

    @JvmStatic fun neg(r: LongArray, a: LongArray) = sub(r, ZERO, a)

    private val ZERO = LongArray(4)

    /** R = a · b mod p (операция M). */
    @JvmStatic fun mul(r: LongArray, a: LongArray, b: LongArray) {
        val cnt = if (Counters.enabled) Counters.current() else null
        if (cnt != null && cnt.suppress == 0) cnt.m++
        mulRaw(r, a, b)
    }

    /** R = a² mod p; возведение в квадрат считается как умножение (раздел 4.1.3). */
    @JvmStatic fun sq(r: LongArray, a: LongArray) = mul(r, a, a)

    /**
     * Умножение:
     * столбцы произведения раскрыты вручную, всё в локальных переменных; приведение low + 38·high — старшая часть
     * произведения на 38 считается двумя умножениями 32-разрядных половин, без умножения 64 × 64 (на телефонах без
     * аппаратного старшего произведения оно эмулируется четырьмя умножениями). Реализация в том же стиле, что умножение
 * P-256, — чтобы стоимость умножений двух полей сравнивалась честно.
     */
    private fun mulRaw(r: LongArray, a: LongArray, b: LongArray) {
        val a0 = a[0]; val a1 = a[1]; val a2 = a[2]; val a3 = a[3]
        val b0 = b[0]; val b1 = b[1]; val b2 = b[2]; val b3 = b[3]
        var c0 = 0L; var c1 = 0L; var c2 = 0L; var lo: Long; var hi: Long
        lo = a0 * b0; hi = umulh(a0, b0); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t0 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a0 * b1; hi = umulh(a0, b1); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a1 * b0; hi = umulh(a1, b0); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t1 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a0 * b2; hi = umulh(a0, b2); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a1 * b1; hi = umulh(a1, b1); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a2 * b0; hi = umulh(a2, b0); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t2 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a0 * b3; hi = umulh(a0, b3); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a1 * b2; hi = umulh(a1, b2); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a2 * b1; hi = umulh(a2, b1); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a3 * b0; hi = umulh(a3, b0); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t3 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a1 * b3; hi = umulh(a1, b3); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a2 * b2; hi = umulh(a2, b2); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a3 * b1; hi = umulh(a3, b1); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t4 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a2 * b3; hi = umulh(a2, b3); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a3 * b2; hi = umulh(a3, b2); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t5 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a3 * b3; hi = umulh(a3, b3); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t6 = c0; val t7 = c1
        // Приведение: low + 38·high, 2^256 ≡ 38; старшие 64 разряда t·38 = ((t >>> 32)·38 + ((t & M)·38 >>> 32)) >>> 32
        val M = 0xffffffffL
        var s: Long; var c: Long
        lo = t4 * 38; hi = ((t4 ushr 32) * 38 + ((t4 and M) * 38 ushr 32)) ushr 32
        s = t0 + lo; if (ltu(s, lo)) hi++
        val r0 = s; c = hi
        lo = t5 * 38; hi = ((t5 ushr 32) * 38 + ((t5 and M) * 38 ushr 32)) ushr 32
        s = t1 + lo; if (ltu(s, lo)) hi++
        s += c; if (ltu(s, c)) hi++
        val r1 = s; c = hi
        lo = t6 * 38; hi = ((t6 ushr 32) * 38 + ((t6 and M) * 38 ushr 32)) ushr 32
        s = t2 + lo; if (ltu(s, lo)) hi++
        s += c; if (ltu(s, c)) hi++
        val r2 = s; c = hi
        lo = t7 * 38; hi = ((t7 ushr 32) * 38 + ((t7 and M) * 38 ushr 32)) ushr 32
        s = t3 + lo; if (ltu(s, lo)) hi++
        s += c; if (ltu(s, c)) hi++
        val r3 = s; c = hi
        fold(r, r0, r1, r2, r3, c)
    }

    /** Приведение числа (x0..x3) + c·2^256 (c мало) к интервалу [0, p). */
    private fun fold(r: LongArray, x0: Long, x1: Long, x2: Long, x3: Long, carry: Long) {
        var a0 = x0; var a1 = x1; var a2 = x2; var a3 = x3
        var c = carry * 38
        // Прибавляем c (повторно, если снова возник перенос за 2^256)
        while (c != 0L) {
            val s0 = a0 + c; var k = if (ltu(s0, c)) 1L else 0L
            a0 = s0
            a1 += k; k = if (k == 1L && a1 == 0L) 1 else 0
            a2 += k; k = if (k == 1L && a2 == 0L) 1 else 0
            a3 += k; k = if (k == 1L && a3 == 0L) 1 else 0
            c = k * 38
        }
        // Старший бит: 2^255 ≡ 19
        val top = a3 ushr 63
        a3 = a3 and MASK63
        if (top != 0L) {
            val s0 = a0 + 19; var k = if (ltu(s0, 19)) 1L else 0L
            a0 = s0
            a1 += k; k = if (k == 1L && a1 == 0L) 1 else 0
            a2 += k; k = if (k == 1L && a2 == 0L) 1 else 0
            a3 += k
        }
        r[0] = a0; r[1] = a1; r[2] = a2; r[3] = a3
        condSubP(r)
    }

    /** R = a^(2^n) (n возведений в квадрат). */
    private fun sqn(r: LongArray, a: LongArray, n: Int) {
        sq(r, a)
        for (k in 1 until n) sq(r, r)
    }

    /**
     * Общая часть цепочек для p − 2 и (p − 5)/8: возвращает z^(2^250 − 1) в t1, z^11 в t0.
     */
    private fun chain250(z: LongArray, t0: LongArray, t1: LongArray) {
        val t2 = LongArray(4); val t3 = LongArray(4)
        sq(t0, z)                    // 2
        sqn(t1, t0, 2)               // 8
        mul(t1, t1, z)               // 9
        mul(t0, t0, t1)              // 11
        sq(t2, t0)                   // 22
        mul(t1, t1, t2)              // 2^5 - 1
        sqn(t2, t1, 5); mul(t1, t2, t1)      // 2^10 - 1
        sqn(t2, t1, 10); mul(t2, t2, t1)     // 2^20 - 1
        sqn(t3, t2, 20); mul(t2, t3, t2)     // 2^40 - 1
        sqn(t2, t2, 10); mul(t1, t2, t1)     // 2^50 - 1
        sqn(t2, t1, 50); mul(t2, t2, t1)     // 2^100 - 1
        sqn(t3, t2, 100); mul(t2, t3, t2)    // 2^200 - 1
        sqn(t2, t2, 50); mul(t1, t2, t1)     // 2^250 - 1
    }

    /** R = z⁻¹ = z^(p−2) (операция I: 254 квадрата и 11 умножений не попадают в M). */
    @JvmStatic fun inv(r: LongArray, z: LongArray) {
        val cnt = if (Counters.enabled) Counters.current() else null
        if (cnt != null) { cnt.i++; cnt.suppress++ }
        try {
            val t0 = LongArray(4); val t1 = LongArray(4)
            chain250(z, t0, t1)
            sqn(t1, t1, 5)               // 2^255 - 32
            mul(r, t1, t0)               // 2^255 - 21 = p - 2
        } finally {
            if (cnt != null) cnt.suppress--
        }
    }

    /** R = z^((p−5)/8) = z^(2^252 − 3); используется при извлечении корня (декодирование точки). */
    @JvmStatic fun pow22523(r: LongArray, z: LongArray) {
        val t0 = LongArray(4); val t1 = LongArray(4)
        chain250(z, t0, t1)
        sqn(t1, t1, 2)                   // 2^252 - 4
        mul(r, t1, z)                    // 2^252 - 3
    }

    // ---- сравнение и кодирование ----

    @JvmStatic fun eq(a: LongArray, b: LongArray) = a[0] == b[0] && a[1] == b[1] && a[2] == b[2] && a[3] == b[3]
    @JvmStatic fun isZero(a: LongArray) = (a[0] or a[1] or a[2] or a[3]) == 0L
    /** Младший бит приведённого значения («знак» в кодировании RFC 8032). */
    @JvmStatic fun isNegative(a: LongArray) = (a[0] and 1L) == 1L

    @JvmStatic fun cswap(a: LongArray, b: LongArray, swap: Long) {
        val mask = -swap
        for (k in 0 until 4) { val x = mask and (a[k] xor b[k]); a[k] = a[k] xor x; b[k] = b[k] xor x }
    }

    /** 32 байта little-endian → элемент поля (старший бит отбрасывается, значение приводится). */
    @JvmStatic fun fromBytes(b: ByteArray, off: Int = 0): LongArray {
        if (Counters.enabled) Counters.current().c++
        val r = LongArray(4)
        for (k in 0 until 4) {
            var v = 0L
            for (j in 7 downTo 0) v = (v shl 8) or (b[off + 8 * k + j].toLong() and 0xff)
            r[k] = v
        }
        r[3] = r[3] and MASK63
        condSubP(r)
        return r
    }

    @JvmStatic fun toBytes(a: LongArray, out: ByteArray = ByteArray(32), off: Int = 0): ByteArray {
        if (Counters.enabled) Counters.current().c++
        for (k in 0 until 4) {
            var v = a[k]
            for (j in 0 until 8) { out[off + 8 * k + j] = v.toByte(); v = v ushr 8 }
        }
        return out
    }

    /** Случайный элемент поля (для разделения секрета). */
    @JvmStatic fun random(rnd: java.security.SecureRandom): LongArray {
        val b = ByteArray(32); rnd.nextBytes(b)
        if (Counters.enabled) Counters.current().r++
        return fromBytes(b)
    }

    /** Элемент поля из BigInteger (только для констант и тестов). */
    @JvmStatic fun fromBig(x: java.math.BigInteger): LongArray {
        val v = x.mod(java.math.BigInteger.valueOf(2).pow(255).subtract(java.math.BigInteger.valueOf(19)))
        val r = LongArray(4)
        for (k in 0 until 4) r[k] = v.shiftRight(64 * k).toLong()
        return r
    }

    @JvmStatic fun toBig(a: LongArray): java.math.BigInteger {
        var v = java.math.BigInteger.ZERO
        for (k in 3 downTo 0) v = v.shiftLeft(64).add(java.math.BigInteger(java.lang.Long.toUnsignedString(a[k])))
        return v
    }
}
