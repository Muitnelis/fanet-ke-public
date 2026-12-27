package ru.spbpu.fanet.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import ru.spbpu.fanet.core.Counters
import ru.spbpu.fanet.core.Fe
import ru.spbpu.fanet.core.P256
import ru.spbpu.fanet.core.meter.CalBlock
import ru.spbpu.fanet.core.meter.CpuCalibration
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** Остановка замера при нарушении условий. */
class Abort(msg: String) : Exception(msg)
/** Калибровка только процессора закончена. */
class Done : Exception()

/** Общее состояние калибровки: журнал для экрана и готовые файлы отчёта. */
object CalState {
    val log = StringBuffer()
    @Volatile var running = false
    /** Вид текущей калибровки: cpu — процессор, net — сеть. */
    @Volatile var kind = "cpu"
    /** Остановка замера кнопкой «Остановить замер». */
    @Volatile var cancel = false
    @Volatile var files: List<java.io.File> = emptyList()
    @Volatile var listener: ((String) -> Unit)? = null
    /** Номер телефона, выданный программой ноутбука при подключении; null — не подключён. */
    @Volatile var peerId: Int? = null
    /** Когда, по оценке, кончится калибровка или стенд (SystemClock.elapsedRealtime, мс); null — оценки нет. */
    @Volatile var etaEnd: Long? = null
    /** Куда ещё передавать оценку (ноутбук: строка «~~eta N» в журнал телефона). */
    @Volatile var etaSink: ((String) -> Unit)? = null
    /** Оценка: осталось sec секунд — на экран телефона и ноутбуку. */
    fun eta(sec: Double) {
        etaEnd = android.os.SystemClock.elapsedRealtime() + (maxOf(0.0, sec) * 1000).toLong()
        try { etaSink?.invoke("~~eta %.0f".format(java.util.Locale.US, maxOf(0.0, sec))) } catch (_: Exception) {}
    }
    fun add(s: String) { log.append(s).append('\n'); listener?.invoke(s) }
}

/**
 * Калибровка (процессора или сети) в сервисе с блокировкой сна процессора. Экран должен оставаться
 * включённым: с выключенным экраном система может заморозить процесс, а частота процессора при выключенном
 * экране ниже (другой режим, другие e_M).
 * Сервис обычный, без уведомления: сворачивание приложения или погасший экран приводят
 * к остановке замера (проверка пауз опроса). Схема блоков — см. CpuCalibration и NetCalibration.
 *
 * Процессор и операции (run): прогрев 4 с → пауза 40 с (последние 30 с — тест шума) → 4 цикла по 12 блоков (см. cpuCycles)
 * по 15 с (до 8, если точность недостаточна) → простой 15 с. Итого 13 мин (до 25 мин).
 * Процессор, операции и сеть за одну сессию — runBoth.
 */
class CalibrationService : Service() {
    companion object {
        const val SETTLE_SEC = 40       // Пауза после прогрева; последние NOISE_SEC с — тест шума
        const val BLOCK_SEC = 15
        const val CYCLES = 4
        const val MAX_CYCLES = 8
        /** E_M чередованием — пар «простой — умножения» и длина блока, с. */
        const val LOCK_PAIRS = 10
        const val LOCK_SEC = 8
        /** Кругов «простой — часть DH» по каждой части DH в калибровке процессора. */
        const val DH_ROUNDS = 4
        /** σ_прот — добавочные круги потока протокола, пока его стандартная ошибка больше 10 %. */
        const val RADIO_RSE_PROT = 0.10
        /** Круги чередования радиомодуля и погрешности, при которых можно остановиться. */
        // 4 обязательных круга
        const val RADIO_MIN = 4
        const val RADIO_MAX = 10
        /** Цена бита на приём и на отправку уточняется не дольше этого числа кругов. */
        const val RHO_ROUNDS = 6
        const val ACT_ROUNDS = 10
        const val RADIO_RSE_SUM = 0.07
        const val RADIO_RSE_RHO = 0.10
        /** Блок калибровки процессора, с (переходный процесс — первые 3 с — не учитывается). */
        const val CPU_BLOCK_SEC = 12
        /** Малые операции (хэши, AES, KE, кодирование, ПДСЧ) и вспышки — в первых OPS_CYCLES циклах, блок OPS_SEC с. */
        const val OPS_CYCLES = 2
        const val OPS_SEC = 10
        /** Целевая стандартная ошибка e_M; быстрая калибровка — до fixed + FAST_EXTRA циклов. */
        const val TARGET_EM = 0.05
        const val FAST_EXTRA = 5
        const val NOISE_SEC = 30
        const val NET_SETTLE_SEC = 60
        const val NET_CYCLES = 3
        const val NET_MAX_CYCLES = 5

        /**
         * Запуск сервиса калибровки (обычного, без уведомления). Запускается из открытого приложения;
         * если приложение свернуть или экран погаснет, система приостановит процесс — замер
         * остановится по проверке пауз опроса, так и задумано: экран должен оставаться включённым.
         */
        fun start(ctx: Context, kind: String) {
            ctx.startService(Intent(ctx, CalibrationService::class.java).putExtra("kind", kind))
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null
    private var wifiLocks: List<android.net.wifi.WifiManager.WifiLock> = emptyList()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (CalState.running) return START_NOT_STICKY
        CalState.kind = intent?.getStringExtra("kind") ?: "cpu"
        DevName.load(this)
        CalState.running = true; CalState.cancel = false; CalState.peerId = null; CalState.etaEnd = null; CalState.etaSink = null; CalState.files = emptyList(); CalState.log.setLength(0)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fanetke:calibration").apply { acquire(150 * 60 * 1000L) }
        wifiLocks = acquireWifiLocks(this)
        thread(name = "calibration") {
            try {
                when {
                    // Всё — через программу ноутбука; процессор и радиомодуль — по отдельности или вместе
                    CalState.kind == "cpu" -> runFast(cpu = true, radio = false)
                    CalState.kind == "radio" -> runFast(cpu = false, radio = true)
                    CalState.kind == "pact" -> { actOnly = true; try { runFast(cpu = false, radio = true) } finally { actOnly = false } }
                    CalState.kind == "stand" -> runStand()
                    CalState.kind == "fast" -> runFast(cpu = true, radio = true)
                    CalState.kind == "send" -> runSend()
                    // «Вычисления без радио» с заданным n
                    CalState.kind.startsWith("offline:") -> runOffline(CalState.kind.removePrefix("offline:").split(',').mapNotNull { it.trim().toIntOrNull() }.ifEmpty { listOf(2) })
                    else -> CalState.add("Неизвестный режим: ${CalState.kind}")
                }
            } catch (t: Throwable) { CalState.add("Ошибка: $t") }
            finally {
                CalState.etaEnd = null; CalState.etaSink = null
                CalState.running = false; CalState.peerId = null
                CalState.add("")                                  // Экран обновляет кнопки и убирает номер
                wakeLock?.let { if (it.isHeld) it.release() }
                for (w in wifiLocks) try { if (w.isHeld) w.release() } catch (_: Exception) {}
                KeepAwake.stop()
                wifiLocks = emptyList()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /** 0 — простой, 1 — умножения, 2 — сложения, 3 — умножения P-256; 4–9 — операции: см. LOAD_MODES. */
    @Volatile private var mode = 0
    private val ops = AtomicLong(0)
    /** Суммарное время вспышек умножений (режим 11), нс. */
    private val cpuBurstNs = AtomicLong(0)

    /**
     * Опрос BatteryManager каждые 100 мс с проверками условий. counters — счётчики работы для показания
     * (процессор: c1 = операции; сеть: c1, c2 = байты, c3 = сообщения); в общей сессии меняются по ходу.
     */
    private inner class Session(val probe: BatteryProbe, var counters: () -> LongArray, val extra: () -> Unit = {}) {
        val samples = ArrayList<BatteryProbe.Sample>()
        val t0 = SystemClock.elapsedRealtime()
        private var k = 0
        /** Показание без проверки паузы — после известной долгой подготовки вне блоков (настройка потоков протокола
         *  до 1024 партнёров — около 4 с, иначе проверка пауз опроса останавливает замер). */
        fun resync(phase: String) { samples.add(probe.sample(phase, withBattery = false)) }
        fun pollUntil(tEnd: Long, phase: String, until: (() -> Boolean)? = null) {
            while (SystemClock.elapsedRealtime() < tEnd) {
                if (until?.invoke() == true) break
                val c = counters()
                val smp = probe.sample(phase, withBattery = k % 10 == 0, c1 = c.getOrNull(0), c2 = c.getOrNull(1), c3 = c.getOrNull(2))
                val prev = samples.lastOrNull()
                samples.add(smp)
                k++
                // Выключенный экран: на части прошивок процесс замораживается даже с блокировкой сна,
                // а частота процессора меняется — это другой режим работы.
                if (!smp.interactive) throw Abort("экран выключился")
                if (prev != null && smp.tMs - prev.tMs > 2000)
                    throw Abort("система приостановила приложение на %.0f с".format((smp.tMs - prev.tMs) / 1000.0))
                if (smp.plugged == true) throw Abort("подключено зарядное устройство")
                if (CalState.cancel) throw Abort("остановлено кнопкой «Остановить замер»")
                extra()
                val wait = t0 + 100L * k - SystemClock.elapsedRealtime()
                if (wait > 0) SystemClock.sleep(wait)
            }
        }
        /**
         * расчёт по ходу замера — в отдельном потоке, показания снимаются как обычно. Расчёт калибровки по всем
         * блокам на медленном телефоне идёт дольше 2 с, а без показаний 2 с замер останавливался («система приостановила
         * приложение»).
         */
        fun <T> compute(phase: String, f: () -> T): T {
            val res = java.util.concurrent.atomic.AtomicReference<Any?>(null); val done = java.util.concurrent.atomic.AtomicBoolean(false)
            val t = Thread({ try { res.set(f()) } catch (e: Throwable) { res.set(e) } finally { done.set(true) } }, "calc")
            t.start()
            while (!done.get()) pollUntil(SystemClock.elapsedRealtime() + 200, phase) { done.get() }
            val r = res.get()
            if (r is Throwable) throw r
            @Suppress("UNCHECKED_CAST") return r as T
        }
        fun csv(from: Long = Long.MIN_VALUE, to: Long = Long.MAX_VALUE, list: List<BatteryProbe.Sample> = samples): String {
            val csv = StringBuilder().append(BatteryProbe.CSV_HEADER).append('\n')
            for (s in list) if (s.tMs in from..to) csv.append(BatteryProbe.csv(s)).append('\n')
            return csv.toString()
        }
        fun meter(from: Long = Long.MIN_VALUE, to: Long = Long.MAX_VALUE) =
            samples.filter { it.tMs in from..to }.map { BatteryProbe.toMeter(it) }
        /**
         * Пауза перед замером; шум простоя — по последним NOISE_SEC с паузы.
         */
        fun pause(sec: Int, line: (String) -> Unit, net: Boolean): String {
            line("Пауза $sec с (последние $NOISE_SEC с — тест шума простоя)")
            pollUntil(SystemClock.elapsedRealtime() + (sec - NOISE_SEC) * 1000L, "settle")
            pollUntil(SystemClock.elapsedRealtime() + NOISE_SEC * 1000L, "noise")
            return noiseVerdict(samples, net).also(line)
        }
    }

    /** Рабочий поток калибровки процессора: выполняет операции текущего режима (mode) и считает их. */
    /** Рабочий поток калибровки процессора: выполняет операции текущего режима (mode) и считает их. только одно ядро. */
    private fun startCpuLoad(): () -> Unit = startCpuLoad1()

    private fun startCpuLoad1(): () -> Unit {
        val rnd = SecureRandom(); val x = Fe.random(rnd); val y = Fe.random(rnd)
        val px = P256.fromBig(java.math.BigInteger(255, rnd)); val py = P256.fromBig(java.math.BigInteger(255, rnd))
        // Операции: входы — как в протоколах (32 байта для хэшей — одна функция сжатия, блок AES 16 байт)
        val m32 = ByteArray(32).also { rnd.nextBytes(it) }; val blk = ByteArray(16).also { rnd.nextBytes(it) }
        val k16 = ByteArray(16).also { rnd.nextBytes(it) }; val aes = ru.spbpu.fanet.core.Sym.AesKey(k16)
        val encBuf = ByteArray(32); val rndBuf = ByteArray(32)
        // Пустой протокол по записи — так же, как протоколы в прогоне без радио (запись до замера)
        val null1 = ru.spbpu.fanet.core.protorun.Offline.prepareWith(ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE,
            { ru.spbpu.fanet.core.proto.NullProtocol(it) }, 1, 0, 4, rnd)
        val null16 = ru.spbpu.fanet.core.protorun.Offline.prepareWith(ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE,
            { ru.spbpu.fanet.core.proto.NullProtocol(it) }, 16, 0, 4, rnd)
        val xk = ru.spbpu.fanet.core.X25519.clamp(ByteArray(32).also { rnd.nextBytes(it) }); val xu = ru.spbpu.fanet.core.X25519.publicKey(xk)
        // Части DH — входы как в протоколе (сообщение 44 байта у Ed25519, 76 байт у ECDSA)
        val edKp = ru.spbpu.fanet.core.Ed25519.KeyPair(ByteArray(32).also { rnd.nextBytes(it) })
        val edPk = ru.spbpu.fanet.core.Ed25519.PublicKey(edKp.publicKey)
        val edMsg = ByteArray(44).also { rnd.nextBytes(it) }; val edSig = ru.spbpu.fanet.core.Ed25519.sign(edKp, edMsg)
        val pKp = P256.KeyPair(P256.randomScalar(rnd)); val pK = P256.randomScalar(rnd)
        val pMsg = ByteArray(76).also { rnd.nextBytes(it) }; val pSig = P256.sign(pKp, pMsg, rnd)
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        val worker = thread(name = "load") {
            var run = 0
            while (!stop.get()) {
                when (mode) {
                    1 -> { for (k in 0 until 2000) Fe.mul(x, x, y); ops.addAndGet(2000) }
                    2 -> { for (k in 0 until 20000) Fe.add(x, x, y); ops.addAndGet(20000) }
                    3 -> { for (k in 0 until 2000) P256.mul(px, px, py); ops.addAndGet(2000) }
                    4 -> { for (k in 0 until 200) ru.spbpu.fanet.core.Sym.sha256(m32); ops.addAndGet(200) }
                    5 -> { for (k in 0 until 200) ru.spbpu.fanet.core.Sym.sha512(m32); ops.addAndGet(200) }
                    6 -> { for (k in 0 until 200) aes.encryptBlock(blk); ops.addAndGet(200) }
                    7 -> { for (k in 0 until 20) ru.spbpu.fanet.core.Sym.AesKey(k16); ops.addAndGet(20) }
                    8 -> { for (k in 0 until 50) null1.run(run++); ops.addAndGet(50) }
                    10 -> { for (k in 0 until 1000) { Fe.toBytes(x, encBuf); Fe.fromBytes(encBuf) }; ops.addAndGet(2000) }
                    9 -> { for (k in 0 until 5) null16.run(run++); ops.addAndGet(5) }
                    // ПДСЧ: как сеансовые случайные числа протоколов — 32 байта у того же SecureRandom
                    12 -> { for (k in 0 until 200) rnd.nextBytes(rndBuf); ops.addAndGet(200) }
                    // Вспышки: как вычисления узла между сообщениями протокола
                    11 -> { val t0 = System.nanoTime(); for (k in 0 until CpuCalibration.BURST_OPS) Fe.mul(x, x, y)
                        cpuBurstNs.addAndGet(System.nanoTime() - t0); ops.addAndGet(CpuCalibration.BURST_OPS.toLong()); Thread.sleep(CpuCalibration.BURST_PAUSE_MS) }
                    // Вспышки как в протоколе
                    // части DH: скалярное умножение X25519, подпись и проверка Ed25519, P-256, ECDSA
                    18 -> { for (k in 0 until 4) ru.spbpu.fanet.core.X25519.scalarMult(xk, xu); ops.addAndGet(4) }
                    19 -> { for (k in 0 until 4) ru.spbpu.fanet.core.Ed25519.sign(edKp, edMsg); ops.addAndGet(4) }
                    20 -> { for (k in 0 until 2) ru.spbpu.fanet.core.Ed25519.verify(edPk, edMsg, edSig); ops.addAndGet(2) }
                    21 -> { for (k in 0 until 2) P256.toAffine(P256.mulPoint(pK, P256.gx, P256.gy)); ops.addAndGet(2) }
                    22 -> { for (k in 0 until 2) P256.sign(pKp, pMsg, rnd); ops.addAndGet(2) }
                    23 -> { P256.verify(pKp.qx, pKp.qy, pMsg, pSig); ops.addAndGet(1) }
                    else -> Thread.sleep(20)
                }
            }
            if (x[0] == 42L && y[1] == 7L && px[0] == 42L) CalState.add("")
        }
        return { mode = 0; stop.set(true); worker.join() }
    }

    /**
     * Циклы калибровки процессора: «простой — умножения — умножения P-256 — SHA-256 — SHA-512 — простой — сложения —
     * AES — расширение ключа AES — кодирование элемента поля — пустой протокол n = 1 — n = 16» по BLOCK_SEC с (блок P-256 —, операции —:
     * κ по энергии для уточнённой теории, docs/deviations.md), не меньше CYCLES,
     * затем, пока стандартная ошибка e_M больше 10 % или e_A больше 25 %, — до MAX_CYCLES. Последний простой добавляет вызывающий.
     */
    /** Fixed > 0 — быстрая калибровка: fixed циклов и до двух дополнительных, если калибровка не годная или неточная;
     *  иначе CYCLES…MAX_CYCLES до нужной точности. */
    private fun cpuCycles(s: Session, blocks: MutableList<CalBlock>, line: (String) -> Unit, fixed: Int = 0, label: (String) -> Unit) {
        var cycleNo = 0
        val names = mapOf("idle" to "простой", "mul" to "умножения в поле", "add" to "сложения в поле", "mulp" to "умножения в поле P-256",
            CpuCalibration.BURST to "вспышки умножений",
            CpuCalibration.DH_IDLE to "части DH: простой", CpuCalibration.X25 to "скалярное умножение X25519",
            CpuCalibration.ED_SIGN to "подпись Ed25519", CpuCalibration.ED_VER to "проверка подписи Ed25519", CpuCalibration.P_MUL to "скалярное умножение P-256",
            CpuCalibration.P_SIGN to "подпись ECDSA P-256", CpuCalibration.P_VER to "проверка подписи ECDSA P-256") + CpuCalibration.OPS
        fun block(kind: String, secs: Int = CPU_BLOCK_SEC) {
            label("~процессор, цикл $cycleNo: ${when (kind) { CpuCalibration.LOCK_IDLE -> "чередование: простой"; CpuCalibration.LOCK_MUL -> "чередование: умножения"
                else -> names[kind] ?: kind }}, $secs с")
            mode = when (kind) { "mul", CpuCalibration.LOCK_MUL -> 1; "add" -> 2; "mulp" -> 3; "h256" -> 4; "h512" -> 5; "aes" -> 6; "ke" -> 7; "null1" -> 8; "null16" -> 9; "enc" -> 10
                CpuCalibration.BURST -> 11; "rng" -> 12; CpuCalibration.X25 -> 18; CpuCalibration.ED_SIGN -> 19; CpuCalibration.ED_VER -> 20; CpuCalibration.P_MUL -> 21; CpuCalibration.P_SIGN -> 22; CpuCalibration.P_VER -> 23; else -> 0 }
            val ops0 = ops.get(); val bn0 = cpuBurstNs.get(); val b0 = SystemClock.elapsedRealtime()
            s.pollUntil(b0 + secs * 1000L, kind)
            val b1 = SystemClock.elapsedRealtime(); val n = ops.get() - ops0
            mode = 0
            val busy = (cpuBurstNs.get() - bn0) / 1_000_000
            val burst = kind == CpuCalibration.BURST
            blocks.add(CalBlock(kind, b0, b1, if (kind == "idle" || kind == CpuCalibration.LOCK_IDLE) 0 else n, busyMs = if (burst) busy else 0))
            val sec = (b1 - b0) / 1000.0
            label("  ${names[kind] ?: kind}, %.0f с".format(sec) + if (kind == "idle" || kind == CpuCalibration.LOCK_IDLE || kind == CpuCalibration.DH_IDLE) "" else if (burst && busy > 0)
                ": %.4g операций в секунду во вспышках".format(n * 1000.0 / busy) else ": %.4g операций в секунду".format(n / sec))
        }
        // E_M чередованием «простой — умножения» по LOCK_SEC с — медленный фон шумного телефона вычитается
        opsSkipped = opsSaved() != null && !opsForce()
        opsSaved()?.let { (d, _) -> if (opsSkipped) line("Малые операции (SHA, AES, расширение ключа, кодирование, ПДСЧ) — из калибровки от $d, не мерятся (≈ −2 мин)") }
        line("Чередование «простой — умножения»: $LOCK_PAIRS пар по $LOCK_SEC с")
        label("Процессор: чередование «простой — умножения» ($LOCK_PAIRS пар по $LOCK_SEC с)")
        CalState.eta(cpuPlan(0, fixed) + afterCpuSec)
        for (k in 0 until LOCK_PAIRS) { block(CpuCalibration.LOCK_IDLE, LOCK_SEC); block(CpuCalibration.LOCK_MUL, LOCK_SEC) }
        block(CpuCalibration.LOCK_IDLE, LOCK_SEC)
        // части DH — вычисления пары DH в модели (сумма частей)
        run {
            line("Части DH (X25519, Ed25519, умножение точки P-256, ECDSA) — $DH_ROUNDS кругов по $LOCK_SEC с")
            label("Процессор: части DH ($DH_ROUNDS кругов)")
            for (k in 0 until DH_ROUNDS) for (kind in CpuCalibration.DH_KINDS) { block(CpuCalibration.DH_IDLE, LOCK_SEC); block(kind, LOCK_SEC) }
            block(CpuCalibration.DH_IDLE, LOCK_SEC)
        }
        var c = 0
        val maxC = if (fixed > 0) fixed + FAST_EXTRA else MAX_CYCLES
        var need: Set<String>? = null
        while (true) {
            c++
            cycleNo = c
            CalState.eta(cpuPlan(c, fixed) + afterCpuSec)
            val l = if (fixed > 0) (if (c <= fixed) "Процессор: цикл $c из $fixed" else "Процессор: цикл $c (дополнительный, не больше $maxC)") else if (c <= CYCLES) "Процессор: цикл $c из $CYCLES" else "Процессор: цикл $c (уточнение, не больше $MAX_CYCLES)"
            line(l); label(l)
            // В каждом цикле — то, что заметно в энергии протоколов: умножения (2²⁵⁵ − 19 и P-256), сложения,
            // расходы программы (пустой протокол). SHA-256, SHA-512, AES, расширение ключа, кодирование и ПДСЧ — меньше 1 %
            // энергии любого протокола (docs/energy_shares.md) — и вспышки (множитель времени) — только в первых двух циклах.
            // Первые циклы — полные; добавочные — только блоки неточных параметров (need), каждый замер отбраковывается
            // сам по себе (CpuCalibration: e_M и e_A цикла отдельно, P-256, операции, пустой протокол — своим отсевом).
            // Умножения и сложения — в каждом цикле: по ним анализ находит цикл (и время умножения t_M).
            val full = need == null
            val nullWanted = !opsSkipped || opsSaved()?.second?.none { it.startsWith("ν₀") } == true
            if (!full && "lock" in need!!) { repeat(2) { block(CpuCalibration.LOCK_IDLE, LOCK_SEC); block(CpuCalibration.LOCK_MUL, LOCK_SEC) }; block(CpuCalibration.LOCK_IDLE, LOCK_SEC) }
            block("idle"); block("mul")
            if (full || "mulp" in need!!) block("mulp")
            if ((full && c <= OPS_CYCLES || !full && "ops" in need!!) && !opsSkipped) for (k in listOf("h256", "h512", "aes", "ke", "enc", "rng")) block(k, OPS_SEC)
            // Пустой протокол (ν₀, ν — нужны только прогону «без радио») — один раз на телефон, как малые операции
            block("idle"); block("add")
            if (nullWanted && (full || "null" in need!!)) { block("null1"); block("null16") }
            if (full && c <= OPS_CYCLES || !full && "burst" in need!!) block(CpuCalibration.BURST)
            val first = if (fixed > 0) fixed else CYCLES
            if (c >= first) {
                if (c >= maxC) break
                val snap = s.meter(blocks.first().t0); val bl = ArrayList(blocks)
                val probeCal = s.compute("probe") { CpuCalibration(snap, bl) }
                // Стоп — когда все параметры точны (CpuCalibration.needs: e_M ≤ 5 %, не меньше 4 годных сложений и e_A ≤ 25 %,
                // P-256 ≤ 10 %, операции и пустой протокол ≤ 20 %, вспышки — не меньше двух), а не «4 годных цикла целиком»
                val nd = probeCal.needs(!opsSkipped, nullWanted, TARGET_EM)
                if (probeCal.valid && nd.isEmpty()) break
                need = nd.ifEmpty { setOf("add") }
                val names2 = mapOf("lock" to "e_M (чередование)", "add" to "сложения", "mulp" to "умножения P-256", "ops" to "малые операции",
                    "null" to "пустой протокол", "burst" to "вспышки")
                line("Калибровка процессора: " + (if (probeCal.eMrse != null) "e_M ${ru.spbpu.fanet.core.meter.MdReport.pct(probeCal.eMrse)}" else "e_M не определена") +
                    (if (!probeCal.valid) ", не годная" else "") + " — добавляю цикл только для: " + need!!.joinToString { names2[it] ?: it })
            }
        }
    }

    /** Сколько ещё секунд займёт калибровка процессора с цикла c (0 — до чередования) при fixed циклах. */
    private fun cpuPlan(c: Int, fixed: Int): Double {
        val first = if (fixed > 0) fixed else CYCLES
        val left = maxOf(first - maxOf(c, 1) + 1, 1)
        val cyc = (if (opsSkipped && opsSaved()?.second?.any { it.startsWith("ν₀") } == true) 5.0 else 7.0) * CPU_BLOCK_SEC
        val opsLeft = (maxOf(c, 1)..maxOf(c, 1) + left - 1).count { it <= OPS_CYCLES } * ((if (opsSkipped) 0.0 else 6.0 * OPS_SEC) + CPU_BLOCK_SEC)
        val lock = if (c == 0) (2 * LOCK_PAIRS + 1) * LOCK_SEC.toDouble() + (2 * CpuCalibration.DH_KINDS.size * DH_ROUNDS + 1) * LOCK_SEC.toDouble() else 0.0
        return lock + left * cyc + opsLeft + CPU_BLOCK_SEC + 10
    }

    /** Оценка оставшегося времени после калибровки процессора (радиомодуль в «оба»), с. */
    @Volatile private var afterCpuSec = 0.0

    /** Работа программы на сообщение: обмен через сетевой стек телефона по петле, ≈ 6 с, вне блоков замера. */
    /**
     * замер идёт в отдельном потоке, а показания батареи снимаются как обычно — иначе пауза в показаниях
     * (замер до 15 с) останавливала калибровку («система приостановила приложение»).
     */
    private fun measureMsgCost(s: Session, cal: CpuCalibration, line: (String) -> Unit) {
        val res = java.util.concurrent.atomic.AtomicReference<Any?>(null)
        val t = Thread({ res.set(try { ru.spbpu.fanet.core.protorun.MsgCost.measure() } catch (e: Throwable) { e }) }, "msgcost")
        t.start()
        val end = SystemClock.elapsedRealtime() + 30_000
        while (t.isAlive && SystemClock.elapsedRealtime() < end) s.pollUntil(minOf(SystemClock.elapsedRealtime() + 500, end), "msgcost")
        when (val r = res.get()) {
            is ru.spbpu.fanet.core.protorun.MsgCost.Result -> cal.msgCost = r.perMsgSec to r.runs
            is Throwable -> line("Работа программы на сообщение: не измерена (${r.message ?: r.javaClass.simpleName})")
            else -> line("Работа программы на сообщение: не измерена (нет ответа за 30 с)")
        }
    }

    private fun idleBlock(s: Session, blocks: MutableList<CalBlock>) {
        mode = 0
        val b0 = SystemClock.elapsedRealtime()
        s.pollUntil(b0 + BLOCK_SEC * 1000L, "idle")
        blocks.add(CalBlock("idle", b0, SystemClock.elapsedRealtime()))
    }

    private fun header(what: String, net: Boolean, line: (String) -> Unit, probe: BatteryProbe, detail: (String) -> Unit = line) {
        line("FANET KE, $what, версия ${MainActivity.APP_VERSION}, " +
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()))
        line("Устройство: ${DevName.full} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
        // Номер телефона — для постоянных параметров на ноутбуке (папка phone_params)
        line("Номер телефона: ${phoneId()}")
        line(wifiPsLine())
        if (!net || what.contains("процессор")) line("Аппаратное умножение слов: ${if (Fe.hasMultiplyHigh) "да" else "нет, переносимый вариант"}")
        if (probe.isPlugged()) line("ВНИМАНИЕ: подключено зарядное устройство — калибровка будет недействительна.")
        conditions(Conditions.check(this, net, if (net) localIp() else null), line, detail)
    }

    /** Номер телефона (ANDROID_ID — постоянный для приложения на этом телефоне). */
    private fun phoneId(): String = try {
        android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ANDROID_ID)?.takeIf { it.isNotBlank() } ?: "нет"
    } catch (_: Exception) { "нет" }

    /**
     * κ малых операций (SHA-256, SHA-512, AES, расширение ключа, кодирование, ПДСЧ) мерятся один раз на телефон:
     * у одного телефона они почти не меняются (разброс между калибровками — в пределах шума измерителя), а в энергии любого протокола их меньше 1 %. Строки сохраняются на телефоне и в папке phone_params
     * ноутбука; заново — если сохранённых нет или включено «Измерить операции заново».
     */
    private var opsSkipped = false
    private fun opsSaved(): Pair<String, List<String>>? {
        val p = getSharedPreferences("fanetke", 0)
        val ls = p.getString("ops_lines", null)?.lines()?.filter { it.isNotBlank() } ?: return null
        return if (ls.size >= 4) (p.getString("ops_date", "") ?: "") to ls else null
    }
    /** Измерить малые операции заново, даже если они сохранены. */
    private fun opsForce() = getSharedPreferences("fanetke", 0).getBoolean("ops_force", false)
    /** Итог калибровки процессора: при пропуске операций — с сохранёнными строками κ; при замере — запомнить их. */
    private fun withOps(cal: CpuCalibration, summary: String): String {
        if (opsSkipped) {
            var (date, ls) = opsSaved() ?: return summary
            // ν₀, ν измерены в этот раз (сохранённых не было) — дописать к сохранённым
            val nu = ru.spbpu.fanet.core.netcal.PhoneParams.measuredOps(summary).filter { it.startsWith("ν₀") }
            if (nu.isNotEmpty() && ls.none { it.startsWith("ν₀") } && cal.valid) {
                ls = ls + nu
                getSharedPreferences("fanetke", 0).edit().putString("ops_lines", ls.joinToString("\n")).apply()
                return summary.trimEnd() + "\nОперации — из калибровки этого телефона от $date:\n" +
                    ls.filter { !it.startsWith("ν₀") }.joinToString("\n") { "$it [сохранено $date]" } + "\n"
            }
            return summary.trimEnd() + "\nОперации — из калибровки этого телефона от $date (мерятся один раз; заново — «Измерить операции заново»):\n" +
                ls.joinToString("\n") { "$it [сохранено $date]" } + "\n"
        }
        val ls = ru.spbpu.fanet.core.netcal.PhoneParams.measuredOps(summary)
        if (cal.valid && ls.count { it.startsWith("κ_") } >= 4)
            getSharedPreferences("fanetke", 0).edit().putString("ops_lines", ls.joinToString("\n"))
                .putString("ops_date", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()))
                .putBoolean("ops_force", false).apply()
        return summary
    }

    private fun saveEm(cal: CpuCalibration) {
        // E_M годной калибровки сохраняется для расчёта ρ и σ в калибровке сети
        if (cal.valid && cal.precisionOk && cal.eM != null)
            getSharedPreferences("fanetke", 0).edit().putString("eM_J", cal.eM.toString())
                .putString("eM_time", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())).apply()
    }

    private fun cpuBlocksCsv(blocks: List<CalBlock>, cal: CpuCalibration): String {
        val bcsv = StringBuilder("kind,t0_ms,t1_ms,ops,power_W,busy_ms\n")
        blocks.forEachIndexed { i, b -> bcsv.append("${b.kind},${b.t0},${b.t1},${b.ops},${cal.blockPower[i] ?: ""},${b.busyMs}\n") }
        return bcsv.toString()
    }


    private val netNames = mapOf("idle" to "простой", "send" to "передача на ноутбук", "recv" to "приём с ноутбука",
        "msgburst" to "пакеты по ${ru.spbpu.fanet.core.netcal.NetCalPhone.BURST} сообщения", "msg20" to "20 обменов в секунду", "msg10" to "10 обменов в секунду", "msg5" to "5 обменов в секунду",
        "msg2" to "2 обмена в секунду")

    /**
     * Шум простоя по фазе «noise»: СКО мощности 3-секундных окон. Пороги — по калибровкам телефонов (docs/phones):
     * σ₃ ≈ 0,013–0,018 Вт — цена сообщения с погрешностью около 1 %; σ₃ ≈ 0,04–0,06 Вт — 25–50 %; σ₃ > 0,1 Вт — около 50 %.
     */
    internal fun noiseVerdict(samples: List<BatteryProbe.Sample>, net: Boolean): String {
        val ns = samples.filter { it.phase == "noise" }.map { BatteryProbe.toMeter(it) }
        if (ns.size < 30) return "Тест шума: мало данных"
        val ps = ru.spbpu.fanet.core.meter.PowerSeries(ns)
        val w = ArrayList<Double>(); var t = ns.first().tMs
        while (t + 3000 <= ns.last().tMs) { ps.power(t, t + 3000)?.let { w.add(it) }; t += 3000 }
        if (w.size < 3) return "Тест шума: мало данных"
        // Шум — устойчивая оценка: остатки после линейного тренда (медленный дрейф — не шум),
        // 1,4826·MAD остатков (одиночный всплеск не делает весь простой «шумным»); всплески — отдельно.
        val m = w.average()
        val xs = w.indices.map { it.toDouble() }; val mx = xs.average()
        val k = xs.indices.sumOf { (xs[it] - mx) * (w[it] - m) } / xs.sumOf { (it - mx) * (it - mx) }
        val res = w.indices.map { w[it] - (m + k * (xs[it] - mx)) }
        fun med(x: List<Double>) = x.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }
        val rm = med(res); val sd = 1.4826 * med(res.map { Math.abs(it - rm) })
        val bursts = res.count { Math.abs(it - rm) > maxOf(4 * sd, 0.05) }
        val head = "Тест шума: простой %.2f Вт, шум ±%.3f Вт".format(m, sd) +
            (if (bursts > 0) ", всплесков: $bursts" else "") + " — "
        return head + when {
            sd <= 0.025 -> "тихо" + if (net) ", все величины, включая редкий обмен, измерятся" else ""
            sd <= 0.06 -> "умеренно" + if (net) ": e_бит и частый обмен измерятся, редкий обмен (2/с) — вряд ли точно" else ""
            else -> "ШУМНО: точность будет низкой. Можно остановить замер, улучшить условия (режим полёта, " +
                "перезагрузка, автосинхронизация) и начать заново"
        }
    }

    /** IPv4-адрес телефона в локальной сети (Wi-Fi или точка доступа). */
    internal fun localIp(): String? = try {
        java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
            .flatMap { java.util.Collections.list(it.inetAddresses) }
            .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (e: Exception) { null }

    /** Ожидание ноутбука (до 5 мин, с проверкой кнопки «Остановить»); принимает и проверяет приветствие. */
    private fun <T> waitPeer(line: (String) -> Unit, howto: List<String>, accept: (java.net.ServerSocket) -> T): T? {
        val ip = localIp()
        if (ip == null) { line("\nТелефон не подключён к сети Wi-Fi. Подключите телефон и ноутбук к одной сети и повторите."); return null }
        val server = java.net.ServerSocket()
        try {
            server.reuseAddress = true
            server.bind(java.net.InetSocketAddress(ru.spbpu.fanet.core.netcal.NetCal.PORT))
            line("\nIP телефона: $ip. На ноутбуке: " + howto.joinToString(" или ") { it.replace("IP", ip) })
            line("Ожидание ноутбука (до 5 мин)…")
            for (sec in 0 until 300) {
                if (CalState.cancel) { line("Остановлено кнопкой «Остановить замер»."); return null }
                try { return accept(server) } catch (e: java.net.SocketTimeoutException) { }
            }
            line("Ноутбук не подключился за 5 минут. Проверьте, что устройства в одной сети, и повторите.")
            return null
        } catch (e: Exception) { line("Ошибка подключения: $e"); return null }
        finally { try { server.close() } catch (_: Exception) {} }
    }

    private val netHowto = listOf("java -jar fanet-peer.jar IP")

    /** IP ноутбука с главного экрана; пусто — прежний порядок: ноутбук подключается к телефону. */
    private fun laptopIp(): String? = getSharedPreferences("fanetke", 0).getString("laptop_ip", null)?.trim()?.takeIf { it.isNotEmpty() }

    private fun waitNetPeer(line: (String) -> Unit) =
        dialLaptop(line, "C")?.let { ru.spbpu.fanet.core.netcal.NetCalPhone(it) }

    /** Заряд аккумулятора сейчас, %. */
    internal fun batteryNow(): Int? = try {
        (getSystemService(BATTERY_SERVICE) as android.os.BatteryManager).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    } catch (_: Exception) { null }

    /** Заряд на последней калибровке процессора (по её отчёту), %. */
    private fun batteryAtCalibration(): Int? = try {
        Reports.all(this).filter { it.name.startsWith("cpu_") && it.name.endsWith(".md") }.maxByOrNull { it.name }
            ?.let { ru.spbpu.fanet.core.netcal.Hub.chargeIn(it.readText()) }
    } catch (_: Exception) { null }

    /**
     * Подключение к программе ноутбука: телефон сам подключается по IP с главного экрана и
     * первым кадром Q сообщает режим (C — калибровка или прогон, Z — ведущий стенда, Y — участник), число телефонов
     * стенда (у ведущего), заряд сейчас и на калибровке, модель. Повторяет попытки до 5 мин (программа ещё не запущена).
     */
    private fun dialLaptop(line: (String) -> Unit, role: String): java.net.Socket? {
        val ip = laptopIp()
        if (ip == null) { line("Не задан IP ноутбука — введите его вверху главного экрана."); return null }
        if (localIp() == null) { line("\nТелефон не подключён к сети Wi-Fi. Подключите телефон и ноутбук к одной сети и повторите."); return null }
        // Калибровка сообщает, что калибруется (cpu, radio, fast — оба); стенд — «S», роль назначает ноутбук
        val q = listOfNotNull(role, if (role == "C") "cal=${CalState.kind}" else null, batteryNow()?.let { "bat=$it" }, batteryAtCalibration()?.let { "calbat=$it" },
            "${DevName.full}").joinToString(" ")
        line("\nПодключение к ноутбуку $ip (на ноутбуке запущена программа fanet-peer.jar)…")
        val until = SystemClock.elapsedRealtime() + 5 * 60_000L
        var reported = false
        while (SystemClock.elapsedRealtime() < until) {
            if (CalState.cancel) { line("Остановлено кнопкой «Остановить замер»."); return null }
            val sock = java.net.Socket()
            try {
                sock.connect(java.net.InetSocketAddress(ip, ru.spbpu.fanet.core.netcal.NetCal.PORT), 5000)
                sock.soTimeout = 15_000; sock.tcpNoDelay = true
                val out = java.io.DataOutputStream(sock.getOutputStream())
                ru.spbpu.fanet.core.netcal.NetCal.writeFrame(out, 'Q', q.toByteArray(Charsets.UTF_8)); out.flush()
                val inp = java.io.DataInputStream(sock.getInputStream())
                val t = inp.readUnsignedByte().toChar(); val len = inp.readInt()
                require(len in 0..4096) { "неизвестная программа на ноутбуке" }
                val b = ByteArray(len); inp.readFully(b)
                if (t == 'L') { line("Ноутбук отклонил подключение: ${String(b, Charsets.UTF_8)}"); sock.close(); return null }
                val hello = String(b, Charsets.UTF_8)
                require(t == 'H' && hello.startsWith(ru.spbpu.fanet.core.netcal.NetCal.HELLO)) { "неизвестная версия программы на ноутбуке" }
                // Номер телефона на ноутбуке — крупно на экране телефона и в окне программы
                CalState.peerId = Regex("""id=(\d+)""").find(hello)?.groupValues?.get(1)?.toIntOrNull()
                CalState.peerId?.let { line("Номер телефона на ноутбуке: №$it") }
                KeepAwake.start(ip)
                line(if (role == "C") "Программа ноутбука ответила." else "Ноутбук подключён. Ожидание остальных телефонов…")
                return sock
            } catch (e: java.io.IOException) {
                try { sock.close() } catch (_: Exception) {}
                if (!reported) { line("Ноутбук пока не отвечает (${e.message}) — повторяю попытки до 5 мин; проверьте IP и что на ноутбуке запущена программа."); reported = true }
                SystemClock.sleep(2000)
            } catch (e: Exception) { try { sock.close() } catch (_: Exception) {}; line("Ошибка подключения: ${e.message}"); return null }
        }
        line("Ноутбук не ответил за 5 минут.")
        return null
    }

    /**
     * Стенд: телефон сам подключается к ноутбуку (IP — из окна выбора режима) и сообщает роль: «Z» — ведущий,
     * «Y» — участник. Повторяет попытки до 5 мин (ноутбук ещё не запущен — «Connection refused»).
     */
    internal fun connectToLaptop(line: (String) -> Unit, role: String): ru.spbpu.fanet.core.protorun.ProtoPhone? =
        dialLaptop(line, role)?.let { ru.spbpu.fanet.core.protorun.ProtoPhone(it) }

    /** Для прогона протоколов: тот же партнёр (fanet-peer.jar). */
    internal fun waitProtoPeer(line: (String) -> Unit, howto: String = "java -jar fanet-peer.jar IP"): ru.spbpu.fanet.core.protorun.ProtoPhone? =
        if (true) connectToLaptop(line, "C") else waitPeer(line, listOf(howto)) { server ->
            server.soTimeout = 1000
            val sock = server.accept()
            sock.soTimeout = 10_000
            val inp = java.io.DataInputStream(sock.getInputStream())
            val t = inp.readUnsignedByte().toChar(); val len = inp.readInt()
            require(t == 'H' && len in 0..256) { "неизвестная программа на ноутбуке" }
            val b = ByteArray(len); inp.readFully(b)
            require(String(b) == ru.spbpu.fanet.core.netcal.NetCal.HELLO) { "неизвестная версия программы на ноутбуке" }
            ru.spbpu.fanet.core.protorun.ProtoPhone(sock)
        }







    /**
     * Калибровка радиомодуля чередованием «простой — поток обменов» по LOCK_SEC с (как e_M процессора). Wi-Fi не
     * засыпает (KeepAwake раз в 40 мс — как фоновый трафик FANET: Hello OLSR, heartbeat и телеметрия MAVLink).
     * В каждом круге — потоки обменов (72 Б подряд, 8 КБ подряд, 4 × 72 Б без ожидания ответа, ответ через 20 и 300 мс,
     * цена бита на приём и отправку), потоки протокола (парный с 1–1024 партнёрами, групповой с 1–16), каждый между простоями; порядок потоков перемешан по-своему на каждом
     * телефоне. Не меньше RADIO_MIN кругов, затем — пока погрешность обмена 72 Б больше 7 % или ρ больше 10 %, до RADIO_MAX.
     */
    private fun radioLock(s: Session, ph: ru.spbpu.fanet.core.netcal.NetCalPhone, blocks: MutableList<CalBlock>, eM: Double?, line: (String) -> Unit) {
        // Очередь на ноутбуке — радиомодуль калибруется по одному телефону: несколько потоков сразу делят точку доступа,
        // скорость обменов меняется в разы, погрешность растёт до ±25–30 %
        ph.queueAhead = -1; ph.queueFallback = false; ph.mode = 8
        var lastAhead = -2
        protoStream = true
        while (true) {
            val a = ph.queueAhead
            if (a == 0) break
            if (a != lastAhead && a > 0) {
                lastAhead = a
                line("Радиомодуль: очередь на ноутбуке, впереди телефонов: $a")
                ph.label("~радиомодуль: очередь, впереди $a")
                CalState.eta(a * (radioLockPlan(RADIO_MIN) + 60) + radioLockPlan(RADIO_MIN) + LOCK_SEC + 10)
            }
            s.pollUntil(SystemClock.elapsedRealtime() + 500, "queue")
        }
        ph.mode = 0
        if (ph.queueFallback) { line("Радиомодуль: ноутбук не подтвердил очередь — калибрую без очереди; запускайте телефоны по одному")
            ph.label("Радиомодуль: очередь не подтверждена ноутбуком — без очереди") }
        else line("Радиомодуль: очередь " + (if (lastAhead > 0) "дошла до этого телефона" else "подтверждена ноутбуком, телефон первый"))
        try { radioLockRun(s, ph, blocks, eM, line) } finally { ph.releaseRadio(); auxToClose?.let { try { it.ph.close() } catch (_: Exception) {} }; auxToClose = null; Thread.sleep(200) }
    }

    /** Канал протокола к ноутбуку для потока σ_прот: телефон — узел Z парного протокола (n = 1), ноутбук — партнёр. */
    /** Протоколы по числу партнёров k (1, 2, 4) → (номер настройки на ноутбуке, протокол узла Z). */
    private class ProtoAux(val ph: ru.spbpu.fanet.core.protorun.ProtoPhone, val protos: Map<String, Pair<Int, ru.spbpu.fanet.core.proto.KeyProtocol>>,
                           val net: ru.spbpu.fanet.core.net.Transport) { val rnd = SecureRandom(); @Volatile var failed: String? = null }
    @Volatile private var protoStream = false
    /** Короткая калибровка: только опыт P_акт (обмен с паузой 20 мс с занятым ожиданием и без), ACT_ROUNDS кругов. */
    @Volatile private var actOnly = false
    @Volatile private var auxToClose: ProtoAux? = null

    private fun openProtoAux(line: (String) -> Unit): ProtoAux? {
        val id = CalState.peerId
        return try {
            val sock = dialLaptop({ }, "A") ?: run { line("Поток протокола (σ_прот): ноутбук не поддерживает — без него"); return null }
            CalState.peerId = id
            val pp = ru.spbpu.fanet.core.protorun.ProtoPhone(sock); pp.start()
            // Настройки 1, 2, 3 — парный протокол, телефон узел Z, партнёров 1, 2, 4 (виртуальные узлы ноутбука)
            val kinds = ru.spbpu.fanet.core.proto.ProtocolKind.PAIRWISE
            // И потоки с ответом партнёров-ноутбука через 3 мс (rp:k:72:0:3) — как доставка через ноутбук на стенде
            val protos = HashMap<String, Pair<Int, ru.spbpu.fanet.core.proto.KeyProtocol>>()
            var cfgNo = 0
            for (kind in ru.spbpu.fanet.core.meter.RadioCalibration.PROTO_STREAMS) { cfgNo++
                val p = kind.split(":"); val k = p[1].toInt(); val d = p.getOrNull(4)?.toInt() ?: 0
                protos[kind] = cfgNo to ru.spbpu.fanet.core.proto.createProtocol(kinds, pp.configure(cfgNo, kinds, k, 0, d)) }
            // Групповой протокол, телефон — Z, k партнёров (цена сообщения рассылки)
            val gk = ru.spbpu.fanet.core.proto.ProtocolKind.GROUP
            for (kind in ru.spbpu.fanet.core.meter.RadioCalibration.GROUP_STREAMS) { cfgNo++
                val k = kind.split(":")[1].toInt()
                protos[kind] = cfgNo to ru.spbpu.fanet.core.proto.createProtocol(gk, pp.configure(cfgNo, gk, k, 0, 0)) }
            ProtoAux(pp, protos, pp.transport(0) { false })
        } catch (e: Throwable) { CalState.peerId = id; line("Поток протокола (σ_прот) не открыт: ${e.message} — без него"); null }
    }

    private fun radioLockRun(s: Session, ph: ru.spbpu.fanet.core.netcal.NetCalPhone, blocks: MutableList<CalBlock>, eM: Double?, line: (String) -> Unit) {
        val R = ru.spbpu.fanet.core.meter.RadioCalibration
        // И поток с ответом ноутбука через 20 мс — мощность ожидания ответа
        // поток 4 × 72 Б без ожидания нужен, хотя расчёт σ_п не использует: он отделяет цену сообщения после паузы
        // (σ — так идут сообщения протоколов) от отправки сразу после приёма в потоке 72 Б. Без него σ — среднее двух
        //
        // И поток парного протокола через сеть протокола (второе подключение к ноутбуку, роль «A») — σ_прот
        // потоки протокола — только по галочке «опыт» (модели сейчас не нужны; +≈ 10 мин на телефон)
        val aux = if (actOnly) null else openProtoAux(line).also { auxToClose = it }
        s.resync("setup")
        val protoKinds = R.PROTO_STREAMS
        val streams = if (actOnly) listOf(R.ACT_BASE, R.ACT_SPIN) else
            listOf(R.LOCK_72, R.LOCK_8K, R.LOCK_PIPE, R.LOCK_WAIT, R.LOCK_WAIT_LONG) + R.RHO_STREAMS + (if (aux != null) protoKinds + R.GROUP_STREAMS else emptyList())
        protoStream = aux != null
        val names = mapOf(R.LOCK_72 to "поток 72 Б", R.LOCK_8K to "поток 8 КБ", R.LOCK_PIPE to "поток 4 × 72 Б без ожидания ответа",
            R.LOCK_WAIT to "поток с ответом через 20 мс", R.LOCK_WAIT_LONG to "поток с ответом через 300 мс", R.LOCK_PROTO to "поток протокола (парный, 1 партнёр)",
            R.LOCK_PROTO2 to "поток протокола (парный, 2 партнёра, телефон — Z)", R.LOCK_PROTO4 to "поток протокола (парный, 4 партнёра, телефон — Z)",
            R.LOCK_PROTO_D to "поток протокола (1 партнёр, ответ через 3 мс)", R.LOCK_PROTO2_D to "поток протокола (2 партнёра, ответ через 3 мс)",
            R.LOCK_PROTO8 to "поток протокола (парный, 8 партнёров, телефон — Z)", R.LOCK_PROTO16 to "поток протокола (парный, 16 партнёров, телефон — Z)",
            R.LOCK_PROTO32 to "поток протокола (парный, 32 партнёра, телефон — Z)") +
            R.PROTO_KS.filter { it > 32 }.associate { "rp:$it:72:0" to "поток протокола (парный, $it партнёров, телефон — Z)" } +
            R.GROUP_KS.associate { "rg:$it:0:0" to "поток группового протокола ($it партнёров, телефон — Z)" } +
            mapOf(R.ACT_BASE to "обмен с паузой 20 мс", R.ACT_SPIN to "обмен с паузой 20 мс, занятое ожидание ${R.ACT_US} мкс перед отправкой") +
            R.RHO_STREAMS.associate { k -> val q = k.split(":"); k to ("обмен через ${q[1]} мс" +
                (if (q[5] != "${R.WAIT_BASE}") ", запрос ${q[5]} Б" else "") + (if (q[6] != "${R.WAIT_BASE}") ", ответ ${q[6]} Б" else "")) }
        var round = 0
        var auxBlock = 0
        val maxRounds = RADIO_MAX
        fun waitBlock(b0: Long, kind: String) = s.pollUntil(b0 + LOCK_SEC * 1000L, kind)
        fun protoBlock(kind: String) {
            val a = aux!!
            val kk = kind.split(":")[1].toInt(); val (cfgNo, proto) = a.protos.getValue(kind)
            ph.label("~радиомодуль, круг $round: ${names[kind]}, ${lockSec().toInt()} с")
            val stop = java.util.concurrent.atomic.AtomicBoolean(false)
            val runs = java.util.concurrent.atomic.AtomicLong(); val busy = java.util.concurrent.atomic.AtomicLong()
            // Сообщения узла Z (отправлено + принято; рассылка — одно) — для группового потока
            val msgCount = java.util.concurrent.atomic.AtomicLong()
            val counting = object : ru.spbpu.fanet.core.net.Transport {
                override val self get() = a.net.self
                override fun send(to: Int, type: Int, payload: ByteArray) { msgCount.incrementAndGet(); a.net.send(to, type, payload) }
                override fun broadcast(to: List<Int>, type: Int, payload: ByteArray) { msgCount.incrementAndGet(); a.net.broadcast(to, type, payload) }
                override fun recv(from: Int, type: Int): ByteArray { val r = a.net.recv(from, type); msgCount.incrementAndGet(); return r }
            }
            val bn = ++auxBlock
            val w = thread(name = "proto-stream") {
                val saved = ru.spbpu.fanet.core.Counters.enabled; ru.spbpu.fanet.core.Counters.enabled = false
                try {
                    a.ph.openBlock(bn, cfgNo)
                    var k = 0
                    while (!stop.get()) {
                        val t0 = System.nanoTime()
                        proto.run(ru.spbpu.fanet.core.net.TaggedTransport(counting, ru.spbpu.fanet.core.protorun.ProtoRun.tag(bn, k)), a.rnd)
                        busy.addAndGet(System.nanoTime() - t0); k++; runs.set(k.toLong())
                    }
                    a.ph.endBlock(bn, k)
                } catch (e: Throwable) { a.failed = e.message ?: e.toString() } finally { ru.spbpu.fanet.core.Counters.enabled = saved }
            }
            val b0 = SystemClock.elapsedRealtime()
            waitBlock(b0, kind)
            val b1 = SystemClock.elapsedRealtime()
            // Ожидание конца выполнения — с показаниями: выполнение с сотнями партнёров идёт секунды, а без показаний 2 с
            // замер останавливается («система приостановила приложение»)
            stop.set(true); val jEnd = SystemClock.elapsedRealtime() + 10_000
            while (w.isAlive && SystemClock.elapsedRealtime() < jEnd) s.pollUntil(SystemClock.elapsedRealtime() + 100, kind) { !w.isAlive }
            val n = runs.get()
            blocks.add(CalBlock(kind, b0, b1, ops = n, msgs = if (kind.startsWith(ru.spbpu.fanet.core.meter.RadioCalibration.GROUP_PREFIX)) msgCount.get() else 2 * kk * n, busyMs = busy.get() / 1_000_000))
            ph.label("  ${names[kind]}: %.1f выполнений/с".format(n * 1000.0 / maxOf(b1 - b0, 1)) + (a.failed?.let { " — ошибка: $it" } ?: ""))
        }
        fun waitBlock2(kind: String) {
            ph.label("~радиомодуль, круг $round: ${names[kind]}, ${lockSec().toInt()} с")
            val q = kind.split(":")
            ph.w7Delay = q[1].toLong(); ph.w7Req = q[5].toInt(); ph.w7Rep = q[6].toInt()
            ph.w7PauseMs = q.getOrNull(7)?.toLong() ?: 0L; ph.w7SpinUs = q.getOrNull(8)?.toLong() ?: 0L
            val n0 = ph.bursts.get(); val d0 = ph.burstNs.get(); val tx0 = ph.bytesTx.get(); val rx0 = ph.bytesRx.get(); val m0 = ph.msgs.get()
            ph.stopAfterBurst = false
            ph.mode = 7
            val b0 = SystemClock.elapsedRealtime()
            waitBlock(b0, kind)
            // Блок кончается ровно на конце обмена — целое число циклов
            ph.stopAfterBurst = true
            val lim = SystemClock.elapsedRealtime() + q[1].toLong() + q[4].toLong() + 3000
            while (ph.mode == 7 && SystemClock.elapsedRealtime() < lim) Thread.sleep(1)
            val b1 = SystemClock.elapsedRealtime()
            ph.mode = 0; ph.stopAfterBurst = false
            val n = ph.bursts.get() - n0
            blocks.add(CalBlock(kind, b0, b1, ops = n, bytesTx = ph.bytesTx.get() - tx0, bytesRx = ph.bytesRx.get() - rx0, msgs = ph.msgs.get() - m0,
                busyMs = (ph.burstNs.get() - d0) / 1_000_000))
            ph.label("  ${names[kind]}: %.1f циклов/с".format(n * 1000.0 / maxOf(b1 - b0, 1)))
        }
        fun block(kind: String) {
            if (kind.startsWith(R.WAIT_PREFIX)) { waitBlock2(kind); return }
            if (kind in protoKinds || kind.startsWith(R.GROUP_PREFIX)) { protoBlock(kind); return }
            if (kind == "idle") {
                ph.label("~радиомодуль, круг $round: простой, ${lockSec().toInt()} с")
                ph.mode = 0; val b0 = SystemClock.elapsedRealtime(); waitBlock(b0, "idle")
                blocks.add(CalBlock("idle", b0, SystemClock.elapsedRealtime())); return
            }
            ph.label("~радиомодуль, круг $round: ${names[kind]}, ${lockSec().toInt()} с")
            val p = kind.split(":")
            ph.patK = p[1].toInt(); ph.patSize = p[2].toInt(); ph.patGapMs = p[3].toLong(); ph.patPeriodMs = 0
            val delay = p.getOrNull(4)?.toLong() ?: 0L
            ph.rxGapMs = delay; ph.rxSleepMs = 0
            val n0 = ph.bursts.get(); val d0 = ph.burstNs.get(); val tx0 = ph.bytesTx.get(); val rx0 = ph.bytesRx.get(); val m0 = ph.msgs.get()
            ph.mode = if (delay > 0) 6 else 5
            val b0 = SystemClock.elapsedRealtime()
            waitBlock(b0, kind)
            val b1 = SystemClock.elapsedRealtime()
            ph.mode = 0
            val n = ph.bursts.get() - n0
            blocks.add(CalBlock(kind, b0, b1, ops = n, bytesTx = ph.bytesTx.get() - tx0, bytesRx = ph.bytesRx.get() - rx0, msgs = ph.msgs.get() - m0,
                busyMs = (ph.burstNs.get() - d0) / 1_000_000))
            ph.label("  ${names[kind]}: %.1f пакетов/с".format(n * 1000.0 / maxOf(b1 - b0, 1)))
        }
        line("Чередование «простой — поток обменов»: по $LOCK_SEC с, не меньше $RADIO_MIN кругов (не больше $RADIO_MAX)")
        block("idle")
        val rnd = java.util.Random((Build.SERIAL + Build.MODEL + Build.DEVICE).hashCode().toLong())
        // Добавочные круги — только потоки неточных параметров: обмен 72 Б (σ, σ_п, P_ож) — потоки 72 Б, 4 × 72 Б,
        // с ответом через 20 мс; ρ — поток 8 КБ; σ_прот — поток протокола. После каждого потока — простой.
        var roundStreams = streams
        // История точности величин для прогноза (Convergence): N — кругов с потоками этой величины
        val hist = HashMap<String, ArrayList<ru.spbpu.fanet.core.meter.Convergence.Point>>()
        val nRounds = HashMap<String, Int>()
        val given = HashSet<String>()     // Величины, точность которых не дойдёт до порога, — больше не добавляем
        while (true) {
            round++
            CalState.eta(if (round <= RADIO_MIN) radioLockPlan(RADIO_MIN - round + 1) + 10 else roundStreams.size * 2.0 * lockSec() + 10)
            val label = "Радиомодуль: круг $round" + if (round <= RADIO_MIN) " из $RADIO_MIN" else " (дополнительный, не больше $maxRounds)"
            line(label); ph.label(label)
            for (k in roundStreams.shuffled(rnd)) { block(k); block("idle") }
            if (actOnly) { if (round >= ACT_ROUNDS) break else continue }
            for (q in roundStreams.map { if (it == R.LOCK_8K) "rho" else if (it in protoKinds) it else "ex" }.toSet()) nRounds[q] = (nRounds[q] ?: 0) + 1
            if (round < RADIO_MIN) continue
            if (round >= maxRounds) break
            val snap = s.meter(blocks.first().t0); val bl = ArrayList(blocks)
            val pr = s.compute("probe") { ru.spbpu.fanet.core.meter.RadioCalibration(snap, bl, eM) }
            val rs = pr.rseSum; val rr = pr.rseRho
            val sp = pr.sigmaProt; val sps = pr.seSigmaProt
            val rp = if (sp != null && sps != null && sp > 0) sps / sp else null
            val needEx0 = !pr.valid || rs == null || rs > RADIO_RSE_SUM
            val needRho0 = rr == null || rr > RADIO_RSE_RHO
            val names2r = mapOf("ex" to "обмен 72 Б", "rho" to "ρ (поток 8 КБ)") + protoKinds.associateWith { "σ_прот (${names[it] ?: it})" }
            // σ_прот(k) — каждый поток протокола, пока его стандартная ошибка больше 10 %
            fun protNeed(kind: String) = (R.LOCK_PROTO in streams) && run { val pp = pr.protoByKey[kind]
                val v = pp?.let { it.mean }; val e = pp?.let { it.se }
                v == null || e == null || v <= 0 || e / v > RADIO_RSE_PROT }
            val needProt0 = protoKinds.associateWith { protNeed(it) }
            // Прогноз сходимости — величину, которая не дойдёт до порога за оставшиеся круги, больше не уточняем
            fun conv(q: String, rse: Double?, target: Double, need: Boolean): Boolean {
                if (!need || !pr.valid) return need
                if (q in given) return false
                val n = nRounds[q] ?: round
                val h = hist.getOrPut(q) { ArrayList() }; h.add(ru.spbpu.fanet.core.meter.Convergence.Point(n, rse))
                val nMax = n + (maxRounds - round)
                val v = ru.spbpu.fanet.core.meter.Convergence.verdict(h, target, nMax)
                if (v == ru.spbpu.fanet.core.meter.Convergence.Verdict.UNREACHABLE || v == ru.spbpu.fanet.core.meter.Convergence.Verdict.STAGNANT) {
                    given.add(q)
                    line("Радиомодуль: ${names2r[q] ?: q} — " + ru.spbpu.fanet.core.meter.Convergence.why(v, h.last(), target, nMax) + "; больше не уточняю")
                    return false
                }
                return true
            }
            val needEx = conv("ex", rs, RADIO_RSE_SUM, needEx0)
            val needRho = conv("rho", rr, RADIO_RSE_RHO, needRho0)
            val needProt = protoKinds.associateWith { k -> val pp = pr.protoByKey[k]
                conv(k, pp?.let { p -> if (p.mean > 0) p.se / p.mean else null }, RADIO_RSE_PROT, needProt0.getValue(k)) }
            if (pr.valid && !needEx && !needRho && needProt.values.none { it }) break
            roundStreams = streams.filter { k -> when (k) {
                R.LOCK_8K -> needRho
                in protoKinds -> needProt.getValue(k)
                in R.GROUP_STREAMS -> false     // Групповые потоки — только в основных кругах
                in R.RHO_STREAMS -> round < RHO_ROUNDS
                else -> needEx } }
            line("Радиомодуль: обмен 72 Б ${ru.spbpu.fanet.core.meter.MdReport.pct(rs)}, ρ ${ru.spbpu.fanet.core.meter.MdReport.pct(rr)}" +
                (if (rp != null) ", σ_прот ${ru.spbpu.fanet.core.meter.MdReport.pct(rp)}" else "") +
                (if (!pr.valid) ", не годная" else "") + " — добавляю круг только для: " + roundStreams.joinToString { names[it] ?: it })
        }
    }

    /** Секунды на k кругов чередования радиомодуля (четыре потока и четыре простоя по LOCK_SEC с). */
    private fun radioLockPlan(k: Int) = k * (if (protoStream) 50.0 else 18.0) * lockSec()
    private fun lockSec() = LOCK_SEC.toDouble()

    private fun radioResult(s: Session, ph: ru.spbpu.fanet.core.netcal.NetCalPhone, blocks: List<CalBlock>, eM: Double?, line: (String) -> Unit,
                            detail: (String) -> Unit = line):
            Pair<ru.spbpu.fanet.core.meter.RadioCalibration, Double?> {
        val rtt = ph.rttNs.toList().sorted().let { if (it.isEmpty()) null else it[it.size / 2] / 1e9 }
        val cal = ru.spbpu.fanet.core.meter.RadioCalibration(s.meter(blocks.first().t0), blocks, eM)
        line("")
        for (l in cal.summary(rtt).trimEnd().lines()) detail(l)
        line(ru.spbpu.fanet.core.meter.MdReport.radioBrief(cal))
        return cal to rtt
    }

    private fun cpuMd(log: String, c: CpuCalibration) = ru.spbpu.fanet.core.meter.MdReport.doc(log, ru.spbpu.fanet.core.meter.MdReport.cpu(c),
        c.valid && c.precisionOk, title = "калибровка процессора")


    private fun radioMd(log: String, r: Pair<ru.spbpu.fanet.core.meter.RadioCalibration, Double?>?) = r?.let { (c, rtt) ->
        ru.spbpu.fanet.core.meter.MdReport.doc(log, ru.spbpu.fanet.core.meter.MdReport.radio(c, rtt), c.valid && c.maxSignificant <= 0.3,
            if (c.valid && c.maxSignificant > 0.3) "калибровка годная, но модель расходится с шаблонами до %.0f %% — лучше повторить".format(100 * c.maxSignificant) else null,
            title = "калибровка радиомодуля") }

    private fun radioBlocksCsv(blocks: List<CalBlock>): String {
        val bcsv = StringBuilder("kind,t0_ms,t1_ms,packets,packet_ms,bytes_tx,bytes_rx,msgs,compute_us\n")
        for (b in blocks) bcsv.append("${b.kind},${b.t0},${b.t1},${b.ops},${b.busyMs},${b.bytesTx},${b.bytesRx},${b.msgs},${b.peerBusyUs}\n")
        return bcsv.toString()
    }

    /** Калибровка радиомодуля: чередование «простой — поток обменов» с ноутбуком, 6–10 кругов (≈ 5–8 мин). */
    private fun runRadio() {
        val probe = BatteryProbe(this)
        val sb = StringBuilder()
        fun line(s: String) { sb.append(s).append('\n'); CalState.add(s) }
        fun detail(s: String) { sb.append(s).append('\n') }
        header("калибровка радиомодуля", true, ::line, probe, ::detail)
        Counters.enabled = false
        val ph = waitNetPeer(::line) ?: return
        line("Ноутбук подключён. Дальше телефон не трогайте.")
        ph.start()
        val s = Session(probe, { longArrayOf(ph.bytesTx.get(), ph.bytesRx.get(), ph.msgs.get()) }) {
            ph.error?.let { throw Abort("связь с ноутбуком потеряна (${it.message ?: it.javaClass.simpleName})") }
        }
        val blocks = ArrayList<CalBlock>()
        var aborted: String? = null
        val eM = getSharedPreferences("fanetke", 0).getString("eM_J", null)?.toDoubleOrNull()
        try {
            ph.label("Пауза $NET_SETTLE_SEC с перед замером (последние 30 с — тест шума)")
            ph.label(s.pause(NET_SETTLE_SEC, ::line, true))
            radioLock(s, ph, blocks, eM, ::line)
        } catch (e: Abort) { aborted = e.message; ph.label("Замер остановлен: ${e.message}")
        } finally { ph.mode = 0; if (aborted == null) ph.label("Замер окончен, телефон считает результат"); ph.stopMeasuring() }
        line("Длительность сессии: %.1f мин".format((SystemClock.elapsedRealtime() - s.t0) / 60000.0))
        val rr = if (aborted != null) { line("\nЗАМЕР ОСТАНОВЛЕН: $aborted. Повторите калибровку радиомодуля."); null } else radioResult(s, ph, blocks, eM, ::line, ::detail)
        val files = Reports.save(this, "radio", sb.toString(), mapOf("csv" to s.csv(), "blocks.csv" to radioBlocksCsv(blocks)), radioMd(sb.toString(), rr))
        CalState.files = files
        exchangeWithPeer(ph, files)
        CalState.add("\nГотово. Архив отправлен на ноутбук.")
    }

    /**
     * Калибровка: процессор и операции, затем радиомодуль — одна сессия с ноутбуком. Можно запускать на всех
     * телефонах сразу (на ноутбуке — окно с java -jar fanet-peer.jar <IP> для каждого телефона). Точность ниже полной
     * калибровки (≈ в 1,3 раза); два отчёта — cpu_* и radio_*.
     */
    private fun runFast(cpu: Boolean, radio: Boolean) {
        val probe = BatteryProbe(this)
        val common = StringBuilder(); val cpuText = StringBuilder(); val radioText = StringBuilder()
        var target = common
        fun line(s: String) { target.append(s).append('\n'); CalState.add(s) }
        fun detail(s: String) { target.append(s).append('\n') }
        header(when { cpu && radio -> "калибровка: процессор и радиомодуль"; cpu -> "калибровка процессора"; else -> "калибровка радиомодуля" }, true, ::line, probe, ::detail)
        Counters.enabled = false
        val ph = waitNetPeer(::line) ?: return
        line("Ноутбук подключён. Дальше телефон не трогайте.")
        ph.start()
        val stopLoad = startCpuLoad()
        val s = Session(probe, { longArrayOf(ops.get()) }) {
            ph.error?.let { throw Abort("связь с ноутбуком потеряна (${it.message ?: it.javaClass.simpleName})") }
        }
        val cpuBlocks = ArrayList<CalBlock>(); val radioBlocks = ArrayList<CalBlock>()
        // Оценка оставшегося времени — на экран телефона и ноутбуку
        CalState.etaSink = { ph.label(it) }
        afterCpuSec = if (radio) radioLockPlan(RADIO_MIN) + LOCK_SEC + 15 else 10.0
        CalState.eta((if (cpu) 4 + NET_SETTLE_SEC + cpuPlan(0, 3) else 4 + NET_SETTLE_SEC.toDouble()) + afterCpuSec)
        var aborted: String? = null
        var cpuCal: CpuCalibration? = null
        var cpuFiles: List<java.io.File> = emptyList()
        var stage = "cpu"
        var eM: Double? = null
        try {
            line("\nПрогрев (4 с)")
            for (m in 1..10) { mode = m; SystemClock.sleep(400) }; mode = 0
            ph.label("Пауза $NET_SETTLE_SEC с перед замером (последние 30 с — тест шума)")
            ph.label(s.pause(NET_SETTLE_SEC, ::line, true))
            if (cpu) {
            target = cpuText
            line("\nЧасть 1: процессор и операции (3 цикла)")
            ph.label("Часть 1: процессор и операции (сеть простаивает)")
            ph.quiet(true)
            cpuCycles(s, cpuBlocks, ::line, fixed = 3) { ph.label(it) }
            ph.label("~процессор: простой, $BLOCK_SEC с")      // Иначе в окне ноутбука оставался прошлый блок
            idleBlock(s, cpuBlocks)
            stopLoad()
            // Расчёт и запись отчёта — в отдельном потоке по копии показаний (иначе пауза в показаниях останавливала замер)
            val snapC = s.meter(); val samplesC = ArrayList(s.samples)
            val cc = s.compute("cpu") { CpuCalibration(snapC, cpuBlocks) }
            ph.label("~работа программы на сообщение (петля), ≈ 6 с")
            measureMsgCost(s, cc, ::line)
            cpuCal = cc
            if (cc.valid) saveEm(cc)
            // Отчёт процессора — сразу, не дожидаясь радиомодуля; итог — ноутбуку (зелёный или красный в таблице)
            line("")
            // Ошибка при сборке отчёта не теряет замер — показания и блоки сохраняются в любом случае
            val brief = try {
                val summary = withOps(cc, s.compute("cpu") { cc.summary() })
                for (l in summary.trimEnd().lines()) detail(l)
                val b = ru.spbpu.fanet.core.meter.MdReport.cpuBrief(cc)
                line(b)
                val textC = common.toString() + cpuText
                cpuFiles = s.compute("cpu") { Reports.save(this, "cpu", textC, mapOf("csv" to s.csv(to = cpuBlocks.last().t1, list = samplesC), "blocks.csv" to cpuBlocksCsv(cpuBlocks, cc)),
                    cpuMd(textC, cc)) }
                b
            } catch (e: Abort) { throw e } catch (e: Exception) {
                line("ОШИБКА при сборке отчёта процессора: $e — сохраняю показания и блоки")
                val textE = common.toString() + cpuText + "\nОШИБКА ОТЧЁТА: $e\n" + cpuBlocks.joinToString("\n") { "${it.kind};${it.t0};${it.t1};${it.ops};${it.busyMs}" } + "\n"
                cpuFiles = Reports.save(this, "cpu", textE, mapOf("csv" to s.csv(to = cpuBlocks.last().t1, list = samplesC)))
                "Процессор: отчёт не собран (ошибка), показания сохранены"
            }
            ph.label(brief)
            ph.label("Отчёт процессора сохранён на телефоне: ${cpuFiles.firstOrNull()?.name ?: "—"}")
            } else stopLoad()
            eM = cpuCal?.let { cc -> cc.eM.takeIf { cc.valid } } ?: getSharedPreferences("fanetke", 0).getString("eM_J", null)?.toDoubleOrNull()
            if (!radio) throw Done()
            if (!cpu && eM == null) line("Калибровки процессора на этом телефоне нет — энергия сообщений радиомодуля будет без пересчёта в умножения.")
            stage = "radio"
            target = radioText
            line("\nЧасть 2: радиомодуль (чередование «простой — поток»)")
            ph.quiet(false)
            ph.label("Часть 2: радиомодуль")
            s.counters = { longArrayOf(ph.bytesTx.get(), ph.bytesRx.get(), ph.msgs.get()) }
            radioLock(s, ph, radioBlocks, eM, ::line)
        } catch (e: Abort) { aborted = e.message; ph.label("Замер остановлен: ${e.message}")
        } catch (_: Done) {
        } finally { stopLoad(); ph.mode = 0; if (aborted == null) ph.label("Замер окончен, телефон считает результат"); CalState.eta(15.0); ph.stopMeasuring(); CalState.etaSink = null }
        line("Длительность сессии: %.1f мин".format((SystemClock.elapsedRealtime() - s.t0) / 60000.0))
        val files = ArrayList<java.io.File>()
        val cc = cpuCal
        if (cc != null) files += cpuFiles
        else if (aborted != null && cpu) files += Reports.save(this, "cpu", common.toString() + cpuText + "\nЗАМЕР ОСТАНОВЛЕН: $aborted\n", mapOf("csv" to s.csv()))
        if (stage == "radio") {
            target = radioText
            val rr = if (aborted != null || radioBlocks.size < 5) { line("\nЗАМЕР ОСТАНОВЛЕН: ${aborted ?: "мало блоков"}. Повторите калибровку радиомодуля."); null }
                else radioResult(s, ph, radioBlocks, eM, ::line, ::detail)
            files += Reports.save(this, if (actOnly) "pact" else "radio", common.toString() + radioText, mapOf("csv" to s.csv(from = radioBlocks.firstOrNull()?.t0 ?: 0L),
                "blocks.csv" to radioBlocksCsv(radioBlocks)), radioMd(common.toString() + radioText, rr))
        }
        CalState.files = files
        if (aborted != null) CalState.add("\nЗАМЕР ОСТАНОВЛЕН: $aborted")
        exchangeWithPeer(ph, files)
        CalState.add("\nГотово. Архив отправлен на ноутбук.")
    }

    /**
     * После калибровки сети: журнал ноутбука сохраняется рядом с отчётом (<отчёт>.peer.log) и попадает
     * в архив; затем архив всех отчётов отправляется на ноутбук; соединение закрывается.
     */
    private fun exchangeWithPeer(ph: ru.spbpu.fanet.core.netcal.NetCalPhone, files: List<java.io.File>) {
        try {
            if (ph.error != null) { CalState.add("Связь с ноутбуком потеряна — журнал ноутбука и архив не переданы."); return }
            ph.labelNow("Телефон запрашивает журнал ноутбука и отправляет архив отчётов")
            val lg = ph.requestPeerLog()
            val base = files.firstOrNull()?.name?.let { ru.spbpu.fanet.core.meter.ReportName.stem(it) }
            if (lg != null && lg.ok && base != null) {
                java.io.File(ReportFileProvider.dir(this), "$base.peer.log").writeBytes(lg.data)
                CalState.add("Журнал ноутбука добавлен к отчётам: $base.peer.log")
            } else CalState.add("Журнал ноутбука не получен (программа на ноутбуке старой версии?) — он остался на ноутбуке.")
            sendZip(ph)
        } finally { ph.stop() }
    }

    /** То же после прогона протоколов: журнал ноутбука к отчётам, архив — на ноутбук. */
    internal fun exchangeWithProtoPeer(ph: ru.spbpu.fanet.core.protorun.ProtoPhone, files: List<java.io.File>) {
        try {
            if (ph.error != null) { CalState.add("Связь с ноутбуком потеряна — журнал ноутбука и архив не переданы."); return }
            ph.label("Телефон запрашивает журнал ноутбука и отправляет архив отчётов")
            val lg = ph.requestPeerLog()
            val base = files.firstOrNull()?.name?.let { ru.spbpu.fanet.core.meter.ReportName.stem(it) }
            if (lg != null && lg.ok && base != null) {
                java.io.File(ReportFileProvider.dir(this), "$base.peer.log").writeBytes(lg.data)
                CalState.add("Журнал ноутбука добавлен к отчётам: $base.peer.log")
            } else CalState.add("Журнал ноутбука не получен.")
            val t0 = System.currentTimeMillis()
            val zip = Reports.zipAll(this) ?: return
            val ans = ph.sendFile(zip.name, zip.readBytes())
            if (ans == "ok") Reports.markSent(this, t0)
            CalState.add(if (ans == "ok") "Архив отправлен на ноутбук: ${zip.name} (%.1f КБ)".format(zip.length() / 1024.0)
                         else "Ноутбук не подтвердил получение архива: ${ans ?: "нет ответа"}")
        } finally { ph.close() }
    }

    /** Архив всех отчётов — на ноутбук; результат — в журнал на экране. */
    private fun sendZip(ph: ru.spbpu.fanet.core.netcal.NetCalPhone): Boolean {
        val t0 = System.currentTimeMillis()
        val zip = Reports.zipAll(this) ?: run { CalState.add("Отчётов нет — отправлять нечего."); return false }
        val ans = ph.sendFile(zip.name, zip.readBytes())
        return when {
            ans == "ok" -> { Reports.markSent(this, t0); CalState.add("Архив отправлен на ноутбук: ${zip.name} (%.1f КБ)".format(zip.length() / 1024.0)); true }
            ans != null -> { CalState.add("Ноутбук не сохранил архив: $ans"); false }
            else -> { CalState.add("Ноутбук не подтвердил получение архива (программа на ноутбуке старой версии?)."); false }
        }
    }

    /**
     * Отправка архива отчётов на ноутбук без калибровки: телефон ждёт подключения программы
     * fanet-peer.jar (как при калибровке сети), отправляет архив и закрывает соединение.
     */
    /**
     * Стенд: телефон подключается к программе ноутбука и ждёт (кадр k раз в 4 с), пока на ноутбуке соберут
     * группу; роль — J: «stand K» (вступающий, Z) или «follower j K» (узел группы Y_j).
     */
    private fun runStand() {
        fun line(t: String) = CalState.add(t)
        // После стенда телефон сам снова подключается к ноутбуку — следующий стенд собирается без кнопок на телефонах
        // экран держится включённым всё время режима стенда (и между стендами): иначе телефон гасит экран в ожидании
        // следующего стенда и выходит из режима («экран выключился»)
        @Suppress("DEPRECATION")
        val screen = try { (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "fanetke:stand-screen").apply { setReferenceCounted(false); acquire(4 * 60 * 60_000L) } } catch (_: Exception) { null }
        try { standLoop(::line) } finally { try { screen?.release() } catch (_: Exception) {} }
    }

    private fun standLoop(line: (String) -> Unit) {
        var first = true
        while (!CalState.cancel) {
            if (!first) {
                line("\n── Стенд окончен. Телефон снова подключается к ноутбуку для следующего стенда (выйти — «Остановить замер»).")
                SystemClock.sleep(3000)
                if (CalState.cancel) break
                wakeLock?.let { try { if (it.isHeld) it.release(); it.acquire(150 * 60 * 1000L) } catch (_: Exception) {} }
            }
            // После стенда ноутбук ещё считает итог (телефон «занят») — повторять подключение до 10 мин
            var ok = standOnce(line)
            if (!ok && !first) {
                val until = SystemClock.elapsedRealtime() + 10 * 60_000L
                while (!ok && !CalState.cancel && SystemClock.elapsedRealtime() < until) {
                    line("Ноутбук ещё не готов — новая попытка через 5 с"); SystemClock.sleep(5000)
                    if (!CalState.cancel) ok = standOnce(line)
                }
            }
            first = false
            if (!ok) break
        }
    }

    /** Один стенд: подключение, ожидание роли, прогон. false — стенд не начался (выйти из цикла). */
    private fun standOnce(line: (String) -> Unit): Boolean {
        line("Стенд: подключение к ноутбуку. Роль телефона (вступающий Z или узел группы Y) выберут на ноутбуке.")
        val ph = connectToLaptop(line, "S") ?: return false
        ph.start()
        val waiting = java.util.concurrent.atomic.AtomicBoolean(true)
        Thread { while (waiting.get()) { try { ph.send('k', ByteArray(0)) } catch (_: Exception) { break }; SystemClock.sleep(4000) } }.apply { isDaemon = true; start() }
        line("Телефон готов к стенду и ждёт: на ноутбуке во вкладке «Стенд» соберите группу и нажмите «Начать стенд».")
        val role = ph.standRole(3 * 60 * 60_000L) { CalState.cancel }
        waiting.set(false)
        if (role == null) { line("Стенд не начался: связь прервана или ожидание остановлено."); ph.close(); return false }
        when (role.getOrNull(0)) {
            "stand" -> ProtoSession.run(this, ProtoSession.presets.indexOfFirst { it.stand == 1 }, ph to role)
            "follower" -> StandFollower.run(this, ProtoSession.presets.first { it.stand == 2 }.title, ph to role)
            // Дополнительный ведущий потока к тихому ведомому
            "helper" -> StandFollower.run(this, ProtoSession.presets.first { it.stand == 2 }.title, ph to role)
            else -> { line("Неизвестная роль от ноутбука: ${role.joinToString(" ")}"); ph.close(); return false }
        }
        return true
    }

    /** Прогон «без радио» при n, сравнение с расчётом на телефоне (compare_*), затем отчёты — ноутбуку. */
    private fun runOffline(ns: List<Int>) {
        // Несколько n подряд; без Wi-Fi отчёты остаются на телефоне (кнопка «Отправить отчёты на ноутбук»)
        for ((i, n) in ns.withIndex()) {
            if (ns.size > 1) CalState.add("\n=== Прогон без радио ${i + 1} из ${ns.size}: n = $n ===")
            ProtoSession.runPreset(this, ProtoSession.offlinePreset(n.coerceIn(1, 64)))
            if (CalState.cancel) return
            CalState.add("\nСравнение с расчётом (вычисления без радио, n = $n):")
            try { TheoryFiles.compare(this) { CalState.add(it) } } catch (e: Throwable) { CalState.add("Сравнение не выполнено: $e") }
        }
        val ip = getSharedPreferences("fanetke", 0).getString("laptop_ip", "")?.trim() ?: ""
        if (localIp() == null || ip.isEmpty()) {
            CalState.add("\nГотово. Отчёты сохранены на телефоне. Включите Wi-Fi, запустите программу на ноутбуке и нажмите «Отправить отчёты на ноутбук».")
            return
        }
        runSend()
    }

    private fun runSend() {
        fun line(t: String) = CalState.add(t)
        line("Отправка отчётов на ноутбук. Архив сохранится в папку, из которой запущена программа.")
        val ph = waitNetPeer(::line) ?: return
        line("Ноутбук подключён, отправляю архив…")
        ph.labelNow("Телефон отправляет архив отчётов")
        try { if (sendZip(ph)) line("\nГотово.") } catch (e: Exception) { line("Ошибка: $e") } finally { ph.stop() }
    }
}

/**
 * энергосбережение Wi-Fi (PSM, «doze» по 802.11) — выключено на всё время калибровки и стенда. С PSM точка
 * доступа копит кадры для уснувшего телефона до его пробуждения по маяку: доставка после тишины задерживается на десятки —
 * сотни миллисекунд, и задержка случайна (от единиц до сотен миллисекунд после 200–400 мс тишины).
     * Сеть БПЛА обычно работает без PSM.
 * Блокировки WIFI_MODE_FULL_HIGH_PERF и (Android 10+) WIFI_MODE_FULL_LOW_LATENCY по требованиям совместимости Android
 * выключают PSM, пока приложение на экране и экран включён.
 */
fun acquireWifiLocks(ctx: android.content.Context): List<android.net.wifi.WifiManager.WifiLock> {
    val wm = ctx.applicationContext.getSystemService(android.content.Context.WIFI_SERVICE) as? android.net.wifi.WifiManager ?: return emptyList()
    val out = ArrayList<android.net.wifi.WifiManager.WifiLock>()
    try {
        @Suppress("DEPRECATION")
        out.add(wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "fanetke:hiperf").apply { setReferenceCounted(false); acquire() })
    } catch (_: Exception) {}
    if (Build.VERSION.SDK_INT >= 29) try {
        out.add(wm.createWifiLock(4 /* WIFI_MODE_FULL_LOW_LATENCY, API 29 */, "fanetke:lowlat").apply { setReferenceCounted(false); acquire() })
    } catch (_: Exception) {}
    wifiLockState = if (out.isEmpty()) "не удалось" else out.size.toString()
    return out
}

@Volatile var wifiLockState = "нет"

/** Строка отчёта: выключено ли энергосбережение Wi-Fi. */
fun wifiPsLine(): String = when (wifiLockState) {
    "нет", "не удалось" -> "Wi-Fi: энергосбережение НЕ выключено (блокировка Wi-Fi $wifiLockState)"
    else -> "Wi-Fi: энергосбережение выключено на время замера (блокировки «высокая производительность»" +
        (if (Build.VERSION.SDK_INT >= 29) " и «низкая задержка»)" else ")")
} + "; поддержание бодрствования: пакет ноутбуку каждые ${KeepAwake.PERIOD_MS} мс"

/**
 * поддержание бодрствования Wi-Fi — 1 байт UDP ноутбуку каждые PERIOD_MS мс всё время калибровки и стенда.
 * Блокировки Wi-Fi выключают энергосбережение не на всех телефонах: у части задержки после 300 мс тишины
     * остаются (десятки — сотни мс). Телефон засыпает после бездействия 100–300 мс —
 * пакет раньше этого срока держит радиомодуль бодрствующим, и точка доступа отдаёт кадры сразу. Пакеты идут и в простое,
 * и в замере: их энергия вычитается вместе с простоем.
 */
object KeepAwake {
    /** Период пакетов, мс: радиомодуль всё время в активном режиме, как при фоновом трафике FANET. */
    const val PERIOD_MS = 40L
    const val PORT = 47002
    @Volatile private var th: Thread? = null
    @Volatile private var run = false
    @Synchronized fun start(host: String) {
        if (th != null) return
        run = true
        th = Thread({
            try {
                val sock = java.net.DatagramSocket()
                val addr = java.net.InetAddress.getByName(host)
                val pkt = java.net.DatagramPacket(byteArrayOf(0x6b), 1, addr, PORT)
                var next = SystemClock.elapsedRealtime()
                while (run) {
                    try { sock.send(pkt) } catch (_: Exception) {}
                    next += PERIOD_MS
                    val d = next - SystemClock.elapsedRealtime()
                    if (d > 0) Thread.sleep(d) else next = SystemClock.elapsedRealtime()
                }
                sock.close()
            } catch (_: Exception) {}
        }, "keepawake").apply { isDaemon = true; start() }
    }
    @Synchronized fun stop() { run = false; th = null }
}
