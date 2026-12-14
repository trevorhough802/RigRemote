package app.rigremote.ble

import app.rigremote.protocol.Crc16
import app.rigremote.protocol.LightModes
import app.rigremote.protocol.ON_BYTE
import app.rigremote.protocol.Op
import app.rigremote.protocol.UNIT_C
import app.rigremote.protocol.UNIT_F
import app.rigremote.protocol.cToF
import app.rigremote.protocol.fToC
import app.rigremote.protocol.frame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * A simulated Switch 2 speaking the same wire protocol, so the whole app can be exercised
 * without hardware. Heat cycles are shortened (heat-up ~8 s + hold time) to make testing quick.
 */
class MockRigTransport : RigTransport {
    override val isMock = true
    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 256)
    override val events: SharedFlow<TransportEvent> = _events
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null
    private var connected = false

    // --- simulated device state (persists across reconnects while the app runs)
    private var name = "Switch 2 (Mock)"
    private var unitF = true
    private var activePreset = 1
    private var light = 12
    private var brightness = 80
    private var haptics = true
    private var autoOff = 5
    private var shift = 0
    private var extend = 0
    private var battery = 87.0
    var charging = false
    private var sessionLeft = 0
    private var heating = false
    private var liveTempF = 75.0
    private var totalCycles = 412

    /** Test hook: behave like a rig that clamps hold times (null = accept anything). */
    @Volatile var holdCap: Int? = null
    private var firmware = "SW2-250601 000"
    private val presetF = intArrayOf(450, 450, 500, 550, 600, 640)
    private val presetHold = intArrayOf(30, 30, 30, 45, 30, 20)
    private val presetProfile = intArrayOf(0xA1, 0xA1, 0xB1, 0xA1, 0xE1, 0xA1)
    private var pendingName = ""

    // OTA simulation
    private var otaBuffer: ByteArrayOutputStream? = null
    private var otaBlocks = 0

    /** Test hook: runs at the start of each connect; it can throw to simulate a rig that fails setup. */
    @Volatile var beforeConnect: (suspend () -> Unit)? = null

    override suspend fun connect(address: String): DeviceInfo {
        beforeConnect?.invoke()
        delay(350)
        connected = true
        ticker?.cancel()
        ticker = scope.launch {
            delay(150)
            sendInitialStack()
            while (isActive && connected) {
                delay(1000)
                tick()
                emit(statusFrame())
            }
        }
        return DeviceInfo(model = "Switch 2", serial = "MOCK000001", hardwareRev = "HW-1", softwareRev = firmware, manufacturer = "Mock")
    }

    override suspend fun disconnect() {
        connected = false
        ticker?.cancel()
        _events.tryEmit(TransportEvent.Disconnected("user"))
    }

    /** Debug helper: simulate the rig going out of range. */
    fun simulateLinkLoss() {
        connected = false
        ticker?.cancel()
        _events.tryEmit(TransportEvent.Disconnected("simulated link loss"))
    }

    override suspend fun readBatteryService(): Int? = battery.toInt()

    override fun scan(): Flow<FoundDevice> = flow {
        delay(400)
        emit(FoundDevice("MO:CK:00:00:00:01", name, -48))
    }

    private fun emit(b: ByteArray) { if (connected) _events.tryEmit(TransportEvent.Notification(b)) }

    private fun u16(v: Int) = intArrayOf((v shr 8) and 0xFF, v and 0xFF)

    private fun statusFrame(): ByteArray {
        val live = if (unitF) liveTempF.toInt() else fToC(liveTempF.toInt())
        return frame(
            Op.STATUS, shift and 0xFF, activePreset, 0, 0, light, if (sessionLeft > 0) ON_BYTE else 0,
            autoOff, autoOff, *u16(live), if (unitF) UNIT_F else UNIT_C, min(sessionLeft, 255),
            if (haptics) ON_BYTE else 0, extend, battery.toInt(), if (charging) ON_BYTE else 0, brightness,
        )
    }

    private suspend fun sendInitialStack() {
        emit(statusFrame()); delay(30)
        for (slot in 0..5) {
            emit(frame(Op.PRESET_TEMP, slot, *u16(presetF[slot]), *u16(fToC(presetF[slot])))); delay(20)
            emit(frame(Op.PRESET_PROFILE, slot, presetProfile[slot])); delay(20)
            emit(frame(Op.PRESET_HOLD, slot, *u16(presetHold[slot]))); delay(20)
        }
        emit(analyticsFrame()); delay(20)
        sendName(); delay(20)
        emit(frame(Op.SERIAL, *"MOCK0001".map { it.code }.toIntArray())); delay(20)
        emit(frame(Op.STACK_END, *"SW250601".map { it.code }.toIntArray()))
    }

    private fun analyticsFrame() = frame(
        Op.ANALYTICS, *u16(500), *u16(260), *u16(totalCycles), *u16(14), *u16(210), 0xA1, light, *u16(9000), *u16(3), 0,
    )

    private fun sendName() {
        val chars = name.map { it.code }
        emit(frame(Op.NAME_1, *chars.take(17).toIntArray()))
        emit(frame(Op.NAME_2, *chars.drop(17).take(12).toIntArray()))
    }

    private fun targetF(): Int = (presetF[activePreset] + shift).coerceIn(250, 650)

    private fun tick() {
        if (sessionLeft > 0) {
            val target = targetF().toDouble()
            if (heating) {
                liveTempF = min(target, liveTempF + max(15.0, (target - 75) / 8))
                if (liveTempF >= target - 1) heating = false
            } else {
                liveTempF += (target - liveTempF) * 0.5
                sessionLeft--
            }
            // ~2.5 % per cycle at 500 F, more when hotter
            battery -= (0.04 + (target - 250) / 400 * 0.08) * (if (heating) 1.4 else 0.6) * Random.nextDouble(0.8, 1.2)
            if (sessionLeft == 0) { totalCycles++; emit(analyticsFrame()) }
        } else {
            liveTempF = max(75.0, liveTempF - 20)
        }
        if (charging) battery += 0.5
        battery = battery.coerceIn(0.0, 100.0)
    }

    override suspend fun write(bytes: ByteArray): Boolean {
        if (!connected) return false
        delay(8)
        if (otaBuffer != null || isAscii(bytes, "ota start")) { handleOta(bytes); return true }
        val op = bytes[0].toInt() and 0xFF
        fun u(i: Int) = bytes[i].toInt() and 0xFF
        when (op) {
            Op.SETTINGS -> if (bytes.size >= 20) {
                activePreset = u(3).coerceIn(1, 5)
                light = u(6).coerceIn(0, LightModes.MAX_ID)
                autoOff = u(8)
                unitF = u(9) == UNIT_F
                val wantSession = u(10) == ON_BYTE
                haptics = u(11) == ON_BYTE
                extend = u(12)
                brightness = u(13)
                shift = bytes[14].toInt().coerceIn(-50, 50) // assume the real rig enforces ±50
                if (wantSession && sessionLeft == 0) {
                    sessionLeft = presetHold[activePreset] + 10 * extend; heating = true; shift = 0
                } else if (!wantSession && sessionLeft > 0) {
                    sessionLeft = 0; heating = false
                }
                emit(statusFrame())
            }
            Op.SET_PRESET_TEMP -> {
                val slot = u(2).coerceIn(0, 5)
                presetF[slot] = if (unitF) ((u(3) shl 8) or u(4)) else cToF((u(5) shl 8) or u(6))
                emit(frame(Op.PRESET_TEMP, slot, *u16(presetF[slot]), *u16(fToC(presetF[slot]))))
            }
            Op.SET_PRESET_HOLD -> {
                val slot = u(2).coerceIn(0, 5); presetHold[slot] = ((u(3) shl 8) or u(4)).let { v -> holdCap?.let { v.coerceAtMost(it) } ?: v }
                emit(frame(Op.PRESET_HOLD, slot, *u16(presetHold[slot])))
            }
            Op.SET_PRESET_PROFILE -> {
                val slot = u(2).coerceIn(0, 5); presetProfile[slot] = u(3)
                emit(frame(Op.PRESET_PROFILE, slot, presetProfile[slot]))
            }
            Op.RENAME_1 -> pendingName = bytes.copyOfRange(2, bytes.size - 1).toAscii()
            Op.RENAME_2 -> { name = (pendingName + bytes.copyOfRange(2, bytes.size - 1).toAscii()).trim(); sendName() }
            Op.REQUEST_ANALYTICS -> emit(analyticsFrame())
            Op.CLOCK_SYNC -> Unit
            Op.SET_CLEANING -> emit(frame(Op.CLEANING, if (u(2) == ON_BYTE) ON_BYTE else 0, 120))
        }
        return true
    }

    private fun ByteArray.toAscii() = String(this, Charsets.US_ASCII).filter { it.code in 0x20..0x7E }
    private fun isAscii(b: ByteArray, s: String) = b.size >= s.length && String(b, 0, s.length, Charsets.US_ASCII) == s

    private suspend fun handleOta(b: ByteArray) {
        when {
            isAscii(b, "ota start") -> {
                otaBuffer = ByteArrayOutputStream(); otaBlocks = 0
                delay(200); emit(byteArrayOf('O'.code.toByte(), 'K'.code.toByte()))
            }
            isAscii(b, "ota finish") -> {
                otaBuffer = null
                firmware = "SW2-261202 001"
                delay(500)
                simulateLinkLoss() // the rig reboots after flashing
            }
            else -> {
                otaBuffer?.write(b, 4, 16)
                otaBlocks++
                if (otaBlocks % 128 == 0) {
                    val data = otaBuffer!!.toByteArray()
                    val crc = Crc16.ccittFalse(data)
                    delay(30)
                    emit(byteArrayOf('O'.code.toByte(), 'K'.code.toByte(), (crc shr 8).toByte(), crc.toByte(), (crc shr 8).toByte(), crc.toByte()))
                }
            }
        }
    }
}
