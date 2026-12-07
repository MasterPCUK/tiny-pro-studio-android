package dev.janis.tinypro.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.janis.tinypro.AppViewModel
import dev.janis.tinypro.R
import dev.janis.tinypro.UiState
import dev.janis.tinypro.device.DumpFile
import dev.janis.tinypro.device.NfcClassicReader
import java.util.concurrent.atomic.AtomicBoolean

private sealed interface NfcUi {
    data object Waiting : NfcUi
    data class Reading(val sector: Int, val total: Int) : NfcUi
    data class Saved(val file: DumpFile, val result: NfcClassicReader.Result) : NfcUi
    data class Failed(val error: NfcClassicReader.Error) : NfcUi
}

@Composable
fun NfcReadDialog(
    s: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onSaved: (DumpFile) -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val nfc = remember(context) { NfcAdapter.getDefaultAdapter(context) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val done = remember { AtomicBoolean(false) }
    var ui by remember { mutableStateOf<NfcUi>(NfcUi.Waiting) }

    val callback = remember {
        NfcAdapter.ReaderCallback { tag ->
            if (!done.compareAndSet(false, true)) return@ReaderCallback
            handler.post { ui = NfcUi.Reading(0, 0) }
            val result = NfcClassicReader.read(tag, s.keyRecoveryKeys) { sector, total ->
                handler.post { ui = NfcUi.Reading(sector, total) }
            }
            handler.post {
                if (result.error != null || result.dump == null) {
                    ui = NfcUi.Failed(result.error ?: NfcClassicReader.Error.READ_FAILED)
                } else {
                    vm.saveNfcDump(result) { file -> ui = NfcUi.Saved(file, result) }
                }
            }
        }
    }

    DisposableEffect(activity, nfc) {
        val enabled = activity != null && nfc != null && nfc.isEnabled
        if (enabled) {
            nfc.enableReaderMode(
                activity,
                callback,
                NfcAdapter.FLAG_READER_NFC_A or
                    NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
                    NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS,
                null,
            )
        }
        onDispose {
            if (activity != null) runCatching { nfc?.disableReaderMode(activity) }
        }
    }

    val retry = {
        done.set(false)
        ui = NfcUi.Waiting
    }

    AlertDialog(
        onDismissRequest = { if (ui !is NfcUi.Reading) onDismiss() },
        title = { Text(stringResource(R.string.nfc_read_title)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    nfc == null -> Text(stringResource(R.string.nfc_no_reader))
                    !nfc.isEnabled -> {
                        Text(stringResource(R.string.nfc_off))
                        TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                        }) { Text(stringResource(R.string.nfc_open_settings)) }
                    }
                    else -> when (val state = ui) {
                        NfcUi.Waiting -> Text(stringResource(R.string.nfc_hold_card))
                        is NfcUi.Reading -> {
                            Text(
                                if (state.total > 0) {
                                    stringResource(R.string.nfc_reading_sector, state.sector + 1, state.total)
                                } else {
                                    stringResource(R.string.nfc_connecting)
                                },
                            )
                            if (state.total > 0) {
                                LinearProgressIndicator(
                                    progress = { (state.sector + 1).toFloat() / state.total },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                        }
                        is NfcUi.Failed -> Text(
                            stringResource(nfcErrorText(state.error)),
                            color = MaterialTheme.colorScheme.error,
                        )
                        is NfcUi.Saved -> {
                            Text(stringResource(R.string.nfc_saved_file, state.file.name))
                            Text(stringResource(R.string.nfc_sector_summary, state.result.sectorsRead, state.result.sectorsTotal))
                            if (state.result.unreadSectors.isNotEmpty()) Text(
                                stringResource(R.string.nfc_unread_sectors, state.result.unreadSectors.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(R.string.nfc_saved_help),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                nfc == null || !nfc.isEnabled -> TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
                ui is NfcUi.Failed -> TextButton(onClick = retry) { Text(stringResource(R.string.nfc_try_again)) }
                ui is NfcUi.Saved -> TextButton(onClick = { onSaved((ui as NfcUi.Saved).file) }) {
                    Text(stringResource(R.string.nfc_load))
                }
                else -> TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
            }
        },
        dismissButton = {
            if (ui is NfcUi.Saved || ui is NfcUi.Failed) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
            }
        },
    )
}

private fun nfcErrorText(error: NfcClassicReader.Error): Int = when (error) {
    NfcClassicReader.Error.NOT_MIFARE_CLASSIC -> R.string.nfc_err_not_classic
    NfcClassicReader.Error.UNSUPPORTED_UID -> R.string.nfc_err_unsupported_uid
    NfcClassicReader.Error.UID_MISMATCH -> R.string.nfc_err_uid_mismatch
    NfcClassicReader.Error.UNSUPPORTED_SIZE -> R.string.nfc_err_unsupported
    NfcClassicReader.Error.CONNECT_FAILED -> R.string.nfc_err_connect
    NfcClassicReader.Error.READ_FAILED -> R.string.nfc_err_read
    NfcClassicReader.Error.NO_SECTORS -> R.string.nfc_err_no_sectors
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
