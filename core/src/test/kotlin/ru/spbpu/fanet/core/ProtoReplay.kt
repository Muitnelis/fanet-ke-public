package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.CalibFromReports
import ru.spbpu.fanet.core.meter.MeterAnalysis
import ru.spbpu.fanet.core.meter.ProtoMeasurement
import java.io.File

/**
 * Пересчёт сохранённого прогона протоколов: ProtoReplay <папка> [префикс proto_…].
 * Калибровки — из годных отчётов cpu_*.txt / net_*.txt в той же папке (как на телефоне).
 */
object ProtoReplay {
    @JvmStatic fun main(args: Array<String>) {
        val dir = File(args[0])
        val base = dir.listFiles()!!.map { it.name }.filter { it.startsWith(args.getOrElse(1) { "proto_" }) && it.endsWith(".txt") && !it.endsWith(".peer.txt") }.sorted().last().removeSuffix(".txt")
        val samples = MeterAnalysis.parseCsv(File(dir, "$base.csv").readText())
        val periods = HashMap<Int, Long>()
        val blocks = File(dir, "$base.blocks.csv").readLines().drop(1).filter { it.isNotBlank() }.map { l ->
            val p = l.split(",")
            if (p.size > 9) periods[p[0].toInt()] = p[9].toLong()
            p[0].toInt() to CalBlock(p[1], p[2].toLong(), p[3].toLong(), ops = p[4].toLong(), bytesTx = p[5].toLong(), bytesRx = p[6].toLong(),
                msgs = p[7].toLong(), busyMs = p.getOrNull(8)?.toLongOrNull() ?: 0)
        }
        val keys = listOf("M", "A", "I", "Mq", "Aq", "Iq", "H256", "H512", "AES", "KE", "bitsSent", "bitsRecv", "msgSent", "msgRecv")
        // Counts.csv не содержал Mp и Ip (P-256): берём их из строки «На одно выполнение» отчёта
        val report = File(dir, "$base.txt").readText()
        fun fromReport(cfg: Int, key: String): Double? {
            val sec = report.substringAfter("== Настройка $cfg:", "").ifEmpty { return null }
            val line = sec.lines().firstOrNull { it.startsWith("На одно выполнение") } ?: return null
            return Regex("(?<![A-Za-z])$key = ([0-9 ,.]+)").find(line)?.groupValues?.get(1)?.trim()?.trimEnd(',')?.replace(" ", "")?.replace(',', '.')?.toDoubleOrNull()
        }
        val counts = File(dir, "$base.counts.csv").readLines()
        val hdr = counts[0].split(",")
        val cfgs = counts.drop(1).filter { it.isNotBlank() }.map { l ->
            val p = l.split(","); val m = hdr.indices.associate { hdr[it] to p[it] }
            Triple(m.getValue("cfg").toInt(), "${m["protocol"]} n=${m["n"]} узел ${m["node"]}", (keys + listOf("Mp", "Ip")).filter { it in m }.associateWith { m.getValue(it).toDouble() }.toMutableMap().also { pr ->
                if ("Mp" !in m) for (k in listOf("Mp", "Ip")) fromReport(m.getValue("cfg").toInt(), k)?.let { pr[k] = it } })
        }
        val radio = !base.startsWith("comp_")      // Comp_ — прогон вычислений без радио
        val cal = CalibFromReports.from(dir.listFiles()!!.filter { it.name.endsWith(".txt") && !it.name.startsWith("proto_") && !it.name.startsWith("comp_") }.map { it.name to it.readText() })
        val names = mapOf("GROUP" to "групповой", "PAIRWISE" to "парный", "DH25519" to "DH с подписью (Curve25519)", "DHP256" to "DH с подписью (P-256)")
        val meta = counts.drop(1).filter { it.isNotBlank() }.associate { l -> val p = l.split(","); p[0].toInt() to (p[1] to p[2].toInt()) }
        val nodes = counts.drop(1).filter { it.isNotBlank() }.associate { l -> val p = l.split(","); p[0].toInt() to (if (p[3] == "0") "Z" else "Y1") }
        val exp = ArrayList<ru.spbpu.fanet.core.theory.Experiment.Item>()

        println(cal.description)
        for ((cfg, title, perRun) in cfgs) {
            val own = blocks.filter { it.first == cfg && it.second.kind == "proto" }.map { it.second }
            if (own.isEmpty()) continue
            val a = own.minOf { it.t0 } - 80_000; val z = own.maxOf { it.t1 } + 80_000
            val idles = blocks.filter { it.second.kind == "idle" && (it.first == cfg || it.first <= 0) && it.second.t0 in a..z }.map { it.second }
            val bs = (idles + own).sortedBy { it.t0 }
            val m = ProtoMeasurement(samples.filter { it.tMs in bs.first().t0..bs.last().t1 }, bs, perRun, cal.calib, periods[cfg] ?: 0, radio = radio)
            println(); print(m.summary("Настройка $cfg: $title"))
            val (kind, n) = meta.getValue(cfg)
            exp.add(ru.spbpu.fanet.core.theory.Experiment.Item(ru.spbpu.fanet.core.proto.ProtocolKind.valueOf(kind), nodes.getValue(cfg), n, periods[cfg] ?: 0, radio, m))
        }
        // Файл эксперимента (третий аргумент — куда записать): тот же формат, что у теоретического расчёта
        args.getOrNull(2)?.let { out ->
            val c = cal.calib!!
            val p = try { ru.spbpu.fanet.core.theory.Params.from(c, "replay", "", emptyList()) } catch (_: Exception) { null }
            val rf = ru.spbpu.fanet.core.theory.Experiment.file(exp, p, c.eM, linkedMapOf("device" to (File(dir, "$base.txt").readLines().firstOrNull { it.startsWith("Устройство: ") }
                ?.removePrefix("Устройство: ")?.substringBefore(" (") ?: ""), "date" to base, "preset" to "пересчёт ProtoReplay", "report" to "$base.txt"))
            File(out).writeText(rf.write()); println("Файл эксперимента: $out")
        }
    }
}
