package dev.janis.tinypro.ui

import dev.janis.tinypro.R
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.SignalCellularAlt1Bar
import androidx.compose.material.icons.filled.SignalCellularAlt2Bar
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import dev.janis.tinypro.AppViewModel
import dev.janis.tinypro.Conn
import dev.janis.tinypro.UiState
import dev.janis.tinypro.transport.PairStep

private data class Tab(@StringRes val title: Int, val icon: ImageVector)
private val tabs = listOf(
    Tab(R.string.tab_slots, Icons.Filled.ViewModule),
    Tab(R.string.tab_reader, Icons.Filled.Nfc),
    Tab(R.string.tab_library, Icons.Filled.Folder),
    Tab(R.string.tab_settings, Icons.Filled.Tune),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: AppViewModel, requestBlePermission: () -> Unit, requestBluetoothOn: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var terminal by rememberSaveable { mutableStateOf(false) }
    var keyRecovery by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(stringResource(R.string.app_name))
                            Text(
                                when (s.conn) {
                                    Conn.Connected -> buildString {
                                        append(if (s.deviceName.startsWith("BLE")) stringResource(R.string.app_status_bluetooth) else stringResource(R.string.app_status_usb))
                                        if (s.activeSlot == AppViewModel.READER_SLOT) append(stringResource(R.string.app_status_reader_mode))
                                        val mv = s.batteryMv
                                        if (mv != null) {
                                            if (mv >= AppViewModel.USB_POWER_MV) append(stringResource(R.string.app_status_charging))
                                            else s.batteryPct?.let { append(stringResource(R.string.app_status_battery, it)) }
                                        }
                                    }
                                    Conn.Connecting -> if (s.reconnectAttempt != null) stringResource(R.string.app_status_reconnecting) else stringResource(R.string.app_status_connecting)
                                    Conn.NeedPermission -> stringResource(R.string.app_status_waiting_usb_permission)
                                    Conn.Disconnected -> stringResource(R.string.app_status_not_connected)
                                },
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (s.conn == Conn.Connected) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        if (s.conn == Conn.Connected) {
                            IconButton(onClick = vm::refresh, enabled = s.busy == null) { Icon(Icons.Filled.Refresh, stringResource(R.string.app_refresh)) }
                        }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.app_more_options)) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.app_how_to_connect)) }, onClick = { menu = false; vm.showGuide(true) })
                                if (s.conn == Conn.Connected) DropdownMenuItem(
                                    text = { Text(stringResource(R.string.app_disconnect)) },
                                    leadingIcon = { Icon(Icons.Filled.LinkOff, null) },
                                    onClick = { menu = false; vm.userDisconnect() },
                                )
                            }
                        }
                    },
                )
                if (s.conn == Conn.Connected && s.busy != null) {
                    val p = s.progress
                    if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    // A plain refresh only needs the bar; long jobs (backup, copy, log) also say what they're doing.
                    if (s.scanningSlot != null) SlotScanDots(s.scanningSlot, AppViewModel.SLOT_COUNT, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    else s.busy?.takeIf { !s.readingDevice }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                    }
                }
            }
        },
        bottomBar = {
            if (s.conn == Conn.Connected) NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i; terminal = false }, icon = { Icon(t.icon, null) }, label = { Text(stringResource(t.title), style = MaterialTheme.typography.bodySmall) })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (s.conn == Conn.Connected && s.showGuide) PairingGuide(failed = false) { vm.showGuide(false) }
            if (s.conn != Conn.Connected) {
                ConnectScreen(s, vm, requestBlePermission, requestBluetoothOn)
            } else if (terminal) {
                BackHandler { terminal = false }
                Column(Modifier.fillMaxSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                        IconButton(onClick = { terminal = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.app_back_to_settings)) }
                        Text(stringResource(R.string.app_terminal_title), style = MaterialTheme.typography.titleMedium)
                    }
                    TerminalScreen(vm)
                }
            } else if (keyRecovery) {
                BackHandler { keyRecovery = false }
                Column(Modifier.fillMaxSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                        IconButton(onClick = { keyRecovery = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.app_back_to_settings)) }
                        Text(stringResource(R.string.keyrecovery_app_title), style = MaterialTheme.typography.titleMedium)
                    }
                    KeyRecoveryScreen(s, vm)
                }
            } else when (tab) {
                0 -> SlotsScreen(s, vm)
                1 -> ReaderScreen(s, vm, onOpenSlots = { tab = 0 }, onOpenKeyRecovery = { keyRecovery = true })
                2 -> DumpsScreen(s, vm)
                3 -> DeviceScreen(s, vm, onOpenTerminal = { terminal = true })
            }
        }
    }
}

@Composable
private fun ConnectScreen(s: UiState, vm: AppViewModel, requestBlePermission: () -> Unit, requestBluetoothOn: () -> Unit) {
    val pairingLive = s.pairing != null && s.pairing != PairStep.Failed
    if (s.showGuide && !pairingLive) PairingGuide(failed = s.pairing == PairStep.Failed) { vm.showGuide(false) }
    var showAll by remember { mutableStateOf(false) }
    val scan = {
        when {
            !vm.hasBlePermission() -> requestBlePermission()
            !vm.isBluetoothOn() -> requestBluetoothOn()
            s.bleScanning -> vm.stopBleScan()
            else -> vm.startBleScan()
        }
    }
    val devices = if (showAll) s.bleDevices else s.bleDevices.filter { it.likelyChameleon }
    val reconnecting = s.reconnectAttempt != null
    val status = when {
        pairingLive -> null
        s.conn == Conn.Connecting -> when {
            s.busy == null -> if (reconnecting) stringResource(R.string.connect_reconnecting_try, s.reconnectAttempt ?: 0, AppViewModel.RECONNECT_TRIES) else stringResource(R.string.app_status_connecting)
            s.readingDevice -> s.scanningSlot?.let { stringResource(R.string.connect_reading_slot, it, AppViewModel.SLOT_COUNT) } ?: stringResource(R.string.connect_reading)
            else -> "${s.busy}…"
        }
        s.bleScanning -> stringResource(R.string.connect_searching)
        reconnecting -> stringResource(R.string.connect_reconnecting_try, s.reconnectAttempt ?: 0, AppViewModel.RECONNECT_TRIES)
        else -> null
    }
    LazyColumn(Modifier.fillMaxSize()) {
        s.pairing?.let { step -> item { PairingCard(step) } }
        if (status != null) item {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(status, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
                    if (reconnecting && s.scanningSlot == null && s.busy == null) TextButton(onClick = vm::stopReconnect) { Text(stringResource(R.string.connect_stop)) }
                }
                if (s.scanningSlot != null) SlotScanDots(s.scanningSlot, AppViewModel.SLOT_COUNT, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
            }
        }
        // While a connection is in progress, show only the status: no buttons that can't be used.
        val inProgress = s.conn == Conn.Connecting || reconnecting
        if (!inProgress) {
        if (s.blePermissionDenied) item {
            val ctx = LocalContext.current
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.connect_ble_permission_off_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                    Text(stringResource(R.string.connect_ble_permission_off_body), color = MaterialTheme.colorScheme.onErrorContainer)
                    Button(onClick = {
                        ctx.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)),
                        )
                    }) { Text(stringResource(R.string.connect_open_settings)) }
                }
            }
        }
        item {
            Section(stringResource(R.string.connect_section_bluetooth)) {
                Text(
                    stringResource(R.string.connect_ble_intro),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                s.savedBle?.let { addr ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { vm.connectBle(addr) }, enabled = s.conn == Conn.Disconnected, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Icon(Icons.Filled.Bluetooth, null); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.connect_connect_saved, s.savedBleName ?: "Tiny"))
                        }
                        TextButton(onClick = vm::forgetBle) { Text(stringResource(R.string.connect_forget)) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val label = if (s.bleScanning) stringResource(R.string.connect_stop_scan) else stringResource(R.string.connect_scan)
                    if (s.savedBle == null) Button(onClick = scan, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Filled.BluetoothSearching, null); Spacer(Modifier.width(8.dp)); Text(label)
                    } else OutlinedButton(onClick = scan, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Filled.BluetoothSearching, null); Spacer(Modifier.width(8.dp)); Text(label)
                    }
                    TextButton(onClick = { vm.showGuide(true) }) { Text(stringResource(R.string.app_how_to_connect)) }
                }
                if (s.scanFoundNothing && !s.bleScanning) Text(
                    stringResource(R.string.connect_no_tiny_found),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (devices.isNotEmpty()) {
            item { Text(if (showAll) stringResource(R.string.connect_nearby_devices) else stringResource(R.string.connect_tinies_nearby), Modifier.padding(start = 20.dp, top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
            items(devices, key = { it.address }) { d ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = s.conn == Conn.Disconnected) { vm.connectBle(d.address) }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Bluetooth, null, tint = if (d.likelyChameleon) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name ?: stringResource(R.string.connect_unnamed), color = if (d.likelyChameleon) Accent else MaterialTheme.colorScheme.onSurface)
                        Text(if (d.likelyChameleon) stringResource(R.string.connect_tap_to_connect) else d.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(
                        when { d.rssi >= -60 -> Icons.Filled.SignalCellularAlt; d.rssi >= -80 -> Icons.Filled.SignalCellularAlt2Bar; else -> Icons.Filled.SignalCellularAlt1Bar },
                        stringResource(R.string.connect_signal), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp))
            }
        }
        if (s.bleDevices.isNotEmpty()) item {
            TextButton(onClick = { showAll = !showAll }, modifier = Modifier.padding(start = 8.dp)) {
                Text(if (showAll) stringResource(R.string.connect_show_only_tinies) else stringResource(R.string.connect_show_all_devices, s.bleDevices.size))
            }
        }
        item {
            Section(stringResource(R.string.connect_section_usb)) {
                Text(stringResource(R.string.connect_usb_intro),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = vm::connectUsb, enabled = s.conn == Conn.Disconnected) {
                    Icon(Icons.Filled.Usb, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.connect_usb))
                }
            }
        }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
