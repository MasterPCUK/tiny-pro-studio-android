package dev.janis.tinypro.ui

import dev.janis.tinypro.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.text.style.TextAlign
import dev.janis.tinypro.device.TagCatalog
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import dev.janis.tinypro.AppViewModel
import dev.janis.tinypro.UiState
import dev.janis.tinypro.device.DumpFile
import dev.janis.tinypro.device.MifareDump
import java.text.DateFormat
import java.util.Date

@Composable
fun DumpsScreen(s: UiState, vm: AppViewModel) {
    var viewing by remember { mutableStateOf<DumpFile?>(null) }
    var renaming by remember { mutableStateOf<DumpFile?>(null) }
    var deleting by remember { mutableStateOf<DumpFile?>(null) }
    var applying by remember { mutableStateOf<DumpFile?>(null) }
    var nfcRead by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf<DumpFile?>(null) }
    var exporting by remember { mutableStateOf<Pair<DumpFile, Boolean>?>(null) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importDump) }
    val exporterBin = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val e = exporting; if (uri != null && e != null) vm.exportDump(e.first, uri, false); exporting = null
    }
    val exporterTxt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val e = exporting; if (uri != null && e != null) vm.exportDump(e.first, uri, true); exporting = null
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.library_intro),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = { nfcRead = true }, enabled = s.busy == null) {
                        Icon(Icons.Filled.Nfc, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.library_read_nfc))
                    }
                }
            }
            if (s.dumps.isEmpty()) item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.FolderOpen, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.library_empty_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.library_empty_body),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            items(s.dumps, key = { it.name }) { d ->
                var menu by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = stringResource(R.string.library_show_actions)) { menu = true }
                        .padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Description, null, tint = Accent)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${sizeLabel(d.size)} · ${guessType(d.size)} · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(d.modified))}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.library_actions)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_load_into_slot)) },
                                enabled = s.busy == null && s.slots.isNotEmpty(), onClick = { menu = false; loading = d })
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_export_bin)) }, onClick = { menu = false; exporting = d to false; exporterBin.launch(d.name) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_export_eml)) }, onClick = {
                                menu = false; exporting = d to true; exporterTxt.launch(d.name.substringBeforeLast('.') + ".eml")
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_rename_ellipsis)) }, onClick = { menu = false; renaming = d })
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_view_raw)) }, onClick = { menu = false; viewing = d })
                            if (s.keyRecoveryKeys.isNotEmpty() && MifareDump.isClassic(d.size.toInt())) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_apply_keys)) },
                                    onClick = { menu = false; applying = d },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_delete_ellipsis), color = MaterialTheme.colorScheme.error) },
                                onClick = { menu = false; deleting = d },
                            )
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
        }
        ExtendedFloatingActionButton(
            onClick = { importer.launch(arrayOf("*/*")) },
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text(stringResource(R.string.library_import)) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    viewing?.let { d ->
        val bytes = remember(d) { runCatching { d.file.readBytes() }.getOrDefault(ByteArray(0)) }
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(d.name, style = MaterialTheme.typography.titleMedium) },
            text = { HexView(bytes) },
            confirmButton = { TextButton(onClick = { viewing = null }) { Text(stringResource(R.string.common_close)) } },
        )
    }
    applying?.let { d ->
        val data = remember(d) { runCatching { d.file.readBytes() }.getOrNull() }
        val match = remember(d, s.keyRecoveryKeys, data) {
            data?.let { MifareDump.match(it, s.keyRecoveryKeys) }
        }
        val keyUids = remember(s.keyRecoveryKeys) {
            s.keyRecoveryKeys.map { MifareDump.uidHex(it.uid) }.distinct().sorted().joinToString(", ")
        }
        AlertDialog(
            onDismissRequest = { applying = null },
            title = { Text(stringResource(R.string.keys_apply_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(d.name, style = MaterialTheme.typography.titleSmall)
                    when {
                        data == null -> Text(
                            stringResource(R.string.keys_apply_failed),
                            color = MaterialTheme.colorScheme.error,
                        )
                        match == null -> Text(
                            stringResource(R.string.keys_apply_none),
                            color = MaterialTheme.colorScheme.error,
                        )
                        match.error == MifareDump.Error.NOT_CLASSIC -> Text(
                            stringResource(R.string.keys_apply_not_classic),
                            color = MaterialTheme.colorScheme.error,
                        )
                        match.error == MifareDump.Error.UNSUPPORTED_UID -> Text(
                            stringResource(R.string.keys_apply_unsupported_uid),
                            color = MaterialTheme.colorScheme.error,
                        )
                        match.error == MifareDump.Error.UID_MISMATCH -> Text(
                            stringResource(
                                R.string.keys_apply_uid_mismatch,
                                match.dumpUid?.hex ?: "?",
                                keyUids,
                            ),
                            color = MaterialTheme.colorScheme.error,
                        )
                        match.error == MifareDump.Error.NO_SECTORS -> Text(
                            stringResource(R.string.keys_apply_no_sectors),
                            color = MaterialTheme.colorScheme.error,
                        )
                        else -> {
                            Text(
                                stringResource(
                                    R.string.keys_apply_match,
                                    match.dumpUid?.hex ?: "?",
                                    match.keys.size,
                                ),
                            )
                            if (match.skipped.isNotEmpty()) Text(
                                stringResource(R.string.keys_apply_skipped, match.skipped.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.keys_apply_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        applying = null
                        vm.applyKeysToDump(d, s.keyRecoveryKeys) { saved -> loading = saved }
                    },
                    enabled = match?.keys?.isNotEmpty() == true,
                ) { Text(stringResource(R.string.keys_apply_confirm)) }
            },
            dismissButton = { TextButton(onClick = { applying = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    if (nfcRead) NfcReadDialog(
        s = s,
        vm = vm,
        onDismiss = { nfcRead = false },
        onSaved = { file -> nfcRead = false; loading = file },
    )
    renaming?.let { d ->
        // Select the name without its extension, so typing replaces just the name.
        var name by remember(d) {
            mutableStateOf(TextFieldValue(d.name, TextRange(0, d.name.substringBeforeLast('.').length)))
        }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val newName = name.text.trim()
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.library_rename_title)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.focusRequester(focus)) },
            confirmButton = {
                TextButton(onClick = { renaming = null; vm.renameDump(d, newName) }, enabled = newName.isNotEmpty() && newName != d.name) { Text(stringResource(R.string.library_rename)) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.library_delete_title, d.name)) },
            text = { Text(stringResource(R.string.library_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = { deleting = null; vm.deleteDump(d) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.library_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    loading?.let { d ->
        val dumpUid = remember(d) {
            runCatching { MifareDump.readUid(d.file.readBytes()) }.getOrNull()
        }
        val emptyConfig = remember(d, dumpUid) {
            dumpUid?.let { MifareDump.classicConfig(d.size.toInt(), it.size) }
        }
        val fitsSlot: (dev.janis.tinypro.SlotInfo) -> Boolean = { slot ->
            val uidFits = dumpUid == null || slot.uidSize == 0 || slot.uidSize == dumpUid.size
            val canConfigure = slot.memSize == 0 && emptyConfig != null
            (slot.memSize > 0 && slot.memSize >= d.size && uidFits) || canConfigure
        }
        var target by remember(d) {
            mutableStateOf(
                s.slots.firstOrNull { it.index == s.activeSlot && fitsSlot(it) }?.index
                    ?: s.slots.firstOrNull { fitsSlot(it) }?.index,
            )
        }
        AlertDialog(
            onDismissRequest = { loading = null },
            title = { Text(stringResource(R.string.library_load_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.library_load_body, d.name), style = MaterialTheme.typography.bodyMedium)
                    if (s.slots.none { fitsSlot(it) }) Text(
                        stringResource(R.string.library_load_no_slot_fits, sizeLabel(d.size), guessType(d.size)),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                    )
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(s.slots, key = { it.index }) { slot ->
                            val fits = fitsSlot(slot)
                            val canConfigure = slot.memSize == 0 && emptyConfig != null
                            val uidFits = dumpUid == null || slot.uidSize == 0 || slot.uidSize == dumpUid.size
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .selectable(selected = target == slot.index, enabled = fits, role = Role.RadioButton) { target = slot.index },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = target == slot.index, onClick = null, enabled = fits)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(stringResource(R.string.reader_copy_slot_item, slot.index, TagCatalog.label(slot.config)), style = MaterialTheme.typography.bodyLarge,
                                        color = if (fits) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        when {
                                            canConfigure -> stringResource(R.string.library_load_configure_slot, TagCatalog.label(emptyConfig!!))
                                            slot.memSize == 0 -> stringResource(R.string.library_load_no_memory)
                                            !uidFits -> stringResource(R.string.library_load_uid_mismatch, dumpUid?.size ?: 0, slot.uidSize)
                                            slot.memSize < d.size -> stringResource(R.string.library_load_too_small, sizeLabel(slot.memSize.toLong()))
                                            slot.uid.isNotBlank() -> stringResource(R.string.reader_copy_slot_uid_replaced, slot.uid)
                                            else -> stringResource(R.string.library_load_empty)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (fits && slot.uid.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val t = target
                TextButton(onClick = { loading = null; if (t != null) vm.uploadToSlot(t, d) }, enabled = t != null && s.busy == null) {
                    Text(if (t != null) stringResource(R.string.library_load_into_slot_n, t) else stringResource(R.string.slots_load))
                }
            },
            dismissButton = { TextButton(onClick = { loading = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun guessType(size: Long) = when (size) {
    320L -> "MIFARE Classic Mini"
    1024L -> "MIFARE Classic 1K"
    4096L -> "MIFARE Classic 4K"
    64L -> "Ultralight"
    80L, 164L -> "Ultralight EV1"
    180L, 192L -> "UL-C / NTAG213"
    540L, 572L -> "NTAG215"
    924L, 948L -> "NTAG216"
    else -> stringResource(R.string.library_unknown_type)
}

@Composable
fun HexView(bytes: ByteArray) {
    val classic = bytes.size == 1024 || bytes.size == 4096 || bytes.size == 320
    val lines = remember(bytes) {
        bytes.toList().chunked(16).mapIndexed { i, row ->
            val hex = row.joinToString(" ") { "%02X".format(it) }
            val asc = row.joinToString("") { b -> val v = b.toInt() and 0xFF; if (v in 32..126) v.toChar().toString() else "." }
            val label = if (classic) {
                val sector = if (i < 128) i / 4 else 32 + (i - 128) / 16
                "S%02d B%03d".format(sector, i)
            } else "%04X".format(i * 16)
            Triple(label, hex, asc)
        }
    }
    SelectionContainer {
        LazyColumn(Modifier.heightIn(max = 460.dp)) {
            items(lines.size) { i ->
                val (label, hex, asc) = lines[i]
                val trailer = classic && ((i < 128 && i % 4 == 3) || (i >= 128 && (i - 128) % 16 == 15))
                Column {
                    Text("$label  $asc", fontFamily = Mono, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(hex, fontFamily = Mono, fontSize = 12.sp, color = if (trailer) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
