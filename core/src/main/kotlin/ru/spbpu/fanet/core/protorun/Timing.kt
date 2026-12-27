package ru.spbpu.fanet.core.protorun

import ru.spbpu.fanet.core.Counters
import ru.spbpu.fanet.core.net.TaggedTransport
import ru.spbpu.fanet.core.net.Transport
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.SignedDhProtocol
import ru.spbpu.fanet.core.proto.TrustedCenter
import ru.spbpu.fanet.core.proto.createProtocol
import java.security.SecureRandom
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Длительность выполнения протокола с ожиданием партнёров — расчёт по виртуальному времени.
 *
 * 1. Запись (record): все n + 1 узлов выполняют протокол в памяти (настоящий код, как в прогоне), несколько
 *    выполнений подряд. Для каждого узла записывается последовательность событий — отправка, приём, конец
 *    выполнения — и счётчики операций узла к моменту события.
 * 2. Расчёт (evaluate): у каждого узла виртуальное время = стоимость его операций к событию (числа операций ×
 *    время операции — параметр) + расходы программы + накопленное ожидание. Сообщение получает отметку времени
 *    отправителя и приходит через задержку сети; если по виртуальному времени оно ещё не пришло, время узла
 *    переводится на момент прихода — это ожидание (вычисления партнёров на критическом пути и задержки сети).
 *    Порядок шагов задаёт сам код протокола (например, Z в DH работает с партнёрами по очереди и ждёт каждого).
 *
 * Одну запись можно считать с разными временами операций (основная и уточнённая теория, телефон и ноутбук).
 * Непрерывная серия — средний период выполнений 2…execs (установившийся режим, как в прогоне: узел сразу начинает
 * следующее выполнение); разовое выполнение — первое, все узлы начинают в момент 0.
 */
object Timing {
    /** Время узла: op — секунд на операцию по именам счётчиков (M, A, Mp, H256, …); расходы программы на выполнение и сообщение, с. */
    class Cost(val op: Map<String, Double>, val perRun: Double = 0.0, val perMsg: Double = 0.0) {
        /** То же для узла в f раз медленнее (f < 1 — быстрее). */
        fun scaled(f: Double) = Cost(op.mapValues { it.value * f }, perRun * f, perMsg * f)
        fun of(c: Map<String, Long>, runs: Int): Double {
            var s = runs * perRun + ((c["msgSent"] ?: 0L) + (c["msgRecv"] ?: 0L)) * perMsg
            for ((k, v) in c) { val t = op[k] ?: continue; s += v * t }
            return s
        }
    }

    /**
     * Задержка доставки сообщения, с: base — при непрерывном обмене; extraAfterGap(g) — добавка, если получатель
     * g секунд не передавал и не принимал (радиомодуль мог заснуть), по замеру; null — без добавки.
     * baseOf(от, кому) — задержка для пары узлов вместо base (стенд: телефон ↔ ноутбук и узлы внутри ноутбука);
     * sleepy(узел) — к каким получателям применяется добавка после паузы (по умолчанию ко всем).
     */
    class Net(val base: Double, val extraAfterGap: ((Double) -> Double)? = null,
              val baseOf: ((Int, Int) -> Double)? = null, val sleepy: ((Int) -> Boolean)? = null,
              /** Добавка после тишины у получателя i — по калибровке радиомодуля его телефона (вместо extraAfterGap). */
              val extraOf: ((Int, Double) -> Double)? = null,
              /** Энергия приёма у получателя i после его тишины g (сверх модели радиомодуля), в единицах вызывающего. */
              val rxEnergyOf: ((Int, Double) -> Double)? = null)

    /** Узел за выполнение, с: длительность (период), свои вычисления, ожидание и его часть — задержки сети; ожиданий. */
    class Result(val t: Double, val own: Double, val wait: Double, val netWait: Double, val waits: Double,
                 /** Модель радиомодуля: время бодрствования Σ min(пауза, τ) и число пауз длиннее τ (пробуждений). */
                 val active: Double = 0.0, val wakes: Double = 0.0,
                 /** Моменты отправок и приходов сообщений узла за одно выполнение установившегося режима (от начала выполнения), с. */
                 val events: DoubleArray = DoubleArray(0),
                 /** Энергия приёмов после тишины за выполнение (Net.rxEnergyOf). */
                 val rxE: Double = 0.0,
                 /** Моменты приходов среди events — приём всегда «после паузы» (σ), вплотную (σ_п) бывает только отправка. */
                 val rxEvents: DoubleArray = DoubleArray(0))

    internal class Ev(val kind: Char, val msg: Int, val counts: Map<String, Long>)    // S — отправка, R — приём, E — конец выполнения

    class Trace internal constructor(val kind: ProtocolKind, val n: Int, val execs: Int, internal val ev: List<List<Ev>>)

    private class F(val id: Int, val from: Int, val type: Int, val payload: ByteArray)

    /** Запись execs выполнений протокола всеми узлами. */
    fun record(kind: ProtocolKind, n: Int, execs: Int = 3): Trace {
        SignedDhProtocol.tsWindowMs = Long.MAX_VALUE / 4
        val setups = TrustedCenter.generate(n)
        val saved = Counters.enabled
        Counters.enabled = false
        val protos = try { setups.map { createProtocol(kind, it) } } finally { Counters.enabled = saved }
        val queues = Array(n + 1) { LinkedBlockingQueue<F>() }
        val seq = java.util.concurrent.atomic.AtomicInteger()
        val evs = Array(n + 1) { ArrayList<Ev>() }
        val fail = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        Counters.enabled = true
        try {
            val threads = (0..n).map { id ->
                Thread {
                    try {
                        val c = Counters(); Counters.bind(c)
                        val log = evs[id]; val pending = ArrayList<F>()
                        val tr = object : Transport {
                            override val self = id
                            override fun send(to: Int, type: Int, payload: ByteArray) = broadcast(listOf(to), type, payload)
                            override fun broadcast(to: List<Int>, type: Int, payload: ByteArray) {
                                c.msgSent++; c.bitsSent += 8L * payload.size
                                val m = seq.incrementAndGet()
                                log.add(Ev('S', m, c.toMap()))
                                for (t in to) queues[t].put(F(m, id, type, payload))
                            }
                            override fun recv(from: Int, type: Int): ByteArray {
                                var f: F? = null
                                val it = pending.iterator()
                                while (it.hasNext()) { val x = it.next(); if (x.from == from && x.type == type) { it.remove(); f = x; break } }
                                while (f == null) {
                                    if (fail.get() != null) throw IllegalStateException("остановлено")
                                    val x = queues[id].poll(600, TimeUnit.SECONDS) ?: throw IllegalStateException("узел $id: нет сообщения")
                                    if (x.from == from && x.type == type) f = x else pending.add(x)
                                }
                                c.msgRecv++; c.bitsRecv += 8L * f.payload.size
                                log.add(Ev('R', f.id, c.toMap()))
                                return f.payload
                            }
                        }
                        val rnd = SecureRandom()
                        for (r in 0 until execs) {
                            protos[id].run(TaggedTransport(tr, ProtoRun.tag(0, r)), rnd)
                            log.add(Ev('E', 0, c.toMap()))
                        }
                    } catch (t: Throwable) { fail.compareAndSet(null, t) }
                }
            }
            threads.forEach { it.start() }; threads.forEach { it.join() }
        } finally { Counters.enabled = saved }
        fail.get()?.let { throw IllegalStateException("запись выполнений для расчёта времени ($kind, n = $n): ${it.message ?: it.javaClass.simpleName}", it) }
        return Trace(kind, n, execs, evs.toList())
    }

    /**
     * Расчёт по записи; costOf(id) — время операций узла id. Результат для каждого узла:
     * first — разовое (первое) выполнение, second — непрерывная серия (средний период выполнений 2…execs).
     */
    /**
     * tau — тайм-аут засыпания радиомодуля: по моментам отправок и приходов сообщений узла считаются паузы между
     * ними; бодрствование — Σ min(пауза, τ), пробуждения — паузы длиннее τ (для серии — за выполнение в установившемся режиме;
     * для разового — от первого события до последнего плюс хвост τ).
     */
    fun evaluate(tr: Trace, costOf: (Int) -> Cost, net: Net, tau: Double = 0.0): List<Pair<Result, Result>> {
        val nodes = tr.ev.size
        val cost = List(nodes) { costOf(it) }
        val pos = IntArray(nodes); val offset = DoubleArray(nodes); val lastRadio = DoubleArray(nodes)
        val wait = DoubleArray(nodes); val netWait = DoubleArray(nodes); val waits = LongArray(nodes); val runs = IntArray(nodes)
        val stamp = HashMap<Int, Double>(); val senderOf = HashMap<Int, Int>()
        val ends = List(nodes) { ArrayList<DoubleArray>() }   // На конец каждого выполнения: время, свои, ожидание, сеть, ожиданий
        fun ownAt(i: Int, e: Ev) = cost[i].of(e.counts, runs[i] + 1)
        val radio = List(nodes) { ArrayList<Double>() }      // Моменты отправок и приходов сообщений узла
        val rxEs = List(nodes) { ArrayList<DoubleArray>() }  // Приходы после тишины: момент, энергия
        val rxT = List(nodes) { ArrayList<Double>() }        // Моменты приходов
        var left = tr.ev.sumOf { it.size }
        while (left > 0) {
            var progress = false
            for (i in 0 until nodes) {
                while (pos[i] < tr.ev[i].size) {
                    val e = tr.ev[i][pos[i]]
                    val own = ownAt(i, e)
                    when (e.kind) {
                        'S' -> { val t = offset[i] + own; stamp[e.msg] = t; senderOf[e.msg] = i; lastRadio[i] = t; radio[i].add(t) }
                        'R' -> {
                            val s = stamp[e.msg] ?: break          // Отправитель ещё не дошёл до этой отправки
                            val gap = maxOf(0.0, s - lastRadio[i])
                            val from = senderOf[e.msg]!!
                            val d = (net.baseOf?.invoke(from, i) ?: net.base) +
                                (net.extraOf?.invoke(i, gap) ?: if (net.sleepy?.invoke(i) != false) net.extraAfterGap?.invoke(gap) ?: 0.0 else 0.0)
                            val arrival = s + d; val now = offset[i] + own
                            if (arrival > now) { val w = arrival - now; offset[i] += w; wait[i] += w; netWait[i] += minOf(w, d); waits[i]++ }
                            net.rxEnergyOf?.invoke(i, gap)?.let { if (it != 0.0) rxEs[i].add(doubleArrayOf(arrival, it)) }
                            lastRadio[i] = maxOf(lastRadio[i], arrival); radio[i].add(arrival); rxT[i].add(arrival)
                        }
                        'E' -> { ends[i].add(doubleArrayOf(offset[i] + own, own, wait[i], netWait[i], waits[i].toDouble())); runs[i]++ }
                    }
                    pos[i]++; left--; progress = true
                }
            }
            check(progress) { "расчёт времени: узлы ждут друг друга (ошибка записи)" }
        }
        return List(nodes) { i ->
            val en = ends[i]
            val ev = radio[i].sorted()
            // Бодрствование радиомодуля на отрезке [a, b): паузы между событиями, начавшиеся в нём
            fun awake(a: Double, b: Double): Pair<Double, Double> {
                var act = 0.0; var wk = 0.0
                for (j in 0 until ev.size - 1) if (ev[j] >= a && ev[j] < b) { val g = ev[j + 1] - ev[j]; act += minOf(g, tau); if (g > tau) wk++ }
                return act to wk
            }
            fun res(a: DoubleArray?, b: DoubleArray) = if (a == null) Result(b[0], b[1], b[2], b[3], b[4])
                else Result(b[0] - a[0], b[1] - a[1], b[2] - a[2], b[3] - a[3], b[4] - a[4])
            val f0 = res(null, en[0])
            // Разовое: от первого события до последнего в первом выполнении, плюс хвост τ (затем — пробуждение в следующий раз)
            val firstEv = ev.filter { it <= en[0][0] + 1e-12 }
            val actFirst = (if (firstEv.size >= 2) (0 until firstEv.size - 1).sumOf { minOf(firstEv[it + 1] - firstEv[it], tau) } else 0.0) + tau
            val wkFirst = (if (firstEv.size >= 2) (0 until firstEv.size - 1).count { firstEv[it + 1] - firstEv[it] > tau }.toDouble() else 0.0) + 1
            val rxFirst = rxEs[i].filter { it[0] <= en[0][0] + 1e-12 }.sumOf { it[1] }
            val first = Result(f0.t, f0.own, f0.wait, f0.netWait, f0.waits, actFirst, wkFirst, rxE = rxFirst)
            if (en.size < 2) first to first else {
                // Установившийся режим — без первых двух выполнений (при трёх выполнениях узел, начавший позже
                // всех, получал короткий период)
                val s0 = minOf(2, en.size - 2)
                val k = (en.size - 1 - s0).toDouble()
                val per = (s0 + 1 until en.size).map { res(en[it - 1], en[it]) }
                val (act, wk) = awake(en[s0][0], en[en.size - 1][0])
                val a0 = en[en.size - 2][0]; val a1 = en[en.size - 1][0]
                first to Result(per.sumOf { it.t } / k, per.sumOf { it.own } / k, per.sumOf { it.wait } / k, per.sumOf { it.netWait } / k,
                    per.sumOf { it.waits } / k, act / k, wk / k, ev.filter { it >= a0 && it < a1 }.map { it - a0 }.toDoubleArray(),
                    rxEs[i].filter { it[0] >= en[s0][0] && it[0] < en[en.size - 1][0] }.sumOf { it[1] } / k,
                    rxT[i].filter { it >= a0 && it < a1 }.map { it - a0 }.toDoubleArray())
            }
        }
    }
}
