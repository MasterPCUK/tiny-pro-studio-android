package dev.janis.tinypro.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import dev.janis.tinypro.transport.Transport
import java.io.Closeable
import java.io.IOException

/** Minimal USB CDC-ACM driver (the Chameleon is a LUFA virtual serial port). */
class UsbCdc(private val manager: UsbManager, val device: UsbDevice) : Transport {
    override val label: String get() = "USB · " + (device.productName ?: device.deviceName)
    private var conn: UsbDeviceConnection? = null
    private var ctrlIf: UsbInterface? = null
    private var dataIf: UsbInterface? = null
    private var epIn: UsbEndpoint? = null
    private var epOut: UsbEndpoint? = null
    private var thread: Thread? = null
    @Volatile private var running = false

    override val rx = RxBuffer()

    fun open() {
        val c = manager.openDevice(device) ?: throw IOException("Cannot open USB device (permission?)")
        for (i in 0 until device.interfaceCount) {
            val itf = device.getInterface(i)
            when (itf.interfaceClass) {
                UsbConstants.USB_CLASS_COMM -> if (ctrlIf == null) ctrlIf = itf
                UsbConstants.USB_CLASS_CDC_DATA -> if (dataIf == null) dataIf = itf
            }
        }
        val d = dataIf ?: run { c.close(); throw IOException("No CDC data interface") }
        for (i in 0 until d.endpointCount) {
            val ep = d.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep else epOut = ep
            }
        }
        if (epIn == null || epOut == null) { c.close(); throw IOException("Missing bulk endpoints") }
        ctrlIf?.let { c.claimInterface(it, true) }
        if (!c.claimInterface(d, true)) { c.close(); throw IOException("Cannot claim CDC interface") }

        val ctrlIndex = ctrlIf?.id ?: 0
        // SET_LINE_CODING: 115200 8N1 (ignored by USB CDC, but some stacks expect it)
        val lineCoding = byteArrayOf(0x00, 0xC2.toByte(), 0x01, 0x00, 0x00, 0x00, 0x08)
        c.controlTransfer(0x21, 0x20, 0, ctrlIndex, lineCoding, lineCoding.size, 500)
        // SET_CONTROL_LINE_STATE: DTR | RTS  (marks the terminal as connected)
        c.controlTransfer(0x21, 0x22, 0x03, ctrlIndex, null, 0, 500)

        conn = c
        running = true
        thread = Thread(::readLoop, "chameleon-usb-rx").apply { isDaemon = true; start() }
    }

    private fun readLoop() {
        val ep = epIn ?: return
        val buf = ByteArray(maxOf(ep.maxPacketSize, 64) * 16)
        while (running) {
            val c = conn ?: break
            val n = c.bulkTransfer(ep, buf, buf.size, 200)
            if (n > 0) rx.put(buf, n)
        }
    }

    override fun write(data: ByteArray) {
        val c = conn ?: throw IOException("Not connected")
        val ep = epOut ?: throw IOException("Not connected")
        var off = 0
        while (off < data.size) {
            val len = minOf(data.size - off, 4096)
            val n = c.bulkTransfer(ep, data, off, len, 2000)
            if (n < 0) throw IOException("USB write failed")
            off += n
        }
    }

    override fun close() {
        running = false
        thread?.join(500)
        thread = null
        conn?.let { c ->
            dataIf?.let { c.releaseInterface(it) }
            ctrlIf?.let { c.releaseInterface(it) }
            c.close()
        }
        conn = null
    }
}

/** Thread-safe growable byte FIFO with blocking reads. */
class RxBuffer {
    private val lock = Object()
    private var data = ByteArray(1 shl 14)
    private var start = 0
    private var end = 0

    fun put(src: ByteArray, n: Int) = synchronized(lock) {
        if (end + n > data.size) {
            val used = end - start
            if (used + n > data.size) data = data.copyOf(maxOf(data.size * 2, used + n))
            System.arraycopy(data, start, data, 0, used)
            start = 0; end = used
        }
        System.arraycopy(src, 0, data, end, n)
        end += n
        lock.notifyAll()
    }

    /** Returns next byte (0..255) or -1 on timeout. */
    fun read(timeoutMs: Long): Int = synchronized(lock) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (start == end) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return -1
            lock.wait(left)
        }
        data[start++].toInt() and 0xFF
    }

    fun drain(): ByteArray = synchronized(lock) {
        val out = data.copyOfRange(start, end)
        start = 0; end = 0
        out
    }
}
