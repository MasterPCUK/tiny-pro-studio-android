package dev.janis.tinypro.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.os.Build
import dev.janis.tinypro.usb.RxBuffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * BLE serial transport. Uses the Nordic UART Service when present, otherwise
 * auto-detects a vendor service that has one writable and one notifying
 * characteristic (the usual BLE-UART bridge layout).
 */
@SuppressLint("MissingPermission")
class BleTransport(
    private val context: Context,
    val device: BluetoothDevice,
    private val onLost: (String) -> Unit,
    private val log: (String) -> Unit,
    private val onPairing: (PairStep?) -> Unit = {},
) : Transport {
    override val label: String get() = "BLE · " + (runCatching { device.name }.getOrNull() ?: device.address)
    override val rx = RxBuffer()
    override var moduleInfo: ModuleInfo? = null
        private set

    private var gatt: BluetoothGatt? = null
    private var txChar: BluetoothGattCharacteristic? = null
    private var writeNoResponse = false
    private var mtuPayload = 20
    private val writeLock = Semaphore(0)
    @Volatile private var lastWriteStatus = BluetoothGatt.GATT_SUCCESS
    @Volatile private var closed = false
    @Volatile private var established = false
    private val lostFired = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Report a dropped link once per connection. */
    private fun lost(why: String) {
        if (!closed && established && lostFired.compareAndSet(false, true)) onLost(why)
    }

    // Turning the phone's Bluetooth off sends no GATT disconnect: every write just fails
    // (DeadObjectException inside the framework). Watch the adapter instead.
    private val adapterRcv = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val st = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
            if (st == BluetoothAdapter.STATE_TURNING_OFF || st == BluetoothAdapter.STATE_OFF) {
                writeLock.release()
                lost("Bluetooth was turned off on the phone")
            }
        }
    }

    private var ready: CompletableDeferred<Unit>? = null
    private val pendingCccd = ArrayDeque<BluetoothGattCharacteristic>()
    @Volatile private var discoveryStarted = false

    /**
     * Tiny firmware UART framing (uartcmd.h): [0xA5][cmd][len][chk][payload...],
     * chk = -(0xA5 + cmd + len + sum(payload)) mod 256. cmd 0x75 = terminal data,
     * 0x61 = keep-alive, 0x70 = power-down. Null until probed: true = frame our
     * writes, false = the module frames for us / passes raw text.
     */
    @Volatile var framed: Boolean? = null
        private set
    private val frameBuf = java.io.ByteArrayOutputStream()
    private var rawCount = 0L

    @Volatile private var ctrlReply: ByteArray? = null

    private fun onIncoming(c: BluetoothGattCharacteristic, value: ByteArray) {
        if (c.uuid == TINY_CTRL) {
            log("CTRL <- " + value.joinToString("") { "%02X".format(it) } + "  " + String(value.map { if (it in 32..126) it else '.'.code.toByte() }.toByteArray()))
            ctrlReply = value
            return
        }
        synchronized(frameBuf) {
            for (b in value) {
                val v = b.toInt() and 0xFF
                if (frameBuf.size() == 0 && v != 0xA5) { rx.put(byteArrayOf(b), 1); rawCount++; continue }
                frameBuf.write(v)
                val f = frameBuf.toByteArray()
                if (f.size >= 4) {
                    val len = f[2].toInt() and 0xFF
                    if (f.size >= 4 + len) {
                        handleFrame(f[1].toInt() and 0xFF, f.copyOfRange(4, 4 + len), f)
                        frameBuf.reset()
                    }
                }
            }
        }
    }

    private fun handleFrame(cmd: Int, payload: ByteArray, whole: ByteArray) {
        val chkOk = checksum(whole[1].toInt() and 0xFF, payload) == (whole[3].toInt() and 0xFF)
        when (cmd) {
            0x75 -> rx.put(payload, payload.size)
            0x61 -> {
                log("Keep-alive from Tiny: " + String(payload.drop(2).toByteArray()).trimEnd('\u0000'))
                // Answer so the firmware stops sending heartbeats.
                Thread { runCatching { writeRaw(frame(0x61, ByteArray(0))) } }.start()
            }
            else -> log("Frame cmd=0x%02X len=%d chk=%s".format(cmd, payload.size, if (chkOk) "ok" else "BAD"))
        }
    }

    private fun checksum(cmd: Int, payload: ByteArray): Int {
        var c = 0
        c -= 0xA5; c -= cmd; c -= payload.size
        for (b in payload) c -= (b.toInt() and 0xFF)
        return c and 0xFF
    }

    private fun frame(cmd: Int, payload: ByteArray): ByteArray {
        val out = ByteArray(4 + payload.size)
        out[0] = 0xA5.toByte(); out[1] = cmd.toByte(); out[2] = payload.size.toByte()
        out[3] = checksum(cmd, payload).toByte()
        System.arraycopy(payload, 0, out, 4, payload.size)
        return out
    }

    /** Sends one acknowledged write so the module has to report a status (e.g. insufficient encryption). */
    private fun diagnoseWrite() {
        val g = gatt ?: return
        val c = txChar ?: return
        writeLock.drainPermits()
        val ok = if (Build.VERSION.SDK_INT >= 33)
            g.writeCharacteristic(c, frame(0x61, ByteArray(0)), BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        else @Suppress("DEPRECATION") run { c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; c.value = frame(0x61, ByteArray(0)); g.writeCharacteristic(c) }
        if (!ok) { log("Diag: acknowledged write not accepted by Android"); return }
        val got = writeLock.tryAcquire(4, TimeUnit.SECONDS)
        log("Diag: acknowledged write -> " + if (got) "GATT status $lastWriteStatus" else "no response")
    }

    /** Module info (ProxGrind BleCMDControl): A5 69 00 00 on the control characteristic. Read-only. */
    private fun queryModuleInfo() {
        val g = gatt ?: return
        val svc = g.getService(TINY_SERVICE) ?: return
        val c = svc.getCharacteristic(TINY_CTRL) ?: return
        ctrlReply = null
        val cmd = byteArrayOf(0xA5.toByte(), 0x69, 0x00, 0x00)
        writeLock.drainPermits()
        val ok = if (Build.VERSION.SDK_INT >= 33)
            g.writeCharacteristic(c, cmd, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS
        else @Suppress("DEPRECATION") run { c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE; c.value = cmd; g.writeCharacteristic(c) }
        writeLock.tryAcquire(2, TimeUnit.SECONDS)
        val deadline = System.currentTimeMillis() + 2500
        while (ctrlReply == null && System.currentTimeMillis() < deadline) Thread.sleep(20)
        val r = ctrlReply
        if (r == null) { log("Module info: no reply (write ok=$ok)"); return }
        if (r.size >= 18) {
            val mv = ((r[1].toInt() and 0xFF) shl 8) or (r[0].toInt() and 0xFF)
            val pct = r[2].toInt() and 0xFF
            val fw = String(r.copyOfRange(3, 18)).trim('\u0000', ' ')
            moduleInfo = ModuleInfo(mv, pct, fw)
            log("Module info: battery ${mv} mV ${pct}%, BLE fw '$fw'")
        }
    }

    override suspend fun refreshModuleInfo(): ModuleInfo? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            queryModuleInfo()
            moduleInfo
        }

    /** Tries framed, then raw: whichever gets an answer to VERSION? wins. */
    private fun probeMode() {
        for (mode in listOf(true, false)) {
            framed = mode
            rx.drain()
            write("VERSION?\r\n".toByteArray())
            val sb = StringBuilder()
            val deadline = System.currentTimeMillis() + 2500
            while (System.currentTimeMillis() < deadline) {
                val b = rx.read(deadline - System.currentTimeMillis())
                if (b < 0) break
                sb.append(b.toChar())
                if (sb.contains("101:") && sb.endsWith("\n") && sb.count { it == '\n' } >= 2) break
            }
            log("Probe ${if (mode) "framed" else "raw"}: " + sb.toString().replace("\r", "\\r").replace("\n", "\\n").take(160))
            if (sb.contains("101:") || sb.contains("100:") || sb.contains("200:")) {
                rx.drain()
                log("Using ${if (mode) "framed (A5/0x75)" else "raw text"} mode")
                return
            }
        }
        framed = null
        diagnoseWrite()
        throw ProbeException("Tiny did not answer over Bluetooth (unplug USB, or send LEDMODE=R over USB to hand the terminal back to BLE)")
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log("BLE connected, negotiating MTU")
                discoveryStarted = false
                if (!g.requestMtu(247)) { discoveryStarted = true; g.discoverServices() }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val r = ready
                if (r != null && !r.isCompleted) r.completeExceptionally(IOException("BLE disconnected (status $status)"))
                writeLock.release()
                lost("Bluetooth connection lost (status $status)")
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtuPayload = (mtu - 3).coerceAtLeast(20)
            log("MTU $mtu (payload $mtuPayload)")
            if (!discoveryStarted) { discoveryStarted = true; g.discoverServices() }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val r = ready ?: return
            if (r.isCompleted || txChar != null) return
            if (status != BluetoothGatt.GATT_SUCCESS) { r.completeExceptionally(IOException("Service discovery failed ($status)")); return }
            for (s in g.services) {
                log("service ${s.uuid}")
                for (c in s.characteristics) log("  char ${c.uuid} props=0x%02X".format(c.properties))
            }
            val pair = pickCharacteristics(g) ?: run {
                r.completeExceptionally(IOException("No serial (write+notify) service found on this device")); return
            }
            val (tx, notifiers) = pair
            txChar = tx
            writeNoResponse = tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0 &&
                tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0
            log("Using TX ${tx.uuid}, RX " + notifiers.joinToString { it.uuid.toString().take(8) })
            pendingCccd.clear(); pendingCccd.addAll(notifiers)
            enableNextNotification(g)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (d.uuid != CCCD) return
            if (status != BluetoothGatt.GATT_SUCCESS) log("CCCD ${d.characteristic.uuid} status $status")
            enableNextNotification(g)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            lastWriteStatus = status
            writeLock.release()
        }

        @Deprecated("API < 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") val v = c.value ?: return
            onIncoming(c, v)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            onIncoming(c, value)
        }
    }

    private fun enableNextNotification(g: BluetoothGatt) {
        while (pendingCccd.isNotEmpty()) {
            val c = pendingCccd.removeFirst()
            g.setCharacteristicNotification(c, true)
            val cccd = c.getDescriptor(CCCD) ?: continue
            val value = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            writeDescriptorCompat(g, cccd, value)
            return // continue in onDescriptorWrite
        }
        ready?.complete(Unit)
    }

    private fun pickCharacteristics(g: BluetoothGatt): Pair<BluetoothGattCharacteristic, List<BluetoothGattCharacteristic>>? {
        // ChameleonTiny (Pro) BLE module: write 0x0002, notifications on 0x0003 and 0x0004
        g.getService(TINY_SERVICE)?.let { s ->
            val tx = s.getCharacteristic(TINY_WRITE)
            val rxs = listOfNotNull(s.getCharacteristic(TINY_NOTIFY), s.getCharacteristic(TINY_CTRL))
            if (tx != null && rxs.isNotEmpty()) return tx to rxs
        }
        g.getService(NUS_SERVICE)?.let { s ->
            val tx = s.getCharacteristic(NUS_RX_WRITE); val rxc = s.getCharacteristic(NUS_TX_NOTIFY)
            if (tx != null && rxc != null) return tx to listOf(rxc)
        }
        val writeMask = BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
        val notifyMask = BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE
        for (s in g.services) {
            if (isStandard(s.uuid)) continue
            val tx = s.characteristics.firstOrNull { it.properties and writeMask != 0 }
            val rxc = s.characteristics.firstOrNull { it.properties and notifyMask != 0 }
            if (tx != null && rxc != null) return tx to listOf(rxc)
        }
        return null
    }

    /**
     * Like ProxGrind's own app: bond first (the Tiny's module only opens the UART
     * after encryption), then connect. A failed bond still falls through to a plain connect.
     */
    suspend fun open(timeoutMs: Long = 15000) {
        if (device.bondState != BluetoothDevice.BOND_BONDED) {
            try { ensureBonded() } catch (e: Exception) { log("Pairing failed (${e.message}); connecting without bond") }
        }
        connectOnce(timeoutMs)
    }

    private suspend fun connectOnce(timeoutMs: Long) {
        closed = false
        txChar = null
        val r = CompletableDeferred<Unit>()
        ready = r
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("connectGatt failed")
        try { withTimeout(timeoutMs) { r.await() } } catch (e: Exception) {
            closed = true
            gatt?.let { runCatching { it.disconnect() }; runCatching { it.close() } }
            gatt = null
            throw e
        }
        // Some bridges need a moment after enabling notifications.
        kotlinx.coroutines.delay(300)
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { queryModuleInfo(); probeMode() }
        } catch (e: Exception) {
            closed = true
            gatt?.let { runCatching { it.disconnect() }; runCatching { it.close() } }
            gatt = null
            throw e
        }
        established = true
        lostFired.set(false)
        ContextCompat.registerReceiver(context, adapterRcv, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /**
     * Pairs with the device. The Tiny's BLE module asks for a numeric passkey
     * confirmation (000000) during legacy pairing, so confirm it from the
     * ACTION_PAIRING_REQUEST broadcast instead of waiting for a system dialog.
     */
    private suspend fun ensureBonded() {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return
        log("Pairing with ${device.address} - auto-confirming the module's passkey")
        val done = CompletableDeferred<Int>()
        val bondRcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                @Suppress("DEPRECATION")
                val d: BluetoothDevice? = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                if (d?.address != device.address) return
                val st = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                if (st == BluetoothDevice.BOND_BONDED || st == BluetoothDevice.BOND_NONE) done.complete(st)
            }
        }
        val pairRcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                @Suppress("DEPRECATION")
                val d: BluetoothDevice? = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                if (d?.address != device.address) return
                val variant = i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)
                val key = i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY, -1)
                log("Pairing request variant=$variant key=$key - sending passkey/confirmation")
                try {
                    // Send the actual passkey value first. The module's legacy
                    // pairing asks for passkey 000000 even though its auth bits
                    // say No MITM; a bare confirmation is not enough for it.
                    val m = BluetoothDevice::class.java
                        .getDeclaredMethod("setPasskey", Int::class.javaPrimitiveType)
                    m.isAccessible = true
                    m.invoke(device, 0)
                    log("setPasskey(0) sent")
                } catch (e: Exception) {
                    log("setPasskey failed: ${e.message}")
                }
                try {
                    val m = BluetoothDevice::class.java
                        .getDeclaredMethod("setPairingConfirmation", Boolean::class.javaPrimitiveType)
                    m.isAccessible = true
                    m.invoke(device, true)
                    log("setPairingConfirmation(true) sent")
                } catch (e: Exception) {
                    log("setPairingConfirmation failed: ${e.message}")
                }
                try {
                    val m = BluetoothDevice::class.java.getDeclaredMethod("setPin", ByteArray::class.java)
                    m.isAccessible = true
                    m.invoke(device, "000000".toByteArray())
                    log("setPin(000000) sent")
                } catch (e: Exception) {
                    log("setPin failed: ${e.message}")
                }
                // Never abortBroadcast(): Android 17 refuses the silent confirmation above, and
                // aborting would also suppress the system "Pair" dialog, the path that works.
            }
        }
        ContextCompat.registerReceiver(context, bondRcv, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(context, pairRcv, IntentFilter(BluetoothDevice.ACTION_PAIRING_REQUEST), ContextCompat.RECEIVER_EXPORTED)
        try {
            // Set the legacy PIN before bond so the stack uses the PIN/passkey
            // path instead of treating the module as a Just Works device.
            try {
                val m = BluetoothDevice::class.java.getDeclaredMethod("setPin", ByteArray::class.java)
                m.isAccessible = true
                m.invoke(device, "000000".toByteArray())
                log("Pre-set pairing PIN 000000")
            } catch (e: Exception) {
                log("Pre-set PIN failed: ${e.message}")
            }
            try {
                val m = BluetoothDevice::class.java
                    .getDeclaredMethod("setPasskey", Int::class.javaPrimitiveType)
                m.isAccessible = true
                m.invoke(device, 0)
                log("Pre-set pairing passkey 000000")
            } catch (e: Exception) {
                log("Pre-set passkey failed: ${e.message}")
            }
            log("Hold button A (left) now - pairing in $PAIR_LEAD_S seconds")
            for (left in PAIR_LEAD_S downTo 1) {
                onPairing(PairStep.HoldButton(left))
                kotlinx.coroutines.delay(1000)
            }
            onPairing(PairStep.Confirm)
            if (!device.createBond() && device.bondState != BluetoothDevice.BOND_BONDING) throw IOException("Could not start pairing")
            val st = withTimeout(90_000) { done.await() }
            if (st != BluetoothDevice.BOND_BONDED) throw IOException("Pairing failed or was cancelled")
            log("Paired")
            onPairing(null)
        } catch (e: Exception) {
            onPairing(PairStep.Failed)
            throw e
        } finally {
            runCatching { context.unregisterReceiver(bondRcv) }
            runCatching { context.unregisterReceiver(pairRcv) }
        }
    }

    override fun write(data: ByteArray) {
        if (framed == true) {
            var off = 0
            while (off < data.size) {
                val n = minOf(64, data.size - off)
                writeRaw(frame(0x75, data.copyOfRange(off, off + n)))
                off += n
            }
        } else writeRaw(data)
    }

    @Synchronized
    private fun writeRaw(data: ByteArray) {
        val g = gatt ?: throw IOException("Not connected")
        val c = txChar ?: throw IOException("Not connected")
        var off = 0
        while (off < data.size) {
            if (closed) throw IOException("Closed")
            val chunk = data.copyOfRange(off, minOf(data.size, off + mtuPayload))
            writeLock.drainPermits()
            if (!writeCharCompat(g, c, chunk)) {
                // GATT busy: back off briefly and retry
                Thread.sleep(10)
                if (!writeCharCompat(g, c, chunk)) {
                    val btOn = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled == true
                    if (!btOn) lost("Bluetooth was turned off on the phone")
                    throw IOException("BLE write rejected")
                }
            }
            if (!writeLock.tryAcquire(3, TimeUnit.SECONDS)) throw IOException("BLE write timeout")
            if (lastWriteStatus != BluetoothGatt.GATT_SUCCESS) throw IOException("BLE write status $lastWriteStatus")
            off += chunk.size
        }
    }

    private fun writeCharCompat(g: BluetoothGatt, c: BluetoothGattCharacteristic, v: ByteArray): Boolean {
        val type = if (writeNoResponse) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, v, type) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run { c.writeType = type; c.value = v; g.writeCharacteristic(c) }
        }
    }

    private fun writeDescriptorCompat(g: BluetoothGatt, d: BluetoothGattDescriptor, v: ByteArray) {
        if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, v)
        else @Suppress("DEPRECATION") run { d.value = v; g.writeDescriptor(d) }
    }

    override fun close() {
        closed = true
        runCatching { context.unregisterReceiver(adapterRcv) }
        writeLock.release()
        gatt?.let { runCatching { it.disconnect() }; runCatching { it.close() } }
        gatt = null
    }

    companion object {
        val TINY_SERVICE: UUID = UUID.fromString("51510001-7969-6473-6f40-6b6f6c6c6957")
        val TINY_WRITE: UUID = UUID.fromString("51510002-7969-6473-6f40-6b6f6c6c6957")
        val TINY_NOTIFY: UUID = UUID.fromString("51510003-7969-6473-6f40-6b6f6c6c6957")
        val TINY_CTRL: UUID = UUID.fromString("51510004-7969-6473-6f40-6b6f6c6c6957")
        val NUS_SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val NUS_RX_WRITE: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val NUS_TX_NOTIFY: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private fun isStandard(u: UUID) = u.toString().endsWith("-0000-1000-8000-00805f9b34fb") &&
            u.toString().substring(4, 8).let { it == "1800" || it == "1801" || it == "180a" || it == "180f" }
    }
}

class ProbeException(msg: String) : IOException(msg)

/** What the user must do while the app pairs with the Tiny, shown on the connect screen. */
sealed interface PairStep {
    /** Hold button A; createBond() starts when [secondsLeft] reaches 0. */
    data class HoldButton(val secondsLeft: Int) : PairStep
    /** Bonding started: keep holding A and accept Android's "Pair" dialog. */
    data object Confirm : PairStep
    data object Failed : PairStep
}

private const val PAIR_LEAD_S = 5
