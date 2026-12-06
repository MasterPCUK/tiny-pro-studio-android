package dev.janis.tinypro.device

import dev.janis.tinypro.transport.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

data class Reply(val code: Int, val status: String, val text: String?) {
    val ok get() = code in 100..199
    override fun toString() = "$code:$status" + (text?.let { " | $it" } ?: "")
}

/** Card data returned by the reader firmware's IDENTIFY command. */
data class TagInfo(
    val type: String = "",
    val uid: String = "",
    val atqa: String = "",
    val sak: String = "",
)

class ChameleonException(msg: String) : IOException(msg)

enum class Dir { TX, RX, INFO, ERR }
data class TermLine(val dir: Dir, val text: String, val time: Long = System.currentTimeMillis())

/**
 * ChameleonMini RevG text protocol (as on the Tiny Pro):
 *   "CMD\r\n" -> "<code>:<status>\r\n" [+ "<text>\r\n" when code == 101]
 *   code 110 => XMODEM transfer follows (UPLOAD / DOWNLOAD / LOGDOWNLOAD / DETECTION?)
 */
class Chameleon(private val io: Transport, private val log: (TermLine) -> Unit) {
    private val mutex = Mutex()

    suspend fun cmd(command: String, timeoutMs: Long = 2500, trace: Boolean = true): Reply =
        mutex.withLock { withContext(Dispatchers.IO) { cmdLocked(command, timeoutMs, trace) } }

    /** "NAME?" -> text (or TRUE/FALSE for 120/121). */
    suspend fun get(name: String, timeoutMs: Long = 2500, trace: Boolean = true): String {
        val r = cmd("$name?", timeoutMs, trace)
        return when (r.code) {
            101 -> r.text.orEmpty()
            120, 121 -> r.status
            else -> throw ChameleonException("$name?: $r")
        }
    }

    suspend fun getOrNull(name: String): String? = runCatching { get(name) }.getOrNull()

    suspend fun set(name: String, value: String) {
        val r = cmd("$name=$value")
        if (!r.ok) throw ChameleonException("$name=$value: ${r.code} ${r.status}")
    }

    suspend fun options(name: String): List<String> {
        val r = cmd("$name=?")
        return if (r.code == 101) r.text.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
    }

    /**
     * Reader-mode card identification. The firmware sends the card type as the
     * regular 101 text and then prints ATQA, UID and SAK as three extra lines
     * that are outside the normal command framing, so consume them here.
     *
     * Returns null when no card is found (203 TIMEOUT) or the reader is not in
     * ISO14443A_READER mode.
     */
    suspend fun identify(timeoutMs: Long = 2500, trace: Boolean = true): TagInfo? =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val r = cmdLocked("IDENTIFY", timeoutMs, trace)
                if (r.code != 101) return@withContext null
                val type = r.text.orEmpty().trim().removeSuffix(".")
                val fields = mutableMapOf<String, String>()
                for (i in 0 until 3) {
                    val line = readLine(800) ?: break
                    if (trace) log(TermLine(Dir.RX, line))
                    val key = line.substringBefore(':', "").trim().uppercase()
                    if (key.isEmpty() || key.toIntOrNull() != null) break
                    fields[key] = line.substringAfter(':', "").trim().replace(" ", "").uppercase()
                }
                TagInfo(
                    type = type,
                    uid = fields["UID"].orEmpty(),
                    atqa = fields["ATQA"].orEmpty(),
                    sak = fields["SAK"].orEmpty(),
                )
            }
        }

    suspend fun exec(command: String, timeoutMs: Long = 2500): Reply {
        val r = cmd(command, timeoutMs)
        if (!r.ok) throw ChameleonException("$command: ${r.code} ${r.status}")
        return r
    }

    /** Runs a command that answers 110 and then sends data via XMODEM. */
    suspend fun xmodemDownload(command: String, progress: (Int) -> Unit = {}): ByteArray =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val r = cmdLocked(command, 2500)
                if (r.code != 110) throw ChameleonException("$command: $r")
                xmodemReceive(progress).also { log(TermLine(Dir.INFO, "XMODEM: received ${it.size} bytes")) }
            }
        }

    /** UPLOAD: sends [data] to the active slot's memory via XMODEM. */
    suspend fun xmodemUpload(data: ByteArray, progress: (Int) -> Unit = {}) =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val r = cmdLocked("UPLOAD", 2500)
                if (r.code != 110) throw ChameleonException("UPLOAD: $r")
                xmodemSend(data, progress)
                log(TermLine(Dir.INFO, "XMODEM: sent ${data.size} bytes"))
            }
        }

    // ---------------------------------------------------------------- internals

    private fun cmdLocked(command: String, timeoutMs: Long, trace: Boolean = true): Reply {
        val stray = io.rx.drain()
        if (stray.isNotEmpty() && trace) log(TermLine(Dir.RX, "(stray) " + printable(stray)))
        if (trace) log(TermLine(Dir.TX, command))
        io.write((command + "\r\n").toByteArray())
        val status = readLine(timeoutMs) ?: throw ChameleonException("Timeout waiting for reply to $command")
        if (trace) log(TermLine(Dir.RX, status))
        val code = status.substringBefore(':').trim().toIntOrNull() ?: -1
        val statusText = status.substringAfter(':', status)
        val text = if (code == 101) readLine(timeoutMs)?.also { if (trace) log(TermLine(Dir.RX, it)) } else null
        return Reply(code, statusText, text)
    }

    private fun readLine(timeoutMs: Long): String? {
        val sb = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return null
            val b = io.rx.read(left)
            if (b < 0) return null
            when (b) {
                '\n'.code -> if (sb.isNotEmpty()) return sb.toString()
                '\r'.code -> {}
                else -> sb.append(b.toChar())
            }
        }
    }

    private fun xmodemReceive(progress: (Int) -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        var expected = 1
        var timeouts = 0
        io.write(byteArrayOf(NAK))
        while (true) {
            when (val b = io.rx.read(3000)) {
                -1 -> {
                    if (++timeouts > 10) throw ChameleonException("XMODEM receive timeout")
                    io.write(byteArrayOf(NAK))
                }
                SOH -> {
                    val blk = io.rx.read(1000)
                    val nblk = io.rx.read(1000)
                    val block = ByteArray(128)
                    var okRead = blk >= 0 && nblk >= 0
                    var sum = 0
                    for (i in 0 until 128) {
                        val v = if (okRead) io.rx.read(1000) else -1
                        if (v < 0) { okRead = false; break }
                        block[i] = v.toByte(); sum += v
                    }
                    val cs = if (okRead) io.rx.read(1000) else -1
                    if (okRead && cs >= 0 && blk + nblk == 255 && (sum and 0xFF) == cs) {
                        if (blk == (expected and 0xFF)) {
                            out.write(block); expected++; progress(out.size())
                        }
                        timeouts = 0
                        io.write(byteArrayOf(ACK))
                    } else {
                        io.rx.drain()
                        io.write(byteArrayOf(NAK))
                    }
                }
                EOT -> { io.write(byteArrayOf(ACK)); return out.toByteArray() }
                CAN -> throw ChameleonException("XMODEM cancelled by device")
                else -> {}
            }
        }
    }

    private fun xmodemSend(data: ByteArray, progress: (Int) -> Unit) {
        // Wait for the receiver's initial NAK (the firmware polls with NAK).
        val deadline = System.currentTimeMillis() + 6000
        while (System.currentTimeMillis() < deadline) {
            val b = io.rx.read(500)
            if (b == NAK.toInt()) break
            if (b == CAN) throw ChameleonException("XMODEM cancelled by device")
        }
        val blocks = (data.size + 127) / 128
        for (n in 0 until blocks) {
            val chunk = ByteArray(128)
            val len = minOf(128, data.size - n * 128)
            System.arraycopy(data, n * 128, chunk, 0, len)
            val num = (n + 1) and 0xFF
            val packet = ByteArray(132)
            packet[0] = SOH.toByte(); packet[1] = num.toByte(); packet[2] = (255 - num).toByte()
            System.arraycopy(chunk, 0, packet, 3, 128)
            packet[131] = chunk.sumOf { it.toInt() and 0xFF }.toByte()
            var tries = 0
            while (true) {
                io.write(packet)
                val r = io.rx.read(3000)
                if (r == ACK.toInt()) break
                if (r == CAN) throw ChameleonException("XMODEM cancelled by device (data too large for slot?)")
                if (++tries >= 10) throw ChameleonException("XMODEM block ${n + 1} failed")
            }
            progress(minOf((n + 1) * 128, data.size))
        }
        var tries = 0
        while (true) {
            io.write(byteArrayOf(EOT.toByte()))
            if (io.rx.read(2000) == ACK.toInt()) break
            if (++tries >= 5) throw ChameleonException("XMODEM EOT not acknowledged")
        }
    }

    /** Aborts any XMODEM transfer the device may be stuck in. */
    suspend fun abortTransfer() = mutex.withLock {
        withContext(Dispatchers.IO) {
            io.write(byteArrayOf(CAN.toByte(), CAN.toByte(), CAN.toByte()))
            Thread.sleep(300)
            io.rx.drain()
        }
    }

    companion object {
        const val SOH = 0x01
        const val EOT = 0x04
        const val ACK: Byte = 0x06
        const val NAK: Byte = 0x15
        const val CAN = 0x18

        fun printable(b: ByteArray) = b.joinToString("") { c ->
            val v = c.toInt() and 0xFF
            if (v in 32..126) v.toChar().toString() else "\\x%02X".format(v)
        }
    }
}
