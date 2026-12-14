package app.rigremote

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rigremote.device.Conn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.room.InvalidationTracker
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A heat cycle is only counted for the battery estimate if the app saw it from the start.
 * One the app joined partway (it reconnected while the coil was on) has an unknown starting
 * battery %, so its drain would read too low and make "cycles left" too optimistic.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class CycleTrackerTest {
    private val app: RigApp get() = ApplicationProvider.getApplicationContext()
    private val addr = "MO:CK:00:00:00:01"

    private fun waitFor(timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (cond()) return
            Thread.sleep(20)
        }
        val st = app.repo.state.value
        throw AssertionError("Timed out after ${timeoutMs}ms: conn=${st.conn} active=${st.status?.sessionActive} " +
            "cycles=${cycles()}\n" + app.repo.log.value.takeLast(15).joinToString("\n") { it.text })
    }

    private fun cycles() = runBlocking { app.db.cycles().all() }

    @Test
    fun onlyCyclesSeenFromTheStartCount() {
        runBlocking {
            app.settings.setMockMode(true); app.settings.setFirmwareAutoCheck(false)
            app.settings.setAutoReconnect(false)
        }
        val repo = app.repo
        repo.autoConnectIfRemembered()
        waitFor { repo.state.value.isMock }
        repo.connect(addr, "Switch 2 (Mock)")
        waitFor { repo.state.value.connected && repo.state.value.status?.sessionActive == false && repo.state.value.presets.size >= 6 }

        // 1. A normal cycle, seen from idle to idle: complete.
        repo.startSession()
        waitFor { cycles().size == 1 && repo.state.value.status?.sessionActive == true }
        Thread.sleep(1_500) // let the rig report a few frames while heating
        repo.stopSession()
        waitFor { cycles().single().endedAt != null }
        assertTrue("a cycle seen from its start counts", cycles().single().complete)

        // 2. Start another, lose the link mid-cycle, reconnect while it is still running.
        repo.startSession()
        waitFor { cycles().size == 2 && repo.state.value.status?.sessionActive == true }
        Thread.sleep(1_500)
        repo.mock.simulateLinkLoss()
        waitFor { repo.state.value.conn == Conn.IDLE || !repo.state.value.connected }
        repo.connect(addr, "Switch 2 (Mock)")
        waitFor { repo.state.value.connected && repo.state.value.status?.sessionActive == true && repo.state.value.presets.size >= 6 }
        waitFor { cycles().size == 3 }
        repo.stopSession()
        waitFor { cycles().all { it.endedAt != null } }

        val byStart = cycles().sortedBy { it.startedAt }
        assertFalse("cut off by the link loss", byStart[1].complete)
        assertFalse("joined partway after reconnecting", byStart[2].complete)
        assertEquals(1, byStart.count { it.complete })
    }

    @Test
    fun chargingDuringACycleIsWrittenOnce() {
        runBlocking {
            app.settings.setMockMode(true); app.settings.setFirmwareAutoCheck(false)
            app.settings.setAutoReconnect(false)
        }
        val repo = app.repo
        repo.autoConnectIfRemembered()
        waitFor { repo.state.value.isMock }
        repo.connect(addr, "Switch 2 (Mock)")
        waitFor { repo.state.value.connected && repo.state.value.status?.sessionActive == false && repo.state.value.presets.size >= 6 }

        repo.startSession()
        waitFor { cycles().size == 1 && repo.state.value.status?.sessionActive == true }

        // Count every write to the cycle log while the rig charges mid-cycle for several status reports.
        val writes = AtomicInteger()
        val observer = object : InvalidationTracker.Observer("heat_cycles") {
            override fun onInvalidated(tables: Set<String>) { writes.incrementAndGet() }
        }
        app.db.invalidationTracker.addObserver(observer)
        repo.mock.charging = true
        waitFor { repo.state.value.status?.charging == true }
        Thread.sleep(4_500) // about 4 more status reports, all saying "charging"
        app.db.invalidationTracker.removeObserver(observer)
        repo.mock.charging = false
        repo.stopSession()
        waitFor { cycles().single().endedAt != null }

        assertTrue("the cycle is flagged as charged", cycles().single().charging)
        assertTrue("charging was written ${writes.get()} times, expected once", writes.get() <= 1)
    }
}
