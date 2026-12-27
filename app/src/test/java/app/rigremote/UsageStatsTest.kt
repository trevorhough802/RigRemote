package app.rigremote

import app.rigremote.data.HeatCycle
import app.rigremote.data.TempCount
import app.rigremote.data.UsageStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class UsageStatsTest {
    private val zone = ZoneOffset.UTC
    private val now = LocalDateTime.of(2026, 12, 20, 18, 0).toInstant(zone).toEpochMilli()
    private fun at(daysAgo: Long, hour: Int = 12) = LocalDateTime.of(2026, 12, 20, hour, 0).minusDays(daysAgo).toInstant(zone).toEpochMilli()
    private fun dab(daysAgo: Long, temp: Int = 500, drain: Int = 3, hour: Int = 12, secs: Long = 60, charging: Boolean = false) =
        HeatCycle(deviceAddress = "x", startedAt = at(daysAgo, hour), endedAt = at(daysAgo, hour) + secs * 1000, presetSlot = 1,
            targetTempF = temp, batteryStart = 80, batteryEnd = 80 - drain, complete = true, charging = charging)

    @Test fun countsDaysWeeksAndStreaks() {
        val cycles = listOf(
            dab(0), dab(0), dab(1), dab(2), // 3-day streak ending today
            dab(4), dab(5), dab(6), dab(7), // a 4-day run earlier
            dab(9),
        )
        val u = UsageStats.compute(cycles, now, zone)
        assertEquals(14, u.days.size)
        assertEquals(2, u.days.last().dabs)
        assertEquals(7, u.thisWeek) // days 0..6
        assertEquals(2, u.lastWeek) // days 7..13
        assertEquals(3, u.streak)
        assertEquals(4, u.bestStreak)
        assertEquals(9, u.total)
    }

    @Test fun streakStillRunsThroughYesterdayBeforeTodaysFirstDab() {
        val u = UsageStats.compute(listOf(dab(1), dab(2)), now, zone)
        assertEquals(2, u.streak)
    }

    @Test fun shortOrUnfinishedCyclesAreNotDabs() {
        val stopped = dab(0, secs = 5)
        val running = dab(0).copy(endedAt = null)
        val u = UsageStats.compute(listOf(stopped, running), now, zone)
        assertEquals(0, u.total)
        assertEquals(0, u.streak)
        assertNull(u.avgDrainPct)
    }

    @Test fun favouriteTemperaturesAndBatteryPerDab() {
        val cycles = listOf(dab(0, 500, 2), dab(1, 503, 4), dab(2, 550, 6), dab(3, 500, 9, charging = true))
        val u = UsageStats.compute(cycles, now, zone)
        assertEquals(listOf(TempCount(500, 3), TempCount(550, 1)), u.favoriteTemps)
        assertEquals(4.0, u.avgDrainPct!!, 0.001) // the charging cycle is left out
    }
}
