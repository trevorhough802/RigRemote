package app.rigremote

import app.rigremote.device.SessionAlert
import app.rigremote.device.SessionAlertLogic
import app.rigremote.ui.SessionPhase
import app.rigremote.ui.sessionPhase
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionAlertLogicTest {
    private fun run(steps: List<Triple<Boolean, Int?, Int>>, target: Int = 500): List<SessionAlert> {
        val l = SessionAlertLogic()
        return steps.flatMap { (active, live, left) -> l.update(active, live, target, left) }
    }

    @Test fun readyOnceThenEndingOnce() {
        val out = run(listOf(
            Triple(true, 300, 30), Triple(true, 450, 30), Triple(true, 498, 30), // reached (within 3)
            Triple(true, 500, 20), Triple(true, 500, 6), Triple(true, 500, 5),   // ending at 5 s
            Triple(true, 500, 4), Triple(true, 500, 1), Triple(false, 480, 0),
        ))
        assertEquals(listOf(SessionAlert.READY, SessionAlert.ENDING), out)
    }

    @Test fun joiningNearTheEndDoesNotAlarm() {
        assertEquals(listOf(SessionAlert.READY), run(listOf(Triple(true, 500, 3), Triple(true, 500, 2))))
    }

    @Test fun extendingWarnsAgainNearTheNewEnd() {
        val out = run(listOf(
            Triple(true, 500, 10), Triple(true, 500, 5), // ready + ending
            Triple(true, 500, 14), Triple(true, 500, 6), Triple(true, 500, 5), // +10 s, then ending again
        ))
        assertEquals(listOf(SessionAlert.READY, SessionAlert.ENDING, SessionAlert.ENDING), out)
    }

    @Test fun eachSessionStartsFresh() {
        val out = run(listOf(
            Triple(true, 500, 10), Triple(false, 400, 0),
            Triple(true, 300, 10), Triple(true, 499, 10),
        ))
        assertEquals(listOf(SessionAlert.READY, SessionAlert.READY), out)
    }

    @Test fun phase() {
        assertEquals(SessionPhase.HEATING_UP, sessionPhase(400, 500))
        assertEquals(SessionPhase.HOLDING, sessionPhase(497, 500))
        assertEquals(SessionPhase.HEATING_UP, sessionPhase(null, 500))
    }
}
