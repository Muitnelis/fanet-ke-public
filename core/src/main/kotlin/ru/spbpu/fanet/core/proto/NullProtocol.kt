package ru.spbpu.fanet.core.proto

import ru.spbpu.fanet.core.net.Transport
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Пустой протокол (калибровка операций): узел Z обменивается с каждым партнёром сообщением 72 байта, как в парном
 * протоколе, но без криптографии. Энергия его выполнения — расходы программы вокруг криптографии: вызов протокола,
 * сборка и разбор сообщений, транспорт по записи (как в прогоне без радио). По двум n — ν₀ на выполнение и ν на сообщение.
 */
class NullProtocol(private val s: NodeSetup) : KeyProtocol {
    override val name = "null"
    override fun run(net: Transport, rnd: SecureRandom): Map<Int, ByteArray> {
        val partners = if (s.id == 0) (1..s.n).toList() else listOf(0)
        val keys = HashMap<Int, ByteArray>()
        for (p in partners) {
            val body = ByteArray(64); rnd.nextBytes(body)
            net.send(p, 21, ByteBuffer.allocate(72).putInt(s.id).putInt(p).put(body).array())
            val m = net.recv(p, 21)
            // Общий «ключ» — первые 32 байта сообщения узла Z: ключи обеих сторон равны, как у настоящих протоколов
            keys[p] = if (s.id == 0) body.copyOfRange(0, 32) else m.copyOfRange(8, 40)
        }
        return keys
    }
}
