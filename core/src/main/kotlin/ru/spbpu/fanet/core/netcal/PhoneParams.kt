package ru.spbpu.fanet.core.netcal

import java.io.File

/**
 * постоянные параметры телефонов на ноутбуке — папка phone_params рядом с reports, файл на телефон
 * «<модель>_<номер>.txt» (номер — ANDROID_ID из заголовка отчёта). Хранит κ операций, которые у одного телефона почти
 * не меняются (SHA-256, SHA-512, AES, расширение ключа, кодирование, ПДСЧ: разброс между калибровками в пределах шума,
 * < 1 % энергии любого протокола), чтобы мерить их один раз и не терять при удалении отчётов на телефоне.
 * Обновляется каждым годным отчётом процессора, где операции измерены (не взяты из сохранённых).
 */
object PhoneParams {
    const val DIR = "phone_params"
    private val KAPPA = Regex("^κ_(H256|H512|AES|KE|C|R) = [0-9 ,.eE+-]+ по энергии ± [0-9 ,.]+ %; по времени [0-9 ,.eE+-]+;.*")
    private val ID = Regex("Номер телефона: ([0-9A-Za-z]+)")
    private val DEV = Regex("Устройство: (.+?) \\(")

    fun dirFor(reports: File) = File(reports.absoluteFile.parentFile ?: File("."), DIR)

    /** Строки κ операций, измеренных в этом отчёте (не из сохранённых). */
    /** И строка работы программы пустого протокола (ν₀, ν) — тоже мерится один раз. */
    private val NU = Regex("^ν₀ = [0-9 ,.eE+-]+ умножений на выполнение; ν = [0-9 ,.eE+-]+ умножений на сообщение.*")
    private fun kept(l: String) = KAPPA.matches(l) || NU.matches(l)
    fun measuredOps(text: String) = text.lines().filter { kept(it) && !it.contains("[сохранено") && !it.contains("[из ") }
    fun hasOps(text: String) = text.lines().any { KAPPA.matches(it) }
    fun hasNu(text: String) = text.lines().any { NU.matches(it) }
    fun idOf(text: String) = ID.find(text)?.groupValues?.get(1)
    fun modelOf(text: String) = DEV.find(text)?.groupValues?.get(1)?.trim()
    private fun safe(s: String) = s.replace(Regex("[^0-9A-Za-z._-]+"), "_")

    /** Запомнить κ операций из годного отчёта процессора. */
    fun learn(dir: File, name: String, text: String): File? {
        if (!text.contains("ИТОГ: калибровка годная")) return null
        val ops = measuredOps(text); if (ops.count { KAPPA.matches(it) } < 4) return null
        val model = modelOf(text) ?: return null
        val id = idOf(text) ?: "noid"
        dir.mkdirs()
        val f = File(dir, safe(model) + "_" + id + ".txt")
        val date = Regex("_(\\d{8}_\\d{4})").find(name)?.groupValues?.get(1) ?: ""
        // Не затирать более новый отчёт более старым (при чтении старых архивов)
        val old = if (f.exists()) Regex("^Отчёт: .*_(\\d{8}_\\d{4})", RegexOption.MULTILINE).find(f.readText(Charsets.UTF_8))?.groupValues?.get(1) else null
        if (old != null && old > date) return f
        f.writeText(buildString {
            appendLine("# FANET KE — постоянные параметры телефона (κ операций: в умножениях этого телефона)")
            appendLine("Устройство: $model")
            appendLine("Номер телефона: $id")
            appendLine("Отчёт: $name")
            ops.forEach { appendLine(it) }
        }, Charsets.UTF_8)
        return f
    }

    /** Из архива отчётов: все годные отчёты процессора с измеренными операциями. */
    fun learnZip(dir: File, zip: File): Int = try {
        var n = 0
        java.util.zip.ZipFile(zip).use { z ->
            for (e in z.entries().toList().filter { it.name.substringAfterLast('/').let { b -> b.startsWith("cpu_") && b.endsWith(".md") } }.sortedBy { it.name }) {
                val t = z.getInputStream(e).readBytes().toString(Charsets.UTF_8)
                if (learn(dir, e.name.substringAfterLast('/'), t) != null) n++
            }
        }
        n
    } catch (_: Exception) { 0 }

    /** Сохранённые строки κ для телефона отчёта: по номеру, иначе по модели (последний по времени файл). */
    fun linesFor(dirs: List<File>, text: String): Pair<File, List<String>>? {
        val id = idOf(text); val model = modelOf(text)?.let { safe(it) }
        for (d in dirs) {
            val fs = d.listFiles { f -> f.name.endsWith(".txt") } ?: continue
            val f = (id?.let { i -> fs.firstOrNull { it.name.endsWith("_$i.txt") } }
                ?: model?.let { m -> fs.filter { it.name.startsWith(m + "_") }.maxByOrNull { it.lastModified() } }) ?: continue
            val ls = f.readText(Charsets.UTF_8).lines().filter { kept(it) }
            if (ls.isNotEmpty()) return f to ls
        }
        return null
    }
}
