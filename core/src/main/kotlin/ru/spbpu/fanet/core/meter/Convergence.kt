package ru.spbpu.fanet.core.meter

import kotlin.math.sqrt

/**
 * стоит ли добавлять круг (цикл) калибровки или стенда ради точности величины.
 *
 * Стандартная ошибка среднего падает как 1/√N (N — годных повторов). По истории (N, относительная ошибка) после очередного
 * добавочного круга:
 *  - REACHED — ошибка уже не больше порога;
 *  - UNREACHABLE — даже на пределе кругов прогноз ошибка·√(N / N_пред) больше 1,5 × порога (шумный телефон);
 *  - STAGNANT — за последние два добавочных круга ошибка не уменьшилась (разброс не случайный: фон, дрейф);
 *  - CONTINUE — иначе.
 */
object Convergence {
    enum class Verdict { CONTINUE, REACHED, UNREACHABLE, STAGNANT }
    class Point(val n: Int, val rse: Double?)

    /** Прогноз ошибки на nMax повторах по последней точке. */
    fun forecast(p: Point, nMax: Int): Double? = p.rse?.let { if (p.n <= 0) null else it * sqrt(p.n.toDouble() / maxOf(nMax, p.n)) }

    fun verdict(history: List<Point>, target: Double, nMax: Int): Verdict {
        val now = history.lastOrNull() ?: return Verdict.CONTINUE
        val r = now.rse ?: return Verdict.CONTINUE
        if (r <= target) return Verdict.REACHED
        val f = forecast(now, nMax)
        if (f != null && f > 1.5 * target) return Verdict.UNREACHABLE
        if (history.size >= 3) {
            val prev = history[history.size - 3]
            val pr = prev.rse
            if (pr != null && now.n > prev.n && r >= pr) return Verdict.STAGNANT
        }
        return Verdict.CONTINUE
    }

    fun why(v: Verdict, now: Point, target: Double, nMax: Int): String = when (v) {
        Verdict.UNREACHABLE -> "до %.0f %% не дойти: прогноз %.0f %% на пределе (%d повторов) — шумный телефон".format(
            100 * target, 100 * (forecast(now, nMax) ?: 0.0), nMax)
        Verdict.STAGNANT -> "ошибка не уменьшается два круга подряд (%.0f %%) — разброс не случайный (фон, дрейф)".format(100 * (now.rse ?: 0.0))
        else -> ""
    }
}
