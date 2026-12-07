package dev.janis.tinypro.device

/** One authentication attempt recorded by the firmware's MF_DETECTION mode. */
data class DetectionAuth(
    /** 4-byte UID as the reader saw it (the last four bytes for 7-byte UIDs). */
    val uid: Int,
    /** Block address the reader authenticated against. */
    val block: Int,
    /** 'A' or 'B'. */
    val keyType: Char,
    val nested: Boolean,
    val success: Boolean,
    /** Unencrypted card nonce. */
    val nt: Int,
    /** Encrypted reader nonce, as sent over the air. */
    val nrEnc: Int,
    /** Encrypted reader answer, as sent over the air. */
    val arEnc: Int,
)

data class RecoveredKey(
    val uid: Int,
    val block: Int,
    val keyType: Char,
    val key: Long,
) {
    val keyHex: String get() = java.lang.Long.toHexString(key).uppercase().padStart(12, '0')
    val uidHex: String get() = Integer.toHexString(uid).uppercase().padStart(8, '0')

    /** Sector number for MIFARE Classic 1K/4K block addresses. */
    val sector: Int get() = sectorOf(block)

    companion object {
        fun sectorOf(block: Int): Int = if (block < 128) block / 4 else 32 + (block - 128) / 16
    }
}

/**
 * The detection log is a sequence of firmware log entries:
 *
 *   4-byte header: type, length, systick high, systick low
 *   payload: `length` bytes
 *
 * Type 0xA1 is a successful authentication and 0xC0 a failed one. Both carry
 * the same 22-byte `AuthDataLog` payload:
 *
 *   [0]    0x60/0x61 (key A/B) | 0x04 nested | 0x08 authenticated
 *   [1]    block address
 *   [2..5] UID
 *   [6..9] card nonce (plain)
 *   [10..13] encrypted reader nonce
 *   [14..17] encrypted reader answer
 *   [18..21] encrypted card answer (zero on failure)
 *
 * The first two bytes of a DETECTION? download are the end offset of the log
 * inside the downloaded buffer, little-endian.
 */
object DetectionLog {
    private const val TYPE_AUTHED = 0xA1
    private const val TYPE_AUTH_FAIL = 0xC0
    private const val AUTH_PAYLOAD_SIZE = 22
    private const val FLAG_KEY_B = 0x01
    private const val FLAG_NESTED = 0x04
    private const val FLAG_AUTHED = 0x08

    fun parse(raw: ByteArray): List<DetectionAuth> {
        if (raw.size < 4) return emptyList()

        val storedEnd = (raw[0].toInt() and 0xFF) or ((raw[1].toInt() and 0xFF) shl 8)
        // 2 is a valid empty log; XMODEM pads the last block with arbitrary bytes.
        val end = storedEnd.takeIf { it in 2..raw.size } ?: raw.size

        val out = ArrayList<DetectionAuth>()
        var pos = 2
        while (pos + 4 <= end) {
            val type = raw[pos].toInt() and 0xFF
            if (type == 0x00) break // LOG_EMPTY: no length follows
            val length = raw[pos + 1].toInt() and 0xFF
            pos += 4
            if (pos + length > end) break

            if ((type == TYPE_AUTHED || type == TYPE_AUTH_FAIL) && length >= AUTH_PAYLOAD_SIZE) {
                val flags = raw[pos].toInt() and 0xFF
                val nt = beInt(raw, pos + 6)
                val nr = beInt(raw, pos + 10)
                val ar = beInt(raw, pos + 14)
                if (nt != 0 || nr != 0 || ar != 0) {
                    out += DetectionAuth(
                        uid = beInt(raw, pos + 2),
                        block = raw[pos + 1].toInt() and 0xFF,
                        keyType = if (flags and FLAG_KEY_B != 0) 'B' else 'A',
                        nested = flags and FLAG_NESTED != 0,
                        success = type == TYPE_AUTHED || flags and FLAG_AUTHED != 0,
                        nt = nt,
                        nrEnc = nr,
                        arEnc = ar,
                    )
                }
            }
            pos += length
        }
        return out
    }

    /**
     * Recovers the key for every (UID, sector, key type) group that has at
     * least two usable traces. Nested authentications are skipped: mfkey32v2
     * assumes a normal authentication.
     */
    fun recoverKeys(
        auths: List<DetectionAuth>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): List<RecoveredKey> {
        // Key A/B belongs to a sector, not to one block, so group by sector.
        // The first block seen is kept for display.
        val groups = auths
            .asSequence()
            .filter { !it.nested }
            .groupBy { Triple(it.uid, RecoveredKey.sectorOf(it.block), it.keyType) }
            .filterValues { list -> list.map { it.nt }.distinct().size >= 2 }

        val recovered = ArrayList<RecoveredKey>()
        var done = 0
        onProgress(0, groups.size)
        for ((identity, traces) in groups) {
            val distinct = traces.distinctBy { it.nt }
            var key: Long? = null
            var pairs = 0
            outer@ for (gap in 1 until distinct.size) {
                for (i in 0 until distinct.size - gap) {
                    if (pairs++ >= MAX_PAIRS_PER_GROUP) break@outer
                    val a = distinct[i]
                    val b = distinct[i + gap]
                    key = Mfkey32.recoverKey(
                        uid = identity.first,
                        nt0 = a.nt,
                        nr0Enc = a.nrEnc,
                        ar0Enc = a.arEnc,
                        nt1 = b.nt,
                        nr1Enc = b.nrEnc,
                        ar1Enc = b.arEnc,
                    )
                    if (key != null) break@outer
                }
            }
            if (key != null) {
                recovered += RecoveredKey(identity.first, traces.first().block, identity.third, key)
            }
            done++
            onProgress(done, groups.size)
        }
        return recovered
    }

    /** Number of recorded attempts that cannot be used by mfkey32v2. */
    fun nestedCount(auths: List<DetectionAuth>): Int = auths.count { it.nested }

    private fun beInt(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 24) or
            ((b[offset + 1].toInt() and 0xFF) shl 16) or
            ((b[offset + 2].toInt() and 0xFF) shl 8) or
            (b[offset + 3].toInt() and 0xFF)

    /**
     * Trying every pair is only useful when some traces are bad (for example a
     * reader that rotates keys). In practice the first pair of two taps works.
     */
    private const val MAX_PAIRS_PER_GROUP = 6
}
