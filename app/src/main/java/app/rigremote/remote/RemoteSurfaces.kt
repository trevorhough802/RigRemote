package app.rigremote.remote

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import app.rigremote.R
import app.rigremote.data.SettingsStore
import app.rigremote.device.EXTEND_STEP_S
import app.rigremote.device.RigRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps the rig's state on the outside of the app: the live heat-cycle notification, the
 * home-screen widget and the Quick Settings tile. Each only redraws when what it shows changes.
 */
class RemoteSurfaces(
    private val context: Context,
    private val repo: RigRepository,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    private val nm = context.getSystemService(NotificationManager::class.java)
    @Volatile var latest: RemoteSummary? = null
        private set

    fun start() {
        createChannel()
        scope.launch {
            var holdTotal = 0
            combine(repo.state, settings.flow) { st, s ->
                val left = st.status?.sessionSecondsRemaining ?: 0
                holdTotal = if (st.sessionActive) maxOf(holdTotal, left) else 0
                RemoteSummary.of(st, repo.liveTargetF(st), holdTotal, s.lastName) to s.sessionNotification
            }.distinctUntilChanged().collect { (summary, notify) ->
                latest = summary
                updateNotification(summary, notify)
                updateWidgets(summary)
                runCatching { TileService.requestListeningState(context, ComponentName(context, RigTileService::class.java)) }
            }
        }
    }

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL, context.getString(R.string.channel_session), NotificationManager.IMPORTANCE_LOW).apply {
            description = "Temperature and time left while a heat cycle runs"
            setShowBadge(false)
        }
        nm?.createNotificationChannel(ch)
    }

    fun canNotify(): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun updateNotification(s: RemoteSummary, enabled: Boolean) {
        if (!enabled || !s.active || !canNotify()) { nm?.cancel(NOTIFICATION_ID); return }
        val b = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_flame)
            .setColor(0xFFFF6A3D.toInt())
            .setContentTitle("${s.temp} · ${s.name}")
            .setContentText(s.status)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(RigActionReceiver.openAppIntent(context))
            .addAction(Notification.Action.Builder(null, "+${EXTEND_STEP_S}s", RigActionReceiver.pending(context, RigActionReceiver.EXTEND)).build())
            .addAction(Notification.Action.Builder(null, "Stop", RigActionReceiver.pending(context, RigActionReceiver.STOP)).build())
        if (s.holdTotal > 0 && s.holdLeft > 0) b.setProgress(s.holdTotal, s.holdLeft, false) else b.setProgress(0, 0, true)
        runCatching { nm?.notify(NOTIFICATION_ID, b.build()) }
    }

    fun updateWidgets(s: RemoteSummary? = latest) {
        val mgr = AppWidgetManager.getInstance(context) ?: return
        val ids = runCatching { mgr.getAppWidgetIds(ComponentName(context, RigWidgetProvider::class.java)) }.getOrNull() ?: return
        if (ids.isEmpty()) return
        val views = widgetViews(context, s)
        runCatching { mgr.updateAppWidget(ids, views) }
    }

    companion object {
        const val CHANNEL = "session"
        const val NOTIFICATION_ID = 42

        fun widgetViews(context: Context, s: RemoteSummary?): RemoteViews =
            RemoteViews(context.packageName, R.layout.widget_rig).apply {
                setTextViewText(R.id.widget_name, s?.name ?: context.getString(R.string.app_name))
                setTextViewText(R.id.widget_temp, s?.temp ?: "—")
                setTextViewText(R.id.widget_status, s?.status ?: "Open the app to connect")
                setTextViewText(R.id.widget_battery, s?.battery ?: "")
                setTextViewText(R.id.widget_button, s?.button ?: "Open")
                setInt(R.id.widget_button, "setBackgroundResource", if (s?.active == true) R.drawable.widget_button_stop else R.drawable.widget_button)
                setTextColor(R.id.widget_button, if (s?.active == true) 0xFFFF4D6A.toInt() else 0xFFFFFFFF.toInt())
                setOnClickPendingIntent(
                    R.id.widget_button,
                    if (s?.connected == true) RigActionReceiver.pending(context, RigActionReceiver.TOGGLE) else RigActionReceiver.openAppIntent(context),
                )
                setOnClickPendingIntent(R.id.widget_root, RigActionReceiver.openAppIntent(context))
            }
    }
}
