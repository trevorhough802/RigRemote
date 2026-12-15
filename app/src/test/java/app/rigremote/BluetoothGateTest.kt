package app.rigremote

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The "Bluetooth is off" screen must go away as soon as Bluetooth is switched on, even when that
 * happens outside the app (the quick settings), not only through the screen's own button.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class BluetoothGateTest {
    private val app: RigApp get() = ApplicationProvider.getApplicationContext()
    private val adapter: BluetoothAdapter get() = app.getSystemService(BluetoothManager::class.java).adapter

    init {
        val a = ApplicationProvider.getApplicationContext<RigApp>()
        shadowOf(a).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(a.getSystemService(BluetoothManager::class.java).adapter).setEnabled(false)
        runBlocking {
            a.settings.setMockMode(false)
            a.settings.setFirmwareAutoCheck(false)
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test fun gateClearsWhenBluetoothIsTurnedOnElsewhere() {
        rule.waitUntil(10_000) { count("Bluetooth is off") == 1 }

        // Switched on from the quick settings: the app only hears the system broadcast.
        shadowOf(adapter).setEnabled(true)
        app.sendBroadcast(Intent(BluetoothAdapter.ACTION_STATE_CHANGED).putExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.STATE_ON))

        rule.waitUntil(10_000) { count("Bluetooth is off") == 0 }
        assertEquals(0, count("Turn on Bluetooth"))
    }
}
