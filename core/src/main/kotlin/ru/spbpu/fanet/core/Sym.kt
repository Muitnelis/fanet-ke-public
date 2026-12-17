package ru.spbpu.fanet.core

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Хэш-функции и AES-128 из стандартной библиотеки платформы с подсчётом
 * числа функций сжатия (H256, H512), блоков AES и расширений ключа (KE).
 *
 * Число вызовов функции сжатия определяется длиной сообщения с дополнением:
 * SHA-256 — блоки по 64 байта и не менее 9 байт дополнения,
 * SHA-512 — блоки по 128 байт и не менее 17 байт дополнения.
 */
object Sym {
    private val sha256 = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }
    private val sha512 = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-512") }

    @JvmStatic fun blocks256(len: Int) = (len + 9 + 63) / 64
    @JvmStatic fun blocks512(len: Int) = (len + 17 + 127) / 128

    @JvmStatic fun sha256(vararg parts: ByteArray): ByteArray {
        val md = sha256.get(); md.reset()
        var len = 0
        for (p in parts) { md.update(p); len += p.size }
        if (Counters.enabled) Counters.current().h256 += blocks256(len)
        return md.digest()
    }

    @JvmStatic fun sha512(vararg parts: ByteArray): ByteArray {
        val md = sha512.get(); md.reset()
        var len = 0
        for (p in parts) { md.update(p); len += p.size }
        if (Counters.enabled) Counters.current().h512 += blocks512(len)
        return md.digest()
    }

    /** Ключ AES-128 с выполненным расширением ключа (KE учитывается один раз). */
    class AesKey(key16: ByteArray) {
        private val cipher: Cipher = Cipher.getInstance("AES/ECB/NoPadding")
        init {
            require(key16.size == 16)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key16, "AES"))
            if (Counters.enabled) Counters.current().ke++
        }
        /** Зашифрование одного блока 16 байт (операция AES). */
        fun encryptBlock(block: ByteArray): ByteArray {
            require(block.size == 16)
            if (Counters.enabled) Counters.current().aes++
            return cipher.doFinal(block)
        }
    }
}
