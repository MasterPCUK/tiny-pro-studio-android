package dev.janis.tinypro.ui

import dev.janis.tinypro.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.stateDescription
import dev.janis.tinypro.AppViewModel
import dev.janis.tinypro.ReaderPhase
import dev.janis.tinypro.UiState
import dev.janis.tinypro.device.TagCatalog
import dev.janis.tinypro.device.TagInfo

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(s: UiState, vm: AppViewModel, onOpenSlots: () -> Unit, onOpenKeyRecovery: () -> Unit) {
    val idle = s.busy == null
    var choosing by remember { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }

    // Do not keep polling the reader after leaving this screen.
    DisposableEffect(Unit) { onDispose { vm.stopReaderAutoScan() } }

    val expandedState = if (advanced) stringResource(R.string.common_expanded) else stringResource(R.string.common_collapsed)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (s.keyRecoveryActive) {
            KeyDetectionBanner(s, vm, onOpenKeyRecovery)
        } else if (s.keyRecoveryKeys.isNotEmpty()) {
            KeyRecoveryResultBanner(s, onOpenKeyRecovery)
        }
        Box {
            val tag = s.readerTag
            when (s.readerPhase) {
                ReaderPhase.Idle, ReaderPhase.Preparing -> IdleHero(s, vm)
                ReaderPhase.Scanning -> ScanningHero(s, vm)
                else -> if (tag != null) ResultHero(s, vm, tag, onCopy = { choosing = true }, onOpenSlots = onOpenSlots)
                else IdleHero(s, vm)
            }
        }

        Section(
            stringResource(R.string.reader_advanced_tools),
            modifier = Modifier.toggleable(advanced, role = Role.Button, onValueChange = { advanced = it })
                .semantics { stateDescription = expandedState },
            trailing = {
                Icon(if (advanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
            },
        ) {
            if (!advanced) {
                Text(
                    stringResource(R.string.reader_advanced_tools_summary),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                AdvancedTools(s, vm, idle, onOpenKeyRecovery)
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (choosing) s.readerTag?.let { tag -> CopyDialog(s, tag, onDismiss = { choosing = false }) { slot, full -> choosing = false; vm.cloneReaderTag(slot, full) } }
}

@Composable
private fun HeroCard(border: Boolean = false, error: Boolean = false, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        border = if (border) BorderStroke(1.5.dp, Accent) else null,
    ) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() } }
}

@Composable
private fun IdleHero(s: UiState, vm: AppViewModel) {
    val preparing = s.readerPhase == ReaderPhase.Preparing
    val inReaderSlot = s.activeSlot == AppViewModel.READER_SLOT
    HeroCard {
        Icon(Icons.Filled.Nfc, null, tint = Accent, modifier = Modifier.size(48.dp))
        Text(stringResource(R.string.reader_idle_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.reader_idle_body),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = vm::startReading, enabled = s.busy == null && !preparing && !s.keyRecoveryActive, modifier = Modifier.heightIn(min = 48.dp)) {
            if (preparing) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.reader_preparing))
            } else Text(stringResource(R.string.reader_start_reading))
        }
        if (inReaderSlot) BackToSlot(s, vm)
    }
}

@Composable
private fun BackToSlot(s: UiState, vm: AppViewModel) {
    OutlinedButton(onClick = vm::leaveReaderSlot, enabled = s.busy == null) {
        Text(stringResource(R.string.slots_act_as_slot_again, vm.lastCardSlotNumber))
    }
}

@Composable
private fun ScanningHero(s: UiState, vm: AppViewModel) {
    HeroCard {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(56.dp), color = Accent, strokeWidth = 3.dp)
            Icon(Icons.Filled.Nfc, null, tint = Accent, modifier = Modifier.size(28.dp))
        }
        Text(stringResource(R.string.reader_scanning_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.reader_scanning_body),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (s.readerKeepWatching) Text(
            stringResource(R.string.reader_scanning_keep_watching),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (s.readerStatus.isNotBlank()) Text(s.readerStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = vm::stopReading, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.connect_stop)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultHero(s: UiState, vm: AppViewModel, tag: TagInfo, onCopy: () -> Unit, onOpenSlots: () -> Unit) {
    val kind = TagCatalog.describe(tag)
    val why = TagCatalog.whyNotClonable(tag)
    val clipboard = LocalClipboardManager.current
    val target = s.copyTarget
    val phase = s.readerPhase
    val isMine = tag.uid.isNotBlank() && tag.uid.equals(s.knownTagUid, ignoreCase = true)

    HeroCard(border = phase == ReaderPhase.Read || phase == ReaderPhase.Copied, error = phase == ReaderPhase.CopyFailed) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (icon, title) = when (phase) {
                ReaderPhase.Copied -> Icons.Filled.CheckCircle to stringResource(R.string.reader_result_copied_title, target ?: 0)
                ReaderPhase.CopyFailed -> Icons.Filled.ErrorOutline to stringResource(R.string.reader_result_copy_failed_title)
                ReaderPhase.Copying -> Icons.Filled.Nfc to stringResource(R.string.reader_result_copying_title, target ?: 0)
                else -> Icons.Filled.CheckCircle to stringResource(R.string.reader_result_read_title)
            }
            Icon(icon, null, tint = if (phase == ReaderPhase.CopyFailed) MaterialTheme.colorScheme.error else Accent)
            Spacer(Modifier.width(8.dp))
            // Only the title is announced on change, not the whole card.
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Spacer(Modifier.weight(1f))
            if (isMine) Text(stringResource(R.string.reader_your_card_badge), style = MaterialTheme.typography.labelMedium, color = Accent)
        }
        Text(kind.name, style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f)) {
                Text(tag.uid.ifBlank { "—" }, fontFamily = Mono, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            IconButton(onClick = { clipboard.setText(AnnotatedString(tag.uid)) }) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.reader_copy_uid)) }
        }
        Text(
            stringResource(R.string.reader_atqa_sak, TagCatalog.atqaDisplay(tag.atqa), tag.sak.ifBlank { "—" }),
            style = MaterialTheme.typography.bodySmall, fontFamily = Mono, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when (phase) {
            ReaderPhase.Copying -> {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
                Text(stringResource(R.string.reader_copying_keep_card), style = MaterialTheme.typography.bodyMedium)
            }
            ReaderPhase.Copied -> {
                Text(
                    if (kind.family == TagCatalog.Family.CLASSIC) stringResource(R.string.reader_copied_body_classic)
                    else stringResource(R.string.reader_copied_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = onOpenSlots) { Text(stringResource(R.string.reader_view_slot, target ?: 0)) }
                    OutlinedButton(onClick = vm::startReading, enabled = s.busy == null) { Text(stringResource(R.string.reader_read_another)) }
                }
            }
            ReaderPhase.CopyFailed -> {
                Text(stringResource(R.string.reader_copy_failed_body, s.copyError ?: stringResource(R.string.error_generic), target ?: 0), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = onCopy, enabled = s.busy == null) { Text(stringResource(R.string.reader_try_again)) }
                    TextButton(onClick = vm::startReading, enabled = s.busy == null) { Text(stringResource(R.string.reader_read_another)) }
                }
            }
            else -> {
                if (why == null) {
                    Text(
                        if (kind.family == TagCatalog.Family.CLASSIC)
                            stringResource(R.string.reader_can_copy_classic)
                        else stringResource(R.string.reader_can_copy),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (why == null) Button(onClick = onCopy, enabled = s.busy == null) { Text(stringResource(R.string.reader_copy_to_slot)) }
                    OutlinedButton(onClick = vm::startReading, enabled = s.busy == null) { Text(stringResource(R.string.reader_read_another)) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!isMine && !TagCatalog.isRandomUid(tag)) TextButton(onClick = vm::rememberReaderTag, enabled = s.busy == null) { Text(stringResource(R.string.reader_remember_card)) }
                    if (s.activeSlot == AppViewModel.READER_SLOT) BackToSlot(s, vm)
                }
            }
        }
    }
}

@Composable
private fun KeyDetectionBanner(s: UiState, vm: AppViewModel, onOpen: () -> Unit) {
    val slot = s.keyRecoverySlot ?: return
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Nfc, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.keyrecovery_active_banner, slot),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            s.keyRecoveryStatus.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpen, enabled = s.busy == null) { Text(stringResource(R.string.keyrecovery_open_active)) }
                OutlinedButton(
                    onClick = { onOpen(); vm.finishKeyDetection() },
                    enabled = s.busy == null,
                ) { Text(stringResource(R.string.keyrecovery_finish)) }
            }
        }
    }
}

@Composable
private fun KeyRecoveryResultBanner(s: UiState, onOpen: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.keyrecovery_status_done, s.keyRecoveryKeys.size),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpen) { Text(stringResource(R.string.keyrecovery_open_active)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvancedTools(s: UiState, vm: AppViewModel, idle: Boolean, onOpenKeyRecovery: () -> Unit) {
    val readerMode = vm.isReaderActive(s)
    val manual = idle && readerMode && !s.readerAutoScan
    SwitchRow(
        stringResource(R.string.reader_keep_watching),
        s.readerKeepWatching,
        enabled = !s.readerAutoScan,
        hint = stringResource(R.string.reader_keep_watching_hint),
    ) { vm.setKeepWatching(it) }
    if (!manual) Text(
        if (s.readerAutoScan) stringResource(R.string.reader_tools_stop_first) else stringResource(R.string.reader_tools_start_first),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.readerCommand("IDENTIFY") }, enabled = manual) { Text(stringResource(R.string.reader_identify_once)) }
        OutlinedButton(onClick = { vm.readerCommand("DUMP_MFU") }, enabled = manual) { Text(stringResource(R.string.reader_dump_mfu)) }
        OutlinedButton(onClick = { vm.readerCommand("AUTOCALIBRATE") }, enabled = manual) { Text(stringResource(R.string.reader_calibrate)) }
    }
    s.lastReaderDump?.let { dump ->
        OutlinedButton(onClick = vm::saveReaderDump, enabled = idle && !s.readerAutoScan) { Text(pluralStringResource(R.plurals.reader_save_memory, dump.size, dump.size)) }
    }
    s.knownTagUid?.let { uid ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (s.knownTagType.isNotBlank()) stringResource(R.string.reader_remembered_card_with_type, uid, s.knownTagType)
                else stringResource(R.string.reader_remembered_card, uid),
                style = MaterialTheme.typography.bodySmall, fontFamily = Mono, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = vm::forgetReaderTag) { Text(stringResource(R.string.connect_forget)) }
        }
    }
    Text(stringResource(R.string.keyrecovery_summary), style = MaterialTheme.typography.titleSmall)
    OutlinedButton(onClick = onOpenKeyRecovery, enabled = idle, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(if (s.keyRecoveryActive) R.string.keyrecovery_open_active else R.string.keyrecovery_open))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.reader_command_log), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = vm::clearReaderOutput) { Text(stringResource(R.string.common_clear)) }
    }
    SelectionContainer { Text(s.readerOutput.ifBlank { "—" }, fontFamily = Mono, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun CopyDialog(s: UiState, tag: TagInfo, onDismiss: () -> Unit, onCopy: (slot: Int, full: Boolean) -> Unit) {
    val isMfu = TagCatalog.describe(tag).family == TagCatalog.Family.ULTRALIGHT
    val ordered = s.slots.sortedBy { if (it.config.trim() == "NONE") 0 else 1 }
    var selected by remember { mutableStateOf(ordered.firstOrNull { it.config.trim() == "NONE" }?.index) }
    var full by remember { mutableStateOf(false) }
    val tagUid = tag.uid.filter { it.isLetterOrDigit() }.uppercase()
    val sameCard = ordered.firstOrNull { tagUid.isNotEmpty() && it.uid.filter { c -> c.isLetterOrDigit() }.uppercase() == tagUid }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_copy_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.reader_copy_dialog_body), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.reader_copy_dialog_legal), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                sameCard?.let {
                    Text(
                        stringResource(R.string.reader_copy_dialog_same_card, it.index),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (isMfu) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(selected = !full, onClick = { full = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.reader_copy_uid_only)) }
                        SegmentedButton(selected = full, onClick = { full = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.reader_copy_uid_memory)) }
                    }
                }
                if (ordered.isEmpty()) {
                    Text(stringResource(R.string.reader_copy_slots_not_loaded), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(ordered, key = { it.index }) { slot ->
                        val empty = slot.config.trim() == "NONE"
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .selectable(selected = selected == slot.index, role = Role.RadioButton) { selected = slot.index },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == slot.index, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(stringResource(R.string.reader_copy_slot_item, slot.index, TagCatalog.label(slot.config)), style = MaterialTheme.typography.bodyLarge)
                                if (slot == sameCard) Text(
                                    stringResource(R.string.reader_copy_slot_already, slot.uid),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                                ) else if (!empty) Text(
                                    if (slot.uid.isNotBlank()) stringResource(R.string.reader_copy_slot_uid_replaced, slot.uid) else stringResource(R.string.reader_copy_slot_replaced),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { selected?.let { onCopy(it, full) } }, enabled = selected != null && s.busy == null) {
                Text(selected?.let { stringResource(R.string.reader_copy_to_slot_n, it) } ?: stringResource(R.string.reader_pick_slot))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
