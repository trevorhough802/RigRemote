package app.rigremote

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rigremote.protocol.TempUnit
import app.rigremote.ui.RigTheme
import app.rigremote.ui.Speedometer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.math.cos
import kotlin.math.sin

/** Drags the dial's target marker with a real finger gesture, more than once. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class DialDragTest {
    @get:Rule val rule = createComposeRule()

    /** Where the marker for [value] sits on a dial of [sizePx], matching Speedometer's geometry. */
    private fun markerAt(value: Int, sizePx: Float): Offset {
        val r = sizePx / 2f
        val radius = r * 0.90f + r * 0.045f * 1.8f
        val a = Math.toRadians(150.0 + 240.0 * value / 700)
        return Offset(r + (cos(a) * radius).toFloat(), r + (sin(a) * radius).toFloat())
    }

    @Test
    fun markerKeepsWorkingAfterTheFirstDrag() {
        var target by mutableStateOf(450)
        val sets = mutableListOf<Int>()
        rule.setContent {
            RigTheme {
                Speedometer(
                    live = 70, target = target, unit = TempUnit.F, active = false,
                    modifier = Modifier.size(320.dp), targetRange = 250..650,
                    onTargetSet = { v -> sets += v; target = v },
                ) {}
            }
        }
        val dial = rule.onNodeWithContentDescription("Target temperature, drag the marker to change")

        fun drag(from: Int, to: Int) {
            dial.performTouchInput {
                val s = width.toFloat()
                down(markerAt(from, s))
                // Several small moves, like a finger, ending at the new value.
                for (i in 1..8) moveTo(markerAt(from + (to - from) * i / 8, s))
                up()
            }
            rule.waitForIdle()
        }

        drag(450, 550)
        assertEquals(550, target)
        // The bug: after one drag the marker ignored touches at its new position.
        drag(550, 400)
        assertEquals(400, target)
        drag(400, 600)
        assertEquals(listOf(550, 400, 600), sets)
    }
}
