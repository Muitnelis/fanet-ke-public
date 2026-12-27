package ru.spbpu.fanet.core.proto

import ru.spbpu.fanet.core.Ed25519
import ru.spbpu.fanet.core.Fe
import ru.spbpu.fanet.core.Shamir
import ru.spbpu.fanet.core.Sym
import ru.spbpu.fanet.core.X25519
import ru.spbpu.fanet.core.net.Transport
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Протокол установления ключей в режиме присоединения со всеми участниками.
 * Экземпляр создаётся по ключевому материалу узла (подготовка не учитывается в счётчиках),
 * run() выполняет одно присоединение и возвращает выработанные ключи: номер партнёра → ключ.
 */
interface KeyProtocol {
    val name: String
    fun run(net: Transport, rnd: SecureRandom): Map<Int, ByteArray>
}

/** PAIRWISE_INV — парный протокол с вычислением λ во время выполнения (раздел 4.4 и 5.4 отчёта: 5M + 7A + 1I). */
enum class ProtocolKind { GROUP, PAIRWISE, DH25519, DHP256, PAIRWISE_INV }

fun createProtocol(kind: ProtocolKind, setup: NodeSetup): KeyProtocol = when (kind) {
    ProtocolKind.GROUP -> GroupProtocol(setup)
    ProtocolKind.PAIRWISE -> PairwiseProtocol(setup)
    ProtocolKind.PAIRWISE_INV -> PairwiseProtocol(setup, runtimeLambda = true)
    ProtocolKind.DH25519 -> SignedDhProtocol(setup)
    ProtocolKind.DHP256 -> SignedDhP256Protocol(setup)
}

internal object Codec {
    fun pack(vararg xs: LongArray): ByteArray {
        val out = ByteArray(32 * xs.size)
        xs.forEachIndexed { i, x -> Fe.toBytes(x, out, 32 * i) }
        return out
    }
    fun pack(xs: List<LongArray>): ByteArray = pack(*xs.toTypedArray())
    fun unpack(b: ByteArray, count: Int, off: Int = 0): List<LongArray> = List(count) { Fe.fromBytes(b, off + 32 * it) }
    fun confirmBlock(from: Int, to: Int): ByteArray =
        ByteBuffer.allocate(16).putInt(from).putInt(to).putLong(0x4B45594F4BL).array()   // "KEYOK"
}

/**
 * Групповой протокол на основе гомоморфного разделения секрета ([17, 18], раздел 4.3 отчёта),
 * вариант без проверки долей. Числа операций должны совпасть с (30), (31), объём данных — с (32).
 */
class GroupProtocol(private val s: NodeSetup) : KeyProtocol {
    override val name = "group"
    private val n = s.n

    companion object {
        const val T_ZETA = 11; const val T_MASK = 12; const val T_STEP2 = 13; const val T_STEP3 = 14
        const val T_STEP4 = 15; const val T_TO_Z = 16; const val T_CONF = 17
    }

    override fun run(net: Transport, rnd: SecureRandom): Map<Int, ByteArray> =
        if (s.id == 0) runZ(net, rnd) else runY(net, rnd)

    private fun runZ(net: Transport, rnd: SecureRandom): Map<Int, ByteArray> {
        val xs = s.xs
        // Шаг 1: разделение ζ на n + 1 долю с порогом n + 1; маскирование своей доли
        val zetaPoly = Shamir.randomPoly(Fe.random(rnd), n + 1, rnd)
        for (j in 1..n) net.send(j, T_ZETA, Codec.pack(Shamir.eval(zetaPoly, xs[j])))
        val masked = LongArray(4)
        Fe.add(masked, s.groupShare, Shamir.eval(zetaPoly, xs[0]))
        net.broadcast((1..n).toList(), T_MASK, Codec.pack(masked))
        // Шаг 4 (приём): от каждого Y_j — n долей в точке x_Z и n сумм
        val sharesAtZ = Array(n + 1) { emptyList<LongArray>() }
        val sums = Array(n + 1) { emptyList<LongArray>() }
        for (j in 1..n) {
            val v = Codec.unpack(net.recv(j, T_TO_Z), 2 * n)
            sharesAtZ[j] = v.subList(0, n); sums[j] = v.subList(n, 2 * n)
        }
        val keys = HashMap<Int, ByteArray>()
        for (i in 1..n) {
            val own = Fe.copy(s.groupShare)
            for (j in 1..n) Fe.add(own, own, sharesAtZ[j][i - 1])
            val values = (1..n).map { j -> sums[j][i - 1] } + listOf(own)
            keys[i] = Fe.toBytes(Shamir.recover(s.lambdaAll, values))
        }
        // Шаг 5: подтверждение ключей
        val aes = HashMap<Int, Sym.AesKey>()
        for (i in 1..n) {
            val a = Sym.AesKey(keys.getValue(i).copyOf(16)); aes[i] = a
            net.send(i, T_CONF, a.encryptBlock(Codec.confirmBlock(0, i)))
        }
        for (i in 1..n) {
            val got = net.recv(i, T_CONF)
            check(got.contentEquals(aes.getValue(i).encryptBlock(Codec.confirmBlock(i, 0)))) { "Z: key confirmation failed with Y$i" }
        }
        return keys
    }

    private fun runY(net: Transport, rnd: SecureRandom): Map<Int, ByteArray> {
        val j = s.id; val xs = s.xs
        // Шаг 1 (приём)
        net.recv(0, T_ZETA); net.recv(0, T_MASK)
        // Шаг 2: n чисел ξ_{j,i} разделяются на n долей с порогом n
        val xi = List(n) { Fe.random(rnd) }
        val polys2 = xi.map { Shamir.randomPoly(it, n, rnd) }
        val share2 = Array(n + 1) { m -> if (m == 0) emptyList() else polys2.map { Shamir.eval(it, xs[m]) } }
        for (m in 1..n) if (m != j) net.send(m, T_STEP2, Codec.pack(share2[m]))
        val recv2 = Array(n + 1) { m -> if (m == 0) emptyList() else if (m == j) share2[j] else emptyList() }
        for (m in 1..n) if (m != j) recv2[m] = Codec.unpack(net.recv(m, T_STEP2), n)
        // Шаг 3: суммы долей для каждого ключа; своя сумма и n − 1 чужих — для восстановления K_j
        val sum3 = List(n) { i ->
            val t = Fe.copy(s.groupShare)
            for (m in 1..n) Fe.add(t, t, recv2[m][i])
            t
        }
        for (i in 1..n) if (i != j) net.send(i, T_STEP3, Codec.pack(sum3[i - 1]))
        val vals = (1..n).map { m -> if (m == j) sum3[j - 1] else Codec.unpack(net.recv(m, T_STEP3), 1)[0] }
        val kj = Shamir.recover(s.lambdaActive, vals)
        // Шаг 4: те же ξ разделяются на n + 1 долю с порогом n + 1 (включая долю для Z)
        val polys4 = xi.map { Shamir.randomPoly(it, n + 1, rnd) }
        val share4 = Array(n + 1) { m -> polys4.map { Shamir.eval(it, xs[m]) } }
        for (m in 1..n) if (m != j) net.send(m, T_STEP4, Codec.pack(share4[m]))
        val recv4 = Array(n + 1) { m -> if (m == j) share4[j] else emptyList() }
        for (m in 1..n) if (m != j) recv4[m] = Codec.unpack(net.recv(m, T_STEP4), n)
        val sum4 = List(n) { i ->
            val t = Fe.copy(s.groupShare)
            for (m in 1..n) Fe.add(t, t, recv4[m][i])
            t
        }
        net.send(0, T_TO_Z, Codec.pack(share4[0] + sum4))
        // Шаг 5: подтверждение ключа K_j с узлом Z
        val key = Fe.toBytes(kj)
        val aes = Sym.AesKey(key.copyOf(16))
        net.send(0, T_CONF, aes.encryptBlock(Codec.confirmBlock(j, 0)))
        val got = net.recv(0, T_CONF)
        check(got.contentEquals(aes.encryptBlock(Codec.confirmBlock(0, j)))) { "Y$j: key confirmation failed" }
        return mapOf(0 to key)
    }
}

/**
 * Парный протокол на основе двух схем Шамира с порогом 2 ([7, 8], раздел 4.4, таблица 20 отчёта).
 * Z выполняет протокол с каждым Y_i по очереди; Y_i — один раз.
 */
class PairwiseProtocol(private val s: NodeSetup, private val runtimeLambda: Boolean = false) : KeyProtocol {
    override val name = if (runtimeLambda) "pairwise_inv" else "pairwise"
    companion object {
        const val T_MSG = 21
    }

    override fun run(net: Transport, rnd: SecureRandom): Map<Int, ByteArray> {
        val partners = if (s.id == 0) (1..s.n).toList() else listOf(0)
        val keys = HashMap<Int, ByteArray>()
        for (p in partners) keys[p] = once(p, net, rnd)
        return keys
    }

    private fun once(p: Int, net: Transport, rnd: SecureRandom): ByteArray {
        val me = s.id
        val initiator = me == 0
        val xMe = s.xs[me]; val xP = s.xs[p]
        val (lMe, lP) = s.pairLambda.getValue(p)
        // Шаг 1: случайный многочлен c + a·x, доли в точке своей и партнёра
        val c = Fe.random(rnd); val a = Fe.random(rnd)
        val c1 = LongArray(4); val c2 = LongArray(4)
        Fe.mul(c1, a, xMe); Fe.add(c1, c, c1)
        Fe.mul(c2, a, xP); Fe.add(c2, c, c2)
        // Шаг 2: маскирование своей доли (инициатор — схема 1, ответчик — схема 2)
        val masked = LongArray(4)
        Fe.add(masked, if (initiator) s.pairShare1 else s.pairShare2, c1)
        val msg = ByteBuffer.allocate(72).putInt(me).putInt(p).put(Codec.pack(masked, c2)).array()
        net.send(p, T_MSG, msg)
        // Шаг 3: приём (маскированная доля партнёра, доля для меня)
        val r = net.recv(p, T_MSG)
        val (pMasked, forMe) = Codec.unpack(r, 2, 8)
        val v = LongArray(4)
        Fe.add(v, if (initiator) s.pairShare2 else s.pairShare1, forMe)
        // Шаг 4: восстановление по двум точкам (своя и партнёра): при известных λ — 2M + 1A;
        // с λ во время выполнения (вариант раздела 5.4) — (x_P·v − x_Me·θ_P)/(x_P − x_Me): 3M + 2A + 1I
        val rec = if (!runtimeLambda) Shamir.recover(listOf(lMe, lP), listOf(v, pMasked)) else {
            val num = LongArray(4); val t = LongArray(4); val d = LongArray(4)
            Fe.mul(num, xP, v); Fe.mul(t, xMe, pMasked); Fe.sub(num, num, t)
            Fe.sub(d, xP, xMe); Fe.inv(d, d)
            Fe.mul(num, num, d); num
        }
        // Шаг 5: ключ
        Fe.add(rec, c, rec)
        return Fe.toBytes(rec)
    }
}

/**
 * Протокол Диффи — Хеллмана с подписью (процедура 1 [17], раздел 4.1 отчёта) на Curve25519:
 * эфемерный обмен X25519, подпись Ed25519, ключ K = SHA-256(общая точка).
 * Открытые ключи подписи партнёров загружены заранее (основной вариант расчёта).
 */
class SignedDhProtocol(private val s: NodeSetup) : KeyProtocol {
    override val name = "dh25519"
    companion object {
        const val T_MSG = 31
        /**
         * Допустимое расхождение метки времени. В прогоне протоколов (телефон и ноутбук) проверка ослаблена:
         * часы устройств могут расходиться; вычислительный объём проверки от этого не меняется.
         */
        @JvmField @Volatile var tsWindowMs = 60_000L
    }

    private val kp = Ed25519.KeyPair(s.edSeed)
    private val peerKeys = s.peerPublicKeys.mapValues { Ed25519.PublicKey(it.value) }

    override fun run(net: Transport, rnd: SecureRandom): Map<Int, ByteArray> {
        val partners = if (s.id == 0) (1..s.n).toList() else listOf(0)
        val keys = HashMap<Int, ByteArray>()
        for (p in partners) keys[p] = once(p, net, rnd)
        return keys
    }

    /** Сообщение: ID (4 байта) ‖ Q_эф (32) ‖ TS (8) ‖ подпись (64) = 108 байт = 864 бита. */
    private fun makeMessage(ephPub: ByteArray): ByteArray {
        val data = ByteBuffer.allocate(44).putInt(s.id).put(ephPub).putLong(System.currentTimeMillis()).array()
        return data + Ed25519.sign(kp, data)
    }

    private fun checkMessage(p: Int, m: ByteArray): ByteArray {
        require(m.size == 108)
        val bb = ByteBuffer.wrap(m)
        check(bb.getInt(0) == p) { "unexpected sender id" }
        val ts = bb.getLong(36)
        check(Math.abs(System.currentTimeMillis() - ts) <= tsWindowMs) { "stale timestamp" }
        check(Ed25519.verify(peerKeys.getValue(p), m.copyOfRange(0, 44), m.copyOfRange(44, 108))) { "bad signature from $p" }
        return m.copyOfRange(4, 36)
    }

    private fun once(p: Int, net: Transport, rnd: SecureRandom): ByteArray {
        val eph = X25519.clamp(ByteArray(32).also { rnd.nextBytes(it) })
        if (ru.spbpu.fanet.core.Counters.enabled) ru.spbpu.fanet.core.Counters.current().r++
        val peerEph: ByteArray
        if (s.id == 0) {
            net.send(p, T_MSG, makeMessage(X25519.publicKey(eph)))
            peerEph = checkMessage(p, net.recv(p, T_MSG))
        } else {
            peerEph = checkMessage(p, net.recv(p, T_MSG))
            net.send(p, T_MSG, makeMessage(X25519.publicKey(eph)))
        }
        val shared = X25519.scalarMult(eph, peerEph)
        return Sym.sha256(shared)
    }
}

/**
 * Протокол Диффи — Хеллмана с подписью на кривой P-256 (процедура 1 [17], раздел 4.1.3 отчёта):
 * ECDHE с подписью ECDSA. Сообщение: ID (4 байта) ‖ Q_эф в несжатом виде (64) ‖ TS (8) ‖ подпись (r, s) (64)
 * = 140 байт = 1120 бит; подписываемые данные — 76 байт, два блока SHA-256; ключ — SHA-256 абсциссы общей точки.
 * Открытый эфемерный ключ партнёра на принадлежность кривой не проверяется (в модели этого нет).
 */
class SignedDhP256Protocol(private val s: NodeSetup) : KeyProtocol {
    override val name = "dhp256"
    companion object { const val T_MSG = 32 }

    private val kp = ru.spbpu.fanet.core.P256.KeyPair(java.math.BigInteger(1, s.p256Priv))
    private val peerKeys = s.p256Peers.mapValues { ru.spbpu.fanet.core.P256.fromBytes(it.value, 0) to ru.spbpu.fanet.core.P256.fromBytes(it.value, 32) }

    override fun run(net: Transport, rnd: SecureRandom): Map<Int, ByteArray> {
        val partners = if (s.id == 0) (1..s.n).toList() else listOf(0)
        val keys = HashMap<Int, ByteArray>()
        for (p in partners) keys[p] = once(p, net, rnd)
        return keys
    }

    private fun makeMessage(ephPub: ByteArray, rnd: SecureRandom): ByteArray {
        val data = ByteBuffer.allocate(76).putInt(s.id).put(ephPub).putLong(System.currentTimeMillis()).array()
        return data + ru.spbpu.fanet.core.P256.sign(kp, data, rnd)
    }

    private fun checkMessage(p: Int, m: ByteArray): Pair<LongArray, LongArray> {
        require(m.size == 140)
        val bb = ByteBuffer.wrap(m)
        check(bb.getInt(0) == p) { "unexpected sender id" }
        val ts = bb.getLong(68)
        check(Math.abs(System.currentTimeMillis() - ts) <= SignedDhProtocol.tsWindowMs) { "stale timestamp" }
        val (qx, qy) = peerKeys.getValue(p)
        check(ru.spbpu.fanet.core.P256.verify(qx, qy, m.copyOfRange(0, 76), m.copyOfRange(76, 140))) { "bad signature from $p" }
        return ru.spbpu.fanet.core.P256.fromBytes(m, 4) to ru.spbpu.fanet.core.P256.fromBytes(m, 36)
    }

    private fun once(p: Int, net: Transport, rnd: SecureRandom): ByteArray {
        val P = ru.spbpu.fanet.core.P256
        val eph = P.randomScalar(rnd)
        val (ex, ey) = P.toAffine(P.mulPoint(eph, P.gx, P.gy))
        val ephPub = P.toBytes(ex) + P.toBytes(ey!!)
        val peer: Pair<LongArray, LongArray>
        if (s.id == 0) {
            net.send(p, T_MSG, makeMessage(ephPub, rnd))
            peer = checkMessage(p, net.recv(p, T_MSG))
        } else {
            peer = checkMessage(p, net.recv(p, T_MSG))
            net.send(p, T_MSG, makeMessage(ephPub, rnd))
        }
        val sx = P.toAffine(P.mulPoint(eph, peer.first, peer.second), needY = false).first
        return Sym.sha256(P.toBytes(sx))
    }
}
