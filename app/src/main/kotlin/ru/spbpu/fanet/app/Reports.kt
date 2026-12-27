package ru.spbpu.fanet.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File

/** Сохранение отчётов в каталог для отправки и отправка файлами через ReportFileProvider. */
object Reports {
    /**
     * Сохраняет сводку (.txt) и дополнительные файлы (расширение → содержимое).
     * Имя: <вид>_<производитель>_<модель>_<дата_время>. Отчёты другого вида не удаляются.
     */
    /** Md — отчёт в Markdown: тогда основной файл — .md (в нём и журнал summary), иначе — .txt. */
    fun save(ctx: Context, kind: String, summary: String, extra: Map<String, String>, md: String? = null): List<File> {
        val dir = ReportFileProvider.dir(ctx)   // Отчёты накапливаются; удаляются кнопкой «Очистить отчёты»
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(java.util.Date())
        val base = "${kind}_${DevName.full}_$stamp".replace(Regex("[^A-Za-z0-9_.-]"), "_")
        val out = ArrayList<File>()
        out.add(if (md != null) File(dir, "$base.md").apply { writeText(md, Charsets.UTF_8) }
            else File(dir, "$base.txt").apply { writeText(summary, Charsets.UTF_8) })
        for ((ext, text) in extra) out.add(File(dir, "$base.$ext").apply { writeText(text, Charsets.UTF_8) })
        return out
    }

    /** Все сохранённые отчёты (проверки, калибровки процессора и сети) — кроме архивов и отметки отправки. */
    fun all(ctx: Context): List<File> =
        ReportFileProvider.dir(ctx).listFiles()?.filter { !it.name.endsWith(".zip") && it.name != SENT }?.sortedBy { it.name } ?: emptyList()

    fun clear(ctx: Context) { ReportFileProvider.dir(ctx).listFiles()?.forEach { it.delete() } }

    /** Отметка последней удачной отправки на ноутбук (время, мс). */
    private const val SENT = "sent.mark"
    private val BASE = Regex("""^(.+_\d{8}_\d{4})""")
    private fun baseOf(f: File) = BASE.find(f.name)?.groupValues?.get(1)

    /** Отправка удалась: следующий архив — только отчёты, появившиеся после этого времени. */
    fun markSent(ctx: Context, t: Long) { File(ReportFileProvider.dir(ctx), SENT).writeText(t.toString()) }

    /**
     * Отчёты для архива — последние, а не все накопленные: появившиеся после прошлой отправки и последние калибровки
     * процессора и радиомодуля (по ним ноутбук сравнивает стенд). Ничего нового — последний отчёт каждого вида.
     */
    fun latest(ctx: Context): List<File> {
        val files = all(ctx).filter { it.name != SENT }
        val since = File(ReportFileProvider.dir(ctx), SENT).takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: Long.MAX_VALUE   // Отправок ещё не было — последний отчёт каждого вида
        val bases = HashSet<String>()
        files.filter { it.lastModified() > since }.mapNotNullTo(bases) { baseOf(it) }
        // Последний отчёт вида (cpu, radio — всегда; остальные — если нового нет): по времени в имени
        val kinds = if (bases.isEmpty()) files.mapNotNull { baseOf(it)?.substringBefore('_') }.toSet() else setOf("cpu", "radio")
        for (k in kinds) files.mapNotNull { baseOf(it) }.filter { it.startsWith(k + "_") }.maxByOrNull { it.takeLast(13) }?.let { bases.add(it) }
        return files.filter { f -> baseOf(f)?.let { it in bases } ?: (since != Long.MAX_VALUE && f.lastModified() > since) }
    }

    /** Один zip-архив с последними отчётами (latest): fanetke_<производитель>_<модель>_<дата_время>.zip. */
    fun zipAll(ctx: Context): File? {
        val files = latest(ctx)
        if (files.isEmpty()) return null
        val dir = ReportFileProvider.dir(ctx)
        dir.listFiles()?.filter { it.name.endsWith(".zip") }?.forEach { it.delete() }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(java.util.Date())
        val name = "fanetke_${DevName.full}_$stamp".replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".zip"
        val zip = File(dir, name)
        java.util.zip.ZipOutputStream(java.io.FileOutputStream(zip)).use { z ->
            for (f in files) {
                z.putNextEntry(java.util.zip.ZipEntry(f.name))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
        return zip
    }

    /** Отправка одного архива с последними отчётами. */
    fun shareZip(a: Activity, subject: String) {
        val zip = zipAll(a) ?: return
        val uri = ReportFileProvider.uriFor(zip)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri("report", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        a.startActivity(Intent.createChooser(i, "Отправить архив отчётов"))
    }

    fun share(a: Activity, files: List<File>, subject: String) {
        val uris = ArrayList(files.map { ReportFileProvider.uriFor(it) })
        if (uris.isEmpty()) return
        val i = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/*"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            val clip = android.content.ClipData.newRawUri("report", uris[0])
            for (k in 1 until uris.size) clip.addItem(android.content.ClipData.Item(uris[k]))
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        a.startActivity(Intent.createChooser(i, "Отправить файлы отчёта"))
    }
}
