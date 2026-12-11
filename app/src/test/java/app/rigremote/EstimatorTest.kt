package app.rigremote

import app.rigremote.data.BatteryEstimator
import app.rigremote.data.Estimate
import app.rigremote.data.HeatCycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimatorTest {
    private fun cycle(tempF: Int, start: Int, end: Int?, charging: Boolean = false, complete: Boolean = true) =
        HeatCycle(
            deviceAddress = "x", startedAt = 0, endedAt = 60_000, presetSlot = 1, targetTempF = tempF,
            batteryStart = start, batteryEnd = end, charging = charging, complete = complete,
        )

    @Test fun learningWithNoData() {
        val e = BatteryEstimator.estimate(emptyList(), 500, 80, false) as Estimate.Learning
        assertEquals(3, e.moreNeeded)
        assertNull(e.fallbackCyclesLeft)
    }

    @Test fun readyAfterThreeCleanCycles() {
        val cycles = listOf(cycle(500, 80, 77), cycle(500, 77, 75), cycle(498, 75, 71)) // drains 3,2,4 → avg 3
        val e = BatteryEstimator.estimate(cycles, 500, 60, false) as Estimate.Ready
        assertEquals(20, e.cyclesLeft)
        assertEquals(3, e.samples)
    }

    @Test fun ignoresChargingAndIncomplete() {
        val cycles = listOf(
            cycle(500, 80, 77), cycle(500, 77, 75),
            cycle(500, 50, 60, charging = true), cycle(500, 70, null, complete = false),
        )
        val e = BatteryEstimator.estimate(cycles, 500, 60, false) as Estimate.Learning
        assertEquals(1, e.moreNeeded)
    }

    @Test fun fallsBackToSimilarTemps() {
        val cycles = listOf(cycle(480, 80, 77), cycle(480, 77, 74), cycle(470, 74, 71))
        val e = BatteryEstimator.estimate(cycles, 500, 60, false) as Estimate.Learning
        assertEquals(3, e.moreNeeded)
        assertEquals(20, e.fallbackCyclesLeft)
        assertTrue(e.basis!!.contains("similar"))
    }

    @Test fun unavailableWhileCharging() {
        assertEquals(Estimate.Unavailable, BatteryEstimator.estimate(emptyList(), 500, 60, true))
    }
}
