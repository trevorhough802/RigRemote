package app.rigremote.data

import kotlin.math.ceil

/**
 * Time-to-full estimate for the rig's battery.
 *
 * The rig only reports whole percent, so a rate is measured between two moments the
 * reading ticked up (both are exact boundaries), never from when we happened to connect.
 * Lithium cells charge more slowly near full, so rates are learned separately below and
 * above [TAPER_PCT]. Learned rates are kept between charges, so an estimate is ready
 * as soon as the rig is plugged in next time.
 */
object ChargeEstimator {
    const val TAPER_PCT = 80

    /** Typical slowdown above [TAPER_PCT], used until the rig's own taper has been measured. */
    const val DEFAULT_TAPER = 0.5

    /** Percent gained before a live measurement counts. */
    const val MIN_GAIN_PCT = 2

    /** Charging rates in percent per minute; null until measured. */
    data class Rates(val low: Double? = null, val high: Double? = null)

    sealed interface Eta {
        data object NotCharging : Eta
        data object Full : Eta
        /** Charging, but no rate has been measured yet. */
        data object Learning : Eta
        /** [rough] means part of it is an assumption rather than a measurement. */
        data class Minutes(val minutes: Int, val rough: Boolean) : Eta
    }

    fun eta(pct: Int?, charging: Boolean, rates: Rates): Eta {
        if (pct == null || !charging) return Eta.NotCharging
        if (pct >= 100) return Eta.Full
        val low = rates.low
        var rough = false
        val high = rates.high ?: low?.let { rough = true; it * DEFAULT_TAPER }
        var minutes = 0.0
        if (pct < TAPER_PCT) {
            if (low == null) return Eta.Learning
            minutes += (TAPER_PCT - pct) / low
        }
        if (high == null) return Eta.Learning
        minutes += (100 - maxOf(pct, TAPER_PCT)) / high
        return Eta.Minutes(ceil(minutes).toInt().coerceAtLeast(1), rough)
    }

    /** Blends a new measurement into what was learned before; recent charges count more. */
    fun blend(old: Double?, new: Double): Double = if (old == null) new else old * 0.6 + new * 0.4

    /**
     * Follows one charging stretch and measures its rate per band.
     * Feed it every battery reading while charging; call [reset] when charging stops.
     */
    class Session {
        private var lastPct: Int? = null
        /** Where each band's measurement starts: (percent, time) of a tick-up. */
        private val anchors = arrayOfNulls<Pair<Int, Long>>(2)
        private val measured = arrayOfNulls<Double>(2)

        fun rates(): Rates = Rates(measured[0], measured[1])

        fun add(pct: Int, atMs: Long) {
            val prev = lastPct
            lastPct = pct
            if (prev != null && pct < prev) anchors.fill(null) // reading dropped: start over
            if (prev == null || pct <= prev) return
            // The reading just ticked up, so this is an exact boundary. A tick up to 80 % both
            // ends the lower band and starts the upper one.
            if (pct <= TAPER_PCT) track(0, pct, atMs)
            if (pct >= TAPER_PCT) track(1, pct, atMs)
        }

        private fun track(band: Int, pct: Int, atMs: Long) {
            val a = anchors[band]
            if (a == null) { anchors[band] = pct to atMs; return }
            val gained = pct - a.first
            val minutes = (atMs - a.second) / 60_000.0
            if (gained >= MIN_GAIN_PCT && minutes > 0) measured[band] = gained / minutes
        }

        fun reset() {
            lastPct = null
            anchors.fill(null)
            measured.fill(null)
        }
    }
}

/** "1 h 05 min" / "45 min". */
fun formatDuration(minutes: Int): String =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h %02d min".format(minutes % 60)
