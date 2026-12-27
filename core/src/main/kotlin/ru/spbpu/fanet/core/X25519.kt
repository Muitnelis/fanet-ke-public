package ru.spbpu.fanet.core

/**
 * X25519 (RFC 7748): лестница Монтгомери на кривой Curve25519, только координата x.
 * Шаг лестницы: 5 умножений, 4 квадрата, умножение на a24 = 121665 (считается как M),
 * 8 сложений — 10 M и 8 A; по завершении одно обращение и одно умножение (формула (27) отчёта).
 */
object X25519 {
    private val A24 = Fe.of(121665)
    @JvmField val BASE_U: ByteArray = ByteArray(32).also { it[0] = 9 }

    /** Приведение 32 случайных байт к скаляру по RFC 7748. */
    @JvmStatic fun clamp(k: ByteArray): ByteArray {
        val s = k.copyOf(32)
        s[0] = (s[0].toInt() and 248).toByte()
        s[31] = ((s[31].toInt() and 127) or 64).toByte()
        return s
    }

    /** Результат k · u (32 байта). Скаляр должен быть уже приведён функцией clamp. */
    @JvmStatic fun scalarMult(k: ByteArray, u: ByteArray): ByteArray {
        val x1 = Fe.fromBytes(u)
        val x2 = Fe.one(); val z2 = Fe.zero()
        val x3 = Fe.copy(x1); val z3 = Fe.one()
        val a = Fe.zero(); val aa = Fe.zero(); val b = Fe.zero(); val bb = Fe.zero()
        val e = Fe.zero(); val c = Fe.zero(); val d = Fe.zero(); val da = Fe.zero(); val cb = Fe.zero()
        var swap = 0L
        for (t in 254 downTo 0) {
            val kt = ((k[t ushr 3].toInt() ushr (t and 7)) and 1).toLong()
            swap = swap xor kt
            Fe.cswap(x2, x3, swap); Fe.cswap(z2, z3, swap)
            swap = kt
            Fe.add(a, x2, z2)
            Fe.sq(aa, a)
            Fe.sub(b, x2, z2)
            Fe.sq(bb, b)
            Fe.sub(e, aa, bb)
            Fe.add(c, x3, z3)
            Fe.sub(d, x3, z3)
            Fe.mul(da, d, a)
            Fe.mul(cb, c, b)
            Fe.add(x3, da, cb); Fe.sq(x3, x3)
            Fe.sub(z3, da, cb); Fe.sq(z3, z3); Fe.mul(z3, x1, z3)
            Fe.mul(x2, aa, bb)
            Fe.mul(z2, A24, e); Fe.add(z2, aa, z2); Fe.mul(z2, e, z2)
        }
        Fe.cswap(x2, x3, swap); Fe.cswap(z2, z3, swap)
        Fe.inv(z2, z2)
        Fe.mul(x2, x2, z2)
        return Fe.toBytes(x2)
    }

    @JvmStatic fun publicKey(sk: ByteArray): ByteArray = scalarMult(sk, BASE_U)
}
