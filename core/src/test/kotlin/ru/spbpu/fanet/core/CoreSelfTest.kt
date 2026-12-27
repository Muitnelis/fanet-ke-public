package ru.spbpu.fanet.core

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.EdECPoint
import java.security.spec.EdECPublicKeySpec
import java.security.spec.NamedParameterSpec
import javax.crypto.KeyAgreement

/**
 * Самопроверка ядра: арифметика поля и mod L сверяется с BigInteger,
 * X25519 и Ed25519 — с векторами RFC 7748 / RFC 8032 и с реализацией JDK (SunEC).
 * Запуск: main() — без тестовых фреймворков, чтобы работать и на телефоне.
 */
object CoreSelfTest {
    private val P = BigInteger.TWO.pow(255).subtract(BigInteger.valueOf(19))
    private var failures = 0

    private fun check(cond: Boolean, what: String) {
        if (!cond) { failures++; println("FAIL: $what") }
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    fun field(rnd: SecureRandom, iters: Int = 20000) {
        val special = listOf(BigInteger.ZERO, BigInteger.ONE, P.subtract(BigInteger.ONE), P.subtract(BigInteger.TWO),
            BigInteger.TWO.pow(255).subtract(BigInteger.valueOf(20)), BigInteger.TWO.pow(64), BigInteger.TWO.pow(192).subtract(BigInteger.ONE))
        repeat(iters) { n ->
            val x = if (n < special.size * special.size) special[n % special.size] else BigInteger(255, rnd).mod(P)
            val y = if (n < special.size * special.size) special[n / special.size] else BigInteger(255, rnd).mod(P)
            val a = Fe.fromBig(x); val b = Fe.fromBig(y); val r = LongArray(4)
            Fe.add(r, a, b); check(Fe.toBig(r) == x.add(y).mod(P), "add $x $y")
            Fe.sub(r, a, b); check(Fe.toBig(r) == x.subtract(y).mod(P), "sub $x $y")
            Fe.mul(r, a, b); check(Fe.toBig(r) == x.multiply(y).mod(P), "mul $x $y")
            if (n % 50 == 0 && x.signum() != 0) { Fe.inv(r, a); check(Fe.toBig(r) == x.modInverse(P), "inv $x") }
        }
        // Переносимая реализация umulh
        repeat(10000) {
            val a = rnd.nextLong(); val b = rnd.nextLong()
            check(Fe.umulh(a, b) == Fe.umulhPortable(a, b), "umulh")
        }
        println("field: ok ($iters)")
    }

    fun modL(rnd: SecureRandom, iters: Int = 20000) {
        val L = ModL.L_BIG
        repeat(iters) {
            val x = BigInteger(253, rnd).mod(L); val y = BigInteger(253, rnd).mod(L)
            val r = LongArray(4)
            ModL.mul(r, ModL.fromBig(x), ModL.fromBig(y)); check(ModL.toBig(r) == x.multiply(y).mod(L), "mulL")
            ModL.add(r, ModL.fromBig(x), ModL.fromBig(y)); check(ModL.toBig(r) == x.add(y).mod(L), "addL")
            val h = ByteArray(64).also { rnd.nextBytes(it) }
            check(ModL.toBig(ModL.reduce512(h)) == BigInteger(1, h.reversedArray()).mod(L), "reduce512")
        }
        val allOnes = ByteArray(64) { -1 }
        check(ModL.toBig(ModL.reduce512(allOnes)) == BigInteger.TWO.pow(512).subtract(BigInteger.ONE).mod(L), "reduce512 max")
        println("modL: ok ($iters)")
    }

    fun x25519(rnd: SecureRandom) {
        // RFC 7748, раздел 5.2
        val k = hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4")
        val u = hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")
        check(X25519.scalarMult(X25519.clamp(k), u).hex() == "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552", "x25519 rfc vector")
        // RFC 7748, раздел 6.1
        val aSk = X25519.clamp(hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"))
        check(X25519.publicKey(aSk).hex() == "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", "x25519 pub")
        // Сверка с JDK
        val kpg = KeyPairGenerator.getInstance("X25519")
        repeat(20) {
            val jdkKp = kpg.generateKeyPair()
            val raw = ByteArray(32).also { rnd.nextBytes(it) }
            val my = X25519.clamp(raw)
            val myPub = X25519.publicKey(my)
            val jdkPubU = (jdkKp.public as java.security.interfaces.XECPublicKey).u
            val jdkPubBytes = ByteArray(32).also { b -> val be = jdkPubU.toByteArray().reversedArray(); be.copyInto(b, 0, 0, minOf(32, be.size)) }
            val shared1 = X25519.scalarMult(my, jdkPubBytes)
            val ka = KeyAgreement.getInstance("X25519")
            ka.init(jdkKp.private)
            val myPubKey = KeyFactory.getInstance("X25519").generatePublic(
                java.security.spec.XECPublicKeySpec(NamedParameterSpec.X25519, BigInteger(1, myPub.reversedArray())))
            ka.doPhase(myPubKey, true)
            check(ka.generateSecret().contentEquals(shared1), "x25519 vs jdk")
        }
        println("x25519: ok")
    }

    fun ed25519(rnd: SecureRandom) {
        // RFC 8032, 7.1, TEST 1 и TEST 2
        val kp1 = Ed25519.KeyPair(hex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60"))
        check(kp1.publicKey.hex() == "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a", "ed pub 1")
        val sig1 = Ed25519.sign(kp1, ByteArray(0))
        check(sig1.hex() == "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b", "ed sig 1")
        val kp2 = Ed25519.KeyPair(hex("4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb"))
        val sig2 = Ed25519.sign(kp2, hex("72"))
        check(sig2.hex() == "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00", "ed sig 2")
        check(Ed25519.verify(Ed25519.PublicKey(kp2.publicKey), hex("72"), sig2), "ed verify 2")
        check(!Ed25519.verify(Ed25519.PublicKey(kp2.publicKey), hex("73"), sig2), "ed verify wrong msg")
        // Сверка с JDK: подпись JDK проверяется нашей реализацией и наоборот
        val kf = KeyFactory.getInstance("Ed25519")
        repeat(20) {
            val seed = ByteArray(32).also { rnd.nextBytes(it) }
            val my = Ed25519.KeyPair(seed)
            val msg = ByteArray(44).also { rnd.nextBytes(it) }
            val sig = Ed25519.sign(my, msg)
            val pkBytes = my.publicKey
            val xOdd = (pkBytes[31].toInt() and 0x80) != 0
            val yb = pkBytes.copyOf(); yb[31] = (yb[31].toInt() and 0x7f).toByte()
            val jdkPub = kf.generatePublic(EdECPublicKeySpec(NamedParameterSpec.ED25519, EdECPoint(xOdd, BigInteger(1, yb.reversedArray()))))
            val v = Signature.getInstance("Ed25519"); v.initVerify(jdkPub); v.update(msg)
            check(v.verify(sig), "jdk verifies our sig")
            val jdkKp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
            val s = Signature.getInstance("Ed25519"); s.initSign(jdkKp.private); s.update(msg)
            val jdkSig = s.sign()
            val jp = (jdkKp.public as java.security.interfaces.EdECPublicKey).point
            val enc = ByteArray(32).also { b -> val le = jp.y.toByteArray().reversedArray(); le.copyInto(b, 0, 0, minOf(32, le.size)) }
            if (jp.isXOdd) enc[31] = (enc[31].toInt() or 0x80).toByte()
            check(Ed25519.verify(Ed25519.PublicKey(enc), msg, jdkSig), "we verify jdk sig")
        }
        println("ed25519: ok")
    }

    @JvmStatic fun main(args: Array<String>) {
        val rnd = SecureRandom()
        field(rnd); modL(rnd); x25519(rnd); ed25519(rnd)
        println(if (failures == 0) "ALL OK" else "FAILURES: $failures")
        if (failures != 0) kotlin.system.exitProcess(1)
    }
}
