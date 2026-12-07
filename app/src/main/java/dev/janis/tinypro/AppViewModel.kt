package dev.janis.tinypro

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.pm.PackageManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.janis.tinypro.device.Chameleon
import dev.janis.tinypro.device.ChameleonException
import dev.janis.tinypro.device.DetectionLog
import dev.janis.tinypro.device.Dir
import dev.janis.tinypro.device.DumpFile
import dev.janis.tinypro.device.DumpStore
import dev.janis.tinypro.device.MifareDump
import dev.janis.tinypro.device.NfcClassicReader
import dev.janis.tinypro.device.RecoveredKey
import dev.janis.tinypro.device.TagInfo
import dev.janis.tinypro.device.TermLine
import dev.janis.tinypro.device.TagCatalog
import dev.janis.tinypro.transport.BleTransport
import dev.janis.tinypro.transport.PairStep
import dev.janis.tinypro.transport.Transport
import dev.janis.tinypro.usb.UsbCdc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Conn { Disconnected, NeedPermission, Connecting, Connected }

/** Reader tab flow: idle -> preparing -> scanning -> read -> copying -> copied / copy failed. */
enum class ReaderPhase { Idle, Preparing, Scanning, Read, Copying, Copied, CopyFailed }

data class BleDev(val address: String, val name: String?, val rssi: Int) {
    val likelyChameleon get() = name?.let { n -> listOf("chameleon", "tiny", "proxgrind", "rrg").any { n.contains(it, true) } } == true
}

data class SlotInfo(
    val index: Int,
    val config: String = "?",
    val uid: String = "",
    val atqa: String = "",
    val sak: String = "",
    val readOnly: Boolean = false,
    val memSize: Int = 0,
    val uidSize: Int = 0,
    val sakMode: String = "",
)

data class UiState(
    val conn: Conn = Conn.Disconnected,
    val deviceName: String = "",
    val version: String = "",
    val rssi: String = "",
    val batteryMv: Int? = null,
    val batteryPct: Int? = null,
    val uidMode: String = "",
    val systick: String = "",
    val activeSlot: Int = 0,
    val field: Boolean = false,
    val threshold: Int = 0,
    val timeout: String = "",
    val ledMode: String = "",
    val buttons: Map<String, String> = emptyMap(),
    val leds: Map<String, String> = emptyMap(),
    val logMode: String = "",
    val logMem: String = "",
    val slots: List<SlotInfo> = emptyList(),
    /** Slot being read during a full slot scan (1..8), or null when not scanning. */
    val scanningSlot: Int? = null,
    /** Auto-reconnect after a dropped Bluetooth link: attempt number (1..5), or null. */
    val reconnectAttempt: Int? = null,
    val configs: List<String> = emptyList(),
    val buttonActions: List<String> = emptyList(),
    val ledFunctions: List<String> = emptyList(),
    val logModes: List<String> = emptyList(),
    val busy: String? = null,
    /** True while the full device read after connecting/copying runs (busy label is not shown for it). */
    val readingDevice: Boolean = false,
    val progress: Float? = null,
    val dumps: List<DumpFile> = emptyList(),
    val readerOutput: String = "",
    val lastReaderDump: ByteArray? = null,
    val readerAutoScan: Boolean = false,
    val readerStatus: String = "",
    val readerTag: TagInfo? = null,
    val readerTagPresent: Boolean = false,
    /** MF_DETECTION is running on [keyRecoverySlot]; finish or cancel restores its config. */
    val keyRecoveryActive: Boolean = false,
    val keyRecoverySlot: Int? = null,
    val keyRecoveryOldConfig: String? = null,
    val keyRecoveryOldUid: String? = null,
    val keyRecoveryOldSakMode: String? = null,
    /** Full card UID for the current detection session (8 or 14 hex digits). */
    val keyRecoveryFullUid: String? = null,
    val keyRecoveryKeys: List<RecoveredKey> = emptyList(),
    val keyRecoveryError: String? = null,
    val keyRecoveryStatus: String = "",
    val keyRecoveryAttempts: Int = 0,
    val keyRecoveryNested: Int = 0,
    val knownTagUid: String? = null,
    val knownTagType: String = "",
    val bleScanning: Boolean = false,
    val bleDevices: List<BleDev> = emptyList(),
    val savedBle: String? = null,
    val savedBleName: String? = null,
    val pairing: PairStep? = null,
    val readerPhase: ReaderPhase = ReaderPhase.Idle,
    /** Keep polling after a read (alerts when the saved tag is placed) instead of stopping. */
    val readerKeepWatching: Boolean = false,
    val copyTarget: Int? = null,
    val copyError: String? = null,
    val showGuide: Boolean = false,
    val blePermissionDenied: Boolean = false,
    /** A scan ran to the end without finding anything that looks like a Tiny. */
    val scanFoundNothing: Boolean = false,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val usb = app.getSystemService(UsbManager::class.java)
    private val store = DumpStore(File(app.filesDir, "dumps"))

    private val _state = MutableStateFlow(UiState(dumps = store.list()))
    val state = _state.asStateFlow()
    private val _term = MutableStateFlow<List<TermLine>>(emptyList())
    val term = _term.asStateFlow()
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages = _messages.asSharedFlow()

    private var transport: Transport? = null
    private var dev: Chameleon? = null
    private var poller: Job? = null
    private var autoScanJob: Job? = null

    private val prefs = app.getSharedPreferences("tinypro", Context.MODE_PRIVATE)
    private val btManager = app.getSystemService(BluetoothManager::class.java)
    private var scanCallback: ScanCallback? = null
    private var scanJob: Job? = null
    private var userDisconnected = false
    private var reconnectJob: Job? = null
    /** Active slot before a slot scan that didn't finish (link dropped): put back on the next connect. */
    @Volatile private var interruptedScanSlot: Int? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                ACTION_PERMISSION -> {
                    if (i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) connectUsb()
                    else { toast(str(R.string.vm_usb_permission_denied)); _state.update { it.copy(conn = Conn.NeedPermission) } }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> if (_state.value.conn == Conn.Disconnected) connectUsb()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val d = i.usbDevice()
                    val cur = (transport as? UsbCdc)?.device
                    if (d != null && d.deviceName == cur?.deviceName) disconnect(str(R.string.vm_usb_detached))
                }
            }
        }
    }

    init {
        val f = IntentFilter().apply {
            addAction(ACTION_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(app, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        _state.update {
            it.copy(
                savedBle = prefs.getString(PREF_BLE_ADDR, null),
                savedBleName = prefs.getString(PREF_BLE_NAME, null),
                showGuide = !prefs.getBoolean(PREF_GUIDE_SEEN, false),
                knownTagUid = prefs.getString(PREF_KNOWN_TAG_UID, null),
                knownTagType = prefs.getString(PREF_KNOWN_TAG_TYPE, null).orEmpty(),
            )
        }
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterReceiver(receiver) }
        stopBleScan()
        disconnect(null)
    }

    // ------------------------------------------------------------- connection

    /** Called once permissions are settled: Bluetooth first (preferred), USB if plugged in. */
    fun autoConnect() {
        if (_state.value.conn != Conn.Disconnected && _state.value.conn != Conn.NeedPermission) return
        if (findUsbDevice() != null) { connectUsb(); return }
        val addr = _state.value.savedBle ?: return
        if (!hasBlePermission()) return
        // Never start the button-A pairing dance unprompted: only reconnect to a bonded Tiny.
        @SuppressLint("MissingPermission")
        val bond = runCatching { btManager?.adapter?.getRemoteDevice(addr)?.bondState }
        android.util.Log.i("TinyPro", "autoConnect $addr bond=$bond")
        if (bond.getOrNull() == BluetoothDevice.BOND_BONDED) connectBle(addr)
    }

    private fun findUsbDevice(): UsbDevice? = usb.deviceList.values.firstOrNull {
        (it.vendorId == 0x16D0 && it.productId == 0x04B2) ||
            (it.productName?.contains("Chameleon", ignoreCase = true) == true)
    }

    fun connectUsb() {
        if (_state.value.conn == Conn.Connected || _state.value.conn == Conn.Connecting) return
        val d = findUsbDevice() ?: run { toast(str(R.string.vm_no_chameleon_usb)); return }
        if (!usb.hasPermission(d)) {
            _state.update { it.copy(conn = Conn.NeedPermission) }
            val app = getApplication<Application>()
            val pi = PendingIntent.getBroadcast(
                app, 0, Intent(ACTION_PERMISSION).setPackage(app.packageName),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            usb.requestPermission(d, pi)
            return
        }
        startSession { withContext(Dispatchers.IO) { UsbCdc(usb, d).also { it.open() } } }
    }

    fun hasBlePermission(): Boolean {
        val app = getApplication<Application>()
        val perms = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        return perms.all { ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED }
    }

    @SuppressLint("MissingPermission")
    fun startBleScan() {
        if (!hasBlePermission()) { toast(str(R.string.vm_ble_permission_needed)); return }
        val adapter = btManager?.adapter
        if (adapter == null || !adapter.isEnabled) { toast(str(R.string.vm_turn_bluetooth_on)); return }
        val scanner = adapter.bluetoothLeScanner ?: return
        stopBleScan()
        _state.update { it.copy(bleScanning = true, bleDevices = emptyList(), scanFoundNothing = false, blePermissionDenied = false) }
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                val addr = result.device.address
                val dev = BleDev(addr, name, result.rssi)
                _state.update { s ->
                    val list = s.bleDevices.filterNot { it.address == addr } + dev
                    s.copy(bleDevices = list.sortedWith(compareByDescending<BleDev> { it.likelyChameleon }.thenByDescending { it.rssi }))
                }
            }
            override fun onScanFailed(errorCode: Int) { addTerm(TermLine(Dir.ERR, "BLE scan failed ($errorCode)")); toast(str(R.string.vm_ble_scan_failed)); _state.update { it.copy(bleScanning = false) } }
        }
        scanCallback = cb
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, cb)
        scanJob = viewModelScope.launch {
            delay(15000)
            stopBleScan()
            _state.update { s -> s.copy(scanFoundNothing = s.bleDevices.none { it.likelyChameleon }) }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBleScan() {
        scanJob?.cancel(); scanJob = null
        scanCallback?.let { cb -> runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(cb) } }
        scanCallback = null
        _state.update { it.copy(bleScanning = false) }
    }

    @SuppressLint("MissingPermission")
    fun connectBle(address: String) {
        if (_state.value.conn == Conn.Connected || _state.value.conn == Conn.Connecting) return
        if (!hasBlePermission()) { toast(str(R.string.vm_ble_permission_needed)); return }
        stopBleScan()
        val adapter = btManager?.adapter ?: run { toast(str(R.string.vm_no_ble_adapter)); return }
        val btDev = adapter.getRemoteDevice(address)
        startSession {
            BleTransport(getApplication(), btDev,
                onLost = { reason ->
                    viewModelScope.launch {
                        addTerm(TermLine(Dir.INFO, "Link lost: $reason"))
                        disconnect(null)
                        scheduleBleReconnect(address)
                    }
                },
                log = { addTerm(TermLine(Dir.INFO, it)) },
                onPairing = { step ->
                    _state.update { it.copy(pairing = step, showGuide = it.showGuide || step == PairStep.Failed) }
                },
            ).also { it.open() }.also { t ->
                val name = runCatching { btDev.name }.getOrNull() ?: address
                prefs.edit().putString(PREF_BLE_ADDR, address).putString(PREF_BLE_NAME, name).apply()
                _state.update { it.copy(savedBle = address, savedBleName = name) }
            }
        }
    }

    private fun scheduleBleReconnect(address: String) {
        if (userDisconnected) return
        reconnectJob?.cancel()
        reconnectJob = viewModelScope.launch {
            try {
                repeat(RECONNECT_TRIES) { attempt ->
                    _state.update { it.copy(reconnectAttempt = attempt + 1) }
                    delay(2000L * (attempt + 1))
                    if (_state.value.conn == Conn.Connected || userDisconnected) return@launch
                    if (_state.value.conn == Conn.Disconnected) connectBle(address)
                    delay(16000)
                    if (_state.value.conn == Conn.Connected) return@launch
                }
            } finally {
                _state.update { it.copy(reconnectAttempt = null) }
            }
        }
    }

    fun setBlePermissionDenied(denied: Boolean) = _state.update { it.copy(blePermissionDenied = denied) }

    fun isBluetoothOn(): Boolean = btManager?.adapter?.isEnabled == true

    fun showGuide(show: Boolean) {
        if (!show) prefs.edit().putBoolean(PREF_GUIDE_SEEN, true).apply()
        _state.update { it.copy(showGuide = show) }
    }

    fun forgetBle() {
        prefs.edit().remove(PREF_BLE_ADDR).remove(PREF_BLE_NAME).apply()
        _state.update { it.copy(savedBle = null, savedBleName = null) }
    }

    private fun startSession(open: suspend () -> Transport) {
        userDisconnected = false
        _state.update { it.copy(conn = Conn.Connecting, pairing = null) }
        viewModelScope.launch {
            try {
                val t = open()
                transport = t
                dev = Chameleon(t, ::addTerm)
                _state.update {
                    it.copy(
                        deviceName = t.label,
                        batteryMv = t.moduleInfo?.millivolts,
                        batteryPct = t.moduleInfo?.percent,
                    )
                }
                addTerm(TermLine(Dir.INFO, "Connected: ${t.label}"))
                delay(150)
                dev?.abortTransfer() // in case the device is stuck in an XMODEM transfer
                dev?.loadOptions()
                dev?.let { restoreReaderScanTimeoutOnConnect(it) }
                refreshAll()
                _state.update { it.copy(conn = Conn.Connected, pairing = null) }
                startPolling()
                // Connected while the app is in the background (e.g. a reconnect): start the countdown again.
                if (inBackground) onAppBackground()
            } catch (e: Exception) {
                addTerm(TermLine(Dir.ERR, "Connect failed: ${e.message}"))
                toast(
                    if (_state.value.pairing == PairStep.Failed) str(R.string.vm_pairing_failed)
                    else str(R.string.vm_connect_failed),
                )
                disconnect(null)
            }
        }
    }

    fun userDisconnect() { userDisconnected = true; reconnectJob?.cancel(); disconnect(null); addTerm(TermLine(Dir.INFO, "Disconnected")) }

    /** Stop the automatic reconnect after a dropped link. */
    fun stopReconnect() {
        userDisconnected = true
        reconnectJob?.cancel()
        if (_state.value.conn == Conn.Connecting) disconnect(null)
    }

    fun disconnect(reason: String?) {
        poller?.cancel(); poller = null
        stopReaderAutoScan()
        transport?.let { t -> Thread { runCatching { t.close() } }.start() }
        transport = null; dev = null
        _state.update { it.copy(conn = Conn.Disconnected, busy = null, readingDevice = false, progress = null) }
        reason?.let { addTerm(TermLine(Dir.INFO, it)); toast(it) }
    }

    // ------------------------------------------------------------- app in background

    private var inBackground = false
    private var backgroundJob: Job? = null
    private var reconnectOnForeground = false

    /**
     * The app left the screen. Polling stops at once; after [BACKGROUND_DISCONNECT_MS] the Bluetooth
     * link is dropped so the Tiny can sleep (a connected app kept it awake for hours). Never in the
     * middle of an operation, and never USB (the phone powers the Tiny then).
     */
    fun onAppBackground() {
        inBackground = true
        backgroundJob?.cancel()
        backgroundJob = viewModelScope.launch {
            delay(BACKGROUND_DISCONNECT_MS)
            while (_state.value.busy != null || _state.value.readingDevice || _state.value.conn == Conn.Connecting) delay(1000)
            if (reconnectJob?.isActive == true) {
                reconnectJob?.cancel()
                reconnectOnForeground = true
            }
            if (_state.value.conn == Conn.Connected && transport is BleTransport) {
                reconnectOnForeground = true
                disconnect(null)
                addTerm(TermLine(Dir.INFO, "App in background: Bluetooth disconnected to save the Tiny's battery"))
            }
        }
    }

    /** Back on screen: reconnect if the link was dropped for being in the background. */
    fun onAppForeground() {
        inBackground = false
        backgroundJob?.cancel(); backgroundJob = null
        if (reconnectOnForeground) {
            reconnectOnForeground = false
            autoConnect()
        }
    }

    private fun startPolling() {
        poller?.cancel()
        poller = viewModelScope.launch {
            while (isActive) {
                delay(5000)
                val d = dev ?: break
                if (_state.value.busy != null || inBackground || _state.value.keyRecoveryActive) continue
                runCatching {
                    // Background poll: keep it out of the terminal log.
                    val rssi = d.get("RSSI", trace = false).trim()
                    _state.update { it.copy(rssi = rssi) }
                }
            }
        }
    }

    // ------------------------------------------------------------- helpers

    private fun toast(msg: String) { _messages.tryEmit(msg) }

    private fun str(@StringRes id: Int, vararg args: Any): String =
        if (args.isEmpty()) getApplication<Application>().getString(id) else getApplication<Application>().getString(id, *args)

    private fun addTerm(line: TermLine) {
        android.util.Log.i("TinyPro", "${line.dir} ${line.text}")
        _term.update { (it + line).takeLast(2000) }
    }

    fun clearTerm() { _term.value = emptyList() }

    private fun op(label: String, block: suspend Chameleon.() -> Unit) {
        val d = dev ?: run { toast(str(R.string.vm_not_connected)); return }
        if (_state.value.busy != null) { toast(str(R.string.vm_busy)); return }
        viewModelScope.launch {
            _state.update { it.copy(busy = label) }
            try { d.block() }
            catch (e: Exception) {
                // Raw firmware detail goes to the terminal; the user gets plain words.
                addTerm(TermLine(Dir.ERR, "$label: ${e.message}"))
                toast((e as? UserFacing)?.message ?: str(R.string.vm_op_failed, label.removeSuffix("…"), humanError(e)))
            } finally { _state.update { it.copy(busy = null, progress = null) } }
        }
    }

    internal suspend fun Chameleon.loadOptions() {
        val configs = options("CONFIG")
        val btn = options("RBUTTON")
        val led = options("LEDGREEN")
        // LIVE log mode streams binary data over the terminal; keep it out of the UI.
        val logModes = options("LOGMODE").filter { it != "LIVE" }
        _state.update { it.copy(configs = configs, buttonActions = btn, ledFunctions = led, logModes = logModes) }
    }

    private suspend fun Chameleon.readSlot(index: Int): SlotInfo {
        val cfg = getOrNull("CONFIG") ?: "?"
        return SlotInfo(
            index = index,
            config = cfg,
            uid = getOrNull("UID").orEmpty().let { if (it.startsWith("NO UID")) "" else it },
            atqa = getOrNull("ATQA").orEmpty(),
            sak = getOrNull("SAK").orEmpty(),
            readOnly = getOrNull("READONLY") == "1",
            memSize = getOrNull("MEMSIZE")?.trim()?.toIntOrNull() ?: 0,
            uidSize = getOrNull("UIDSIZE")?.trim()?.toIntOrNull() ?: 0,
            sakMode = getOrNull("SAKMODE").orEmpty(),
        )
    }

    private suspend fun Chameleon.refreshDeviceInfo() {
        val buttons = BUTTONS.associateWith { getOrNull(it).orEmpty() }
        val leds = LEDS.associateWith { getOrNull(it).orEmpty() }
        _state.update {
            it.copy(
                version = getOrNull("VERSION").orEmpty(),
                rssi = getOrNull("RSSI")?.trim().orEmpty(),
                uidMode = getOrNull("UIDMODE").orEmpty(),
                systick = getOrNull("SYSTICK").orEmpty(),
                activeSlot = getOrNull("SETTING")?.trim()?.toIntOrNull() ?: 0,
                field = getOrNull("FIELD") == "1",
                threshold = getOrNull("THRESHOLD")?.trim()?.toIntOrNull() ?: 0,
                timeout = getOrNull("TIMEOUT").orEmpty(),
                ledMode = getOrNull("LEDMODE").orEmpty(),
                logMode = getOrNull("LOGMODE").orEmpty(),
                logMem = getOrNull("LOGMEM").orEmpty(),
                buttons = buttons,
                leds = leds,
            )
        }
    }

    /** Reads every slot by switching through them, then restores the active one. */
    private suspend fun Chameleon.scanSlots() {
        // A reconnect during key detection must not switch away from the
        // detection slot: that would stop logging and lose the session.
        if (_state.value.keyRecoveryActive) return
        interruptedScanSlot?.let { set("SETTING", it.toString()); interruptedScanSlot = null }
        val orig = get("SETTING").trim().toIntOrNull() ?: 1
        interruptedScanSlot = orig
        val list = mutableListOf<SlotInfo>()
        try {
            for (i in 1..SLOT_COUNT) {
                _state.update { it.copy(scanningSlot = i) }
                set("SETTING", i.toString())
                list += readSlot(i)
            }
        } finally {
            _state.update { it.copy(scanningSlot = null) }
            set("SETTING", orig.toString())
            interruptedScanSlot = null // only reached when the restore above went through
        }
        _state.update { it.copy(slots = list, activeSlot = orig) }
    }

    private suspend fun Chameleon.refreshActiveSlot() {
        val idx = get("SETTING").trim().toIntOrNull() ?: return
        // Hidden reader slot 9: not a card slot, keep it out of the slot list.
        if (idx > SLOT_COUNT) { _state.update { it.copy(activeSlot = idx) }; return }
        val info = readSlot(idx)
        _state.update { s ->
            val slots = if (s.slots.any { it.index == idx }) s.slots.map { if (it.index == idx) info else it } else s.slots + info
            s.copy(slots = slots.sortedBy { it.index }, activeSlot = idx)
        }
    }

    private suspend fun refreshAll() {
        val d = dev ?: return
        _state.update { it.copy(busy = str(R.string.busy_reading_device), readingDevice = true) }
        try {
            d.refreshDeviceInfo()
            runCatching { transport?.refreshModuleInfo() }.getOrNull()?.let { info ->
                _state.update { it.copy(batteryMv = info.millivolts, batteryPct = info.percent) }
            }
            d.scanSlots()
        } finally {
            _state.update { it.copy(busy = null, readingDevice = false) }
        }
    }

    // ------------------------------------------------------------- device actions

    /**
     * The firmware loads every slot from flash at power-up and only writes the active slot back
     * when you switch slots. Save right away so a change survives a reboot or a flat battery.
     */
    private suspend fun Chameleon.persist() {
        runCatching { exec("STORE", 10000) }.onFailure { addTerm(TermLine(Dir.ERR, "STORE: ${it.message}")) }
    }

    fun refresh() {
        if (keyDetectionBusy()) return
        op(str(R.string.busy_refreshing)) { refreshDeviceInfo(); scanSlots() }
    }

    /** Slot/reader actions would stop MF_DETECTION; ask the user to finish first. */
    private fun keyDetectionBusy(): Boolean {
        if (!_state.value.keyRecoveryActive) return false
        toast(str(R.string.keyrecovery_finish_first))
        return true
    }

    /** Card slot to return to after using the hidden reader slot. */
    private var lastCardSlot = 1

    /**
     * Switches to the firmware's hidden 9th setting, which has no card memory and only
     * accepts ISO14443A_READER, so reading never ties up one of the 8 card slots.
     */
    fun useReaderSlot() {
        if (keyDetectionBusy()) return
        op(str(R.string.busy_starting_reader)) {
            val cur = _state.value.activeSlot
            if (cur in 1..SLOT_COUNT) lastCardSlot = cur
            set("SETTING", READER_SLOT.toString())
            if (get("CONFIG").trim() != READER_CONFIG) set("CONFIG", READER_CONFIG)
            _state.update { it.copy(activeSlot = READER_SLOT) }
        }
    }

    fun leaveReaderSlot() {
        stopReaderAutoScan()
        _state.update { it.copy(readerPhase = ReaderPhase.Idle) }
        activateSlot(lastCardSlot)
    }

    /** Plain-language reason for a failed device action (details stay in the terminal log). */
    fun humanError(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            e is kotlinx.coroutines.TimeoutCancellationException || m.contains("timeout", true) ->
                str(R.string.error_timeout)
            m.contains("not connected", true) -> str(R.string.error_not_connected)
            m.isBlank() -> str(R.string.error_generic)
            else -> str(R.string.error_device_said, m)
        }
    }

    fun isReaderActive(st: UiState = _state.value): Boolean =
        st.activeSlot == READER_SLOT || st.slots.firstOrNull { it.index == st.activeSlot }?.config == READER_CONFIG

    fun activateSlot(i: Int) {
        if (keyDetectionBusy()) return
        op(str(R.string.busy_switching_slot, i)) {
            set("SETTING", i.toString())
            _state.update { it.copy(activeSlot = i) }
            refreshActiveSlot()
        }
    }

    /** Selects slot [i] then applies [edits] (list of NAME to VALUE) and re-reads it. */
    fun editSlot(i: Int, edits: List<Pair<String, String>>) {
        if (keyDetectionBusy()) return
        op(str(R.string.busy_saving_slot, i)) {
            set("SETTING", i.toString())
            for ((k, v) in edits) set(k, v)
            persist()
            refreshActiveSlot()
            toast(str(R.string.vm_slot_saved, i))
        }
    }

    /** Resets a slot to the empty NONE configuration and wipes its card memory. */
    fun clearSlot(i: Int) {
        if (keyDetectionBusy()) return
        op(str(R.string.busy_erasing_slot, i)) {
            set("SETTING", i.toString())
            set("CONFIG", "NONE")
            runCatching { set("READONLY", "0") }
            runCatching { set("SAKMODE", "0") }
            exec("CLEAR")
            persist()
            refreshActiveSlot()
            toast(str(R.string.vm_slot_erased, i))
        }
    }

    fun randomUid(i: Int) {
        if (keyDetectionBusy()) return
        op(str(R.string.busy_random_uid)) {
            set("SETTING", i.toString())
            val size = get("UIDSIZE").trim().toIntOrNull() ?: 4
            val bytes = ByteArray(size).also { java.security.SecureRandom().nextBytes(it) }
            if (size == 4 && bytes[0] == 0x88.toByte()) bytes[0] = 0x08 // avoid cascade tag
            set("UID", DumpStore.toHex(bytes))
            persist()
            refreshActiveSlot()
        }
    }

    fun setGlobal(name: String, value: String) = op(str(R.string.busy_saving_setting)) {
        set(name, value)
        refreshDeviceInfo()
    }

    /** Runs [command]; [label] is the progress text, [done] the message shown when it worked. */
    fun simpleCommand(command: String, label: String, done: String) {
        if (command == "RESET" && keyDetectionBusy()) return
        op(label) {
            exec(command, 10000)
            toast(done)
            if (command != "RESET") refreshDeviceInfo()
        }
    }

    fun downloadSlot(i: Int, name: String) {
        if (keyDetectionBusy()) return
        op(str(R.string.busy_backing_up_slot, i)) {
            set("SETTING", i.toString())
            val total = get("MEMSIZE").trim().toIntOrNull() ?: 1
            val data = xmodemDownload("DOWNLOAD") { n -> _state.update { it.copy(progress = n.toFloat() / total) } }
            val uid = getOrNull("UID").orEmpty()
            val f = store.save(name.ifBlank { "slot${i}_${uid}_${stamp()}.bin" }, data.copyOf(minOf(data.size, total)))
            _state.update { it.copy(dumps = store.list()) }
            toast(str(R.string.vm_slot_backed_up, i))
        }
    }

    fun uploadToSlot(i: Int, dump: DumpFile) {
        if (keyDetectionBusy()) return
        op(str(R.string.busy_loading_into_slot, i)) {
            val data = dump.file.readBytes()
            val dumpUid = MifareDump.readUid(data)
            set("SETTING", i.toString())
            var mem = get("MEMSIZE").trim().toIntOrNull() ?: 0

            // An empty slot can be configured from a full Classic dump. This
            // is what makes a 7-byte card copyable without setting the slot up
            // by hand first.
            if (mem == 0 && dumpUid != null) {
                val config = MifareDump.classicConfig(data.size, dumpUid.size)
                if (config != null) {
                    set("CONFIG", config)
                    runCatching { set("READONLY", "0") }
                    mem = get("MEMSIZE").trim().toIntOrNull() ?: 0
                }
            }

            if (mem in 1 until data.size) throw UserFacing(
                str(R.string.vm_file_too_big, dump.name, kb(data.size), i, kb(mem)),
            )
            if (dumpUid != null) {
                val targetUidSize = get("UIDSIZE").trim().toIntOrNull() ?: 0
                if (targetUidSize != 0 && targetUidSize != dumpUid.size) throw UserFacing(
                    str(R.string.vm_uid_size_mismatch, dumpUid.size, targetUidSize, i),
                )
            }

            xmodemUpload(data) { n -> _state.update { it.copy(progress = n.toFloat() / data.size) } }
            // Keep the slot's UID in sync with block 0. MifareClassicSetUid
            // writes only the UID (and BCC for 4-byte cards), not the rest of
            // the manufacturer block.
            if (dumpUid != null) set("UID", dumpUid.hex)
            persist()
            refreshActiveSlot()
            toast(str(R.string.vm_loaded_into_slot, dump.name, i))
        }
    }

    fun downloadLog(onData: (ByteArray) -> Unit) = op(str(R.string.busy_exporting_log)) {
        val data = xmodemDownload("LOGDOWNLOAD") { n -> _state.update { it.copy(progress = null, busy = str(R.string.busy_exporting_log_kb, n / 1024)) } }
        onData(data)
    }

    // ------------------------------------------------------------- key detection (mfkey32)

    /**
     * Switches [slot] to the firmware's MF_DETECTION_1K mode and clears its
     * authentication log. The slot's UID and card memory are not changed; the
     * previous CONFIG is restored by [finishKeyDetection] or [cancelKeyDetection].
     */
    fun startKeyDetection(slot: Int) {
        if (slot !in 1..SLOT_COUNT) return
        if (keyDetectionBusy()) return
        val d = dev ?: run { toast(str(R.string.vm_not_connected)); return }
        if (_state.value.busy != null) { toast(str(R.string.vm_busy)); return }

        // Use the slot's UID size and memory size to choose the matching
        // detection configuration. 1K/4K and 4/7-byte cards all use the same
        // mfkey32 math; only the emulated handshake differs.
        val slotInfo = _state.value.slots.firstOrNull { it.index == slot }
        val targetUid = slotInfo?.uid.orEmpty().filter { it.isLetterOrDigit() }.uppercase()
        val uidSize = slotInfo?.uidSize?.takeIf { it == 4 || it == 7 }
            ?: when (targetUid.length) { 8 -> 4; 14 -> 7; else -> 0 }
        if (!isHexUid(targetUid, uidSize * 2)) {
            toast(str(R.string.keyrecovery_need_uid))
            return
        }
        val detectionConfig = MifareDump.detectionConfig(slotInfo?.memSize ?: 0, uidSize)
        if (detectionConfig == null) {
            toast(str(R.string.keyrecovery_need_uid))
            return
        }
        val configs = _state.value.configs
        if (configs.isNotEmpty() && detectionConfig !in configs) {
            toast(str(R.string.keyrecovery_firmware_missing, detectionConfig))
            return
        }
        val oldConfig = slotInfo?.config?.trim()
        val oldSakMode = slotInfo?.sakMode?.trim().orEmpty()

        stopReaderAutoScan()
        // Set busy synchronously so a double tap cannot start two sessions.
        _state.update {
            it.copy(
                busy = str(R.string.busy_key_detection_start),
                keyRecoveryError = null,
                keyRecoveryStatus = "",
                keyRecoveryKeys = emptyList(),
                keyRecoveryFullUid = null,
                keyRecoveryAttempts = 0,
                keyRecoveryNested = 0,
            )
        }
        viewModelScope.launch {
            var changed = false
            try {
                d.set("SETTING", slot.toString())
                // SAKMODE is deliberately left as the slot has it: a 7-byte
                // card's block 0 carries SAK at byte 7 and ATQA at bytes 8-9,
                // and a nonstandard card may need those stored values.
                d.set("CONFIG", detectionConfig)
                changed = true
                d.set("UID", targetUid)
                val readback = d.get("UID").trim().uppercase()
                if (readback != targetUid) throw ChameleonException("UID readback $readback")
                d.set("DETECTION", "1") // clear any old log
                // Keep detection across a reset while the Tiny is in an NFC
                // field; the old config is restored and stored on finish.
                d.persist()
                _state.update {
                    it.copy(
                        busy = null,
                        activeSlot = slot,
                        keyRecoveryActive = true,
                        keyRecoverySlot = slot,
                        keyRecoveryOldConfig = oldConfig,
                        keyRecoveryOldUid = targetUid,
                        keyRecoveryOldSakMode = oldSakMode,
                        keyRecoveryFullUid = targetUid,
                        keyRecoveryStatus = str(R.string.keyrecovery_status_started),
                    )
                }
                runCatching { d.refreshActiveSlot() }
                addTerm(TermLine(Dir.INFO, "Key detection: slot $slot (UID $targetUid) -> $detectionConfig, log cleared"))
                toast(str(R.string.keyrecovery_started))
            } catch (e: Exception) {
                addTerm(TermLine(Dir.ERR, "Key detection start: ${e.message}"))
                if (changed) {
                    restoreDetectionSlot(d, slot, oldConfig, targetUid, oldSakMode)
                }
                _state.update {
                    it.copy(
                        busy = null,
                        keyRecoveryActive = false,
                        keyRecoverySlot = null,
                        keyRecoveryOldConfig = null,
                        keyRecoveryOldUid = null,
                        keyRecoveryOldSakMode = null,
                        keyRecoveryFullUid = null,
                        keyRecoveryError = humanError(e),
                    )
                }
            }
        }
    }

    private fun isHexUid(uid: String, length: Int): Boolean =
        uid.length == length && uid.all { it in '0'..'9' || it in 'A'..'F' }

    /**
     * Downloads the detection log, recovers keys with mfkey32v2, then restores
     * the slot's previous configuration. If the log is too short or cannot be
     * downloaded, detection stays on so the user can tap the reader again.
     */
    fun finishKeyDetection() {
        val d = dev ?: run { toast(str(R.string.vm_not_connected)); return }
        val st = _state.value
        val slot = st.keyRecoverySlot ?: return
        if (st.busy != null) { toast(str(R.string.vm_busy)); return }
        val oldConfig = st.keyRecoveryOldConfig
        val oldUid = st.keyRecoveryOldUid
        val oldSakMode = st.keyRecoveryOldSakMode

        _state.update { it.copy(busy = str(R.string.busy_key_detection_download), keyRecoveryError = null) }
        viewModelScope.launch {
            try {
                d.set("SETTING", slot.toString())
                val raw = d.xmodemDownload("DETECTION?") { n ->
                    _state.update { it.copy(busy = str(R.string.busy_key_detection_download_kb, n / 1024)) }
                }
                val auths = withContext(Dispatchers.Default) { DetectionLog.parse(raw) }
                val usable = auths.filter { !it.nested }
                val nested = auths.size - usable.size
                _state.update { it.copy(keyRecoveryAttempts = usable.size, keyRecoveryNested = nested) }

                if (usable.size < 2) {
                    _state.update {
                        it.copy(
                            busy = null,
                            keyRecoveryStatus = str(R.string.keyrecovery_status_not_enough, usable.size),
                            keyRecoveryError = str(R.string.keyrecovery_error_not_enough),
                        )
                    }
                    return@launch
                }

                _state.update { it.copy(busy = str(R.string.busy_key_recovery, 0, 0), keyRecoveryStatus = str(R.string.keyrecovery_status_recovering)) }
                val keys = withContext(Dispatchers.Default) {
                    DetectionLog.recoverKeys(usable) { done, total ->
                        _state.update { it.copy(busy = str(R.string.busy_key_recovery_progress, done, total)) }
                    }
                }

                restoreDetectionSlot(d, slot, oldConfig, oldUid, oldSakMode)
                _state.update {
                    it.copy(
                        busy = null,
                        keyRecoveryActive = false,
                        keyRecoverySlot = null,
                        keyRecoveryOldConfig = null,
                        keyRecoveryOldUid = null,
                        keyRecoveryOldSakMode = null,
                        keyRecoveryKeys = keys,
                        keyRecoveryStatus = if (keys.isEmpty()) {
                            str(R.string.keyrecovery_status_none)
                        } else {
                            str(R.string.keyrecovery_status_done, keys.size)
                        },
                        keyRecoveryError = if (keys.isEmpty()) str(R.string.keyrecovery_error_none) else null,
                    )
                }
                runCatching { d.refreshActiveSlot() }
                toast(
                    if (keys.isEmpty()) str(R.string.keyrecovery_toast_none)
                    else str(R.string.keyrecovery_toast_done, keys.size),
                )
            } catch (e: Exception) {
                addTerm(TermLine(Dir.ERR, "Key recovery: ${e.message}"))
                // Leave detection on: the log is still in the Tiny and the user can retry.
                _state.update { it.copy(busy = null, keyRecoveryError = humanError(e)) }
            }
        }
    }

    /** Leaves detection mode and throws the collected log away. */
    fun cancelKeyDetection() {
        val st = _state.value
        val slot = st.keyRecoverySlot ?: return
        val d = dev ?: run { toast(str(R.string.vm_not_connected)); return }
        if (st.busy != null) { toast(str(R.string.vm_busy)); return }
        _state.update { it.copy(busy = str(R.string.busy_key_detection_cancel)) }
        viewModelScope.launch {
            try {
                restoreDetectionSlot(d, slot, st.keyRecoveryOldConfig, st.keyRecoveryOldUid, st.keyRecoveryOldSakMode)
                _state.update {
                    it.copy(
                        busy = null,
                        keyRecoveryActive = false,
                        keyRecoverySlot = null,
                        keyRecoveryOldConfig = null,
                        keyRecoveryOldUid = null,
                        keyRecoveryOldSakMode = null,
                        keyRecoveryFullUid = null,
                        keyRecoveryKeys = emptyList(),
                        keyRecoveryError = null,
                        keyRecoveryStatus = "",
                        keyRecoveryAttempts = 0,
                        keyRecoveryNested = 0,
                    )
                }
                runCatching { d.refreshActiveSlot() }
                toast(str(R.string.keyrecovery_cancelled))
            } catch (e: Exception) {
                addTerm(TermLine(Dir.ERR, "Key detection cancel: ${e.message}"))
                _state.update { it.copy(busy = null, keyRecoveryError = humanError(e)) }
            }
        }
    }

    fun resetKeyRecovery() = _state.update {
        it.copy(
            keyRecoveryFullUid = null,
            keyRecoveryKeys = emptyList(),
            keyRecoveryError = null,
            keyRecoveryStatus = "",
            keyRecoveryAttempts = 0,
            keyRecoveryNested = 0,
        )
    }

    private suspend fun restoreDetectionSlot(
        d: Chameleon,
        slot: Int,
        oldConfig: String?,
        oldUid: String?,
        oldSakMode: String?,
    ) {
        runCatching { d.set("SETTING", slot.toString()) }
        runCatching { d.set("DETECTION", "1") }

        val config = oldConfig?.trim()?.takeIf { it.isNotEmpty() && it != "?" }
        var configRestored = false
        if (config == null) {
            addTerm(TermLine(Dir.ERR, "Key detection: previous CONFIG unknown, slot $slot left in detection mode"))
        } else {
            configRestored = runCatching { d.set("CONFIG", config) }
                .onFailure { addTerm(TermLine(Dir.ERR, "Key detection: restore CONFIG to $config: ${it.message}")) }
                .isSuccess
        }

        val uid = oldUid?.trim()?.uppercase()?.takeIf { isHexUid(it, 8) || isHexUid(it, 14) }
        if (uid != null) {
            runCatching { d.set("UID", uid) }
                .onFailure { addTerm(TermLine(Dir.ERR, "Key detection: restore UID to $uid: ${it.message}")) }
        }

        val sakMode = oldSakMode?.trim()?.takeIf { it == "0" || it == "1" }
        if (sakMode != null) {
            runCatching { d.set("SAKMODE", sakMode) }
                .onFailure { addTerm(TermLine(Dir.ERR, "Key detection: restore SAKMODE to $sakMode: ${it.message}")) }
        }
        if (configRestored) d.persist()
    }

    // ------------------------------------------------------------- reader tools

    fun readerCommand(command: String) = op(command) {
        val timeoutMs = (get("TIMEOUT").filter(Char::isDigit).toLongOrNull() ?: 5000) + 3000
        if (command == "IDENTIFY") {
            val tag = identify(timeoutMs)
            val out = buildString {
                append("> IDENTIFY\n")
                if (tag == null || tag.uid.isBlank()) {
                    append("No tag found (or the active slot is not ISO14443A_READER).")
                } else {
                    append(TagCatalog.describe(tag).name).append('\n')
                    append("UID:  ").append(tag.uid).append('\n')
                    append("ATQA: ").append(tag.atqa.ifBlank { "—" }).append('\n')
                    append("SAK:  ").append(tag.sak.ifBlank { "—" })
                }
            }
            _state.update { it.copy(readerOutput = out + "\n\n" + it.readerOutput, readerTag = tag ?: it.readerTag) }
            return@op
        }
        val r = cmd(command, timeoutMs)
        val out = buildString {
            append("> ").append(command).append('\n')
            append(r.code).append(':').append(r.status)
            r.text?.let { append('\n').append(it) }
        }
        val dump = if (command == "DUMP_MFU" && r.code == 101) r.text?.let { t ->
            runCatching { DumpStore.hexToBytes(t.filter { it.isLetterOrDigit() }) }.getOrNull()
        } else null
        _state.update { it.copy(readerOutput = out + "\n\n" + it.readerOutput, lastReaderDump = dump ?: it.lastReaderDump) }
    }

    fun setReaderAutoScan(enabled: Boolean) {
        if (enabled) startReaderAutoScan() else stopReaderAutoScan()
    }

    fun setKeepWatching(on: Boolean) = _state.update { it.copy(readerKeepWatching = on) }

    /** One tap: switch to the reader slot if needed, then scan until a card is read. */
    fun startReading() {
        if (_state.value.busy != null || autoScanJob?.isActive == true) return
        if (keyDetectionBusy()) return
        val d = dev ?: run { toast(str(R.string.vm_not_connected)); return }
        _state.update { it.copy(readerPhase = ReaderPhase.Preparing, readerTag = null, copyTarget = null, copyError = null) }
        viewModelScope.launch {
            try {
                if (!isReaderActive()) {
                    val cur = _state.value.activeSlot
                    if (cur in 1..SLOT_COUNT) lastCardSlot = cur
                    d.set("SETTING", READER_SLOT.toString())
                    if (d.get("CONFIG").trim() != READER_CONFIG) d.set("CONFIG", READER_CONFIG)
                    _state.update { it.copy(activeSlot = READER_SLOT) }
                }
                startReaderAutoScan()
            } catch (e: Exception) {
                addTerm(TermLine(Dir.ERR, "Start reading: ${e.message}"))
                _state.update { it.copy(readerPhase = ReaderPhase.Idle) }
                toast(str(R.string.vm_reader_start_failed))
            }
        }
    }

    fun stopReading() {
        stopReaderAutoScan()
        _state.update { it.copy(readerPhase = ReaderPhase.Idle) }
    }

    /** Slot the user returns to with "Back to slot N". */
    val lastCardSlotNumber: Int get() = lastCardSlot

    /**
     * Keeps the active reader slot polling for a card. The firmware's IDENTIFY
     * command returns card type, UID, ATQA and SAK in one go, so a tag placed
     * on the Tiny is detected and displayed without pressing anything.
     */
    fun startReaderAutoScan() {
        if (autoScanJob?.isActive == true) return
        val d = dev ?: run { toast(str(R.string.vm_not_connected)); return }
        if (!isReaderActive()) {
            toast(str(R.string.vm_tap_start_reading_first))
            return
        }
        _state.update {
            it.copy(readerAutoScan = true, readerStatus = "", readerTagPresent = false, readerPhase = ReaderPhase.Scanning)
        }
        autoScanJob = viewModelScope.launch {
            try {
                // Use the slot's existing reader timeout. Do not rewrite TIMEOUT
                // while scanning: the EEPROM update can disturb the BLE link.
                val cmdTimeout = (d.get("TIMEOUT").filter(Char::isDigit).toLongOrNull() ?: 5000) + 3000
                android.util.Log.i("TinyPro", "auto-detect started (command timeout ${cmdTimeout}ms)")
                var present = false
                var lastUid: String? = null
                while (isActive) {
                    if (_state.value.conn != Conn.Connected) break
                    if (_state.value.busy != null) { delay(200); continue }
                    if (!isReaderActive()) {
                        _state.update { it.copy(readerStatus = str(R.string.reader_status_mode_ended)) }
                        break
                    }
                    val tag = try {
                        android.util.Log.i("TinyPro", "auto-detect: IDENTIFY")
                        d.identify(cmdTimeout, trace = false).also {
                            android.util.Log.i("TinyPro", "auto-detect: IDENTIFY -> ${it?.uid ?: "no tag"}")
                        }
                    } catch (e: Exception) {
                        if (!isActive) break
                        android.util.Log.i("TinyPro", "auto-detect read error: ${e.message}")
                        _state.update { it.copy(readerStatus = str(R.string.reader_status_still_looking)) }
                        delay(1200)
                        continue
                    }
                    if (tag != null && tag.uid.isNotBlank()) {
                        val uid = tag.uid.uppercase()
                        if (!present || uid != lastUid) {
                            val matched = uid.equals(_state.value.knownTagUid, ignoreCase = true)
                            _state.update {
                                it.copy(
                                    readerTag = tag,
                                    readerTagPresent = true,
                                    readerStatus = if (matched) str(R.string.reader_status_saved_tag_present) else str(R.string.reader_status_tag_detected),
                                )
                            }
                            val summary = buildString {
                                append("> auto-detect\n")
                                append(TagCatalog.describe(tag).name).append('\n')
                                append("UID:  ").append(tag.uid).append('\n')
                                append("ATQA: ").append(TagCatalog.atqaDisplay(tag.atqa)).append('\n')
                                append("SAK:  ").append(tag.sak.ifBlank { "—" })
                            }
                            _state.update { it.copy(readerOutput = summary + "\n\n" + it.readerOutput) }
                            android.util.Log.i("TinyPro", "auto-detected ${tag.type} UID=${tag.uid}")
                            buzz(matched)
                            if (!_state.value.readerKeepWatching) {
                                // One read is the job: stop polling and show the result.
                                _state.update { it.copy(readerPhase = ReaderPhase.Read, readerTagPresent = false) }
                                break
                            }
                            toast(if (matched) str(R.string.vm_remembered_card_seen, tag.uid) else str(R.string.vm_card_detected, TagCatalog.describe(tag).name))
                            present = true
                            lastUid = uid
                        } else if (!_state.value.readerTagPresent) {
                            _state.update { it.copy(readerTagPresent = true) }
                        }
                        // Don't hammer the card with back-to-back IDENTIFY commands.
                        delay(1000)
                    } else {
                        if (present) {
                            _state.update { it.copy(readerTagPresent = false, readerStatus = str(R.string.reader_status_tag_removed)) }
                        } else if (_state.value.readerStatus != str(R.string.reader_status_waiting)) {
                            _state.update { it.copy(readerStatus = str(R.string.reader_status_waiting)) }
                        }
                        present = false
                        lastUid = null
                        delay(150)
                    }
                }
            } catch (e: Exception) {
                if (isActive) {
                    android.util.Log.i("TinyPro", "auto-detect stopped: ${e.message}")
                    _state.update { it.copy(readerStatus = str(R.string.reader_status_detection_stopped, e.message ?: "error")) }
                }
            } finally {
                _state.update {
                    it.copy(
                        readerAutoScan = false, readerTagPresent = false, readerStatus = "",
                        readerPhase = if (it.readerPhase == ReaderPhase.Scanning) ReaderPhase.Idle else it.readerPhase,
                    )
                }
            }
        }
    }

    fun stopReaderAutoScan() {
        val job = autoScanJob ?: return
        autoScanJob = null
        job.cancel()
        _state.update {
            it.copy(
                readerAutoScan = false, readerTagPresent = false, readerStatus = "",
                readerPhase = if (it.readerPhase == ReaderPhase.Scanning) ReaderPhase.Idle else it.readerPhase,
            )
        }
    }

    private suspend fun restoreReaderScanTimeoutOnConnect(d: Chameleon) {
        val slot = prefs.getInt(PREF_SCAN_TIMEOUT_SLOT, -1)
        val original = prefs.getInt(PREF_SCAN_TIMEOUT_ORIG, -1)
        if (slot <= 0 || original !in 0..MAX_TIMEOUT_UNITS) {
            prefs.edit().remove(PREF_SCAN_TIMEOUT_SLOT).remove(PREF_SCAN_TIMEOUT_ORIG).apply()
            return
        }
        val active = runCatching { d.get("SETTING").trim().toIntOrNull() }.getOrNull()
        if (active != slot) return
        runCatching { d.set("TIMEOUT", original.toString()) }.onSuccess {
            prefs.edit()
                .remove(PREF_SCAN_TIMEOUT_SLOT)
                .remove(PREF_SCAN_TIMEOUT_ORIG)
                .apply()
        }
    }

    /**
     * Clones the detected card into [targetSlot] and leaves the Tiny emulating
     * it. The firmware's CLONE command copies the UID/type (Classic and
     * Ultralight); CLONE_MFU also copies the first 64 bytes of Ultralight/NTAG
     * memory. On failure the target slot's previous configuration is restored.
     */
    fun cloneReaderTag(targetSlot: Int, fullCopy: Boolean = false) {
        val tag = _state.value.readerTag ?: run { toast(str(R.string.vm_no_card_read)); return }
        if (targetSlot !in 1..SLOT_COUNT) return
        if (_state.value.busy != null) { toast(str(R.string.vm_busy)); return }
        val d = dev ?: run { toast(str(R.string.vm_not_connected)); return }
        stopReaderAutoScan()
        val sourceSlot = _state.value.activeSlot
        viewModelScope.launch {
            _state.update {
                it.copy(
                    busy = str(R.string.busy_copying_to_slot, targetSlot), readerPhase = ReaderPhase.Copying,
                    copyTarget = targetSlot, copyError = null,
                )
            }
            var oldConfig: String? = null
            try {
                d.set("SETTING", targetSlot.toString())
                oldConfig = runCatching { d.get("CONFIG") }.getOrNull()
                val kind = TagCatalog.describe(tag)
                val text = if (!fullCopy && !TagCatalog.firmwareKnows(tag) && kind.config != null) {
                    // The firmware's IDENTIFY/CLONE doesn't know this tag (e.g. Classic with a
                    // 7-byte UID), but it can emulate it: set type + UID ourselves, like CLONE does.
                    d.set("CONFIG", kind.config)
                    d.set("UID", tag.uid.uppercase())
                    val got = d.get("UID").trim()
                    if (!got.equals(tag.uid, ignoreCase = true)) throw ChameleonException("UID readback $got")
                    d.persist()
                    "Set ${kind.config} with UID ${tag.uid}"
                } else {
                    val timeoutMs = (d.get("TIMEOUT").filter(Char::isDigit).toLongOrNull() ?: 5000) + 12000
                    val r = d.cmd(if (fullCopy) "CLONE_MFU" else "CLONE", timeoutMs)
                    val t = r.text.orEmpty().trim()
                    if (r.code != 101 || !t.contains("Cloned", ignoreCase = true)) {
                        throw ChameleonException(t.ifBlank { "${r.code} ${r.status}" })
                    }
                    t
                }
                _state.update { it.copy(readerPhase = ReaderPhase.Copied) }
                addTerm(TermLine(Dir.INFO, "Clone: $text -> slot $targetSlot (${TagCatalog.describe(tag).name})"))
                _state.update { it.copy(activeSlot = targetSlot) }
                runCatching { refreshAll() }
            } catch (e: Exception) {
                addTerm(TermLine(Dir.ERR, "Clone to slot $targetSlot failed: ${e.message}"))
                // Put the target slot back the way it was and return to the reader slot.
                runCatching {
                    if (!oldConfig.isNullOrBlank() && oldConfig != "?") d.set("CONFIG", oldConfig)
                }
                runCatching { d.set("SETTING", sourceSlot.toString()) }
                _state.update { it.copy(activeSlot = sourceSlot) }
                runCatching { d.scanSlots() }
                _state.update {
                    it.copy(readerPhase = ReaderPhase.CopyFailed, copyError = humanError(e))
                }
            } finally {
                _state.update { it.copy(busy = null, progress = null) }
            }
        }
    }

    fun rememberReaderTag() {
        val tag = _state.value.readerTag ?: return
        if (tag.uid.isBlank()) return
        val uid = tag.uid.uppercase()
        prefs.edit()
            .putString(PREF_KNOWN_TAG_UID, uid)
            .putString(PREF_KNOWN_TAG_TYPE, tag.type)
            .apply()
        _state.update {
            it.copy(
                knownTagUid = uid,
                knownTagType = tag.type,
                readerStatus = if (it.readerTagPresent) str(R.string.reader_status_saved_tag_present) else it.readerStatus,
            )
        }
        toast(str(R.string.vm_card_remembered))
    }

    fun forgetReaderTag() {
        prefs.edit().remove(PREF_KNOWN_TAG_UID).remove(PREF_KNOWN_TAG_TYPE).apply()
        _state.update { it.copy(knownTagUid = null, knownTagType = "") }
        toast(str(R.string.vm_card_forgotten))
    }

    private fun buzz(matched: Boolean) {
        runCatching {
            getApplication<Application>().getSystemService(Vibrator::class.java)
                ?.vibrate(VibrationEffect.createOneShot(if (matched) 120 else 60, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    fun saveReaderDump() {
        val d = _state.value.lastReaderDump ?: return
        val f = store.save("mfu_${stamp()}.bin", d)
        _state.update { it.copy(dumps = store.list()) }
        toast(str(R.string.vm_saved_file, f.name))
    }

    fun clearReaderOutput() = _state.update { it.copy(readerOutput = "") }

    // ------------------------------------------------------------- terminal

    fun terminal(command: String) {
        val d = dev ?: run { toast(str(R.string.vm_not_connected)); return }
        viewModelScope.launch {
            try {
                val r = d.cmd(command, 10000)
                if (r.code == 110) {
                    addTerm(TermLine(Dir.INFO, "Device waits for XMODEM - use the Slots/Device screens for transfers. Cancelling."))
                    d.abortTransfer()
                }
            } catch (e: Exception) {
                addTerm(TermLine(Dir.ERR, e.message ?: "error"))
            }
        }
    }

    // ------------------------------------------------------------- dump library

    fun refreshDumps() = _state.update { it.copy(dumps = store.list()) }

    /** Store-screenshot demo (debug builds only): made-up slots and cards with random UIDs. */
    fun loadDemo(scene: String) {
        if (store.list().isEmpty()) Demo.dumps().forEach { (name, data) -> store.save(name, data) }
        if (scene == "keys" && store.list().none { it.name == "Key test.bin" }) {
            val (name, data) = Demo.keyDump()
            store.save(name, data)
        }
        _state.update { Demo.state(scene, it).copy(dumps = store.list()) }
    }

    fun importDump(uri: Uri) = viewModelScope.launch {
        try {
            val app = getApplication<Application>()
            val (raw, name) = withContext(Dispatchers.IO) {
                val bytes = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                val n = app.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
                } ?: "import_${stamp()}.bin"
                bytes to n
            }
            val data = DumpStore.decode(raw)
            val base = name.substringBeforeLast('.')
            val f = store.save("$base.bin", data)
            refreshDumps()
            toast(str(R.string.vm_imported, f.name, data.size))
        } catch (e: Exception) { addTerm(TermLine(Dir.ERR, "Import: ${e.message}")); toast(str(R.string.vm_import_failed)) }
    }

    fun exportDump(dump: DumpFile, uri: Uri, asText: Boolean) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) {
                val data = dump.file.readBytes()
                getApplication<Application>().contentResolver.openOutputStream(uri)!!.use {
                    it.write(if (asText) DumpStore.toEml(data).toByteArray() else data)
                }
            }
            toast(str(R.string.vm_exported, dump.name))
        } catch (e: Exception) { addTerm(TermLine(Dir.ERR, "Export: ${e.message}")); toast(str(R.string.vm_export_failed)) }
    }

    fun writeBytes(uri: Uri, data: ByteArray) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.openOutputStream(uri)!!.use { it.write(data) } }
            toast(getApplication<Application>().resources.getQuantityString(R.plurals.vm_saved_bytes, data.size, data.size))
        } catch (e: Exception) { addTerm(TermLine(Dir.ERR, "Save: ${e.message}")); toast(str(R.string.vm_save_failed)) }
    }

    fun deleteDump(d: DumpFile) { store.delete(d); refreshDumps() }

    fun renameDump(d: DumpFile, name: String) {
        if (!store.rename(d, name)) toast(str(R.string.vm_rename_failed))
        refreshDumps()
    }

    fun saveEditedDump(d: DumpFile, data: ByteArray) {
        d.file.writeBytes(data); refreshDumps(); toast(str(R.string.vm_saved_file, d.name))
    }

    /** Saves a dump read through the phone's NFC reader (already key-patched). */
    fun saveNfcDump(result: NfcClassicReader.Result, onSaved: (DumpFile) -> Unit) {
        val data = result.dump ?: return
        viewModelScope.launch {
            try {
                val name = "nfc_${result.uidHex.ifBlank { stamp() }}_${stamp()}.bin"
                val saved = withContext(Dispatchers.IO) { store.save(name, data) }
                refreshDumps()
                toast(str(R.string.nfc_saved_toast, saved.name, result.sectorsRead, result.sectorsTotal))
                onSaved(saved)
            } catch (e: Exception) {
                addTerm(TermLine(Dir.ERR, "NFC dump save: ${e.message}"))
                toast(str(R.string.nfc_save_failed))
            }
        }
    }

    /**
     * Writes recovered keys into the dump's matching sector trailers and saves
     * a new `_keys` copy. The original file is never modified.
     */
    fun applyKeysToDump(dump: DumpFile, keys: List<RecoveredKey>, onSaved: (DumpFile) -> Unit) {
        viewModelScope.launch {
            try {
                val (data, match) = withContext(Dispatchers.IO) {
                    val bytes = dump.file.readBytes()
                    bytes to MifareDump.apply(bytes, keys)
                }
                if (match.keys.isEmpty()) {
                    toast(str(R.string.keys_apply_none))
                    return@launch
                }
                val base = dump.name.substringBeforeLast('.')
                val ext = dump.name.substringAfterLast('.', "bin")
                val saved = withContext(Dispatchers.IO) { store.save("${base}_keys.$ext", data) }
                refreshDumps()
                toast(str(R.string.keys_apply_done, saved.name, match.keys.size))
                onSaved(saved)
            } catch (e: Exception) {
                addTerm(TermLine(Dir.ERR, "Apply keys: ${e.message}"))
                toast(str(R.string.keys_apply_failed))
            }
        }
    }

    companion object {
        const val ACTION_PERMISSION = "dev.janis.tinypro.USB_PERMISSION"
        const val SLOT_COUNT = 8
        /** Hidden extra setting (Settings[SETTINGS_COUNT]); firmware allows only the reader config there. */
        const val RECONNECT_TRIES = 5
        /** How long the app may sit in the background before the Bluetooth link is dropped. */
        const val BACKGROUND_DISCONNECT_MS = 60_000L
        const val READER_SLOT = 9
        const val PREF_BLE_ADDR = "ble_addr"
        const val PREF_BLE_NAME = "ble_name"
        const val PREF_GUIDE_SEEN = "guide_seen"
        const val PREF_KNOWN_TAG_UID = "reader_known_uid"
        const val PREF_KNOWN_TAG_TYPE = "reader_known_type"
        const val PREF_SCAN_TIMEOUT_SLOT = "reader_scan_timeout_slot"
        const val PREF_SCAN_TIMEOUT_ORIG = "reader_scan_timeout_orig"
        const val READER_CONFIG = "ISO14443A_READER"
        /** Firmware configuration that logs MIFARE Classic authentication attempts. */
        const val KEY_DETECTION_CONFIG = "MF_DETECTION_1K"
        const val MAX_TIMEOUT_UNITS = 600
        /** BLE module supply above this is USB/VBUS rather than the battery. */
        const val USB_POWER_MV = 4300
        val BUTTONS = listOf("LBUTTON", "LBUTTON_LONG", "RBUTTON", "RBUTTON_LONG")
        val LEDS = listOf("LEDGREEN", "LEDRED")
        /** Size in KB for messages: "1 KB", "0.5 KB". */
        private fun kb(bytes: Int): String = (bytes / 1024.0).toString().removeSuffix(".0")
        fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    }
}

@Suppress("DEPRECATION")
private fun Intent.usbDevice(): UsbDevice? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
    else getParcelableExtra(UsbManager.EXTRA_DEVICE)

/** An error whose message is already written for the user. */
class UserFacing(msg: String) : Exception(msg)
