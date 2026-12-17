package ru.spbpu.fanet.core.proto

/**
 * Расчётные характеристики протоколов по разделу 4 отчёта для одного узла
 * в режиме присоединения со всеми участниками (n активных узлов).
 * Ключи: M, A, I, Mq, Aq, H256, H512, AES, KE, bits, msgs.
 */
object Model {
    private const val L = 256L

    fun expected(kind: ProtocolKind, n: Int, newNode: Boolean): Map<String, Long> {
        val nn = n.toLong()
        return when (kind) {
            ProtocolKind.GROUP -> if (!newNode) mapOf(               // (30), (32), N_с = 6n − 1
                "M" to 2 * nn * nn * nn + nn,
                "A" to 2 * nn * nn * nn + 2 * nn * nn + nn - 1,
                "AES" to 2L, "KE" to 1L,
                "bits" to 4 * nn * nn * L + 256,
                "msgs" to 6 * nn - 1,
            ) else mapOf(                                            // (31), (32), N_с = 4n + 1
                "M" to 2 * nn * nn + 2 * nn,
                "A" to 3 * nn * nn + nn + 1,
                "AES" to 2 * nn, "KE" to nn,
                "bits" to (2 * nn * nn + nn + 1) * L + 256 * nn,
                "msgs" to 4 * nn + 1,
            )
            ProtocolKind.PAIRWISE -> {                               // Таблица 20, b = 1152, N_с = 2 за выполнение
                val runs = if (newNode) nn else 1L
                mapOf("M" to 4 * runs, "A" to 6 * runs, "bits" to 1152 * runs, "msgs" to 2 * runs)
            }
            ProtocolKind.PAIRWISE_INV -> {                           // Раздел 4.4: с λ во время выполнения 5M + 7A + 1I
                val runs = if (newNode) nn else 1L
                mapOf("M" to 5 * runs, "A" to 7 * runs, "I" to 1 * runs, "bits" to 1152 * runs, "msgs" to 2 * runs)
            }
            ProtocolKind.DH25519 -> {                                // Таблица 16, b = 1728, N_с = 2 за выполнение
                val runs = if (newNode) nn else 1L
                mapOf(
                    "M" to 11971 * runs, "A" to 10993 * runs, "I" to 4 * runs,
                    "Mq" to 4 * runs, "Aq" to 1 * runs, "H512" to 3 * runs, "H256" to 1 * runs,
                    "bits" to 1728 * runs, "msgs" to 2 * runs,
                )
            }
            ProtocolKind.DHP256 -> {                                 // Таблица 14, b = 2240, N_с = 2 за выполнение
                val runs = if (newNode) nn else 1L
                mapOf(
                    "Mp" to 14543 * runs, "A" to 22470 * runs, "Ip" to 5 * runs,
                    "Mq" to 4 * runs, "Aq" to 1 * runs, "Iq" to 2 * runs, "H256" to 5 * runs,
                    "bits" to 2240 * runs, "msgs" to 2 * runs,
                )
            }
        }
    }

    /**
     * Число обращений к ПДСЧ (32 случайных байта) у узла за выполнение — сеансовые случайные числа. Групповой: Z — ζ и n коэффициентов многочлена (n + 1); Y — n чисел ξ, n многочленов шага 2
     * (по n − 1 коэффициенту) и n многочленов шага 4 (по n) — 2n². Парный: c и a — 2 на обмен; DH (Curve25519) —
     * эфемерный ключ, 1 на обмен; DH (P-256) — эфемерный ключ и случайное число подписи, 2 на обмен. Проверяется OfflineTest.
     */
    fun randoms(kind: ProtocolKind, n: Int, newNode: Boolean): Long {
        val nn = n.toLong(); val runs = if (newNode) nn else 1L
        return when (kind) {
            ProtocolKind.GROUP -> if (newNode) nn + 1 else 2 * nn * nn
            ProtocolKind.PAIRWISE, ProtocolKind.PAIRWISE_INV, ProtocolKind.DHP256 -> 2 * runs
            ProtocolKind.DH25519 -> runs
        }
    }

    /**
     * Число кодирований элемента поля C (32 байта ↔ число) у узла за выполнение — по коду реализации: получено подсчётом при n = 1…16 и проверяется OfflineTest. Групповой: Z — 2n² + 3n + 2,
     * Y — 6n² − 1 (n ≥ 2); парный и DH: Z — 7n, Y — 7.
     */
    fun encodings(kind: ProtocolKind, n: Int, newNode: Boolean): Long {
        val nn = n.toLong()
        return when (kind) {
            ProtocolKind.GROUP -> if (newNode) 2 * nn * nn + 3 * nn + 2 else 6 * nn * nn - 1
            else -> if (newNode) 7 * nn else 7
        }
    }
}
