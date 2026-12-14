package app.rigremote

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rigremote.device.Conn
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import org.robolectric.annotation.Config

/**
 * A connect attempt that times out inside the transport (for example, a rig that never finishes
 * listing its services) must end as an ordinary failure. Before the fix, the timeout escaped as a
 * cancellation: the app stayed on "Connecting…" forever and automatic reconnecting stopped.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ConnectFailureTest {
    private val app: RigApp get() = ApplicationProvider.getApplicationContext()

    private fun waitFor(timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (cond()) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out after ${timeoutMs}ms")
    }

    @Test
    fun timeoutDuringSetupIsAFailureNotAHang() {
        runBlocking { app.settings.setMockMode(true); app.settings.setFirmwareAutoCheck(false) }
        val repo = app.repo
        repo.autoConnectIfRemembered()
        waitFor { repo.state.value.isMock }

        // A timeout inside the transport, the same exception type the real one hit.
        repo.mock.beforeConnect = { withTimeout(10) { delay(1_000) } }
        repo.connect("MO:CK:00:00:00:01", "Switch 2 (Mock)")
        waitFor { repo.state.value.lastError != null }
        assertEquals(Conn.IDLE, repo.state.value.conn)
        assertTrue(repo.log.value.any { it.text.startsWith("Connect failed") })

        // And the next attempt still works.
        repo.mock.beforeConnect = null
        repo.connect("MO:CK:00:00:00:01", "Switch 2 (Mock)")
        waitFor { repo.state.value.conn == Conn.CONNECTED }
    }
}
