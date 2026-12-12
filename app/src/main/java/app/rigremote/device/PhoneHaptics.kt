package app.rigremote.device

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Vibrates the phone (not the rig). Charger alerts use distinct patterns so they can be
 * told apart without looking: plugged in = two short rising taps, unplugged = one long buzz.
 */
class PhoneHaptics(context: Context) {
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= 31) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }.getOrNull()?.takeIf { it.hasVibrator() }

    /** Last pattern played, for tests and the debug log. */
    @Volatile var lastPattern: String? = null
        private set

    fun chargerConnected() = play("plugged", longArrayOf(0, 45, 110, 70), intArrayOf(0, 140, 0, 255))

    fun chargerDisconnected() = play("unplugged", longArrayOf(0, 260), intArrayOf(0, 200))

    private fun play(name: String, timings: LongArray, amplitudes: IntArray) {
        lastPattern = name
        val v = vibrator ?: return
        val effect = if (v.hasAmplitudeControl()) {
            VibrationEffect.createWaveform(timings, amplitudes, -1)
        } else {
            VibrationEffect.createWaveform(timings, -1)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                // Notification usage: respects the phone's "vibrate for notifications" setting.
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
            } else {
                v.vibrate(effect)
            }
        }
    }
}
