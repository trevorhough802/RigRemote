package app.rigremote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.protocol.LightCategory
import app.rigremote.protocol.LightMode
import app.rigremote.protocol.LightModes

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LightsScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = st.status
    val current = s?.lightMode

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val now = LightModes.byId(current ?: -1)
        Section {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Swatch(now, 44.dp, selected = false)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Current", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(current?.let { LightModes.name(it) } ?: "—", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
            var bright by remember { mutableFloatStateOf((s?.brightness ?: 80).toFloat()) }
            LaunchedEffect(s?.brightness) { s?.brightness?.let { bright = it.toFloat() } }
            Text("Brightness ${bright.toInt()}%", fontSize = 14.sp)
            Slider(
                value = bright, onValueChange = { bright = it; vm.repo.setBrightness(it.toInt()) },
                valueRange = 0f..100f, enabled = s != null,
            )
        }

        Section("Colors") {
            Text(
                "The rig supports these solid colors (no custom RGB in its protocol).",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LightModes.all.filter { it.category == LightCategory.SOLID || it.category == LightCategory.OFF }.forEach { m ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
                        Swatch(m, 52.dp, selected = m.id == current) { vm.repo.setLight(m.id) }
                        Text(m.name, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
            }
        }

        ModeGroup("Themes", LightModes.all.filter { it.category == LightCategory.THEME }, current) { vm.repo.setLight(it) }
        ModeGroup("Christmas", LightModes.all.filter { it.category == LightCategory.CHRISTMAS }, current) { vm.repo.setLight(it) }
        ModeGroup("Halloween", LightModes.all.filter { it.category == LightCategory.HALLOWEEN }, current) { vm.repo.setLight(it) }
        if (settings.debugUnlocked) {
            ModeGroup(
                "Unnamed IDs (experimental)", LightModes.all.filter { it.category == LightCategory.UNKNOWN }, current,
                note = "IDs 20–23 have no name in the official app. They may do nothing, or may be newer firmware modes.",
            ) { vm.repo.setLight(it) }
        }
        Text(
            "Holiday modes might need recent rig firmware. If one doesn't change the light, check Settings → Firmware.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModeGroup(title: String, modes: List<LightMode>, current: Int?, note: String? = null, onPick: (Int) -> Unit) {
    Section(title) {
        if (note != null) {
            Text(note, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            modes.forEach { m ->
                val sel = m.id == current
                Row(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { onPick(m.id) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Swatch(m, 20.dp, selected = false)
                    Spacer(Modifier.width(8.dp))
                    Text(m.name, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun Swatch(mode: LightMode?, size: androidx.compose.ui.unit.Dp, selected: Boolean, onClick: (() -> Unit)? = null) {
    val colors = mode?.colors?.map { Color(it) } ?: listOf(Color.DarkGray)
    val brush = if (colors.size == 1) Brush.linearGradient(listOf(colors[0], colors[0])) else Brush.sweepGradient(colors + colors.first())
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(brush)
            .border(if (selected) 3.dp else 1.dp, if (selected) Color.White else Color.White.copy(alpha = 0.15f), CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    )
}
