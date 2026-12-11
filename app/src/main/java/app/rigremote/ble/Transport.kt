package app.rigremote.ble

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow

data class DeviceInfo(
    val model: String? = null,
    val serial: String? = null,
    val hardwareRev: String? = null,
    val softwareRev: String? = null,
    val manufacturer: String? = null,
) {
    /** "SW2-YYMMDD" part of the software revision. */
    val firmwareVersion: String? get() = softwareRev?.trim()?.removePrefix("//")?.trim()?.take(10)?.takeIf { it.isNotBlank() }
    /** Battery-board revision, e.g. "001". */
    val batteryFirmware: String? get() = softwareRev?.trim()?.removePrefix("//")?.trim()?.drop(11)?.trim()?.takeIf { it.isNotBlank() }
}

sealed interface TransportEvent {
    data class Notification(val bytes: ByteArray) : TransportEvent
    data class Disconnected(val reason: String) : TransportEvent
    data class Log(val text: String) : TransportEvent
}

data class FoundDevice(val address: String, val name: String?, val rssi: Int)

interface RigTransport {
    val events: SharedFlow<TransportEvent>
    val isMock: Boolean

    /** Connects, enables notifications and reads the Device Information service. Throws on failure. */
    suspend fun connect(address: String): DeviceInfo

    suspend fun disconnect()

    /** Write-without-response to the command characteristic. Returns false if the link refused it. */
    suspend fun write(bytes: ByteArray): Boolean

    /** Optional standard battery service (0x180F). Null if absent. */
    suspend fun readBatteryService(): Int?

    fun scan(): Flow<FoundDevice>
}
