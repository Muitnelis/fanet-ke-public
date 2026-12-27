package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.meter.MeterAnalysis
import java.io.File

/**
 * Повторный анализ сохранённых CSV-отчётов телефонов новым модулем MeterAnalysis.
 * Запуск: MeterReplay <каталог с check_*.csv>. Первые 10 с простоя отбрасываются
 * (в ранних отчётах не было паузы перед простоем).
 */
object MeterReplay {
    @JvmStatic fun main(args: Array<String>) {
        val dir = File(args.firstOrNull() ?: "docs/phones/batch_2026-12-01")
        for (f in dir.listFiles { x -> x.name.endsWith(".csv") }!!.sortedBy { it.name }) {
            val a = MeterAnalysis(MeterAnalysis.parseCsv(f.readText()), idleSkipMs = 10_000)
            println("=== ${f.name}")
            print(a.summary())
        }
    }
}
