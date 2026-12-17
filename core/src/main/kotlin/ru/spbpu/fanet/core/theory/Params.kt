package ru.spbpu.fanet.core.theory

import ru.spbpu.fanet.core.meter.Calib
import java.util.Locale

/**
 * Файл параметров телефона: результат калибровки, вход теоретического расчёта.
 *
 * Абсолютные величины (Дж, Вт, с) — справочно; теория использует безразмерные (в умножениях поля e_M):
 *   r      = 2e_M/(5e_A) − 2 — отношение стоимости умножения и сложения слов, для κ по (22);
 *   rho    = e_бит/e_M — бит данных в умножениях;
 *   sigma  = e_с/e_M — сообщение при активном радиомодуле (модель сеанса);
 *   pi     = P_р/e_M — секунда активного радиомодуля в умножениях (1/с);
 *   tau    — хвост сеанса, с; t_M = 1/v_M — время умножения, с; t_msg = 1/R_пачки — время сообщения в пачке, с;
 *   kappa_Mp_meas — измеренное e_Mp/e_M (для варианта теории с измеренным κ_Mp).
 *
 * Формат — строки «ключ = значение» (числа с точкой), комментарии с «#». Читается и человеком, и программой.
 */
class Params(val values: Map<String, String>) {
    fun keys(): Set<String> = values.keys
    fun d(key: String): Double? = values[key]?.trim()?.toDoubleOrNull()
    fun s(key: String): String = values[key] ?: ""
    fun need(key: String): Double = d(key) ?: throw IllegalArgumentException("в файле параметров нет «$key»")

    val r get() = need("r")
    val rho get() = need("rho")
    val sigma get() = need("sigma")
    val pi get() = need("pi")
    val tau get() = need("tau")
    val tM get() = need("t_M")
    val tMsg get() = need("t_msg")
    val eM get() = need("e_M")
    val kappaMpMeas get() = d("kappa_Mp_meas")
    /**
     * κ операций по энергии; Ip = 266·κ_Mp (цепочка обращения).
     * Пусто — калибровки операций нет.
     */
    /** κ по времени; Ip = 266·κ_Mp. */
    fun kappaTime(): Map<String, Double> {
        val m = values.keys.filter { it.startsWith("kappa_t_") }.mapNotNull { k -> d(k)?.let { k.removePrefix("kappa_t_") to it } }.toMap(LinkedHashMap())
        m["Mp"]?.let { m["Ip"] = 266 * it }
        return m
    }

    /** Время обмена после паузы, с: пауза (с) → медиана; up — отправка после паузы, down — приём после паузы. */
    fun rtt(dir: String): java.util.SortedMap<Double, Double> =
        values.keys.filter { it.startsWith("rtt_${dir}_") }.mapNotNull { k -> d(k)?.let { k.removePrefix("rtt_${dir}_").toDouble() / 1000 to it } }.toMap().toSortedMap()

    fun kappaEnergy(): Map<String, Double> {
        val m = values.keys.filter { it.startsWith("kappa_e_") }.mapNotNull { k -> d(k)?.let { k.removePrefix("kappa_e_") to it } }.toMap(LinkedHashMap())
        m["Mp"]?.let { m["Ip"] = 266 * it }
        return m
    }

    companion object {
        private fun f(x: Double) = String.format(Locale.US, "%.6g", x)

        /** Параметры из калибровок (среднее по годным отчётам). Нужны процессор, сеть с моделью сеанса и пачки. */
        fun from(c: Calib, device: String, date: String, sources: List<String>): Params {
            val eA = c.eA ?: throw IllegalArgumentException("нет e_A в калибровке процессора")
            val vM = c.vM ?: throw IllegalArgumentException("нет скорости умножений v_M в калибровке процессора")
            // Калибровка радиомодуля заменяет калибровку сети — ρ, σ, P_р, τ и темп сообщений берутся из неё
            val rd = c.radio
            val sm = c.session
            if (sm == null && rd == null) throw IllegalArgumentException("нет параметров радио: нужна калибровка радиомодуля (или сети)")
            val rttR = rd?.get(5)?.takeIf { !it.isNaN() && it > 0 }
            val rB = c.rateBurst ?: c.rateMax ?: rttR?.let { 2 / it } ?: throw IllegalArgumentException("нет темпа сообщений: нужна калибровка радиомодуля или сети")
            val eBit = if (c.eTx != null || c.eRx != null) listOfNotNull(c.eTx, c.eRx).average() else rd!![1]
            val eC = sm?.eC ?: rd!![0]; val pR = sm?.pR ?: rd!![2]; val tauR = sm?.tau ?: rd!![3]
            val m = LinkedHashMap<String, String>()
            m["device"] = device; m["date"] = date; m["sources"] = sources.joinToString(", ")
            m["e_M"] = f(c.eM); m["e_A"] = f(eA); m["v_M"] = f(vM)
            c.eMp?.let { m["e_Mp"] = f(it) }
            m["e_bit_tx"] = f(c.eTx ?: eBit); m["e_bit_rx"] = f(c.eRx ?: eBit); m["e_bit"] = f(eBit)
            m["e_c"] = f(eC); m["P_r"] = f(pR); m["tau"] = f(tauR); sm?.let { m["session_rms"] = f(it.rms) }
            m["R_burst"] = f(rB); c.eMsgBurst?.let { m["e_c_burst"] = f(it) }
            m["r"] = f(c.r!!)
            m["rho"] = f(eBit / c.eM)
            m["sigma"] = f(eC / c.eM)
            m["pi"] = f(pR / c.eM)
            m["t_M"] = f(1 / vM)
            m["t_msg"] = f(1 / rB)
            c.eMp?.let { m["kappa_Mp_meas"] = f(it / c.eM) }
            // Операции по энергии (уточнённая теория) и по времени (справочно), расходы программы
            if (c.kappaE.isNotEmpty()) {
                c.eMp?.let { m["kappa_e_Mp"] = f(it / c.eM) }
                for ((k, v) in c.kappaE) m["kappa_e_$k"] = f(v)
                for ((k, v) in c.kappaT) m["kappa_t_$k"] = f(v)
                c.nu0?.let { m["nu0"] = f(it) }; c.nu?.let { m["nu"] = f(it) }
                c.nu0T?.let { m["nu0_t"] = f(it) }; c.nuT?.let { m["nu_t"] = f(it) }
            }
            // Время обмена после паузы — для задержки сети в уточнённой теории
            for ((g, v) in c.rttUp) m["rtt_up_$g"] = f(v)
            for ((g, v) in c.rttDown) m["rtt_down_$g"] = f(v)
            // Модель радиомодуля — в умножениях поля этого телефона
            c.radio?.let { r ->
                m["radio_sigma"] = f(r[0] / c.eM); m["radio_rho"] = f(r[1] / c.eM); m["radio_pi"] = f(r[2] / c.eM)
                m["radio_tau"] = f(r[3]); m["radio_wake"] = f(r[4] / c.eM); if (!r[5].isNaN()) m["radio_rtt"] = f(r[5])
                if (r.size > 6 && !r[6].isNaN()) m["radio_sigma_p"] = f(r[6] / c.eM)
                if (r.size > 7 && !r[7].isNaN()) m["radio_delay"] = f(r[7])
                if (r.size > 8 && !r[8].isNaN()) m["radio_pw"] = f(r[8] / c.eM)
                if (r.size > 9 && !r[9].isNaN()) m["radio_sigma_prot"] = f(r[9] / c.eM)
                if (r.size > 10 && !r[10].isNaN()) m["radio_sigma_prot_2"] = f(r[10] / c.eM)
                if (r.size > 11 && !r[11].isNaN()) m["radio_sigma_prot_4"] = f(r[11] / c.eM)
                for ((i, k) in listOf(8, 16, 32, 64, 128, 256, 512, 1024).withIndex()) if (r.size > 12 + i && !r[12 + i].isNaN()) m["radio_sigma_prot_$k"] = f(r[12 + i] / c.eM)
                if (r.size > 20 && !r[20].isNaN()) m["radio_sigma_prot_inf"] = f(r[20] / c.eM)
                if (r.size > 21 && !r[21].isNaN()) m["radio_rho_rx"] = f(r[21] / c.eM)
                if (r.size > 22 && !r[22].isNaN()) m["radio_rho_tx"] = f(r[22] / c.eM)
            }
            for ((g, v) in c.rxQuiet) m["radio_rx_$g"] = f(v)
            for ((g, v) in c.rxEnergy) m["radio_rxe_$g"] = f(v / c.eM)
            c.burstSlow?.let { m["burst_slow"] = f(it) }
            c.burstSlowP?.let { m["burst_slow_p"] = f(it) }
            c.nuMsg?.let { m["nu_msg"] = f(it) }
            return Params(m)
        }

        fun read(text: String): Params {
            val m = LinkedHashMap<String, String>()
            for (l in text.lines()) {
                val t = l.trim()
                if (t.isEmpty() || t.startsWith("#") || t.startsWith("[")) continue
                val i = t.indexOf(" = "); if (i < 0) continue
                m[t.substring(0, i).trim()] = t.substring(i + 3).substringBefore("   #").trim()
            }
            return Params(m)
        }
    }

    private val notes = mapOf(
        "e_M" to "Дж — умножение в поле 2²⁵⁵ − 19 (калибровка процессора)",
        "e_A" to "Дж — сложение в поле", "v_M" to "умножений в секунду", "e_Mp" to "Дж — умножение в поле P-256",
        "e_bit" to "Дж/бит — среднее передачи и приёма", "e_c" to "Дж — сообщение при активном радиомодуле (модель сеанса)",
        "P_r" to "Вт — активный радиомодуль", "tau" to "с — хвост сеанса", "session_rms" to "среднее отклонение точек модели сеанса",
        "R_burst" to "сообщений в секунду пачками", "e_c_burst" to "Дж — сообщение в пачке (замер)",
        "r" to "безразмерно — для κ по (22)", "rho" to "умножений на бит", "sigma" to "умножений на сообщение",
        "pi" to "умножений на секунду активного радиомодуля", "t_M" to "с — время умножения", "t_msg" to "с — время сообщения в пачке",
        "kappa_Mp_meas" to "измеренное e_Mp / e_M (в (22) — по r)",
        "nu0" to "умножений — расходы программы на одно выполнение (пустой протокол, по энергии)",
        "nu" to "умножений — расходы программы на одно сообщение (пустой протокол, по энергии)",
        "nu0_t" to "то же по времени (t / t_M) — для длительности выполнения",
        "radio_sigma" to "модель радиомодуля: умножений на сообщение (σ_р — «перекрёстный множитель»: кадр через систему и радиомодуль)",
        "radio_rho" to "модель радиомодуля: умножений на бит",
        "radio_pi" to "модель радиомодуля: мощность бодрствования без обмена, умножений в секунду",
        "radio_tau" to "модель радиомодуля: тайм-аут засыпания, с",
        "radio_wake" to "модель радиомодуля: пробуждение после сна, умножений",
        "radio_rtt" to "время обмена 72 байта с ответом (калибровка радиомодуля), с",
        "radio_rxe_*" to "энергия приёма после тишины телефона N мс сверх модели радиомодуля, умножений",
        "radio_rx_*" to "добавка к доставке сообщения после тишины телефона N мс (калибровка радиомодуля), с",
        "radio_sigma_prot" to "умножений на сообщение протокола — одним замером через сеть протокола; в расчёте при radio_prot_use = 1 или 2",
        "radio_sigma_prot_2" to "то же у узла Z при 2 партнёрах; в расчёте при radio_prot_use = 2",
        "radio_sigma_prot_4" to "то же у узла Z при 4 партнёрах; в расчёте при radio_prot_use = 2",
        "radio_sigma_prot_8" to "то же при 8 партнёрах",
        "radio_sigma_prot_16" to "то же при 16 партнёрах",
        "radio_sigma_prot_32" to "то же при 32 партнёрах",
        "radio_sigma_prot_64" to "то же при 64 партнёрах",
        "radio_sigma_prot_128" to "то же при 128 партнёрах",
        "radio_sigma_prot_256" to "то же при 256 партнёрах",
        "radio_sigma_prot_512" to "то же при 512 партнёрах",
        "radio_sigma_prot_1024" to "то же при 1024 партнёрах",
        "radio_sigma_prot_inf" to "предел цены сообщения узла Z при большом числе партнёров σ∞ (подгонка a + c/k^β); нижняя граница σ — для порогового анализа, в расчёте не используется",
        "radio_rho_rx" to "умножений на бит приёма (калибровка радиомодуля: ответ 256 и 1400 Б)",
        "radio_rho_tx" to "умножений на бит отправки (калибровка радиомодуля: запрос 256 и 1400 Б)",
        "radio_pw" to "умножений в секунду ожидания ответа — мощность ожидания сверх простоя",
        "radio_sigma_p" to "умножений на сообщение вплотную (≤ 1 мс) к предыдущему — пакет",
        "radio_delay" to "обмен 72 Б после паузы короче τ (калибровка радиомодуля; для сведения), с",
        "nu_msg" to "работа программы на сообщение, умножений по времени и по энергии (петля через сетевой стек)",
        "burst_slow_p" to "во сколько раз умножения P-256 во вспышках медленнее непрерывных — для длительности DH P-256",
        "burst_slow" to "во сколько раз умножения во вспышках (как в протоколе) медленнее непрерывных — для длительности",
        "nu_t" to "то же по времени (t / t_M) — для длительности выполнения",
    )

    fun write(): String = buildString {
        appendLine("# FANET KE — параметры телефона (результат калибровки, вход теоретического расчёта)")
        appendLine("# Теория использует безразмерные величины (в умножениях поля e_M): r, rho, sigma, pi, tau, t_M, t_msg.")
        for ((k, v) in values) appendLine(notes[k]?.let { "$k = $v   # $it" }
            ?: when {
                k.startsWith("kappa_e_") -> "$k = $v   # κ_${k.removePrefix("kappa_e_")} по энергии (e_X / e_M)"
                k.startsWith("kappa_t_") -> "$k = $v   # κ_${k.removePrefix("kappa_t_")} по времени (t_X / t_M) — для длительности выполнения"
                else -> "$k = $v"
            })
    }
}
