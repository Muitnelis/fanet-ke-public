package ru.spbpu.fanet.core.net

import ru.spbpu.fanet.core.Counters
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Обмен сообщениями протокола между узлами. Узел Z имеет номер 0, узлы Y₁…Yₙ — номера 1…n.
 *
 * Счётчики (раздел 4 отчёта): одно сообщение — одна передача данных одним узлом одному
 * получателю на одном шаге; объём — полезные данные протокола (b), без заголовков кадра.
 * Широковещательная передача учитывается у отправителя как одно сообщение.
 */
interface Transport {
    val self: Int
    fun send(to: Int, type: Int, payload: ByteArray)
    /** Одна передача всем адресатам из списка (у отправителя — одно сообщение). */
    fun broadcast(to: List<Int>, type: Int, payload: ByteArray)
    /** Ожидание сообщения заданного типа от заданного узла; остальные сообщения откладываются. */
    fun recv(from: Int, type: Int): ByteArray
}

class Frame(@JvmField val from: Int, @JvmField val type: Int, @JvmField val payload: ByteArray)

/** Базовая реализация отложенных сообщений и подсчёта; подклассы реализуют доставку кадров. */
abstract class BufferedTransport(final override val self: Int) : Transport {
    private val pending = ArrayList<Frame>()

    protected abstract fun deliver(to: Int, f: Frame)
    protected abstract fun nextFrame(): Frame

    override fun send(to: Int, type: Int, payload: ByteArray) {
        countSent(payload)
        deliver(to, Frame(self, type, payload))
    }

    override fun broadcast(to: List<Int>, type: Int, payload: ByteArray) {
        countSent(payload)
        val f = Frame(self, type, payload)
        for (t in to) deliver(t, f)
    }

    override fun recv(from: Int, type: Int): ByteArray {
        val it = pending.iterator()
        while (it.hasNext()) {
            val f = it.next()
            if (f.from == from && f.type == type) { it.remove(); countRecv(f.payload); return f.payload }
        }
        while (true) {
            val f = nextFrame()
            if (f.from == from && f.type == type) { countRecv(f.payload); return f.payload }
            pending.add(f)
        }
    }

    private fun countSent(p: ByteArray) {
        if (!Counters.enabled) return
        val c = Counters.current(); c.msgSent++; c.bitsSent += 8L * p.size
    }

    private fun countRecv(p: ByteArray) {
        if (!Counters.enabled) return
        val c = Counters.current(); c.msgRecv++; c.bitsRecv += 8L * p.size
    }
}

/** Доставка в памяти одного процесса: виртуальные узлы для проверки на компьютере. */
class MemoryHub(nodes: Int) {
    private val queues = Array(nodes) { LinkedBlockingQueue<Frame>() }

    fun endpoint(id: Int): Transport = object : BufferedTransport(id) {
        override fun deliver(to: Int, f: Frame) { queues[to].put(f) }
        override fun nextFrame(): Frame =
            queues[id].poll(30, TimeUnit.SECONDS) ?: throw IllegalStateException("node $id: timeout")
    }
}

/**
 * Узел с типами сообщений, помеченными номером выполнения: при непрерывной серии выполнений
 * сообщения следующего выполнения не смешиваются с текущим. Подсчёт — у внутреннего транспорта.
 */
class TaggedTransport(private val inner: Transport, private val tag: Int) : Transport {
    override val self get() = inner.self
    override fun send(to: Int, type: Int, payload: ByteArray) = inner.send(to, tag + type, payload)
    override fun broadcast(to: List<Int>, type: Int, payload: ByteArray) = inner.broadcast(to, tag + type, payload)
    override fun recv(from: Int, type: Int): ByteArray = inner.recv(from, tag + type)
}
