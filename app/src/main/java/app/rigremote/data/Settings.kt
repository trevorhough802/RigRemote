package app.rigremote.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("settings")

/** Kept apart from the settings file so Android's cloud backup can leave it out (see backup_rules.xml). */
private val Context.secrets by preferencesDataStore("secrets")

data class AppSettings(
    val lastAddress: String? = null,
    val lastName: String? = null,
    val autoReconnect: Boolean = true,
    val mockMode: Boolean = false,
    /** Blocks every write to a real device until the user turns it off (hardware test plan). */
    val writeLock: Boolean = true,
    val confirmEachWrite: Boolean = false,
    val allowDangerous: Boolean = false,
    val clockSyncOnConnect: Boolean = true,
    val shiftLimit: Int = 50,
    /** UNCONFIRMED: whether the device reads the session offset in °F or in its display unit. */
    val shiftInFahrenheit: Boolean = true,
    val debugUnlocked: Boolean = false,
    val firmwareAutoCheck: Boolean = true,
    val fw: FirmwareInfo = FirmwareInfo(),
    val pendingRestore: PendingRestore? = null,
    /** Phone vibration on taps of the main controls. */
    val vibrateOnTap: Boolean = true,
    /** Phone vibration when the rig is plugged in or unplugged. */
    val vibrateOnCharger: Boolean = true,
    /** Learned charging rates, percent per minute (below / above 80 %). */
    val chargeRates: ChargeEstimator.Rates = ChargeEstimator.Rates(),
    /** Install downloaded app updates by themselves when the app is closed. */
    val autoInstallUpdates: Boolean = true,
    /** Debug: offer hold times above the official 90 s (experimental, untested on the rig). */
    val allowLongHold: Boolean = false,
    /** Optional GitHub token, only needed while the repository is private. Stays on this phone. */
    val githubToken: String? = null,
    /** Community: see the leaderboard at all. Turning it off also takes you off it. */
    val showLeaderboard: Boolean = true,
    /** Community: be listed on the leaderboard (name + dab count). */
    val joinLeaderboard: Boolean = true,
    /** Community: see the live globe at all. Turning it off also takes you off it. */
    val showGlobe: Boolean = true,
    /** Community: appear on the globe (rounded location) while a session runs. Off until you choose it. */
    val joinGlobe: Boolean = false,
    /** Name shown to others; falls back to the rig's name. */
    val communityName: String? = null,
    /** Last dab count read from the rig, so your entry doesn't vanish while it's off. */
    val lastDabs: Int? = null,
    /** Back up to your Google account by itself (at most daily, when you close the app). */
    val autoCloudBackup: Boolean = true,
    val lastCloudBackup: Long = 0,
    /** Vibrate when the coil reaches temperature and when the hold is about to end. */
    val alertVibrate: Boolean = true,
    /** Play the phone's notification sound for those two moments. */
    val alertSound: Boolean = true,
    /** Show a notification with +10s and Stop while a heat cycle runs. */
    val sessionNotification: Boolean = true,
    /** Library presets pinned as one-tap chips on the Home screen (ids, in order, at most [MAX_FAVORITES]). */
    val favorites: List<Long> = emptyList(),
) {
    val communityVisible get() = showLeaderboard || showGlobe
}

data class FirmwareInfo(
    val checkedAt: Long = 0,
    val latestVersion: String? = null,
    val url: String? = null,
    val sha256: String? = null,
    val batteryLatest: String? = null,
    val dismissedVersion: String? = null,
)

/** A preset temperature we temporarily changed for live control and must put back. */
data class PendingRestore(val address: String, val slot: Int, val tempF: Int, val tempC: Int) {
    fun encode() = "$address|$slot|$tempF|$tempC"

    companion object {
        fun decode(s: String?): PendingRestore? = s?.split("|")?.takeIf { it.size == 4 }?.let {
            runCatching { PendingRestore(it[0], it[1].toInt(), it[2].toInt(), it[3].toInt()) }.getOrNull()
        }
    }
}

class SettingsStore(private val context: Context) {
    private object K {
        val lastAddress = stringPreferencesKey("last_address")
        val lastName = stringPreferencesKey("last_name")
        val autoReconnect = booleanPreferencesKey("auto_reconnect")
        val mockMode = booleanPreferencesKey("mock_mode")
        val writeLock = booleanPreferencesKey("write_lock")
        val confirmEachWrite = booleanPreferencesKey("confirm_each_write")
        val allowDangerous = booleanPreferencesKey("allow_dangerous")
        val clockSync = booleanPreferencesKey("clock_sync")
        val shiftLimit = intPreferencesKey("shift_limit")
        val shiftF = booleanPreferencesKey("shift_f")
        val debug = booleanPreferencesKey("debug_unlocked")
        val fwAuto = booleanPreferencesKey("fw_auto")
        val fwChecked = longPreferencesKey("fw_checked")
        val fwVersion = stringPreferencesKey("fw_version")
        val fwUrl = stringPreferencesKey("fw_url")
        val fwSha = stringPreferencesKey("fw_sha")
        val fwBattery = stringPreferencesKey("fw_battery")
        val fwDismissed = stringPreferencesKey("fw_dismissed")
        val pendingRestore = stringPreferencesKey("pending_restore")
        val vibrateTap = booleanPreferencesKey("vibrate_tap")
        val vibrateCharger = booleanPreferencesKey("vibrate_charger")
        val chargeLow = doublePreferencesKey("charge_rate_low")
        val chargeHigh = doublePreferencesKey("charge_rate_high")
        val autoInstall = booleanPreferencesKey("auto_install_updates")
        val longHold = booleanPreferencesKey("allow_long_hold")
        val ghToken = stringPreferencesKey("github_token")
        val showBoard = booleanPreferencesKey("community_show_board")
        val joinBoard = booleanPreferencesKey("community_join_board")
        val showGlobe = booleanPreferencesKey("community_show_globe")
        val joinGlobe = booleanPreferencesKey("community_join_globe")
        val communityName = stringPreferencesKey("community_name")
        val lastDabs = intPreferencesKey("last_dabs")
        val autoCloud = booleanPreferencesKey("auto_cloud_backup")
        val lastCloud = longPreferencesKey("last_cloud_backup")
        val alertVibrate = booleanPreferencesKey("alert_vibrate")
        val alertSound = booleanPreferencesKey("alert_sound")
        val sessionNotif = booleanPreferencesKey("session_notification")
        val favorites = stringPreferencesKey("favorites")
    }

    val flow: Flow<AppSettings> = combine(context.store.data, context.secrets.data) { p, sec ->
        p.toSettings().copy(githubToken = sec[K.ghToken]?.takeIf { it.isNotBlank() })
    }

    suspend fun current(): AppSettings = flow.first()

    private fun Preferences.toSettings() = AppSettings(
        lastAddress = this[K.lastAddress],
        lastName = this[K.lastName],
        autoReconnect = this[K.autoReconnect] ?: true,
        mockMode = this[K.mockMode] ?: false,
        writeLock = this[K.writeLock] ?: true,
        confirmEachWrite = this[K.confirmEachWrite] ?: false,
        allowDangerous = this[K.allowDangerous] ?: false,
        clockSyncOnConnect = this[K.clockSync] ?: true,
        shiftLimit = this[K.shiftLimit] ?: 50,
        shiftInFahrenheit = this[K.shiftF] ?: true,
        debugUnlocked = this[K.debug] ?: false,
        firmwareAutoCheck = this[K.fwAuto] ?: true,
        fw = FirmwareInfo(
            checkedAt = this[K.fwChecked] ?: 0,
            latestVersion = this[K.fwVersion],
            url = this[K.fwUrl],
            sha256 = this[K.fwSha],
            batteryLatest = this[K.fwBattery],
            dismissedVersion = this[K.fwDismissed],
        ),
        pendingRestore = PendingRestore.decode(this[K.pendingRestore]),
        vibrateOnTap = this[K.vibrateTap] ?: true,
        vibrateOnCharger = this[K.vibrateCharger] ?: true,
        chargeRates = ChargeEstimator.Rates(this[K.chargeLow], this[K.chargeHigh]),
        autoInstallUpdates = this[K.autoInstall] ?: true,
        allowLongHold = this[K.longHold] ?: false,
        showLeaderboard = this[K.showBoard] ?: true,
        // Hidden means not taking part, whatever was stored before.
        joinLeaderboard = (this[K.showBoard] ?: true) && (this[K.joinBoard] ?: true),
        showGlobe = this[K.showGlobe] ?: true,
        joinGlobe = (this[K.showGlobe] ?: true) && (this[K.joinGlobe] ?: false),
        communityName = this[K.communityName]?.takeIf { it.isNotBlank() },
        lastDabs = this[K.lastDabs],
        autoCloudBackup = this[K.autoCloud] ?: true,
        lastCloudBackup = this[K.lastCloud] ?: 0,
        alertVibrate = this[K.alertVibrate] ?: true,
        alertSound = this[K.alertSound] ?: true,
        sessionNotification = this[K.sessionNotif] ?: true,
        favorites = decodeFavorites(this[K.favorites]),
    )

    suspend fun setLastDevice(address: String?, name: String?) = context.store.edit {
        if (address == null) it.remove(K.lastAddress) else it[K.lastAddress] = address
        if (name == null) it.remove(K.lastName) else it[K.lastName] = name
    }
    suspend fun setAutoReconnect(v: Boolean) = context.store.edit { it[K.autoReconnect] = v }
    suspend fun setMockMode(v: Boolean) = context.store.edit { it[K.mockMode] = v }
    suspend fun setWriteLock(v: Boolean) = context.store.edit { it[K.writeLock] = v }
    suspend fun setConfirmEachWrite(v: Boolean) = context.store.edit { it[K.confirmEachWrite] = v }
    suspend fun setAllowDangerous(v: Boolean) = context.store.edit { it[K.allowDangerous] = v }
    suspend fun setClockSync(v: Boolean) = context.store.edit { it[K.clockSync] = v }
    suspend fun setShiftLimit(v: Int) = context.store.edit { it[K.shiftLimit] = v.coerceIn(5, 127) }
    suspend fun setShiftInFahrenheit(v: Boolean) = context.store.edit { it[K.shiftF] = v }
    suspend fun setDebugUnlocked(v: Boolean) = context.store.edit { it[K.debug] = v }
    suspend fun setFirmwareAutoCheck(v: Boolean) = context.store.edit { it[K.fwAuto] = v }
    suspend fun dismissFirmware(version: String?) = context.store.edit {
        if (version == null) it.remove(K.fwDismissed) else it[K.fwDismissed] = version
    }
    suspend fun saveFirmwareCheck(version: String?, url: String?, sha: String?, battery: String?) = context.store.edit {
        it[K.fwChecked] = System.currentTimeMillis()
        if (version != null) it[K.fwVersion] = version
        if (url != null) it[K.fwUrl] = url
        if (sha != null) it[K.fwSha] = sha
        if (battery != null) it[K.fwBattery] = battery
    }
    suspend fun setPendingRestore(r: PendingRestore?) = context.store.edit {
        if (r == null) it.remove(K.pendingRestore) else it[K.pendingRestore] = r.encode()
    }
    suspend fun setVibrateOnTap(v: Boolean) = context.store.edit { it[K.vibrateTap] = v }
    suspend fun setVibrateOnCharger(v: Boolean) = context.store.edit { it[K.vibrateCharger] = v }
    /** Blends a finished charge's measured rates into the learned ones. */
    suspend fun learnChargeRates(measured: ChargeEstimator.Rates) = context.store.edit {
        measured.low?.let { v -> it[K.chargeLow] = ChargeEstimator.blend(it[K.chargeLow], v) }
        measured.high?.let { v -> it[K.chargeHigh] = ChargeEstimator.blend(it[K.chargeHigh], v) }
    }
    suspend fun setAllowLongHold(v: Boolean) = context.store.edit { it[K.longHold] = v }
    suspend fun setAutoInstallUpdates(v: Boolean) = context.store.edit { it[K.autoInstall] = v }
    suspend fun setChargeRates(r: ChargeEstimator.Rates) = context.store.edit {
        if (r.low == null) it.remove(K.chargeLow) else it[K.chargeLow] = r.low
        if (r.high == null) it.remove(K.chargeHigh) else it[K.chargeHigh] = r.high
    }
    suspend fun setShowLeaderboard(v: Boolean) = context.store.edit {
        it[K.showBoard] = v
        if (!v) it[K.joinBoard] = false
    }
    suspend fun setJoinLeaderboard(v: Boolean) = context.store.edit {
        it[K.joinBoard] = v
        if (v) it[K.showBoard] = true
    }
    suspend fun setShowGlobe(v: Boolean) = context.store.edit {
        it[K.showGlobe] = v
        if (!v) it[K.joinGlobe] = false
    }
    suspend fun setJoinGlobe(v: Boolean) = context.store.edit {
        it[K.joinGlobe] = v
        if (v) it[K.showGlobe] = true
    }
    suspend fun setCommunityName(v: String?) = context.store.edit {
        if (v.isNullOrBlank()) it.remove(K.communityName) else it[K.communityName] = v.trim().take(MAX_COMMUNITY_NAME)
    }

    suspend fun setLastDabs(v: Int) = context.store.edit { it[K.lastDabs] = v }
    suspend fun setAutoCloudBackup(v: Boolean) = context.store.edit { it[K.autoCloud] = v }
    suspend fun setLastCloudBackup(v: Long) = context.store.edit { it[K.lastCloud] = v }

    suspend fun setAlertVibrate(v: Boolean) = context.store.edit { it[K.alertVibrate] = v }
    suspend fun setAlertSound(v: Boolean) = context.store.edit { it[K.alertSound] = v }
    suspend fun setSessionNotification(v: Boolean) = context.store.edit { it[K.sessionNotif] = v }
    suspend fun setFavorites(ids: List<Long>) = context.store.edit {
        val clean = ids.distinct().take(MAX_FAVORITES)
        if (clean.isEmpty()) it.remove(K.favorites) else it[K.favorites] = clean.joinToString(",")
    }

    suspend fun setGithubToken(v: String?) = context.secrets.edit {
        if (v.isNullOrBlank()) it.remove(K.ghToken) else it[K.ghToken] = v.trim()
    }
}

const val MAX_COMMUNITY_NAME = 20

const val MAX_FAVORITES = 4

internal fun decodeFavorites(v: String?): List<Long> =
    v?.split(',')?.mapNotNull { it.trim().toLongOrNull() }?.distinct()?.take(MAX_FAVORITES) ?: emptyList()
