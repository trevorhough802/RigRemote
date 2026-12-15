package app.rigremote.device

import app.rigremote.data.CycleDao
import app.rigremote.data.HeatCycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Logs every heat cycle locally: start/end time, preset, target temperature and battery %.
 * Cycles cut off by a disconnect stay incomplete, and so do cycles the app only joined partway
 * (it connected, or reconnected, while the coil was already on): their starting battery % is
 * unknown, so their drain would read too low. Cycles where charging was seen are flagged.
 * The estimator ignores all of these.
 */
class CycleTracker(
    private val repo: RigRepository,
    private val dao: CycleDao,
    private val scope: CoroutineScope,
) {
    private var openId: Long? = null
    private var startTarget: Int? = null
    private var wasActive = false
    /** True once an idle status has been seen on this connection, so a session that starts is seen from its start. */
    private var seenIdle = false
    private var joinedLate = false
    // Each flag is written once per cycle. Status reports arrive every second, and every write makes
    // the history and the battery estimate reload, so rewriting the same value would waste battery.
    private var markedCharging = false
    private var markedAdjusted = false
    private var settleJob: Job? = null

    fun start() {
        scope.launch { closeOrphans(dao, System.currentTimeMillis()) }
        scope.launch {
            repo.state.collect { st -> onState(st) }
        }
    }

    private suspend fun onState(st: RigState) {
        val s = st.status
        if (!st.connected || s == null) {
            // Lost the link mid-cycle: leave it incomplete so it is never counted.
            openId?.let { id -> dao.finish(id, System.currentTimeMillis(), null, complete = false, charging = false, liveAdjusted = false) }
            openId = null; wasActive = false; seenIdle = false
            return
        }
        val active = s.sessionActive
        if (active && !wasActive) {
            settleJob?.cancel()
            joinedLate = !seenIdle
            val target = repo.liveTargetF(st) ?: st.activePreset?.tempF ?: 0
            startTarget = target
            markedCharging = s.charging; markedAdjusted = false
            openId = dao.insert(
                HeatCycle(
                    deviceAddress = st.address ?: "", startedAt = System.currentTimeMillis(),
                    presetSlot = s.preset, targetTempF = target, batteryStart = s.battery, charging = s.charging,
                )
            )
        } else if (active) {
            val id = openId
            if (id != null) {
                if (s.charging && !markedCharging) { dao.markCharging(id); markedCharging = true }
                val t = repo.liveTargetF(st)
                if (!markedAdjusted && t != null && startTarget != null && t != startTarget) {
                    dao.markAdjusted(id); markedAdjusted = true
                }
            }
        } else if (wasActive) {
            val id = openId
            if (id != null) {
                val existing = dao.get(id)
                dao.finish(
                    id, System.currentTimeMillis(), s.battery, complete = !joinedLate,
                    charging = (existing?.charging ?: false) || s.charging,
                    liveAdjusted = existing?.liveAdjusted ?: false,
                )
                // The battery reading often settles a little after the coil switches off.
                settleJob = scope.launch {
                    delay(20_000)
                    val now = repo.state.value
                    val ns = now.status
                    if (now.connected && ns != null && !ns.sessionActive && !ns.charging) {
                        val c = dao.get(id)
                        if (c?.batteryEnd != null && ns.battery < c.batteryEnd) dao.updateBatteryEnd(id, ns.battery)
                    }
                }
            }
            openId = null
        }
        if (!active) seenIdle = true
        wasActive = active
    }

    companion object {
        /**
         * Closes every cycle left open by an earlier run of the app (killed mid-cycle). At startup
         * no cycle can be open yet, so any open row is an orphan, however recent; otherwise it
         * would show "In progress" in History for good. Orphans stay incomplete and never count.
         */
        suspend fun closeOrphans(dao: CycleDao, now: Long) = dao.abandonStale(now, olderThan = Long.MAX_VALUE)
    }
}
