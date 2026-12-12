package app.rigremote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.data.BatteryEstimator
import app.rigremote.data.HeatCycle
import app.rigremote.protocol.TempUnit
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
        Modifier.fillMaxSize().padding(horizontal = 16.dp).navigationBarsPadding(),
        contentPadding = PaddingValues(top = 8.dp, bottom = TabBarSpace + 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Panel {
                Eyebrow("Battery used per cycle")
                Spacer(Modifier.height(4.dp))
                Text("Average by temperature", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(16.dp))
                if (stats.isEmpty()) {
                    Text(
                        "No usable cycles yet. Cycles count once they finish while connected and not charging.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.TextMid,
                    )
                } else {
                    DrainChart(stats, st.unit)
                }
            }
        }
        item {
            Row(Modifier.padding(top = 10.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Cycle log", style = MaterialTheme.typography.titleLarge)
                    Text("${cycles.size} logged on this phone", style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
                }
                if (cycles.isNotEmpty()) RigButton("Clear", { confirmClear = true }, kind = ButtonKind.Ghost, icon = RigIcons.Trash, height = 40.dp)
            }
        }
        if (cycles.isEmpty()) item {
            Panel { Text("No heat cycles logged yet.", style = MaterialTheme.typography.bodyMedium, color = Palette.TextMid) }
        }
        items(cycles, key = { it.id }) { c -> CycleRow(c, fmt, names[c.presetSlot] ?: "Preset ${c.presetSlot}", st.unit) }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = Palette.Surface2,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Clear history?", style = MaterialTheme.typography.headlineSmall) },
            text = { Text("This deletes the cycle log and resets battery estimates. Your rig is not affected.", color = Palette.TextMid) },
            confirmButton = { RigButton("Clear", { vm.clearHistory(); confirmClear = false }, kind = ButtonKind.Danger) },
            dismissButton = { RigButton("Cancel", { confirmClear = false }, kind = ButtonKind.Ghost) },
        )
    }
}

/** Vertical bars: average battery % per cycle at each temperature. */
@Composable
private fun DrainChart(stats: List<app.rigremote.data.TempStat>, unit: TempUnit) {
    val shown = stats.sortedBy { it.bucketF }.takeLast(7)
    val max = (shown.maxOf { it.avgDrain }).coerceAtLeast(0.1)
    Row(
        Modifier.fillMaxWidth().height(150.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        shown.forEach { s ->
            val learning = s.samples < BatteryEstimator.MIN_SAMPLES
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text("%.1f%%".format(s.avgDrain), style = Numeric.merge(MaterialTheme.typography.labelMedium), color = if (learning) Palette.TextLo else Palette.TextHi)
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().fillMaxHeight((s.avgDrain / max).toFloat().coerceIn(0.06f, 1f) * 0.72f)
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                        .background(
                            if (learning) Brush.verticalGradient(listOf(Palette.Surface3, Palette.Surface3))
                            else Brush.verticalGradient(listOf(Palette.EmberLight, Palette.Ember, Palette.EmberDeep.copy(alpha = 0.8f))),
                        ),
                )
                Spacer(Modifier.height(8.dp))
                Text(tempValue(s.bucketF, unit) + "°", style = Numeric.merge(MaterialTheme.typography.labelMedium), color = Palette.TextMid, textAlign = TextAlign.Center)
                Text("${s.samples}×", style = MaterialTheme.typography.labelSmall, color = Palette.TextLo)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.Surface3))
        Spacer(Modifier.width(6.dp))
        Text("Grey: still learning (fewer than ${BatteryEstimator.MIN_SAMPLES} cycles)", style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
    }
}

@Composable
private fun CycleRow(c: HeatCycle, fmt: DateFormat, presetName: String, unit: TempUnit) {
    val drain = BatteryEstimator.drain(c)
    val (note, color) = when {
        c.endedAt == null -> "In progress" to Palette.Ember
        !c.complete -> "Disconnected · not counted" to Palette.TextLo
        c.charging -> "Charging · not counted" to Palette.TextLo
        c.liveAdjusted -> "Temp changed live · not counted" to Palette.TextLo
        (c.endedAt - c.startedAt) < BatteryEstimator.MIN_CYCLE_MS -> "Stopped early · not counted" to Palette.TextLo
        drain == null -> "Not counted" to Palette.TextLo
        else -> "−$drain% battery" to Palette.Ok
    }
    val dur = c.endedAt?.let { "${(it - c.startedAt) / 1000}s" }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Palette.Surface1).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(tempValue(c.targetTempF, unit) + "°", style = Numeric.merge(MaterialTheme.typography.labelLarge), color = if (color == Palette.TextLo) Palette.TextMid else color)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(presetName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(fmt.format(Date(c.startedAt)) + (dur?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = Palette.TextLo, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                "${c.batteryStart}% → ${c.batteryEnd?.let { "$it%" } ?: "?"}",
                style = Numeric.merge(MaterialTheme.typography.labelLarge), color = Palette.TextHi,
            )
            Text(note, style = MaterialTheme.typography.bodySmall, color = color, textAlign = TextAlign.End)
        }
    }
}
