package app.rigremote.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.device.LogEntry
import app.rigremote.device.LogKind
import app.rigremote.protocol.Op
import app.rigremote.protocol.parseHex
import app.rigremote.protocol.toHex
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebugScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val log by vm.log.collectAsStateWithLifecycle()
    var raw by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }

    LaunchedEffect(log.size) { if (log.isNotEmpty()) listState.animateScrollToItem(log.size - 1) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row {
            Text(
                "${st.conn}${if (st.isMock) " · MOCK" else ""} · FW ${st.info?.softwareRev ?: "?"}",
                fontSize = 12.sp, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide controls" else "Controls") }
        }
        if (expanded) {
            Section {
                ToggleRow("Write lock (block all writes to real rig)", settings.writeLock) { vm.setWriteLock(it) }
                ToggleRow("Confirm each write", settings.confirmEachWrite) { vm.setConfirmEachWrite(it) }
                ToggleRow("Send clock sync on connect", settings.clockSyncOnConnect) { vm.setClockSync(it) }
                ToggleRow("Allow factory/provisioning opcodes (B8/D3/D4)", settings.allowDangerous) { vm.setAllowDangerous(it) }
                ToggleRow(
                    "Allow holds up to 120 s (experimental)", settings.allowLongHold,
                    subtitle = "The official app stops at 90 s. Untested whether the rig accepts more.",
                ) { vm.setAllowLongHold(it) }
                var limit by remember { mutableFloatStateOf(settings.shiftLimit.toFloat()) }
                Text("Live-temp offset limit ±${limit.toInt()}° (official app: 50)", fontSize = 13.sp)
                Slider(limit, { limit = it }, valueRange = 5f..127f, onValueChangeFinished = { vm.setShiftLimit(limit.toInt()) })
                Row {
                    Text("Offset unit", Modifier.weight(1f), fontSize = 13.sp)
                    FilterChip(selected = settings.shiftInFahrenheit, onClick = { vm.setShiftInF(true) }, label = { Text("Always °F") })
                    FilterChip(selected = !settings.shiftInFahrenheit, onClick = { vm.setShiftInF(false) }, label = { Text("Rig's unit") }, modifier = Modifier.padding(start = 6.dp))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { vm.readBatteryService() }) { Text("Read 0x180F") }
                    OutlinedButton(onClick = { vm.repo.requestAnalytics() }) { Text("Request analytics") }
                    OutlinedButton(onClick = { vm.repo.syncClock() }) { Text("Clock sync") }
                    if (st.isMock) {
                        OutlinedButton(onClick = { vm.repo.simulateLinkLoss() }) { Text("Drop link") }
                        OutlinedButton(onClick = { vm.repo.mock.charging = !vm.repo.mock.charging }) { Text("Toggle charging") }
                    }
                }
            }
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
            OutlinedTextField(
                raw, { raw = it.uppercase() }, singleLine = true, modifier = Modifier.weight(1f),
                label = { Text("Raw hex, e.g. B2 04 FF B2") },
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
            )
            Button(
                onClick = { parseHex(raw)?.let { vm.repo.sendRaw(it) } },
                enabled = parseHex(raw) != null && st.connected,
                modifier = Modifier.padding(start = 8.dp),
            ) { Text("Send") }
        }
        parseHex(raw)?.let { b ->
            val op = b[0].toInt() and 0xFF
            val warn = when {
                op in Op.DANGEROUS -> "⚠ Factory/provisioning opcode. Blocked unless allowed above."
                b.size >= 2 && (b[1].toInt() and 0xFF) != b.size -> "Note: length byte is ${b[1].toInt() and 0xFF} but you typed ${b.size} bytes."
                b.size > 1 && b.first() != b.last() -> "Note: first and last byte differ (normal frames repeat the opcode)."
                else -> null
            }
            warn?.let { Text(it, fontSize = 12.sp, color = Warn) }
        }
        Row {
            Text("${log.size} entries", fontSize = 12.sp, modifier = Modifier.weight(1f).padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = {
                val text = log.joinToString("\n") { "${timeFmt.format(Date(it.time))} ${it.kind} ${it.text} ${it.hex}" }
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("BLE log", text))
            }) { Text("Copy") }
            TextButton(onClick = {
                val text = log.joinToString("\n") { "${timeFmt.format(Date(it.time))} ${it.kind} ${it.text} ${it.hex}" }
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share log"))
            }) { Text("Share") }
            TextButton(onClick = { vm.repo.clearLog() }) { Text("Clear") }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f).background(Color(0xFF080A0D)).padding(6.dp),
        ) {
            items(log) { e -> LogLine(e, timeFmt) }
        }
    }
}

@Composable
private fun LogLine(e: LogEntry, fmt: SimpleDateFormat) {
    val color = when (e.kind) {
        LogKind.TX -> Color(0xFFFFB27A)
        LogKind.RX -> Color(0xFF8FD3FF)
        LogKind.BLOCKED -> Warn
        LogKind.ERROR -> Color(0xFFFF6B6B)
        LogKind.INFO -> Color(0xFFB0B8C4)
    }
    Column(Modifier.padding(vertical = 2.dp)) {
        Text("${fmt.format(Date(e.time))} ${e.kind}  ${e.text}", fontSize = 11.sp, color = color, fontWeight = FontWeight.Medium)
        if (e.hex.isNotEmpty()) Text(e.hex, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = color.copy(alpha = 0.85f))
    }
}
