package ru.spbpu.fanet.core.theory

import ru.spbpu.fanet.core.meter.Kappa
import ru.spbpu.fanet.core.meter.ProtoMeasurement
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.theory.ResultFile.Companion.CONTINUOUS
import ru.spbpu.fanet.core.theory.ResultFile.Companion.NO_RADIO
import ru.spbpu.fanet.core.theory.ResultFile.Companion.SINGLE
import ru.spbpu.fanet.core.theory.ResultFile.Companion.names
import java.util.Locale

/**
 * Файл результата эксперимента — того же формата, что теоретический расчёт: по каждой настройке прогона
 * энергия одного выполнения в умножениях поля E / e_M (e_M — та же калибровка, что в файле параметров), числа
 * операций, бит и сообщений, подсчитанные при прогоне, и длительность выполнения по замеру.
 * Вариант (alt) — «модель по коду»: формулы теории с числами операций реализации вместо формул отчёта.
 * вариант — уточнённая модель (13) с числами операций, бит и сообщений, подсчитанными в коде при прогоне:
 * V по κ, измеренным на телефоне, + ν₀ + ν·N_с (+ ρb + σN_с с радио). Длительность по частям (свои вычисления,
 * ожидание) — по замеру, справочно.
 */
object Experiment {
    class Item(val kind: ProtocolKind, val node: String, val n: Int, val periodMs: Long, val radio: Boolean, val m: ProtoMeasurement)

    fun regime(periodMs: Long, radio: Boolean) = if (!radio) NO_RADIO else if (periodMs > 0) SINGLE else CONTINUOUS

    fun file(items: List<Item>, p: Params?, eM: Double, meta: Map<String, String>): ResultFile {
        val rows = ArrayList<ResultFile.Row>()
        val k = Kappa.of(p?.r ?: 2.5)
        for (it in items) {
            val mean = it.m.mean ?: continue
            val pr = it.m.perRun ?: continue
            val regime = regime(it.periodMs, it.radio)
            val b = (pr["bitsSent"] ?: 0.0) + (pr["bitsRecv"] ?: 0.0)
            val msgs = (pr["msgSent"] ?: 0.0) + (pr["msgRecv"] ?: 0.0)
            val v = Theory.v(pr, k)
            val t = it.m.runSec ?: it.m.runRate?.let { 1 / it } ?: 0.0
            // Уточнённая модель (13) по числам кода: κ по энергии + расходы программы; без калибровки операций — κ по (22)
            val ke = p?.kappaEnergy() ?: emptyMap()
            val alt = p?.let { pp ->
                val vr = if (ke.isNotEmpty()) Theory.v(pr, k + ke) + (pp.d("nu0") ?: 0.0) + (pp.d("nu") ?: 0.0) * msgs else Theory.v(pr, k)
                if (!it.radio) vr else vr + pp.rho * b + pp.sigma * msgs }
            // Длительность по частям: свои вычисления, ожидание и его часть на сеть (ожидание минус ответы ноутбука)
            val w = if (it.radio) it.m.waitSec else 0.0
            val own = if (it.radio) it.m.ownSec else t
            val net = if (!it.radio) 0.0 else w?.let { ww -> it.m.peerPartSec?.let { ww - it } }
            rows.add(ResultFile.Row(it.kind, it.node, it.n, regime, v, b, msgs, t, mean / eM, it.m.rse, alt, mean, own, w, net))
        }
        val m = LinkedHashMap<String, String>(); m["type"] = "experiment"; m.putAll(meta)
        val all = rows + Theory.sigma(rows)          // Весь протокол — где замерены обе роли
        return ResultFile(m, all, text(all))
    }

    private fun f(x: Double) = String.format(Locale("ru"), "%.3g", x)
    private fun big(x: Double) = if (x >= 1e4) String.format(Locale("ru"), "%.0f тыс.", x / 1e3) else String.format(Locale("ru"), "%.0f", x)

    fun text(rows: List<ResultFile.Row>): String = buildString {
        appendLine()
        appendLine("РЕЗУЛЬТАТ ЭКСПЕРИМЕНТА — энергия одного выполнения у измеряемого узла, умножений поля (E / e_M)")
        appendLine("   протокол           узел  n  режим           E / e_M        мДж    по коду")
        for (r in rows) appendLine("   %-18s %-4s %2d  %-14s %8s ± %2.0f %%  %7s  %8s".format(names[r.kind], r.node, r.n, r.regime,
            big(r.e), 100 * (r.rse ?: 0.0), r.eJ?.let { f(it * 1e3) } ?: "—", r.alt?.let { big(it) } ?: "—"))
    }
}
