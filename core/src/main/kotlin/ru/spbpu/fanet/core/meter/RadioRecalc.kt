package ru.spbpu.fanet.core.meter

import java.io.File

/**
 * Пересчёт калибровки радиомодуля по сохранённым показаниям: radio_*.csv и radio_*.blocks.csv из папки или архива
 * отчётов; e_M — из годного cpu_*.txt рядом. Запуск: java -cp fanet-peer.jar ru.spbpu.fanet.core.meter.RadioRecalc <папка>…
 *
 * отчёты радиомодуля версий при расчёте теории и сравнении пересчитываются текущей моделью
 * (refresh) — бодрствование стало включать и время самого обмена, как в расчёте времени протокола.
 */
object RadioRecalc {
    /** Версия, с которой текст отчёта радиомодуля соответствует текущей модели. */
    const val MODEL_VERSION = 1405

    private fun summaryOf(csv: String, blocksCsv: String, eM: Double?, rtt: Double?): String {
        val samples = MeterAnalysis.parseCsv(csv)
        val blocks = blocksCsv.lines().drop(1).filter { it.isNotBlank() }.map { l -> val c = l.split(',')
            CalBlock(c[0], c[1].toLong(), c[2].toLong(), ops = c[3].toLong(), busyMs = c[4].toLong(), bytesTx = c[5].toLong(), bytesRx = c[6].toLong(), msgs = c[7].toLong()) }
        return RadioCalibration(samples, blocks, eM).summary(rtt)
    }

    private fun eMOf(files: Map<String, String>) = files.filter { it.key.startsWith("cpu_") && ReportName.isText(it.key) && it.value.contains("ИТОГ: калибровка годная") }
        .toSortedMap().values.lastOrNull()?.let { t -> Regex("""e_M = ([0-9]+,[0-9]+)""").find(t)?.groupValues?.get(1)?.replace(',', '.')?.toDouble()?.times(1e-6) }

    private fun rttOf(text: String) = Regex("""медиана ([0-9]+,[0-9]+) мс""").find(text)?.groupValues?.get(1)?.replace(',', '.')?.toDouble()?.div(1000)

    /**
     * Файлы отчётов (имя → текст, в том числе .csv): тексты radio_*.txt старых версий, для которых есть показания,
     * заменяются пересчётом (шапка отчёта — та же, в конце — отметка о пересчёте).
     */
    fun refresh(files: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap(files)
        // Вспышки умножений, отброшенные из-за неровной мощности, — по показаниям
        for ((name, text) in files) {
            if (!name.startsWith("cpu_") || !ReportName.isText(name) || text.contains("медленнее непрерывной")) continue
            val base = ReportName.stem(name)
            val csv = files["$base.csv"] ?: continue; val bl = files["$base.blocks.csv"] ?: continue
            if (!bl.contains("\n" + CpuCalibration.BURST + ",")) continue
            try {
                val blocks = bl.lines().drop(1).filter { it.isNotBlank() }.map { l -> val c = l.split(',')
                    CalBlock(c[0], c[1].toLong(), c[2].toLong(), c[3].toLong(), busyMs = c.getOrNull(5)?.toLongOrNull() ?: 0L) }
                val b = CpuCalibration(MeterAnalysis.parseCsv(csv), blocks).burst ?: continue
                out[name] = text + "\nВспышки умножений (пересчитано по показаниям): " + ("скорость %.3f млн/с — медленнее непрерывной в %.2f раза ± %.2f\n")
                    .format(b[2] / 1e6, b[0], b[4]).replace('.', ',')
            } catch (_: Exception) {}
        }
        val eM = eMOf(files)
        for ((name, text) in files) {
            if (!name.startsWith("radio_") || !ReportName.isText(name)) continue
            if (CalibFromReports.version(text) >= MODEL_VERSION) continue
            val base = ReportName.stem(name)
            val csv = files["$base.csv"] ?: continue; val bl = files["$base.blocks.csv"] ?: continue
            try {
                val head = text.substringBefore("КАЛИБРОВКА РАДИОМОДУЛЯ")
                out[name] = head + summaryOf(csv, bl, eM, rttOf(text)) + "(пересчитано моделью ${ru.spbpu.fanet.core.Version.NAME} по показаниям этой калибровки)\n"
            } catch (_: Exception) {}
        }
        return out
    }

    fun recalc(dir: File): String {
        val files = dir.listFiles()!!.filter { it.isFile && (ReportName.isText(it.name) || it.name.endsWith(".csv")) }.associate { it.name to it.readText() }
        val csv = files.keys.filter { it.startsWith("radio_") && it.endsWith(".csv") && !it.endsWith(".blocks.csv") }.sorted().last()
        val base = csv.removeSuffix(".csv")
        return summaryOf(files.getValue(csv), files.getValue("$base.blocks.csv"), eMOf(files), rttOf(files["$base.txt"] ?: files["$base.md"] ?: ""))
    }

    @JvmStatic fun main(args: Array<String>) { for (a in args) { println("=== $a"); print(recalc(File(a))) } }
}
