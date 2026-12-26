package app.rigremote.remote

import android.annotation.SuppressLint
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.content.Intent
import app.rigremote.MainActivity
import app.rigremote.R
import app.rigremote.RigApp

/** Quick Settings tile: shows whether a heat cycle runs; tap to start or stop it. */
class RigTileService : TileService() {
    override fun onStartListening() = refresh()

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val app = applicationContext as RigApp
        val st = app.repo.state.value
        if (!st.connected || st.status == null) {
            // Not connected: open the app so it can reconnect.
            val pi = RigActionReceiver.openAppIntent(this)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(pi)
            else @Suppress("DEPRECATION") startActivityAndCollapse(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        RigActionReceiver.handle(app, RigActionReceiver.TOGGLE, this)
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val app = applicationContext as RigApp
        val s = app.remote.latest ?: RemoteSummary.of(app.repo.state.value, app.repo.liveTargetF())
        tile.state = when {
            !s.connected -> Tile.STATE_UNAVAILABLE
            s.active -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = if (s.active) "Heating" else getString(R.string.tile_label)
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (s.connected) s.temp else "Not connected"
        tile.updateTile()
    }
}
