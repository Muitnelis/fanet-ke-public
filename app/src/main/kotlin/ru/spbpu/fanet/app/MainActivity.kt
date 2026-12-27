package ru.spbpu.fanet.app

import android.app.Activity
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Главный экран: только калибровка (процессор, радиомодуль или оба) и стенд — всё через программу ноутбука
 * (IP — вверху экрана). Теоретический расчёт и сравнение делает ноутбук.
 */
class MainActivity : Activity() {
    private lateinit var out: TextView
    private lateinit var calBtn: Button
    private lateinit var cpuBtn: Button
    private lateinit var radioBtn: Button
    private lateinit var pactBtn: Button
    private lateinit var standBtn: Button
    private lateinit var offlineBtn: Button
    private lateinit var stopBtn: Button
    private lateinit var clearBtn: Button
    private lateinit var sendBtn: Button
    private lateinit var scroll: ScrollView
    private lateinit var ipEdit: android.widget.EditText
    private lateinit var linkText: TextView
    private lateinit var idText: TextView
    private lateinit var etaRow: LinearLayout
    private lateinit var etaText: TextView
    @Volatile private var shown = false
    @Volatile private var visible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        col.addView(TextView(this).apply {
            text = "FANET KE — измерение энергопотребления, версия $APP_VERSION"
            textSize = 18f; setTypeface(typeface, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "Перед замером отключите зарядку, закройте другие приложения, выключите автояркость. " +
                "Во время замера не трогайте телефон и не сворачивайте приложение; экран должен оставаться включённым."
            setPadding(0, pad / 2, 0, pad / 2)
        })
        val prefs = getSharedPreferences("fanetke", 0)
        col.addView(TextView(this).apply { text = "IP ноутбука (показан в окне программы на ноутбуке):"; gravity = android.view.Gravity.CENTER_HORIZONTAL })
        ipEdit = android.widget.EditText(this).apply {
            setText(prefs.getString("laptop_ip", "") ?: ""); hint = "например 172.20.10.2"
            inputType = android.text.InputType.TYPE_CLASS_PHONE; setSingleLine()
            textSize = 24f; typeface = Typeface.MONOSPACE; gravity = android.view.Gravity.CENTER
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { prefs.edit().putString("laptop_ip", e.toString().trim()).apply(); linkText.text = "ноутбук: проверка…" }
            })
        }
        col.addView(ipEdit, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        // Метка — если на стенде два телефона одной модели (иначе ноутбук принимает их за один)
        DevName.load(this)
        col.addView(TextView(this).apply { text = "Метка телефона — только если на стенде два телефона одной модели (A, B, 1, 2…; обычно пусто):"; gravity = android.view.Gravity.CENTER_HORIZONTAL })
        col.addView(android.widget.EditText(this).apply {
            setText(DevName.label); hint = "пусто"; setSingleLine(); gravity = android.view.Gravity.CENTER
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { prefs.edit().putString("dev_label", DevName.clean(e.toString())).apply(); DevName.load(this@MainActivity) }
            })
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        linkText = TextView(this).apply { text = "ноутбук: проверка…"; setPadding(0, 0, 0, pad / 2); gravity = android.view.Gravity.CENTER_HORIZONTAL }
        col.addView(linkText)
        // Номер, выданный ноутбуком при подключении (тот же — в окне программы)
        idText = TextView(this).apply { textSize = 40f; setTypeface(typeface, Typeface.BOLD); gravity = android.view.Gravity.CENTER; visibility = android.view.View.GONE }
        col.addView(idText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        // Крутящийся значок и примерное оставшееся время (калибровка, стенд)
        etaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setGravity(android.view.Gravity.CENTER); visibility = android.view.View.GONE }
        etaRow.addView(android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleSmall))
        etaText = TextView(this).apply { textSize = 18f; setPadding(pad / 2, 0, 0, 0) }
        etaRow.addView(etaText)
        col.addView(etaRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        calBtn = Button(this).apply { text = "Калибровка: процессор и радиомодуль"; setOnClickListener { startWithLaptop("fast") } }
        cpuBtn = Button(this).apply { text = "Калибровка: процессор"; setOnClickListener { startWithLaptop("cpu") } }
        radioBtn = Button(this).apply { text = "Калибровка: радиомодуль"; setOnClickListener { startWithLaptop("radio") } }
        pactBtn = Button(this).apply { text = "Калибровка: P_акт (≈ 15 мин)"; setOnClickListener { startWithLaptop("pact") } }
        standBtn = Button(this).apply { text = "Стенд"; setOnClickListener { startWithLaptop("stand") } }
        // Вычисления без радио — одно n за прогон (вводится здесь); отчёты потом уходят на ноутбук
        offlineBtn = Button(this).apply { text = "Вычисления без радио"; setOnClickListener { askOfflineN() } }
        stopBtn = Button(this).apply { text = "Остановить"; isEnabled = false; setOnClickListener { CalState.cancel = true; isEnabled = false } }
        // Отправка сохранённых отчётов отдельно — после прогонов без радио с выключенным Wi-Fi
        sendBtn = Button(this).apply { text = "Отправить отчёты на ноутбук"; setOnClickListener { sendReports() } }
        clearBtn = Button(this).apply { text = "Удалить отчёты на телефоне"; setOnClickListener { confirmClear() } }
        // Малые операции мерятся один раз на телефон; галочка — измерить заново при следующей калибровке процессора
        val opsPrefs = getSharedPreferences("fanetke", 0)
        val opsBox = android.widget.CheckBox(this).apply {
            text = "Измерить операции заново (SHA, AES и др., ≈ 2 мин)" + (opsPrefs.getString("ops_date", null)?.let { "; сохранены $it" } ?: "; ещё не измерены")
            isChecked = opsPrefs.getBoolean("ops_force", false)
            setOnCheckedChangeListener { _, c -> opsPrefs.edit().putBoolean("ops_force", c).apply() }
        }
        col.addView(opsBox)
        for (b in listOf(calBtn, cpuBtn, radioBtn, pactBtn, standBtn, offlineBtn, stopBtn, sendBtn, clearBtn)) col.addView(b)
        out = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 12f; setTextIsSelectable(true) }
        col.addView(out)
        scroll = ScrollView(this).apply { addView(col) }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        visible = true
        Thread {
            // Проверка связи с программой ноутбука раз в 5 с, пока экран открыт и замер не идёт (кадр Q «P» — ответ: версия)
            while (visible) {
                val ip = getSharedPreferences("fanetke", 0).getString("laptop_ip", "")?.trim() ?: ""
                val st = if (CalState.running) null else if (ip.isEmpty()) "ноутбук: введите IP" else try {
                    java.net.Socket().use { sk ->
                        sk.connect(java.net.InetSocketAddress(ip, ru.spbpu.fanet.core.netcal.NetCal.PORT), 1500); sk.soTimeout = 2000
                        val o = java.io.DataOutputStream(sk.getOutputStream()); ru.spbpu.fanet.core.netcal.NetCal.writeFrame(o, 'Q', "P".toByteArray()); o.flush()
                        val i = java.io.DataInputStream(sk.getInputStream()); val t = i.readUnsignedByte().toChar(); val len = i.readInt()
                        val b = ByteArray(minOf(maxOf(len, 0), 256)); i.readFully(b)
                        if (t == 'K') "ноутбук: на связи (${String(b, Charsets.UTF_8)})" else "ноутбук: отвечает старая программа — обновите fanet-peer.jar"
                    }
                } catch (e: Exception) { "ноутбук: нет связи — запустите программу на ноутбуке и проверьте IP" }
                if (st != null) runOnUiThread { linkText.text = st }
                for (k in 0 until 10) { if (!visible) break; runOnUiThread { showEta() }; SystemClock.sleep(500) }
            }
        }.apply { isDaemon = true; start() }
        if (shown || CalState.running) {
            shown = true
            out.text = CalState.log.lines().filter { onScreen(it) }.joinToString("\n") { it.trim() } + "\n"
            scroll.post { scroll.scrollTo(0, out.bottom) }
            CalState.listener = { s -> log(s); runOnUiThread { refreshButtons() } }
        }
        refreshButtons()
    }

    override fun onPause() {
        super.onPause()
        visible = false
        CalState.listener = null
    }

    /** Оставшееся время по оценке замера; пока замера нет — строка скрыта. */
    private fun showEta() {
        val end = CalState.etaEnd
        if (!CalState.running || end == null) { etaRow.visibility = android.view.View.GONE; return }
        val left = maxOf(0L, (end - SystemClock.elapsedRealtime()) / 1000)
        etaText.text = "осталось ≈ %d:%02d".format(left / 60, left % 60)
        etaRow.visibility = android.view.View.VISIBLE
    }

    private fun refreshButtons() {
        val busy = CalState.running
        val id = CalState.peerId?.takeIf { busy }
        idText.visibility = if (id == null) android.view.View.GONE else android.view.View.VISIBLE
        idText.text = "№ $id"
        for (b in listOf(calBtn, cpuBtn, radioBtn, pactBtn, standBtn, offlineBtn)) b.isEnabled = !busy
        clearBtn.isEnabled = !busy && Reports.all(this).isNotEmpty()
        sendBtn.isEnabled = !busy && Reports.all(this).isNotEmpty()
        stopBtn.isEnabled = CalState.running && !CalState.cancel
    }

    /** Всё — через программу ноутбука: нужен IP; перед замером — список условий с подсказками. */
    /** Число участников группы n для прогона «без радио». */
    private fun askOfflineN() {
        if (CalState.running) return
        val prefs = getSharedPreferences("fanetke", 0)
        val edit = android.widget.EditText(this).apply {
            setText(prefs.getString("offline_ns", null) ?: prefs.getInt("offline_n", 2).toString()) }
        android.app.AlertDialog.Builder(this)
            .setTitle("Вычисления без радио")
            .setMessage("Число участников группы n (1–64) или несколько через запятую — прогоны подряд (например 1, 2, 4, 8, 16, 24, 32). " +
                "Каждый прогон: пять протоколов, роли Z и Y₁, ≈ 12–20 мин, затем сравнение с расчётом. Wi-Fi можно выключить: отчёты " +
                "сохранятся на телефоне, потом — «Отправить отчёты на ноутбук». IP ноутбука не нужен.")
            .setView(edit)
            .setPositiveButton("Далее") { _, _ ->
                val ns = edit.text.toString().replace(';', ',').replace(' ', ',').split(",").filter { it.isNotBlank() }.map { it.trim().toIntOrNull() }  // Split с одним разделителем — без invokedynamic (с несколькими stdlib падает на Android)
                if (ns.isEmpty() || ns.any { it == null || it !in 1..64 }) log("n — целые от 1 до 64 через запятую.")
                else { val list = ns.filterNotNull().joinToString(",")
                    prefs.edit().putString("offline_ns", list).putInt("offline_n", ns.first()!!).apply(); startOffline("offline:$list") } }
            .setNegativeButton("Отмена", null).show()
    }

    /** Прогон без радио — без IP ноутбука (Wi-Fi можно выключить); условия замера — как обычно. */
    private fun startOffline(kind: String) {
        if (CalState.running) return
        val items = Conditions.check(this, false, wifiIp())
        val bad = items.count { it.ok == false }
        android.app.AlertDialog.Builder(this)
            .setTitle(if (bad == 0) "Условия замера в порядке" else "Условия замера: отклонений — $bad")
            .setMessage(Conditions.format(items, true) + "\nДля вычислений без радио лучше: режим полёта (Wi-Fi выключен), Bluetooth выключен, экран погашен после старта.")
            .setPositiveButton("Начать") { _, _ -> startTask(kind) }
            .setNegativeButton("Отмена", null).show()
    }

    /** Отправка всех сохранённых отчётов на ноутбук (нужны Wi-Fi и IP ноутбука). */
    private fun sendReports() {
        if (CalState.running) return
        val ip = ipEdit.text.toString().trim()
        if (!Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(ip)) {
            log("Введите IP ноутбука вверху экрана (его показывает программа на ноутбуке)."); ipEdit.requestFocus(); return }
        startTask("send")
    }

    private fun startWithLaptop(kind: String) {
        if (CalState.running) return
        val ip = ipEdit.text.toString().trim()
        if (!Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(ip)) {
            log("Введите IP ноутбука вверху экрана (его показывает программа на ноутбуке)."); ipEdit.requestFocus(); return }
        val items = Conditions.check(this, true, wifiIp())
        val bad = items.count { it.ok == false }
        android.app.AlertDialog.Builder(this)
            .setTitle(if (bad == 0) "Условия замера в порядке" else "Условия замера: отклонений — $bad")
            .setMessage(Conditions.format(items, true) +
                "\nЛучше всего перед замером: перезагрузка, 5–10 мин ожидания, режим полёта + Wi-Fi, Bluetooth выключен, автосинхронизация выключена.")
            .setPositiveButton("Начать") { _, _ -> startTask(kind) }
            .setNegativeButton("Отмена", null).show()
    }

    private fun wifiIp(): String? = try {
        java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())
            .filter { it.isUp && !it.isLoopback }
            .flatMap { java.util.Collections.list(it.inetAddresses) }
            .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (e: Exception) { null }

    private fun startTask(kind: String) {
        if (CalState.running) return
        shown = true; out.text = ""
        CalState.listener = { s -> log(s); runOnUiThread { refreshButtons() } }
        CalibrationService.start(this, kind)
        for (b in listOf(calBtn, cpuBtn, radioBtn, pactBtn, standBtn, offlineBtn, sendBtn, clearBtn)) b.isEnabled = false
        stopBtn.isEnabled = true
    }

    /** Новая строка журнала; экран прокручивается к ней сам — во время замера экран не трогают. */
    private fun log(s: String) = runOnUiThread {
        if (s.isEmpty()) return@runOnUiThread
        for (l in s.lines()) if (onScreen(l)) out.append(l.trim() + "\n")
        scroll.post { scroll.scrollTo(0, out.bottom) }
    }

    private fun confirmClear() {
        android.app.AlertDialog.Builder(this)
            .setMessage("Удалить все сохранённые отчёты на этом телефоне? Они уже отправлены на ноутбук (папка reports).")
            .setPositiveButton("Удалить") { _, _ -> Reports.clear(this); CalState.files = emptyList(); refreshButtons() }
            .setNegativeButton("Отмена", null).show()
    }

    /**
     * на экране телефона — только ход работы (подключение, номер, этапы, итоги, ошибки); подробности замера
     * видны в окне программы ноутбука и в отчётах.
     */
    private fun onScreen(l: String): Boolean {
        val t = l.trim()
        if (t.isEmpty()) return false
        return SCREEN.any { t.startsWith(it) } || t.contains("ОСТАНОВЛЕН") || t.contains("ВНИМАНИЕ") || t.startsWith("Ошибка") ||
            Regex("""^(Процессор|Радиомодуль): (годная|неточная|НЕ |точность|калибровка)""").containsMatchIn(t) ||
            Regex(""": E [\d  ]+ мкДж""").containsMatchIn(t)
    }

    companion object {
        private val SCREEN = listOf("Подключение к ноутбуку", "Ноутбук ", "Программа ноутбука", "Номер телефона", "Не задан IP",
            "Телефон не подключён", "Стенд", "Телефон готов", "Часть ", "Замер ", "Готово", "Архив", "Остановлено", "Неизвестная роль", "Пауза ведущего")
        const val APP_VERSION = ru.spbpu.fanet.core.Version.NAME
    }
}
