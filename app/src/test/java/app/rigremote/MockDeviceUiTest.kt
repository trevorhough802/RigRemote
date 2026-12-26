package app.rigremote

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rigremote.data.ChargeEstimator
import app.rigremote.device.Conn
import app.rigremote.protocol.HeatingProfile
import app.rigremote.protocol.frame
import app.rigremote.firmware.OtaState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import app.rigremote.data.LibraryPreset
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * End-to-end run of the real app against the mock rig: connect, heat, live temperature
 * (offset and beyond-range override + restore), charger alerts and time-to-full, lights, presets,
 * history and debug.
 * Saves screenshots to app/build/screenshots/.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class MockDeviceUiTest {
    private val app: RigApp get() = ApplicationProvider.getApplicationContext()

    init {
        // Configure before the activity starts.
        val a = ApplicationProvider.getApplicationContext<RigApp>()
        runBlocking {
            a.settings.setMockMode(true)
            a.settings.setFirmwareAutoCheck(false)
            a.settings.setDebugUnlocked(true)
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val outDir = File("build/screenshots").apply { mkdirs() }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(500)
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitText(text: String, timeout: Long = 10_000) =
        waitFor(timeout) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    /**
     * Polls in real time while stepping the Compose clock by hand. Spinners are infinite animations,
     * so the default auto-advancing clock would never report idle.
     */
    private fun waitFor(timeout: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < end) {
            rule.mainClock.advanceTimeBy(50)
            if (cond()) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out after ${timeout}ms")
    }

    /** Triggers the item's own click action, so a floating bar over it can't intercept the tap. */
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.tap() =
        performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)

    /** Scrolling needs clock frames; switch auto-advance on just for the scroll. */
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.scroll() = also {
        rule.mainClock.autoAdvance = true
        performScrollTo()
        rule.mainClock.autoAdvance = false
    }

    @Test
    fun fullFlowAgainstMockRig() {
        val repo = app.repo
        rule.mainClock.autoAdvance = false

        // ---- connect
        waitText("Switch 2 (Mock)")
        shot("01_connect")
        rule.onNodeWithText("Switch 2 (Mock)").performClick()
        waitFor { repo.state.value.connected && repo.state.value.status != null && repo.state.value.presets.size >= 6 }
        waitText("Start heat cycle")
        waitFor { repo.state.value.analytics != null }
        // Pin three library presets so the Home screen shows its quick-start chips.
        runBlocking {
            val ids = listOf(
                LibraryPreset(name = "Low & slow", tempF = 470, tempC = 243, holdSeconds = 45, profileId = HeatingProfile.STEADY.id),
                LibraryPreset(name = "Daily", tempF = 520, tempC = 271, holdSeconds = 30, profileId = HeatingProfile.STEADY.id),
                LibraryPreset(name = "Big rip", tempF = 580, tempC = 304, holdSeconds = 25, profileId = HeatingProfile.STEADY.id),
            ).map { app.db.presets().upsert(it) }
            app.settings.setFavorites(ids)
        }
        waitText("QUICK START")
        shot("02_control_idle")
        rule.onNodeWithText("QUICK START").scroll()
        shot("02a_control_favorites")
        assertEquals(412, repo.state.value.analytics?.totalHeatingCycles)

        // ---- drag the dial's target marker (driven through its slider semantics): idle → saves the active preset
        val active = repo.state.value.status!!.preset
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Target temperature", substring = true))
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(503f) }
        waitFor(4_000) { repo.state.value.presets[active]?.tempF == 505 } // snapped to 5°
        waitFor(4_000) { repo.log.value.any { it.text.contains("temp 505°F (dial)") } }
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Target temperature", substring = true))
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(450f) }
        waitFor(4_000) { repo.state.value.presets[active]?.tempF == 450 }

        // ---- a rig that caps hold times: the app says so instead of quietly showing the old value
        runBlocking { app.settings.setAllowLongHold(true) }
        waitFor { runBlocking { app.settings.current() }.allowLongHold }
        repo.mock.holdCap = 90
        runBlocking { repo.savePresetToDevice(2, 500, 120, HeatingProfile.STEADY) }
        waitText("didn't accept 120s")
        waitFor { repo.state.value.presets[2]?.holdSeconds == 90 }
        repo.mock.holdCap = null
        runBlocking { repo.savePresetToDevice(2, 500, 120, HeatingProfile.STEADY) }
        waitText("accepted a 120s hold")
        waitFor { repo.state.value.presets[2]?.holdSeconds == 120 }
        runBlocking { app.settings.setAllowLongHold(false) }

        // ---- charger: plug in → phone vibrates (two taps) and a time-to-full appears; unplug → one buzz
        assertEquals(null, app.haptics.lastPattern)
        repo.mock.charging = true
        waitFor(5_000) { app.haptics.lastPattern == "plugged" }
        waitText("Charging started")
        waitFor(20_000) { app.charge.eta.value is ChargeEstimator.Eta.Minutes }
        rule.onNodeWithText("CYCLES LEFT", substring = true).scroll()
        shot("02b_control_charging")
        repo.mock.charging = false
        waitFor(5_000) { app.haptics.lastPattern == "unplugged" }
        waitFor(3_000) { app.charge.eta.value == ChargeEstimator.Eta.NotCharging }
        assertTrue("charge rate learned", runBlocking { app.settings.current().chargeRates.high != null }) // mock starts at 87 %: upper band

        // ---- start a heat cycle
        rule.onNodeWithText("Start heat cycle").scroll().tap()
        waitFor { repo.state.value.status?.sessionActive == true }
        waitText("Heating")
        waitText("sec left", 20_000) // at temperature: the hold countdown ring
        rule.onNodeWithText("Stop").scroll()
        shot("03a_control_heating_ring")
        val presetF = repo.state.value.presets[1]!!.tempF
        assertEquals(450, presetF)

        // +5 twice → offset +10
        rule.onNodeWithText("+5").scroll().tap()
        rule.onNodeWithText("+5").performClick()
        waitFor(5_000) { repo.state.value.status?.tempShift == 10 && repo.state.value.pendingLiveTargetF == null }
        waitText("460°F")
        shot("03_control_heating_plus10")

        // Type an exact value far outside the ±50 offset → temporary preset override
        // (Robolectric can't idle Compose dialogs, so call what the entry dialog calls.)
        repo.setLiveTarget(620)
        waitFor(5_000) { repo.state.value.presets[1]?.tempF == 620 && repo.state.value.status?.tempShift == 0 }
        assertTrue("override should be active", repo.overrideActive())
        waitText("restored automatically")
        shot("05_control_override_620")

        // Back within range → preset restored, offset used instead
        repo.setLiveTarget(480)
        waitFor(5_000) { repo.state.value.presets[1]?.tempF == 450 && repo.state.value.status?.tempShift == 30 }

        // Go out of range again, then stop: preset must be restored to 450
        repo.setLiveTarget(400 + 250) // 650 °F
        waitFor(5_000) { repo.state.value.presets[1]?.tempF == 650 }
        rule.onNodeWithText("Stop").performClick()
        waitFor(6_000) { repo.state.value.status?.sessionActive == false && repo.state.value.presets[1]?.tempF == 450 }
        waitFor(6_000) { runBlocking { app.settings.current().pendingRestore == null } }

        // ---- lights
        rule.onNodeWithText("Lights").performClick()
        waitText("Brightness")
        rule.onNodeWithText("Purple Haze").scroll().tap()
        waitFor(4_000) { repo.state.value.status?.lightMode == 11 }
        rule.onNodeWithText("Brightness", substring = true).scroll()
        shot("06_lights")
        rule.onNodeWithText("Poinsettia").scroll().tap()
        waitFor(4_000) { repo.state.value.status?.lightMode == 34 }
        shot("07_lights_holiday")

        // ---- presets: edit slot 3 and save to rig
        rule.onNodeWithText("Presets").performClick()
        waitText("On the rig")
        shot("08_presets")

        // ---- run a short cycle so history has data
        repo.startSession()
        waitFor { repo.state.value.status?.sessionActive == true }
        Thread.sleep(3_000)
        repo.stopSession()
        waitFor(6_000) { repo.state.value.status?.sessionActive == false }

        // ---- insights: stats, then the log
        rule.onNodeWithText("Insights").performClick()
        waitText("DABS PER DAY")
        shot("09a_stats")
        rule.onNodeWithText("History").performClick()
        waitText("Cycle log")
        waitFor(6_000) { runBlocking { app.db.cycles().get(1) != null } }
        shot("09_history")

        // ---- community: leaderboard (preview people + you, from the mock's dab count)
        rule.onNodeWithText("Community").performClick()
        waitText("YOUR RANK")
        waitText("AROUND YOU")
        waitText("YOU")
        shot("09b_leaderboard")
        rule.onNodeWithText("Include me").scroll()
        shot("09c_leaderboard_around_you")
        rule.onNodeWithText("Live globe").performClick()
        waitText("ONLINE NOW")
        waitFor { rule.onAllNodesWithText("In a session", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_500)
        shot("09d_globe")

        // hiding a section also takes you off it; hiding both removes the Community view
        runBlocking { app.settings.setShowLeaderboard(false) }
        waitFor { runBlocking { app.settings.current() }.let { !it.joinLeaderboard && !it.showLeaderboard } }
        waitFor { rule.onAllNodesWithText("Leaderboard").fetchSemanticsNodes().isEmpty() }
        runBlocking { app.settings.setShowGlobe(false) }
        waitFor { rule.onAllNodesWithText("Community").fetchSemanticsNodes().isEmpty() }
        waitText("DABS PER DAY") // fell back to Stats
        runBlocking { app.settings.setShowLeaderboard(true); app.settings.setJoinLeaderboard(true); app.settings.setShowGlobe(true) }
        waitText("Community")

        // ---- settings + rename
        rule.onNodeWithText("Settings").performClick()
        waitText("FIRMWARE · OPTIONAL")
        shot("10_settings")
        rule.onNodeWithText("Show live globe").scroll()
        shot("10b_settings_community")
        runBlocking { repo.renameDevice("Test Rig 2") }
        waitFor(4_000) { repo.state.value.name == "Test Rig 2" }

        // ---- debug
        rule.onNodeWithText("Open debug tools").scroll().tap()
        waitText("Raw hex")
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextReplacement("B2 04 FF B2")
        rule.onNodeWithText("Send").performClick()
        waitFor(4_000) { repo.log.value.any { it.text == "Raw command" } }
        shot("11_debug")

        // factory reset must be blocked
        runBlocking { repo.send(frame(0xB8, 0xFF), "factory reset test") }
        assertTrue(repo.log.value.any { it.text.contains("blocked (factory") })

        // ---- firmware transfer against the mock: 40 KB image = 2560 blocks, CRC-checked every 128
        val image = ByteArray(40_000) { (it * 31 + 7).toByte() }
        val result = runBlocking { app.firmware.transfer(image) }
        assertEquals(OtaState.Done, result)
        // the mock "reboots" after flashing; auto-reconnect should bring it back on the new version
        waitFor(15_000) { repo.state.value.conn == Conn.CONNECTED && repo.state.value.info?.firmwareVersion == "SW2-261202" }

        // ---- auto-reconnect after link loss
        repo.simulateLinkLoss()
        waitFor(3_000) { repo.state.value.conn != Conn.CONNECTED }
        waitFor(10_000) { repo.state.value.conn == Conn.CONNECTED }
    }
}
