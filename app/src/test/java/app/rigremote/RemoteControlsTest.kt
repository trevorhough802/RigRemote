package app.rigremote

import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rigremote.protocol.HeatingProfile
import app.rigremote.device.SessionAlert
import app.rigremote.remote.RemoteSurfaces
import app.rigremote.remote.RigActionReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The widget/tile/notification buttons drive the mock rig; the live notification appears while
 * a cycle runs (with +10s and Stop) and goes away after; the ready alert fires; a favourite
 * starts heating at its temperature.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RemoteControlsTest {
    private val app: RigApp get() = ApplicationProvider.getApplicationContext()
    private val addr = "MO:CK:00:00:00:01"
    private val nm get() = app.getSystemService(NotificationManager::class.java)

    private fun waitFor(timeoutMs: Long = 15_000, what: String = "", cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (cond()) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out: $what\n" + app.repo.log.value.takeLast(12).joinToString("\n") { it.text })
    }

    private fun connect() {
        runBlocking {
            app.settings.setMockMode(true); app.settings.setFirmwareAutoCheck(false); app.settings.setAutoReconnect(false)
        }
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        app.repo.autoConnectIfRemembered()
        waitFor(what = "mock") { app.repo.state.value.isMock }
        app.repo.connect(addr, "Switch 2 (Mock)")
        waitFor(what = "connected") { app.repo.state.value.connected && app.repo.state.value.status?.sessionActive == false && app.repo.state.value.presets.size >= 6 }
    }

    private fun sessionNotification() = shadowOf(nm).activeNotifications.firstOrNull { it.id == RemoteSurfaces.NOTIFICATION_ID }

    @Test
    fun widgetStartsNotificationStops() {
        connect()
        val alerts = CopyOnWriteArrayList<SessionAlert>()
        CoroutineScope(Dispatchers.Default).launch { app.alerts.alerts.collect { alerts += it } }

        // Widget / tile "toggle" starts a cycle.
        assertTrue(RigActionReceiver.handle(app, RigActionReceiver.TOGGLE))
        waitFor(what = "session active") { app.repo.state.value.sessionActive }
        waitFor(what = "notification") { sessionNotification() != null }
        val n = sessionNotification()!!.notification
        assertEquals(listOf("+10s", "Stop"), n.actions.map { it.title.toString() })
        assertTrue(n.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)

        // The mock heats up within a few seconds: the at-temperature alert fires once.
        waitFor(what = "ready alert") { SessionAlert.READY in alerts }

        // The notification's Stop button ends it, and the notification goes away.
        assertTrue(RigActionReceiver.handle(app, RigActionReceiver.STOP))
        waitFor(what = "stopped") { !app.repo.state.value.sessionActive }
        waitFor(what = "notification cleared") { sessionNotification() == null }
        assertEquals(1, alerts.count { it == SessionAlert.READY })

        // Stop when nothing runs does nothing.
        assertFalse(RigActionReceiver.handle(app, RigActionReceiver.STOP))
    }

    @Test
    fun noNotificationWhenTurnedOff() {
        runBlocking { app.settings.setSessionNotification(false) }
        connect()
        RigActionReceiver.handle(app, RigActionReceiver.START)
        waitFor(what = "session active") { app.repo.state.value.sessionActive }
        Thread.sleep(800); shadowOf(Looper.getMainLooper()).idle()
        assertNull(sessionNotification())
        RigActionReceiver.handle(app, RigActionReceiver.STOP)
        waitFor(what = "stopped") { !app.repo.state.value.sessionActive }
        runBlocking { app.settings.setSessionNotification(true) }
    }

    @Test
    fun favouriteStartsAtItsTemperature() {
        connect()
        val before = app.repo.state.value.presets.values.map { it.tempF }
        val temp = (430..640 step 10).first { it !in before } // not on any rig preset: it gets written
        val slot = runBlocking { app.repo.quickStart(temp, 30, HeatingProfile.STEADY) }
        assertNotNull(slot)
        waitFor(what = "heating at favourite") { app.repo.state.value.sessionActive && app.repo.liveTargetF() == temp }
        assertEquals(temp, app.repo.state.value.presets[slot]!!.tempF)
        app.repo.stopSession()
        waitFor(what = "stopped") { !app.repo.state.value.sessionActive }

        // A favourite that matches a rig preset just selects that preset; nothing is rewritten.
        val p = app.repo.state.value.presets.values.first { it.slot != slot }
        val used = runBlocking { app.repo.quickStart(p.tempF, p.holdSeconds, HeatingProfile.of(p.profileId)!!) }
        assertEquals(p.slot, used)
        waitFor(what = "heating at matched preset") { app.repo.state.value.sessionActive && app.repo.state.value.status?.preset == p.slot }
        app.repo.stopSession()
        waitFor(what = "stopped") { !app.repo.state.value.sessionActive }
    }
}
