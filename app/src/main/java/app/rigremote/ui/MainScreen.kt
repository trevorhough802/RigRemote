package app.rigremote.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.rigremote.ble.BlePermissions
import app.rigremote.device.Conn

private enum class Tab(val label: String, val icon: ImageVector) {
    CONTROL("Control", Icons.Filled.Home),
    LIGHTS("Lights", Icons.Filled.Star),
    PRESETS("Presets", Icons.AutoMirrored.Filled.List),
    HISTORY("History", Icons.Filled.DateRange),
    SETTINGS("Settings", Icons.Filled.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val loaded by vm.settingsLoaded.collectAsStateWithLifecycle()
    if (!loaded) return
    var tab by rememberSaveable { mutableStateOf(Tab.CONTROL) }
    var showDebug by rememberSaveable { mutableStateOf(false) }
    var showConnect by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    // ---- permissions & Bluetooth power (skipped in mock mode)
    var permTick by remember { mutableIntStateOf(0) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permTick++
        vm.repo.autoConnectIfRemembered()
    }
    val btLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        permTick++
        vm.repo.autoConnectIfRemembered()
    }
    val permsOk = remember(permTick, settings.mockMode) { settings.mockMode || BlePermissions.granted(context) }
    val btOn = remember(permTick, settings.mockMode, permsOk) { settings.mockMode || (permsOk && BlePermissions.bluetoothOn(context)) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) { if (!permsOk) permLauncher.launch(BlePermissions.required) }

    BackHandler(showDebug || showConnect) { showDebug = false; showConnect = false }

    val needsConnect = st.conn == Conn.IDLE && settings.lastAddress == null

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text(
                            if (showDebug) "Debug" else st.name ?: settings.lastName ?: "Rig Remote",
                            maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold,
                        )
                        ConnectionLine(st.conn, st.isMock, st.status?.battery, st.status?.charging == true)
                    }
                },
                actions = {
                    if (!showDebug && (st.conn == Conn.IDLE)) {
                        TextButton(onClick = {
                            val a = settings.lastAddress
                            if (a != null) vm.repo.connect(a, settings.lastName) else showConnect = true
                        }) { Text(if (settings.lastAddress != null) "Reconnect" else "Connect") }
                    }
                    if (showDebug) TextButton(onClick = { showDebug = false }) { Text("Close") }
                },
            )
        },
        bottomBar = {
            if (!showDebug && !showConnect && !needsConnect) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t, onClick = { tab = t },
                            icon = { Icon(t.icon, contentDescription = t.label) },
                            label = { Text(t.label, fontSize = 11.sp) },
                        )
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                !permsOk -> PermissionGate(
                    onGrant = { permLauncher.launch(BlePermissions.required) },
                    onMock = { vm.setMockMode(true) },
                )
                !btOn -> BluetoothOffGate(
                    onEnable = { runCatching { btLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } },
                    onMock = { vm.setMockMode(true) },
                )
                showDebug -> DebugScreen(vm)
                showConnect || needsConnect -> ConnectScreen(vm, onDone = { showConnect = false }, onMock = { vm.setMockMode(true) })
                else -> Column(Modifier.fillMaxSize()) {
                    FirmwareBanner(vm, onOpen = { tab = Tab.SETTINGS })
                    when (tab) {
                        Tab.CONTROL -> ControlScreen(vm)
                        Tab.LIGHTS -> LightsScreen(vm)
                        Tab.PRESETS -> PresetsScreen(vm)
                        Tab.HISTORY -> HistoryScreen(vm)
                        Tab.SETTINGS -> SettingsScreen(vm, onOpenDebug = { showDebug = true }, onScan = { showConnect = true })
                    }
                }
            }
        }
    }

    // Per-write confirmation (Debug → "Confirm each write")
    st.confirm?.let { req ->
        AlertDialog(
            onDismissRequest = { vm.repo.answerConfirm(false) },
            title = { Text("Send to rig?") },
            text = {
                Column {
                    Text(req.label, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.size(8.dp))
                    Text(req.hex, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                }
            },
            confirmButton = { Button(onClick = { vm.repo.answerConfirm(true) }) { Text("Send") } },
            dismissButton = { TextButton(onClick = { vm.repo.answerConfirm(false) }) { Text("Don't send") } },
        )
    }
}

@Composable
private fun ConnectionLine(conn: Conn, mock: Boolean, battery: Int?, charging: Boolean) {
    val (text, color) = when (conn) {
        Conn.CONNECTED -> "Connected" to Ok
        Conn.CONNECTING -> "Connecting…" to Warn
        Conn.RECONNECTING -> "Reconnecting…" to Warn
        Conn.IDLE -> "Not connected" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (conn == Conn.CONNECTING || conn == Conn.RECONNECTING) {
            CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = color)
            Spacer(Modifier.width(6.dp))
        }
        Text(text + (if (mock) " · MOCK" else ""), fontSize = 12.sp, color = color)
        if (conn == Conn.CONNECTED && battery != null) {
            Text("  ·  $battery%${if (charging) " ⚡" else ""}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PermissionGate(onGrant: () -> Unit, onMock: () -> Unit) = CenterMessage(
    title = "Bluetooth permission needed",
    body = "Rig Remote talks to your Switch 2 over Bluetooth Low Energy. Android asks for permission to find and connect to nearby devices." +
        if (android.os.Build.VERSION.SDK_INT < 31) " On this Android version that is the Location permission. Location is never used for anything else." else "",
    primary = "Grant permission" to onGrant,
    secondary = "Try the mock device" to onMock,
)

@Composable
private fun BluetoothOffGate(onEnable: () -> Unit, onMock: () -> Unit) = CenterMessage(
    title = "Bluetooth is off",
    body = "Turn Bluetooth on to connect to your rig.",
    primary = "Turn on Bluetooth" to onEnable,
    secondary = "Try the mock device" to onMock,
)

@Composable
fun CenterMessage(title: String, body: String, primary: Pair<String, () -> Unit>, secondary: Pair<String, () -> Unit>? = null) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.size(12.dp))
        Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(24.dp))
        Button(onClick = primary.second, modifier = Modifier.fillMaxWidth()) { Text(primary.first) }
        if (secondary != null) {
            Spacer(Modifier.size(8.dp))
            OutlinedButton(onClick = secondary.second, modifier = Modifier.fillMaxWidth()) { Text(secondary.first) }
        }
    }
}

@Composable
private fun FirmwareBanner(vm: MainViewModel, onOpen: () -> Unit) {
    val v by vm.firmwareAvailable.collectAsStateWithLifecycle()
    val version = v ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Firmware $version is available (optional)", fontSize = 13.sp, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.secondary)
        TextButton(onClick = onOpen) { Text("Details") }
        TextButton(onClick = { vm.dismissFirmware(version) }) { Text("Hide") }
    }
}
