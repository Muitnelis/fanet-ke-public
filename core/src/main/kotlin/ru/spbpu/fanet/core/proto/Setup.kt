package ru.spbpu.fanet.core.proto

import ru.spbpu.fanet.core.Counters
import ru.spbpu.fanet.core.Ed25519
import ru.spbpu.fanet.core.Fe
import ru.spbpu.fanet.core.Shamir
import java.security.SecureRandom

/**
 * Ключевой материал одного узла, выдаваемый доверенным центром до начала эксперимента.
 * Узел 0 — новый узел Z, узлы 1…n — активные узлы Y₁…Yₙ.
 */
class NodeSetup(
    val id: Int,
    val n: Int,
    /** Открытые номера всех узлов: xs[0] = x_Z, xs[j] = x_{Y_j}. */
    val xs: List<LongArray>,
    // --- групповой протокол (раздел 4.3) ---
    /** Доля главного секрета μ_j = g(x_j). */
    val groupShare: LongArray,
    /** λ для восстановления по n активным узлам (порядок Y₁…Yₙ). */
    val lambdaActive: List<LongArray>,
    /** λ для восстановления по n + 1 узлу (порядок Y₁…Yₙ, Z). */
    val lambdaAll: List<LongArray>,
    // --- парный протокол (раздел 4.4) ---
    /** Доли двух схем Шамира μ₁ = f(x), μ₂ = g(x) = f(x) − q·x (теорема 2 работы [7]). */
    val pairShare1: LongArray,
    val pairShare2: LongArray,
    /** Для каждого партнёра: (λ своего номера, λ номера партнёра) для пары точек. */
    val pairLambda: Map<Int, Pair<LongArray, LongArray>>,
    // --- протокол Диффи — Хеллмана с подписью (раздел 4.1) ---
    val edSeed: ByteArray,
    /** Открытые ключи подписи партнёров (загружены заранее, сертификаты не проверяются). */
    val peerPublicKeys: Map<Int, ByteArray>,
    // --- то же на кривой P-256 (ECDSA): закрытый ключ d (32 байта) и открытые ключи партнёров (x ‖ y, 64 байта) ---
    val p256Priv: ByteArray = ByteArray(0),
    val p256Peers: Map<Int, ByteArray> = emptyMap(),
)

/**
 * Доверенный центр: генерирует ключевой материал для группы из n активных узлов и нового узла.
 * Затраты на этом этапе в энергопотребление протоколов не входят.
 */
object TrustedCenter {
    /**
     * @param n число активных узлов
     * @param k порог схемы главного секрета группового протокола (k ≤ n)
     * @param pairDegree степень многочлена f парного протокола (≥ 2)
     */
    fun generate(n: Int, k: Int = n, pairDegree: Int = 3, rnd: SecureRandom = SecureRandom()): List<NodeSetup> {
        require(n >= 1 && k in 1..n)
        val saved = Counters.enabled
        Counters.enabled = false
        try {
            // Открытые номера: различные ненулевые элементы поля
            val xs = (0..n).map { Fe.of(1000L + 17L * it) }
            // Групповой протокол: главный секрет и его доли
            val mu = Fe.random(rnd)
            val g = Shamir.randomPoly(mu, k, rnd)
            val groupShares = xs.map { Shamir.eval(g, it) }
            val activeXs = xs.subList(1, n + 1)
            val lambdaActive = Shamir.lambdas(activeXs)
            val lambdaAll = Shamir.lambdas(activeXs + listOf(xs[0]))
            // Парный протокол: f степени pairDegree, g(x) = f(x) − q·x
            val f = Shamir.randomPoly(Fe.random(rnd), pairDegree + 1, rnd)
            val q = Fe.random(rnd)
            val s1 = xs.map { Shamir.eval(f, it) }
            val s2 = xs.mapIndexed { i, x -> val t = LongArray(4); Fe.mul(t, q, x); Fe.sub(t, s1[i], t); t }
            // Ключи подписи
            val seeds = (0..n).map { ByteArray(32).also { b -> rnd.nextBytes(b) } }
            val pubs = seeds.map { Ed25519.KeyPair(it).publicKey }
            val pDs = (0..n).map { ru.spbpu.fanet.core.P256.randomScalar(rnd) }
            val pPubs = pDs.map { ru.spbpu.fanet.core.P256.KeyPair(it).publicKey }

            return (0..n).map { id ->
                val partners = if (id == 0) (1..n).toList() else listOf(0)
                val pairLambda = partners.associateWith { p ->
                    val l = Shamir.lambdas(listOf(xs[id], xs[p])); l[0] to l[1]
                }
                NodeSetup(
                    id = id, n = n, xs = xs,
                    groupShare = groupShares[id], lambdaActive = lambdaActive, lambdaAll = lambdaAll,
                    pairShare1 = s1[id], pairShare2 = s2[id], pairLambda = pairLambda,
                    edSeed = seeds[id], peerPublicKeys = partners.associateWith { pubs[it] },
                    p256Priv = ru.spbpu.fanet.core.P256.toBytes(ru.spbpu.fanet.core.P256.fromBig(pDs[id])),
                    p256Peers = partners.associateWith { pPubs[it] },
                )
            }
        } finally {
            Counters.enabled = saved
        }
    }
}
