package app.rigremote.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.data.DayCount
import app.rigremote.data.TempCount
import app.rigremote.data.Usage
import app.rigremote.data.UsageStats
import app.rigremote.protocol.TempUnit
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private enum class InsightPane { STATS, HISTORY, COMMUNITY }

/** Stats, the heat-cycle log and the community, under one tab. */
@Composable
fun InsightsScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var pane by rememberSaveable { mutableStateOf(InsightPane.STATS) }
    val panes = buildList {
        add(InsightPane.STATS to "Stats")
        add(InsightPane.HISTORY to "History")
        if (settings.communityVisible) add(InsightPane.COMMUNITY to "Community")
    }
    if (pane == InsightPane.COMMUNITY && !settings.communityVisible) pane = InsightPane.STATS
    Column(Modifier.fillMaxSize()) {
        Segmented(panes, pane, { pane = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (pane) {
                InsightPane.STATS -> StatsPane(vm)
                InsightPane.HISTORY -> HistoryScreen(vm)
                InsightPane.COMMUNITY -> CommunityScreen(vm)
            }
        }
    }
}

@Composable
private fun StatsPane(vm: MainViewModel) {
    val cycles by vm.cycles.collectAsStateWithLifecycle()
    val st by vm.state.collectAsStateWithLifecycle()
    val usage = remember(cycles) { UsageStats.compute(cycles) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp).tabContentPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("This week", "${usage.thisWeek}", weekDelta(usage), Modifier.weight(1f))
            StatTile("Streak", "${usage.streak}", if (usage.bestStreak > 0) "day${if (usage.streak == 1) "" else "s"} · best ${usage.bestStreak}" else "days in a row", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                "Battery per dab", usage.avgDrainPct?.let { "%.1f%%".format(it) } ?: "—",
                if (usage.avgDrainPct != null) "average, not charging" else "learning",
                Modifier.weight(1f),
            )
            StatTile(
                "Lifetime", st.analytics?.totalHeatingCycles?.let { "%,d".format(it) } ?: "%,d".format(usage.total),
                if (st.analytics != null) "dabs on the rig" else "dabs logged here",
                Modifier.weight(1f),
            )
        }
        Panel {
            Eyebrow("Dabs per day")
            Spacer(Modifier.height(4.dp))
            Text("Last 14 days", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
            if (usage.total == 0) EmptyNote() else DailyBars(usage.days)
        }
        Panel {
            Eyebrow("Favourite temperatures")
            Spacer(Modifier.height(14.dp))
            if (usage.favoriteTemps.isEmpty()) EmptyNote() else TempBars(usage.favoriteTemps, st.unit)
        }
        usage.since?.let {
            Text(
                "From this phone's log since ${it.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}. Cycles count once they've run at least 15 seconds.",
                style = MaterialTheme.typography.bodySmall, color = Palette.TextLo, modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

private fun weekDelta(u: Usage): String = when {
    u.lastWeek == 0 && u.thisWeek == 0 -> "dabs"
    u.lastWeek == 0 -> "dabs · none last week"
    else -> {
        val d = u.thisWeek - u.lastWeek
        "dabs · ${if (d >= 0) "+" else "−"}${kotlin.math.abs(d)} vs last week"
    }
}

@Composable
private fun EmptyNote() = Text(
    "Nothing yet. Your heat cycles show up here as you use the rig.",
    style = MaterialTheme.typography.bodySmall, color = Palette.TextMid,
)

@Composable
private fun StatTile(label: String, value: String, caption: String, modifier: Modifier) {
    Panel(modifier) {
        Eyebrow(label)
        Spacer(Modifier.height(10.dp))
        Text(value, style = Numeric.merge(MaterialTheme.typography.headlineLarge), maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(caption, style = MaterialTheme.typography.bodySmall, color = Palette.TextMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * One bar per day, rounded at the top and anchored to the baseline, with 2 dp gaps. Tapping a
 * bar shows its date and count above the chart; the busiest day is labelled by default.
 */
@Composable
private fun DailyBars(days: List<DayCount>) {
    // At least 4 on the scale, so a single dab doesn't fill the whole chart.
    val max = days.maxOf { it.dabs }.coerceAtLeast(4)
    var picked by remember(days) { mutableStateOf(days.indices.maxByOrNull { days[it].dabs * 100 + it } ?: days.lastIndex) }
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(700)) }
    val tap = rememberTap()
    val fmt = remember { DateTimeFormatter.ofPattern("EEE d MMM") }

    val sel = days.getOrNull(picked)
    Text(
        sel?.let { "${it.day.format(fmt)} · ${it.dabs} dab${if (it.dabs == 1) "" else "s"}" } ?: " ",
        style = MaterialTheme.typography.labelLarge, color = Palette.TextHi,
    )
    Spacer(Modifier.height(10.dp))
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(132.dp)
            .semantics { contentDescription = "Dabs per day: " + days.joinToString { "${it.day.dayOfMonth}: ${it.dabs}" } }
            .pointerInput(days) {
                detectTapGestures { o ->
                    val i = (o.x / (size.width / days.size)).toInt().coerceIn(0, days.lastIndex)
                    if (i != picked) { picked = i; tap.tick() }
                }
            },
    ) {
        val gap = 2.dp.toPx()
        val slot = size.width / days.size
        val barW = slot - gap
        val radius = 4.dp.toPx()
        days.forEachIndexed { i, d ->
            val h = (d.dabs.toFloat() / max) * size.height * grow.value
            val x = i * slot + gap / 2
            if (d.dabs == 0) {
                // A faint stub keeps empty days visible as days.
                drawRoundRect(Palette.Surface3, Offset(x, size.height - 3.dp.toPx()), Size(barW, 3.dp.toPx()), CornerRadius(radius))
            } else {
                val path = Path().apply {
                    addRoundRect(
                        RoundRect(
                            x, size.height - h, x + barW, size.height,
                            topLeftCornerRadius = CornerRadius(radius), topRightCornerRadius = CornerRadius(radius),
                        ),
                    )
                }
                drawPath(path, if (i == picked) Palette.EmberLight else Palette.Ember.copy(alpha = 0.78f))
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    // Day initials under each bar; today is marked.
    Row(Modifier.fillMaxWidth()) {
        days.forEachIndexed { i, d ->
            Text(
                if (i == days.lastIndex) "•" else d.day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                style = MaterialTheme.typography.labelSmall,
                color = if (i == picked) Palette.TextHi else Palette.TextLo,
                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun TempBars(temps: List<TempCount>, unit: TempUnit) {
    val max = temps.maxOf { it.dabs }.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        temps.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fmtTemp(t.tempF, unit), style = Numeric.merge(MaterialTheme.typography.labelLarge), modifier = Modifier.width(64.dp))
                Box(Modifier.weight(1f).height(10.dp)) {
                    Box(
                        Modifier.fillMaxWidth(t.dabs.toFloat() / max).height(10.dp)
                            .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                            .background(Palette.Ember.copy(alpha = 0.85f)),
                    )
                }
                Text("${t.dabs}", style = Numeric.merge(MaterialTheme.typography.labelLarge), color = Palette.TextMid, modifier = Modifier.width(36.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
}
