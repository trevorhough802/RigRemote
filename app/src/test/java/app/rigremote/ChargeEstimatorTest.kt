package app.rigremote

import app.rigremote.data.ChargeEstimator
import app.rigremote.data.ChargeEstimator.Eta
import app.rigremote.data.ChargeEstimator.Rates
import app.rigremote.data.formatDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChargeEstimatorTest {
    private val min = 60_000L

    @Test fun notChargingOrFull() {
        assertEquals(Eta.NotCharging, ChargeEstimator.eta(50, false, Rates(1.0, 0.5)))
        assertEquals(Eta.Full, ChargeEstimator.eta(100, true, Rates()))
        assertEquals(Eta.Learning, ChargeEstimator.eta(50, true, Rates()))
    }

    @Test fun etaUsesBothBands() {
        // 60→80 at 1 %/min = 20 min, 80→100 at 0.5 %/min = 40 min.
        assertEquals(Eta.Minutes(60, rough = false), ChargeEstimator.eta(60, true, Rates(1.0, 0.5)))
        // Above 80 only the upper band counts.
        assertEquals(Eta.Minutes(20, rough = false), ChargeEstimator.eta(90, true, Rates(1.0, 0.5)))
        // Upper band not measured yet: assume the usual taper and flag it as rough.
        assertEquals(Eta.Minutes(60, rough = true), ChargeEstimator.eta(60, true, Rates(1.0, null)))
    }

    @Test fun sessionMeasuresBetweenTicksOnly() {
        val s = ChargeEstimator.Session()
        // Connected part-way through 50 %: the first reading is not a boundary.
        s.add(50, 0)
        s.add(51, 3 * min)       // first tick-up: anchor
        s.add(51, 4 * min)
        s.add(52, 5 * min)       // only 1 % gained: not enough yet
        assertNull(s.rates().low)
        s.add(53, 7 * min)       // 2 % in 4 min
        assertEquals(0.5, s.rates().low!!, 1e-9)
    }

    @Test fun sessionSplitsAtTaper() {
        val s = ChargeEstimator.Session()
        s.add(77, 0)
        s.add(78, 0)
        s.add(80, 4 * min)       // 78→80 in 4 min = 0.5 %/min, and anchors the upper band
        s.add(81, 8 * min)
        s.add(82, 12 * min)      // 80→82 in 8 min = 0.25 %/min
        assertEquals(0.5, s.rates().low!!, 1e-9)
        assertEquals(0.25, s.rates().high!!, 1e-9)
        s.reset()
        assertEquals(Rates(), s.rates())
    }

    @Test fun blendAndFormat() {
        assertEquals(1.0, ChargeEstimator.blend(null, 1.0), 1e-9)
        assertEquals(0.8, ChargeEstimator.blend(1.0, 0.5), 1e-9)
        assertEquals("45 min", formatDuration(45))
        assertEquals("1 h 05 min", formatDuration(65))
    }
}
