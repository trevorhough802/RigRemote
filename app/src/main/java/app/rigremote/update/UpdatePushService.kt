package app.rigremote.update

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives the "new build" message the GitHub workflow sends right after publishing a release,
 * and starts the update at once (download, then install when Android allows it without a prompt).
 * The message carries no code or download link: the app still fetches the build from GitHub and
 * checks its checksum as usual.
 */
class UpdatePushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["type"] == "app-update") UpdateWorker.runNow(applicationContext)
    }

    // Topic messages don't need the device token.
    override fun onNewToken(token: String) = Unit
}
