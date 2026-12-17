package ru.spbpu.fanet.app

import android.content.Context
import android.os.Build

/**
 * имя телефона для ноутбука и отчётов — «производитель модель» и метка, если задана (pref "dev_label").
 * Ноутбук различает телефоны по имени: два телефона одной модели без метки вытесняют друг друга.
 * Без метки имя прежнее — net_level, phone_params и имена отчётов остальных телефонов не меняются.
 */
object DevName {
    @Volatile var label = ""
    fun load(ctx: Context) { label = clean(ctx.getSharedPreferences("fanetke", 0).getString("dev_label", "") ?: "") }
    fun clean(s: String) = s.trim().replace(Regex("[^A-Za-z0-9]"), "").take(8)
    val full: String get() = "${Build.MANUFACTURER} ${Build.MODEL}" + if (label.isNotEmpty()) " $label" else ""
}
