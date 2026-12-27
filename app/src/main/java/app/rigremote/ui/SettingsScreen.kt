package app.rigremote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.BuildConfig
import app.rigremote.firmware.FirmwareManager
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
    val tap = rememberTap()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).tabContentPadding(),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // ---- rig identity card
        Panel(highlight = Brush.verticalGradient(listOf(Palette.Ember.copy(alpha = 0.35f), Palette.Hairline))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Palette.EmberGradient),
                    contentAlignment = Alignment.Center,
                ) { Icon(RigIcons.FlameSolid, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(26.dp)) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(st.name ?: settings.lastName ?: "—", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(st.info?.model, st.serial ?: st.info?.serial).joinToString(" · ").ifEmpty { "Not connected" },
                        style = MaterialTheme.typography.bodySmall, color = Palette.TextMid,
                    )
                }
                RigButton("Rename", { renaming = true }, kind = ButtonKind.Secondary, icon = RigIcons.Pencil, height = 40.dp, enabled = st.connected)
            }
        }

        Group("Rig") {
            SettingRow("Temperature unit", icon = RigIcons.Thermometer, iconTint = Palette.Ember)
            Segmented(
                listOf(TempUnit.F to "°F", TempUnit.C to "°C"), s?.unit, { vm.repo.setUnit(it) },
                Modifier.fillMaxWidth().padding(bottom = 6.dp), enabled = s != null,
            )
            Divider()
            ToggleRow(
                "Rig vibration", s?.haptics == true, enabled = s != null,
                subtitle = "The rig's own buzz on button presses",
                icon = RigIcons.Vibrate, iconTint = Palette.Cool,
            ) { vm.repo.setHaptics(it) }
            Divider()
            var autoOff by remember { mutableFloatStateOf((s?.autoOffMinutes ?: 5).toFloat()) }
            LaunchedEffect(s?.autoOffMinutes) { s?.autoOffMinutes?.let { if (it > 0) autoOff = it.toFloat() } }
            SettingRow("Auto shut-off", subtitle = "Turns the rig off when idle", icon = RigIcons.Power, iconTint = Palette.Warn, enabled = s != null) {
                Text("${autoOff.toInt()} min", style = Numeric.merge(MaterialTheme.typography.titleSmall), color = Palette.TextMid)
            }
            Slider(
                autoOff, { if (it.toInt() != autoOff.toInt()) tap.fineTick(); autoOff = it },
                onValueChangeFinished = { vm.repo.setAutoOff(autoOff.toInt()) },
                valueRange = Limits.AUTO_OFF_MIN.toFloat()..Limits.AUTO_OFF_MAX.toFloat(), enabled = s != null,
                colors = rigSliderColors(),
            )
            Divider()
            SettingRow(
                "Cleaning assist", subtitle = if (st.cleaningActive) "Running" else "Gentle heat to help cleaning",
                icon = RigIcons.Drop, iconTint = Palette.Ok,
                enabled = st.connected && s?.sessionActive != true,
            ) {
                RigButton(
                    if (st.cleaningActive) "Stop cleaning" else "Start", { vm.repo.setCleaning(!st.cleaningActive) },
                    kind = if (st.cleaningActive) ButtonKind.Danger else ButtonKind.Secondary, height = 36.dp,
                    enabled = st.connected && s?.sessionActive != true,
                )
            }
        }

        Group("Phone") {
            ToggleRow(
                "Vibrate on taps", settings.vibrateOnTap,
                subtitle = "Light feedback on buttons, presets and sliders",
                icon = RigIcons.Vibrate, iconTint = Palette.Ember,
            ) { vm.setVibrateOnTap(it) }
            Divider()
            ToggleRow(
                "Charger alerts", settings.vibrateOnCharger,
                subtitle = "Vibrate when the rig is plugged in (two taps) or unplugged (one buzz)",
                icon = RigIcons.Bolt, iconTint = Palette.Ok,
            ) { vm.setVibrateOnCharger(it) }
        }

        Group("Session alerts") {
            ToggleRow(
                "Vibrate", settings.alertVibrate,
                subtitle = "Three taps at temperature, two pulses 5 seconds before the hold ends",
                icon = RigIcons.Vibrate, iconTint = Palette.Ember,
            ) { vm.setAlertVibrate(it) }
            Divider()
            ToggleRow(
                "Sound", settings.alertSound,
                subtitle = "Your phone's notification sound for the same two moments",
                icon = RigIcons.Bell, iconTint = Palette.Ember,
            ) { vm.setAlertSound(it) }
            Divider()
            ToggleRow(
                "Live notification", settings.sessionNotification,
                subtitle = "Temperature and time left with +10s and Stop buttons, while a heat cycle runs",
                icon = RigIcons.Timer, iconTint = Palette.Cool,
            ) { vm.setSessionNotification(it) }
        }

        Group("Community") { CommunitySettings(vm) }

        Group("Connection") {
            ToggleRow("Auto-reconnect", settings.autoReconnect, subtitle = "Reconnect to this rig whenever it's nearby", icon = RigIcons.Link, iconTint = Palette.Cool) {
                vm.setAutoReconnect(it)
            }
            Divider()
            SettingRow("Connect a different rig", icon = RigIcons.Bluetooth, iconTint = Palette.Cool, onClick = { vm.repo.disconnect(forget = true); onScan() }) {
                Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp))
            }
            if (st.connected) {
                Divider()
                SettingRow("Disconnect", icon = RigIcons.Close, iconTint = Palette.Danger, onClick = { vm.repo.disconnect() })
            }
            Divider()
            ToggleRow("Mock device", settings.mockMode, subtitle = "Try the app without hardware", icon = RigIcons.Sparkle, iconTint = Palette.TextMid) {
                vm.setMockMode(it)
            }
        }

        BackupSection(vm)

        AppUpdateSection(vm)

        FirmwareSection(vm)

        Group("About") {
            SettingRow(
                "Rig Remote", subtitle = "Version ${BuildConfig.VERSION_NAME}", icon = RigIcons.Info, iconTint = Palette.TextMid,
                onClick = {
                    versionTaps++
                    if (versionTaps >= 7) { vm.setDebugUnlocked(true); versionTaps = 0 }
                },
            )
            Text(
                "Works offline. The internet is only used for the optional firmware check. No accounts, no analytics.",
                style = MaterialTheme.typography.bodySmall, color = Palette.TextLo, modifier = Modifier.padding(bottom = 6.dp),
            )
            if (settings.debugUnlocked) {
                Divider()
                SettingRow("Open debug tools", icon = RigIcons.Code, iconTint = Palette.Warn, onClick = onOpenDebug) {
                    Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp))
                }
            }
        }
    }

    if (renaming) {
        var name by remember { mutableStateOf(st.name ?: "") }
        val clean = name.filter { it.code in 0x20..0x7E }
        AlertDialog(
            onDismissRequest = { renaming = false },
            containerColor = Palette.Surface2,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Rename rig", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        name, { name = it.take(Limits.NAME_MAX) }, singleLine = true,
                        label = { Text("Name (${clean.length}/${Limits.NAME_MAX})") },
                        isError = clean != name, shape = RoundedCornerShape(16.dp), colors = rigFieldColors(),
                    )
                    if (clean != name) Text("Only plain letters, numbers and symbols are supported.", style = MaterialTheme.typography.bodySmall, color = Palette.Danger)
                    Text("The new name may only show in Bluetooth scans after the rig restarts.", style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
                }
            },
            confirmButton = {
                RigButton("Rename", { vm.rename(name); renaming = false }, kind = ButtonKind.Primary, enabled = clean.isNotBlank() && clean == name)
            },
            dismissButton = { RigButton("Cancel", { renaming = false }, kind = ButtonKind.Ghost) },
        )
    }
}

/** A labelled group of rows on one card. */
@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Eyebrow(title, Modifier.padding(start = 4.dp, bottom = 8.dp))
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), content = content)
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

    Group("Firmware · optional") {
        SettingRow(
            "On rig: ${st.info?.firmwareVersion ?: "—"}",
            subtitle = "Battery board ${st.info?.batteryFirmware ?: "—"}",
            icon = RigIcons.Download, iconTint = Palette.Cool,
        )
        Text(
            "Latest: ${fw.latestVersion ?: "unknown"}" +
                (if (fw.checkedAt > 0) " · checked ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(fw.checkedAt))}" else ""),
            style = MaterialTheme.typography.bodySmall, color = Palette.TextMid,
        )
        Spacer(Modifier.height(4.dp))
        Divider()
        ToggleRow("Check automatically when online", settings.firmwareAutoCheck) { vm.setFirmwareAutoCheck(it) }
        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            RigButton(if (checking) "Checking…" else "Check now", { vm.checkFirmware { result = it } }, kind = ButtonKind.Secondary, icon = RigIcons.Refresh, height = 40.dp, enabled = !checking)
            Spacer(Modifier.width(10.dp))
            result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.TextMid) }
        }

        val canInstall = available != null || (fw.latestVersion != null && st.info?.firmwareVersion != null &&
            FirmwareManager.isNewer(fw.latestVersion, st.info?.firmwareVersion))
        if (canInstall) {
            Divider()
            Spacer(Modifier.height(10.dp))
            Text("Update ${fw.latestVersion} is available", style = MaterialTheme.typography.titleSmall, color = Palette.Cool)
            val verifiable = FirmwareManager.verifiable(fw.sha256)
            Text(
                if (verifiable) "Installing is optional; the app works the same either way."
                else "It can't be installed from this app: the update server didn't give a checksum to verify it with.",
                style = MaterialTheme.typography.bodySmall, color = if (verifiable) Palette.TextMid else Palette.Warn,
            )
            Spacer(Modifier.height(10.dp))
            RigButton(
                "Install update…", { confirm = true }, kind = ButtonKind.Primary, icon = RigIcons.Download, height = 44.dp,
                enabled = verifiable && ota !is OtaState.Sending && ota !is OtaState.Downloading,
            )
            Spacer(Modifier.height(10.dp))
        }
        if (batteryAvail != null) {
            Text(
                "A battery-board update ($batteryAvail) is also listed. This app doesn't install battery-board updates: the official procedure looks incomplete for large images, so it isn't safe to copy.",
                style = MaterialTheme.typography.bodySmall, color = Palette.TextLo, modifier = Modifier.padding(bottom = 10.dp),
            )
        }

        when (val o = ota) {
            OtaState.Idle -> Unit
            is OtaState.Downloading -> Progress("Downloading… ${o.pct}%", o.pct / 100f)
            is OtaState.Sending -> Progress("Sending to rig: ${o.sentBlocks}/${o.totalBlocks}. Keep the phone close; don't close the app.", o.sentBlocks.toFloat() / o.totalBlocks)
            OtaState.Finishing -> Progress("Finishing…", 1f)
            OtaState.Done -> Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Done. The rig is restarting and will reconnect.", color = Palette.Ok, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                RigButton("OK", { vm.firmware.reset() }, kind = ButtonKind.Ghost, height = 36.dp)
            }
            is OtaState.Failed -> Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Update failed: ${o.reason}", color = Palette.Danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                RigButton("OK", { vm.firmware.reset() }, kind = ButtonKind.Ghost, height = 36.dp)
            }
        }
    }

    if (confirm) {
        val blockers = vm.firmware.blockers()
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Palette.Surface2,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Install firmware ${fw.latestVersion}?", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This downloads the official firmware, checks its SHA-256 checksum, and sends it to your rig over Bluetooth. It takes a few minutes.", color = Palette.TextMid)
                    Text("Keep the rig on and the phone close until it finishes. An interrupted update could leave the rig needing recovery.", color = Palette.Warn, style = MaterialTheme.typography.bodySmall)
                    Text("This app works without the update. It's only offered in case you want new features such as holiday light modes.", style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
                    if (settings.writeLock && !st.isMock) Text("The write lock is on (Debug). Turn it off first.", color = Palette.Danger, style = MaterialTheme.typography.bodySmall)
                    blockers.forEach { Text("• $it", color = Palette.Danger, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                RigButton(
                    "Install", { confirm = false; vm.firmware.install() }, kind = ButtonKind.Primary,
                    enabled = blockers.isEmpty() && (!settings.writeLock || st.isMock), haptic = { it.confirm() },
                )
            },
            dismissButton = { RigButton("Not now", { confirm = false }, kind = ButtonKind.Ghost) },
        )
    }
}

@Composable
private fun Progress(label: String, f: Float) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        LevelBar(f, Palette.EmberHorizontal, Modifier.fillMaxWidth().height(6.dp))
    }
}

@Composable
private fun AppUpdateSection(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val u by vm.update.collectAsStateWithLifecycle()
    var editingToken by remember { mutableStateOf(false) }
    val fmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    Group("App updates") {
        val (status, color) = when (val s = u) {
            app.rigremote.update.UpdateState.Idle -> "Checks automatically when you open the app" to Palette.TextMid
            app.rigremote.update.UpdateState.Checking -> "Checking…" to Palette.TextMid
            is app.rigremote.update.UpdateState.UpToDate -> "Up to date · checked ${fmt.format(Date(s.checkedAt))}" to Palette.Ok
            is app.rigremote.update.UpdateState.Downloading -> "Downloading ${s.release.versionName}… ${s.pct}%" to Palette.Cool
            is app.rigremote.update.UpdateState.Ready -> "${s.release.versionName} is ready to install" to Palette.Ember
            is app.rigremote.update.UpdateState.Installing -> "Installing ${s.release.versionName}…" to Palette.Ember
            is app.rigremote.update.UpdateState.NeedsConfirmation -> "Tap Install to confirm ${s.release.versionName}" to Palette.Ember
            is app.rigremote.update.UpdateState.NeedsPermission -> "Allow this app to install updates" to Palette.Warn
            app.rigremote.update.UpdateState.NoAccess -> "Can't read the releases. Add a GitHub token below if the repository is private." to Palette.Warn
            is app.rigremote.update.UpdateState.Failed -> "Couldn't check: ${s.reason}" to Palette.Danger
        }
        SettingRow("Rig Remote ${BuildConfig.VERSION_NAME}", subtitle = status, icon = RigIcons.Sparkle, iconTint = color)
        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RigButton(
                "Check now", { vm.updater.check() }, kind = ButtonKind.Secondary, icon = RigIcons.Refresh, height = 40.dp,
                enabled = u !is app.rigremote.update.UpdateState.Checking && u !is app.rigremote.update.UpdateState.Downloading,
            )
            val installable = u is app.rigremote.update.UpdateState.Ready || u is app.rigremote.update.UpdateState.NeedsConfirmation ||
                u is app.rigremote.update.UpdateState.NeedsPermission
            if (installable) RigButton("Install", { vm.updater.install() }, kind = ButtonKind.Primary, icon = RigIcons.Download, height = 40.dp, haptic = { it.confirm() })
        }
        Divider()
        ToggleRow(
            "Install automatically", settings.autoInstallUpdates,
            subtitle = "When you close the app and no heat cycle is running. The first update always asks once.",
        ) { vm.setAutoInstallUpdates(it) }
        Divider()
        SettingRow(
            "GitHub access token",
            subtitle = if (settings.githubToken != null) "Set · stays on this phone" else "Only needed while the repository is private",
            onClick = { editingToken = true },
        ) { Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp)) }
    }

    if (editingToken) {
        var token by remember { mutableStateOf(settings.githubToken ?: "") }
        AlertDialog(
            onDismissRequest = { editingToken = false },
            containerColor = Palette.Surface2,
            shape = RoundedCornerShape(28.dp),
            title = { Text("GitHub access token", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Your repository is private, so the app needs read access to download its own updates. " +
                            "On GitHub create a fine-grained token for this repository only, with read-only \"Contents\" permission, and paste it here.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.TextMid,
                    )
                    OutlinedTextField(
                        token, { token = it.trim() }, singleLine = true, label = { Text("Token") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        shape = RoundedCornerShape(16.dp), colors = rigFieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Stored only in this app's private storage. Never sent anywhere except GitHub.", style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
                }
            },
            confirmButton = { RigButton("Save", { vm.setGithubToken(token); editingToken = false }, kind = ButtonKind.Primary) },
            dismissButton = {
                Row {
                    if (settings.githubToken != null) RigButton("Remove", { vm.setGithubToken(null); editingToken = false }, kind = ButtonKind.Ghost)
                    RigButton("Cancel", { editingToken = false }, kind = ButtonKind.Ghost)
                }
            },
        )
    }
}

@Composable
private fun BackupSection(vm: MainViewModel) {
    var note by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pair<String, app.rigremote.data.Backup.Summary>?>(null) }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) vm.exportBackup(uri) { note = it } }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) vm.readBackup(uri) { r -> r.fold({ pending = it }, { note = it.message ?: "Couldn't read that file" }) }
    }

    val user by vm.cloudUser.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity

    Group("Account & backup") {
        when {
            !vm.cloud.configured -> SettingRow(
                "Google account",
                subtitle = "Sign-in, cloud backup and the live community switch on once the app's online setup is finished.",
                icon = RigIcons.User, iconTint = Palette.TextLo,
            )
            user == null -> {
                SettingRow(
                    "Sign in with Google",
                    subtitle = "Back up to your account and join the live leaderboard and globe",
                    icon = RigIcons.User, iconTint = Palette.Ember,
                    onClick = activity?.let { a -> { vm.signIn(a, { note = it }, { pending = it }) } },
                    enabled = vm.cloud.canSignIn,
                ) { Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp)) }
            }
            else -> {
                val u = user!!
                SettingRow(
                    u.name ?: "Signed in", subtitle = u.email,
                    icon = RigIcons.User, iconTint = Palette.Ok,
                ) { RigButton("Sign out", { vm.signOut() }, kind = ButtonKind.Ghost, height = 36.dp) }
                Divider()
                SettingRow(
                    "Back up now",
                    subtitle = if (settings.lastCloudBackup == 0L) "Not backed up to your account yet"
                    else "Last backup " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(settings.lastCloudBackup)),
                    icon = RigIcons.Refresh, iconTint = Palette.Ok,
                    onClick = { note = "Backing up…"; vm.cloudBackupNow { note = it } },
                ) { Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp)) }
                Divider()
                SettingRow(
                    "Restore from your account", subtitle = "Replaces this phone's presets library and history",
                    icon = RigIcons.Download, iconTint = Palette.Warn,
                    onClick = { vm.readCloudBackup { r -> r.fold({ pending = it }, { note = it.message }) } },
                ) { Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp)) }
                Divider()
                ToggleRow(
                    "Back up automatically", settings.autoCloudBackup,
                    subtitle = "Once a day, when you close the app",
                ) { vm.setAutoCloudBackup(it) }
            }
        }
        Divider()
        SettingRow(
            "Android phone backup",
            subtitle = "Android saves your presets, names and history with your phone's Google backup and restores them " +
                "when you reinstall or set up a new phone. Turn it on in the phone's Settings → Google → Backup.",
            icon = RigIcons.Refresh, iconTint = Palette.Ok,
        )
        Divider()
        SettingRow(
            "Save a backup file", subtitle = "Pick Google Drive (or any folder) in the next screen",
            icon = RigIcons.Download, iconTint = Palette.Cool,
            onClick = { save.launch("RigRemote-backup-${java.time.LocalDate.now()}.json") },
        ) { Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp)) }
        Divider()
        SettingRow(
            "Restore from a file", subtitle = "Replaces this phone's presets library and history",
            icon = RigIcons.Copy, iconTint = Palette.Warn,
            onClick = { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
        ) { Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp)) }
        note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.TextMid, modifier = Modifier.padding(bottom = 10.dp))
        }
    }

    pending?.let { (json, sum) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = Palette.Surface2,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Restore this backup?", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    "It has ${sum.presets} saved presets, ${sum.names} preset names and ${sum.cycles} logged cycles. " +
                        "Your current presets library and history on this phone are replaced. Nothing on the rig changes.",
                    color = Palette.TextMid,
                )
            },
            confirmButton = {
                RigButton("Restore", { vm.restoreBackup(json) { note = it }; pending = null }, kind = ButtonKind.Primary, haptic = { it.confirm() })
            },
            dismissButton = { RigButton("Cancel", { pending = null }, kind = ButtonKind.Ghost) },
        )
    }
}
