package app.rigremote.remote

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.rigremote.MainActivity
import app.rigremote.RigApp

/**
 * Buttons on the notification, widget and tile. Only this app can send these (the receiver is
 * not exported and the intents are explicit). Start only works while connected; otherwise the
 * app opens so it can reconnect.
 */
class RigActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as RigApp
        handle(app, intent.action, context)
    }

    companion object {
        const val START = "app.rigremote.action.START"
        const val STOP = "app.rigremote.action.STOP"
        const val EXTEND = "app.rigremote.action.EXTEND"
        const val TOGGLE = "app.rigremote.action.TOGGLE"

        /** Returns true if a command was sent to the rig. */
        fun handle(app: RigApp, action: String?, context: Context = app): Boolean {
            val st = app.repo.state.value
            val active = st.sessionActive
            if (!st.connected || st.status == null) {
                if (action == START || action == TOGGLE) openApp(context)
                return false
            }
            when (action) {
                START -> if (!active) app.repo.startSession() else return false
                STOP -> if (active) app.repo.stopSession() else return false
                EXTEND -> if (active) app.repo.extendSession() else return false
                TOGGLE -> if (active) app.repo.stopSession() else app.repo.startSession()
                else -> return false
            }
            return true
        }

        fun pending(context: Context, action: String): PendingIntent =
            PendingIntent.getBroadcast(
                context, action.hashCode(),
                Intent(context, RigActionReceiver::class.java).setAction(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        fun openAppIntent(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        private fun openApp(context: Context) {
            runCatching {
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }
    }
}
