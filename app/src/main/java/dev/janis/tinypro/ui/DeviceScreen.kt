package dev.janis.tinypro.ui

import dev.janis.tinypro.R
import android.content.Context
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import dev.janis.tinypro.AppViewModel
import dev.janis.tinypro.UiState

// On the Tiny Pro, A is the left button and B is the right button.
private val buttonLabels = mapOf(
    "LBUTTON" to R.string.settings_button_a_press, "LBUTTON_LONG" to R.string.settings_button_a_hold,
    "RBUTTON" to R.string.settings_button_b_press, "RBUTTON_LONG" to R.string.settings_button_b_hold,
)
private val ledLabels = mapOf("LEDGREEN" to R.string.settings_led_green, "LEDRED" to R.string.settings_led_red)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceScreen(s: UiState, vm: AppViewModel, onOpenTerminal: () -> Unit) {
    val idle = s.busy == null
    val ctx = LocalContext.current
    var pendingLog by remember { mutableStateOf<ByteArray?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var showCardHelp by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    val saveLog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val data = pendingLog
        if (uri != null && data != null) vm.writeBytes(uri, data)
        pendingLog = null
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Section(stringResource(R.string.settings_section_status)) {
            KeyValue(stringResource(R.string.settings_firmware), firmwareName(s.version))
            KeyValue(stringResource(R.string.settings_connection), s.deviceName.replace("BLE", stringResource(R.string.app_status_bluetooth)))
            KeyValue(
                stringResource(R.string.settings_battery),
                when {
                    s.batteryMv == null -> "—"
                    s.batteryMv >= AppViewModel.USB_POWER_MV -> stringResource(R.string.settings_battery_charging)
                    s.batteryPct != null -> stringResource(R.string.settings_battery_pct_mv, s.batteryPct, s.batteryMv)
                    else -> stringResource(R.string.settings_battery_mv, s.batteryMv)
                },
            )
            KeyValue(stringResource(R.string.settings_reader_nearby), s.rssi.filter(Char::isDigit).toIntOrNull()?.let { if (it > 100) stringResource(R.string.common_yes) else stringResource(R.string.common_no) } ?: "—")
            KeyValue(stringResource(R.string.settings_active_slot), when {
                s.activeSlot == AppViewModel.READER_SLOT -> stringResource(R.string.settings_active_slot_reader)
                s.activeSlot > 0 -> "${s.activeSlot}"
                else -> "—"
            })
            KeyValue(stringResource(R.string.settings_log_memory), s.logMem.trim().substringBefore(" ").toIntOrNull()?.let { stringResource(R.string.settings_log_memory_free, it / 1024f) } ?: s.logMem.ifBlank { "—" })
        }

        Section(stringResource(R.string.settings_section_buttons)) {
            Text(stringResource(R.string.settings_buttons_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AppViewModel.BUTTONS.forEach { b ->
                Dropdown(buttonLabels[b]?.let { stringResource(it) } ?: b, s.buttons[b].orEmpty(), s.buttonActions, enabled = idle, display = { buttonActionName(ctx, it) }) { vm.setGlobal(b, it) }
            }
        }

        Section(stringResource(R.string.settings_section_leds)) {
            SwitchRow(
                stringResource(R.string.settings_led_mode), s.ledMode.trim() == "1", enabled = idle,
                hint = stringResource(R.string.settings_led_mode_hint),
            ) {
                vm.setGlobal("LEDMODE", if (it) "1" else "0")
            }
            if (s.ledMode.trim() != "1") AppViewModel.LEDS.forEach { l ->
                Dropdown(ledLabels[l]?.let { stringResource(it) } ?: l, s.leds[l].orEmpty(), s.ledFunctions, enabled = idle, display = { ledFunctionName(ctx, it) }) { vm.setGlobal(l, it) }
            }
        }

        Section(stringResource(R.string.settings_section_antenna)) {
            SwitchRow(stringResource(R.string.settings_reader_field), s.field, enabled = idle, hint = stringResource(R.string.settings_reader_field_hint)) {
                vm.setGlobal("FIELD", if (it) "1" else "0")
            }
            var thr by remember(s.threshold) { mutableFloatStateOf(s.threshold.toFloat()) }
            Text(stringResource(R.string.settings_threshold_value, thr.toInt()))
            Text(stringResource(R.string.settings_threshold_hint),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val thresholdA11y = stringResource(R.string.settings_threshold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { thr = (thr - 10).coerceAtLeast(0f); vm.setGlobal("THRESHOLD", thr.toInt().toString()) }, enabled = idle) {
                    Icon(Icons.Filled.Remove, stringResource(R.string.settings_threshold_lower))
                }
                Slider(value = thr, onValueChange = { thr = it }, valueRange = 0f..4095f, enabled = idle,
                    modifier = Modifier.weight(1f).semantics { contentDescription = thresholdA11y },
                    onValueChangeFinished = { vm.setGlobal("THRESHOLD", thr.toInt().toString()) })
                IconButton(onClick = { thr = (thr + 10).coerceAtMost(4095f); vm.setGlobal("THRESHOLD", thr.toInt().toString()) }, enabled = idle) {
                    Icon(Icons.Filled.Add, stringResource(R.string.settings_threshold_raise))
                }
            }
        }

        if (s.uidMode.trim() == "0" || s.uidMode.trim() == "1") {
            Section(stringResource(R.string.settings_section_classic)) {
                SwitchRow(
                    stringResource(R.string.settings_uidmode),
                    s.uidMode.trim() == "1",
                    enabled = idle,
                    hint = stringResource(R.string.settings_uidmode_hint),
                ) {
                    vm.setGlobal("UIDMODE", if (it) "1" else "0")
                }
                Text(
                    stringResource(R.string.settings_uidmode_note),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { showCardHelp = true }) { Text(stringResource(R.string.settings_what_is_this)) }
            }
        }

        val logSaving = stringResource(R.string.settings_log_saving)
        val logSaved = stringResource(R.string.settings_log_saved)
        val logClearTitle = stringResource(R.string.settings_log_clear_title)
        val logClearBody = stringResource(R.string.settings_log_clear_body)
        val logClearConfirm = stringResource(R.string.settings_log_clear_confirm)
        val logClearing = stringResource(R.string.settings_log_clearing)
        val logCleared = stringResource(R.string.settings_log_cleared)
        Section(stringResource(R.string.settings_section_logging)) {
            Dropdown(stringResource(R.string.settings_log_mode), s.logMode, s.logModes, enabled = idle, display = { logModeName(ctx, it) }) { vm.setGlobal("LOGMODE", it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.downloadLog { pendingLog = it; saveLog.launch("chameleon_log_${AppViewModel.stamp()}.bin") } }, enabled = idle) { Text(stringResource(R.string.settings_log_export)) }
                OutlinedButton(onClick = { vm.simpleCommand("LOGSTORE", logSaving, logSaved) }, enabled = idle) { Text(stringResource(R.string.settings_log_save)) }
                OutlinedButton(onClick = {
                    confirm = Confirm(logClearTitle, logClearBody, logClearConfirm) { vm.simpleCommand("LOGCLEAR", logClearing, logCleared) }
                }, enabled = idle) { Text(stringResource(R.string.settings_log_clear)) }
            }
        }

        val rebootTitle = stringResource(R.string.settings_reboot_title)
        val rebootBody = stringResource(R.string.settings_reboot_body)
        val rebootConfirm = stringResource(R.string.settings_reboot_confirm)
        val rebooting = stringResource(R.string.settings_rebooting)
        val rebootDone = stringResource(R.string.settings_reboot_done)
        Section(stringResource(R.string.settings_section_device)) {
            Text(
                stringResource(R.string.settings_device_persist_note),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = {
                confirm = Confirm(rebootTitle, rebootBody, rebootConfirm) {
                    vm.simpleCommand("RESET", rebooting, rebootDone)
                }
            }, enabled = idle) { Text(stringResource(R.string.settings_reboot)) }
        }

        Section(stringResource(R.string.app_terminal_title)) {
            Text(stringResource(R.string.settings_terminal_hint),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onOpenTerminal) { Text(stringResource(R.string.settings_open_terminal)) }
        }
        Section(stringResource(R.string.settings_section_about)) {
            val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "—" }
            KeyValue(stringResource(R.string.settings_app_version), version)
            Text(
                stringResource(R.string.reader_copy_dialog_legal),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.settings_about_privacy),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.settings_about_not_affiliated),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { showLicenses = true }) { Text(stringResource(R.string.settings_licenses)) }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showLicenses) AlertDialog(
        onDismissRequest = { showLicenses = false },
        title = { Text(stringResource(R.string.settings_licenses)) },
        text = {
            Text(
                stringResource(R.string.settings_licenses_body),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = { TextButton(onClick = { showLicenses = false }) { Text(stringResource(R.string.common_close)) } },
    )

    confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(c.title) },
            text = { Text(c.body) },
            confirmButton = { TextButton(onClick = { confirm = null; c.action() }) { Text(c.label) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    if (showCardHelp) CardSettingsHelp { showCardHelp = false }
}

private class Confirm(val title: String, val body: String, val label: String, val action: () -> Unit)

private fun buttonActionName(ctx: Context, v: String) = when (v.trim()) {
    "NONE" -> ctx.getString(R.string.button_action_none)
    "UID_RANDOM" -> ctx.getString(R.string.button_action_uid_random)
    "UID_LEFT_INCREMENT" -> ctx.getString(R.string.button_action_uid_left_increment)
    "UID_RIGHT_INCREMENT" -> ctx.getString(R.string.button_action_uid_right_increment)
    "UID_LEFT_DECREMENT" -> ctx.getString(R.string.button_action_uid_left_decrement)
    "UID_RIGHT_DECREMENT" -> ctx.getString(R.string.button_action_uid_right_decrement)
    "CYCLE_SETTINGS" -> ctx.getString(R.string.button_action_cycle_settings)
    "CYCLE_SETTINGS_DEC" -> ctx.getString(R.string.button_action_cycle_settings_dec)
    "STORE_MEM" -> ctx.getString(R.string.button_action_store_mem)
    "RECALL_MEM" -> ctx.getString(R.string.button_action_recall_mem)
    "TOGGLE_FIELD" -> ctx.getString(R.string.button_action_toggle_field)
    "STORE_LOG" -> ctx.getString(R.string.button_action_store_log)
    "CLEAR_LOG" -> ctx.getString(R.string.button_action_clear_log)
    "CLONE" -> ctx.getString(R.string.button_action_clone)
    "CLONE_MFU" -> ctx.getString(R.string.button_action_clone_mfu)
    else -> v
}

private fun ledFunctionName(ctx: Context, v: String) = when (v.trim()) {
    "NONE" -> ctx.getString(R.string.led_function_none)
    "POWERED" -> ctx.getString(R.string.led_function_powered)
    "TERMINAL_CONN" -> ctx.getString(R.string.led_function_terminal_conn)
    "TERMINAL_RXTX" -> ctx.getString(R.string.led_function_terminal_rxtx)
    "SETTING_CHANGE" -> ctx.getString(R.string.led_function_setting_change)
    "MEMORY_STORED" -> ctx.getString(R.string.led_function_memory_stored)
    "MEMORY_CHANGED" -> ctx.getString(R.string.led_function_memory_changed)
    "CODEC_RX" -> ctx.getString(R.string.led_function_codec_rx)
    "CODEC_TX" -> ctx.getString(R.string.led_function_codec_tx)
    "FIELD_DETECTED" -> ctx.getString(R.string.led_function_field_detected)
    "LOGMEM_FULL" -> ctx.getString(R.string.led_function_logmem_full)
    else -> v
}

private fun logModeName(ctx: Context, v: String) = when (v.trim()) {
    "OFF" -> ctx.getString(R.string.log_mode_off)
    "MEMORY" -> ctx.getString(R.string.log_mode_memory)
    "LIVE" -> ctx.getString(R.string.log_mode_live)
    else -> v
}

/** "ChameleonMini RevG compiled at 260830 21:13:57(f524d97) using …" -> "RevG · f524d97 · built 2026-08-30". */
@Composable
private fun firmwareName(v: String): String {
    val m = Regex("""(Rev\w+).*?compiled at (\d{2})(\d{2})(\d{2})[^(]*\((\w+)\)""").find(v)
        ?: return v.substringBefore(" using").ifBlank { "—" }
    val (rev, yy, mm, dd, commit) = m.destructured
    return stringResource(R.string.settings_firmware_summary, rev, commit, "20$yy-$mm-$dd")
}
