package ru.spbpu.fanet.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

/**
 * Минимальный поставщик файлов отчётов (замена FileProvider без зависимости от AndroidX).
 * Отдаёт на чтение только файлы из каталога files/reports приложения (cache/reports: кэш Android может
 * очистить сам при нехватке места, его стирает «Очистить кэш»; при первом обращении файлы переносятся).
 * Адрес: content://ru.spbpu.fanet.app.reports/<имя файла>.
 */
class ReportFileProvider : ContentProvider() {
    companion object {
        const val AUTHORITY = "ru.spbpu.fanet.app.reports"
        @Volatile private var migrated = false
        fun dir(ctx: android.content.Context): File {
            val d = File(ctx.filesDir, "reports").apply { mkdirs() }
            if (!migrated) synchronized(this) {
                if (!migrated) {
                    // Отчёты прежних версий из кэша — в постоянную папку (переименование, при неудаче — копия)
                    File(ctx.cacheDir, "reports").listFiles()?.forEach { f ->
                        val to = File(d, f.name)
                        if (f.isFile && !to.exists() && !f.renameTo(to)) try { f.copyTo(to); f.delete() } catch (_: Exception) {}
                    }
                    migrated = true
                }
            }
            return d
        }
        fun uriFor(f: File): Uri = Uri.parse("content://$AUTHORITY/${Uri.encode(f.name)}")
    }

    private fun fileFor(uri: Uri): File {
        val name = uri.lastPathSegment ?: throw IllegalArgumentException("no file name")
        require(!name.contains('/') && !name.startsWith(".")) { "bad file name" }
        return File(dir(context!!), name)
    }

    override fun onCreate() = true

    override fun getType(uri: Uri): String = (uri.lastPathSegment ?: "").let {
        when { it.endsWith(".zip") -> "application/zip"; it.endsWith(".csv") -> "text/csv"; else -> "text/plain" } }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        require(mode == "r") { "read only" }
        return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = fileFor(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val row = cols.map { c ->
            when (c) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }.toTypedArray<Any?>()
        return MatrixCursor(cols, 1).apply { addRow(row) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
