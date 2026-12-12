package app.rigremote.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.protocol.LightCategory
import app.rigremote.protocol.LightMode
import app.rigremote.protocol.LightModes

private fun LightMode?.previewColors(): List<Color> = this?.colors?.map { Color(it) } ?: listOf(Color(0xFF333340))

@Composable
fun LightsScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = st.status
    val current = s?.lightMode
    val tap = rememberTap()
    val pick: (Int) -> Unit = { id -> if (id != current) { tap.tick(); vm.repo.setLight(id) } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).tabContentPadding(),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // ---- now showing + brightness
        val now = LightModes.byId(current ?: -1)
        var bright by remember { mutableFloatStateOf((s?.brightness ?: 80).toFloat()) }
        LaunchedEffect(s?.brightness) { s?.brightness?.let { bright = it.toFloat() } }
        val nowColors = now.previewColors()
        Panel(
            highlight = Brush.verticalGradient(listOf(nowColors.first().copy(alpha = 0.5f), Palette.Hairline)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LightOrb(nowColors, Modifier.size(92.dp), dim = 0.35f + 0.65f * bright / 100f)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Eyebrow("Now showing")
                    Spacer(Modifier.height(4.dp))
                    Text(current?.let { LightModes.name(it) } ?: "—", style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(now?.category?.label() ?: "", style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(RigIcons.Light, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Brightness", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text("${bright.toInt()}%", style = Numeric.merge(MaterialTheme.typography.titleSmall), color = Palette.TextMid)
            }
            Slider(
                value = bright,
                onValueChange = {
                    if (it.toInt() / 10 != bright.toInt() / 10) tap.fineTick()
                    bright = it; vm.repo.setBrightness(it.toInt())
                },
                valueRange = 0f..100f, enabled = s != null, colors = rigSliderColors(),
            )
        }

        // ---- solid colors
        Column {
            GroupTitle("Colors", "Solid colors the rig supports")
            val solids = LightModes.all.filter { it.category == LightCategory.SOLID || it.category == LightCategory.OFF }
            solids.chunked(5).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    row.forEach { m ->
                        val sel = m.id == current
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).pressable(enabled = s != null, shape = RoundedCornerShape(18.dp)) { pick(m.id) }
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (sel) Box(Modifier.size(58.dp).border(2.dp, Palette.TextHi, CircleShape))
                                LightOrb(m.previewColors(), Modifier.size(54.dp), glow = sel)
                            }
                            Text(m.name, style = MaterialTheme.typography.labelMedium, color = if (sel) Palette.TextHi else Palette.TextMid, textAlign = TextAlign.Center, maxLines = 1)
                        }
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        ModeGrid("Themes", "Animated scenes", LightModes.all.filter { it.category == LightCategory.THEME }, current, s != null, pick)
        ModeGrid("Christmas", "Seasonal", LightModes.all.filter { it.category == LightCategory.CHRISTMAS }, current, s != null, pick)
        ModeGrid("Halloween", "Seasonal", LightModes.all.filter { it.category == LightCategory.HALLOWEEN }, current, s != null, pick)
        if (settings.debugUnlocked) {
            ModeGrid(
                "Unnamed IDs", "Experimental: IDs 20–23 have no name in the official app",
                LightModes.all.filter { it.category == LightCategory.UNKNOWN }, current, s != null, pick,
            )
        }
        Row(Modifier.padding(horizontal = 4.dp)) {
            Icon(RigIcons.Info, null, tint = Palette.TextLo, modifier = Modifier.size(16.dp).padding(top = 1.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "Holiday modes might need recent rig firmware. If one doesn't change the light, check Settings → Firmware.",
                style = MaterialTheme.typography.bodySmall, color = Palette.TextLo,
            )
        }
    }
}

private fun LightCategory.label() = when (this) {
    LightCategory.OFF -> "Lights off"
    LightCategory.SOLID -> "Solid color"
    LightCategory.THEME -> "Animated theme"
    LightCategory.CHRISTMAS -> "Christmas"
    LightCategory.HALLOWEEN -> "Halloween"
    LightCategory.UNKNOWN -> "Experimental"
}

@Composable
private fun GroupTitle(title: String, subtitle: String) {
    Row(Modifier.padding(start = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.width(10.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextLo, modifier = Modifier.padding(bottom = 3.dp))
    }
}

@Composable
private fun ModeGrid(title: String, subtitle: String, modes: List<LightMode>, current: Int?, enabled: Boolean, onPick: (Int) -> Unit) {
    Column {
        GroupTitle(title, subtitle)
        modes.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { m -> ModeTile(m, m.id == current, enabled, Modifier.weight(1f)) { onPick(m.id) } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ModeTile(m: LightMode, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = m.previewColors()
    val shape = RoundedCornerShape(20.dp)
    val border by animateColorAsState(if (selected) Palette.TextHi else Palette.Hairline, label = "modeBorder")
    Column(
        modifier
            .pressable(enabled = enabled, shape = shape, onClick = onClick)
            .background(Brush.verticalGradient(listOf(Palette.Surface2, Palette.Surface1)), shape)
            .border(if (selected) 1.5.dp else 1.dp, border, shape),
    ) {
        // Gradient strip previewing the scene's colors.
        Box(
            Modifier.fillMaxWidth().height(54.dp)
                .background(Brush.horizontalGradient(if (colors.size == 1) listOf(colors[0], colors[0].copy(alpha = 0.6f)) else colors))
                .background(Brush.verticalGradient(listOf(Color.Transparent, Palette.Surface2.copy(alpha = 0.55f)))),
        ) {
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(22.dp).clip(CircleShape).background(Palette.TextHi),
                    contentAlignment = Alignment.Center,
                ) { Icon(RigIcons.Check, null, tint = Palette.Bg, modifier = Modifier.size(14.dp)) }
            }
        }
        Text(
            m.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
        )
    }
}
