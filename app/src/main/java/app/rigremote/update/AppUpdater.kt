package app.rigremote.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.rigremote.BuildConfig
import app.rigremote.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** What CI publishes next to the APK on the "latest" release (version.json). */
data class AppRelease(
    val versionCode: Int,
    val versionName: String,
    val sha256: String,
    val notes: String,
    val apkAssetUrl: String,
    val apkSize: Long,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAt: Long) : UpdateState
    data class Downloading(val release: AppRelease, val pct: Int) : UpdateState
    /** Downloaded and verified; one tap (or closing the app, with auto-install) installs it. */
    data class Ready(val release: AppRelease) : UpdateState
    data class Installing(val release: AppRelease) : UpdateState
    /** Android wants the user to confirm; [intent] opens its prompt. */
    data class NeedsConfirmation(val release: AppRelease, val intent: Intent) : UpdateState
    /** The phone hasn't allowed this app to install apps yet. */
    data class NeedsPermission(val release: AppRelease) : UpdateState
    /** The release couldn't be read: the repository is private and no token is set (or it's wrong). */
    data object NoAccess : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/**
 * Keeps the app up to date from the repository's "latest" GitHub release, which CI refreshes on
 * every push to main. Checks quietly in the background (never blocks the app, does nothing
 * offline), downloads a newer build, verifies its SHA-256, then installs it when the user taps
 * Install, or by itself when the app is closed if auto-install is on.
 */
class AppUpdater(
    private val context: Context,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val repo: String = BuildConfig.UPDATE_REPO,
    private val installedVersion: Int = BuildConfig.VERSION_CODE,
    private val apiBase: String = "https://api.github.com",
    private val isOnline: (() -> Boolean)? = null,
    /** Debug builds have their own app ID, so they can't take the release APK as an update. */
    private val enabled: Boolean = !BuildConfig.DEBUG,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var lastCheck = 0L
    /**
     * One check at a time. The live loop, the 15-minute worker and the "new build" push can all
     * fire together; without this they'd download into the same file at once.
     */
    private val checking = Mutex()
    @Volatile private var job: Job? = null
    private val dir get() = File(context.cacheDir, "updates").apply { mkdirs() }
    private fun apkFile(r: AppRelease) = File(dir, "RigRemote-${r.versionCode}.apk")

    private var liveJob: Job? = null

    /**
     * While the app is open, look for a new build every [LIVE_EVERY_MS]. Each look is a conditional
     * request: when nothing changed GitHub answers "304 Not Modified" with no body, which is tiny
     * and doesn't use up the API allowance.
     */
    fun startLive() {
        if (liveJob?.isActive == true || !enabled) return
        liveJob = scope.launch {
            while (true) {
                check(userAsked = false)
                delay(LIVE_EVERY_MS)
            }
        }
    }

    fun stopLive() { liveJob?.cancel(); liveJob = null }

    /** True while a check (including its cleanup) is still running; a new [check] is ignored until then. */
    internal val busy: Boolean get() = job?.isActive == true

    fun check(userAsked: Boolean = true) {
        if (job?.isActive == true) return
        if (!enabled) {
            if (userAsked) _state.value = UpdateState.Failed("Debug builds don't self-update; install the release build")
            return
        }
        val s = _state.value
        if (!userAsked && (s is UpdateState.Ready || s is UpdateState.Installing || s is UpdateState.NeedsConfirmation)) return
        if (userAsked) _state.value = UpdateState.Checking
        job = scope.launch(Dispatchers.IO) { checking.withLock { runCheck(userAsked) } }
    }

    /**
     * For the background worker and the "new build" push: check, download and, when Android allows
     * it without a prompt, install straight away (never during a heat session). Returns when done.
     */
    suspend fun checkAndInstall(sessionActive: Boolean) {
        if (!enabled) return
        checking.withLock {
            if (_state.value !is UpdateState.Ready) withContext(Dispatchers.IO) { runCheck(userAsked = false) }
        }
        val r = (_state.value as? UpdateState.Ready)?.release ?: return
        if (settings.current().autoInstallUpdates && !sessionActive && !foreground && hasInstallPermission() && canInstallSilently()) install(r)
    }

    private suspend fun runCheck(userAsked: Boolean) {
        // Another check may have finished the job while this one waited its turn.
        if (!userAsked && _state.value is UpdateState.Ready) return
        if (!(isOnline?.invoke() ?: online())) {
            if (userAsked) _state.value = UpdateState.Failed("You're offline")
            return
        }
        lastCheck = System.currentTimeMillis()
        val token = settings.current().githubToken
        try {
            val release = fetchRelease(token)
            if (release == null || release.versionCode <= installedVersion) {
                _state.value = UpdateState.UpToDate(System.currentTimeMillis())
                cleanup(keep = null)
                return
            }
            download(release, token)
        } catch (e: NoAccessException) {
            _state.value = UpdateState.NoAccess
        } catch (e: Exception) {
            // A background check fails quietly; a requested one says why.
            _state.value = if (userAsked) UpdateState.Failed(e.message ?: "Check failed") else when (_state.value) {
                is UpdateState.Downloading -> UpdateState.Idle
                else -> _state.value
            }
        }
    }

    private suspend fun download(r: AppRelease, token: String?) {
        val file = apkFile(r)
        if (file.exists() && sha256(file).equals(r.sha256, ignoreCase = true)) {
            _state.value = UpdateState.Ready(r)
            return
        }
        cleanup(keep = null)
        val part = File(dir, file.name + ".part")
        _state.value = UpdateState.Downloading(r, 0)
        openAsset(r.apkAssetUrl, token).use { input ->
            part.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                var lastPct = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    total += n
                    val pct = if (r.apkSize > 0) (total * 100 / r.apkSize).toInt().coerceIn(0, 100) else 0
                    if (pct != lastPct) { lastPct = pct; _state.value = UpdateState.Downloading(r, pct) }
                }
            }
        }
        val got = sha256(part)
        if (!got.equals(r.sha256, ignoreCase = true)) {
            part.delete()
            throw IOException("Download didn't match its checksum")
        }
        if (!part.renameTo(file)) {
            part.delete()
            throw IOException("Couldn't save the download")
        }
        _state.value = UpdateState.Ready(r)
    }

    /** True when Android will install without a prompt: Android 12+ and this app installed the current copy. */
    fun canInstallSilently(): Boolean = Build.VERSION.SDK_INT >= 31 &&
        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName == context.packageName

    fun hasInstallPermission(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Called when the app goes to the background: installs a ready update if allowed and safe. */
    fun installIfIdle(sessionActive: Boolean) {
        val r = (_state.value as? UpdateState.Ready)?.release ?: return
        scope.launch {
            if (!settings.current().autoInstallUpdates || sessionActive) return@launch
            // Only when it needs no prompt: a prompt can't be shown from the background.
            if (hasInstallPermission() && canInstallSilently()) install(r)
        }
    }

    /** Starts installing the downloaded update. The app restarts once Android has replaced it. */
    fun install(release: AppRelease? = null) {
        val r = release ?: when (val s = _state.value) {
            is UpdateState.Ready -> s.release
            is UpdateState.NeedsPermission -> s.release
            is UpdateState.NeedsConfirmation -> { launch(s.intent); return }
            else -> return
        }
        if (!hasInstallPermission()) {
            _state.value = UpdateState.NeedsPermission(r)
            launch(installPermissionIntent())
            return
        }
        val file = apkFile(r)
        if (!file.exists()) { _state.value = UpdateState.Failed("The download is gone; check again"); return }
        _state.value = UpdateState.Installing(r)
        scope.launch(Dispatchers.IO) {
            try {
                val installer = context.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    setSize(file.length())
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, file.length()).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val pi = PendingIntent.getBroadcast(
                        context, id, Intent(context, UpdateInstallReceiver::class.java).setPackage(context.packageName), flags,
                    )
                    session.commit(pi.intentSender)
                }
            } catch (e: Exception) {
                _state.value = UpdateState.Failed(e.message ?: "Couldn't start the install")
            }
        }
    }

    /** From [UpdateInstallReceiver]. */
    internal fun onInstallResult(status: Int, message: String?, confirm: Intent?) {
        val r = when (val s = _state.value) {
            is UpdateState.Installing -> s.release
            is UpdateState.NeedsConfirmation -> s.release
            is UpdateState.Ready -> s.release
            else -> null
        }
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> if (confirm != null && r != null) {
                _state.value = UpdateState.NeedsConfirmation(r, confirm)
                if (foreground) launch(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> _state.value = UpdateState.Idle // the process is replaced right after
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = r?.let { UpdateState.Ready(it) } ?: UpdateState.Idle
            else -> _state.value = UpdateState.Failed(message ?: "Install failed (status $status)")
        }
    }

    /** After the user returns from the "install unknown apps" screen. */
    fun onResume() {
        val s = _state.value
        if (s is UpdateState.NeedsPermission && hasInstallPermission()) _state.value = UpdateState.Ready(s.release)
    }

    @Volatile var foreground = true

    private fun launch(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ------------------------------------------------------------------ network

    private class NoAccessException : IOException("No access to the release")

    // The last answer about the "latest" release, so an unchanged one costs a single 304.
    @Volatile private var etag: String? = null
    @Volatile private var cached: AppRelease? = null
    @Volatile private var cachedToken: String? = null

    private fun fetchRelease(token: String?): AppRelease? {
        val c = open("$apiBase/repos/$repo/releases/tags/latest", token, "application/vnd.github+json")
        if (token == cachedToken) etag?.let { c.setRequestProperty("If-None-Match", it) }
        when (c.responseCode) {
            304 -> { c.disconnect(); return cached }
            200 -> Unit
            401, 403, 404 -> { c.disconnect(); throw NoAccessException() }
            else -> { c.disconnect(); throw IOException("GitHub answered ${c.responseCode}") }
        }
        val json = c.inputStream.bufferedReader().use { it.readText() }
        val assets = ReleaseJson.assets(json)
        val versionAsset = assets["version.json"] ?: return null
        val apkAsset = assets["RigRemote-latest.apk"] ?: return null
        val versionJson = openAsset(versionAsset.url, token).bufferedReader().use { it.readText() }
        return ReleaseJson.release(versionJson, apkAsset).also {
            cached = it
            cachedToken = token
            etag = c.getHeaderField("ETag")
        }
    }

    /** Downloads a release asset. GitHub redirects to a storage host; the token must not follow. */
    private fun openAsset(apiUrl: String, token: String?): java.io.InputStream {
        var c = open(apiUrl, token, "application/octet-stream")
        var hops = 0
        while (c.responseCode in 300..399 && hops++ < 5) {
            val next = c.getHeaderField("Location") ?: break
            c.disconnect()
            c = open(next, token = null, accept = "application/octet-stream")
        }
        if (c.responseCode in listOf(401, 403, 404)) throw NoAccessException()
        if (c.responseCode != 200) throw IOException("Download failed (${c.responseCode})")
        return c.inputStream
    }

    private fun open(url: String, token: String?, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "RigRemote-Android")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }

    private fun online(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun cleanup(keep: File?) {
        dir.listFiles()?.forEach { if (it != keep) it.delete() }
    }

    private suspend fun sha256(f: File): String = withContext(Dispatchers.IO) {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val LIVE_EVERY_MS = 60_000L
    }
}

/** Parsing of GitHub's release JSON and CI's version.json, kept separate so it can be tested. */
object ReleaseJson {
    data class Asset(val url: String, val size: Long)

    fun assets(releaseJson: String): Map<String, Asset> {
        val arr = JSONObject(releaseJson).optJSONArray("assets") ?: return emptyMap()
        return (0 until arr.length()).associate { i ->
            val a = arr.getJSONObject(i)
            a.getString("name") to Asset(a.getString("url"), a.optLong("size"))
        }
    }

    fun release(versionJson: String, apk: Asset): AppRelease {
        val v = JSONObject(versionJson)
        val sha = v.getString("sha256")
        require(sha.length == 64) { "bad checksum in version.json" }
        return AppRelease(
            versionCode = v.getInt("versionCode"),
            versionName = v.optString("versionName", "?"),
            sha256 = sha,
            notes = v.optString("notes", ""),
            apkAssetUrl = apk.url,
            apkSize = apk.size,
        )
    }
}
