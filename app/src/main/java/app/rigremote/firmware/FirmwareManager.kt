package app.rigremote.firmware

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.rigremote.data.SettingsStore
import app.rigremote.device.LogKind
import app.rigremote.device.RigRepository
import app.rigremote.protocol.Crc16
import app.rigremote.protocol.Incoming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface OtaState {
    data object Idle : OtaState
    data class Downloading(val pct: Int) : OtaState
    data class Sending(val sentBlocks: Int, val totalBlocks: Int) : OtaState
    data object Finishing : OtaState
    data object Done : OtaState
    data class Failed(val reason: String) : OtaState
}

/**
 * Optional firmware updates.
 *
 * Checking: runs in the background a few seconds after connecting, only if a network is present,
 * at most every 6 hours, with short timeouts. Failures are silent. The app never waits on it.
 * Installing: only when the user taps Install and confirms; never automatic, never forced.
 */
class FirmwareManager(
    private val context: Context,
    private val repo: RigRepository,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    companion object {
        const val MAIN_MANIFEST = "https://drdabber.app/ota/switch2/production-v2.1.0.json"
        const val BATTERY_MANIFEST = "https://drdabber.app/ota/switch2/battery/production-v1.1.6.json"
        private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
        private const val BLOCK = 16
        private const val ACK_EVERY = 128

        /** "SW2-261202" → 261202 (YYMMDD), or null. */
        fun dateCode(v: String?): Int? = v?.substringAfter('-', "")?.take(6)?.toIntOrNull()

        fun isNewer(latest: String?, installed: String?): Boolean {
            val l = dateCode(latest) ?: return false
            val i = dateCode(installed) ?: return false
            return l > i
        }
    }

    private val _ota = MutableStateFlow<OtaState>(OtaState.Idle)
    val ota: StateFlow<OtaState> = _ota.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    fun start() {
        scope.launch {
            repo.state.map { it.connected to it.info?.softwareRev }.distinctUntilChanged().collect { (connected, rev) ->
                if (connected && rev != null) {
                    delay(4_000) // let the connection and first UI updates finish first
                    checkNow(force = false)
                }
            }
        }
    }

    private fun online(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Returns a short human-readable result. Never throws. */
    suspend fun checkNow(force: Boolean): String {
        val s = settings.current()
        if (!force && !s.firmwareAutoCheck) return "Automatic checks are off"
        if (!force && System.currentTimeMillis() - s.fw.checkedAt < CHECK_INTERVAL_MS) return "Checked recently"
        if (!online()) return "Offline: will check next time you're online"
        _checking.value = true
        return try {
            val main = withContext(Dispatchers.IO) { fetchJson(MAIN_MANIFEST) }
            val battery = withContext(Dispatchers.IO) { runCatching { fetchJson(BATTERY_MANIFEST) }.getOrNull() }
            settings.saveFirmwareCheck(
                version = main.optString("version").ifBlank { null },
                url = main.optString("url").ifBlank { null },
                sha = main.optString("checksum").ifBlank { null },
                battery = battery?.optString("version")?.ifBlank { null },
            )
            repo.logInfo("Firmware check: latest ${main.optString("version")}, battery ${battery?.optString("version") ?: "?"}")
            "Latest is ${main.optString("version")}"
        } catch (e: Exception) {
            repo.logInfo("Firmware check failed: ${e.message}")
            "Couldn't reach the update server"
        } finally {
            _checking.value = false
        }
    }

    private fun fetchJson(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5_000; c.readTimeout = 5_000; c.useCaches = false
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().readText())
        } finally { c.disconnect() }
    }

    private suspend fun download(url: String, expectedSha: String?): ByteArray = withContext(Dispatchers.IO) {
        val name = url.substringAfterLast('/')
        val cached = File(context.cacheDir, "fw-$name")
        if (cached.exists() && (expectedSha == null || sha256(cached.readBytes()).equals(expectedSha, true))) {
            return@withContext cached.readBytes()
        }
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 15_000
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val total = c.contentLength.takeIf { it > 0 } ?: 200_000
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            c.inputStream.use { ins ->
                while (true) {
                    val n = ins.read(buf); if (n < 0) break
                    out.write(buf, 0, n)
                    _ota.value = OtaState.Downloading((out.size() * 100 / total).coerceAtMost(100))
                }
            }
            val bytes = out.toByteArray()
            if (expectedSha != null && !sha256(bytes).equals(expectedSha, true)) error("Checksum mismatch: download corrupted")
            cached.writeBytes(bytes)
            bytes
        } finally { c.disconnect() }
    }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Preconditions shown to the user before they can confirm. Empty = OK to install. */
    fun blockers(): List<String> {
        val st = repo.state.value
        val s = st.status
        val out = mutableListOf<String>()
        if (!st.connected) out += "Connect to the rig first"
        if (s?.sessionActive == true) out += "Stop the heat cycle first"
        if (s != null && s.battery < 40 && !s.charging) out += "Charge to at least 40% (or plug in)"
        return out
    }

    /** User-initiated main-firmware install. Writes go through the normal write pipeline (write lock applies). */
    fun install() {
        if (_ota.value is OtaState.Sending || _ota.value is OtaState.Downloading) return
        scope.launch {
            val fw = settings.current().fw
            val url = fw.url ?: run { _ota.value = OtaState.Failed("No firmware found. Check for updates first."); return@launch }
            val image = try {
                _ota.value = OtaState.Downloading(0)
                download(url, fw.sha256)
            } catch (e: Exception) {
                _ota.value = OtaState.Failed(e.message ?: "Download failed"); return@launch
            }
            _ota.value = transfer(image)
            if (_ota.value is OtaState.Done) settings.dismissFirmware(fw.latestVersion)
        }
    }

    /** Internal (not private) so tests can run it against the mock rig. */
    internal suspend fun transfer(raw: ByteArray): OtaState {
        val size = (raw.size + BLOCK - 1) / BLOCK * BLOCK
        val image = ByteArray(size) { if (it < raw.size) raw[it] else 0xFF.toByte() }
        val blocks = size / BLOCK
        val crc = Crc16.ccittFalse(image)
        repo.logInfo("OTA: ${raw.size} bytes, $blocks blocks, CRC ${"%04X".format(crc)}", LogKind.INFO)

        // Subscribe before sending anything so no acknowledgement can be missed.
        val acks = Channel<Incoming.OtaAck>(Channel.UNLIMITED)
        val listener = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            repo.incoming.filterIsInstance<Incoming.OtaAck>().collect { acks.send(it) }
        }
        try {
            return transferBlocks(image, size, blocks, crc, acks)
        } finally {
            listener.cancel()
        }
    }

    private suspend fun transferBlocks(image: ByteArray, size: Int, blocks: Int, crc: Int, acks: Channel<Incoming.OtaAck>): OtaState {

        val start = ByteArray(20) { 0xFF.toByte() }
        "ota start".toByteArray().copyInto(start)
        start[10] = (size ushr 24).toByte(); start[11] = (size ushr 16).toByte()
        start[12] = (size ushr 8).toByte(); start[13] = size.toByte()
        start[14] = (crc ushr 8).toByte(); start[15] = crc.toByte()
        if (!repo.send(start, "OTA start", bypassConfirm = true)) return OtaState.Failed("Could not start (is the write lock on?)")
        delay(1_000)
        while (acks.tryReceive().isSuccess) Unit // the rig's "OK" to the start frame

        for (i in 0 until blocks) {
            val f = ByteArray(20) { 0xFF.toByte() }
            f[0] = (i ushr 24).toByte(); f[1] = (i ushr 16).toByte(); f[2] = (i ushr 8).toByte(); f[3] = i.toByte()
            image.copyInto(f, 4, i * BLOCK, i * BLOCK + BLOCK)
            if (!repo.send(f, "OTA block $i", bypassConfirm = true, quiet = true)) return OtaState.Failed("Link lost at block $i")
            val sent = i + 1
            _ota.value = OtaState.Sending(sent, blocks)
            if (sent % ACK_EVERY == 0) {
                val ack = withTimeoutOrNull(15_000) { acks.receive() } ?: return OtaState.Failed("Rig stopped responding at block $sent")
                if (ack.crcA != null) {
                    val expect = Crc16.ccittFalse(image, sent * BLOCK)
                    if (ack.crcA != expect || ack.crcB != expect) return OtaState.Failed("CRC mismatch at block $sent. Aborted safely before finishing.")
                }
            }
        }
        _ota.value = OtaState.Finishing
        val fin = ByteArray(20) { 0xFF.toByte() }
        "ota finish".toByteArray().copyInto(fin)
        if (!repo.send(fin, "OTA finish", bypassConfirm = true)) return OtaState.Failed("Could not send finish")
        repo.logInfo("OTA finished. The rig will restart.")
        return OtaState.Done
    }

    fun reset() { _ota.value = OtaState.Idle }
}
