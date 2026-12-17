package ru.spbpu.fanet.core.proto

import ru.spbpu.fanet.core.Fe
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** Двоичное представление ключевого материала узла: доверенный центр (ноутбук) → телефон. */
object SetupCodec {
    fun encode(s: NodeSetup): ByteArray {
        val bo = ByteArrayOutputStream()
        val o = DataOutputStream(bo)
        fun fe(x: LongArray) = o.write(Fe.toBytes(x))
        fun fes(xs: List<LongArray>) { o.writeInt(xs.size); xs.forEach { fe(it) } }
        fun bytes(b: ByteArray) { o.writeInt(b.size); o.write(b) }
        o.writeInt(s.id); o.writeInt(s.n)
        fes(s.xs); fe(s.groupShare); fes(s.lambdaActive); fes(s.lambdaAll)
        fe(s.pairShare1); fe(s.pairShare2)
        o.writeInt(s.pairLambda.size)
        for ((p, l) in s.pairLambda.toSortedMap()) { o.writeInt(p); fe(l.first); fe(l.second) }
        bytes(s.edSeed)
        o.writeInt(s.peerPublicKeys.size)
        for ((p, k) in s.peerPublicKeys.toSortedMap()) { o.writeInt(p); bytes(k) }
        bytes(s.p256Priv)
        o.writeInt(s.p256Peers.size)
        for ((p, k) in s.p256Peers.toSortedMap()) { o.writeInt(p); bytes(k) }
        o.flush()
        return bo.toByteArray()
    }

    fun decode(b: ByteArray): NodeSetup {
        val i = DataInputStream(ByteArrayInputStream(b))
        fun fe(): LongArray { val t = ByteArray(32); i.readFully(t); return Fe.fromBytes(t) }
        fun fes(): List<LongArray> = List(i.readInt()) { fe() }
        fun bytes(): ByteArray = ByteArray(i.readInt()).also { i.readFully(it) }
        val id = i.readInt(); val n = i.readInt()
        val xs = fes(); val groupShare = fe(); val lambdaActive = fes(); val lambdaAll = fes()
        val s1 = fe(); val s2 = fe()
        val pl = LinkedHashMap<Int, Pair<LongArray, LongArray>>()
        repeat(i.readInt()) { val p = i.readInt(); val a = fe(); val c = fe(); pl[p] = a to c }
        val seed = bytes()
        val pk = LinkedHashMap<Int, ByteArray>()
        repeat(i.readInt()) { val p = i.readInt(); pk[p] = bytes() }
        val pd = bytes()
        val pp = LinkedHashMap<Int, ByteArray>()
        repeat(i.readInt()) { val p = i.readInt(); pp[p] = bytes() }
        return NodeSetup(id, n, xs, groupShare, lambdaActive, lambdaAll, s1, s2, pl, seed, pk, pd, pp)
    }
}
