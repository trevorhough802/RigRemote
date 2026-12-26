package app.rigremote.ui

import app.rigremote.community.CommunityService
import app.rigremote.community.Leaderboard
import app.rigremote.community.Player
import app.rigremote.cloud.CommunitySync
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.rigremote.RigApp
import app.rigremote.ble.FoundDevice
import app.rigremote.data.AppSettings
import app.rigremote.data.Backup
import app.rigremote.data.BatteryEstimator
import app.rigremote.data.Estimate
import app.rigremote.data.HeatCycle
import app.rigremote.data.LibraryPreset
import app.rigremote.data.SlotName
import app.rigremote.data.TempStat
import app.rigremote.firmware.FirmwareManager
import app.rigremote.protocol.HeatingProfile
import app.rigremote.protocol.TempUnit
import app.rigremote.protocol.fToC
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app as RigApp
    val repo = c.repo
    val firmware = c.firmware
    private val settingsStore = c.settings
    private val db = c.db

    val state = repo.state
    val log = repo.log
    val messages = repo.messages
    val ota = firmware.ota
    val fwChecking = firmware.checking
    val chargeEta = c.charge.eta
    val updater = c.updater
    val update = c.updater.state

    val settings: StateFlow<AppSettings> = settingsStore.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    /** False until the saved settings have been read once, so the UI doesn't flash the wrong screen. */
    val settingsLoaded: StateFlow<Boolean> = settingsStore.flow.map { true }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val cycles: StateFlow<List<HeatCycle>> = db.cycles().recent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val usable = db.cycles().usable().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    // ---- account + community (sample data until the build has Firebase settings)
    val cloud = c.cloud
    val cloudUser = cloud.user
    val community: CommunityService = c.community

    /** The name others would see: your chosen one, else the rig's, else your account's first name. */
    val communityName: StateFlow<String> = combine(settings, state, cloudUser) { s, st, u ->
        CommunitySync.displayName(s.communityName, st.name ?: s.lastName, u?.name)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "You")

    private val you = combine(settings, state, communityName, cloudUser) { s, st, name, u ->
        val dabs = st.analytics?.totalHeatingCycles ?: s.lastDabs
        when {
            !s.joinLeaderboard || dabs == null -> null
            community.isPreview -> Player("you", name, dabs, isYou = true)
            else -> u?.let { Player(it.uid, name, dabs, isYou = true) }
        }
    }.distinctUntilChanged()

    /** Null while hidden, signed out (online mode) or still loading. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val leaderboard: StateFlow<Leaderboard?> = combine(settings.map { it.showLeaderboard }, cloudUser.map { it != null }) { show, signedIn ->
        show && (community.isPreview || signedIn)
    }.distinctUntilChanged().flatMapLatest { on -> if (on) community.leaderboard(you) else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun signIn(activity: android.app.Activity, onDone: (String) -> Unit, onBackupFound: (Pair<String, Backup.Summary>) -> Unit) = viewModelScope.launch {
        cloud.signIn(activity).fold(
            { u ->
                onDone("Signed in as ${u.email ?: u.name ?: "your Google account"}")
                // New phone or reinstall: offer the account's backup straight away.
                runCatching { cloud.downloadBackup() }.getOrNull()?.let { json ->
                    runCatching { json to backup.summarize(json) }.getOrNull()?.let(onBackupFound)
                }
            },
            { onDone(it.message ?: "Sign-in didn't work") },
        )
    }

    fun signOut() = viewModelScope.launch { cloud.signOut() }

    fun cloudBackupNow(onDone: (String) -> Unit) = viewModelScope.launch {
        onDone(runCatching { cloud.uploadBackup(backup.export()) }.fold(
            { settingsStore.setLastCloudBackup(System.currentTimeMillis()); "Backed up to your Google account" },
            { "Backup didn't go through: ${it.message}" },
        ))
    }

    fun readCloudBackup(onRead: (Result<Pair<String, Backup.Summary>>) -> Unit) = viewModelScope.launch {
        onRead(runCatching {
            val json = cloud.downloadBackup() ?: error("There's no backup in this account yet")
            json to backup.summarize(json)
        })
    }

    fun setAutoCloudBackup(v: Boolean) = viewModelScope.launch { settingsStore.setAutoCloudBackup(v) }

    fun setShowLeaderboard(v: Boolean) = viewModelScope.launch { settingsStore.setShowLeaderboard(v) }
    fun setJoinLeaderboard(v: Boolean) = viewModelScope.launch { settingsStore.setJoinLeaderboard(v) }
    fun setShowGlobe(v: Boolean) = viewModelScope.launch { settingsStore.setShowGlobe(v) }
    fun setJoinGlobe(v: Boolean) = viewModelScope.launch { settingsStore.setJoinGlobe(v) }
    fun setCommunityName(v: String?) = viewModelScope.launch { settingsStore.setCommunityName(v) }

    val tempStats: StateFlow<List<TempStat>> = usable.map { BatteryEstimator.stats(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val library: StateFlow<List<LibraryPreset>> = db.presets().library().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val slotNames: StateFlow<Map<Int, String>> = state.map { it.address }.distinctUntilChanged()
        .flatMapLatest { addr -> if (addr == null) flowOf(emptyList()) else db.presets().slotNames(addr) }
        .map { list -> list.associate { it.slot to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val estimate: StateFlow<Estimate> = combine(usable, state) { cycles, st ->
        val s = st.status
        BatteryEstimator.estimate(cycles, repo.savedPresetTempF(st) ?: st.activePreset?.tempF, s?.battery, s?.charging == true)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Estimate.Unavailable)

    /** Firmware update available and not dismissed for this version. */
    val firmwareAvailable: StateFlow<String?> = combine(settings, state) { s, st ->
        val installed = st.info?.firmwareVersion
        val latest = s.fw.latestVersion
        if (FirmwareManager.isNewer(latest, installed) && latest != s.fw.dismissedVersion) latest else null
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val batteryFirmwareAvailable: StateFlow<String?> = combine(settings, state) { s, st ->
        val installed = st.info?.batteryFirmware
        val latest = s.fw.batteryLatest
        if (latest != null && installed != null && latest > installed) latest else null
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // ---------------------------------------------------------------- scanning
    private val _found = MutableStateFlow<List<FoundDevice>>(emptyList())
    val found = _found.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning = _scanning.asStateFlow()
    private var scanJob: Job? = null

    fun startScan() {
        scanJob?.cancel()
        _found.value = emptyList()
        _scanning.value = true
        scanJob = viewModelScope.launch {
            val timeout = launch { kotlinx.coroutines.delay(15_000); stopScan() }
            repo.scan().catch { e -> repo.logInfo("Scan error: ${e.message}") }.collect { d ->
                _found.value = (_found.value.filterNot { it.address == d.address } + d).sortedByDescending { it.rssi }
            }
            timeout.cancel(); _scanning.value = false
        }
    }

    fun stopScan() { scanJob?.cancel(); _scanning.value = false }

    fun connect(d: FoundDevice) { stopScan(); repo.connect(d.address, d.name) }

    // ---------------------------------------------------------------- presets
    fun renameSlot(slot: Int, name: String) = viewModelScope.launch {
        val addr = state.value.address ?: return@launch
        db.presets().setSlotName(SlotName(addr, slot, name.trim().take(24)))
    }

    fun saveSlot(slot: Int, name: String, temp: Int, unit: TempUnit, hold: Int, profile: HeatingProfile) = viewModelScope.launch {
        renameSlot(slot, name)
        repo.savePresetToDevice(slot, repo.toF(temp, unit), hold, profile)
    }

    fun saveToLibrary(name: String, tempF: Int, hold: Int, profileId: Int) = viewModelScope.launch {
        db.presets().upsert(LibraryPreset(name = name.trim().ifEmpty { "Preset" }, tempF = tempF, tempC = fToC(tempF), holdSeconds = hold, profileId = profileId))
    }

    fun updateLibrary(p: LibraryPreset) = viewModelScope.launch { db.presets().upsert(p) }
    fun deleteLibrary(id: Long) = viewModelScope.launch { db.presets().delete(id) }

    /** Pinned library presets, in pin order (deleted ones drop out). */
    val favorites: StateFlow<List<LibraryPreset>> = combine(settings, library) { s, lib ->
        val byId = lib.associateBy { it.id }
        s.favorites.mapNotNull { byId[it] }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun toggleFavorite(id: Long) = viewModelScope.launch {
        val now = settingsStore.current().favorites
        settingsStore.setFavorites(if (id in now) now - id else (now + id).takeLast(app.rigremote.data.MAX_FAVORITES))
    }

    fun quickStart(p: LibraryPreset) = viewModelScope.launch {
        val wasActive = state.value.sessionActive
        val slot = repo.quickStart(p.tempF, p.holdSeconds, HeatingProfile.of(p.profileId) ?: HeatingProfile.STEADY) ?: return@launch
        if (!wasActive) renameSlot(slot, p.name)
    }

    fun loadLibraryIntoSlot(p: LibraryPreset, slot: Int, activate: Boolean) = viewModelScope.launch {
        renameSlot(slot, p.name)
        val ok = repo.savePresetToDevice(slot, p.tempF, p.holdSeconds, HeatingProfile.of(p.profileId) ?: HeatingProfile.STEADY)
        if (ok && activate) repo.selectPreset(slot)
    }

    // ---------------------------------------------------------------- misc
    fun rename(name: String) = viewModelScope.launch { repo.renameDevice(name) }
    fun clearHistory() = viewModelScope.launch { db.cycles().clear() }
    fun deleteCycle(id: Long) = viewModelScope.launch { db.cycles().delete(id) }
    fun checkFirmware(onResult: (String) -> Unit) = viewModelScope.launch { onResult(firmware.checkNow(force = true)) }
    fun dismissFirmware(v: String) = viewModelScope.launch { settingsStore.dismissFirmware(v) }

    fun setVibrateOnTap(v: Boolean) = viewModelScope.launch { settingsStore.setVibrateOnTap(v) }
    fun setVibrateOnCharger(v: Boolean) = viewModelScope.launch { settingsStore.setVibrateOnCharger(v) }
    fun setAlertVibrate(v: Boolean) = viewModelScope.launch { settingsStore.setAlertVibrate(v) }
    fun setAlertSound(v: Boolean) = viewModelScope.launch { settingsStore.setAlertSound(v) }
    fun setSessionNotification(v: Boolean) = viewModelScope.launch { settingsStore.setSessionNotification(v) }
    fun remoteCanNotify(): Boolean = (getApplication<RigApp>()).remote.canNotify()
    fun setAllowLongHold(v: Boolean) = viewModelScope.launch { settingsStore.setAllowLongHold(v) }
    fun setAutoInstallUpdates(v: Boolean) = viewModelScope.launch { settingsStore.setAutoInstallUpdates(v) }
    fun setGithubToken(v: String?) = viewModelScope.launch { settingsStore.setGithubToken(v); updater.check() }
    private val backup = Backup(db, settingsStore)
    private val resolver = c.contentResolver

    /** Writes a backup to a file the user picked (Google Drive, Downloads, …). */
    fun exportBackup(uri: android.net.Uri, onDone: (String) -> Unit) = viewModelScope.launch {
        val msg = runCatching {
            val json = backup.export()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                resolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
            }
            "Backup saved"
        }.getOrElse { "Couldn't save the backup: ${it.message}" }
        onDone(msg)
    }

    /** Reads a backup file; returns its text and a summary for the confirmation dialog. */
    fun readBackup(uri: android.net.Uri, onRead: (Result<Pair<String, Backup.Summary>>) -> Unit) = viewModelScope.launch {
        onRead(runCatching {
            val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                resolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            json to backup.summarize(json)
        })
    }

    fun restoreBackup(json: String, onDone: (String) -> Unit) = viewModelScope.launch {
        onDone(runCatching { backup.restore(json) }.fold(
            { "Restored ${it.presets} presets, ${it.names} names and ${it.cycles} cycles" },
            { "Couldn't restore: ${it.message}" },
        ))
    }

    fun setMockMode(v: Boolean) = viewModelScope.launch { settingsStore.setMockMode(v) }
    fun setAutoReconnect(v: Boolean) = viewModelScope.launch { settingsStore.setAutoReconnect(v) }
    fun setWriteLock(v: Boolean) = viewModelScope.launch { settingsStore.setWriteLock(v) }
    fun setConfirmEachWrite(v: Boolean) = viewModelScope.launch { settingsStore.setConfirmEachWrite(v) }
    fun setAllowDangerous(v: Boolean) = viewModelScope.launch { settingsStore.setAllowDangerous(v) }
    fun setClockSync(v: Boolean) = viewModelScope.launch { settingsStore.setClockSync(v) }
    fun setShiftLimit(v: Int) = viewModelScope.launch { settingsStore.setShiftLimit(v) }
    fun setShiftInF(v: Boolean) = viewModelScope.launch { settingsStore.setShiftInFahrenheit(v) }
    fun setDebugUnlocked(v: Boolean) = viewModelScope.launch { settingsStore.setDebugUnlocked(v) }
    fun setFirmwareAutoCheck(v: Boolean) = viewModelScope.launch { settingsStore.setFirmwareAutoCheck(v) }
    fun readBatteryService() = viewModelScope.launch { repo.readBatteryService() }
}
