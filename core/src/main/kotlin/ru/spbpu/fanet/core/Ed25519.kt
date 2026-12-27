package ru.spbpu.fanet.core

import java.math.BigInteger

/**
 * Подпись Ed25519 (RFC 8032) на скрученной кривой Эдвардса −x² + y² = 1 + d·x²y².
 *
 * Точки — в расширенных координатах (X:Y:Z:T), формулы удвоения и сложения по ref10
 * (удвоение: 4 квадрата и 4 умножения, смешанное сложение: 7–8 умножений; таблица 15 отчёта).
 * Умножение точки на число — двоичным методом, двойное умножение при проверке — приёмом Шамира
 * (раздел 4.1.2 отчёта). Реализация не является постоянной по времени и предназначена
 * только для измерений.
 */
object Ed25519 {
    private val P_BIG: BigInteger = BigInteger.valueOf(2).pow(255).subtract(BigInteger.valueOf(19))
    private val D_BIG: BigInteger = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P_BIG)).mod(P_BIG)

    private val D2 = Fe.fromBig(D_BIG.shiftLeft(1))
    private val D = Fe.fromBig(D_BIG)
    private val SQRTM1 = Fe.fromBig(BigInteger.valueOf(2).modPow(P_BIG.subtract(BigInteger.ONE).shiftRight(2), P_BIG))

    /** Точка в расширенных координатах. */
    class P3(@JvmField val x: LongArray, @JvmField val y: LongArray, @JvmField val z: LongArray, @JvmField val t: LongArray) {
        constructor() : this(Fe.zero(), Fe.one(), Fe.one(), Fe.zero())   // Нейтральный элемент
        fun set(o: P3) { o.x.copyInto(x); o.y.copyInto(y); o.z.copyInto(z); o.t.copyInto(t) }
    }

    /** Точка, подготовленная для сложения: (Y+X, Y−X, Z, 2d·T); affine — признак Z = 1. */
    class Cached(@JvmField val ypx: LongArray, @JvmField val ymx: LongArray, @JvmField val z: LongArray,
                 @JvmField val t2d: LongArray, @JvmField val affine: Boolean)

    /** Базовая точка B: y = 4/5, x чётный. */
    @JvmField val B: P3
    private val B_CACHED: Cached

    init {
        val y = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P_BIG)).mod(P_BIG)
        val yb = Fe.toBytes(Fe.fromBig(y))
        B = decode(yb) ?: error("base point")
        B_CACHED = toCached(B, true)
    }

    // ---- операции над точками ----

    /** Удвоение (ref10 ge_p2_dbl + перевод в расширенные координаты). */
    @JvmStatic fun dbl(r: P3, p: P3) {
        val xx = LongArray(4); val zz = LongArray(4); val tt = LongArray(4); val yy = LongArray(4); val t0 = LongArray(4)
        Fe.sq(xx, p.x)
        Fe.sq(zz, p.y)
        Fe.sq(tt, p.z); Fe.add(tt, tt, tt)
        Fe.add(yy, p.x, p.y)
        Fe.sq(t0, yy)
        Fe.add(yy, zz, xx)
        Fe.sub(zz, zz, xx)
        Fe.sub(xx, t0, yy)
        Fe.sub(tt, tt, zz)
        p1p1ToP3(r, xx, yy, zz, tt)
    }

    private fun p1p1ToP3(r: P3, x: LongArray, y: LongArray, z: LongArray, t: LongArray) {
        Fe.mul(r.x, x, t)
        Fe.mul(r.y, y, z)
        Fe.mul(r.z, z, t)
        Fe.mul(r.t, x, y)
    }

    /** R = p + q (sign = +1) или p − q (sign = −1). */
    @JvmStatic fun add(r: P3, p: P3, q: Cached, sign: Int = 1) {
        val x = LongArray(4); val y = LongArray(4); val z = LongArray(4); val t = LongArray(4); val t0 = LongArray(4)
        Fe.add(x, p.y, p.x)
        Fe.sub(y, p.y, p.x)
        if (sign > 0) { Fe.mul(z, x, q.ypx); Fe.mul(y, y, q.ymx) }
        else { Fe.mul(z, x, q.ymx); Fe.mul(y, y, q.ypx) }
        Fe.mul(t, q.t2d, p.t)
        if (q.affine) Fe.add(t0, p.z, p.z)
        else { Fe.mul(x, p.z, q.z); Fe.add(t0, x, x) }
        Fe.sub(x, z, y)
        Fe.add(y, z, y)
        if (sign > 0) { Fe.add(z, t0, t); Fe.sub(t, t0, t) }
        else { Fe.sub(z, t0, t); Fe.add(t, t0, t) }
        p1p1ToP3(r, x, y, z, t)
    }

    @JvmStatic fun toCached(p: P3, affine: Boolean = false): Cached {
        val ypx = LongArray(4); val ymx = LongArray(4); val t2d = LongArray(4)
        Fe.add(ypx, p.y, p.x); Fe.sub(ymx, p.y, p.x); Fe.mul(t2d, p.t, D2)
        return Cached(ypx, ymx, Fe.copy(p.z), t2d, affine)
    }

    /** Кодирование точки (RFC 8032): одно обращение и два умножения. */
    @JvmStatic fun encode(p: P3): ByteArray {
        val zi = LongArray(4); val x = LongArray(4); val y = LongArray(4)
        Fe.inv(zi, p.z)
        Fe.mul(x, p.x, zi)
        Fe.mul(y, p.y, zi)
        val out = Fe.toBytes(y)
        if (Fe.isNegative(x)) out[31] = (out[31].toInt() or 0x80).toByte()
        return out
    }

    /** Декодирование точки (RFC 8032, 5.1.3); null, если строка не задаёт точку. */
    @JvmStatic fun decode(s: ByteArray): P3? {
        val sign = (s[31].toInt() ushr 7) and 1
        val yb = s.copyOf(32); yb[31] = (yb[31].toInt() and 0x7f).toByte()
        val y = Fe.fromBytes(yb)
        if (!Fe.toBytes(y).contentEquals(yb)) return null          // Неканоническое y
        val u = LongArray(4); val v = LongArray(4); val y2 = LongArray(4)
        Fe.sq(y2, y)
        Fe.sub(u, y2, Fe.one())
        Fe.mul(v, y2, D); Fe.add(v, v, Fe.one())
        val v3 = LongArray(4); val v7 = LongArray(4); val x = LongArray(4); val t = LongArray(4)
        Fe.sq(v3, v); Fe.mul(v3, v3, v)                 // V³
        Fe.sq(v7, v3); Fe.mul(v7, v7, v)                // V⁷
        Fe.mul(t, u, v7)
        Fe.pow22523(t, t)
        Fe.mul(x, u, v3); Fe.mul(x, x, t)               // X = u v³ (u v⁷)^((p−5)/8)
        val vx2 = LongArray(4)
        Fe.sq(vx2, x); Fe.mul(vx2, vx2, v)
        val negU = LongArray(4); Fe.neg(negU, u)
        if (!Fe.eq(vx2, u)) {
            if (Fe.eq(vx2, negU)) Fe.mul(x, x, SQRTM1) else return null
        }
        if (Fe.isZero(x) && sign == 1) return null
        if ((if (Fe.isNegative(x)) 1 else 0) != sign) Fe.neg(x, x)
        val p = P3(x, y, Fe.one(), LongArray(4))
        Fe.mul(p.t, x, y)
        return p
    }

    private fun bit(s: LongArray, i: Int): Int = ((s[i ushr 6] ushr (i and 63)) and 1L).toInt()

    /** K · B двоичным методом слева направо по nbits разрядам. */
    @JvmStatic fun scalarMultBase(k: LongArray, nbits: Int): P3 {
        val r = P3()
        for (i in nbits - 1 downTo 0) {
            dbl(r, r)
            if (bit(k, i) == 1) add(r, r, B_CACHED)
        }
        return r
    }

    /** S·B − k·A одновременным умножением (приём Шамира); A задана предвычисленной формой. */
    @JvmStatic fun doubleScalarMultVar(s: LongArray, k: LongArray, a: Cached, nbits: Int = 253): P3 {
        // B − A: одно сложение точек
        val bma = P3(); add(bma, B, a, -1)
        val bmaC = toCached(bma)
        val r = P3()
        for (i in nbits - 1 downTo 0) {
            dbl(r, r)
            val sb = bit(s, i); val kb = bit(k, i)
            when {
                sb == 1 && kb == 1 -> add(r, r, bmaC)
                sb == 1 -> add(r, r, B_CACHED)
                kb == 1 -> add(r, r, a, -1)
            }
        }
        return r
    }

    // ---- ключи и подпись ----

    /** Ключевая пара, вычисляемая из 32-байтового начального значения (seed) по RFC 8032. */
    class KeyPair(seed: ByteArray) {
        @JvmField val scalar: LongArray      // A mod L
        @JvmField val prefix: ByteArray
        @JvmField val publicKey: ByteArray
        init {
            val h = java.security.MessageDigest.getInstance("SHA-512").digest(seed)
            val a = h.copyOf(32)
            a[0] = (a[0].toInt() and 248).toByte()
            a[31] = ((a[31].toInt() and 63) or 64).toByte()
            prefix = h.copyOfRange(32, 64)
            val aw = LongArray(4)      // A < 2^255 как 256-разрядное число, без приведения
            for (w in 0 until 4) for (j in 7 downTo 0) aw[w] = (aw[w] shl 8) or (a[8 * w + j].toLong() and 0xff)
            scalar = ModL.reduce256(a)
            publicKey = encode(scalarMultBase(aw, 255))
        }
    }

    /** Открытый ключ партнёра, декодированный и подготовленный заранее (до выполнения протокола). */
    class PublicKey(@JvmField val bytes: ByteArray) {
        @JvmField val point: P3 = decode(bytes) ?: throw IllegalArgumentException("bad public key")
        @JvmField val cached: Cached = toCached(point, true)
    }

    @JvmStatic fun sign(kp: KeyPair, msg: ByteArray): ByteArray {
        val r = ModL.reduce512(Sym.sha512(kp.prefix, msg))
        val rEnc = encode(scalarMultBase(r, 253))
        val k = ModL.reduce512(Sym.sha512(rEnc, kp.publicKey, msg))
        val s = LongArray(4)
        ModL.mul(s, k, kp.scalar)
        ModL.add(s, r, s)
        return rEnc + ModL.toBytes(s)
    }

    @JvmStatic fun verify(pk: PublicKey, msg: ByteArray, sig: ByteArray): Boolean {
        if (sig.size != 64) return false
        val rEnc = sig.copyOfRange(0, 32)
        val sBytes = sig.copyOfRange(32, 64)
        val sBig = BigInteger(1, sBytes.reversedArray())
        if (sBig >= ModL.L_BIG) return false
        val s = ModL.fromBig(sBig)
        val k = ModL.reduce512(Sym.sha512(rEnc, pk.bytes, msg))
        val rp = doubleScalarMultVar(s, k, pk.cached)
        return encode(rp).contentEquals(rEnc)
    }
}
