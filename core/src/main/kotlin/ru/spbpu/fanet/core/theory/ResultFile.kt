package ru.spbpu.fanet.core.theory

import ru.spbpu.fanet.core.proto.ProtocolKind
import java.util.Locale

/**
 * Файл результата — один формат для теоретического расчёта (theory_*) и эксперимента (exp_*):
 * энергия одного выполнения протокола у измеряемого узла в умножениях поля (E / e_M) для каждой настройки
 * (протокол, узел, n, режим). Сравнение (compare_*) сопоставляет два таких файла построчно и по отношениям.
 *
 * Режимы: «без радио» — только вычисления; «непрерывный» — выполнение за выполнением, радиомодуль не засыпает;
 * «разовый» — одно выполнение после сна радиомодуля (плюс хвост сеанса).
 *
 * Структура: строки «ключ = значение» (описание), затем таблица между [строки] и [конец строк] (через «;»,
 * числа с точкой), затем текст для чтения.
 */
class ResultFile(val meta: Map<String, String>, val rows: List<Row>, val text: String = "") {
    /**
     * Строка: v, b, msgs — вычисления (в умножениях), биты, сообщения узла за выполнение; t — длительность, с;
     * e — энергия в умножениях; rse — относительная стандартная ошибка (эксперимент);
     * alt — вариант: в теории — с измеренным κ_Mp (P-256), в эксперименте — модель по подсчёту операций кода;
     * eJ — энергия, Дж (справочно).
     * Длительность по частям, с: tOwn — свои вычисления, tWait — ожидание сообщений партнёров, tNet — его часть,
     * приходящаяся на сеть (в теории — задержки сети, в эксперименте — ожидание минус ответы ноутбука); tAlt — длительность
     * в уточнённой теории.
     */
    class Row(val kind: ProtocolKind, val node: String, val n: Int, val regime: String,
              val v: Double, val b: Double, val msgs: Double, val t: Double,
              val e: Double, val rse: Double?, val alt: Double?, val eJ: Double?,
              val tOwn: Double? = null, val tWait: Double? = null, val tNet: Double? = null, val tAlt: Double? = null) {
        val key get() = Key(kind, node, n, regime)
    }
    data class Key(val kind: ProtocolKind, val node: String, val n: Int, val regime: String)

    val type get() = meta["type"] ?: ""

    fun write(): String = buildString {
        appendLine(if (type == "theory") "# FANET KE — теоретический расчёт (формулы отчёта и параметры телефона)"
            else "# FANET KE — результат эксперимента (прогон протоколов на телефоне)")
        for ((k, v) in meta) appendLine("$k = $v")
        appendLine("[строки]")
        appendLine("протокол;узел;n;режим;V;b;N_с;T_с;E_в_умножениях;погрешность;E_вариант;E_Дж;T_своё_с;T_ожидание_с;T_сеть_с;T_вариант_с")
        fun f(x: Double?) = x?.let { String.format(Locale.US, "%.6g", it) } ?: ""
        for (r in rows) appendLine(listOf(r.kind.name, r.node, r.n.toString(), r.regime, f(r.v), f(r.b), f(r.msgs), f(r.t),
            f(r.e), f(r.rse), f(r.alt), f(r.eJ), f(r.tOwn), f(r.tWait), f(r.tNet), f(r.tAlt)).joinToString(";"))
        appendLine("[конец строк]")
        append(text)
    }

    companion object {
        const val NO_RADIO = "без радио"
        const val CONTINUOUS = "непрерывный"
        const val SINGLE = "разовый"

        val names = mapOf(ProtocolKind.GROUP to "групповой", ProtocolKind.PAIRWISE to "парный", ProtocolKind.PAIRWISE_INV to "парный с обращением",
            ProtocolKind.DH25519 to "DH (Curve25519)", ProtocolKind.DHP256 to "DH (P-256)")

        fun read(text: String): ResultFile {
            val meta = LinkedHashMap<String, String>(); val rows = ArrayList<Row>()
            var inRows = false; var header = true
            for (l in text.lines()) {
                val t = l.trim()
                when {
                    t == "[строки]" -> { inRows = true; header = true }
                    t == "[конец строк]" -> inRows = false
                    inRows -> {
                        if (header) { header = false; continue }
                        if (t.isEmpty()) continue
                        val p = t.split(";")
                        fun d(i: Int) = p.getOrNull(i)?.takeIf { it.isNotEmpty() }?.toDouble()
                        rows.add(Row(ProtocolKind.valueOf(p[0]), p[1], p[2].toInt(), p[3], d(4)!!, d(5)!!, d(6)!!, d(7) ?: 0.0,
                            d(8)!!, d(9), d(10), d(11), d(12), d(13), d(14), d(15)))
                    }
                    rows.isEmpty() && !t.startsWith("#") && t.contains(" = ") -> meta[t.substringBefore(" = ").trim()] = t.substringAfter(" = ").trim()
                }
            }
            return ResultFile(meta, rows, "")
        }
    }
}
