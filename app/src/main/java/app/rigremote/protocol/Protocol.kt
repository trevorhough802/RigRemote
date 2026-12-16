package app.rigremote.protocol

import java.util.UUID
import kotlin.math.roundToInt

/**
 * Switch 2 wire protocol. See PROTOCOL.md at the repo root for the field-by-field description.
 *
 * Frame: [opcode, totalLength, payload..., opcode]. Big-endian integers. No checksum.
 */
object Uuids {
    private fun short(x: String) = UUID.fromString("0000$x-0000-1000-8000-00805f9b34fb")

    val COMMAND_SERVICE: UUID = short("fee7")
    val COMMAND_WRITE: UUID = short("fec1")
    val COMMAND_NOTIFY: UUID = short("fec2")

    val DEVICE_INFO_SERVICE: UUID = short("180a")
    val MODEL: UUID = short("2a24")
    val SERIAL: UUID = short("2a25")
    val HW_REV: UUID = short("2a27")
    val SW_REV: UUID = short("2a28")
    val MANUFACTURER: UUID = short("2a29")

    val BATTERY_SERVICE: UUID = short("180f")
    val BATTERY_LEVEL: UUID = short("2a19")

    val CCCD: UUID = short("2902")
}

object Op {
    // device -> app
    const val DATE = 0xA1
    const val ANALYTICS = 0xA2
    const val PRESET_TEMP = 0xA3
    const val PRESET_PROFILE = 0xA5
    const val PRESET_HOLD = 0xA7
    const val FACTORY_RESET_STATUS = 0xA8
    const val STATUS = 0xA9
    const val CURVE_A = 0xAA
    const val CURVE_B = 0xAB
    const val NAME_1 = 0xC1
    const val NAME_2 = 0xC2
    const val SERIAL = 0xC3
    const val STACK_END = 0xC4
    const val HW_STATUS = 0xE1
    const val CLEANING = 0xF1

    // app -> device
    const val CLOCK_SYNC = 0xB1
    const val REQUEST_ANALYTICS = 0xB2
    const val SET_PRESET_TEMP = 0xB3
    const val SET_PRESET_PROFILE = 0xB5
    const val SET_PRESET_HOLD = 0xB7
    const val FACTORY_RESET = 0xB8
    const val SETTINGS = 0xB9
    const val SET_CURVE_A = 0xBA
    const val SET_CURVE_B = 0xBB
    const val SET_CLEANING = 0xC6
    const val RENAME_1 = 0xD1
    const val RENAME_2 = 0xD2

    /** Commands the app must never send (factory/provisioning). Blocked even from the debug console unless overridden. */
    val DANGEROUS = setOf(FACTORY_RESET, 0xD3, 0xD4)
}

const val ON_BYTE = 0xAA
const val UNIT_F = 0x0F
const val UNIT_C = 0x0C

enum class TempUnit { F, C }

object Limits {
    const val TEMP_MIN_F = 250
    const val TEMP_MAX_F = 650
    const val TEMP_MIN_C = 121
    const val TEMP_MAX_C = 343
    const val HOLD_MIN = 10
    const val HOLD_MAX = 90
    /**
     * UNCONFIRMED: the hold time is a 2-byte value, so the message can carry more than the official
     * app's 90 s. Whether the rig's firmware accepts, clamps or ignores longer values is untested.
     * Only offered behind Debug → "Allow holds up to 120 s".
     */
    const val HOLD_MAX_EXPERIMENTAL = 120
    const val AUTO_OFF_MIN = 1
    const val AUTO_OFF_MAX = 60
    const val NAME_MAX = 29
    const val PRESET_SLOTS = 5
    /** Shift the official client allows. The int8 field could in theory carry up to ±127 (UNCONFIRMED). */
    const val DEFAULT_SHIFT_LIMIT = 50
}

fun fToC(f: Int): Int = ((f - 32) * 5.0 / 9.0).roundToInt()
fun cToF(c: Int): Int = (c * 9.0 / 5.0 + 32).roundToInt()

fun ByteArray.toHex(sep: String = " "): String = joinToString(sep) { "%02X".format(it.toInt() and 0xFF) }

/**
 * Parses hex typed by hand, such as "B2 04 FF B2", "0xB2,0x04" or "B204FFB2".
 * Returns null instead of guessing when the text is ambiguous: a character that isn't hex, or a
 * group with an odd number of digits ("A B C D" could mean AB CD or 0A 0B 0C 0D). These bytes go
 * straight to the rig, so a typo must never turn into a different command.
 */
fun parseHex(text: String): ByteArray? {
    val groups = text.split(Regex("[\\s,;:]+")).filter { it.isNotEmpty() }
        .map { g -> if (g.startsWith("0x") || g.startsWith("0X")) g.substring(2) else g }
    if (groups.isEmpty()) return null
    if (groups.any { g -> g.isEmpty() || g.length % 2 != 0 || g.any { c -> c !in HEX_DIGITS } }) return null
    val clean = groups.joinToString("")
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

private const val HEX_DIGITS = "0123456789abcdefABCDEF"

private fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF
private fun ByteArray.u16(i: Int): Int = (u8(i) shl 8) or u8(i + 1)
private fun ByteArray.u32(i: Int): Long =
    (u8(i).toLong() shl 24) or (u8(i + 1).toLong() shl 16) or (u8(i + 2).toLong() shl 8) or u8(i + 3).toLong()

/** Builds a frame: opcode, total length, payload, opcode. */
fun frame(opcode: Int, vararg payload: Int): ByteArray {
    val out = ByteArray(payload.size + 3)
    out[0] = opcode.toByte()
    out[1] = out.size.toByte()
    payload.forEachIndexed { i, v -> out[i + 2] = v.toByte() }
    out[out.size - 1] = opcode.toByte()
    return out
}

private fun hi(v: Int) = (v shr 8) and 0xFF
private fun lo(v: Int) = v and 0xFF

enum class HeatingProfile(val id: Int, val label: String) {
    STEADY(0xA1, "Steady"),
    ASCENT(0xB1, "Ascent"),
    DESCENT(0xC1, "Descent"),
    VALLEY(0xD1, "Valley"),
    HILL(0xE1, "Hill"),
    CUSTOM(0xF1, "Custom");

    companion object {
        fun of(id: Int): HeatingProfile? = entries.firstOrNull { it.id == id }
    }
}

// ---------------------------------------------------------------- commands

data class SettingsFrame(
    val preset: Int,
    val lightMode: Int,
    val autoOffMinutes: Int,
    val unit: TempUnit,
    val sessionOn: Boolean,
    val haptics: Boolean,
    val sessionExtend: Int,
    val brightness: Int,
    val tempShift: Int,
)

object Commands {
    fun clockSync(year: Int, month: Int, day: Int, hour: Int, minute: Int): ByteArray =
        frame(Op.CLOCK_SYNC, hi(year), lo(year), month, day, hour, minute)

    fun requestAnalytics(): ByteArray = frame(Op.REQUEST_ANALYTICS, 0xFF)

    fun presetTemp(slot: Int, tempF: Int, tempC: Int): ByteArray {
        require(slot in 0..5) { "slot $slot" }
        return frame(Op.SET_PRESET_TEMP, slot, hi(tempF), lo(tempF), hi(tempC), lo(tempC))
    }

    fun presetProfile(slot: Int, profile: HeatingProfile): ByteArray {
        require(slot in 1..5) { "slot $slot" }
        return frame(Op.SET_PRESET_PROFILE, slot, profile.id)
    }

    fun presetHold(slot: Int, seconds: Int): ByteArray {
        require(slot in 1..5) { "slot $slot" }
        require(seconds in Limits.HOLD_MIN..Limits.HOLD_MAX_EXPERIMENTAL) { "hold $seconds" }
        return frame(Op.SET_PRESET_HOLD, slot, hi(seconds), lo(seconds))
    }

    fun settings(s: SettingsFrame): ByteArray {
        require(s.preset in 1..5) { "preset ${s.preset}" }
        require(s.lightMode in 0..LightModes.MAX_ID) { "light ${s.lightMode}" }
        require(s.brightness in 0..100) { "brightness ${s.brightness}" }
        require(s.sessionExtend in 0..9) { "extend ${s.sessionExtend}" }
        require(s.tempShift in -127..127) { "shift ${s.tempShift}" }
        return frame(
            Op.SETTINGS,
            0x00, s.preset, 0x00, 0x00, s.lightMode, 0x00, s.autoOffMinutes,
            if (s.unit == TempUnit.F) UNIT_F else UNIT_C,
            if (s.sessionOn) ON_BYTE else 0x00,
            if (s.haptics) ON_BYTE else 0x00,
            s.sessionExtend, s.brightness, s.tempShift and 0xFF,
            0x00, 0x00, 0x00, 0x00,
        )
    }

    /** Device rename: two frames, 17 + 12 ASCII bytes, zero-padded. */
    fun rename(name: String): Pair<ByteArray, ByteArray> {
        val ascii = name.filter { it.code in 0x20..0x7E }.take(Limits.NAME_MAX)
        val bytes = IntArray(Limits.NAME_MAX) { if (it < ascii.length) ascii[it].code else 0 }
        return frame(Op.RENAME_1, *bytes.copyOfRange(0, 17)) to frame(Op.RENAME_2, *bytes.copyOfRange(17, 29))
    }

    fun cleaning(start: Boolean): ByteArray = frame(Op.SET_CLEANING, if (start) ON_BYTE else 0x00)
}

// ---------------------------------------------------------------- notifications

data class StatusFrame(
    val tempShift: Int,
    val preset: Int,
    val lightMode: Int,
    val sessionState: Int,
    val autoOffMinutes: Int,
    val autoOffRemaining: Int,
    val liveTemp: Int,
    val unit: TempUnit,
    val sessionSecondsRemaining: Int,
    val haptics: Boolean,
    val sessionExtend: Int,
    val battery: Int,
    val charging: Boolean,
    val brightness: Int,
) {
    val sessionActive: Boolean get() = sessionState != 0 || sessionSecondsRemaining > 0
}

data class Analytics(
    val favoriteTempF: Int = 0,
    val favoriteTempC: Int = 0,
    val totalHeatingCycles: Int = 0,
    val mostCyclesInADay: Int = 0,
    val totalChargeCycles: Int = 0,
    val favoriteProfile: Int = 0,
    val favoriteLightMode: Int = 0,
    val totalTime: Long = 0,
    val totalResets: Int = 0,
    val favoriteHoldTime: Int = 0,
    val totalOperationTime: Long = 0,
    val perPresetCycles: List<Int> = emptyList(),
)

data class CurvePoint(val tempF: Int, val tempC: Int, val time: Int)

sealed interface Incoming {
    data class Status(val s: StatusFrame) : Incoming
    /** A partial analytics update: apply to the previous value. */
    data class AnalyticsUpdate(val apply: (Analytics) -> Analytics) : Incoming
    data class PresetTemp(val slot: Int, val tempF: Int, val tempC: Int) : Incoming
    data class PresetProfile(val slot: Int, val profileId: Int) : Incoming
    data class PresetHold(val slot: Int, val seconds: Int) : Incoming
    data class Curve(val slot: Int, val firstIndex: Int, val points: List<CurvePoint>) : Incoming
    data class NamePart(val first: Boolean, val text: String) : Incoming
    data class Serial(val serial: String) : Incoming
    data class StackEnd(val text: String) : Incoming
    data class HwStatus(val device: Int, val battery: Int, val pcb: Int, val chamber: Int) : Incoming
    data class Cleaning(val active: Boolean, val remaining: Int) : Incoming
    data class DeviceDate(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int) : Incoming
    data class FactoryResetStatus(val code: Int) : Incoming
    /** OTA acknowledgement ("OK" optionally followed by two CRC16 values). */
    data class OtaAck(val crcA: Int?, val crcB: Int?) : Incoming
    data class Unknown(val bytes: ByteArray) : Incoming
}

object Parser {
    private fun ascii(b: ByteArray, from: Int, to: Int): String =
        String(b.copyOfRange(from.coerceAtMost(b.size), to.coerceIn(0, b.size)), Charsets.US_ASCII)
            .filter { it.code in 0x20..0x7E }

    fun parse(b: ByteArray): Incoming {
        if (b.size >= 2 && b[0] == 'O'.code.toByte() && b[1] == 'K'.code.toByte()) {
            return if (b.size >= 6) Incoming.OtaAck(b.u16(2), b.u16(4)) else Incoming.OtaAck(null, null)
        }
        if (b.isEmpty()) return Incoming.Unknown(b)
        return try {
            when (b.u8(0)) {
                Op.STATUS -> if (b.size >= 19) Incoming.Status(status(b)) else Incoming.Unknown(b)
                Op.ANALYTICS -> analytics(b)
                Op.PRESET_TEMP -> Incoming.PresetTemp(b.u8(2), b.u16(3), b.u16(5))
                Op.PRESET_PROFILE -> Incoming.PresetProfile(b.u8(2), b.u8(3))
                Op.PRESET_HOLD -> Incoming.PresetHold(b.u8(2), b.u16(3))
                Op.CURVE_A, Op.CURVE_B -> {
                    val pts = (0 until 3).map { i ->
                        val o = 3 + i * 5
                        CurvePoint(b.u16(o), b.u16(o + 2), b.u8(o + 4))
                    }
                    Incoming.Curve(b.u8(2), if (b.u8(0) == Op.CURVE_A) 0 else 3, pts)
                }
                Op.NAME_1, Op.NAME_2 -> Incoming.NamePart(b.u8(0) == Op.NAME_1, ascii(b, 2, b.size - 1))
                Op.SERIAL -> Incoming.Serial(ascii(b, 2, if (b.u8(2) == 'G'.code) 11 else 10))
                Op.STACK_END -> Incoming.StackEnd(ascii(b, 2, 10))
                Op.HW_STATUS -> Incoming.HwStatus(b.u8(2), b.u8(3), b.u8(4), b.u8(5))
                Op.CLEANING -> Incoming.Cleaning(b.u8(2) == ON_BYTE, b.u8(3))
                Op.DATE -> Incoming.DeviceDate(b.u16(2), b.u8(4), b.u8(5), b.u8(6), b.u8(7))
                Op.FACTORY_RESET_STATUS -> Incoming.FactoryResetStatus(b.u8(2))
                else -> Incoming.Unknown(b)
            }
        } catch (_: IndexOutOfBoundsException) {
            Incoming.Unknown(b)
        }
    }

    fun status(b: ByteArray) = StatusFrame(
        tempShift = b[2].toInt(), // signed
        preset = b.u8(3),
        lightMode = b.u8(6),
        sessionState = b.u8(7),
        autoOffMinutes = b.u8(8),
        autoOffRemaining = b.u8(9),
        liveTemp = b.u16(10),
        unit = if (b.u8(12) == UNIT_C) TempUnit.C else TempUnit.F,
        sessionSecondsRemaining = b.u8(13),
        haptics = b.u8(14) == ON_BYTE,
        sessionExtend = b.u8(15),
        battery = b.u8(16),
        charging = b.u8(17) == ON_BYTE,
        brightness = b.u8(18),
    )

    private fun analytics(b: ByteArray): Incoming {
        val len = b.u8(1)
        return when (len) {
            20, 17, 19 -> {
                val newer = len == 20
                val base = Analytics(
                    favoriteTempF = b.u16(2), favoriteTempC = b.u16(4),
                    totalHeatingCycles = b.u16(6), mostCyclesInADay = b.u16(8),
                    totalChargeCycles = b.u16(10), favoriteProfile = b.u8(12),
                    favoriteLightMode = b.u8(13),
                )
                Incoming.AnalyticsUpdate { prev ->
                    if (newer) base.copy(
                        totalTime = b.u16(14).toLong(), totalResets = b.u16(16),
                        favoriteHoldTime = prev.favoriteHoldTime, totalOperationTime = prev.totalOperationTime,
                        perPresetCycles = prev.perPresetCycles,
                    ) else base.copy(
                        totalResets = b.u16(14),
                        favoriteHoldTime = if (len == 19) b.u16(16) else 0,
                        totalTime = prev.totalTime, totalOperationTime = prev.totalOperationTime,
                        perPresetCycles = prev.perPresetCycles,
                    )
                }
            }
            7 -> b.u32(2).let { t -> Incoming.AnalyticsUpdate { it.copy(totalTime = t) } }
            11 -> {
                val t = b.u32(2); val op = b.u32(6)
                Incoming.AnalyticsUpdate { it.copy(totalTime = t, totalOperationTime = op) }
            }
            13 -> {
                val counts = (0 until 5).map { b.u16(2 + it * 2) }
                Incoming.AnalyticsUpdate { it.copy(perPresetCycles = counts) }
            }
            else -> Incoming.Unknown(b)
        }
    }
}

// ---------------------------------------------------------------- OTA helpers

object Crc16 {
    /** CRC-16/CCITT-FALSE: poly 0x1021, init 0xFFFF, no reflection, no xorout. */
    fun ccittFalse(data: ByteArray, length: Int = data.size, init: Int = 0xFFFF): Int {
        var crc = init
        for (i in 0 until length) {
            crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1
                crc = crc and 0xFFFF
            }
        }
        return crc
    }
}
