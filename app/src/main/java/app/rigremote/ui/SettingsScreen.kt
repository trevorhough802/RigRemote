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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.BuildConfig
import app.rigremote.firmware.OtaState
import app.rigremote.protocol.Limits
import app.rigremote.protocol.TempUnit
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(vm: MainViewModel, onOpenDebug: () -> Unit, onScan: () -> Unit) {
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = st.status
    var renaming by remember { mutableStateOf(false) }
    var versionTaps by remember { mutableIntStateOf(0) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Section("Rig") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(st.name ?: settings.lastName ?: "—", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(st.info?.model, st.serial ?: st.info?.serial).joinToString(" · ").ifEmpty { "Not connected" },
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = { renaming = true }, enabled = st.connected) { Text("Rename") }
            }
            Spacer(Modifier.height(12.dp))
            Text("Temperature unit")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = s?.unit == TempUnit.F, onClick = { vm.repo.setUnit(TempUnit.F) }, label = { Text("°F") }, enabled = s != null)
                FilterChip(selected = s?.unit == TempUnit.C, onClick = { vm.repo.setUnit(TempUnit.C) }, label = { Text("°C") }, enabled = s != null)
            }
            ToggleRow("Haptic feedback", s?.haptics == true, enabled = s != null) { vm.repo.setHaptics(it) }
            var autoOff by remember { mutableFloatStateOf((s?.autoOffMinutes ?: 5).toFloat()) }
            LaunchedEffect(s?.autoOffMinutes) { s?.autoOffMinutes?.let { if (it > 0) autoOff = it.toFloat() } }
            Text("Auto shut-off: ${autoOff.toInt()} min")
            Slider(
                autoOff, { autoOff = it }, onValueChangeFinished = { vm.repo.setAutoOff(autoOff.toInt()) },
                valueRange = Limits.AUTO_OFF_MIN.toFloat()..Limits.AUTO_OFF_MAX.toFloat(), enabled = s != null,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.repo.setCleaning(!st.cleaningActive) }, enabled = st.connected && s?.sessionActive != true) {
                    Text(if (st.cleaningActive) "Stop cleaning assist" else "Cleaning assist")
                }
            }
        }

        Section("Connection") {
            ToggleRow("Auto-reconnect to this rig", settings.autoReconnect) { vm.setAutoReconnect(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.repo.disconnect(forget = true); onScan() }) { Text("Connect a different rig") }
                if (st.connected) TextButton(onClick = { vm.repo.disconnect() }) { Text("Disconnect") }
            }
            ToggleRow("Mock device (no hardware)", settings.mockMode) { vm.setMockMode(it) }
        }

        FirmwareSection(vm)

        Section("About") {
            Text(
                "Rig Remote ${BuildConfig.VERSION_NAME}",
                modifier = Modifier.clickable {
                    versionTaps++
                    if (versionTaps >= 7) { vm.setDebugUnlocked(true); versionTaps = 0 }
                },
            )
            Text(
                "Works offline. The internet is only used for the optional firmware check. No accounts, no analytics.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (settings.debugUnlocked) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = onOpenDebug) { Text("Open debug tools") }
            }
        }
    }

    if (renaming) {
        var name by remember { mutableStateOf(st.name ?: "") }
        val clean = name.filter { it.code in 0x20..0x7E }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename rig") },
            text = {
                Column {
                    OutlinedTextField(
                        name, { name = it.take(Limits.NAME_MAX) }, singleLine = true,
                        label = { Text("Name (${clean.length}/${Limits.NAME_MAX})") },
                        isError = clean != name,
                    )
                    if (clean != name) Text("Only plain letters, numbers and symbols are supported.", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    Text("The new name may only show in Bluetooth scans after the rig restarts.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(enabled = clean.isNotBlank() && clean == name, onClick = { vm.rename(name); renaming = false }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun FirmwareSection(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val available by vm.firmwareAvailable.collectAsStateWithLifecycle()
    val batteryAvail by vm.batteryFirmwareAvailable.collectAsStateWithLifecycle()
    val checking by vm.fwChecking.collectAsStateWithLifecycle()
    val ota by vm.ota.collectAsStateWithLifecycle()
    var result by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val fw = settings.fw

    Section("Firmware (optional)") {
        Text("On rig: ${st.info?.firmwareVersion ?: "—"}   ·   battery board: ${st.info?.batteryFirmware ?: "—"}", fontSize = 14.sp)
        Text(
            "Latest: ${fw.latestVersion ?: "unknown"}" +
                (if (fw.checkedAt > 0) " · checked ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(fw.checkedAt))}" else ""),
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ToggleRow("Check automatically when online", settings.firmwareAutoCheck) { vm.setFirmwareAutoCheck(it) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.checkFirmware { result = it } }, enabled = !checking) { Text(if (checking) "Checking…" else "Check now") }
            result?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }

        val canInstall = available != null || (fw.latestVersion != null && st.info?.firmwareVersion != null &&
            app.rigremote.firmware.FirmwareManager.isNewer(fw.latestVersion, st.info?.firmwareVersion))
        if (canInstall) {
            Spacer(Modifier.height(8.dp))
            Text("Update ${fw.latestVersion} is available. Installing is optional; the app works the same either way.", color = MaterialTheme.colorScheme.secondary, fontSize = 14.sp)
            Button(onClick = { confirm = true }, enabled = ota !is OtaState.Sending && ota !is OtaState.Downloading) { Text("Install update…") }
        }
        if (batteryAvail != null) {
            Text(
                "A battery-board update ($batteryAvail) is also listed. This app doesn't install battery-board updates: the official procedure looks incomplete for large images, so it isn't safe to copy.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        when (val o = ota) {
            OtaState.Idle -> Unit
            is OtaState.Downloading -> Progress("Downloading… ${o.pct}%", o.pct / 100f)
            is OtaState.Sending -> Progress("Sending to rig: ${o.sentBlocks}/${o.totalBlocks}. Keep the phone close; don't close the app.", o.sentBlocks.toFloat() / o.totalBlocks)
            OtaState.Finishing -> Progress("Finishing…", 1f)
            OtaState.Done -> { Text("Done. The rig is restarting and will reconnect.", color = Ok); TextButton(onClick = { vm.firmware.reset() }) { Text("OK") } }
            is OtaState.Failed -> { Text("Update failed: ${o.reason}", color = MaterialTheme.colorScheme.error); TextButton(onClick = { vm.firmware.reset() }) { Text("OK") } }
        }
    }

    if (confirm) {
        val blockers = vm.firmware.blockers()
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Install firmware ${fw.latestVersion}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("This downloads the official firmware, checks its SHA-256 checksum, and sends it to your rig over Bluetooth. It takes a few minutes.")
                    Text("Keep the rig on and the phone close until it finishes. An interrupted update could leave the rig needing recovery.", color = Warn, fontSize = 13.sp)
                    Text("Note: this app works without the update. It's only offered here in case you want new features such as holiday light modes.", fontSize = 13.sp)
                    if (settings.writeLock && !st.isMock) Text("The write lock is on (Debug). Turn it off first.", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    blockers.forEach { Text("• $it", color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                }
            },
            confirmButton = {
                Button(enabled = blockers.isEmpty() && (!settings.writeLock || st.isMock), onClick = { confirm = false; vm.firmware.install() }) { Text("Install") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Not now") } },
        )
    }
}

@Composable
private fun Progress(label: String, f: Float) {
    Spacer(Modifier.height(8.dp))
    Text(label, fontSize = 13.sp)
    LinearProgressIndicator(progress = { f.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
}
