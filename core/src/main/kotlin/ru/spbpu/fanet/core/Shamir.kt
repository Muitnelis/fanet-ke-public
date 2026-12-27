package ru.spbpu.fanet.core

import java.security.SecureRandom

/**
 * Пороговая схема Шамира над 𝔽ₚ, p = 2²⁵⁵ − 19 (раздел 4.2 отчёта, таблица 17).
 */
object Shamir {
    /** Значение многочлена с коэффициентами coef[0] = μ, coef[1..k−1] в точке x по схеме Горнера: k − 1 M и k − 1 A. */
    @JvmStatic fun eval(coef: Array<LongArray>, x: LongArray): LongArray {
        val k = coef.size
        val r = Fe.copy(coef[k - 1])
        for (j in k - 2 downTo 0) {
            Fe.mul(r, r, x)
            Fe.add(r, r, coef[j])
        }
        return r
    }

    /** Случайный многочлен степени k − 1 со свободным членом secret. */
    @JvmStatic fun randomPoly(secret: LongArray, k: Int, rnd: SecureRandom): Array<LongArray> =
        Array(k) { if (it == 0) Fe.copy(secret) else Fe.random(rnd) }

    /** Доли секрета в точках xs (N_д(k − 1) M и столько же A). */
    @JvmStatic fun share(secret: LongArray, k: Int, xs: List<LongArray>, rnd: SecureRandom): List<LongArray> {
        val poly = randomPoly(secret, k, rnd)
        return xs.map { eval(poly, it) }
    }

    /** Восстановление по формуле (29) при известных λ: k M и k − 1 A. */
    @JvmStatic fun recover(lambdas: List<LongArray>, values: List<LongArray>): LongArray {
        require(lambdas.size == values.size)
        val r = LongArray(4); val t = LongArray(4)
        Fe.mul(r, lambdas[0], values[0])
        for (j in 1 until values.size) {
            Fe.mul(t, lambdas[j], values[j])
            Fe.add(r, r, t)
        }
        return r
    }

    /**
     * Коэффициенты λ_j = Π_{i≠j} x_i / (x_i − x_j) — значения в нуле базисных многочленов.
     * Вычисляются доверенным центром заранее (не учитываются в счётчиках протокола).
     */
    @JvmStatic fun lambdas(xs: List<LongArray>): List<LongArray> {
        val saved = Counters.enabled
        Counters.enabled = false
        try {
            return xs.indices.map { j ->
                val num = Fe.one(); val den = Fe.one(); val t = LongArray(4)
                for (i in xs.indices) if (i != j) {
                    Fe.mul(num, num, xs[i])
                    Fe.sub(t, xs[i], xs[j]); Fe.mul(den, den, t)
                }
                Fe.inv(den, den); Fe.mul(num, num, den)
                num
            }
        } finally { Counters.enabled = saved }
    }
}
