package ru.spbpu.fanet.app

import android.content.Context
import android.os.Build
import ru.spbpu.fanet.core.meter.CalibFromReports
import ru.spbpu.fanet.core.theory.Compare
import ru.spbpu.fanet.core.theory.Params
import ru.spbpu.fanet.core.theory.ResultFile
import ru.spbpu.fanet.core.theory.Theory
import java.io.File

/**
 * Режимы на телефоне: калибровка → файл параметров (params_*) → теоретический расчёт (theory_*);
 * прогон протоколов → файл эксперимента (exp_*, пишет ProtoSession) → сравнение (compare_*).
 * То же умеет программа для ноутбука (fanet-peer params / theory / compare).
 */
object TheoryFiles {
    private fun now() = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
    private fun latest(ctx: Context, prefix: String): File? = Reports.all(ctx).filter { it.name.startsWith(prefix) && it.name.endsWith(".txt") }.maxByOrNull { it.lastModified() }

    /** Параметры по всем годным калибровкам телефона; null — калибровок не хватает (причина — в журнал). */
    fun params(ctx: Context, say: (String) -> Unit): File? {
        // Калибровки процессора и сети; отчёты прогона протоколов — для времени обмена после паузы
        val files = Reports.all(ctx).filter { (it.name.startsWith("cpu_") || it.name.startsWith("net_") || it.name.startsWith("proto_") || it.name.startsWith("radio_")) &&
            (ru.spbpu.fanet.core.meter.ReportName.isText(it.name) || (it.name.startsWith("radio_") || it.name.startsWith("cpu_")) && it.name.endsWith(".csv")) }
            .associate { it.name to it.readText() }
        // Отчёты радиомодуля прежних версий — пересчёт текущей моделью по показаниям
        val cal = ru.spbpu.fanet.core.meter.RadioRecalc.refresh(files).filterKeys { ru.spbpu.fanet.core.meter.ReportName.isText(it) }.toList()
        val c = CalibFromReports.from(cal).calib
        if (c == null) { say("Файл параметров не создан: нет годной калибровки процессора."); return null }
        val used = cal.filter { it.second.contains("ИТОГ: калибровка годная") }.map { ru.spbpu.fanet.core.meter.ReportName.stem(it.first) }.sorted()
        return try {
            val p = Params.from(c, "${DevName.full}", now(), used)
            val f = Reports.save(ctx, "params", p.write(), emptyMap()).first()
            say("Файл параметров для теории: ${f.name} (калибровок: ${used.size})")
            f
        } catch (e: IllegalArgumentException) { say("Файл параметров не создан: ${e.message}"); null }
    }

    /**
     * Теоретический расчёт. файл параметров каждый раз создаётся заново по всем отчётам: в него входит и время
     * обмена после паузы из прогонов протоколов (их может не быть при калибровке).
     */
    fun theory(ctx: Context, say: (String) -> Unit) {
        val pf = params(ctx, say) ?: latest(ctx, "params_") ?: return
        val p = Params.read(pf.readText())
        if (p.kappaEnergy().isEmpty()) say("В файле параметров нет калибровки операций (версии до 0.9) — уточнённая теория только с κ_Mp.")
        if (Theory.hasRadio(p)) say("Модель радиомодуля: расчёт пауз между сообщениями (узлы выполняют протокол в памяти; до минуты)…")
        val rf = Theory.file(p, now()) { say("  " + it) }
        val f = Reports.save(ctx, "theory", rf.write(), emptyMap()).first()
        for (l in rf.text.lines()) say(l)
        say("\nТеоретический расчёт: ${f.name} (по ${pf.name})")
        CalState.files = listOf(f)
    }

    /** Сравнение последнего теоретического расчёта с последним экспериментом. */
    /** Сравнение: теория — последняя (если её нет или она старше калибровки — считается заново); эксперимент —
     *  последний прогон без радио и последний с радио вместе. */
    fun compare(ctx: Context, say: (String) -> Unit) {
        val exps = Reports.all(ctx).filter { it.name.startsWith("exp_") && it.name.endsWith(".txt") }.sortedBy { it.lastModified() }
            .map { it to ResultFile.read(it.readText()) }
        if (exps.isEmpty()) { say("Нет файла эксперимента (exp_*): сначала «3. Эксперимент»."); return }
        val noRadio = exps.lastOrNull { (_, r) -> r.rows.any { it.regime == ResultFile.NO_RADIO } }
        val radio = exps.lastOrNull { (_, r) -> r.rows.any { it.regime != ResultFile.NO_RADIO } }
        val use = listOfNotNull(noRadio, radio).distinctBy { it.first.name }.sortedBy { it.first.lastModified() }
        var tf = latest(ctx, "theory_")
        val cal = Reports.all(ctx).filter { it.name.startsWith("cpu_") || it.name.startsWith("net_") || it.name.startsWith("radio_") }.maxOfOrNull { it.lastModified() } ?: 0L
        if (tf == null || tf.lastModified() < cal || !tf.readText().contains("приведённая форма (13)")) {
            say("Теоретический расчёт отсутствует или старой версии — считаю заново."); theory(ctx, say); tf = latest(ctx, "theory_") }
        if (tf == null) return
        say("Эксперимент: " + use.joinToString(", ") { it.first.name })
        val thf = ResultFile.read(tf.readText()); val exf = Compare.merge(use.map { it.second })
        val text = Compare.run(thf, exf, now())
        val md = ru.spbpu.fanet.core.theory.CompareMd.doc("Сравнение теории и эксперимента — ${DevName.full}, ${now()}", thf, exf, text)
        val f = Reports.save(ctx, "compare", text, emptyMap(), md).first()
        for (l in text.lines()) say(l)
        say("\nСравнение: ${f.name} (теория ${tf.name}, эксперимент ${use.joinToString(", ") { it.first.name }})")
        CalState.files = listOf(f)
    }
}
