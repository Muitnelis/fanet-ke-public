package ru.spbpu.fanet.core.meter

/**
 * Модель сеанса для энергии обмена: энергия = вычисления + данные + сообщения + сеансы.
 *
 *   E_обм = e_бит·b + e_с·N_с + P_р·T_акт,
 *
 * e_с — добавочная энергия одного сообщения при уже активном радиомодуле (стек, прерывания, кадр в эфире);
 * P_р — добавочная мощность активного радиомодуля (по сравнению с энергосбережением);
 * T_акт — время, когда радиомодуль активен: сеанс длится от первого сообщения до последнего и ещё τ после него
 *         («хвост» — тайм-аут перехода Wi-Fi в энергосбережение). Плата за сеанс сверх времени выполнения — P_р·τ.
 *
 * В калибровке сети обмены (сообщение и ответ) идут с интервалом T = 2/R (R — сообщений в секунду у узла):
 * при T < τ радиомодуль не засыпает, на сообщение приходится P_р·T/2 = P_р/R; при T ≥ τ каждый обмен — отдельный
 * сеанс, на сообщение — P_р·τ/2. Отсюда энергия сообщения при темпе R:
 *
 *   e(R) = e_с + P_р · min(1/R, τ/2).
 *
 * Параметры подбираются по калибровочным точкам (нужно не меньше трёх темпов): для каждого τ из сетки — линейный
 * метод наименьших квадратов относительных отклонений по e_с и P_р (оба ≥ 0), выбирается τ с наименьшей ошибкой.
 */
class SessionModel(val eC: Double, val pR: Double, val tau: Double, val points: List<Pair<Double, Double>>, val rms: Double) {
    /** Энергия сообщения при равномерном обмене с темпом R сообщений в секунду. */
    fun perMessage(rate: Double) = eC + pR * minOf(1 / rate, tau / 2)
    /** Плата за сеанс сверх времени выполнения (хвост). */
    val sessionTail get() = pR * tau

    fun describe(): String = buildString {
        appendLine("Модель сеанса по %d точкам: e(R) = e_с + P_р·min(1/R, τ/2), R — сообщений в секунду у узла (2 на обмен)".format(points.size))
        appendLine("  e_с = %.0f мкДж (сообщение при активном радиомодуле), P_р = %.0f мВт (активный радиомодуль), τ = %.0f мс (хвост сеанса)".format(
            eC * 1e6, pR * 1e3, tau * 1e3))
        appendLine("  плата за сеанс сверх времени выполнения P_р·τ = %.2f мДж; среднее отклонение точек %.0f %%".format(sessionTail * 1e3, 100 * rms))
        for ((r, e) in points.sortedBy { it.first }) appendLine("  %6.1f сообщ./с: замер %.0f мкДж, по модели %.0f мкДж (%+.0f %%)".format(
            r, e * 1e6, perMessage(r) * 1e6, 100 * (e / perMessage(r) - 1)))
    }

    companion object {
        fun fit(points: List<Pair<Double, Double>>): SessionModel? {
            val pts = points.filter { it.first > 0 && it.second > 0 }
            if (pts.map { Math.round(it.first) }.distinct().size < 3) return null
            var best: SessionModel? = null
            var tau = 0.01
            while (tau <= 3.0) {
                // E = e_с·1 + P_р·u, u = min(1/R, τ/2); веса 1/e²
                var s11 = 0.0; var s12 = 0.0; var s22 = 0.0; var t1 = 0.0; var t2 = 0.0
                for ((r, e) in pts) { val w = 1 / (e * e); val u = minOf(1 / r, tau / 2); s11 += w; s12 += w * u; s22 += w * u * u; t1 += w * e; t2 += w * e * u }
                val det = s11 * s22 - s12 * s12
                var ec: Double; var pr: Double
                if (Math.abs(det) > 1e-300) { ec = (t1 * s22 - t2 * s12) / det; pr = (s11 * t2 - s12 * t1) / det } else { ec = -1.0; pr = -1.0 }
                if (ec < 0) { ec = 0.0; pr = if (s22 > 0) t2 / s22 else 0.0 }
                if (pr < 0) { pr = 0.0; ec = t1 / s11 }
                val m = SessionModel(ec, pr, tau, pts, 0.0)
                val rms = Math.sqrt(pts.sumOf { (r, e) -> val d = (m.perMessage(r) - e) / e; d * d } / pts.size)
                if (best == null || rms < best.rms) best = SessionModel(ec, pr, tau, pts, rms)
                tau *= 1.02
            }
            return best
        }
    }
}
