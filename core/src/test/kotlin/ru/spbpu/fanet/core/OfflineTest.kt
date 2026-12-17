package ru.spbpu.fanet.core

import ru.spbpu.fanet.core.proto.Model
import ru.spbpu.fanet.core.proto.ProtocolKind
import ru.spbpu.fanet.core.protorun.Offline

/**
 * Прогон вычислений без радио: запись выполнений и их повторение узлом без сети.
 * Проверяется: ключи при повторении совпадают с записью (то есть узел прошёл те же вычисления), числа операций
 * узла при повторении — как в модели (для группового и парного точно, для DH — те же отклонения, что в ProtoLoopback),
 * сообщения не считаются (их нет).
 */
object OfflineTest {
    @JvmStatic fun main(args: Array<String>) {
        var ok = true
        for (kind in ProtocolKind.values()) for (n in listOf(1, 2, 4)) for (self in listOf(0, 1)) {
            val p = Offline.prepare(kind, n, self, count = 4)
            var keys = true
            repeat(8) { if (!p.run(it)) keys = false }
            val c = Counters(); Counters.bind(c); Counters.enabled = true
            try { repeat(4) { if (!p.run(it)) keys = false } } finally { Counters.enabled = false }
            val got = c.toMap().mapValues { it.value / 4 }
            val exp = Model.expected(kind, n, self == 0)
            val exact = kind == ProtocolKind.GROUP || kind == ProtocolKind.PAIRWISE || kind == ProtocolKind.PAIRWISE_INV
            val mism = (if (exact) exp.filter { (k, v) -> k != "bits" && k != "msgs" && got[k] != v } else emptyMap()) +
                (if (got["C"] != Model.encodings(kind, n, self == 0)) mapOf("C" to Model.encodings(kind, n, self == 0)) else emptyMap()) +
                (if (got["R"] != Model.randoms(kind, n, self == 0)) mapOf("R(получено ${got["R"]})" to Model.randoms(kind, n, self == 0)) else emptyMap())
            val noMsgs = c.msgs == 0L && c.bits == 0L
            val good = keys && mism.isEmpty() && noMsgs
            ok = ok && good
            println("%-8s n=%-2d узел %s: ключи %s, %s%s".format(kind.name, n, if (self == 0) "Z " else "Y1",
                if (keys) "совпали с записью" else "НЕ СОВПАЛИ",
                if (exact) (if (mism.isEmpty()) "операции = модель" else "операции ≠ модель $mism") else "M = ${got["M"]}, Mp = ${got["Mp"]}",
                if (noMsgs) "" else ", ЕСТЬ СООБЩЕНИЯ"))
        }
        println(if (ok) "OFFLINE TEST OK" else "OFFLINE TEST FAILED")
        if (!ok) kotlin.system.exitProcess(1)
    }
}
