package app.rigremote

import androidx.compose.ui.geometry.Offset
import app.rigremote.ui.dialValue
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class DialTest {
    private val range = 250..650

    /** A point on the dial at [deg] degrees (0° = right, clockwise, as on screen). */
    private fun at(deg: Double) = Offset((cos(Math.toRadians(deg)) * 100).toFloat(), (sin(Math.toRadians(deg)) * 100).toFloat())

    @Test
    fun anglesMapToTheScale() {
        // The dial runs from 150° (0) clockwise through 270° (top) to 390° = 30° (700 °F).
        assertEquals(350, dialValue(at(270.0), 700, range))            // straight up = half of 700
        assertEquals(650, dialValue(at(30.0 - 240.0 * 50 / 700), 700, range))
        assertEquals(500, dialValue(at(150.0 + 240.0 * 500 / 700), 700, range))
    }

    @Test
    fun snapsToFiveAndClampsToTheRigsRange() {
        assertEquals(505, dialValue(at(150.0 + 240.0 * 503.4 / 700), 700, range))
        assertEquals(250, dialValue(at(150.0 + 240.0 * 40 / 700), 700, range)) // below the rig's minimum
        assertEquals(650, dialValue(at(29.0), 700, range))                       // near the top end
    }

    @Test
    fun theGapAtTheBottomGoesToTheNearestEnd() {
        assertEquals(250, dialValue(at(120.0), 700, range)) // just left of bottom → start
        assertEquals(650, dialValue(at(60.0), 700, range))  // just right of bottom → end
    }
}
