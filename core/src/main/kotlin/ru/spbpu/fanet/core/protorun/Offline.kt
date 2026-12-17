package ru.spbpu.fanet.core.protorun

import ru.spbpu.fanet.core.Counters
import ru.spbpu.fanet.core.net.Frame
import ru.spbpu.fanet.core.net.MemoryHub
import ru.spbpu.fanet.core.net.Transport
import ru.spbpu.fanet.core.proto.KeyProtocol
import ru.spbpu.fanet.core.proto.NodeSetup
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.SignedDhProtocol
import ru.spbpu.fanet.core.proto.TrustedCenter
import ru.spbpu.fanet.core.proto.createProtocol
import java.security.SecureRandom

/**
 * Прогон вычислений без радио: измеряемый узел выполняет только свои вычисления протокола, без единого
 * сообщения. Так проверяется расчётная часть модели в чистом виде: отношение энергий протоколов зависит только
 * от чисел операций и коэффициентов κ, без связи.
 *
 * Как это сделано. До замера все узлы выполняют протокол в памяти телефона (запись): сообщения, которые получает
 * измеряемый узел, сохраняются вместе с выработанными им ключами. В замере узел выполняет протокол заново
 * с тем же генератором случайных чисел (тот же начальный набор), а вместо сети — запись: recv возвращает
 * сохранённое сообщение, send ничего не делает. Узел проходит те же вычисления, что в записи (те же числа,
 * подписи проходят проверку, подтверждения ключей совпадают), и вырабатывает те же ключи — это и проверяется.
 * Чужие вычисления (виртуальных узлов) в замер не входят: они сделаны при записи.
 */
object Offline {
    /** Запись одного выполнения: начальное число генератора узла, полученные сообщения по порядку, ключи узла. */
    class Transcript(val seed: Long, val frames: List<Frame>, val keys: Map<Int, ByteArray>)

    /**
     * Детерминированный генератор для повторения выполнения. Не криптостойкий — только для замера;
     * reset(seed) возвращает его в начальное состояние без создания нового объекта (конструктор SecureRandom
     * на Android дорогой и попал бы в замер).
     */
    class SeededRandom(seed: Long) : SecureRandom() {
        private var s = 0L
        init { reset(seed) }
        fun reset(seed: Long) { s = seed xor 0x5DEECE66DL; if (s == 0L) s = 1 }
        private fun next64(): Long {   // Xorshift64*
            s = s xor (s ushr 12); s = s xor (s shl 25); s = s xor (s ushr 27)
            return s * 2685821657736338717L
        }
        /**
         * настоящий генератор для энергии ПДСЧ. В повторе узел получает записанные (детерминированные) байты, но
         * перед этим тратит ту же работу, что настоящий SecureRandom.nextBytes, — в черновой буфер. Без этого энергия
         * ПДСЧ в замере «без радио» почти нулевая, а расчёт её считает (κ_R ≈ 4,5–7 умножений на 32 байта): у парного —
         * около половины вычислений узла, у группового при n = 16 — 25–30 %.
         */
        var real: SecureRandom? = null
        private var scratch = ByteArray(32)
        override fun nextBytes(bytes: ByteArray) {
            real?.let { r -> if (scratch.size != bytes.size) scratch = ByteArray(bytes.size); r.nextBytes(scratch) }
            var i = 0
            while (i < bytes.size) { var v = next64(); var k = 0; while (k < 8 && i < bytes.size) { bytes[i++] = v.toByte(); v = v ushr 8; k++ } }
        }
        override fun setSeed(seed: Long) {}
        override fun setSeed(seed: ByteArray) {}
    }

    /** Транспорт-запись: сообщения берутся из записи (в порядке получения), отправка ничего не делает. */
    class ReplayTransport(override val self: Int) : Transport {
        private var t: Transcript? = null
        private var used = BooleanArray(0)
        fun load(tr: Transcript) { t = tr; if (used.size < tr.frames.size) used = BooleanArray(tr.frames.size) else java.util.Arrays.fill(used, false) }
        override fun send(to: Int, type: Int, payload: ByteArray) {}
        override fun broadcast(to: List<Int>, type: Int, payload: ByteArray) {}
        override fun recv(from: Int, type: Int): ByteArray {
            val fr = t!!.frames
            for (i in fr.indices) if (!used[i] && fr[i].from == from && fr[i].type == type) { used[i] = true; return fr[i].payload }
            throw IllegalStateException("в записи нет сообщения от узла $from типа $type")
        }
    }

    /** Настройка: ключевой материал всех узлов, протокол измеряемого узла и записи выполнений. */
    class Prepared(val kind: ProtocolKind, val n: Int, val self: Int, val proto: KeyProtocol, val transcripts: List<Transcript>) {
        private val net = ReplayTransport(self)
        private val rnd = SeededRandom(0)
        /** Тратить работу настоящего ПДСЧ (прогон «без радио»); false — пустой протокол калибровки (ν без ПДСЧ). */
        var realRng: Boolean
            get() = rnd.real != null
            set(v) { rnd.real = if (v) SecureRandom() else null }
        /** Одно выполнение по записи k (по кругу); true — ключи совпали с записью. */
        fun run(k: Int): Boolean {
            val t = transcripts[k % transcripts.size]
            net.load(t); rnd.reset(t.seed)
            val keys = proto.run(net, rnd)
            return keys.size == t.keys.size && keys.all { (p, v) -> t.keys[p]?.contentEquals(v) == true }
        }
    }

    /**
     * Запись count выполнений настройки (kind, n) для узла self. Виртуальные узлы — потоки в этом процессе;
     * счётчики операций при записи выключены. Метка времени в протоколах DH не проверяется (окно бесконечно):
     * при воспроизведении сохранённые сообщения «старые».
     */
    fun prepare(kind: ProtocolKind, n: Int, self: Int, count: Int = 8, rnd: SecureRandom = SecureRandom()): Prepared =
        prepareWith(kind, { createProtocol(kind, it) }, n, self, count, rnd).apply { realRng = true }

    /** То же для любого протокола (make — протокол узла по его ключевому материалу); kind — только для подписи. */
    fun prepareWith(kind: ProtocolKind, make: (NodeSetup) -> KeyProtocol, n: Int, self: Int, count: Int = 8, rnd: SecureRandom = SecureRandom()): Prepared {
        SignedDhProtocol.tsWindowMs = Long.MAX_VALUE / 4
        val setups: List<NodeSetup> = TrustedCenter.generate(n, rnd = rnd)
        val protos = setups.map(make)
        val saved = Counters.enabled
        Counters.enabled = false
        try {
            val transcripts = List(count) { k ->
                val seed = rnd.nextLong()
                val hub = MemoryHub(n + 1)
                val frames = java.util.Collections.synchronizedList(ArrayList<Frame>())
                val res = arrayOfNulls<Map<Int, ByteArray>>(n + 1)
                var fail: Throwable? = null
                val threads = (0..n).map { id ->
                    Thread {
                        try {
                            val inner = hub.endpoint(id)
                            val net = if (id != self) inner else object : Transport {
                                override val self = id
                                override fun send(to: Int, type: Int, payload: ByteArray) = inner.send(to, type, payload)
                                override fun broadcast(to: List<Int>, type: Int, payload: ByteArray) = inner.broadcast(to, type, payload)
                                override fun recv(from: Int, type: Int): ByteArray = inner.recv(from, type).also { frames.add(Frame(from, type, it)) }
                            }
                            res[id] = protos[id].run(net, if (id == self) SeededRandom(seed) else SecureRandom())
                        } catch (t: Throwable) { fail = t }
                    }
                }
                threads.forEach { it.start() }; threads.forEach { it.join() }
                fail?.let { throw IllegalStateException("запись выполнения ${k + 1}: ${it.message ?: it.javaClass.simpleName}", it) }
                // Ключи узла и партнёров должны совпасть (как в прогоне с ноутбуком)
                val mine = res[self]!!
                for ((p, key) in mine) check(res[p]!![self]!!.contentEquals(key)) { "запись выполнения ${k + 1}: ключи узлов $self и $p не совпали" }
                Transcript(seed, ArrayList(frames), mine)
            }
            return Prepared(kind, n, self, protos[self], transcripts)
        } finally { Counters.enabled = saved }
    }

    /** Бит отправлено и принято узлом self за одно выполнение (полезные данные; рассылка — один кадр отправителя). */
    fun bits(kind: ProtocolKind, n: Int, self: Int, rnd: SecureRandom = SecureRandom()): Pair<Double, Double> {
        SignedDhProtocol.tsWindowMs = Long.MAX_VALUE / 4
        val setups: List<NodeSetup> = TrustedCenter.generate(n, rnd = rnd)
        val protos = setups.map { createProtocol(kind, it) }
        val saved = Counters.enabled
        Counters.enabled = false
        try {
            val hub = MemoryHub(n + 1)
            val tx = java.util.concurrent.atomic.AtomicLong(); val rx = java.util.concurrent.atomic.AtomicLong()
            var fail: Throwable? = null
            val threads = (0..n).map { id ->
                Thread {
                    try {
                        val inner = hub.endpoint(id)
                        val net = if (id != self) inner else object : Transport {
                            override val self = id
                            override fun send(to: Int, type: Int, payload: ByteArray) { tx.addAndGet(8L * payload.size); inner.send(to, type, payload) }
                            override fun broadcast(to: List<Int>, type: Int, payload: ByteArray) { tx.addAndGet(8L * payload.size); inner.broadcast(to, type, payload) }
                            override fun recv(from: Int, type: Int): ByteArray = inner.recv(from, type).also { rx.addAndGet(8L * it.size) }
                        }
                        protos[id].run(net, SecureRandom())
                    } catch (t: Throwable) { fail = t }
                }
            }
            threads.forEach { it.start() }; threads.forEach { it.join() }
            fail?.let { throw IllegalStateException("подсчёт бит: ${it.message ?: it.javaClass.simpleName}", it) }
            return tx.get().toDouble() to rx.get().toDouble()
        } finally { Counters.enabled = saved }
    }
}
