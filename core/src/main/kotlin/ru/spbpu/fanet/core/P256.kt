package ru.spbpu.fanet.core

import java.math.BigInteger
import java.security.SecureRandom

/**
 * Кривая P-256 (FIPS 186-5): поле 𝔽ₚ, p = 2²⁵⁶ − 2²²⁴ + 2¹⁹² + 2⁹⁶ − 1, кривая y² = x³ − 3x + b, порядок группы q.
 * Алгоритмы — как в разделе 4.1 отчёта (оценка сверху, наиболее простые методы):
 *  - умножение в поле M_p: «в столбик» на 4 × 64-разрядных словах и приведение Солинаса (FIPS 186, D.2.3);
 *  - сложение и вычитание — A; умножение на малую константу — сложениями (×2 — одно, ×3 и ×4 — два, ×8 — три);
 *  - обращение I_p = z^(p−2) цепочкой (255 квадратов и 14 умножений), считается одной операцией;
 *  - точки в координатах Якоби: удвоение dbl-2001-b (3M + 5S: 8 M_p, 18 A), смешанное сложение madd-2004-hmv
 *    (8M + 3S: 11 M_p, 7 A) — таблица 13 отчёта;
 *  - умножение точки на число — двоичный метод слева направо; u₁G + u₂Q — приём Шамира с точкой G + Q,
 *    вычисленной в аффинных координатах (I_p, 3 M_p, 6 A);
 *  - операции по модулю q (ECDSA) — через BigInteger с подсчётом M_q, A_q, I_q (их 7 за выполнение протокола;
 *    на энергию это не влияет).
 * Числа хранятся как LongArray(4), младшее слово первым.
 */
object P256 {
    val P = longArrayOf(-1L, 0x00000000FFFFFFFFL, 0L, -0x00000000FFFFFFFFL)   // Ffffffff00000001 0 00000000ffffffff ffffffffffffffff
    val pBig: BigInteger = BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16)
    val q: BigInteger = BigInteger("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16)
    val bBig: BigInteger = BigInteger("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16)
    val gx: LongArray = fromBig(BigInteger("6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296", 16))
    val gy: LongArray = fromBig(BigInteger("4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5", 16))

    private fun ltu(a: Long, b: Long) = (a xor Long.MIN_VALUE) < (b xor Long.MIN_VALUE)

    fun fromBig(x: BigInteger): LongArray {
        val r = LongArray(4); var v = x
        for (i in 0 until 4) { r[i] = v.toLong(); v = v.shiftRight(64) }
        return r
    }
    fun toBig(a: LongArray): BigInteger {
        var r = BigInteger.ZERO
        for (i in 3 downTo 0) r = r.shiftLeft(64).or(BigInteger(java.lang.Long.toUnsignedString(a[i])))
        return r
    }
    fun toBytes(a: LongArray): ByteArray {   // 32 байта, старший первым (как в стандарте)
        if (Counters.enabled) Counters.current().c++
        val b = ByteArray(32)
        for (i in 0 until 4) for (k in 0 until 8) b[31 - 8 * i - k] = (a[i] ushr (8 * k)).toByte()
        return b
    }
    fun fromBytes(b: ByteArray, off: Int = 0): LongArray {
        if (Counters.enabled) Counters.current().c++
        val r = LongArray(4)
        for (i in 0 until 4) { var v = 0L; for (k in 7 downTo 0) v = (v shl 8) or (b[off + 31 - 8 * i - k].toLong() and 0xff); r[i] = v }
        return r
    }

    private fun geP(a: LongArray): Boolean {
        for (i in 3 downTo 0) if (a[i] != P[i]) return !ltu(a[i], P[i])
        return true
    }
    private fun subPRaw(r: LongArray) {
        var bw = 0L
        for (i in 0 until 4) {
            val d = r[i] - P[i]; val b1 = if (ltu(r[i], P[i])) 1L else 0L
            val e = d - bw; val b2 = if (ltu(d, bw)) 1L else 0L
            r[i] = e; bw = b1 or b2
        }
    }
    private fun addPRaw(r: LongArray) {
        var c = 0L
        for (i in 0 until 4) {
            val s = r[i] + P[i]; val c1 = if (ltu(s, r[i])) 1L else 0L
            val t = s + c; val c2 = if (ltu(t, s)) 1L else 0L
            r[i] = t; c = c1 or c2
        }
    }

    // ---------------- поле ----------------

    /** R = a + b mod p (A). */
    fun add(r: LongArray, a: LongArray, b: LongArray) {
        if (Counters.enabled) Counters.current().a++
        var c = 0L
        for (i in 0 until 4) {
            val s = a[i] + b[i]; val c1 = if (ltu(s, a[i])) 1L else 0L
            val t = s + c; val c2 = if (ltu(t, s)) 1L else 0L
            r[i] = t; c = c1 or c2
        }
        if (c != 0L || geP(r)) subPRaw(r)
    }

    /** R = a − b mod p (A). */
    fun sub(r: LongArray, a: LongArray, b: LongArray) {
        if (Counters.enabled) Counters.current().a++
        var bw = 0L
        for (i in 0 until 4) {
            val d = a[i] - b[i]; val b1 = if (ltu(a[i], b[i])) 1L else 0L
            val e = d - bw; val b2 = if (ltu(d, bw)) 1L else 0L
            r[i] = e; bw = b1 or b2
        }
        if (bw != 0L) addPRaw(r)
    }

    /** R = a · b mod p (M_p). */
    fun mul(r: LongArray, a: LongArray, b: LongArray) {
        val cnt = if (Counters.enabled) Counters.current() else null
        if (cnt != null && cnt.suppress == 0) cnt.mp++
        mulRaw(r, a, b)
    }
    fun sq(r: LongArray, a: LongArray) = mul(r, a, a)

    /** Рабочие переменные операций над точками (без выделения памяти на каждую операцию). */
    private class Scratch { val v = Array(10) { LongArray(4) } }
    private val tlS = ThreadLocal.withInitial { Scratch() }

    /**
     * Умножение в поле: произведение «в столбик» по
     * столбцам в трёхсловном аккумуляторе, затем приведение Солинаса — всё в локальных переменных, без массивов,
     * ThreadLocal и обнуления памяти: выделение и обнуление буферов на каждое умножение делало
 * его заметно дороже расчётного κ_Mp (docs/deviations.md).
     */
    private fun mulRaw(r: LongArray, a: LongArray, b: LongArray) {
        // 512-разрядное произведение t0…t7: s² = 16 умножений слов
        val a0 = a[0]; val a1 = a[1]; val a2 = a[2]; val a3 = a[3]
        val b0 = b[0]; val b1 = b[1]; val b2 = b[2]; val b3 = b[3]
        // Столбцы произведения раскрыты вручную: локальная функция с изменяемыми c0…c2 в Kotlin выделяла бы объекты
        var c0 = 0L; var c1 = 0L; var c2 = 0L; var lo: Long; var hi: Long
        lo = a0 * b0; hi = Fe.umulh(a0, b0); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t0 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a0 * b1; hi = Fe.umulh(a0, b1); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a1 * b0; hi = Fe.umulh(a1, b0); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t1 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a0 * b2; hi = Fe.umulh(a0, b2); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a1 * b1; hi = Fe.umulh(a1, b1); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a2 * b0; hi = Fe.umulh(a2, b0); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t2 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a0 * b3; hi = Fe.umulh(a0, b3); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a1 * b2; hi = Fe.umulh(a1, b2); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a2 * b1; hi = Fe.umulh(a2, b1); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a3 * b0; hi = Fe.umulh(a3, b0); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t3 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a1 * b3; hi = Fe.umulh(a1, b3); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a2 * b2; hi = Fe.umulh(a2, b2); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a3 * b1; hi = Fe.umulh(a3, b1); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t4 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a2 * b3; hi = Fe.umulh(a2, b3); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        lo = a3 * b2; hi = Fe.umulh(a3, b2); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t5 = c0; c0 = c1; c1 = c2; c2 = 0
        lo = a3 * b3; hi = Fe.umulh(a3, b3); c0 += lo; if (ltu(c0, lo)) hi++; c1 += hi; if (ltu(c1, hi)) c2++
        val t6 = c0; val t7 = c1
        // Приведение Солинаса (FIPS 186, D.2.3) по 32-разрядным словам w0…w15 (младшее первым):
        // R = s1 + 2s2 + 2s3 + s4 + s5 − s6 − s7 − s8 − s9; суммы — со знаком, в пределах ±2³⁶
        val M = 0xffffffffL
        val w0 = t0 and M; val w1 = t0 ushr 32; val w2 = t1 and M; val w3 = t1 ushr 32
        val w4 = t2 and M; val w5 = t2 ushr 32; val w6 = t3 and M; val w7 = t3 ushr 32
        val w8 = t4 and M; val w9 = t4 ushr 32; val w10 = t5 and M; val w11 = t5 ushr 32
        val w12 = t6 and M; val w13 = t6 ushr 32; val w14 = t7 and M; val w15 = t7 ushr 32
        var r0 = w0 + w8 + w9 - w11 - w12 - w13 - w14
        var r1 = w1 + w9 + w10 - w12 - w13 - w14 - w15
        var r2 = w2 + w10 + w11 - w13 - w14 - w15
        var r3 = w3 + 2 * w11 + 2 * w12 + w13 - w15 - w8 - w9
        var r4 = w4 + 2 * w12 + 2 * w13 + w14 - w9 - w10
        var r5 = w5 + 2 * w13 + 2 * w14 + w15 - w10 - w11
        var r6 = w6 + 3 * w14 + 2 * w15 + w13 - w8 - w9
        var r7 = w7 + 3 * w15 + w8 - w10 - w11 - w12 - w13
        // Переносы со знаком; перенос за 2²⁵⁶: 2²⁵⁶ ≡ 2²²⁴ − 2¹⁹² − 2⁹⁶ + 1 (mod p); два прохода (второй — перенос ≤ 1)
        var cy: Long
        var guard = 0
        while (true) {
            var v: Long
            v = r0; r0 = v and M; cy = v shr 32
            v = r1 + cy; r1 = v and M; cy = v shr 32
            v = r2 + cy; r2 = v and M; cy = v shr 32
            v = r3 + cy; r3 = v and M; cy = v shr 32
            v = r4 + cy; r4 = v and M; cy = v shr 32
            v = r5 + cy; r5 = v and M; cy = v shr 32
            v = r6 + cy; r6 = v and M; cy = v shr 32
            v = r7 + cy; r7 = v and M; cy = v shr 32
            if (cy == 0L) break
            r0 += cy; r3 -= cy; r6 -= cy; r7 += cy
            check(++guard < 10)
        }
        r[0] = r0 or (r1 shl 32); r[1] = r2 or (r3 shl 32); r[2] = r4 or (r5 shl 32); r[3] = r6 or (r7 shl 32)
        // Результат < 2²⁵⁶ < 2p: не больше одного вычитания p
        if (geP(r)) subPRaw(r)
    }

    private fun sqn(r: LongArray, a: LongArray, n: Int) { System.arraycopy(a, 0, r, 0, 4); repeat(n) { mul(r, r, r) } }

    /** R = z^(p−2) (I_p: квадраты и умножения цепочки в M_p не попадают). */
    fun inv(r: LongArray, z: LongArray) {
        val cnt = if (Counters.enabled) Counters.current() else null
        if (cnt != null) { cnt.ip++; cnt.suppress++ }
        try {
            val x2 = LongArray(4); val x4 = LongArray(4); val x6 = LongArray(4); val x8 = LongArray(4)
            val x14 = LongArray(4); val x16 = LongArray(4); val x30 = LongArray(4); val x32 = LongArray(4); val t = LongArray(4)
            mul(x2, z, z); mul(x2, x2, z)                    // X^(2²−1)
            sqn(t, x2, 2); mul(x4, t, x2)                   // 2⁴−1
            sqn(t, x4, 2); mul(x6, t, x2)                   // 2⁶−1
            sqn(t, x4, 4); mul(x8, t, x4)                   // 2⁸−1
            sqn(t, x8, 6); mul(x14, t, x6)                  // 2¹⁴−1
            sqn(t, x8, 8); mul(x16, t, x8)                  // 2¹⁶−1
            sqn(t, x16, 14); mul(x30, t, x14)               // 2³⁰−1
            sqn(t, x30, 2); mul(x32, t, x2)                 // 2³²−1
            // P − 2 = ffffffff 00000001 00000000 00000000 00000000 ffffffff ffffffff fffffffd
            sqn(t, x32, 32); mul(t, t, z)                   // … 00000001
            sqn(t, t, 96)                                   // Три нулевых слова
            sqn(t, t, 32); mul(t, t, x32)                   // Ffffffff
            sqn(t, t, 32); mul(t, t, x32)                   // Ffffffff
            sqn(t, t, 30); mul(t, t, x30)                   // 30 единиц
            sqn(t, t, 2); mul(r, t, z)                      // 01
        } finally { if (cnt != null) cnt.suppress-- }
    }

    // ---------------- точки ----------------

    /** Точка в координатах Якоби; z = 0 — бесконечно удалённая точка. */
    class Jac(val x: LongArray = LongArray(4), val y: LongArray = LongArray(4), val z: LongArray = LongArray(4)) {
        fun isInf() = z.all { it == 0L }
        fun set(o: Jac) { System.arraycopy(o.x, 0, x, 0, 4); System.arraycopy(o.y, 0, y, 0, 4); System.arraycopy(o.z, 0, z, 0, 4) }
        fun setAffine(ax: LongArray, ay: LongArray) {
            System.arraycopy(ax, 0, x, 0, 4); System.arraycopy(ay, 0, y, 0, 4); z.fill(0); z[0] = 1
        }
    }

    /** Удвоение dbl-2001-b (a = −3): 3 M + 5 S, 8 сложений, ×3, ×4 и дважды ×8 → 8 M_p, 18 A. */
    fun dbl(r: Jac, p: Jac) {
        if (p.isInf()) { r.set(p); return }
        val v = tlS.get().v
        val delta = v[0]; val gamma = v[1]; val beta = v[2]; val alpha = v[3]; val t1 = v[4]; val t2 = v[5]
        sq(delta, p.z)                         // S
        sq(gamma, p.y)                         // S
        mul(beta, p.x, gamma)                  // M
        sub(t1, p.x, delta); add(t2, p.x, delta)
        mul(alpha, t1, t2)                     // M
        add(t1, alpha, alpha); add(alpha, t1, alpha)          // ×3: 2 A
        // Z3 = (Y1 + Z1)² − γ − δ
        add(t1, p.y, p.z); sq(t1, t1); sub(t1, t1, gamma); sub(r.z, t1, delta)
        // X3 = α² − 8β
        // ×4 и ×8 от β считаются отдельно (2 и 3 сложения), как в таблице 13 отчёта
        val b4 = v[6]; val b8 = v[7]
        add(b4, beta, beta); add(b4, b4, b4)                  // ×4: 2 A
        add(b8, beta, beta); add(b8, b8, b8); add(b8, b8, b8) // ×8: 3 A
        sq(t2, alpha); sub(r.x, t2, b8)
        // Y3 = α(4β − X3) − 8γ²
        sub(t1, b4, r.x); mul(t1, alpha, t1)                  // M
        sq(t2, gamma)                                         // S
        add(t2, t2, t2); add(t2, t2, t2); add(t2, t2, t2)     // ×8: 3 A
        sub(r.y, t1, t2)
    }

    /** Смешанное сложение madd-2004-hmv (Q аффинная): 8 M + 3 S, 6 сложений, ×2 → 11 M_p, 7 A. */
    fun madd(r: Jac, p: Jac, qx: LongArray, qy: LongArray) {
        if (p.isInf()) { r.setAffine(qx, qy); return }
        val v = tlS.get().v
        val t1 = v[0]; val t2 = v[1]; val t3 = v[2]; val t4 = v[3]
        sq(t1, p.z)                    // S
        mul(t2, t1, p.z)               // M
        mul(t1, t1, qx)                // M
        mul(t2, t2, qy)                // M
        sub(t1, t1, p.x); sub(t2, t2, p.y)
        if (t1.all { it == 0L }) {
            if (t2.all { it == 0L }) { val a = Jac(); a.setAffine(qx, qy); dbl(r, a) }   // P = Q
            else { r.z.fill(0) }                                                          // P = −Q
            return
        }
        val z3 = v[8]; mul(z3, p.z, t1)              // M
        sq(t3, t1)                     // S
        mul(t4, t3, t1)                // M
        mul(t3, t3, p.x)               // M
        add(t1, t3, t3)                // ×2
        val x3 = v[9]; sq(x3, t2)                    // S
        sub(x3, x3, t1); sub(x3, x3, t4)
        sub(t3, t3, x3); mul(t3, t3, t2)                     // M
        mul(t4, t4, p.y)               // M
        sub(r.y, t3, t4)
        System.arraycopy(x3, 0, r.x, 0, 4); System.arraycopy(z3, 0, r.z, 0, 4)
    }

    /** Перевод в аффинные координаты: z⁻¹ (I_p), z⁻², x·z⁻² и, если нужна ордината, z⁻³ и y·z⁻³. */
    fun toAffine(p: Jac, needY: Boolean = true): Pair<LongArray, LongArray?> {
        check(!p.isInf())
        val zi = LongArray(4); inv(zi, p.z)
        val zi2 = LongArray(4); sq(zi2, zi)
        val x = LongArray(4); mul(x, p.x, zi2)
        if (!needY) return x to null
        val zi3 = LongArray(4); mul(zi3, zi2, zi)
        val y = LongArray(4); mul(y, p.y, zi3)
        return x to y
    }

    private fun bitLen(k: BigInteger) = k.bitLength()

    /** K·Q двоичным методом слева направо: (l − 1) удвоений и ≈ l/2 смешанных сложений. */
    fun mulPoint(k: BigInteger, qx: LongArray, qy: LongArray): Jac {
        val r = Jac()
        val n = bitLen(k)
        if (n == 0) return r
        r.setAffine(qx, qy)
        for (i in n - 2 downTo 0) {
            dbl(r, r)
            if (k.testBit(i)) madd(r, r, qx, qy)
        }
        return r
    }

    /** U₁G + u₂Q приёмом Шамира; G + Q вычисляется в аффинных координатах (I_p, 3 M_p, 6 A). */
    fun mulDouble(u1: BigInteger, u2: BigInteger, qx: LongArray, qy: LongArray): Jac {
        // G + Q в аффинных координатах: λ = (y₂ − y₁)/(x₂ − x₁), x₃ = λ² − x₁ − x₂, y₃ = λ(x₁ − x₃) − y₁
        val dx = LongArray(4); val dy = LongArray(4); sub(dx, qx, gx); sub(dy, qy, gy)
        val sx: LongArray; val sy: LongArray
        if (dx.all { it == 0L }) {   // Q = ±G — практически не встречается
            val s = Jac(); s.setAffine(gx, gy); if (dy.all { it == 0L }) dbl(s, s) else s.z.fill(0)
            if (s.isInf()) { sx = LongArray(4); sy = LongArray(4) } else { val a = toAffine(s); sx = a.first; sy = a.second!! }
        } else {
            val l = LongArray(4); inv(l, dx); mul(l, l, dy)
            sx = LongArray(4); sq(sx, l); sub(sx, sx, gx); sub(sx, sx, qx)
            sy = LongArray(4); sub(sy, gx, sx); mul(sy, l, sy); sub(sy, sy, gy)
        }
        val r = Jac()
        for (i in maxOf(bitLen(u1), bitLen(u2)) - 1 downTo 0) {
            dbl(r, r)
            val b1 = u1.testBit(i); val b2 = u2.testBit(i)
            when {
                b1 && b2 -> madd(r, r, sx, sy)
                b1 -> madd(r, r, gx, gy)
                b2 -> madd(r, r, qx, qy)
            }
        }
        return r
    }

    fun onCurve(x: LongArray, y: LongArray): Boolean {
        val xb = toBig(x); val yb = toBig(y)
        return yb.multiply(yb).subtract(xb.pow(3)).add(xb.multiply(BigInteger.valueOf(3))).subtract(bBig).mod(pBig).signum() == 0
    }

    // ---------------- по модулю q (ECDSA) ----------------

    private fun cnt() = if (Counters.enabled) Counters.current() else null
    private fun mq(a: BigInteger, b: BigInteger): BigInteger { cnt()?.let { it.mq++ }; return a.multiply(b).mod(q) }
    private fun aq(a: BigInteger, b: BigInteger): BigInteger { cnt()?.let { it.aq++ }; return a.add(b).mod(q) }
    private fun iq(a: BigInteger): BigInteger { cnt()?.let { it.iq++ }; return a.modInverse(q) }

    fun randomScalar(rnd: SecureRandom): BigInteger {
        if (Counters.enabled) Counters.current().r++
        while (true) { val k = BigInteger(256, rnd); if (k.signum() > 0 && k < q) return k }
    }

    private fun hashToInt(msg: ByteArray): BigInteger = BigInteger(1, Sym.sha256(msg)).mod(q)

    class KeyPair(val d: BigInteger) {
        val qx: LongArray; val qy: LongArray
        init { val a = toAffine(mulPoint(d, gx, gy)); qx = a.first; qy = a.second!! }
        val publicKey: ByteArray get() = toBytes(qx) + toBytes(qy)
    }

    /** Подпись ECDSA (r, s), 64 байта: R = ηG, r = x_R mod q, s = η⁻¹(h + r·d) mod q. */
    fun sign(kp: KeyPair, msg: ByteArray, rnd: SecureRandom): ByteArray {
        val h = hashToInt(msg)
        while (true) {
            val eta = randomScalar(rnd)
            val r = toBig(toAffine(mulPoint(eta, gx, gy), needY = false).first).mod(q)
            if (r.signum() == 0) continue
            val s = mq(iq(eta), aq(h, mq(r, kp.d)))
            if (s.signum() == 0) continue
            return toBytes(fromBig(r)) + toBytes(fromBig(s))
        }
    }

    /** Проверка ECDSA: ω = s⁻¹, u₁ = hω, u₂ = rω, x(u₁G + u₂Q) mod q = r. */
    fun verify(qx: LongArray, qy: LongArray, msg: ByteArray, sig: ByteArray): Boolean {
        if (sig.size != 64) return false
        val r = BigInteger(1, sig.copyOfRange(0, 32)); val s = BigInteger(1, sig.copyOfRange(32, 64))
        if (r.signum() <= 0 || r >= q || s.signum() <= 0 || s >= q) return false
        val h = hashToInt(msg)
        val w = iq(s)
        val pt = mulDouble(mq(h, w), mq(r, w), qx, qy)
        if (pt.isInf()) return false
        return toBig(toAffine(pt, needY = false).first).mod(q) == r
    }
}
