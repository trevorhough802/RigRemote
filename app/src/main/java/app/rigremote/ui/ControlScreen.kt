package app.rigremote.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.data.Estimate
import app.rigremote.device.RigState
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
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = st.status
    val unit = st.unit

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (s == null) {
            Section {
                Text(
                    if (st.connected) "Waiting for the rig to report status…" else "Not connected. Your rig will reconnect automatically when it's nearby and on.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (st.connected && settings.writeLock && !st.isMock) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Write lock is on (Debug). Commands, including the clock sync, are not being sent.",
                        fontSize = 13.sp, color = Warn,
                    )
                }
            }
        }

        // ---- big temperature + start/stop
        Section {
            val active = s?.sessionActive == true
            Text(
                when {
                    s == null -> "—"
                    active -> "Heating"
                    else -> "Ready"
                },
                color = if (active) Heat else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold,
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    s?.liveTemp?.toString() ?: "—", fontSize = 64.sp, fontWeight = FontWeight.Bold,
                    color = if (active) Heat else MaterialTheme.colorScheme.onSurface,
                )
                Text(unitLabel(unit), fontSize = 22.sp, modifier = Modifier.padding(bottom = 12.dp, start = 4.dp))
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 10.dp)) {
                    val target = vm.repo.liveTargetF(st)
                    Text("Target ${fmtTemp(target, unit)}", fontSize = 14.sp)
                    if (active && (s?.sessionSecondsRemaining ?: 0) > 0) {
                        Text("${s?.sessionSecondsRemaining}s left", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (active) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.repo.stopSession() },
                        modifier = Modifier.weight(1f).height(56.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(16.dp),
                    ) { Text("Stop", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                    FilledTonalButton(
                        onClick = { vm.repo.extendSession() }, modifier = Modifier.height(56.dp), shape = RoundedCornerShape(16.dp),
                    ) { Text("Extend") }
                }
            } else {
                Button(
                    onClick = { vm.repo.startSession() },
                    enabled = st.connected && s != null,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Heat),
                    shape = RoundedCornerShape(16.dp),
                ) { Text("Start heat cycle", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            }
        }

        LiveTempCard(vm, st)

        // ---- preset picker
        Section("Preset") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (slot in 1..Limits.PRESET_SLOTS) {
                    val selected = s?.preset == slot
                    FilterChip(
                        selected = selected,
                        onClick = { vm.repo.selectPreset(slot) },
                        enabled = s != null,
                        modifier = Modifier.weight(1f),
                        label = {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(names[slot] ?: "$slot", maxLines = 1, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    vm.repo.savedSlotTempF(slot, st)?.let { if (unit == TempUnit.F) "$it°" else "${fToC(it)}°" } ?: "—",
                                    fontSize = 11.sp,
                                )
                            }
                        },
                    )
                }
            }
        }

        // ---- stats
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Battery", s?.battery?.let { "$it%" + if (s.charging) " ⚡" else "" } ?: "—", Modifier.weight(1f))
            Stat("Total dabs", st.analytics?.totalHeatingCycles?.toString() ?: "—", Modifier.weight(1f))
        }
        Section("Cycles left on this charge") {
            when (val e = estimate) {
                is Estimate.Ready -> {
                    Text("~${e.cyclesLeft} cycles", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "at this preset · avg %.1f%% per cycle from %d cycles".format(e.avgDrainPct, e.samples),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is Estimate.Learning -> {
                    Text(
                        if (e.fallbackCyclesLeft != null) "~${e.fallbackCyclesLeft} cycles (rough)" else "Learning",
                        fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Learning: ${e.moreNeeded} more cycle${if (e.moreNeeded == 1) "" else "s"} at this temperature needed" +
                            (e.basis?.let { ". Estimate based on $it." } ?: "."),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Estimate.Unavailable -> Text(
                    if (s?.charging == true) "Charging: estimate paused" else "—",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Section(modifier = modifier) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold)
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

    Section("Live temperature (this session only)") {
        if (!active) {
            Text(
                "Start a heat cycle to adjust the temperature live. Changes here never alter your saved preset.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Section
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("−5") { targetF?.let { vm.repo.setLiveTarget(step(it, -1, unit)) } }
            Text(
                fmtTemp(targetF, unit),
                fontSize = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clickable { editing = true },
            )
            StepButton("+5") { targetF?.let { vm.repo.setLiveTarget(step(it, +1, unit)) } }
        }
        Spacer(Modifier.height(4.dp))
        val diff = if (targetF != null && savedF != null) targetF - savedF else 0
        Text(
            buildString {
                append("Tap the number to type an exact value. Preset is ${fmtTemp(savedF, unit)}")
                if (diff != 0) {
                    val d = if (unit == TempUnit.F) diff else (diff * 5.0 / 9.0).roundToInt()
                    append(" (${if (d > 0) "+" else ""}$d°)")
                }
                append(".")
                if (vm.repo.overrideActive(st)) append(" Beyond the rig's offset range, so the preset is changed temporarily and restored automatically when this session ends.")
            },
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
private fun StepButton(label: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.size(width = 76.dp, height = 56.dp), shape = RoundedCornerShape(16.dp)) {
        Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun TempEntryDialog(unit: TempUnit, initial: Int?, onDismiss: () -> Unit, onSet: (Int) -> Unit, title: String = "Set temperature") {
    val min = if (unit == TempUnit.F) Limits.TEMP_MIN_F else Limits.TEMP_MIN_C
    val max = if (unit == TempUnit.F) Limits.TEMP_MAX_F else Limits.TEMP_MAX_C
    var text by remember { mutableStateOf(initial?.toString() ?: "") }
    val v = text.toIntOrNull()
    val valid = v != null && v in min..max
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.filter(Char::isDigit).take(3) },
                label = { Text("$min–$max ${unitLabel(unit)}") },
                isError = text.isNotEmpty() && !valid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { Button(onClick = { v?.let(onSet) }, enabled = valid) { Text("Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
