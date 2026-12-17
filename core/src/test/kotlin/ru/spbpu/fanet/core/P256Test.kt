package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.net.MemoryHub
import ru.spbpu.fanet.core.proto.Model
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.TrustedCenter
import ru.spbpu.fanet.core.proto.createProtocol
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import javax.crypto.KeyAgreement

/**
 * Проверка P-256: поле — с BigInteger; параметры кривой, ECDH и ECDSA — с реализацией JDK (SunEC);
 * числа операций одной стороны протокола — с таблицей 14 отчёта.
 */
object P256Test {
    private var fails = 0
    private fun check(name: String, ok: Boolean) { if (!ok) { fails++; println("ОШИБКА: $name") } }

    @JvmStatic fun main(args: Array<String>) {
        Counters.enabled = false
        val rnd = SecureRandom()
        val p = P256.pBig
        // --- поле ---
        val edge = listOf(BigInteger.ZERO, BigInteger.ONE, BigInteger.TWO, p.subtract(BigInteger.ONE), p.subtract(BigInteger.TWO),
            BigInteger.ONE.shiftLeft(224), BigInteger.ONE.shiftLeft(255), p.shiftRight(1), BigInteger.ONE.shiftLeft(192).subtract(BigInteger.ONE))
        val vals = edge + List(20000) { BigInteger(256, rnd).mod(p) }
        val r = LongArray(4)
        for (i in vals.indices) {
            val a = vals[i]; val b = vals[(i * 7 + 3) % vals.size]
            val fa = P256.fromBig(a); val fb = P256.fromBig(b)
            P256.add(r, fa, fb); check("add", P256.toBig(r) == a.add(b).mod(p))
            P256.sub(r, fa, fb); check("sub", P256.toBig(r) == a.subtract(b).mod(p))
            P256.mul(r, fa, fb); check("mul $a $b", P256.toBig(r) == a.multiply(b).mod(p))
            if (i % 50 == 0 && a.signum() != 0) { P256.inv(r, fa); check("inv", P256.toBig(r) == a.modInverse(p)) }
            if (fails > 5) break
        }
        println("поле: ${vals.size} значений — " + if (fails == 0) "совпадает с BigInteger" else "ОШИБКИ")

        // --- параметры кривой ---
        val ap = AlgorithmParameters.getInstance("EC"); ap.init(ECGenParameterSpec("secp256r1"))
        val spec = ap.getParameterSpec(ECParameterSpec::class.java)
        check("p", (spec.curve.field as java.security.spec.ECFieldFp).p == p)
        check("q", spec.order == P256.q)
        check("b", spec.curve.b == P256.bBig)
        check("G", spec.generator.affineX == P256.toBig(P256.gx) && spec.generator.affineY == P256.toBig(P256.gy))
        check("G на кривой", P256.onCurve(P256.gx, P256.gy))
        val f0 = fails

        // --- ECDH: наш d с открытым ключом JDK и JDK с нашим открытым ключом ---
        val kpg = KeyPairGenerator.getInstance("EC"); kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kf = KeyFactory.getInstance("EC")
        repeat(30) {
            val jdk = kpg.generateKeyPair()
            val jq = (jdk.public as java.security.interfaces.ECPublicKey).w
            val ours = P256.KeyPair(P256.randomScalar(rnd))
            check("наш Q на кривой", P256.onCurve(ours.qx, ours.qy))
            val s1 = P256.toBig(P256.toAffine(P256.mulPoint(ours.d, P256.fromBig(jq.affineX), P256.fromBig(jq.affineY)), false).first)
            val ourPub = kf.generatePublic(ECPublicKeySpec(ECPoint(P256.toBig(ours.qx), P256.toBig(ours.qy)), spec))
            val ka = KeyAgreement.getInstance("ECDH"); ka.init(jdk.private); ka.doPhase(ourPub, true)
            check("ECDH", BigInteger(1, ka.generateSecret()) == s1)
        }
        println("ECDH: " + if (fails == f0) "30 обменов совпали с JDK" else "ОШИБКИ")
        val f1 = fails

        // --- ECDSA в обе стороны ---
        fun der(sig: ByteArray): ByteArray {
            fun int(b: ByteArray): ByteArray { val x = BigInteger(1, b).toByteArray(); return byteArrayOf(2, x.size.toByte()) + x }
            val body = int(sig.copyOfRange(0, 32)) + int(sig.copyOfRange(32, 64))
            return byteArrayOf(0x30, body.size.toByte()) + body
        }
        fun undo(d: ByteArray): ByteArray {
            var o = 2; val l1 = d[o + 1].toInt(); val r0 = BigInteger(1, d.copyOfRange(o + 2, o + 2 + l1)); o += 2 + l1
            val l2 = d[o + 1].toInt(); val s0 = BigInteger(1, d.copyOfRange(o + 2, o + 2 + l2))
            return P256.toBytes(P256.fromBig(r0)) + P256.toBytes(P256.fromBig(s0))
        }
        repeat(30) { k ->
            val ours = P256.KeyPair(P256.randomScalar(rnd))
            val msg = ByteArray(76).also { rnd.nextBytes(it) }
            val sig = P256.sign(ours, msg, rnd)
            check("наша подпись — наша проверка", P256.verify(ours.qx, ours.qy, msg, sig))
            val bad = msg.copyOf().also { it[k % 76] = (it[k % 76] + 1).toByte() }
            check("чужое сообщение отвергнуто", !P256.verify(ours.qx, ours.qy, bad, sig))
            val ourPub = kf.generatePublic(ECPublicKeySpec(ECPoint(P256.toBig(ours.qx), P256.toBig(ours.qy)), spec))
            val v = Signature.getInstance("SHA256withECDSA"); v.initVerify(ourPub); v.update(msg)
            check("JDK принимает нашу подпись", v.verify(der(sig)))
            val jdk = kpg.generateKeyPair()
            val sg = Signature.getInstance("SHA256withECDSA"); sg.initSign(jdk.private); sg.update(msg)
            val jsig = undo(sg.sign())
            val jq = (jdk.public as java.security.interfaces.ECPublicKey).w
            check("мы принимаем подпись JDK", P256.verify(P256.fromBig(jq.affineX), P256.fromBig(jq.affineY), msg, jsig))
        }
        println("ECDSA: " + if (fails == f1) "30 подписей в обе стороны приняты, подделки отвергнуты" else "ОШИБКИ")

        // --- протокол: ключи и числа операций одной стороны против таблицы 14 ---
        Counters.enabled = true
        val n = 4
        val setups = TrustedCenter.generate(n)
        val hub = MemoryHub(n + 1)
        val protos = setups.map { createProtocol(ProtocolKind.DHP256, it) }
        val runs = 20
        val sum = Counters()
        repeat(runs) {
            val res = arrayOfNulls<Map<Int, ByteArray>>(n + 1)
            val cs = Array(n + 1) { Counters() }
            val th = (0..n).map { id -> Thread { Counters.bind(cs[id]); res[id] = protos[id].run(hub.endpoint(id), SecureRandom()) } }
            th.forEach { it.start() }; th.forEach { it.join() }
            for (i in 1..n) check("ключ Z–Y$i", res[0]!![i]!!.contentEquals(res[i]!![0]!!))
            sum.add(cs[1])
        }
        val exp = Model.expected(ProtocolKind.DHP256, n, false)
        println("DH P-256, одна сторона (Y), среднее по $runs выполнениям, против таблицы 14:")
        val got = sum.toMap().mapValues { it.value.toDouble() / runs } + mapOf("bits" to sum.bits.toDouble() / runs, "msgs" to sum.msgs.toDouble() / runs)
        for ((k, v) in exp) println("  %-5s код %9.1f   таблица %6d   %+.2f %%".format(k, got[k] ?: 0.0, v, 100 * ((got[k] ?: 0.0) / v - 1)))
        check("Ip", got["Ip"] == 5.0); check("Mq/Iq/Aq", got["Mq"] == 4.0 && got["Iq"] == 2.0 && got["Aq"] == 1.0)
        check("H256", got["H256"] == 5.0); check("bits", got["bits"] == 2240.0); check("msgs", got["msgs"] == 2.0)
        // Среднее по нескольким выполнениям со случайными скалярами колеблется на ±1 % (число единичных битов)
        check("Mp ±2 %", Math.abs(got["Mp"]!! / 14543 - 1) < 0.02)
        println(if (fails == 0) "P256 TEST OK" else "P256 TEST FAILED ($fails)")
        if (fails > 0) kotlin.system.exitProcess(1)
    }
}
