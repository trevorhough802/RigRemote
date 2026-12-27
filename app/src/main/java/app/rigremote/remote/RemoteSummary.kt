package app.rigremote.remote

import app.rigremote.device.RigState
import app.rigremote.protocol.TempUnit
import app.rigremote.protocol.fToC
import app.rigremote.ui.SessionPhase
import app.rigremote.ui.sessionPhase

/** What the notification, widget and Quick Settings tile show. Pure, so it can be tested. */
data class RemoteSummary(
    val connected: Boolean,
    val active: Boolean,
    val name: String,
    val temp: String,
    val status: String,
    val battery: String,
    val button: String,
    val holdLeft: Int,
    val holdTotal: Int,
) {
    companion object {
        fun of(st: RigState, targetF: Int?, holdTotal: Int = 0, lastName: String? = null): RemoteSummary {
            val s = st.status
            val unit = st.unit
            val u = if (unit == TempUnit.F) "°F" else "°C"
            val target = targetF?.let { if (unit == TempUnit.F) it else fToC(it) }
            val active = st.connected && s?.sessionActive == true
            val phase = sessionPhase(s?.liveTemp, target)
            val left = s?.sessionSecondsRemaining ?: 0
            val status = when {
                !st.connected -> "Not connected · tap to open"
                s == null -> "Waiting for the rig…"
                active && phase == SessionPhase.HEATING_UP -> "Heating to ${target ?: "—"}$u"
                active -> "At ${target ?: "—"}$u · ${left}s left"
                s.charging -> "Ready · charging"
                else -> "Ready · ${target ?: "—"}$u"
            }
            return RemoteSummary(
                connected = st.connected,
                active = active,
                name = st.name ?: lastName ?: "Rig Remote",
                temp = s?.liveTemp?.let { "$it$u" } ?: "—",
                status = status,
                battery = s?.battery?.let { "$it%" + if (s.charging) " ⚡" else "" } ?: "",
                button = when {
                    !st.connected -> "Open"
                    active -> "Stop"
                    else -> "Start"
                },
                holdLeft = if (active && phase == SessionPhase.HOLDING) left else 0,
                holdTotal = holdTotal,
            )
        }
    }
}
