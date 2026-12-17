package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.MeterAnalysis
import ru.spbpu.fanet.core.meter.NetCalibration
import java.io.File

/**
 * Повторный расчёт калибровки сети по сохранённым net_*.csv и net_*.blocks.csv.
 * Аргументы: каталог [e_M в мкДж — для ρ и σ, если на телефоне не было калибровки процессора].
 */
object NetReplay {
    @JvmStatic fun main(args: Array<String>) {
        val dir = File(args.firstOrNull() ?: "docs/phones/net_2026-12-03")
        val eM = args.getOrNull(1)?.toDouble()?.let { it * 1e-6 }
        for (f in dir.listFiles { x -> x.name.startsWith("net_") && x.name.endsWith(".blocks.csv") }!!.sortedBy { it.name }) {
            val samplesF = File(dir, f.name.removeSuffix(".blocks.csv") + ".csv")
            val blocks = f.readLines().drop(1).filter { it.isNotBlank() }.map { l ->
                val c = l.split(',')
                CalBlock(c[0], c[1].toLong(), c[2].toLong(), bytesTx = c[3].toLong(), bytesRx = c[4].toLong(), msgs = c[5].toLong())
            }
            val cal = NetCalibration(MeterAnalysis.parseCsv(samplesF.readText()), blocks, eM)
            println("=== ${samplesF.name}"); print(cal.summary())
        }
    }
}
