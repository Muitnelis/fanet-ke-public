package ru.spbpu.fanet.laptop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import ru.spbpu.fanet.core.netcal.Hub
import java.net.InetSocketAddress
import java.net.URLDecoder

/**
 * Окно программы ноутбука: страница на 127.0.0.1:47001, которую Edge открывает отдельным окном без адресной
 * строки (--app). Страница раз в секунду берёт состояние (/api/state) и журнал выбранного телефона (/api/log) и
 * запускает стенд (/api/stand). Программа одна: повторный запуск только открывает окно уже работающей. Если окно
 * закрыто больше 90 с и телефоны не работают и не ждут стенда — программа завершается.
 *
 * Только для программы ноутбука (com.sun.net.httpserver): в приложение для телефона не входит (каталог core/src/laptop).
 */
object WebUi {
    const val PORT = 47001
    private val url = "http://127.0.0.1:$PORT/"
    @Volatile private var lastPoll = System.currentTimeMillis() + 40_000

    /** Окно закрыто (страница прислала bye) — момент закрытия; 0 — окно открыто. */
    @Volatile private var byeAt = 0L

    @JvmStatic fun main() {
        // Уже запущена: та же версия — только окно; другая (обновление) — прежнюю закрыть и запуститься
        val running = runningVersion()
        if (running == ru.spbpu.fanet.core.Version.NAME) { openWindow(); System.exit(0) }
        if (running != null) {
            try { (java.net.URL(url + "api/quit").openConnection() as java.net.HttpURLConnection).run { connectTimeout = 700; readTimeout = 700; inputStream.close() } } catch (_: Exception) {}
            for (i in 0 until 30) { Thread.sleep(200); if (runningVersion() == null) break }
            Thread.sleep(500)
        }
        val hub = Hub()
        hub.loadReports()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", PORT), 16)
        server.createContext("/") { ex -> handle(ex, hub) }
        server.executor = java.util.concurrent.Executors.newFixedThreadPool(4) { r -> Thread(r).apply { isDaemon = true } }
        server.start()
        Thread({ if (!hub.run()) { Thread.sleep(3000); System.exit(1) } }, "hub").apply { isDaemon = true; start() }
        openWindow()
        // Окно закрыто (bye) — выход через 3 с, если окно не открыли снова.
        // Выхода «страница не опрашивает 20 с» больше нет — свёрнутую вкладку браузер притормаживает
        // и усыпляет, опросы прекращаются, и программа закрывалась вместе с подключениями телефонов.
        // Если окно пропало без bye, программа остаётся; повторный запуск откроет её окно заново.
        while (true) {
            Thread.sleep(1000)
            val now = System.currentTimeMillis()
            if (byeAt > 0 && now - byeAt > 3000 && lastPoll < byeAt && !hub.active()) System.exit(0)
        }
    }

    /** Версия уже запущенной программы; null — не запущена. */
    private fun runningVersion(): String? = try {
        (java.net.URL(url + "api/ping").openConnection() as java.net.HttpURLConnection).run {
            connectTimeout = 700; readTimeout = 700
            inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.takeIf { it.startsWith("fanet") }?.removePrefix("fanet")?.trim()
        }
    } catch (_: Exception) { null }

    private fun openWindow() {
        val win = System.getProperty("os.name", "").lowercase().contains("win")
        try {
            if (win) { ProcessBuilder("cmd", "/c", "start", "", "msedge", "--app=$url", "--window-size=1240,880").start(); return }
        } catch (_: Exception) {}
        try { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
        catch (_: Exception) { println("Откройте в браузере: $url") }
    }

    private fun send(ex: HttpExchange, code: Int, type: String, body: String) {
        val b = body.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "$type; charset=utf-8")
        ex.responseHeaders.add("Cache-Control", "no-store")
        ex.sendResponseHeaders(code, b.size.toLong())
        ex.responseBody.use { it.write(b) }
    }

    private fun query(ex: HttpExchange): Map<String, String> = (ex.requestURI.rawQuery ?: "").split('&').filter { it.contains('=') }
        .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    private fun js(s: String?): String = if (s == null) "null" else buildString {
        append('"')
        for (c in s) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> {}; '\t' -> append("\\t")
            else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
        }
        append('"')
    }

    private fun handle(ex: HttpExchange, hub: Hub) {
        try {
            val path = ex.requestURI.path
            when (path) {
                "/" -> send(ex, 200, "text/html", Page.HTML)
                "/api/ping" -> send(ex, 200, "text/plain", "fanet " + ru.spbpu.fanet.core.Version.NAME)
                "/api/bye" -> { byeAt = System.currentTimeMillis(); send(ex, 200, "text/plain", "") }
                "/api/state" -> { lastPoll = System.currentTimeMillis(); send(ex, 200, "application/json", state(hub)) }
                "/api/log" -> {
                    val q = query(ex); val from = q["from"]?.toIntOrNull() ?: 0
                    val lines = synchronized(hub) {
                        val src = if (q["d"] == "_") hub.general else hub.devicesCopy().firstOrNull { it.key == q["d"] }?.log ?: emptyList()
                        src.size to src.drop(from).toList()
                    }
                    send(ex, 200, "application/json", "{\"n\":${lines.first},\"lines\":[" + lines.second.joinToString(",") { js(it) } + "]}")
                }
                "/api/stand" -> {
                    val q = query(ex)
                    val err = hub.startStand(q["z"] ?: "", (q["y"] ?: "").split(',').filter { it.isNotEmpty() }, q["quiet"]?.takeIf { it.isNotEmpty() })
                    send(ex, 200, "application/json", if (err == null) "{\"ok\":true}" else "{\"error\":${js(err)}}")
                }
                // Остановка стенда кнопкой; телефоны подключаются снова сами, группы на странице сохраняются
                "/api/stand/stop" -> { val err = hub.stopStand(); send(ex, 200, "application/json", if (err == null) "{\"ok\":true}" else "{\"error\":${js(err)}}") }
                "/api/model" -> send(ex, 200, "application/json", model(hub, query(ex)))
                "/api/model/status" -> send(ex, 200, "application/json", modelStatus())
                // Итоговая модель — части (вычисления, ожидание, связь) по сетке задержек; c и задержка — слайдерами в окне
                "/api/fmodel" -> send(ex, 200, "application/json", fmodel(hub, query(ex)))
                // Замеренная задержка доставки модели телефона, мс
                "/api/model/delay" -> {
                    val p = ru.spbpu.fanet.core.netcal.ModelCalc.params(hub.dir, query(ex)["k"] ?: "")
                    val d = p?.let { ru.spbpu.fanet.core.netcal.ModelCalc.measuredDelay(it.second) }
                    send(ex, 200, "application/json", if (d == null) "{}" else "{\"ms\":${d.first * 1000},\"src\":${js(d.second)}}")
                }
                "/api/model/stop" -> { Job.cancel = true; send(ex, 200, "application/json", "{}") }
                "/api/open" -> { try { hub.dir.mkdirs(); java.awt.Desktop.getDesktop().open(hub.dir) } catch (_: Exception) {}; send(ex, 200, "application/json", "{}") }
                "/api/quit" -> { send(ex, 200, "application/json", "{}"); Thread { Thread.sleep(300); System.exit(0) }.start() }
                else -> send(ex, 404, "text/plain", "нет такой страницы")
            }
        } catch (e: Exception) { try { send(ex, 500, "text/plain", e.toString()) } catch (_: Exception) {} }
        finally { ex.close() }
    }

    /** Расчёт модели в фоне: до n = 1000 — минуты; окно опрашивает /api/model/status. */
    private object Job {
        @Volatile var running = false; @Volatile var progress = ""; @Volatile var result: String? = null
        @Volatile var error: String? = null; @Volatile var cancel = false; @Volatile var started = 0L
    }

    /** Модель: z — ключ модели, y — «ключ:число,…», delay — мс, channel — 1/0. */
    private fun model(hub: Hub, q: Map<String, String>): String = try {
        synchronized(Job) { if (Job.running) throw IllegalStateException("расчёт уже идёт"); Job.running = true; Job.cancel = false
            Job.result = null; Job.error = null; Job.progress = "подготовка"; Job.started = System.currentTimeMillis() }
        try {
            // Задержка доставки — своя у Z (dz, мс) и у каждой модели группы (dy = «ключ:мс,…»)
            fun ms(s: String?) = s?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it >= 0 }?.let { it / 1000 }
            val dy = (q["dy"] ?: "").split(',').filter { it.contains(':') }.associate { it.substringBeforeLast(':') to ms(it.substringAfterLast(':')) }
            val z = ru.spbpu.fanet.core.netcal.ModelCalc.params(hub.dir, q["z"] ?: "")?.let { it.first to ru.spbpu.fanet.core.netcal.ModelCalc.withDelay(it.second, ms(q["dz"])) }
                ?: throw IllegalArgumentException("нет калибровок вступающего телефона")
            val ys = (q["y"] ?: "").split(',').filter { it.contains(':') }.map { s ->
                val k = s.substringBeforeLast(':'); val c = s.substringAfterLast(':').toIntOrNull() ?: 0
                val p = ru.spbpu.fanet.core.netcal.ModelCalc.params(hub.dir, k) ?: throw IllegalArgumentException("нет калибровок: $k")
                Triple(p.first, ru.spbpu.fanet.core.netcal.ModelCalc.withDelay(p.second, dy[k]), c)
            }.filter { it.third > 0 }
            val n = ys.sumOf { it.third }
            val mx = ru.spbpu.fanet.core.netcal.ModelCalc.MAX_N
            // Серия по n — состав группы в тех же долях (ns — список n)
            val ns = (q["ns"] ?: "").split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..mx }.distinct().sorted()
            require(ys.isNotEmpty()) { "в группе нет телефонов" }
            if (ns.isEmpty()) require(n in 1..mx) { "в группе должно быть от 1 до $mx телефонов" }
            val delay = (q["delay"]?.replace(',', '.')?.toDoubleOrNull() ?: 12.0) / 1000
            fun rowsJson(r: List<ru.spbpu.fanet.core.netcal.ModelCalc.Proto>) = r.joinToString(",") { p ->
                "{\"kind\":${js(ru.spbpu.fanet.core.netcal.ModelCalc.names[p.kind] ?: p.kind.name)},\"total\":${p.totalUJ},\"t\":${p.tMs},\"extra\":${p.extrapolated},\"nodes\":[" +
                    p.nodes.joinToString(",") { nd -> "{\"name\":${js(nd.name)},\"role\":${js(nd.role)},\"count\":${nd.count},\"e\":${nd.eUJ},\"t\":${nd.tMs}}" } + "]}" }
            Thread({
                try {
                    Job.result = if (ns.isEmpty()) {
                        val r = ru.spbpu.fanet.core.netcal.ModelCalc.run(z, ys, delay, q["channel"] != "0", progress = { Job.progress = it }, cancel = { Job.cancel })
                        "{\"n\":$n,\"rows\":[" + rowsJson(r) + "]}"
                    } else "{\"series\":[" + ns.mapIndexed { i, m ->
                        val r = ru.spbpu.fanet.core.netcal.ModelCalc.run(z, ru.spbpu.fanet.core.netcal.ModelCalc.scaled(ys, m).filter { it.third > 0 }, delay, q["channel"] != "0",
                            progress = { Job.progress = "n = $m (${i + 1} из ${ns.size}) · $it" }, cancel = { Job.cancel })
                        "{\"n\":$m,\"rows\":[" + rowsJson(r) + "]}"
                    }.joinToString(",") + "]}"
                } catch (e: Throwable) { Job.error = e.message ?: e.toString() }
                finally { Job.running = false }
            }, "model").apply { isDaemon = true; start() }
            "{\"started\":true}"
        } catch (e: Exception) { Job.running = false; throw e }
    } catch (e: Exception) { "{\"error\":${js(e.message ?: e.toString())}}" }

    /**
     * итоговая модель для прогноза (ModelCalc.runFinal): mode=cfg — конкретная сеть (z, y), mode=ser — одно устройство
     * (z) с масштабированием по ns. Считается по сетке задержек доставки dl (мс); у каждого узла — вычисления, ожидание,
     * связь (без c), окно само собирает E = вычисления + ожидание + c·связь — слайдеры c и задержки двигают графики без пересчёта.
     */
    private fun fmodel(hub: Hub, q: Map<String, String>): String = try {
        synchronized(Job) { if (Job.running) throw IllegalStateException("расчёт уже идёт"); Job.running = true; Job.cancel = false
            Job.result = null; Job.error = null; Job.progress = "подготовка"; Job.started = System.currentTimeMillis() }
        try {
            val mc = ru.spbpu.fanet.core.netcal.ModelCalc
            val z = mc.params(hub.dir, q["z"] ?: "") ?: throw IllegalArgumentException("нет калибровок телефона")
            val ser = q["mode"] == "ser"
            val ys = if (ser) emptyList() else (q["y"] ?: "").split(',').filter { it.contains(':') }.map { s ->
                val k = s.substringBeforeLast(':'); val c = s.substringAfterLast(':').toIntOrNull() ?: 0
                val p = mc.params(hub.dir, k) ?: throw IllegalArgumentException("нет калибровок: $k")
                Triple(p.first, p.second, c) }.filter { it.third > 0 }
            if (!ser) require(ys.isNotEmpty()) { "в группе нет телефонов" }
            val ns = if (ser) (q["ns"] ?: "").split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..mc.MAX_N }.distinct().sorted()
                else listOf(ys.sumOf { it.third })
            require(ns.isNotEmpty() && ns.last() <= mc.MAX_N) { "нет значений n" }
            val dls = (q["dl"] ?: "1,2,5,10,20,50,100").split(',').mapNotNull { it.replace(',', '.').toDoubleOrNull() }.filter { it > 0 }.sorted()
            val channel = q["channel"] != "0"
            fun f(x: Double) = String.format(java.util.Locale.US, "%.3f", x)
            Thread({
                try {
                    val pts = ns.mapIndexed { ni, n ->
                        val comp = if (ser) listOf(Triple(z.first, z.second, n)) else ys
                        "[" + dls.mapIndexed { di, d ->
                            if (Job.cancel) throw ru.spbpu.fanet.core.netcal.ModelCalc.Cancelled()
                            val r = mc.runFinal(z, comp, d / 1000, channel, 1.0, progress = { Job.progress = "n = $n (${ni + 1} из ${ns.size}), доставка $d мс (${di + 1} из ${dls.size}) · $it" }, cancel = { Job.cancel })
                            "[" + r.joinToString(",") { pr -> "[" + pr.nodes.joinToString(",") { nd ->
                                "[${js(nd.role)},${js(nd.name)},${nd.count},${f(nd.parts.comp)},${f(nd.parts.wait)},${f(nd.parts.radio)},${f(nd.tMs)}]" } + "]" } + "]"
                        }.joinToString(",") + "]"
                    }
                    val dz = mc.measuredDelay(z.second)?.first?.let { it * 1000 }
                    Job.result = "{\"final\":true,\"gx\":${mc.GROUP_EXACT},\"dz\":${dz ?: "null"},\"mode\":${js(if (ser) "ser" else "cfg")},\"ns\":[${ns.joinToString(",")}],\"dl\":[${dls.joinToString(",")}]," +
                        "\"kinds\":[" + ru.spbpu.fanet.core.theory.Theory.KINDS.joinToString(",") { js(mc.names[it] ?: it.name) } + "],\"pts\":[" + pts.joinToString(",") + "]}"
                } catch (e: Throwable) { Job.error = e.message ?: e.toString() }
                finally { Job.running = false }
            }, "fmodel").apply { isDaemon = true; start() }
            "{\"started\":true}"
        } catch (e: Exception) { Job.running = false; throw e }
    } catch (e: Exception) { "{\"error\":${js(e.message ?: e.toString())}}" }

    private fun modelStatus(): String = "{\"running\":${Job.running},\"progress\":${js(Job.progress)},\"sec\":${(System.currentTimeMillis() - Job.started) / 1000}," +
        "\"error\":${js(Job.error)},\"result\":${Job.result ?: "null"}}"

    private fun res(r: Hub.Res?) = if (r == null) "null" else "{\"t\":${js(r.text)},\"ok\":${r.ok},\"time\":${js(r.time)}}"

    private fun state(hub: Hub): String {
        val now = System.nanoTime()
        val ds = synchronized(hub) {
            hub.devicesCopy().joinToString(",") { d ->
                "{\"key\":${js(d.key)},\"name\":${js(d.name)},\"cpu\":${res(d.cpu)},\"radio\":${res(d.radio)},\"busy\":${js(d.busy)}," +
                    "\"stage\":${js(d.stage)},\"sec\":${(now - d.stageSince) / 1_000_000_000},\"bat\":${d.bat ?: "null"},\"calBat\":${d.calBat ?: "null"}," +
                    "\"eta\":${d.etaEnd?.let { maxOf(0L, (it - now) / 1_000_000_000) } ?: "null"},\"ready\":${d.ready != null},\"role\":${js(d.role)},\"id\":${d.id ?: "null"},\"n\":${d.log.size}}"
            }
        }
        return "{\"ver\":${js(ru.spbpu.fanet.core.Version.NAME)},\"ips\":[" + hub.ips().joinToString(",") { js(it) } + "]," +
            "\"dir\":${js(hub.dir.absolutePath)},\"stand\":${hub.standRunning},\"standEta\":${hub.standEtaEnd?.let { maxOf(0L, (it - now) / 1_000_000_000) } ?: "null"},\"compare\":${js(hub.lastCompare)},\"gn\":${hub.general.size},\"devices\":[$ds]}"
    }
}
