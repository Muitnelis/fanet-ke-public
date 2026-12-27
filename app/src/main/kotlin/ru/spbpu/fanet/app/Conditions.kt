package ru.spbpu.fanet.app

import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings

/**
 * Проверка условий замера: то, что Android позволяет прочитать без особых разрешений.
 * Рекомендации — по опыту калибровок (docs/phones): главный источник шума простоя — фоновая
 * активность системы и приложений, в первую очередь мобильная связь и синхронизация.
 */
object Conditions {
    /** Ok: true — в рекомендуемом положении, false — нет, null — проверить нельзя (только подсказка). */
    class Item(val name: String, val ok: Boolean?, val value: String, val hint: String)

    fun check(ctx: Context, needWifi: Boolean, wifiIp: String?): List<Item> {
        val cr = ctx.contentResolver
        val out = ArrayList<Item>()
        fun g(name: String) = try { Settings.Global.getInt(cr, name) } catch (e: Exception) { -1 }

        val airplane = g(Settings.Global.AIRPLANE_MODE_ON) == 1
        out.add(Item("Режим полёта", airplane, if (airplane) "включён" else "выключен",
            if (needWifi) "включите режим полёта, затем включите только Wi-Fi" else "включите режим полёта (мобильная связь — главный источник фоновых всплесков)"))
        if (needWifi) out.add(Item("Wi-Fi", wifiIp != null, wifiIp ?: "нет подключения", "подключитесь к той же сети Wi-Fi, что и ноутбук"))
        // Диапазон Wi-Fi — все калибровки и стенды на 2,4 ГГц
        if (needWifi && wifiIp != null) wifiBand(ctx)?.let { out.add(it) }

        // Bluetooth: при включённом Bluetooth общий радиомодуль Wi-Fi/Bluetooth активнее и в простое, и часть
        // затрат на обмен уходит в простой: цена сообщения получается заниженной. Режим полёта Bluetooth обычно выключает.
        val bt = g("bluetooth_on")
        out.add(Item("Bluetooth", if (bt < 0) null else bt == 0, when (bt) { 0 -> "выключен"; 1 -> "включён"; else -> "не удалось узнать" },
            "выключите Bluetooth: иначе радиомодуль Wi-Fi работает в другом режиме, и e_бит, e_с получаются заниженными"))

        val sync = try { ContentResolver.getMasterSyncAutomatically() } catch (e: Exception) { null }
        out.add(Item("Автосинхронизация", sync?.let { !it }, when (sync) { true -> "включена"; false -> "выключена"; else -> "не удалось узнать" },
            "Настройки → Аккаунты → снять «Автосинхронизация данных»"))

        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val saver = pm.isPowerSaveMode
        out.add(Item("Энергосбережение", !saver, if (saver) "включено" else "выключено",
            "выключите: оно снижает частоту процессора, и энергия операций будет другой"))

        val autoBr = try { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE) == 1 } catch (e: Exception) { null }
        val br = try { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) } catch (e: Exception) { -1 }
        out.add(Item("Автояркость", autoBr?.let { !it }, (if (autoBr == true) "включена" else "выключена") + (if (br >= 0) ", яркость $br из 255" else ""),
            "выключите автояркость; яркость — низкая, но читаемая, одинаковая для всех замеров"))

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val filter = try { nm.currentInterruptionFilter } catch (e: Exception) { 0 }
        val dnd = filter > 1          // 1 — INTERRUPTION_FILTER_ALL (уведомления разрешены)
        out.add(Item("Не беспокоить", if (filter == 0) null else dnd, if (dnd) "включено" else "выключено",
            "включите «Не беспокоить», чтобы уведомления не будили систему"))

        val loc = try { Settings.Secure.getInt(cr, Settings.Secure.LOCATION_MODE) } catch (e: Exception) { -1 }
        out.add(Item("Геолокация", if (loc < 0) null else loc == 0, if (loc == 0) "выключена" else if (loc > 0) "включена" else "не удалось узнать",
            "выключите геолокацию"))

        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        out.add(Item("Заряд", level in 40..95, "$level %", "лучше 40–95 %: при низком заряде меняется напряжение и работа контроллера питания"))

        val probe = BatteryProbe(ctx)
        val plugged = probe.isPlugged()
        out.add(Item("Зарядное устройство", !plugged, if (plugged) "подключено" else "отключено", "отключите зарядку и USB-кабель"))

        val bi = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val temp = bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }
        if (temp != null) out.add(Item("Температура аккумулятора", temp <= 350, "%.1f °C".format(temp / 10.0),
            "дайте телефону остыть 5–10 минут (после прошлого замера или зарядки)"))

        val upMin = SystemClock.elapsedRealtime() / 60000
        out.add(Item("После перезагрузки", upMin in 5..240, if (upMin < 120) "$upMin мин" else "%.1f ч".format(upMin / 60.0),
            if (upMin < 5) "подождите 5–10 минут: после включения система выполняет свои задачи"
            else "перезагрузите телефон и подождите 5–10 минут — это убирает накопившиеся фоновые процессы"))

        return out
    }

    /** Диапазон, канал, скорость соединения и уровень сигнала текущей сети Wi-Fi; null — узнать нельзя. */
    fun wifiBand(ctx: Context): Item? = try {
        @Suppress("DEPRECATION")
        val wi = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).connectionInfo
        val f = wi.frequency
        if (f <= 0) null else {
            val band = when { f in 2400..2500 -> "2,4 ГГц"; f in 4900..5900 -> "5 ГГц"; f >= 5925 -> "6 ГГц"; else -> "$f МГц" }
            val ch = when { f == 2484 -> 14; f in 2400..2500 -> (f - 2407) / 5; f in 4900..5900 -> (f - 5000) / 5; f >= 5925 -> (f - 5950) / 5; else -> 0 }
            Item("Диапазон Wi-Fi", f in 2400..2500, "$band, канал $ch ($f МГц), ${wi.linkSpeed} Мбит/с, сигнал ${wi.rssi} дБм",
                "подключите телефон к сети 2,4 ГГц (на iPhone — «Максимальная совместимость»): калибровки и стенды — на 2,4 ГГц")
        }
    } catch (_: Throwable) { null }

    fun format(items: List<Item>, withHints: Boolean): String = buildString {
        for (i in items) {
            val mark = when (i.ok) { true -> "✓"; false -> "✗"; null -> "•" }
            append("$mark ${i.name}: ${i.value}")
            if (withHints && i.ok != true) append("\n     ${i.hint}")
            append('\n')
        }
    }
}

/** Условия замера: на экран — одна строка (в порядке или только отклонения), в отчёт — все проверки. */
internal fun conditions(items: List<Conditions.Item>, line: (String) -> Unit, detail: (String) -> Unit) {
    val bad = items.filter { it.ok == false }
    line(if (bad.isEmpty()) "Условия замера: в порядке" else "Условия замера, отклонения: " + bad.joinToString("; ") { "${it.name} — ${it.value}" })
    detail("Условия замера:")
    for (l in Conditions.format(items, false).trimEnd().lines()) detail("  $l")
}

