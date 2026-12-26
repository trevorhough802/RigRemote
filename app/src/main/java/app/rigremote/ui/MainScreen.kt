package app.rigremote.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.rigremote.ble.BlePermissions
import app.rigremote.device.Conn

private enum class Tab(val label: String, val icon: ImageVector) {
    CONTROL("Home", RigIcons.Flame),
    LIGHTS("Lights", RigIcons.Light),
    PRESETS("Presets", RigIcons.Presets),
    INSIGHTS("Insights", RigIcons.Chart),
    SETTINGS("Settings", RigIcons.Settings),
}

@Composable
fun MainScreen(vm: MainViewModel = viewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val loaded by vm.settingsLoaded.collectAsStateWithLifecycle()
    if (!loaded) return
    ProvideTapFeedback(settings.vibrateOnTap) { MainContent(vm) }
}

@Composable
private fun MainContent(vm: MainViewModel) {
    val context = LocalContext.current
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.CONTROL) }
    var showDebug by rememberSaveable { mutableStateOf(false) }
    var showConnect by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    // ---- permissions & Bluetooth power (skipped in mock mode)
    var permTick by remember { mutableIntStateOf(0) }
    // After two refusals Android stops showing the request, so "Grant" would silently do nothing:
    // send the user to the app's settings page instead.
    var permBlocked by rememberSaveable { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permTick++
        val activity = context as? android.app.Activity
        permBlocked = !BlePermissions.granted(context) && activity != null &&
            BlePermissions.required.none { p -> activity.shouldShowRequestPermissionRationale(p) }
    }
    val btLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { permTick++ }
    // Android 13+: ask for notifications the first time a heat cycle starts, for the live notification.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var askedNotif by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(st.sessionActive, settings.sessionNotification) {
        if (st.sessionActive && settings.sessionNotification && !askedNotif && android.os.Build.VERSION.SDK_INT >= 33 &&
            !vm.remoteCanNotify()
        ) {
            askedNotif = true
            notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val permsOk = remember(permTick, settings.mockMode) { settings.mockMode || BlePermissions.granted(context) }
    val btOn = remember(permTick, settings.mockMode, permsOk) { settings.mockMode || (permsOk && BlePermissions.bluetoothOn(context)) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) { if (!permsOk) permLauncher.launch(BlePermissions.required) }

    // Re-check when Bluetooth is switched from the quick settings, or on returning from the
    // system settings, so the gate screens never stay up after the problem is fixed.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { permTick++ }
    androidx.compose.runtime.DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: Intent) { permTick++ }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context, receiver, android.content.IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    // Once both gates clear, connect to the remembered rig, however they were cleared.
    var wasBlocked by remember { mutableStateOf(!(permsOk && btOn)) }
    LaunchedEffect(permsOk, btOn) {
        if (permsOk && btOn && wasBlocked) vm.repo.autoConnectIfRemembered()
        wasBlocked = !(permsOk && btOn)
        if (permsOk) permBlocked = false
    }

    BackHandler(showDebug || showConnect) { showDebug = false; showConnect = false }

    val needsConnect = st.conn == Conn.IDLE && settings.lastAddress == null
    val showTabs = permsOk && btOn && !showDebug && !showConnect && !needsConnect

    val heat by androidx.compose.animation.core.animateFloatAsState(
        if (st.sessionActive) 1f else 0f, tween(900), label = "ambientHeat",
    )
    Box(Modifier.fillMaxSize()) {
        // The room "warms up" while a heat cycle runs.
        AmbientBackground(heat)
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Header(
                title = if (showDebug) "Debug" else st.name ?: settings.lastName ?: "Rig Remote",
                conn = st.conn, mock = st.isMock,
                battery = st.status?.battery, charging = st.status?.charging == true,
                action = when {
                    showDebug -> "Close" to { showDebug = false }
                    st.conn == Conn.IDLE && !needsConnect && !showConnect -> (if (settings.lastAddress != null) "Reconnect" else "Connect") to {
                        val a = settings.lastAddress
                        if (a != null) vm.repo.connect(a, settings.lastName) else showConnect = true
                    }
                    else -> null
                },
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !permsOk -> PermissionGate(
                        blocked = permBlocked,
                        onGrant = {
                            if (permBlocked) runCatching {
                                context.startActivity(
                                    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            } else permLauncher.launch(BlePermissions.required)
                        },
                        onMock = { vm.setMockMode(true) },
                    )
                    !btOn -> BluetoothOffGate(
                        onEnable = { runCatching { btLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } },
                        onMock = { vm.setMockMode(true) },
                    )
                    showDebug -> DebugScreen(vm)
                    showConnect || needsConnect -> ConnectScreen(vm, onDone = { showConnect = false }, onMock = { vm.setMockMode(true) })
                    else -> Column(Modifier.fillMaxSize()) {
                        AppUpdateBanner(vm)
                        FirmwareBanner(vm, onOpen = { tab = Tab.SETTINGS })
                        AnimatedContent(
                            targetState = tab, label = "tab",
                            transitionSpec = {
                                // Slide a touch toward the tab you picked, with a fade.
                                val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                                (fadeIn(tween(220, delayMillis = 40)) + androidx.compose.animation.slideInHorizontally(tween(260)) { it / 14 * dir }) togetherWith
                                    (fadeOut(tween(140)) + androidx.compose.animation.slideOutHorizontally(tween(200)) { -it / 18 * dir })
                            },
                        ) { t ->
                            when (t) {
                                Tab.CONTROL -> ControlScreen(vm)
                                Tab.LIGHTS -> LightsScreen(vm)
                                Tab.PRESETS -> PresetsScreen(vm)
                                Tab.INSIGHTS -> InsightsScreen(vm)
                                Tab.SETTINGS -> SettingsScreen(vm, onOpenDebug = { showDebug = true }, onScan = { showConnect = true })
                            }
                        }
                    }
                }
            }
        }

        if (showTabs) {
            val tabs = Tab.entries.toList()
            TabBar(tabs, tab, onSelect = { tab = it }, modifier = Modifier.align(Alignment.BottomCenter))
        }
        SnackbarHost(
            snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (showTabs) 92.dp else 16.dp),
        ) { data ->
            Snackbar(
                data, shape = RoundedCornerShape(16.dp),
                containerColor = Color(0xF2202028), contentColor = Palette.TextHi,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }

    // Per-write confirmation (Debug → "Confirm each write")
    st.confirm?.let { req ->
        AlertDialog(
            onDismissRequest = { vm.repo.answerConfirm(false) },
            containerColor = Palette.Surface2,
            title = { Text("Send to rig?") },
            text = {
                Column {
                    Text(req.label, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.size(8.dp))
                    Text(req.hex, fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Palette.TextMid)
                }
            },
            confirmButton = { RigButton("Send", { vm.repo.answerConfirm(true) }, kind = ButtonKind.Primary) },
            dismissButton = { RigButton("Don't send", { vm.repo.answerConfirm(false) }, kind = ButtonKind.Ghost) },
        )
    }
}

@Composable
private fun Header(title: String, conn: Conn, mock: Boolean, battery: Int?, charging: Boolean, action: Pair<String, () -> Unit>?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ConnectionPill(conn)
                if (mock) {
                    Spacer(Modifier.width(6.dp))
                    Pill("Mock", Palette.Cool, dot = false)
                }
            }
        }
        if (conn == Conn.CONNECTED && battery != null) BatteryChip(battery, charging)
        if (action != null) RigButton(action.first, action.second, kind = ButtonKind.Ghost, height = 40.dp)
    }
}

@Composable
private fun ConnectionPill(conn: Conn) {
    val (text, color) = when (conn) {
        Conn.CONNECTED -> "Connected" to Palette.Ok
        Conn.CONNECTING -> "Connecting…" to Palette.Warn
        Conn.RECONNECTING -> "Reconnecting…" to Palette.Warn
        Conn.IDLE -> "Not connected" to Palette.TextMid
    }
    if (conn == Conn.CONNECTING || conn == Conn.RECONNECTING) {
        Row(
            Modifier.clip(CircleShape).background(color.copy(alpha = 0.13f)).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = color)
            Spacer(Modifier.width(6.dp))
            Text(text, color = color, style = MaterialTheme.typography.labelMedium)
        }
    } else {
        Pill(text, color)
    }
}

@Composable
private fun BatteryChip(pct: Int, charging: Boolean) {
    val color = when {
        charging -> Palette.Ok
        pct <= 15 -> Palette.Danger
        pct <= 30 -> Palette.Warn
        else -> Palette.TextHi
    }
    Row(
        Modifier.glass(CircleShape).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BatteryGlyph(pct, color, Modifier.size(width = 22.dp, height = 11.dp))
        Spacer(Modifier.width(6.dp))
        Text("$pct%", style = Numeric.merge(MaterialTheme.typography.labelLarge), color = Palette.TextHi)
        if (charging) {
            Spacer(Modifier.width(2.dp))
            Icon(RigIcons.Bolt, "Charging", tint = Palette.Ok, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun TabBar(tabs: List<Tab>, selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val tap = rememberTap()
    val index = tabs.indexOf(selected).coerceAtLeast(0)
    // The highlight glides to the chosen tab with a little overshoot.
    val pos by androidx.compose.animation.core.animateFloatAsState(
        index.toFloat(), androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 420f), label = "tabPos",
    )
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Palette.Bg.copy(alpha = 0.85f), Palette.Bg)))
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .shadow(24.dp, RoundedCornerShape(30.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xE6141419))
                .glass(RoundedCornerShape(30.dp))
                .padding(6.dp),
        ) {
            val w = maxWidth / tabs.size.coerceAtLeast(1)
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .offset(x = w * pos)
                        .width(w)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(24.dp))
                        .background(Brush.verticalGradient(listOf(Palette.Ember.copy(alpha = 0.26f), Palette.Ember.copy(alpha = 0.10f))))
                        .border(1.dp, Brush.verticalGradient(listOf(Palette.EmberLight.copy(alpha = 0.45f), Palette.Ember.copy(alpha = 0.10f))), RoundedCornerShape(24.dp)),
                )
            }
            Row {
                tabs.forEach { t ->
                    val on = t == selected
                    val tint by animateColorAsState(if (on) Palette.Ember else Palette.TextLo, label = "tabTint")
                    // The icon pops when its tab is chosen.
                    val bump = remember { androidx.compose.animation.core.Animatable(1f) }
                    LaunchedEffect(on) {
                        if (on) {
                            bump.snapTo(0.82f)
                            bump.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 600f))
                        }
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                if (!on) { tap.tick(); onSelect(t) }
                            }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(t.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp).scale(bump.value))
                        Spacer(Modifier.height(3.dp))
                        Text(t.label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp), color = if (on) Palette.TextHi else Palette.TextLo)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionGate(blocked: Boolean, onGrant: () -> Unit, onMock: () -> Unit) = CenterMessage(
    icon = RigIcons.Bluetooth,
    title = "Allow Bluetooth",
    body = "Rig Remote talks to your Switch 2 over Bluetooth Low Energy. Android asks for permission to find and connect to nearby devices." +
        (if (android.os.Build.VERSION.SDK_INT < 31) " On this Android version that is the Location permission. Location is never used for anything else." else "") +
        (if (blocked) "\n\nAndroid won't ask again, so allow it in Settings: Permissions → " +
            (if (android.os.Build.VERSION.SDK_INT < 31) "Location." else "Nearby devices.") else ""),
    primary = (if (blocked) "Open settings" else "Grant permission") to onGrant,
    secondary = "Try the mock device" to onMock,
)

@Composable
private fun BluetoothOffGate(onEnable: () -> Unit, onMock: () -> Unit) = CenterMessage(
    icon = RigIcons.Bluetooth,
    title = "Bluetooth is off",
    body = "Turn Bluetooth on to connect to your rig.",
    primary = "Turn on Bluetooth" to onEnable,
    secondary = "Try the mock device" to onMock,
)

@Composable
fun CenterMessage(
    title: String,
    body: String,
    primary: Pair<String, () -> Unit>,
    secondary: Pair<String, () -> Unit>? = null,
    icon: ImageVector? = null,
) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Box(
                Modifier.size(84.dp).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Palette.Ember.copy(alpha = 0.28f), Palette.Ember.copy(alpha = 0.04f))))
                    .border(1.dp, Palette.Ember.copy(alpha = 0.3f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = Palette.EmberLight, modifier = Modifier.size(36.dp)) }
            Spacer(Modifier.height(24.dp))
        }
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.size(10.dp))
        Text(body, color = Palette.TextMid, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.size(28.dp))
        RigButton(primary.first, primary.second, Modifier.fillMaxWidth(), kind = ButtonKind.Primary, height = 54.dp)
        if (secondary != null) {
            Spacer(Modifier.size(10.dp))
            RigButton(secondary.first, secondary.second, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, height = 54.dp)
        }
    }
}

@Composable
private fun FirmwareBanner(vm: MainViewModel, onOpen: () -> Unit) {
    val v by vm.firmwareAvailable.collectAsStateWithLifecycle()
    val version = v ?: return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.Cool.copy(alpha = 0.10f))
            .border(1.dp, Palette.Cool.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(RigIcons.Download, null, tint = Palette.Cool, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("Firmware $version available", style = MaterialTheme.typography.titleSmall)
            Text("Optional", style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
        }
        RigButton("Details", onOpen, kind = ButtonKind.Ghost, height = 40.dp)
        RigButton("Hide", { vm.dismissFirmware(version) }, kind = ButtonKind.Ghost, height = 40.dp)
    }
}

/** Shown once a newer app build from GitHub is downloaded and ready (or needs a tap). */
@Composable
private fun AppUpdateBanner(vm: MainViewModel) {
    val u by vm.update.collectAsStateWithLifecycle()
    val (release, label) = when (val s = u) {
        is app.rigremote.update.UpdateState.Ready -> s.release to "Install"
        is app.rigremote.update.UpdateState.NeedsConfirmation -> s.release to "Install"
        is app.rigremote.update.UpdateState.NeedsPermission -> s.release to "Allow"
        is app.rigremote.update.UpdateState.Installing -> s.release to null
        else -> return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Palette.Ember.copy(alpha = 0.16f), Palette.EmberDeep.copy(alpha = 0.10f))))
            .border(1.dp, Palette.Ember.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(RigIcons.Sparkle, null, tint = Palette.EmberLight, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("App update ${release.versionName}", style = MaterialTheme.typography.titleSmall)
            Text(
                if (label == null) "Installing…" else release.notes.ifBlank { "A newer build is ready" },
                style = MaterialTheme.typography.bodySmall, color = Palette.TextMid, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (label != null) RigButton(label, { vm.updater.install() }, kind = ButtonKind.Primary, height = 38.dp, haptic = { it.confirm() })
    }
}
