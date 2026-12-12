package app.rigremote.device

import app.rigremote.data.ChargeEstimator
import app.rigremote.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * Watches the rig's charging flag and battery level.
 *  - Vibrates the phone when the rig is plugged in or unplugged (not on connecting to a rig
 *    that is already charging). A change must show in two status reports in a row, so a
 *    single glitched frame never buzzes.
 *  - Measures the charging rate and publishes a time-to-full estimate.
 */
class ChargeMonitor(
    private val repo: RigRepository,
    private val settings: SettingsStore,
    private val haptics: PhoneHaptics,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _eta = MutableStateFlow<ChargeEstimator.Eta>(ChargeEstimator.Eta.NotCharging)
    val eta: StateFlow<ChargeEstimator.Eta> = _eta.asStateFlow()

    private val session = ChargeEstimator.Session()
    private var address: String? = null
    private var stable: Boolean? = null
    private var candidate: Boolean? = null

    fun start() {
        // Every raw status report counts (the state stream merges identical reports, which would
        // hide the second "unplugged" report); connection changes come from the state stream.
        scope.launch {
            repo.incoming.collect { i ->
                if (i is app.rigremote.protocol.Incoming.Status) onStatus(i.s, repo.state.value)
            }
        }
        scope.launch {
            repo.state.collect { st ->
                if (!st.connected || st.address != address) onLinkChange(st)
            }
        }
    }

    private val lock = kotlinx.coroutines.sync.Mutex()

    private suspend fun onLinkChange(st: RigState) = lock.withLock {
        if (stable == true) finishCharge()
        address = if (st.connected) st.address else null
        stable = null; candidate = null
        _eta.value = ChargeEstimator.Eta.NotCharging
    }

    private suspend fun onStatus(s: app.rigremote.protocol.StatusFrame, st: RigState) = lock.withLock {
        if (!st.connected) return@withLock
        if (st.address != address) {
            if (stable == true) finishCharge()
            address = st.address; stable = null; candidate = null
        }
        val charging = s.charging
        when {
            stable == null -> stable = charging // first report on this connection: no alert
            charging != stable -> {
                if (candidate == charging) {
                    stable = charging; candidate = null
                    onChargerChange(charging)
                } else {
                    candidate = charging
                }
            }
            else -> candidate = null
        }

        if (stable == true) session.add(s.battery, now())
        val learned = settings.current().chargeRates
        val live = session.rates()
        _eta.value = ChargeEstimator.eta(
            s.battery, stable == true,
            ChargeEstimator.Rates(live.low ?: learned.low, live.high ?: learned.high),
        )
    }

    private suspend fun onChargerChange(charging: Boolean) {
        if (!charging) finishCharge()
        repo.notify(if (charging) "Charging started" else "Charger unplugged")
        if (settings.current().vibrateOnCharger) {
            if (charging) haptics.chargerConnected() else haptics.chargerDisconnected()
        }
    }

    private suspend fun finishCharge() {
        val measured = session.rates()
        if (measured.low != null || measured.high != null) settings.learnChargeRates(measured)
        session.reset()
    }
}
