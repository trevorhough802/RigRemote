package app.rigremote.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.ble.BlePermissions
import app.rigremote.device.Conn

@Composable
fun ConnectScreen(vm: MainViewModel, onDone: () -> Unit, onMock: () -> Unit) {
    val context = LocalContext.current
    val found by vm.found.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val tap = rememberTap()

    LaunchedEffect(settings.mockMode) { vm.startScan() }
    DisposableEffect(Unit) { onDispose { vm.stopScan() } }
    LaunchedEffect(st.conn) { if (st.conn == Conn.CONNECTED) onDone() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Radar(scanning, Modifier.size(200.dp))
        Text("Find your Switch 2", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(
            "Turn the rig on and keep it close to your phone. After the first connection it reconnects automatically.",
            style = MaterialTheme.typography.bodyMedium, color = Palette.TextMid, textAlign = TextAlign.Center,
        )
        if (!settings.mockMode && BlePermissions.locationNeededButOff(context)) {
            Text("Location services are off. Android 11 and older need them on to find Bluetooth devices.", color = Palette.Warn, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Eyebrow(if (scanning) "Searching nearby" else "Nearby rigs", Modifier.weight(1f).padding(start = 4.dp))
            if (scanning) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Palette.Ember)
            } else {
                RigButton("Scan again", { vm.startScan() }, kind = ButtonKind.Ghost, icon = RigIcons.Refresh, height = 36.dp)
            }
        }
        if (st.conn == Conn.CONNECTING) Pill("Connecting…", Palette.Warn)
        st.lastError?.let { Text("Last error: $it", color = Palette.Danger, style = MaterialTheme.typography.bodySmall) }
        found.forEach { d ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressable(shape = RoundedCornerShape(20.dp)) { tap.confirm(); vm.connect(d) }
                    .background(Brush.verticalGradient(listOf(Palette.Surface2, Palette.Surface1)), RoundedCornerShape(20.dp))
                    .border(1.dp, Palette.HairlineStrong, RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Palette.EmberGradient),
                    contentAlignment = Alignment.Center,
                ) { Icon(RigIcons.FlameSolid, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(22.dp)) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.name ?: "Unnamed rig", style = MaterialTheme.typography.titleMedium)
                    Text(d.address, style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
                }
                SignalBars(d.rssi)
                Spacer(Modifier.width(10.dp))
                Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        if (!settings.mockMode) {
            RigButton("No rig handy? Try the mock device", onMock, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, height = 52.dp)
        } else {
            Text("Mock device mode is on. Turn it off in Settings to use your real rig.", style = MaterialTheme.typography.bodySmall, color = Palette.Cool, textAlign = TextAlign.Center)
        }
    }
}

/** Expanding rings behind a Bluetooth badge while scanning. */
@Composable
private fun Radar(active: Boolean, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "radar")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2
            for (i in 0 until 3) {
                val p = if (active) (phase + i / 3f) % 1f else 0.35f + i * 0.22f
                drawCircle(Palette.Ember.copy(alpha = (1f - p) * (if (active) 0.45f else 0.15f)), maxR * (0.3f + 0.7f * p), style = Stroke(1.5.dp.toPx()))
            }
            drawCircle(Brush.radialGradient(listOf(Palette.Ember.copy(alpha = 0.25f), androidx.compose.ui.graphics.Color.Transparent)), maxR * 0.55f)
        }
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(Palette.EmberGradient),
            contentAlignment = Alignment.Center,
        ) { Icon(RigIcons.Bluetooth, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(32.dp)) }
    }
}

@Composable
private fun SignalBars(rssi: Int) {
    val level = when {
        rssi >= -60 -> 4
        rssi >= -70 -> 3
        rssi >= -80 -> 2
        else -> 1
    }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 1..4) {
            Box(
                Modifier.width(4.dp).height((4 + i * 3).dp).clip(RoundedCornerShape(2.dp))
                    .background(if (i <= level) Palette.Ok else Palette.Surface3),
            )
        }
    }
}
