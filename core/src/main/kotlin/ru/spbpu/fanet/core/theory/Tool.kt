package ru.spbpu.fanet.core.theory

import ru.spbpu.fanet.core.meter.CalibFromReports
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.zip.ZipFile

/**
 * Режимы расчёта для ноутбука, в той же программе fanet-peer:
 *   fanet-peer params  <папка или архив отчётов>   → params_*.txt (параметры телефона по калибровкам) и theory_*.txt
 *   fanet-peer theory  <params_*.txt>              → theory_*.txt
 *   fanet-peer compare <theory_*.txt> <exp_*.txt> [ещё exp_*.txt]  → compare_*.txt (эксперименты с радио и без — вместе)
 * Можно и без слова-команды — по содержимому файлов:
 * архив или папка отчётов → параметры и теория; файл параметров → теория; теория и эксперимент → сравнение.
 * Результаты пишутся рядом с первым входным файлом.
 */
object Tool {
    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmm").format(Date())
    private fun dateText() = SimpleDateFormat("yyyy-MM-dd HH:mm").format(Date())
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9А-Яа-яЁё._-]+"), "_").trim('_').ifEmpty { "phone" }

    fun isCommand(args: Array<String>) = args.isNotEmpty() && (args[0] in setOf("params", "theory", "compare") || File(args[0]).exists())

    fun run(args: Array<String>, out: (String) -> Unit) {
        val cmd = if (args[0] in setOf("params", "theory", "compare")) args[0] else null
        val files = (if (cmd != null) args.drop(1) else args.toList()).map { File(it) }
        if (files.isEmpty()) { out("Укажите файлы: params <отчёты>, theory <параметры>, compare <теория> <эксперимент>"); return }
        val kinds = files.associateWith { kind(it) }
        when {
            cmd == "params" || (cmd == null && kinds.values.all { it == "reports" }) -> {
                val p = paramsFrom(files)
                val dir = files.first().let { if (it.isDirectory) it else it.absoluteFile.parentFile }
                val pf = File(dir, "params_${safe(p.s("device"))}_${stamp()}.txt"); pf.writeText(p.write())
                out("Параметры телефона: ${pf.path}")
                theory(p, dir, out)
            }
            cmd == "theory" || (cmd == null && kinds.values.all { it == "params" }) -> {
                val f = files.first(); theory(Params.read(f.readText()), f.absoluteFile.parentFile, out)
            }
            cmd == "compare" || (cmd == null && kinds.values.toSet() == setOf("theory", "experiment")) -> {
                val t = files.firstOrNull { kinds[it] == "theory" } ?: files[0]
                // Несколько файлов эксперимента (с радио и без) — вместе
                val es = files.filter { kinds[it] == "experiment" }.ifEmpty { listOf(files[1]) }.sortedBy { it.name }
                val e = es.last()
                val text = Compare.run(ResultFile.read(t.readText()), Compare.merge(es.map { ResultFile.read(it.readText()) }), dateText())
                val cf = File(e.absoluteFile.parentFile, "compare_" + e.name.removePrefix("exp_"))
                cf.writeText(text); out(text); out("Сравнение: ${cf.path}")
            }
            else -> out("Не понял, что делать с файлами: " + kinds.entries.joinToString { "${it.key.name} — ${it.value}" } +
                ". Нужны: архив или папка отчётов; или файл параметров (params_*); или теория (theory_*) и эксперимент (exp_*).")
        }
    }

    private fun theory(p: Params, dir: File, out: (String) -> Unit) {
        val rf = Theory.file(p, dateText())
        val tf = File(dir, "theory_${safe(p.s("device"))}_${stamp()}.txt"); tf.writeText(rf.write())
        out(rf.text); out("Теоретический расчёт: ${tf.path}")
    }

    fun kind(f: File): String = when {
        f.isDirectory -> "reports"
        f.name.endsWith(".zip", true) -> "reports"
        else -> {
            val head = f.bufferedReader(Charsets.UTF_8).use { r -> (1..40).mapNotNull { r.readLine() } }
            when {
                head.any { it.startsWith("# FANET KE — параметры") } -> "params"
                head.any { it.trim() == "type = theory" } -> "theory"
                head.any { it.trim() == "type = experiment" } -> "experiment"
                f.name.startsWith("cpu_") || f.name.startsWith("net_") || f.name.startsWith("proto_") || f.name.startsWith("radio_") || f.name.startsWith("wait_") -> "reports"
                else -> "неизвестный файл"
            }
        }
    }

    /** Параметры по отчётам калибровок (cpu_*.txt, net_*.txt) из папок, архивов и отдельных файлов. */
    fun paramsFrom(files: List<File>): Params {
        val reports = ArrayList<Pair<String, String>>()
        for (f in files) when {
            f.isDirectory -> f.listFiles()!!.filter { ru.spbpu.fanet.core.meter.ReportName.isText(it.name) }.forEach { reports.add(it.name to it.readText()) }
            f.name.endsWith(".zip", true) -> ZipFile(f).use { z ->
                for (e in z.entries()) { val n = e.name.substringAfterLast('/'); if (ru.spbpu.fanet.core.meter.ReportName.isText(n)) reports.add(n to z.getInputStream(e).readBytes().toString(Charsets.UTF_8)) }
            }
            else -> reports.add(f.name to f.readText())
        }
        // Калибровки; отчёты прогона протоколов — для времени обмена после паузы; одинаковые имена — один раз
        val cal = reports.distinctBy { it.first }.filter { it.first.startsWith("cpu_") || it.first.startsWith("net_") || it.first.startsWith("proto_") || it.first.startsWith("radio_") || it.first.startsWith("wait_") }
        val res = CalibFromReports.from(cal)
        val c = res.calib ?: throw IllegalArgumentException("в отчётах нет годной калибровки процессора")
        val device = cal.firstOrNull { it.first.startsWith("cpu_") }?.second?.lines()?.firstOrNull { it.startsWith("Устройство: ") }
            ?.removePrefix("Устройство: ")?.substringBefore(" (") ?: "телефон"
        val used = cal.filter { it.second.contains("ИТОГ: калибровка годная") }.map { ru.spbpu.fanet.core.meter.ReportName.stem(it.first) }.sorted()
        return Params.from(c, device, dateText(), used)
    }
}
