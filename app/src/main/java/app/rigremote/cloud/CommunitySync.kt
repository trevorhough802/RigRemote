package app.rigremote.cloud

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import app.rigremote.community.FirebaseCommunity
import app.rigremote.data.Backup
import app.rigremote.data.SettingsStore
import app.rigremote.device.Conn
import app.rigremote.device.RigRepository
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.roundToInt

/**
 * Keeps what others see in step with your choices: your leaderboard entry and, while the rig is
 * connected, your presence on the globe. Turning a switch off removes the entry. Also runs the
 * daily automatic cloud backup. Does nothing at all in builds without Firebase settings.
 */
class CommunitySync(
    private val context: Context,
    private val cloud: Cloud,
    private val repo: RigRepository,
    private val settings: SettingsStore,
    private val backup: Backup,
    private val scope: CoroutineScope,
) {
    private data class Entry(val uid: String, val name: String, val dabs: Int)
    private data class Here(val uid: String, val session: Boolean)

    fun start() {
        // Remember the dab count, so the entry stays put while the rig is off.
        scope.launch {
            repo.state.map { it.analytics?.totalHeatingCycles }.filterNotNull().distinctUntilChanged().collect { settings.setLastDabs(it) }
        }
        if (cloud.app == null) return

        // Leaderboard entry: written when you take part, deleted when you stop.
        scope.launch {
            combine(cloud.user, settings.flow) { user, s ->
                if (user == null) return@combine null
                val dabs = s.lastDabs
                user.uid to if (s.joinLeaderboard && dabs != null) Entry(user.uid, displayName(s.communityName, s.lastName, user.name), dabs) else null
            }.distinctUntilChanged().collect { change ->
                val (uid, entry) = change ?: return@collect
                val doc = cloud.firestore?.collection(FirebaseCommunity.LEADERBOARD)?.document(uid) ?: return@collect
                runCatching {
                    if (entry == null) doc.delete().await()
                    else doc.set(mapOf("name" to entry.name, "dabs" to entry.dabs, "updatedAt" to FieldValue.serverTimestamp())).await()
                }
            }
        }

        // Globe presence: only while signed in, opted in and connected to the rig. Refreshed every
        // minute so that others can tell a live phone from one that vanished without saying goodbye.
        scope.launch {
            var lastUid: String? = null
            combine(cloud.user, settings.flow, repo.state) { user, s, st ->
                if (user == null || !s.joinGlobe || st.conn != Conn.CONNECTED) null else Here(user.uid, st.sessionActive)
            }.distinctUntilChanged().collectLatest { here ->
                val col = cloud.firestore?.collection(FirebaseCommunity.PRESENCE) ?: return@collectLatest
                if (here == null) {
                    lastUid?.let { uid -> runCatching { col.document(uid).delete().await() } }
                    lastUid = null
                    return@collectLatest
                }
                lastUid = here.uid
                while (true) {
                    val v = HashMap<String, Any>()
                    v["s"] = here.session
                    v["t"] = FieldValue.serverTimestamp()
                    roughLocation()?.let { (lat, lon) -> v["lat"] = lat; v["lon"] = lon }
                    runCatching { col.document(here.uid).set(v).await() }
                    delay(FirebaseCommunity.HEARTBEAT_MS)
                }
            }
        }
    }

    /** Called when the app goes to the background: at most one automatic backup a day. */
    fun backupIfDue() = scope.launch {
        val s = settings.current()
        if (cloud.user.value == null || !s.autoCloudBackup) return@launch
        if (System.currentTimeMillis() - s.lastCloudBackup < DAY_MS) return@launch
        runCatching { cloud.uploadBackup(backup.export()) }.onSuccess { settings.setLastCloudBackup(System.currentTimeMillis()) }
    }

    /** Last known position, rounded to a 0.25° grid (about 25 km), or null without permission/fix. */
    private fun roughLocation(): Pair<Double, Double>? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val best: Location = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time } ?: return null
        fun round(v: Double) = (v * 4).roundToInt() / 4.0
        return round(best.latitude) to round(best.longitude)
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        fun displayName(chosen: String?, rigName: String?, accountName: String?): String =
            (chosen ?: rigName ?: accountName?.substringBefore(' ') ?: "Rig owner").take(app.rigremote.data.MAX_COMMUNITY_NAME)
    }
}
