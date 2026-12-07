package dev.janis.tinypro.ui

import dev.janis.tinypro.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.janis.tinypro.AppViewModel
import dev.janis.tinypro.UiState
import dev.janis.tinypro.device.TagCatalog

@Composable
fun KeyRecoveryScreen(s: UiState, vm: AppViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.keyrecovery_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.keyrecovery_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.keyrecovery_legal),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.error,
        )

        when {
            s.keyRecoveryActive -> ActiveDetectionCard(s, vm)
            s.keyRecoveryKeys.isNotEmpty() -> KeyResultsCard(s, vm)
            else -> KeySetupCard(s, vm)
        }

        Text(
            stringResource(R.string.keyrecovery_requirements),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.keyrecovery_no_internet),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun KeySetupCard(s: UiState, vm: AppViewModel) {
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(s.slots, s.configs) {
        if (selected == null || s.slots.none { it.index == selected && isUsableUid(it.uid, it.uidSize, it.memSize, s.configs) }) {
            selected = s.slots.firstOrNull {
                it.index == s.activeSlot && isUsableUid(it.uid, it.uidSize, it.memSize, s.configs)
            }?.index
                ?: s.slots.firstOrNull { isUsableUid(it.uid, it.uidSize, it.memSize, s.configs) }?.index
        }
    }

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.keyrecovery_choose_slot), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.keyrecovery_choose_slot_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (s.slots.isEmpty()) {
                Text(
                    stringResource(R.string.reader_copy_slots_not_loaded),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(s.slots, key = { it.index }) { slot ->
                        val usable = isUsableUid(slot.uid, slot.uidSize, slot.memSize, s.configs)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .selectable(selected = selected == slot.index, enabled = usable, role = Role.RadioButton) {
                                    selected = slot.index
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == slot.index, onClick = null, enabled = usable)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.reader_copy_slot_item, slot.index, TagCatalog.label(slot.config)),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (usable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    when {
                                        slot.uid.isBlank() -> stringResource(R.string.keyrecovery_slot_no_uid)
                                        !usable -> stringResource(R.string.keyrecovery_slot_uid_not_supported, slot.uid)
                                        else -> stringResource(R.string.keyrecovery_slot_uid, slot.uid)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = Mono,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (s.slots.none { isUsableUid(it.uid, it.uidSize, it.memSize, s.configs) }) Text(
                    stringResource(R.string.keyrecovery_no_valid_slot),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            selected?.let { slot ->
                Text(
                    stringResource(R.string.keyrecovery_slot_warning, slot),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val selectedSlot = s.slots.firstOrNull { it.index == slot }
                if (selectedSlot != null) Text(
                    stringResource(
                        if (selectedSlot.sakMode == "1") R.string.keyrecovery_sakmode_stored
                        else R.string.keyrecovery_sakmode_standard,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            s.keyRecoveryStatus.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            if (s.keyRecoveryAttempts > 0) Text(
                stringResource(R.string.keyrecovery_attempts, s.keyRecoveryAttempts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (s.keyRecoveryNested > 0) Text(
                stringResource(R.string.keyrecovery_nested, s.keyRecoveryNested),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            s.keyRecoveryError?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = { selected?.let(vm::startKeyDetection) },
                enabled = s.busy == null && selected != null,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.keyrecovery_start)) }
            Text(
                stringResource(R.string.keyrecovery_need_uid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun isUsableUid(uid: String, uidSize: Int, memSize: Int, configs: List<String>): Boolean {
    val h = uid.filter { it.isLetterOrDigit() }.uppercase()
    val size = uidSize.takeIf { it == 4 || it == 7 }
        ?: when (h.length) { 8 -> 4; 14 -> 7; else -> 0 }
    if (size == 0 || h.length != size * 2) return false
    if (h.any { it !in '0'..'9' && it !in 'A'..'F' }) return false
    val config = dev.janis.tinypro.device.MifareDump.detectionConfig(memSize, size) ?: return false
    return configs.isEmpty() || config in configs
}

@Composable
private fun ActiveDetectionCard(s: UiState, vm: AppViewModel) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Nfc, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.keyrecovery_active_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                stringResource(R.string.keyrecovery_active_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            s.keyRecoveryStatus.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            if (s.keyRecoveryAttempts > 0) Text(
                stringResource(R.string.keyrecovery_attempts, s.keyRecoveryAttempts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            if (s.keyRecoveryNested > 0) Text(
                stringResource(R.string.keyrecovery_nested, s.keyRecoveryNested),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            s.keyRecoveryError?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = vm::finishKeyDetection,
                    enabled = s.busy == null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.keyrecovery_finish)) }
                OutlinedButton(
                    onClick = vm::cancelKeyDetection,
                    enabled = s.busy == null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.keyrecovery_cancel)) }
            }
        }
    }
}

@Composable
private fun KeyResultsCard(s: UiState, vm: AppViewModel) {
    val clipboard = LocalClipboardManager.current
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.keyrecovery_results_title), style = MaterialTheme.typography.titleMedium)
            s.keyRecoveryStatus.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            s.keyRecoveryFullUid?.let {
                Text(
                    stringResource(R.string.keyrecovery_card_uid, it),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = Mono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (s.keyRecoveryAttempts > 0) Text(
                stringResource(R.string.keyrecovery_attempts, s.keyRecoveryAttempts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            s.keyRecoveryError?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(s.keyRecoveryKeys, key = { "${it.uid}-${it.block}-${it.keyType}" }) { key ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.keyrecovery_result_item, key.uidHex, key.sector, key.keyType.toString()),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SelectionContainer {
                                Text(key.keyHex, fontFamily = Mono, fontSize = 18.sp, letterSpacing = 1.sp)
                            }
                        }
                        IconButton(onClick = { clipboard.setText(AnnotatedString(key.keyHex)) }) {
                            Icon(Icons.Filled.ContentCopy, stringResource(R.string.keyrecovery_copy_key))
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        clipboard.setText(
                            AnnotatedString(
                                s.keyRecoveryKeys.joinToString("\n") {
                                    "Card UID ${s.keyRecoveryFullUid ?: it.uidHex} Auth UID ${it.uidHex} " +
                                        "Sector ${it.sector} Key ${it.keyType}: ${it.keyHex}"
                                },
                            ),
                        )
                    },
                    enabled = s.keyRecoveryKeys.isNotEmpty(),
                ) { Text(stringResource(R.string.keyrecovery_copy_all)) }
                TextButton(onClick = vm::resetKeyRecovery) { Text(stringResource(R.string.keyrecovery_start_over)) }
            }
        }
    }
}
