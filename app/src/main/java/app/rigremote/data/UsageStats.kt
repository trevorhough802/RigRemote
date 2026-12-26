package app.rigremote.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class DayCount(val day: LocalDate, val dabs: Int)
data class TempCount(val tempF: Int, val dabs: Int)

data class Usage(
    /** One entry per day, oldest first, ending today. */
    val days: List<DayCount>,
    val thisWeek: Int,
    val lastWeek: Int,
    /** Days in a row with at least one dab, ending today (or yesterday, if none yet today). */
    val streak: Int,
    val bestStreak: Int,
    /** Average battery used per complete, uncharged cycle; null before there's any. */
    val avgDrainPct: Double?,
    /** Most-used target temperatures (10 °F buckets), most first. */
    val favoriteTemps: List<TempCount>,
    val total: Int,
    val since: LocalDate?,
)

/** Usage numbers from this phone's heat-cycle log. Pure, so it can be tested. */
object UsageStats {
    /** A logged cycle counts as a dab once it has ended and ran long enough to be real. */
    fun isDab(c: HeatCycle): Boolean {
        val end = c.endedAt ?: return false
        return end - c.startedAt >= BatteryEstimator.MIN_CYCLE_MS
    }

    fun compute(cycles: List<HeatCycle>, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), dayCount: Int = 14): Usage {
        val dabs = cycles.filter(::isDab)
        fun dayOf(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        val today = dayOf(now)
        val perDay = dabs.groupingBy { dayOf(it.startedAt) }.eachCount()
        val days = (dayCount - 1 downTo 0).map { back -> today.minusDays(back.toLong()).let { DayCount(it, perDay[it] ?: 0) } }
        fun range(fromBack: Long, toBack: Long) = (toBack..fromBack).sumOf { perDay[today.minusDays(it)] ?: 0 }

        // Current streak: today counts if you've dabbed; otherwise it can still run through yesterday.
        var streak = 0
        var d = if ((perDay[today] ?: 0) > 0) today else today.minusDays(1)
        while ((perDay[d] ?: 0) > 0) { streak++; d = d.minusDays(1) }

        var best = 0; var run = 0; var prev: LocalDate? = null
        for (day in perDay.keys.sorted()) {
            run = if (prev != null && day == prev.plusDays(1)) run + 1 else 1
            best = maxOf(best, run); prev = day
        }

        val drains = dabs.mapNotNull(BatteryEstimator::drain)
        val temps = dabs.groupingBy { BatteryEstimator.bucket(it.targetTempF) }.eachCount()
            .map { (t, n) -> TempCount(t, n) }.sortedWith(compareByDescending<TempCount> { it.dabs }.thenBy { it.tempF }).take(5)

        return Usage(
            days = days,
            thisWeek = range(6, 0),
            lastWeek = range(13, 7),
            streak = streak,
            bestStreak = maxOf(best, streak),
            avgDrainPct = if (drains.isEmpty()) null else drains.average(),
            favoriteTemps = temps,
            total = dabs.size,
            since = dabs.minOfOrNull { it.startedAt }?.let(::dayOf),
        )
    }
}
