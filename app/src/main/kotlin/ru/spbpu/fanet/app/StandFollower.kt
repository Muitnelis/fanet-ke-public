package ru.spbpu.fanet.app

import android.os.Build
import android.os.SystemClock
import ru.spbpu.fanet.core.Counters
import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.CalibFromReports
import ru.spbpu.fanet.core.meter.ProtoMeasurement
import ru.spbpu.fanet.core.net.TaggedTransport
import ru.spbpu.fanet.core.proto.KeyProtocol
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.proto.SetupCodec
import ru.spbpu.fanet.core.proto.SignedDhProtocol
import ru.spbpu.fanet.core.proto.createProtocol
import ru.spbpu.fanet.core.protorun.Cancelled
import ru.spbpu.fanet.core.protorun.ProtoPhone
import ru.spbpu.fanet.core.protorun.ProtoRun
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

/**
 * Стенд из телефонов: этот телефон — участник, узел Y_j. Замер ведёт ведущий телефон (узел Z) через ноутбук
 * (StandHub): ноутбук передаёт настройки с ключевым материалом (Y), начало и конец каждой серии (O, W) и отметки простоя
 * (I); участник в те же интервалы выполняет протокол своим узлом и мерит свою энергию. В конце (U) — свой отчёт,
 * файл эксперимента (узел Y₁ — все Y симметричны) и архив на ноутбук.
 */
object StandFollower {
    private class CfgItem(val no: Int, val kind: ProtocolKind, val n: Int, val proto: KeyProtocol, val title: String)

    private class Abort(msg: String) : Exception(msg)

    fun run(svc: CalibrationService, title: String, pre: Pair<ProtoPhone, List<String>>? = null) {
        val probe = BatteryProbe(svc)
        val sb = StringBuilder()
        fun line(s: String) { sb.append(s).append('\n'); CalState.add(s) }
        fun detail(s: String) { sb.append(s).append('\n') }
        line("FANET KE, стенд из телефонов — участник, версия ${MainActivity.APP_VERSION}, " +
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()))
        line("Устройство: ${DevName.full} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
        line(wifiPsLine())
        line("Серия: $title")
        if (probe.isPlugged()) line("ВНИМАНИЕ: подключено зарядное устройство — замер будет недействителен.")
        conditions(Conditions.check(svc, true, svc.localIp()), ::line, ::detail)
        val calRes = CalibFromReports.from(Reports.all(svc).filter { ru.spbpu.fanet.core.meter.ReportName.isText(it.name) }.map { it.name to it.readText() })
        detail(calRes.description)
        Counters.enabled = false
        SignedDhProtocol.tsWindowMs = Long.MAX_VALUE / 4
        val ph: ProtoPhone = pre?.first ?: svc.connectToLaptop(::line, "Y") ?: return
        if (pre == null) ph.start()
        val role = pre?.second ?: ph.standRole(15 * 60_000L) { CalState.cancel }
        if (role == null || role.size < 3 || role[0] != "follower") {
            line("Замер стенда не начался: остальные телефоны не подключились за 15 мин, связь прервана или замер остановлен.")
            ph.close(); return
        }
        val node = role[1].toInt(); val k = role[2].toInt()
        line("Ноутбук подключён: этот телефон — узел Y$node, всего телефонов $k (n = ${k - 1}). Дальше телефон не трогайте.")

        val samples = ArrayList<BatteryProbe.Sample>()
        val blocks = ArrayList<Pair<Int, CalBlock>>()
        val cfgs = HashMap<Int, CfgItem>()
        val perRun = HashMap<Int, Map<String, Double>>()
        val keyProblems = ArrayList<String>()
        val runsTotal = AtomicLong(); val busyNs = AtomicLong()
        val t0 = SystemClock.elapsedRealtime()

        // Рабочий поток: серия по команде O, конец — по W после того же числа выполнений, что у ведущего
        class Job(val block: Int, val cfg: CfgItem, val counting: Boolean, val tOpen: Long) {
            @Volatile var target = Int.MAX_VALUE; @Volatile var stop = false; @Volatile var tStop = 0L
        }
        val jobs = java.util.concurrent.LinkedBlockingQueue<Job>()
        var current: Job? = null
        val workerError = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val stopAll = java.util.concurrent.atomic.AtomicBoolean(false)
        val worker = Thread({
            val rnd = SecureRandom()
            try {
                while (!stopAll.get()) {
                    val job = jobs.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    var r = 0
                    val net = ph.transport(node) { stopAll.get() || (job.stop && r >= job.target) }
                    val d = ProtoPhone.KeyDigest()
                    val c = Counters()
                    if (job.counting) { Counters.bind(c); Counters.enabled = true }
                    val bx0 = ph.bitsTx.get(); val brx0 = ph.bitsRx.get(); val m0 = ph.msgs.get(); val w0 = ph.waitNs.get(); val ws0 = ph.waits.get(); val g0 = ph.gapSnapshot()
                    var busy = 0L
                    try {
                        while (!(job.stop && r >= job.target) && !stopAll.get()) {
                            val tr = System.nanoTime()
                            val keys = try { job.cfg.proto.run(TaggedTransport(net, ProtoRun.tag(job.block, r)), rnd) } catch (_: Cancelled) { break }
                            d.add(mapOf(0 to (keys[0] ?: keys.values.firstOrNull() ?: ByteArray(0))))
                            r++
                            busy += System.nanoTime() - tr
                            if (!job.counting) runsTotal.incrementAndGet()
                        }
                    } finally { Counters.enabled = false }
                    // Итог серии — на ноутбук (одна строка на границе серии, энергия несущественна)
                    if (!job.counting) ph.label("  серия ${job.block}: ${job.cfg.title.substringBefore(",")} — выполнений $r")
                    if (job.counting) perRun[job.cfg.no] = ProtoMeasurement.perRunOf(c, maxOf(r, 1))
                    else synchronized(blocks) {
                        blocks.add(job.cfg.no to CalBlock("proto", job.tOpen, job.tStop, ops = r.toLong(), bytesTx = (ph.bitsTx.get() - bx0) / 8,
                            bytesRx = (ph.bitsRx.get() - brx0) / 8, msgs = ph.msgs.get() - m0, busyMs = busy / 1_000_000,
                            waitUs = (ph.waitNs.get() - w0) / 1000, waits = ph.waits.get() - ws0,
                            gaps = ph.gapSnapshot().let { g1 -> LongArray(g1.size) { g1[it] - g0[it] } }))
                    }
                    if (job.target != Int.MAX_VALUE && r != job.target) synchronized(keyProblems) {
                        keyProblems.add("серия ${job.block}: выполнений $r, у ведущего ${job.target}") }
                    ph.send('A', "f $node $r ${d.hex()}".toByteArray())
                }
            } catch (t: Throwable) { workerError.set(t.message ?: t.javaClass.simpleName) }
        }, "stand-worker").apply { start() }

        var aborted: String? = null
        var idleStart = 0L
        // Разогрев ведущего — серии в замер не входят
        var warmStart = 0L; val warm = ArrayList<Pair<Long, Long>>()
        try {
            var prev: BatteryProbe.Sample? = null
            var n = 0L; val base = SystemClock.elapsedRealtime()
            loop@ while (true) {
                val smp = probe.sample("stand", withBattery = n % 10 == 0L, c1 = runsTotal.get(), c2 = ph.bitsTx.get() + ph.bitsRx.get(), c3 = ph.msgs.get())
                samples.add(smp); n++
                if (!smp.interactive) throw Abort("экран выключился")
                if (prev != null && smp.tMs - prev.tMs > 2000) throw Abort("система приостановила приложение на %.0f с".format((smp.tMs - prev.tMs) / 1000.0))
                if (smp.plugged == true) throw Abort("подключено зарядное устройство")
                if (CalState.cancel) throw Abort("остановлено кнопкой «Остановить замер»")
                ph.error?.let { throw Abort("связь с ноутбуком потеряна (${it.message ?: it.javaClass.simpleName})") }
                workerError.get()?.let { throw Abort("ошибка протокола: $it") }
                prev = smp
                // Команды ноутбука
                cmdLoop@ while (true) {
                    val (t, d) = ph.cmds.poll() ?: break
                    val now = SystemClock.elapsedRealtime()
                    when (t) {
                        'Y' -> {
                            val bb = ByteBuffer.wrap(d); val hl = bb.int; val head = ByteArray(hl); bb.get(head)
                            val body = ByteArray(bb.remaining()); bb.get(body)
                            val p = String(head, Charsets.UTF_8).trim().split(" ")
                            val no = p[0].toInt(); val kind = ProtocolKind.valueOf(p[1]); val nn = p[2].toInt()
                            val saved = Counters.enabled; Counters.enabled = false
                            val proto = try { createProtocol(kind, SetupCodec.decode(body)) } finally { Counters.enabled = saved }
                            val tl = "${ProtoRun.kindNames[kind]}, n = $nn, узел Y$node"
                            cfgs[no] = CfgItem(no, kind, nn, proto, tl)
                            line("Настройка $no: $tl")
                        }
                        'O' -> {
                            val bb = ByteBuffer.wrap(d); val b = bb.int; val cfg = bb.int; val counting = d.size >= 12 && bb.int == 1
                            val item = cfgs[cfg] ?: throw Abort("настройка $cfg не получена")
                            val j = Job(b, item, counting, now); current = j; jobs.put(j)
                        }
                        'W' -> {
                            val bb = ByteBuffer.wrap(d); val b = bb.int; val r = bb.int
                            current?.takeIf { it.block == b }?.let { it.tStop = now; it.target = r; it.stop = true }
                        }
                        'I' -> {
                            val p = String(d, Charsets.UTF_8).trim().split(" ")
                            if (p[0] == "warm_start") warmStart = now
                            else if (p[0] == "warm_end") warm.add(warmStart to now)
                            else if (p[0] == "idle_start") idleStart = now
                            else if (p[0] == "idle_end" && idleStart > 0) synchronized(blocks) { blocks.add(p[1].toInt() to CalBlock("idle", idleStart, now)); idleStart = 0 }
                            // Ведущий спрашивает точность замера этого (тихого) узла — для добавочных циклов
                            else if (p[0] == "acc_req" && p.getOrNull(2)?.toIntOrNull() == node) {
                                val members = cfgs.keys
                                val ans = cfgs.values.sortedBy { it.no }.joinToString(";") { item ->
                                    try {
                                        val pr = perRun[item.no]
                                        val bs = synchronized(blocks) { blocks.filter { it.first < 0 || it.first == item.no }.map { it.second } }
                                        val all = synchronized(blocks) { blocks.filter { it.first < 0 || it.first in members }.map { it.second } }
                                        if (pr == null || bs.none { it.kind == "proto" } || all.isEmpty()) "${item.no}:0:0:0:-1" else {
                                            val a0 = all.minOf { it.t0 }; val z0 = all.maxOf { it.t1 }
                                            val m = ProtoMeasurement(samples.filter { it.tMs in a0..z0 }.map { BatteryProbe.toMeter(it) }, bs, pr, calRes.calib, 0, radio = true)
                                            "${item.no}:${if (m.valid) 1 else 0}:${if (m.enoughToStop) 1 else 0}:${m.rows.count { it.used }}:${m.rse ?: -1.0}"
                                        }
                                    } catch (_: Throwable) { "${item.no}:0:0:0:-1" }
                                }
                                ph.send('E', "acc ${p.getOrNull(1) ?: "0"} $ans".toByteArray())
                                // Тихий узел — на ноутбук: энергия выполнения и ошибка по протоколам, парный по циклам
                                try {
                                    val parts = cfgs.values.sortedBy { it.no }.mapNotNull { item ->
                                        val pr = perRun[item.no] ?: return@mapNotNull null
                                        val bs = synchronized(blocks) { blocks.filter { it.first < 0 || it.first == item.no }.map { it.second } }
                                        val all = synchronized(blocks) { blocks.filter { it.first < 0 || it.first in members }.map { it.second } }
                                        if (bs.none { it.kind == "proto" } || all.isEmpty()) return@mapNotNull null
                                        val a0 = all.minOf { it.t0 }; val z0 = all.maxOf { it.t1 }
                                        val m = ProtoMeasurement(samples.filter { it.tMs in a0..z0 }.map { BatteryProbe.toMeter(it) }, bs, pr, calRes.calib, 0, radio = true)
                                        val e = m.mean ?: return@mapNotNull null
                                        val cyc = if (item.kind == ProtocolKind.PAIRWISE) " [по циклам: " + m.rows.joinToString(" ") { "%.0f".format(it.e * 1e6) } + "]" else ""
                                        "${item.title.substringBefore(",")} %.0f мкДж ±%.1f %%".format(e * 1e6, 100 * (m.rse ?: 0.0)) + cyc
                                    }
                                    ph.label("  тихий узел, цикл ${p.getOrNull(1) ?: "?"}: " + parts.joinToString("; "))
                                } catch (_: Throwable) { }
                                line("Точность замера — ведущему (цикл ${p.getOrNull(1) ?: "?"})")
                            }
                        }
                        'U' -> break@loop
                    }
                }
                val wait = base + 100L * n - SystemClock.elapsedRealtime()
                if (wait > 0) SystemClock.sleep(wait)
            }
        } catch (e: Abort) { aborted = e.message
        } catch (e: Throwable) { aborted = e.message ?: e.javaClass.simpleName
        } finally {
            current?.let { it.stop = true; it.target = 0 }
            stopAll.set(true); worker.join(5000)
        }
        synchronized(blocks) { blocks.removeAll { (_, b) -> warm.any { (a, z) -> b.t0 in a..z } } }
        line("\nДлительность: %.1f мин".format((SystemClock.elapsedRealtime() - t0) / 60000.0))

        // Результат по каждой настройке: блоки серии и простои (отметки ведущего), как у ведущего
        val done = ArrayList<Pair<CfgItem, ProtoMeasurement>>()
        val members = cfgs.keys
        for (item in cfgs.values.sortedBy { it.no }) {
            val pr = perRun[item.no] ?: continue
            val bs = synchronized(blocks) { blocks.filter { it.first < 0 || it.first == item.no }.map { it.second } }
            val all = synchronized(blocks) { blocks.filter { it.first < 0 || it.first in members }.map { it.second } }
            if (bs.none { it.kind == "proto" } || all.isEmpty()) continue
            val a = all.minOf { it.t0 }; val z = all.maxOf { it.t1 }
            val m = ProtoMeasurement(samples.filter { it.tMs in a..z }.map { BatteryProbe.toMeter(it) }, bs, pr, calRes.calib, 0, radio = true)
            for (l in m.summary("Настройка ${item.no}: ${item.title}", withModel = false).trimEnd().lines()) detail(l)
            line(ru.spbpu.fanet.core.meter.MdReport.protoBrief(item.title, m))
            done.add(item to m)
        }
        synchronized(keyProblems) {
            if (keyProblems.isEmpty()) line("Число выполнений совпало с ведущим во всех сериях (ключи сверяет ведущий).")
            else { line("ВНИМАНИЕ:"); keyProblems.take(10).forEach { line("  $it") } }
        }
        if (aborted != null) line("\nЗАМЕР ОСТАНОВЛЕН: $aborted")
        val csv = StringBuilder().append(BatteryProbe.CSV_HEADER).append('\n')
        for (s in samples) csv.append(BatteryProbe.csv(s)).append('\n')
        val bcsv = StringBuilder("cfg,kind,t0_ms,t1_ms,runs,bytes_tx,bytes_rx,msgs,busy_ms,wait_us,waits,gaps\n")
        synchronized(blocks) { for ((cfg, b) in blocks) bcsv.append("$cfg,${b.kind},${b.t0},${b.t1},${b.ops},${b.bytesTx},${b.bytesRx},${b.msgs},${b.busyMs},${b.waitUs},${b.waits},${b.gaps.joinToString(";")}\n") }
        val md = ru.spbpu.fanet.core.meter.MdReport.doc(sb.toString(), ru.spbpu.fanet.core.meter.MdReport.proto(done.map { (it, m) ->
            ru.spbpu.fanet.core.meter.MdReport.ProtoLine(ProtoRun.kindNames[it.kind] ?: it.kind.name, it.n, "Y$node", m) }, calRes.calib?.eM, true,
            synchronized(keyProblems) { keyProblems.isEmpty() }), if (aborted == null) null else false, aborted?.let { "замер остановлен — $it" })
        val files = Reports.save(svc, "stand", sb.toString(), mapOf("csv" to csv.toString(), "blocks.csv" to bcsv.toString()), md)
        val expFiles = try {
            val cal = calRes.calib
            if (cal == null || done.none { it.second.mean != null }) emptyList() else {
                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
                val p = try { ru.spbpu.fanet.core.theory.Params.from(cal, "${DevName.full}", stamp, emptyList()) } catch (_: Exception) { null }
                val rf = ru.spbpu.fanet.core.theory.Experiment.file(done.map { (it, m) ->
                    ru.spbpu.fanet.core.theory.Experiment.Item(it.kind, "Y1", it.n, 0L, true, m) }, p, cal.eM,
                    linkedMapOf("device" to "${DevName.full}", "date" to stamp, "preset" to "$title (узел Y$node из $k телефонов)",
                        "e_M" to String.format(java.util.Locale.US, "%.6g", cal.eM), "report" to files.first().name))
                Reports.save(svc, "exp", rf.write(), emptyMap()).also { line("\nФайл эксперимента: ${it.first().name}") }
            }
        } catch (e: Throwable) { line("Файл эксперимента не создан: $e"); emptyList() }
        CalState.files = files + expFiles
        svc.exchangeWithProtoPeer(ph, files + expFiles)
        CalState.add("\nГотово. Архив отправлен на ноутбук.")
    }
}
