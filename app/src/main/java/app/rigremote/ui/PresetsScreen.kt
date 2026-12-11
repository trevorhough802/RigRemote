package app.rigremote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val unit = st.unit
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var loading by remember { mutableStateOf<LibraryPreset?>(null) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp),
    ) {
        item { Text("On the rig", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
        items((1..Limits.PRESET_SLOTS).toList()) { slot ->
            val p = (st.presets[slot] ?: PresetSlot(slot)).let { sp ->
                vm.repo.savedSlotTempF(slot, st)?.let { sp.copy(tempF = it) } ?: sp
            }
            val name = names[slot] ?: "Preset $slot"
            Section {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            name + if (st.status?.preset == slot) "  · active" else "",
                            fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                        )
                        Text(
                            "${fmtTemp(p.tempF.takeIf { it > 0 }, unit)} · hold ${p.holdSeconds}s · ${HeatingProfile.of(p.profileId)?.label ?: "?"}",
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.repo.selectPreset(slot) }, enabled = st.status != null) { Text("Use") }
                    OutlinedButton(onClick = {
                        editing = EditTarget(slot, null, name, p.tempF.takeIf { it > 0 } ?: 500, p.holdSeconds, p.profileId)
                    }, enabled = st.connected) { Text("Edit") }
                    TextButton(onClick = {
                        vm.saveToLibrary(name, p.tempF.takeIf { it > 0 } ?: 500, p.holdSeconds,
                            if (p.profileId == HeatingProfile.CUSTOM.id) HeatingProfile.STEADY.id else p.profileId)
                    }, enabled = p.tempF > 0) { Text("Save copy") }
                }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("My saved presets", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { editing = EditTarget(null, null, "New preset", 500, 30, HeatingProfile.STEADY.id) }) { Text("+ New") }
            }
            Text(
                "Stored on this phone. Load any of them into one of the rig's 5 slots.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (library.isEmpty()) item {
            Text("Nothing saved yet. Use “Save copy” on a rig preset or “+ New”.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(library, key = { it.id }) { p ->
            Section {
                Text(p.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    "${fmtTemp(p.tempF, unit)} · hold ${p.holdSeconds}s · ${HeatingProfile.of(p.profileId)?.label ?: "?"}",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { loading = p }, enabled = st.connected) { Text("Load to rig") }
                    OutlinedButton(onClick = { editing = EditTarget(null, p, p.name, p.tempF, p.holdSeconds, p.profileId) }) { Text("Edit") }
                    TextButton(onClick = { vm.deleteLibrary(p.id) }) { Text("Delete") }
                }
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
        )
    }

    loading?.let { p ->
        var slot by remember { mutableIntStateOf(st.status?.preset ?: 1) }
        var activate by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { loading = null },
            title = { Text("Load “${p.name}”") },
            text = {
                Column {
                    Text("Write into rig slot:")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..5).forEach { n -> FilterChip(selected = slot == n, onClick = { slot = n }, label = { Text("$n") }) }
                    }
                    Text(
                        "Replaces ${names[slot] ?: "Preset $slot"} on the rig.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = activate, onCheckedChange = { activate = it }); Text("Make it the active preset")
                    }
                }
            },
            confirmButton = { Button(onClick = { vm.loadLibraryIntoSlot(p, slot, activate); loading = null }) { Text("Load") } },
            dismissButton = { TextButton(onClick = { loading = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetEditDialog(
    target: EditTarget,
    unit: TempUnit,
    onDismiss: () -> Unit,
    onSave: (name: String, tempF: Int, hold: Int, profileId: Int) -> Unit,
    onRenameOnly: ((String) -> Unit)?,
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (target.slot != null) "Rig preset ${target.slot}" else "Saved preset") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(24) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    tempText, { tempText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Temperature ($min–$max ${unitLabel(unit)})") }, singleLine = true,
                    isError = tempText.isNotEmpty() && (t == null || t !in min..max),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
                Text("Hold time ${hold.toInt()} s")
                Slider(hold, { hold = it }, valueRange = Limits.HOLD_MIN.toFloat()..Limits.HOLD_MAX.toFloat(), steps = Limits.HOLD_MAX - Limits.HOLD_MIN - 1)
                Text("Heating profile")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HeatingProfile.entries.filter { it != HeatingProfile.CUSTOM || profile == HeatingProfile.CUSTOM.id }.forEach { hp ->
                        FilterChip(selected = profile == hp.id, onClick = { profile = hp.id }, label = { Text(hp.label) })
                    }
                }
                if (target.slot != null) {
                    Text(
                        "Name is stored on this phone. Temperature, hold and profile are written to the rig.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = {
                val f = if (unit == TempUnit.F) t!! else cToF(t!!)
                onSave(name.trim(), f, hold.toInt(), profile)
            }) { Text(if (target.slot != null) "Save to rig" else "Save") }
        },
        dismissButton = {
            Row {
                if (onRenameOnly != null) TextButton(enabled = name.isNotBlank(), onClick = { onRenameOnly(name.trim()) }) { Text("Rename only") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
