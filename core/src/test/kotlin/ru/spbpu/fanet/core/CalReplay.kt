package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.CpuCalibration
import ru.spbpu.fanet.core.meter.MeterAnalysis
import java.io.File

/** Повторный расчёт калибровки процессора по сохранённым cpu_*.csv и cpu_*.blocks.csv. */
object CalReplay {
    @JvmStatic fun main(args: Array<String>) {
        val dir = File(args.firstOrNull() ?: "docs/phones/cal_2026-12-01")
        for (f in dir.listFiles { x -> x.name.startsWith("cpu_") && x.name.endsWith(".blocks.csv") }!!.sortedBy { it.name }) {
            val samplesF = File(dir, f.name.removeSuffix(".blocks.csv") + ".csv")
            val blocks = f.readLines().drop(1).filter { it.isNotBlank() }.map { l ->
                val c = l.split(','); CalBlock(c[0], c[1].toLong(), c[2].toLong(), c[3].toLong())
            }
            val cal = CpuCalibration(MeterAnalysis.parseCsv(samplesF.readText()), blocks)
            println("=== ${samplesF.name}"); print(cal.summary())
        }
        // Данные без пригодного источника мощности не должны приводить к падению
        val empty = CpuCalibration(List(50) { ru.spbpu.fanet.core.meter.MeterSample(it * 100L, "idle", null, null, null) },
            listOf(CalBlock("idle", 0, 1000), CalBlock("mul", 1000, 2000, 10), CalBlock("idle", 2000, 3000), CalBlock("add", 3000, 4000, 10)))
        println("=== без источника: " + empty.summary().lines().last())
    }
}
