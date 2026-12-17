package ru.spbpu.fanet.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock

/**
 * Чтение показаний аккумулятора через BatteryManager.
 *
 * Единицы по документации Android: заряд — мкА·ч, ток — мкА (знак зависит от производителя),
 * энергия — нВт·ч, напряжение — мВ. Неподдерживаемое свойство возвращает Long.MIN_VALUE или 0;
 * такие значения заменяются на null.
 */
class BatteryProbe(private val ctx: Context) {
    private val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager

    class Sample(
        val tMs: Long,               // Время от запуска системы, мс
        val phase: String,
        val chargeUah: Long?,
        val currentNowUa: Long?,
        val currentAvgUa: Long?,
        val energyNwh: Long?,
        val voltageMv: Int?,
        val capacityPct: Long?,
        val interactive: Boolean,      // Экран включён
        val plugged: Boolean?,         // Зарядное устройство (читается раз в секунду)
        val tempDeciC: Int?,           // Температура аккумулятора, 0,1 °C (раз в секунду)
        val c1: Long? = null,          // Счётчики работы (операции; байты и сообщения — для сети)
        val c2: Long? = null,
        val c3: Long? = null,
    )

    private fun prop(id: Int): Long? {
        val v = bm.getLongProperty(id)
        return if (v == Long.MIN_VALUE || v == Long.MAX_VALUE) null else v
    }

    private fun batteryIntent(): Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    fun voltageMv(): Int? = batteryIntent()?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }

    /** Подключено ли зарядное устройство (при зарядке измерения недействительны). */
    fun isPlugged(): Boolean = (batteryIntent()?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    /** WithBattery: раз в секунду читается рассылка о батарее (напряжение, зарядка, температура). */
    fun sample(phase: String, withBattery: Boolean, c1: Long? = null, c2: Long? = null, c3: Long? = null): Sample {
        val bi = if (withBattery) batteryIntent() else null
        return Sample(
        tMs = SystemClock.elapsedRealtime(),
        phase = phase,
        chargeUah = prop(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it > 0 },
        currentNowUa = prop(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)?.takeIf { it != 0L },
        currentAvgUa = prop(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)?.takeIf { it != 0L },
        energyNwh = prop(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)?.takeIf { it > 0 },
        voltageMv = bi?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 },
        capacityPct = prop(BatteryManager.BATTERY_PROPERTY_CAPACITY),
        interactive = pm.isInteractive,
        plugged = bi?.let { it.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 },
        tempDeciC = bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE },
        c1 = c1, c2 = c2, c3 = c3,
        )
    }

    companion object {
        const val CSV_HEADER = "t_ms,phase,charge_uAh,current_now_uA,current_avg_uA,energy_nWh,voltage_mV,capacity_pct,interactive,plugged,temp_dC,c1,c2,c3"
        fun csv(s: Sample) = listOf(s.tMs, s.phase, s.chargeUah, s.currentNowUa, s.currentAvgUa, s.energyNwh, s.voltageMv, s.capacityPct,
            if (s.interactive) 1 else 0, s.plugged?.let { if (it) 1 else 0 }, s.tempDeciC, s.c1, s.c2, s.c3)
            .joinToString(",") { it?.toString() ?: "" }

        fun toMeter(s: Sample) = ru.spbpu.fanet.core.meter.MeterSample(
            s.tMs, s.phase, s.chargeUah, s.currentNowUa, s.voltageMv, s.interactive, s.plugged, s.tempDeciC, s.c1, s.c2, s.c3)
    }
}
