package app.rigremote.device

import android.content.Context
import app.rigremote.ble.AndroidBleTransport
import app.rigremote.ble.BlePermissions
import app.rigremote.ble.DeviceInfo
import app.rigremote.ble.FoundDevice
import app.rigremote.ble.MockRigTransport
import app.rigremote.ble.RigTransport
import app.rigremote.ble.TransportEvent
import app.rigremote.data.AppSettings
import app.rigremote.data.PendingRestore
import app.rigremote.data.SettingsStore
import app.rigremote.protocol.Analytics
import app.rigremote.protocol.Commands
import app.rigremote.protocol.HeatingProfile
import app.rigremote.protocol.Incoming
import app.rigremote.protocol.Limits
import app.rigremote.protocol.ON_BYTE
import app.rigremote.protocol.Op
import app.rigremote.protocol.Parser
import app.rigremote.protocol.SettingsFrame
import app.rigremote.protocol.StatusFrame
import app.rigremote.protocol.TempUnit
import app.rigremote.protocol.cToF
import app.rigremote.protocol.fToC
import app.rigremote.protocol.toHex
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Conn { IDLE, CONNECTING, CONNECTED, RECONNECTING }

data class PresetSlot(val slot: Int, val tempF: Int = 0, val tempC: Int = 0, val holdSeconds: Int = 30, val profileId: Int = HeatingProfile.STEADY.id)

data class ConfirmRequest(val label: String, val hex: String, val answer: CompletableDeferred<Boolean>)

data class RigState(
    val conn: Conn = Conn.IDLE,
    val address: String? = null,
    val name: String? = null,
    val info: DeviceInfo? = null,
    /** Optimistic view: device status with the user's not-yet-confirmed changes applied on top. */
    val status: StatusFrame? = null,
    val analytics: Analytics? = null,
    val presets: Map<Int, PresetSlot> = emptyMap(),
    val serial: String? = null,
    val cleaningActive: Boolean = false,
    val cleaningRemaining: Int = 0,
    val hwStatus: Incoming.HwStatus? = null,
    val stackReceived: Boolean = false,
    val lastError: String? = null,
    val isMock: Boolean = false,
    /** Live-temperature target the user asked for (°F), shown immediately while the write is pending. */
    val pendingLiveTargetF: Int? = null,
    val confirm: ConfirmRequest? = null,
) {
    val connected get() = conn == Conn.CONNECTED
    val unit: TempUnit get() = status?.unit ?: TempUnit.F
    val sessionActive get() = status?.sessionActive == true
    val activePreset: PresetSlot? get() = status?.preset?.let { presets[it] }
}

enum class LogKind { TX, RX, INFO, BLOCKED, ERROR }

private const val HOLD_REPLY_MS = 2_500L

/** Each Extend adds 10 s (from the official app: remaining = hold + 10 × extend); the rig takes 0–9. */
const val EXTEND_STEP_S = 10
const val MAX_EXTEND = 9
data class LogEntry(val time: Long, val kind: LogKind, val text: String, val hex: String = "")

/** Fields the user can change optimistically; each is held for a short time against stale device frames. */
private enum class Field { PRESET, LIGHT, BRIGHTNESS, HAPTICS, AUTO_OFF, UNIT, SESSION, SHIFT, EXTEND }

class RigRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
) {
    private val real = AndroidBleTransport(context)
    val mock = MockRigTransport()
    private var transport: RigTransport = real
    private var eventsJob: Job? = null
    private var connectJob: Job? = null
    private var reconnectJob: Job? = null

    private val _state = MutableStateFlow(RigState())
    val state: StateFlow<RigState> = _state.asStateFlow()

    private val _log = MutableStateFlow<List<LogEntry>>(emptyList())
    val log: StateFlow<List<LogEntry>> = _log.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages

    /** Raw incoming frames for listeners such as the firmware updater. */
    private val _incoming = MutableSharedFlow<Incoming>(extraBufferCapacity = 64)
    val incoming: SharedFlow<Incoming> = _incoming

    @Volatile var foreground = true
    @Volatile private var cfg = AppSettings()
    private var deviceStatus: StatusFrame? = null
    private val overrides = mutableMapOf<Field, Long>()
    private var nameBuffer = ""
    private var packetCount = 0

    private val writeMutex = Mutex()
    private var lastWriteAt = 0L
    private val settingsKick = Channel<Unit>(Channel.CONFLATED)
    private val liveKick = Channel<Int>(Channel.CONFLATED)

    init {
        scope.launch {
            settings.flow.collect { s ->
                val mockChanged = s.mockMode != cfg.mockMode || eventsJob == null
                cfg = s
                if (mockChanged) switchTransport(s.mockMode)
            }
        }
        scope.launch { settingsWriter() }
        scope.launch { liveWriter() }
    }

    // ------------------------------------------------------------------ logging

    fun logInfo(text: String, kind: LogKind = LogKind.INFO, hex: String = "") {
        _log.update { (it + LogEntry(System.currentTimeMillis(), kind, text, hex)).takeLast(800) }
    }

    fun clearLog() { _log.value = emptyList() }

    private fun toast(msg: String) { _messages.tryEmit(msg) }

    /** Shows a short message in the app (snackbar). */
    fun notify(msg: String) = toast(msg)

    // ------------------------------------------------------------------ connection

    private suspend fun switchTransport(useMock: Boolean) {
        if (_state.value.conn != Conn.IDLE) runCatching { transport.disconnect() }
        transport = if (useMock) mock else real
        _state.update { RigState(isMock = useMock) }
        eventsJob?.cancel()
        eventsJob = scope.launch { transport.events.collect { onTransportEvent(it) } }
        logInfo(if (useMock) "Mock device mode ON" else "Real Bluetooth mode")
    }

    fun scan(): Flow<FoundDevice> = transport.scan()

    /** Called at app start: reconnects straight to the remembered rig without scanning. */
    fun autoConnectIfRemembered() = scope.launch {
        val s = settings.flow.first()
        cfg = s
        if (eventsJob == null) switchTransport(s.mockMode)
        val addr = s.lastAddress ?: return@launch
        if (!s.autoReconnect) return@launch
        if (_state.value.conn != Conn.IDLE) return@launch
        if (!transport.isMock && (!BlePermissions.granted(context) || !BlePermissions.bluetoothOn(context))) return@launch
        connect(addr, s.lastName)
    }

    fun connect(address: String, name: String?) {
        reconnectJob?.cancel()
        connectJob?.cancel()
        connectJob = scope.launch { doConnect(address, name, reconnecting = false) }
    }

    private suspend fun doConnect(address: String, name: String?, reconnecting: Boolean): Boolean {
        _state.update {
            it.copy(conn = if (reconnecting) Conn.RECONNECTING else Conn.CONNECTING, address = address,
                name = name ?: it.name, lastError = null, isMock = transport.isMock)
        }
        logInfo("Connecting to $address")
        return try {
            packetCount = 0; deviceStatus = null; overrides.clear()
            val info = transport.connect(address)
            _state.update { it.copy(conn = Conn.CONNECTED, info = info, stackReceived = false, status = null) }
            logInfo("Connected. FW ${info.softwareRev ?: "?"}, model ${info.model ?: "?"}")
            settings.setLastDevice(address, name ?: _state.value.name)
            afterConnect()
            true
        } catch (e: Exception) {
            // Rethrow only if this job itself was cancelled. A timeout inside the transport is also a
            // CancellationException; letting it escape would end the reconnect loop and leave the
            // screen stuck on "Connecting…".
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            logInfo("Connect failed: ${e.message}", LogKind.ERROR)
            _state.update { it.copy(conn = if (reconnecting) Conn.RECONNECTING else Conn.IDLE, lastError = e.message) }
            false
        }
    }

    private suspend fun afterConnect() {
        if (cfg.clockSyncOnConnect) {
            val now = ZonedDateTime.now(ZoneOffset.UTC)
            send(Commands.clockSync(now.year, now.monthValue, now.dayOfMonth, now.hour, now.minute), "Clock sync")
        }
        // If a live-temperature override was left behind (app killed mid-session), put the preset back.
        val status = withTimeoutOrNull(5_000) { state.first { it.status != null } }?.status
        if (status != null && !status.sessionActive) restorePresetIfNeeded()
    }

    fun disconnect(forget: Boolean = false) = scope.launch {
        reconnectJob?.cancel(); connectJob?.cancel()
        runCatching { transport.disconnect() }
        _state.update { RigState(isMock = transport.isMock) }
        if (forget) settings.setLastDevice(null, null)
    }

    private fun scheduleReconnect() {
        val addr = _state.value.address ?: return
        if (!cfg.autoReconnect) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            var backoff = 1_000L
            _state.update { it.copy(conn = Conn.RECONNECTING) }
            while (true) {
                if (!foreground) { delay(2_000); continue }
                if (doConnect(addr, _state.value.name, reconnecting = true)) return@launch
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(15_000)
            }
        }
    }

    private fun onTransportEvent(e: TransportEvent) {
        when (e) {
            is TransportEvent.Log -> logInfo(e.text)
            is TransportEvent.Disconnected -> {
                logInfo("Disconnected: ${e.reason}")
                val wasConnected = _state.value.conn == Conn.CONNECTED
                _state.value.confirm?.answer?.complete(false)
                _state.update { it.copy(conn = Conn.IDLE, confirm = null) }
                if (e.reason != "user" && wasConnected) scheduleReconnect()
            }
            is TransportEvent.Notification -> {
                val parsed = Parser.parse(e.bytes)
                if (parsed !is Incoming.Status || cfg.debugUnlocked) {
                    logInfo(describe(parsed), LogKind.RX, e.bytes.toHex())
                }
                apply(parsed)
                _incoming.tryEmit(parsed)
            }
        }
    }

    private fun describe(i: Incoming): String = when (i) {
        is Incoming.Status -> "Status: ${i.s.liveTemp}°${i.s.unit} batt ${i.s.battery}% preset ${i.s.preset} session ${i.s.sessionState}"
        is Incoming.AnalyticsUpdate -> "Analytics"
        is Incoming.PresetTemp -> "Preset ${i.slot} temp ${i.tempF}F/${i.tempC}C"
        is Incoming.PresetProfile -> "Preset ${i.slot} profile ${HeatingProfile.of(i.profileId)?.label ?: i.profileId}"
        is Incoming.PresetHold -> "Preset ${i.slot} hold ${i.seconds}s"
        is Incoming.NamePart -> "Name part: ${i.text}"
        is Incoming.OtaAck -> "OTA ack"
        is Incoming.Unknown -> "Unknown frame"
        else -> i::class.simpleName ?: "frame"
    }

    // ------------------------------------------------------------------ incoming

    private fun apply(i: Incoming) {
        packetCount++
        when (i) {
            is Incoming.Status -> onStatus(i.s)
            is Incoming.AnalyticsUpdate -> _state.update { it.copy(analytics = i.apply(it.analytics ?: Analytics())) }
            is Incoming.PresetTemp -> updatePreset(i.slot) { it.copy(tempF = i.tempF, tempC = i.tempC) }
            is Incoming.PresetProfile -> updatePreset(i.slot) { it.copy(profileId = i.profileId) }
            is Incoming.PresetHold -> updatePreset(i.slot) { it.copy(holdSeconds = i.seconds) }
            is Incoming.NamePart -> {
                nameBuffer = if (i.first) i.text else nameBuffer + i.text
                if (!i.first) {
                    val n = nameBuffer.trim()
                    if (n.isNotEmpty()) {
                        _state.update { it.copy(name = n) }
                        scope.launch { settings.setLastDevice(_state.value.address, n) }
                    }
                }
            }
            is Incoming.Serial -> _state.update { it.copy(serial = i.serial) }
            is Incoming.StackEnd -> _state.update { it.copy(stackReceived = true) }
            is Incoming.HwStatus -> _state.update { it.copy(hwStatus = i) }
            is Incoming.Cleaning -> _state.update { it.copy(cleaningActive = i.active, cleaningRemaining = i.remaining) }
            else -> Unit
        }
    }

    private fun updatePreset(slot: Int, f: (PresetSlot) -> PresetSlot) =
        _state.update { s -> s.copy(presets = s.presets + (slot to f(s.presets[slot] ?: PresetSlot(slot)))) }

    private fun onStatus(dev: StatusFrame) {
        // Compare the rig's own reports, not the optimistic view: after the user taps Stop the
        // optimistic view is already "inactive", so the transition would otherwise be missed.
        val prevDeviceActive = deviceStatus?.sessionActive == true
        deviceStatus = dev
        val merged = merge(dev)
        _state.update { it.copy(status = merged, pendingLiveTargetF = if (!merged.sessionActive) null else it.pendingLiveTargetF) }
        if (prevDeviceActive && !dev.sessionActive) {
            scope.launch {
                restorePresetIfNeeded()
                if (!cfg.writeLock || transport.isMock) send(Commands.requestAnalytics(), "Refresh dab count")
            }
        }
    }

    private fun held(f: Field) = (overrides[f] ?: 0) > System.currentTimeMillis()

    /** Device values win, except for fields the user changed in the last couple of seconds. */
    private fun merge(dev: StatusFrame): StatusFrame {
        val local = _state.value.status ?: return dev
        return dev.copy(
            preset = if (held(Field.PRESET)) local.preset else dev.preset,
            lightMode = if (held(Field.LIGHT)) local.lightMode else dev.lightMode,
            brightness = if (held(Field.BRIGHTNESS)) local.brightness else dev.brightness,
            haptics = if (held(Field.HAPTICS)) local.haptics else dev.haptics,
            autoOffMinutes = if (held(Field.AUTO_OFF)) local.autoOffMinutes else dev.autoOffMinutes,
            unit = if (held(Field.UNIT)) local.unit else dev.unit,
            sessionState = if (held(Field.SESSION)) local.sessionState else dev.sessionState,
            sessionSecondsRemaining = if (held(Field.SESSION)) local.sessionSecondsRemaining else dev.sessionSecondsRemaining,
            tempShift = if (held(Field.SHIFT)) local.tempShift else dev.tempShift,
            sessionExtend = if (held(Field.EXTEND)) local.sessionExtend else dev.sessionExtend,
        )
    }

    private fun optimistic(field: Field, holdMs: Long = 2_500, f: (StatusFrame) -> StatusFrame): Boolean {
        val cur = _state.value.status ?: run { toast("Waiting for the rig to report its status…"); return false }
        overrides[field] = System.currentTimeMillis() + holdMs
        _state.update { it.copy(status = f(cur)) }
        return true
    }

    // ------------------------------------------------------------------ writing

    /**
     * Every write goes through here: dangerous-command block, write lock (real device), optional
     * per-write confirmation, then the link. Returns true if the frame was handed to the radio.
     */
    suspend fun send(bytes: ByteArray, label: String, bypassConfirm: Boolean = false, quiet: Boolean = false): Boolean {
        val hex = bytes.toHex()
        if (!_state.value.connected) { if (!quiet) logInfo("$label: not connected", LogKind.BLOCKED, hex); return false }
        val op = bytes.firstOrNull()?.toInt()?.and(0xFF)
        if (op in Op.DANGEROUS && !cfg.allowDangerous) {
            logInfo("$label: blocked (factory/provisioning command)", LogKind.BLOCKED, hex)
            toast("Blocked a factory/provisioning command"); return false
        }
        if (cfg.writeLock && !transport.isMock) {
            logInfo("$label: write lock is ON", LogKind.BLOCKED, hex)
            toast("Write lock is on. Turn it off in Debug to send commands."); return false
        }
        if (cfg.confirmEachWrite && !transport.isMock && !bypassConfirm) {
            val req = ConfirmRequest(label, hex, CompletableDeferred())
            _state.update { it.copy(confirm = req) }
            val ok = req.answer.await()
            _state.update { if (it.confirm === req) it.copy(confirm = null) else it }
            if (!ok) { logInfo("$label: rejected by you", LogKind.BLOCKED, hex); return false }
        }
        return writeMutex.withLock {
            val wait = 25 - (System.currentTimeMillis() - lastWriteAt)
            if (wait > 0) delay(wait)
            val ok = runCatching { transport.write(bytes) }.getOrDefault(false)
            lastWriteAt = System.currentTimeMillis()
            if (!quiet) logInfo(label + if (ok) "" else " (FAILED)", if (ok) LogKind.TX else LogKind.ERROR, hex)
            ok
        }
    }

    fun sendRaw(bytes: ByteArray) = scope.launch { send(bytes, "Raw command") }

    fun answerConfirm(allow: Boolean) { _state.value.confirm?.answer?.complete(allow) }

    /** Builds the full-state 0xB9 frame from the optimistic status. */
    private fun settingsFrame(s: StatusFrame) = Commands.settings(
        SettingsFrame(
            preset = s.preset.coerceIn(1, 5),
            lightMode = s.lightMode,
            autoOffMinutes = s.autoOffMinutes,
            unit = s.unit,
            sessionOn = s.sessionActive,
            haptics = s.haptics,
            sessionExtend = s.sessionExtend.coerceIn(0, 9),
            brightness = s.brightness.coerceIn(0, 100),
            tempShift = s.tempShift.coerceIn(-127, 127),
        )
    )

    /** Debounces rapid changes (sliders, repeated taps) into one settings frame, at most every 100 ms. */
    private suspend fun settingsWriter() {
        for (u in settingsKick) {
            delay(200)
            settingsKick.tryReceive()
            val since = System.currentTimeMillis() - lastWriteAt
            if (since < 100) delay(100 - since)
            val s = _state.value.status ?: continue
            send(settingsFrame(s), "Settings")
        }
    }

    private fun pushSettings() { settingsKick.trySend(Unit) }

    private suspend fun pushSettingsNow(label: String) {
        val s = _state.value.status ?: return
        send(settingsFrame(s), label)
    }

    // ------------------------------------------------------------------ user actions

    fun setLight(mode: Int) { if (optimistic(Field.LIGHT) { it.copy(lightMode = mode) }) pushSettings() }
    fun setBrightness(v: Int) { if (optimistic(Field.BRIGHTNESS) { it.copy(brightness = v.coerceIn(0, 100)) }) pushSettings() }
    fun setHaptics(on: Boolean) { if (optimistic(Field.HAPTICS) { it.copy(haptics = on) }) pushSettings() }
    fun setAutoOff(min: Int) {
        if (optimistic(Field.AUTO_OFF) { it.copy(autoOffMinutes = min.coerceIn(Limits.AUTO_OFF_MIN, Limits.AUTO_OFF_MAX)) }) pushSettings()
    }
    fun setUnit(u: TempUnit) { if (optimistic(Field.UNIT) { it.copy(unit = u) }) pushSettings() }

    fun selectPreset(slot: Int) = scope.launch {
        if (_state.value.status?.preset != slot) restorePresetIfNeeded()
        if (optimistic(Field.PRESET) { it.copy(preset = slot) }) pushSettings()
    }

    fun startSession() = scope.launch {
        if (!optimistic(Field.SESSION, 4_000) {
                it.copy(sessionState = ON_BYTE, tempShift = 0, sessionExtend = 0)
            }) return@launch
        overrides[Field.SHIFT] = System.currentTimeMillis() + 2_000
        if (!pushSessionNowOrRevert("Start heat cycle")) return@launch
    }

    fun stopSession() = scope.launch {
        if (!optimistic(Field.SESSION, 4_000) { it.copy(sessionState = 0, sessionSecondsRemaining = 0) }) return@launch
        if (pushSessionNowOrRevert("Stop heat cycle")) {
            _state.update { it.copy(pendingLiveTargetF = null) }
            delay(150)
            restorePresetIfNeeded()
        }
    }

    private suspend fun pushSessionNowOrRevert(label: String): Boolean {
        val s = _state.value.status ?: return false
        val ok = send(settingsFrame(s), label)
        if (!ok) {
            overrides.remove(Field.SESSION)
            deviceStatus?.let { d -> _state.update { it.copy(status = merge(d)) } }
        }
        return ok
    }

    fun extendSession() {
        val now = _state.value.status?.sessionExtend ?: return
        if (now >= MAX_EXTEND) { toast("Already extended the most the rig allows (+${MAX_EXTEND * EXTEND_STEP_S}s)"); return }
        if (optimistic(Field.EXTEND) { it.copy(sessionExtend = (it.sessionExtend + 1).coerceAtMost(MAX_EXTEND)) }) pushSettings()
    }

    // ------------------------------------------------------------------ live temperature

    /** Saved temperature (°F) of any slot, ignoring a temporary live override. */
    fun savedSlotTempF(slot: Int, st: RigState = _state.value): Int? {
        val pr = cfg.pendingRestore
        if (pr != null && pr.address == st.address && pr.slot == slot) return pr.tempF
        return st.presets[slot]?.tempF?.takeIf { it > 0 }
    }

    /** The preset's real (saved) temperature in °F, ignoring any temporary override. */
    fun savedPresetTempF(st: RigState = _state.value): Int? {
        val slot = st.status?.preset ?: return null
        val pr = cfg.pendingRestore
        if (pr != null && pr.address == st.address && pr.slot == slot) return pr.tempF
        return st.presets[slot]?.tempF?.takeIf { it > 0 }
    }

    private fun shiftToF(shift: Int, unit: TempUnit) =
        if (cfg.shiftInFahrenheit || unit == TempUnit.F) shift else (shift * 9.0 / 5.0).roundToInt()

    /** Current target in °F during a session: preset (or override) plus offset. */
    fun liveTargetF(st: RigState = _state.value): Int? {
        st.pendingLiveTargetF?.let { return it }
        val s = st.status ?: return null
        val slotTemp = st.presets[s.preset]?.tempF?.takeIf { it > 0 } ?: return null
        return (slotTemp + shiftToF(s.tempShift, s.unit)).coerceIn(Limits.TEMP_MIN_F, Limits.TEMP_MAX_F)
    }

    /** True when the current live target is being held by a temporary preset override. */
    fun overrideActive(st: RigState = _state.value): Boolean {
        val pr = cfg.pendingRestore ?: return false
        return pr.address == st.address && pr.slot == st.status?.preset
    }

    /** Request a live temperature (°F) for the running session. Never changes the saved preset permanently. */
    fun setLiveTarget(targetF: Int) {
        val t = targetF.coerceIn(Limits.TEMP_MIN_F, Limits.TEMP_MAX_F)
        _state.update { it.copy(pendingLiveTargetF = t) }
        liveKick.trySend(t)
    }

    private suspend fun liveWriter() {
        for (first in liveKick) {
            delay(250)
            val target = liveKick.tryReceive().getOrNull() ?: first
            applyLiveTarget(target)
        }
    }

    private suspend fun applyLiveTarget(targetF: Int) {
        val st = _state.value
        val s = st.status ?: return
        val slot = s.preset.coerceIn(1, 5)
        val baseF = savedPresetTempF(st) ?: return
        val deltaF = targetF - baseF
        val deltaShift = if (cfg.shiftInFahrenheit || s.unit == TempUnit.F) deltaF else (deltaF * 5.0 / 9.0).roundToInt()

        if (abs(deltaShift) <= cfg.shiftLimit) {
            // Fits in the session offset: put the preset back if we had overridden it, then set the offset.
            restorePresetIfNeeded()
            optimistic(Field.SHIFT) { it.copy(tempShift = deltaShift) }
            pushSettingsNow("Live temp ${targetF}°F (offset ${if (deltaShift >= 0) "+" else ""}$deltaShift)")
        } else {
            // Outside the offset range: temporarily write the target into the active preset, restore it later.
            if (cfg.pendingRestore == null || cfg.pendingRestore?.slot != slot) {
                val orig = st.presets[slot] ?: return
                val pr = PendingRestore(st.address ?: return, slot, orig.tempF, orig.tempC)
                settings.setPendingRestore(pr); cfg = cfg.copy(pendingRestore = pr)
            }
            val ok = send(Commands.presetTemp(slot, targetF, fToC(targetF)), "Live temp ${targetF}°F (temporary preset value)")
            if (ok) {
                updatePreset(slot) { it.copy(tempF = targetF, tempC = fToC(targetF)) }
                if (s.tempShift != 0) {
                    optimistic(Field.SHIFT) { it.copy(tempShift = 0) }
                    delay(120)
                    pushSettingsNow("Clear offset")
                }
            }
        }
        delay(1_500)
        _state.update { if (it.pendingLiveTargetF == targetF) it.copy(pendingLiveTargetF = null) else it }
    }

    /** Writes back the original preset temperature after a temporary live override. */
    suspend fun restorePresetIfNeeded() {
        val pr = cfg.pendingRestore ?: return
        if (pr.address != _state.value.address) return
        val ok = send(Commands.presetTemp(pr.slot, pr.tempF, pr.tempC), "Restore preset ${pr.slot} to ${pr.tempF}°F")
        if (ok) {
            updatePreset(pr.slot) { it.copy(tempF = pr.tempF, tempC = pr.tempC) }
            settings.setPendingRestore(null); cfg = cfg.copy(pendingRestore = null)
        }
    }

    // ------------------------------------------------------------------ presets / device

    /**
     * One-tap favourite. During a heat cycle it only changes this session's temperature. Otherwise
     * it uses a rig preset that already matches, or writes the favourite into the active slot,
     * then starts heating. Returns the slot used, or null if nothing was done.
     */
    suspend fun quickStart(tempF: Int, holdSeconds: Int, profile: HeatingProfile): Int? {
        val st = _state.value
        val s = st.status ?: return null
        if (!st.connected) return null
        if (s.sessionActive) { setLiveTarget(tempF); return s.preset }
        val match = st.presets.values.firstOrNull { it.tempF == tempF && it.holdSeconds == holdSeconds && it.profileId == profile.id }
        val slot = match?.slot ?: s.preset.coerceIn(1, 5)
        if (match == null && !savePresetToDevice(slot, tempF, holdSeconds, profile)) return null
        selectPreset(slot).join()
        startSession().join()
        return slot
    }

    /** Writes a preset into a device slot: temperature, hold time, then heating profile. */
    suspend fun savePresetToDevice(slot: Int, tempF: Int, holdSeconds: Int, profile: HeatingProfile): Boolean {
        require(slot in 1..5)
        val t = tempF.coerceIn(Limits.TEMP_MIN_F, Limits.TEMP_MAX_F)
        val h = holdSeconds.coerceIn(Limits.HOLD_MIN, if (cfg.allowLongHold) Limits.HOLD_MAX_EXPERIMENTAL else Limits.HOLD_MAX)
        // Writing a slot that has a pending live override replaces what we would restore.
        cfg.pendingRestore?.takeIf { it.slot == slot }?.let { settings.setPendingRestore(null); cfg = cfg.copy(pendingRestore = null) }
        // Each value is shown before it's sent, so the rig's own report (which can arrive at once) has the last word.
        val before = _state.value.presets[slot]
        val revert = { if (before != null) updatePreset(slot) { before } }
        updatePreset(slot) { it.copy(tempF = t, tempC = fToC(t)) }
        if (!send(Commands.presetTemp(slot, t, fToC(t)), "Preset $slot temp $t°F")) { revert(); return false }
        delay(250)
        // Listen before sending: the rig answers with the hold time it actually stored.
        val reply = scope.async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(HOLD_REPLY_MS) { incoming.filterIsInstance<Incoming.PresetHold>().first { it.slot == slot } }
        }
        updatePreset(slot) { it.copy(holdSeconds = h) }
        if (!send(Commands.presetHold(slot, h), "Preset $slot hold ${h}s")) { reply.cancel(); revert(); return false }
        scope.launch { reportHoldReply(slot, h, reply.await()) }
        if (profile != HeatingProfile.CUSTOM) {
            delay(250)
            updatePreset(slot) { it.copy(profileId = profile.id) }
            if (!send(Commands.presetProfile(slot, profile), "Preset $slot profile ${profile.label}")) { revert(); return false }
        }
        return true
    }

    /** Tells the user plainly what the rig did with a hold time, instead of quietly showing the old one. */
    private fun reportHoldReply(slot: Int, sent: Int, reply: Incoming.PresetHold?) {
        when {
            reply == null -> logInfo("Preset $slot hold ${sent}s: the rig didn't report back within ${HOLD_REPLY_MS / 1000}s", LogKind.INFO)
            reply.seconds == sent -> {
                logInfo("Preset $slot hold ${sent}s: confirmed by the rig", LogKind.INFO)
                if (sent > Limits.HOLD_MAX) toast("The rig accepted a ${sent}s hold on preset $slot")
            }
            else -> {
                logInfo("Preset $slot hold ${sent}s: the rig kept ${reply.seconds}s", LogKind.INFO)
                updatePreset(slot) { it.copy(holdSeconds = reply.seconds) }
                toast("The rig kept preset $slot at ${reply.seconds}s; it didn't accept ${sent}s")
            }
        }
    }

    /** Sets the active preset's temperature (the draggable marker on the dial). Saved on the rig. */
    fun setActivePresetTempF(tempF: Int) = scope.launch {
        val st = _state.value
        val slot = st.status?.preset?.coerceIn(1, 5) ?: return@launch
        val t = tempF.coerceIn(Limits.TEMP_MIN_F, Limits.TEMP_MAX_F)
        // An explicit new preset value replaces anything a live override would have restored.
        cfg.pendingRestore?.takeIf { it.slot == slot }?.let { settings.setPendingRestore(null); cfg = cfg.copy(pendingRestore = null) }
        val before = st.presets[slot]
        updatePreset(slot) { it.copy(tempF = t, tempC = fToC(t)) }
        if (!send(Commands.presetTemp(slot, t, fToC(t)), "Preset $slot temp $t°F (dial)") && before != null) {
            updatePreset(slot) { before }
        }
    }

    suspend fun renameDevice(newName: String): Boolean {
        val clean = newName.filter { it.code in 0x20..0x7E }.trim().take(Limits.NAME_MAX)
        if (clean.isEmpty()) return false
        val (a, b) = Commands.rename(clean)
        if (!send(a, "Rename (1/2)")) return false
        delay(100)
        if (!send(b, "Rename (2/2)")) return false
        _state.update { it.copy(name = clean) }
        settings.setLastDevice(_state.value.address, clean)
        return true
    }

    fun requestAnalytics() = scope.launch { send(Commands.requestAnalytics(), "Request analytics") }
    fun syncClock() = scope.launch {
        val now = ZonedDateTime.now(ZoneOffset.UTC)
        send(Commands.clockSync(now.year, now.monthValue, now.dayOfMonth, now.hour, now.minute), "Clock sync")
    }
    fun setCleaning(start: Boolean) = scope.launch { send(Commands.cleaning(start), if (start) "Start cleaning assist" else "Stop cleaning assist") }

    suspend fun readBatteryService(): Int? {
        val v = runCatching { transport.readBatteryService() }.getOrNull()
        logInfo("Battery service 0x180F read: ${v?.let { "$it%" } ?: "not present"}")
        return v
    }

    fun simulateLinkLoss() { if (transport.isMock) mock.simulateLinkLoss() }

    /** Converts a temperature typed in the display unit to °F. */
    fun toF(value: Int, unit: TempUnit) = if (unit == TempUnit.F) value else cToF(value)
}
