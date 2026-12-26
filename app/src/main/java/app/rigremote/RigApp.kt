package app.rigremote

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.rigremote.cloud.Cloud
import app.rigremote.cloud.CommunitySync
import app.rigremote.community.CommunityService
import app.rigremote.community.FirebaseCommunity
import app.rigremote.community.PreviewCommunity
import app.rigremote.data.AppDatabase
import app.rigremote.data.Backup
import app.rigremote.data.SettingsStore
import app.rigremote.device.ChargeMonitor
import app.rigremote.device.CycleTracker
import app.rigremote.device.PhoneHaptics
import app.rigremote.device.RigRepository
import app.rigremote.device.SessionAlerts
import app.rigremote.device.SystemAlertSound
import app.rigremote.firmware.FirmwareManager
import app.rigremote.update.AppUpdater
import app.rigremote.update.UpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Simple manual dependency container; everything lives as long as the process. */
class RigApp : Application() {
    lateinit var settings: SettingsStore
    lateinit var db: AppDatabase
    lateinit var repo: RigRepository
    lateinit var firmware: FirmwareManager
    lateinit var haptics: PhoneHaptics
    lateinit var charge: ChargeMonitor
    lateinit var alerts: SessionAlerts
    lateinit var remote: app.rigremote.remote.RemoteSurfaces
    lateinit var updater: AppUpdater
    lateinit var cloud: Cloud
    lateinit var community: CommunityService
    lateinit var sync: CommunitySync
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        db = AppDatabase.create(this)
        repo = RigRepository(this, appScope, settings)
        CycleTracker(repo, db.cycles(), appScope).start()
        firmware = FirmwareManager(this, repo, settings, appScope)
        firmware.start()
        haptics = PhoneHaptics(this)
        charge = ChargeMonitor(repo, settings, haptics, appScope).also { it.start() }
        alerts = SessionAlerts(repo, settings, haptics, SystemAlertSound(this), appScope).also { it.start() }
        remote = app.rigremote.remote.RemoteSurfaces(this, repo, settings, appScope).also { it.start() }
        updater = AppUpdater(this, settings, appScope)
        cloud = Cloud(this)
        community = if (cloud.app != null) FirebaseCommunity(cloud) else PreviewCommunity()
        sync = CommunitySync(this, cloud, repo, settings, Backup(db, settings), appScope).also { it.start() }
        if (!BuildConfig.DEBUG) UpdateWorker.schedule(this)

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                repo.foreground = true
                repo.autoConnectIfRemembered()
                updater.foreground = true
                updater.onResume()
                updater.startLive() // checks now, then every minute while open; offline-safe, never blocks the UI
            }
            override fun onStop(owner: LifecycleOwner) {
                repo.foreground = false
                updater.foreground = false
                updater.stopLive()
                // Closing the app is the moment to swap in a ready update, unless a cycle is running.
                updater.installIfIdle(sessionActive = repo.state.value.sessionActive)
                sync.backupIfDue()
            }
        })
    }
}
