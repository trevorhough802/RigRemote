package app.rigremote.device

import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import app.rigremote.data.SettingsStore
import app.rigremote.protocol.TempUnit
import app.rigremote.protocol.fToC
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

enum class SessionAlert { READY, ENDING }

/**
 * Decides when a heat cycle deserves the user's attention: once when the coil reaches the
 * target, and once when the hold is about to run out. Pure logic, so it can be tested.
 */
class SessionAlertLogic(private val endingAt: Int = ENDING_AT_S, private val readyMargin: Int = READY_MARGIN) {
    private var wasActive = false
    private var readyFired = false
    private var endingFired = false
    private var sawMoreThanEnding = false

    /** [live] and [target] are in the same unit. Returns the alerts to play for this update. */
    fun update(active: Boolean, live: Int?, target: Int?, remaining: Int): List<SessionAlert> {
        if (!active) {
            wasActive = false; readyFired = false; endingFired = false; sawMoreThanEnding = false
            return emptyList()
        }
        if (!wasActive) { wasActive = true; readyFired = false; endingFired = false; sawMoreThanEnding = false }
        val out = mutableListOf<SessionAlert>()
        if (!readyFired && live != null && target != null && target > 0 && live >= target - readyMargin) {
            readyFired = true
            out += SessionAlert.READY
        }
        if (remaining > endingAt) {
            sawMoreThanEnding = true
            endingFired = false // an Extend tap gives the hold more time; warn again near the new end
        }
        // Only warn if we saw it counting down: joining a cycle with 3 s left shouldn't alarm.
        if (!endingFired && sawMoreThanEnding && remaining in 1..endingAt) {
            endingFired = true
            out += SessionAlert.ENDING
        }
        return out
    }

    companion object {
        const val ENDING_AT_S = 5
        const val READY_MARGIN = 3
    }
}

/** Plays the phone's notification sound (respects silent and Do Not Disturb). */
fun interface AlertSound { fun play() }

class SystemAlertSound(private val context: Context) : AlertSound {
    override fun play() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return
            RingtoneManager.getRingtone(context, uri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                play()
            }
        }
    }
}

/** Watches the rig and plays the ready / ending alerts the user has turned on. */
class SessionAlerts(
    private val repo: RigRepository,
    private val settings: SettingsStore,
    private val haptics: PhoneHaptics,
    private val sound: AlertSound,
    private val scope: CoroutineScope,
) {
    private val logic = SessionAlertLogic()
    private val _alerts = MutableSharedFlow<SessionAlert>(extraBufferCapacity = 8)
    /** For the UI (a pulse on the dial) and tests. */
    val alerts: SharedFlow<SessionAlert> = _alerts

    fun start() {
        scope.launch {
            repo.state.collect { st ->
                val s = st.status
                val targetF = repo.liveTargetF(st)
                val target = targetF?.let { if (st.unit == TempUnit.F) it else fToC(it) }
                val fired = logic.update(st.connected && st.sessionActive, s?.liveTemp, target, s?.sessionSecondsRemaining ?: 0)
                if (fired.isEmpty()) return@collect
                val cfg = settings.current()
                for (a in fired) {
                    _alerts.tryEmit(a)
                    if (cfg.alertVibrate) if (a == SessionAlert.READY) haptics.ready() else haptics.ending()
                    if (cfg.alertSound) sound.play()
                    repo.notify(if (a == SessionAlert.READY) "At temperature" else "${SessionAlertLogic.ENDING_AT_S} seconds left")
                }
            }
        }
    }
}
