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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    LaunchedEffect(settings.mockMode) { vm.startScan() }
    DisposableEffect(Unit) { onDispose { vm.stopScan() } }
    LaunchedEffect(st.conn) { if (st.conn == Conn.CONNECTED) onDone() }

    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Find your Switch 2", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            "Turn the rig on and keep it close to your phone. After the first connection it reconnects automatically.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!settings.mockMode && BlePermissions.locationNeededButOff(context)) {
            Text("Location services are off. Android 11 and older need them on to find Bluetooth devices.", color = Warn, fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (scanning) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
                Text("Scanning…")
            } else {
                Button(onClick = { vm.startScan() }) { Text("Scan again") }
            }
        }
        if (st.conn == Conn.CONNECTING) Text("Connecting…", color = Warn)
        st.lastError?.let { Text("Last error: $it", color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        found.forEach { d ->
            Section(modifier = Modifier.clickable { vm.connect(d) }) {
                Text(d.name ?: "Unnamed rig", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Text("${d.address} · signal ${d.rssi} dBm", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(16.dp))
        if (!settings.mockMode) {
            OutlinedButton(onClick = onMock, modifier = Modifier.fillMaxWidth()) { Text("No rig handy? Use the mock device") }
        } else {
            Text("Mock device mode is on. Turn it off in Settings to use your real rig.", fontSize = 13.sp, color = Warn)
        }
    }
}
