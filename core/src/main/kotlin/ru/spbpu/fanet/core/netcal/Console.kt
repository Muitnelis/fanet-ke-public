package ru.spbpu.fanet.core.netcal

import java.util.Locale

/**
 * Короткие строки для окна ноутбука. В файл журнала идут прежние полные строки (для разбора сбоев), в окно —
 * одна строка на событие единого вида: «чч:мм:сс  узел  событие». Строки блоков калибровки и серий протоколов
 * сжимаются в колонки; номера версий в скобках и пояснения после «—» в окне не показываются.
 */
object Console {
    private val ru = Locale("ru")
    private const val NAME = 34

    private fun dots(name: String) = if (name.length >= NAME) name.take(NAME - 1) + "… " else name + " " + ".".repeat(NAME - name.length - 1) + " "

    private fun num(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

    private fun rate(x: Double) = when {
        x >= 1e6 -> String.format(ru, "%.3g млн/с", x / 1e6)
        x >= 1e3 -> String.format(ru, "%.3g тыс./с", x / 1e3)
        else -> String.format(ru, "%.3g /с", x)
    }

    private fun shortKind(s: String) = s.replace("DH с подписью ", "DH ")

    /** Сжатая строка события (без времени и узла). */
    fun compact(text: String): String {
        var t = text.trim()
        t = t.replace(Regex("""\s*\((?:с |до )?\d\.\d+(?:\.\d+)?\)"""), "")
        // Серия протокола: «парный, n = 2, узел Z: 2313 выполнений за 15 с, 617 сообщ./с, ключи совпали»
        Regex("""^(.+?), n = (\d+), узел (\S+): (\d+) выполнени\S* за \d+ с(?:, ([0-9.,]+) сообщ\./с)?(?:, (.+))?$""").find(t)?.let { m ->
            val (kind, n, _, runs, msg, keys) = m.destructured
            return dots("${shortKind(kind)}, n = $n") + "%6s вып.".format(runs) + (if (msg.isNotEmpty()) "  %5s сообщ/с".format(msg) else "") +
                (if (keys.isEmpty()) "" else if (keys.startsWith("ключи совпали")) "  ✓" else "  ✗ $keys")
        }
        // Блок калибровки процессора: «умножения в поле, 15 с: 1,335e+06 операций в секунду[ во вспышках]»
        Regex("""^(.+?), \d+ с: ([0-9.,eE+-]+) операций в секунду( во вспышках)?$""").find(t)?.let { m ->
            val v = num(m.groupValues[2]) ?: return t
            return dots(m.groupValues[1].replace(Regex(""" \([^)]*\)"""), "")) + rate(v) + m.groupValues[3]
        }
        // Блок шаблона радиомодуля: «пакет 1 × 72 Б, период 200 мс: пакетов 75»
        Regex("""^пакет (.+): пакетов (\d+)$""").find(t)?.let { m -> return dots(m.groupValues[1].replace(" без ожидания ответа", " без ответов").replace(", период ", ", раз в ")) + "%5s пакетов".format(m.groupValues[2]) }
        // Поток чередования радиомодуля: «поток 72 Б: 231,4 пакетов/с»
        Regex("""^(поток .+): ([0-9.,]+) пакетов/с$""").find(t)?.let { m -> return dots(m.groupValues[1].replace(" без ожидания ответа", " без ответов")) + "%7s пакетов/с".format(m.groupValues[2]) }
        Regex("""^простой, \d+ с$""").find(t)?.let { return "простой" }
        Regex("""^(?:Процессор|Радиомодуль|Цикл)(?:: (?:цикл|круг))? ?(\d+.*)$""", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            if (t.startsWith("Процессор") || t.startsWith("Радиомодуль") || t.startsWith("Цикл"))
                return "── " + t.replaceFirst(Regex("^Цикл"), "цикл")
        }
        // «Тест шума: простой 0,42 Вт, шум ±0,002 Вт — тихо, все величины …» — до первого пояснения
        if (t.startsWith("Тест шума")) return t.substringBefore(", все величины").substringBefore(": точность").substringBefore(". Можно")
        return t
    }
}
