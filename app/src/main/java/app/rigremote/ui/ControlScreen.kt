package app.rigremote.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.data.ChargeEstimator
import app.rigremote.data.Estimate
import app.rigremote.data.formatDuration
import app.rigremote.device.RigState
import app.rigremote.device.EXTEND_STEP_S
import app.rigremote.protocol.Limits
import app.rigremote.protocol.TempUnit
import app.rigremote.protocol.cToF
import app.rigremote.protocol.fToC
import kotlin.math.roundToInt

@Composable
fun ControlScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val names by vm.slotNames.collectAsStateWithLifecycle()
    val estimate by vm.estimate.collectAsStateWithLifecycle()
    val chargeEta by vm.chargeEta.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = st.status
    val unit = st.unit

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).tabContentPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (s == null) {
            Panel {
                Text(
                    if (st.connected) "Waiting for the rig to report status…" else "Not connected. Your rig reconnects automatically when it's nearby and on.",
                    color = Palette.TextMid, style = MaterialTheme.typography.bodyMedium,
                )
                if (st.connected && settings.writeLock && !st.isMock) {
                    Spacer(Modifier.height(8.dp))
                    Text("Write lock is on (Debug). Commands, including the clock sync, are not being sent.", style = MaterialTheme.typography.bodySmall, color = Palette.Warn)
                }
            }
        }

        HeroCard(vm, st)
        FavoritesRow(vm, st)
        LiveTempCard(vm, st)

        // ---- preset picker
        Column {
            Eyebrow("Preset", Modifier.padding(start = 4.dp, bottom = 10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tap = rememberTap()
                for (slot in 1..Limits.PRESET_SLOTS) {
                    val selected = s?.preset == slot
                    val border by animateColorAsState(if (selected) Palette.Ember else Palette.Hairline, label = "presetBorder")
                    Column(
                        Modifier
                            .weight(1f)
                            .then(if (selected) Modifier.shadow(10.dp, RoundedCornerShape(18.dp), ambientColor = Palette.Ember, spotColor = Palette.Ember) else Modifier)
                            .pressable(enabled = s != null, shape = RoundedCornerShape(18.dp)) { if (!selected) { tap.tick(); vm.repo.selectPreset(slot) } }
                            .background(
                                if (selected) Brush.verticalGradient(listOf(Color(0xFF3A1D14), Color(0xFF24140F)))
                                else Brush.verticalGradient(listOf(Palette.Surface2, Palette.Surface1)),
                                RoundedCornerShape(18.dp),
                            )
                            .border(1.dp, border, RoundedCornerShape(18.dp))
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            names[slot] ?: "$slot", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium, color = if (selected) Palette.EmberLight else Palette.TextMid,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            vm.repo.savedSlotTempF(slot, st)?.let { if (unit == TempUnit.F) "$it°" else "${fToC(it)}°" } ?: "—",
                            style = Numeric.merge(MaterialTheme.typography.titleMedium), fontWeight = FontWeight.ExtraBold,
                            color = if (selected) Palette.TextHi else Palette.TextHi.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }

        // ---- stats
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BatteryCard(s?.battery, s?.charging == true, chargeEta, Modifier.weight(1f))
            Panel(Modifier.weight(1f)) {
                Eyebrow("Total dabs")
                Spacer(Modifier.height(10.dp))
                Text(
                    st.analytics?.totalHeatingCycles?.let { "%,d".format(animatedCount(it)) } ?: "—",
                    style = Numeric.merge(MaterialTheme.typography.headlineLarge),
                )
                Spacer(Modifier.height(4.dp))
                Text("lifetime heat cycles", style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
            }
        }
        CyclesLeftCard(estimate, s?.charging == true)
    }
}

@Composable
private fun HeroCard(vm: MainViewModel, st: RigState) {
    val s = st.status
    val unit = st.unit
    val active = s?.sessionActive == true
    val target = vm.repo.liveTargetF(st)
    val live = s?.liveTemp
    val tap = rememberTap()
    // Value under the finger while the dial's target marker is dragged (display unit).
    var dragging by remember { mutableStateOf<Int?>(null) }
    val toF = { v: Int -> if (unit == TempUnit.F) v else cToF(v) }
    // A soft tick for each of the last three seconds of a session, so you know it's about to end.
    val left = if (active) s?.sessionSecondsRemaining ?: 0 else 0
    LaunchedEffect(left) { if (left in 1..3) tap.fineTick() }

    Panel(
        padding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 18.dp),
        highlight = if (active) Brush.verticalGradient(listOf(Palette.Ember.copy(alpha = 0.55f), Palette.Hairline)) else null,
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                s == null -> Pill("Offline", Palette.TextMid)
                active -> Pill(
                    if (s.sessionSecondsRemaining > 0) "Heating · ${s.sessionSecondsRemaining}s" else "Heating",
                    Palette.Ember, icon = RigIcons.FlameSolid,
                )
                else -> Pill("Ready", Palette.Ok)
            }
            Spacer(Modifier.weight(1f))
            Icon(RigIcons.Thermometer, null, tint = Palette.TextLo, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                dragging?.let { "${if (active) "Session" else "Preset ${s?.preset ?: ""}"} → $it${unitLabel(unit)}" } ?: "Target ${fmtTemp(target, unit)}",
                style = MaterialTheme.typography.labelLarge,
                color = if (dragging != null) Palette.EmberLight else Palette.TextMid,
            )
        }
        Speedometer(
            live = live, target = target?.let { if (unit == TempUnit.F) it else fToC(it) }, unit = unit, active = active,
            modifier = Modifier.fillMaxWidth(0.94f).aspectRatio(1f).align(Alignment.CenterHorizontally),
            targetRange = if (unit == TempUnit.F) Limits.TEMP_MIN_F..Limits.TEMP_MAX_F else Limits.TEMP_MIN_C..Limits.TEMP_MAX_C,
            onTargetDrag = { dragging = it },
            // Idle: saves the active preset. During a session: live adjust, the preset is left alone.
            onTargetSet = if (st.connected && s != null) { v -> if (active) vm.repo.setLiveTarget(toF(v)) else vm.repo.setActivePresetTempF(toF(v)) } else null,
        ) {
            // Digital readout in the open bottom of the dial, like a car's instrument cluster.
            Column(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        live?.toString() ?: "—",
                        style = Numeric.merge(MaterialTheme.typography.displayLarge).copy(fontSize = 54.sp, lineHeight = 56.sp),
                        color = Palette.TextHi,
                    )
                    Text(unitLabel(unit), style = MaterialTheme.typography.titleMedium, color = Palette.TextMid, modifier = Modifier.padding(top = 8.dp, start = 2.dp))
                }
                Eyebrow(if (active) "Heating" else "Coil temperature", color = if (active) Palette.Ember else Palette.TextLo)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (active) {
            val liveDisp = live
            val targetDisp = target?.let { if (unit == TempUnit.F) it else fToC(it) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SessionTimerRing(s?.sessionSecondsRemaining ?: 0, sessionPhase(liveDisp, targetDisp), Modifier.size(128.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RigButton(
                        "Stop", { vm.repo.stopSession() }, Modifier.fillMaxWidth(), kind = ButtonKind.Danger,
                        icon = RigIcons.Power, height = 56.dp, haptic = { it.reject() },
                    )
                    RigButton("+${EXTEND_STEP_S}s", { vm.repo.extendSession() }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, icon = RigIcons.Timer, height = 52.dp)
                }
            }
        } else {
            RigButton(
                "Start heat cycle", { vm.repo.startSession() }, Modifier.fillMaxWidth(), kind = ButtonKind.Primary,
                icon = RigIcons.FlameSolid, height = 58.dp, enabled = st.connected && s != null, haptic = { it.confirm() },
            )
        }
    }
}

@Composable
private fun BatteryCard(pct: Int?, charging: Boolean, eta: ChargeEstimator.Eta, modifier: Modifier) {
    val level = when {
        pct == null -> Palette.TextLo
        charging -> Palette.Ok
        pct <= 15 -> Palette.Danger
        pct <= 30 -> Palette.Warn
        else -> Palette.Ok
    }
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("Battery", Modifier.weight(1f))
            if (charging) Icon(RigIcons.Bolt, "Charging", tint = Palette.Ok, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(pct?.let { animatedCount(it).toString() } ?: "—", style = Numeric.merge(MaterialTheme.typography.headlineLarge))
            if (pct != null) Text("%", style = MaterialTheme.typography.titleMedium, color = Palette.TextMid, modifier = Modifier.padding(bottom = 4.dp, start = 1.dp))
        }
        Spacer(Modifier.height(8.dp))
        LevelBar(
            (pct ?: 0) / 100f,
            Brush.horizontalGradient(listOf(level.copy(alpha = 0.75f), level)),
            Modifier.fillMaxWidth().height(6.dp),
            flowing = charging,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            when (eta) {
                ChargeEstimator.Eta.Full -> "Fully charged"
                ChargeEstimator.Eta.Learning -> "Charging · timing it"
                is ChargeEstimator.Eta.Minutes -> "Full in ~${formatDuration(eta.minutes)}"
                ChargeEstimator.Eta.NotCharging -> if (charging) "Charging" else "On battery"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (charging) Palette.Ok else Palette.TextMid,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CyclesLeftCard(estimate: Estimate, charging: Boolean) {
    Panel {
        Eyebrow("Cycles left on this charge")
        Spacer(Modifier.height(10.dp))
        when (val e = estimate) {
            is Estimate.Ready -> {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("~${e.cyclesLeft}", style = Numeric.merge(MaterialTheme.typography.headlineLarge))
                    Text(" cycles", style = MaterialTheme.typography.titleMedium, color = Palette.TextMid, modifier = Modifier.padding(bottom = 4.dp))
                }
                Text(
                    "At this preset · avg %.1f%% per cycle from %d cycles".format(e.avgDrainPct, e.samples),
                    style = MaterialTheme.typography.bodySmall, color = Palette.TextMid,
                )
            }
            is Estimate.Learning -> {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        if (e.fallbackCyclesLeft != null) "~${e.fallbackCyclesLeft}" else "Learning",
                        style = Numeric.merge(MaterialTheme.typography.headlineLarge),
                    )
                    if (e.fallbackCyclesLeft != null) {
                        Text(" cycles", style = MaterialTheme.typography.titleMedium, color = Palette.TextMid, modifier = Modifier.padding(bottom = 4.dp))
                        Spacer(Modifier.width(8.dp))
                        Pill("Rough", Palette.Warn, dot = false, modifier = Modifier.padding(bottom = 6.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                // Progress toward a solid estimate at this temperature.
                val have = (app.rigremote.data.BatteryEstimator.MIN_SAMPLES - e.moreNeeded).coerceAtLeast(0)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(app.rigremote.data.BatteryEstimator.MIN_SAMPLES) { i ->
                        Box(
                            Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp))
                                .background(if (i < have) Palette.Ember else Palette.Surface3),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Learning: ${e.moreNeeded} more cycle${if (e.moreNeeded == 1) "" else "s"} at this temperature needed" +
                        (e.basis?.let { ". Estimate based on $it." } ?: "."),
                    style = MaterialTheme.typography.bodySmall, color = Palette.TextMid,
                )
            }
            Estimate.Unavailable -> Text(
                if (charging) "Paused while charging" else "—",
                style = MaterialTheme.typography.titleMedium, color = Palette.TextMid,
            )
        }
    }
}

@Composable
private fun LiveTempCard(vm: MainViewModel, st: RigState) {
    val s = st.status ?: return
    val unit = st.unit
    val active = s.sessionActive
    val targetF = vm.repo.liveTargetF(st)
    val savedF = vm.repo.savedPresetTempF(st)
    var editing by remember { mutableStateOf(false) }
    val tap = rememberTap()

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("Live adjust", Modifier.weight(1f))
            Text("This session only", style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
        }
        Spacer(Modifier.height(14.dp))
        if (!active) {
            Text(
                "Start a heat cycle to change the temperature on the fly. Your saved preset is never touched.",
                style = MaterialTheme.typography.bodyMedium, color = Palette.TextMid,
            )
            return@Panel
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundButton({ targetF?.let { vm.repo.setLiveTarget(step(it, -1, unit)) } }, size = 60.dp, haptic = { it.fineTick() }) {
                Text("−5", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
            }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).pressable { tap.click(); editing = true }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(fmtTemp(targetF, unit), style = Numeric.merge(MaterialTheme.typography.headlineLarge).copy(fontSize = 36.sp), textAlign = TextAlign.Center)
                Text("Tap to type", style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
            }
            RoundButton({ targetF?.let { vm.repo.setLiveTarget(step(it, +1, unit)) } }, size = 60.dp, filled = true, haptic = { it.fineTick() }) {
                Text("+5", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = Color.White)
            }
        }
        Spacer(Modifier.height(14.dp))
        val diff = if (targetF != null && savedF != null) targetF - savedF else 0
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Preset ${fmtTemp(savedF, unit)}", style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
            if (diff != 0) {
                val d = if (unit == TempUnit.F) diff else (diff * 5.0 / 9.0).roundToInt()
                Spacer(Modifier.width(8.dp))
                Pill("${if (d > 0) "+" else ""}$d°", if (d > 0) Palette.Ember else Palette.Cool, dot = false)
            }
        }
        if (vm.repo.overrideActive(st)) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Beyond the rig's offset range, so the preset is changed temporarily and restored automatically when this session ends.",
                style = MaterialTheme.typography.bodySmall, color = Palette.TextLo,
            )
        }
    }

    if (editing) {
        TempEntryDialog(
            unit = unit,
            initial = targetF?.let { if (unit == TempUnit.F) it else fToC(it) },
            onDismiss = { editing = false },
            onSet = { v -> editing = false; vm.repo.setLiveTarget(if (unit == TempUnit.F) v else cToF(v)) },
        )
    }
}

/** ±5 in the display unit, returned in °F. */
private fun step(currentF: Int, dir: Int, unit: TempUnit): Int =
    if (unit == TempUnit.F) currentF + 5 * dir else cToF(fToC(currentF) + 5 * dir)

@Composable
fun rigFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.Ember,
    unfocusedBorderColor = Palette.HairlineStrong,
    focusedLabelColor = Palette.Ember,
    cursorColor = Palette.Ember,
    focusedContainerColor = Palette.Bg,
    unfocusedContainerColor = Palette.Bg,
)

@Composable
fun TempEntryDialog(unit: TempUnit, initial: Int?, onDismiss: () -> Unit, onSet: (Int) -> Unit, title: String = "Set temperature") {
    val min = if (unit == TempUnit.F) Limits.TEMP_MIN_F else Limits.TEMP_MIN_C
    val max = if (unit == TempUnit.F) Limits.TEMP_MAX_F else Limits.TEMP_MAX_C
    var text by remember { mutableStateOf(initial?.toString() ?: "") }
    val v = text.toIntOrNull()
    val valid = v != null && v in min..max
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface2,
        shape = RoundedCornerShape(28.dp),
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.filter(Char::isDigit).take(3) },
                label = { Text("$min–$max ${unitLabel(unit)}") },
                isError = text.isNotEmpty() && !valid,
                singleLine = true,
                textStyle = Numeric.merge(MaterialTheme.typography.headlineMedium),
                shape = RoundedCornerShape(16.dp),
                colors = rigFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { RigButton("Set", { v?.let(onSet) }, kind = ButtonKind.Primary, enabled = valid) },
        dismissButton = { RigButton("Cancel", onDismiss, kind = ButtonKind.Ghost) },
    )
}

/** Pinned library presets: one tap switches to it and starts heating (or retargets a running cycle). */
@Composable
private fun FavoritesRow(vm: MainViewModel, st: RigState) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    if (favorites.isEmpty()) return
    val unit = st.unit
    val active = st.sessionActive
    val tap = rememberTap()
    Column {
        Row(Modifier.padding(start = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("Quick start", Modifier.weight(1f))
            Text(if (active) "Tap to switch this session" else "Tap to heat", style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            favorites.forEach { p ->
                val enabled = st.connected && st.status != null
                Column(
                    Modifier
                        .weight(1f)
                        .pressable(enabled = enabled, shape = RoundedCornerShape(20.dp)) { tap.confirm(); vm.quickStart(p) }
                        .glass(RoundedCornerShape(20.dp))
                        .padding(vertical = 14.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(RigIcons.FlameSolid, null, tint = Palette.Ember.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        tempValue(p.tempF, unit) + "°", style = Numeric.merge(MaterialTheme.typography.titleLarge), fontWeight = FontWeight.ExtraBold,
                        color = if (enabled) Palette.TextHi else Palette.TextLo,
                    )
                    Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, color = Palette.TextMid)
                }
            }
        }
    }
}
