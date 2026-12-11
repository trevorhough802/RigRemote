package app.rigremote.data

import kotlin.math.abs
import kotlin.math.floor

sealed interface Estimate {
    /** Enough data for this temperature. */
    data class Ready(val cyclesLeft: Int, val avgDrainPct: Double, val samples: Int) : Estimate

    /**
     * Not enough data for this exact temperature yet.
     * [fallbackCyclesLeft] is a rough guess from nearby temperatures, or null when there is nothing to go on.
     */
    data class Learning(val moreNeeded: Int, val fallbackCyclesLeft: Int?, val basis: String?) : Estimate

    data object Unavailable : Estimate
}

data class TempStat(val bucketF: Int, val samples: Int, val avgDrain: Double)

/**
 * Estimates how many heat cycles the battery has left at the active preset's temperature.
 *
 * Cycles are grouped into 10 °F buckets, so small edits to a preset keep its history. A cycle is
 * usable when it ended normally, no charging was seen, and the drain is plausible (0–30 %).
 */
object BatteryEstimator {
    const val MIN_SAMPLES = 3
    const val BUCKET_F = 10
    const val MIN_CYCLE_MS = 15_000L
    private const val NEAR_F = 40

    fun bucket(tempF: Int): Int = ((tempF + BUCKET_F / 2) / BUCKET_F) * BUCKET_F

    fun drain(c: HeatCycle): Int? {
        if (!c.complete || c.charging || c.liveAdjusted) return null
        val ended = c.endedAt ?: return null
        if (ended - c.startedAt < MIN_CYCLE_MS) return null // stopped right away: not a real dab
        val end = c.batteryEnd ?: return null
        val d = c.batteryStart - end
        return if (d in 0..30) d else null
    }

    fun stats(cycles: List<HeatCycle>): List<TempStat> =
        cycles.mapNotNull { c -> drain(c)?.let { bucket(c.targetTempF) to it } }
            .groupBy({ it.first }, { it.second })
            .map { (b, ds) -> TempStat(b, ds.size, ds.average()) }
            .sortedBy { it.bucketF }

    fun estimate(cycles: List<HeatCycle>, targetF: Int?, batteryPct: Int?, charging: Boolean): Estimate {
        if (targetF == null || batteryPct == null || charging) return Estimate.Unavailable
        val all = stats(cycles)
        val mine = all.firstOrNull { it.bucketF == bucket(targetF) }
        if (mine != null && mine.samples >= MIN_SAMPLES) {
            return Estimate.Ready(cyclesLeft(batteryPct, mine.avgDrain), mine.avgDrain, mine.samples)
        }
        val needed = MIN_SAMPLES - (mine?.samples ?: 0)

        // Fallback 1: weighted average of nearby temperatures (closer buckets count more).
        val near = all.filter { abs(it.bucketF - targetF) <= NEAR_F && it.samples > 0 }
        if (near.sumOf { it.samples } >= MIN_SAMPLES) {
            var wSum = 0.0; var dSum = 0.0
            near.forEach { s ->
                val w = s.samples / (1.0 + abs(s.bucketF - targetF) / 10.0)
                wSum += w; dSum += w * s.avgDrain
            }
            val avg = dSum / wSum
            return Estimate.Learning(needed, cyclesLeft(batteryPct, avg), "similar temps")
        }

        // Fallback 2: straight-line fit of drain vs temperature across everything we have.
        val points = cycles.mapNotNull { c -> drain(c)?.let { c.targetTempF.toDouble() to it.toDouble() } }
        if (points.size >= MIN_SAMPLES && points.map { it.first }.distinct().size >= 2) {
            val mx = points.map { it.first }.average(); val my = points.map { it.second }.average()
            val sxx = points.sumOf { (it.first - mx) * (it.first - mx) }
            val sxy = points.sumOf { (it.first - mx) * (it.second - my) }
            val slope = if (sxx == 0.0) 0.0 else sxy / sxx
            val predicted = (my + slope * (targetF - mx)).coerceAtLeast(0.3)
            return Estimate.Learning(needed, cyclesLeft(batteryPct, predicted), "trend across temps")
        }
        return Estimate.Learning(needed, null, null)
    }

    private fun cyclesLeft(battery: Int, avgDrain: Double): Int =
        if (avgDrain <= 0.05) 99 else floor(battery / avgDrain).toInt().coerceIn(0, 999)
}
