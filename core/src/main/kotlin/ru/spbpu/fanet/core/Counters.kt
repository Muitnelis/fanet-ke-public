package ru.spbpu.fanet.core

/**
 * Счётчики операций модели (раздел 3.5 и 4 отчёта).
 *
 * M, A, I — умножение, сложение/вычитание, обращение в поле 𝔽ₚ, p = 2²⁵⁵ − 19;
 * Mp, Ip — умножение и обращение в поле кривой P-256 (сложения в нём — тоже A, как в таблице 14 отчёта);
 * Mq, Aq, Iq — то же по модулю порядка группы (L для Ed25519, q для ECDSA);
 * H256, H512 — число вызовов функции сжатия SHA-256 / SHA-512;
 * AES — зашифрованные блоки AES-128, KE — расширения ключа AES-128;
 * C — кодирование элемента поля (32 байта ↔ число: Fe и P256 toBytes/fromBytes),: в модели отчёта его нет,
 * но в протоколах с малым числом умножений оно соизмеримо с ними (парный: ≈ 10 умножений на партнёра).
 *
 * Операции внутри обращения (возведения в квадрат и умножения цепочки) в M не попадают:
 * обращение учитывается как одна операция I, как в таблице 12 отчёта.
 *
 * Сеть: bitsSent / bitsRecv — объём полезных данных протокола в битах (как b в модели),
 * msgSent / msgRecv — число сообщений (как N_с).
 */
class Counters {
    @JvmField var m = 0L
    @JvmField var a = 0L
    @JvmField var i = 0L
    @JvmField var mp = 0L
    @JvmField var ip = 0L
    @JvmField var mq = 0L
    @JvmField var aq = 0L
    @JvmField var iq = 0L
    @JvmField var h256 = 0L
    @JvmField var h512 = 0L
    @JvmField var aes = 0L
    @JvmField var ke = 0L
    @JvmField var c = 0L
    /** ПДСЧ: запросы 32 случайных байт у программного датчика случайных чисел (сеансовые случайные числа протокола). */
    @JvmField var r = 0L
    @JvmField var bitsSent = 0L
    @JvmField var bitsRecv = 0L
    @JvmField var msgSent = 0L
    @JvmField var msgRecv = 0L

    /** > 0, пока выполняется обращение: внутренние M не считаются. */
    @JvmField internal var suppress = 0

    fun reset() {
        m = 0; a = 0; i = 0; mp = 0; ip = 0; mq = 0; aq = 0; iq = 0; h256 = 0; h512 = 0; aes = 0; ke = 0; c = 0; r = 0
        bitsSent = 0; bitsRecv = 0; msgSent = 0; msgRecv = 0; suppress = 0
    }

    fun copy(): Counters = Counters().also { it.add(this) }

    fun add(o: Counters) {
        m += o.m; a += o.a; i += o.i; mp += o.mp; ip += o.ip; mq += o.mq; aq += o.aq; iq += o.iq
        h256 += o.h256; h512 += o.h512; aes += o.aes; ke += o.ke; c += o.c; r += o.r
        bitsSent += o.bitsSent; bitsRecv += o.bitsRecv; msgSent += o.msgSent; msgRecv += o.msgRecv
    }

    val bits: Long get() = bitsSent + bitsRecv
    val msgs: Long get() = msgSent + msgRecv

    fun toMap(): Map<String, Long> = linkedMapOf(
        "M" to m, "A" to a, "I" to i, "Mp" to mp, "Ip" to ip, "Mq" to mq, "Aq" to aq, "Iq" to iq,
        "H256" to h256, "H512" to h512, "AES" to aes, "KE" to ke, "C" to c, "R" to r,
        "bitsSent" to bitsSent, "bitsRecv" to bitsRecv, "msgSent" to msgSent, "msgRecv" to msgRecv
    )

    override fun toString(): String = toMap().entries.joinToString(" ") { "${it.key}=${it.value}" }

    companion object {
        /**
         * Включение подсчёта. На телефоне при измерении энергии подсчёт выключается,
         * чтобы приращения счётчиков не входили в измеряемую энергию; числа операций
         * берутся из отдельного прогона с включённым подсчётом.
         */
        @JvmField @Volatile var enabled = true

        private val tl = ThreadLocal.withInitial { Counters() }

        /** Счётчики текущего потока (в эмуляторе каждый узел работает в своём потоке). */
        @JvmStatic fun current(): Counters = tl.get()

        @JvmStatic fun bind(c: Counters) = tl.set(c)
    }
}
