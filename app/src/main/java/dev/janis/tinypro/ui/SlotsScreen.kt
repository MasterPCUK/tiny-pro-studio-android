package dev.janis.tinypro.ui

import dev.janis.tinypro.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.janis.tinypro.device.TagCatalog
import dev.janis.tinypro.AppViewModel
import dev.janis.tinypro.SlotInfo
import dev.janis.tinypro.UiState

private val sakConfigs = setOf("MF_CLASSIC_1K", "MF_CLASSIC_4K", "MF_DETECTION_1K", "MF_DETECTION_4K")

@Composable
fun SlotsScreen(s: UiState, vm: AppViewModel) {
    var uploadFor by remember { mutableStateOf<Int?>(null) }
    var confirmClear by remember { mutableStateOf<Int?>(null) }
    var confirmLoad by remember { mutableStateOf<Pair<Int, dev.janis.tinypro.device.DumpFile>?>(null) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                stringResource(R.string.slots_intro),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (s.activeSlot == AppViewModel.READER_SLOT) item {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.slots_reader_mode_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(
                        stringResource(R.string.slots_reader_mode_body),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    androidx.compose.material3.Button(onClick = vm::leaveReaderSlot, enabled = s.busy == null) {
                        Text(stringResource(R.string.slots_act_as_slot_again, vm.lastCardSlotNumber))
                    }
                }
            }
        }
        items(s.slots, key = { it.index }) { slot ->
            SlotCard(
                slot = slot,
                active = slot.index == s.activeSlot,
                s = s, vm = vm,
                onUpload = { uploadFor = slot.index },
                onClear = { confirmClear = slot.index },
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    uploadFor?.let { idx ->
        AlertDialog(
            onDismissRequest = { uploadFor = null },
            title = { Text(stringResource(R.string.slots_load_file_title, idx)) },
            text = {
                val target = s.slots.firstOrNull { it.index == idx }
                if (s.dumps.isEmpty()) Text(stringResource(R.string.slots_load_library_empty))
                else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(s.dumps, key = { it.name }) { d ->
                        val tooBig = target != null && target.memSize > 0 && d.size > target.memSize
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable(enabled = !tooBig) { uploadFor = null; confirmLoad = idx to d }.padding(vertical = 10.dp),
                        ) {
                            Text(
                                d.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                color = if (tooBig) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                if (tooBig) stringResource(R.string.slots_load_too_big, TagCatalog.label(target!!.config)) else sizeLabel(d.size),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { uploadFor = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    confirmLoad?.let { (idx, d) ->
        val slot = s.slots.firstOrNull { it.index == idx }
        AlertDialog(
            onDismissRequest = { confirmLoad = null },
            title = { Text(stringResource(R.string.slots_load_confirm_title, idx)) },
            text = {
                val uidSuffix = slot?.takeIf { it.uid.isNotBlank() }?.let { stringResource(R.string.slots_load_confirm_uid_suffix, it.uid) }.orEmpty()
                Text(
                    stringResource(
                        R.string.slots_load_confirm_body, idx,
                        slot?.let { TagCatalog.label(it.config) + uidSuffix } ?: "?", d.name,
                    ),
                )
            },
            confirmButton = { TextButton(onClick = { confirmLoad = null; vm.uploadToSlot(idx, d) }) { Text(stringResource(R.string.slots_load)) } },
            dismissButton = { TextButton(onClick = { confirmLoad = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    confirmClear?.let { idx ->
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            title = { Text(stringResource(R.string.slots_erase_confirm_title, idx)) },
            text = { Text(stringResource(R.string.slots_erase_confirm_body, idx)) },
            confirmButton = {
                TextButton(
                    onClick = { confirmClear = null; vm.clearSlot(idx) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.slots_erase)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotCard(slot: SlotInfo, active: Boolean, s: UiState, vm: AppViewModel, onUpload: () -> Unit, onClear: () -> Unit) {
    val idle = s.busy == null
    val activeState = stringResource(R.string.slots_state_active)
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)
            .semantics { if (active) stateDescription = activeState }
            .clickable(enabled = idle && !active, onClickLabel = stringResource(R.string.slots_make_active), role = Role.Button) { vm.activateSlot(slot.index) },
        shape = RoundedCornerShape(16.dp),
        border = if (active) BorderStroke(1.5.dp, Accent) else null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.defaultMinSize(32.dp, 32.dp).clip(CircleShape)
                        .background(if (active) Accent else MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(1.dp, if (active) Accent else MaterialTheme.colorScheme.outline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${slot.index}", fontWeight = FontWeight.Bold,
                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(TagCatalog.label(slot.config), fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                        color = if (slot.config.trim() == "NONE") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    if (slot.config.trim() == AppViewModel.READER_CONFIG) Text(
                        stringResource(R.string.slots_reader_config_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) else if (slot.uid.isNotEmpty()) Text(stringResource(R.string.slots_uid_value, slot.uid), fontFamily = Mono, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (slot.readOnly && slot.config.trim() != "NONE") Icon(Icons.Filled.Lock, stringResource(R.string.slots_read_only), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (active) Text(stringResource(R.string.slots_active_badge), color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
            }
            if (active) {
                SlotEditor(slot, s, vm)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.downloadSlot(slot.index, "") }, enabled = idle && slot.memSize > 0) {
                        Icon(Icons.Filled.Download, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.slots_back_up))
                    }
                    OutlinedButton(onClick = onUpload, enabled = idle && slot.memSize > 0) {
                        Icon(Icons.Filled.Upload, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.slots_load_file))
                    }
                    OutlinedButton(
                        onClick = onClear, enabled = idle,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.slots_erase_ellipsis))
                    }
                }
            }
        }
    }
}

@Composable
private fun SlotEditor(slot: SlotInfo, s: UiState, vm: AppViewModel) {
    val idle = s.busy == null
    var uid by remember(slot) { mutableStateOf(slot.uid) }
    var atqa by remember(slot) { mutableStateOf(slot.atqa) }
    var sak by remember(slot) { mutableStateOf(slot.sak) }
    var showCardHelp by remember { mutableStateOf(false) }
    var pendingType by remember { mutableStateOf<String?>(null) }

    Dropdown(stringResource(R.string.slots_card_type), slot.config, s.configs, enabled = idle, display = TagCatalog::label) { new ->
        if (new == slot.config) return@Dropdown
        if (slot.memSize > 0 && slot.config.trim() != "NONE") pendingType = new
        else vm.editSlot(slot.index, listOf("CONFIG" to new))
    }
    pendingType?.let { new ->
        AlertDialog(
            onDismissRequest = { pendingType = null },
            title = { Text(stringResource(R.string.slots_change_type_title)) },
            text = { Text(stringResource(R.string.slots_change_type_body, slot.index, TagCatalog.label(new))) },
            confirmButton = { TextButton(onClick = { pendingType = null; vm.editSlot(slot.index, listOf("CONFIG" to new)) }) { Text(stringResource(R.string.slots_change)) } },
            dismissButton = { TextButton(onClick = { pendingType = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    KeyValue(stringResource(R.string.slots_memory), if (slot.memSize > 0) sizeLabel(slot.memSize.toLong()) else "—")

    if (slot.uidSize > 0) {
        Text(stringResource(R.string.slots_card_identity), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Accent)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = uid, onValueChange = { uid = it.uppercase().filter { c -> c in HEX }.take(slot.uidSize * 2) },
                label = { Text(pluralStringResource(R.plurals.slots_uid_field_label, slot.uidSize, slot.uidSize)) }, singleLine = true, keyboardOptions = HexKeyboard,
                isError = uid.isNotEmpty() && !hexValid(uid, slot.uidSize),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
                modifier = Modifier.weight(1f),
            )
            // Only fills the field: the user still confirms with "Save changes".
            androidx.compose.material3.IconButton(onClick = {
                uid = (1..slot.uidSize).joinToString("") { "%02X".format(kotlin.random.Random.nextInt(256)) }
            }, enabled = idle) {
                Icon(Icons.Filled.Casino, stringResource(R.string.slots_random_uid))
            }
        }
        Text(stringResource(R.string.slots_handshake_values), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Accent)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = atqa, onValueChange = { atqa = it.uppercase().filter { c -> c in HEX }.take(4) },
                label = { Text(stringResource(R.string.common_atqa)) }, singleLine = true, keyboardOptions = HexKeyboard, isError = atqa.isNotEmpty() && !hexValid(atqa, 2),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono), modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = sak, onValueChange = { sak = it.uppercase().filter { c -> c in HEX }.take(2) },
                label = { Text(stringResource(R.string.common_sak)) }, singleLine = true, keyboardOptions = HexKeyboard, isError = sak.isNotEmpty() && !hexValid(sak, 1),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono), modifier = Modifier.weight(1f),
            )
        }
        Text(
            stringResource(R.string.slots_handshake_hint),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val edits = buildList {
            if (uid != slot.uid && hexValid(uid, slot.uidSize)) add("UID" to uid)
            if (atqa != slot.atqa && hexValid(atqa, 2)) add("ATQA" to atqa)
            if (sak != slot.sak && hexValid(sak, 1)) add("SAK" to sak)
        }
        val dirty = uid != slot.uid || atqa != slot.atqa || sak != slot.sak
        if (dirty) Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Button(onClick = { vm.editSlot(slot.index, edits) }, enabled = idle && edits.isNotEmpty()) {
                Text(stringResource(R.string.slots_save_changes))
            }
            TextButton(onClick = { uid = slot.uid; atqa = slot.atqa; sak = slot.sak }) { Text(stringResource(R.string.slots_discard)) }
        }
    }

    SwitchRow(stringResource(R.string.slots_read_only), slot.readOnly, enabled = idle, hint = stringResource(R.string.slots_read_only_hint)) {
        vm.editSlot(slot.index, listOf("READONLY" to if (it) "1" else "0"))
    }
    if (slot.sakMode.isNotEmpty() && slot.config in sakConfigs) {
        SwitchRow(
            stringResource(R.string.slots_use_stored_atqa_sak),
            slot.sakMode == "1",
            enabled = idle,
            hint = stringResource(R.string.slots_use_stored_atqa_sak_hint),
        ) {
            vm.editSlot(slot.index, listOf("SAKMODE" to if (it) "1" else "0"))
        }
    }
    TextButton(onClick = { showCardHelp = true }) { Text(stringResource(R.string.slots_card_settings_help)) }

    if (showCardHelp) CardSettingsHelp { showCardHelp = false }
}

private const val HEX = "0123456789ABCDEF"

private val HexKeyboard = androidx.compose.foundation.text.KeyboardOptions(
    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters,
    keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii,
    autoCorrectEnabled = false,
)

/** "1 KB", "4 KB", "320 bytes". */
@Composable
internal fun sizeLabel(bytes: Long): String =
    if (bytes >= 1024 && bytes % 1024 == 0L) stringResource(R.string.size_kb, bytes / 1024)
    else if (bytes >= 1024) stringResource(R.string.size_kb_decimal, bytes / 1024f)
    else pluralStringResource(R.plurals.size_bytes, bytes.toInt(), bytes)
