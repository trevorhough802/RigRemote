package app.rigremote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.data.LibraryPreset
import app.rigremote.device.PresetSlot
import app.rigremote.protocol.HeatingProfile
import app.rigremote.protocol.Limits
import app.rigremote.protocol.TempUnit
import app.rigremote.protocol.cToF
import app.rigremote.protocol.fToC

private data class EditTarget(val slot: Int?, val library: LibraryPreset?, val name: String, val tempF: Int, val hold: Int, val profileId: Int)

@Composable
fun PresetsScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val names by vm.slotNames.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val favoriteIds = vm.settings.collectAsStateWithLifecycle().value.favorites
    val settings by vm.settings.collectAsStateWithLifecycle()
    val unit = st.unit
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var loading by remember { mutableStateOf<LibraryPreset?>(null) }
    val tap = rememberTap()

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = TabBarSpace + 8.dp),
    ) {
        item { ListHeader("On the rig", "Five slots stored on the device") }
        items((1..Limits.PRESET_SLOTS).toList()) { slot ->
            val p = (st.presets[slot] ?: PresetSlot(slot)).let { sp ->
                vm.repo.savedSlotTempF(slot, st)?.let { sp.copy(tempF = it) } ?: sp
            }
            val name = names[slot] ?: "Preset $slot"
            val active = st.status?.preset == slot
            PresetCard(
                badge = "$slot", name = name, active = active,
                temp = tempValue(p.tempF.takeIf { it > 0 }, unit), unit = unitLabel(unit),
                hold = p.holdSeconds, profile = HeatingProfile.of(p.profileId)?.label ?: "?",
            ) {
                RigButton(
                    if (active) "Active" else "Use", { tap.tick(); vm.repo.selectPreset(slot) },
                    kind = if (active) ButtonKind.Ghost else ButtonKind.Primary, height = 40.dp,
                    enabled = st.status != null && !active, haptic = {},
                )
                Spacer(Modifier.weight(1f))
                IconAction(RigIcons.Pencil, "Edit", enabled = st.connected) {
                    editing = EditTarget(slot, null, name, p.tempF.takeIf { it > 0 } ?: 500, p.holdSeconds, p.profileId)
                }
                IconAction(RigIcons.Copy, "Save copy", enabled = p.tempF > 0) {
                    vm.saveToLibrary(
                        name, p.tempF.takeIf { it > 0 } ?: 500, p.holdSeconds,
                        if (p.profileId == HeatingProfile.CUSTOM.id) HeatingProfile.STEADY.id else p.profileId,
                    )
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ListHeader("My library", "Saved on this phone · ★ pins one to Home") }
                RigButton("New", { editing = EditTarget(null, null, "New preset", 500, 30, HeatingProfile.STEADY.id) }, kind = ButtonKind.Secondary, icon = RigIcons.Plus, height = 40.dp)
            }
        }
        if (library.isEmpty()) item {
            Panel {
                Text("Nothing saved yet", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text("Copy a rig preset into your library, or create a new one.", style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
            }
        }
        items(library, key = { it.id }) { p ->
            PresetCard(
                badge = null, name = p.name, active = false,
                temp = tempValue(p.tempF, unit), unit = unitLabel(unit),
                hold = p.holdSeconds, profile = HeatingProfile.of(p.profileId)?.label ?: "?",
            ) {
                RigButton("Load to rig", { loading = p }, kind = ButtonKind.Primary, icon = RigIcons.Download, height = 40.dp, enabled = st.connected)
                Spacer(Modifier.weight(1f))
                val pinned = p.id in favoriteIds
                IconAction(
                    if (pinned) RigIcons.StarSolid else RigIcons.Star,
                    if (pinned) "Unpin from Home" else "Pin to Home",
                    tint = if (pinned) Palette.EmberLight else Palette.TextMid,
                ) { vm.toggleFavorite(p.id) }
                IconAction(RigIcons.Pencil, "Edit") { editing = EditTarget(null, p, p.name, p.tempF, p.holdSeconds, p.profileId) }
                IconAction(RigIcons.Trash, "Delete", tint = Palette.Danger) { vm.deleteLibrary(p.id) }
            }
        }
    }

    editing?.let { e ->
        PresetEditDialog(
            target = e, unit = unit,
            onDismiss = { editing = null },
            onSave = { name, tempF, hold, profileId ->
                editing = null
                when {
                    e.slot != null -> vm.saveSlot(e.slot, name, if (unit == TempUnit.F) tempF else fToC(tempF), unit, hold,
                        HeatingProfile.of(profileId) ?: HeatingProfile.STEADY)
                    e.library != null -> vm.updateLibrary(e.library.copy(name = name, tempF = tempF, tempC = fToC(tempF), holdSeconds = hold, profileId = profileId))
                    else -> vm.saveToLibrary(name, tempF, hold, profileId)
                }
            },
            onRenameOnly = if (e.slot != null) { name -> editing = null; vm.renameSlot(e.slot, name) } else null,
            holdMax = if (settings.allowLongHold) Limits.HOLD_MAX_EXPERIMENTAL else Limits.HOLD_MAX,
        )
    }

    loading?.let { p ->
        var slot by remember { mutableIntStateOf(st.status?.preset ?: 1) }
        var activate by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { loading = null },
            containerColor = Palette.Surface2,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Load “${p.name}”", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Eyebrow("Into rig slot")
                    Segmented((1..5).map { it to "$it" }, slot, { slot = it })
                    Text("Replaces ${names[slot] ?: "Preset $slot"} on the rig.", style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Make it the active preset", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Switch(activate, { activate = it }, colors = rigSwitchColors())
                    }
                }
            },
            confirmButton = { RigButton("Load", { vm.loadLibraryIntoSlot(p, slot, activate); loading = null }, kind = ButtonKind.Primary) },
            dismissButton = { RigButton("Cancel", { loading = null }, kind = ButtonKind.Ghost) },
        )
    }
}

@Composable
private fun ListHeader(title: String, subtitle: String) {
    Column(Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
    }
}

@Composable
private fun PresetCard(
    badge: String?,
    name: String,
    active: Boolean,
    temp: String,
    unit: String,
    hold: Int,
    profile: String,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Panel(
        padding = PaddingValues(16.dp),
        highlight = if (active) Brush.verticalGradient(listOf(Palette.Ember.copy(alpha = 0.6f), Palette.Ember.copy(alpha = 0.15f))) else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (badge != null) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
                        .background(if (active) Palette.EmberGradient else Brush.verticalGradient(listOf(Palette.Surface3, Palette.Surface3))),
                    contentAlignment = Alignment.Center,
                ) { Text(badge, style = MaterialTheme.typography.titleMedium, color = if (active) Color.White else Palette.TextMid) }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetaChip(RigIcons.Timer, "${hold}s")
                    MetaChip(RigIcons.Sparkle, profile)
                }
            }
            Row(verticalAlignment = Alignment.Top) {
                Text(temp, style = Numeric.merge(MaterialTheme.typography.headlineMedium))
                Text(unit, style = MaterialTheme.typography.labelLarge, color = Palette.TextMid, modifier = Modifier.padding(top = 3.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
private fun MetaChip(icon: ImageVector, text: String) {
    Row(
        Modifier.clip(CircleShape).background(Palette.Surface3.copy(alpha = 0.7f)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Palette.TextMid, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = Palette.TextMid)
    }
}

@Composable
private fun IconAction(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = Palette.TextMid, onClick: () -> Unit) {
    val tap = rememberTap()
    Box(
        Modifier.size(40.dp).pressable(enabled = enabled, shape = CircleShape) { tap.click(); onClick() }
            .background(Palette.Surface3.copy(alpha = if (enabled) 0.8f else 0.3f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = if (enabled) tint else Palette.TextLo, modifier = Modifier.size(18.dp)) }
    Spacer(Modifier.width(8.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetEditDialog(
    target: EditTarget,
    unit: TempUnit,
    onDismiss: () -> Unit,
    onSave: (name: String, tempF: Int, hold: Int, profileId: Int) -> Unit,
    onRenameOnly: ((String) -> Unit)?,
    holdMax: Int = Limits.HOLD_MAX,
) {
    var name by remember { mutableStateOf(target.name) }
    val shown = if (unit == TempUnit.F) target.tempF else fToC(target.tempF)
    var tempText by remember { mutableStateOf(shown.toString()) }
    var hold by remember { mutableFloatStateOf(target.hold.toFloat()) }
    var profile by remember { mutableIntStateOf(target.profileId) }
    val min = if (unit == TempUnit.F) Limits.TEMP_MIN_F else Limits.TEMP_MIN_C
    val max = if (unit == TempUnit.F) Limits.TEMP_MAX_F else Limits.TEMP_MAX_C
    val t = tempText.toIntOrNull()
    val valid = t != null && t in min..max && name.isNotBlank()
    val tap = rememberTap()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface2,
        shape = RoundedCornerShape(28.dp),
        title = { Text(if (target.slot != null) "Rig preset ${target.slot}" else "Saved preset", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    name, { name = it.take(24) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp), colors = rigFieldColors(),
                )
                OutlinedTextField(
                    tempText, { tempText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Temperature ($min–$max ${unitLabel(unit)})") }, singleLine = true,
                    isError = tempText.isNotEmpty() && (t == null || t !in min..max),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp), colors = rigFieldColors(),
                )
                Column {
                    Row {
                        Text("Hold time", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text("${hold.toInt()} s", style = Numeric.merge(MaterialTheme.typography.titleSmall), color = Palette.TextMid)
                    }
                    Slider(
                        hold, { if (it.toInt() != hold.toInt()) tap.fineTick(); hold = it },
                        valueRange = Limits.HOLD_MIN.toFloat()..holdMax.toFloat(),
                        steps = holdMax - Limits.HOLD_MIN - 1, colors = rigSliderColors(),
                    )
                }
                Eyebrow("Heating profile")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HeatingProfile.entries.filter { it != HeatingProfile.CUSTOM || profile == HeatingProfile.CUSTOM.id }.forEach { hp ->
                        val on = profile == hp.id
                        Text(
                            hp.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (on) Color.White else Palette.TextMid,
                            modifier = Modifier
                                .pressable(shape = CircleShape) { tap.tick(); profile = hp.id }
                                .background(if (on) Palette.EmberGradient else Brush.verticalGradient(listOf(Palette.Surface3, Palette.Surface3)), CircleShape)
                                .border(1.dp, if (on) Color.Transparent else Palette.Hairline, CircleShape)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
                if (target.slot != null) {
                    Text(
                        "Name is stored on this phone. Temperature, hold and profile are written to the rig.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.TextLo,
                    )
                }
            }
        },
        confirmButton = {
            RigButton(
                if (target.slot != null) "Save to rig" else "Save",
                {
                    val f = if (unit == TempUnit.F) t!! else cToF(t!!)
                    onSave(name.trim(), f, hold.toInt(), profile)
                },
                kind = ButtonKind.Primary, enabled = valid, haptic = { it.confirm() },
            )
        },
        dismissButton = {
            Row {
                if (onRenameOnly != null) RigButton("Rename only", { onRenameOnly(name.trim()) }, kind = ButtonKind.Ghost, enabled = name.isNotBlank())
                RigButton("Cancel", onDismiss, kind = ButtonKind.Ghost)
            }
        },
    )
}
