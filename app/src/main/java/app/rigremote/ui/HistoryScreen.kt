package app.rigremote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.data.BatteryEstimator
import app.rigremote.data.HeatCycle
import java.text.DateFormat
import java.util.Date

@Composable
fun HistoryScreen(vm: MainViewModel) {
    val cycles by vm.cycles.collectAsStateWithLifecycle()
    val stats by vm.tempStats.collectAsStateWithLifecycle()
    val st by vm.state.collectAsStateWithLifecycle()
    val names by vm.slotNames.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Section("Average battery per cycle") {
                if (stats.isEmpty()) {
                    Text(
                        "No usable cycles yet. Cycles count once they finish while connected and not charging.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                stats.forEach { s ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text("≈ ${fmtTemp(s.bucketF, st.unit)}", Modifier.weight(1f))
                        Text("%.1f%%".format(s.avgDrain), Modifier.weight(1f))
                        Text(
                            "${s.samples} cycle${if (s.samples == 1) "" else "s"}" + if (s.samples < BatteryEstimator.MIN_SAMPLES) " (learning)" else "",
                            Modifier.weight(1.4f), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Cycle log", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                if (cycles.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("Clear") }
            }
        }
        if (cycles.isEmpty()) item { Text("No heat cycles logged yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(cycles, key = { it.id }) { c -> CycleRow(c, fmt, names[c.presetSlot] ?: "Preset ${c.presetSlot}", st.unit) }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear history?") },
            text = { Text("This deletes the cycle log and resets battery estimates. Your rig is not affected.") },
            confirmButton = { Button(onClick = { vm.clearHistory(); confirmClear = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CycleRow(c: HeatCycle, fmt: DateFormat, presetName: String, unit: app.rigremote.protocol.TempUnit) {
    Column {
        Row {
            Text(fmt.format(Date(c.startedAt)), Modifier.weight(1f), fontSize = 14.sp)
            Text(fmtTemp(c.targetTempF, unit), fontWeight = FontWeight.SemiBold)
        }
        val drain = BatteryEstimator.drain(c)
        val battery = "${c.batteryStart}% → ${c.batteryEnd?.let { "$it%" } ?: "?"}"
        val note = when {
            c.endedAt == null -> "in progress"
            !c.complete -> "incomplete (disconnected), not counted"
            c.charging -> "charging, not counted"
            c.liveAdjusted -> "temp changed live, not counted"
            (c.endedAt - c.startedAt) < BatteryEstimator.MIN_CYCLE_MS -> "stopped early, not counted"
            drain == null -> "not counted"
            else -> "−$drain%"
        }
        val dur = c.endedAt?.let { " · ${(it - c.startedAt) / 1000}s" } ?: ""
        Text("$presetName · $battery · $note$dur", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.surfaceVariant)
    }
}
