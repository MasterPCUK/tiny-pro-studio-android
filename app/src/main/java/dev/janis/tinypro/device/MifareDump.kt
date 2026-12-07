package dev.janis.tinypro.device

/**
 * Writes recovered MIFARE Classic sector keys into a raw dump's sector trailers.
 *
 * Sector trailer layout (16 bytes):
 *   0..5   Key A
 *   6..9   access bits + GPB
 *   10..15 Key B
 *
 * The access bits are left alone. Keys are stored in the same byte order as the
 * 12-hex-digit value shown by the key-recovery screen.
 */
object MifareDump {
    enum class Error { NOT_CLASSIC, UNSUPPORTED_UID, UID_MISMATCH, NO_SECTORS }

    /**
     * UID information for a MIFARE Classic dump or NFC tag.
     *
     * [authUid] is the 4-byte value Crypto1/mfkey32 uses. For a 4-byte UID that
     * is UID0..UID3; for a 7-byte UID it is UID3..UID6.
     */
    data class UidInfo(
        val bytes: ByteArray,
        val hex: String,
        val authUid: Int,
        val size: Int,
    )

    data class Match(
        val dumpUid: UidInfo?,
        val keys: List<RecoveredKey>,
        val skipped: List<RecoveredKey>,
        val error: Error? = null,
    )

    fun isClassic(size: Int): Boolean = size == 320 || size == 1024 || size == 4096

    /**
     * Reads the UID from a classic dump.
     *
     * 4-byte block 0: UID0..3, BCC, SAK, ATQA, manufacturer data.
     * 7-byte block 0: UID0..6, SAK, ATQA, manufacturer data (no BCC).
     *
     * [sizeHint] is authoritative when it is 4 or 7 (NFC tag or slot UID size).
     */
    fun readUid(data: ByteArray, sizeHint: Int? = null): UidInfo? {
        if (!isClassic(data.size) || data.size < 16) return null

        val uidSize = sizeHint?.takeIf { it == 4 || it == 7 }
            ?: detectUidSize(data)
            ?: return null
        if (uidSize == 7 && data.size < 10) return null

        val uidBytes = data.copyOfRange(0, uidSize)
        // Crypto1 uses the last four UID bytes, and Android's MifareClassic
        // does the same for 7-byte tags.
        val authOffset = uidSize - 4
        return UidInfo(
            bytes = uidBytes,
            hex = toHex(uidBytes),
            authUid = beInt(data, authOffset),
            size = uidSize,
        )
    }

    /** UID from a tag ID (4 or 7 bytes), or null for an unsupported length. */
    fun uidInfo(id: ByteArray): UidInfo? {
        if (id.size != 4 && id.size != 7) return null
        val authOffset = id.size - 4
        return UidInfo(
            bytes = id.copyOf(),
            hex = toHex(id),
            authUid = beInt(id, authOffset),
            size = id.size,
        )
    }

    /**
     * Selects keys that belong to this dump's UID and whose sector exists in it.
     * Does not modify [data].
     */
    fun match(data: ByteArray, keys: List<RecoveredKey>): Match {
        if (!isClassic(data.size)) return Match(null, emptyList(), keys, Error.NOT_CLASSIC)
        val uid = readUid(data) ?: return Match(null, emptyList(), keys, Error.UNSUPPORTED_UID)

        val sameUid = keys.filter { it.uid == uid.authUid }
        if (sameUid.isEmpty()) return Match(uid, emptyList(), keys, Error.UID_MISMATCH)

        val applicable = ArrayList<RecoveredKey>()
        val skipped = ArrayList<RecoveredKey>()
        for (key in sameUid) {
            if (trailerOffset(key.sector, data.size) != null) applicable += key else skipped += key
        }
        return Match(
            dumpUid = uid,
            keys = applicable,
            skipped = skipped,
            error = if (applicable.isEmpty()) Error.NO_SECTORS else null,
        )
    }

    /** Applies [match]'s keys and returns what was written/skipped. */
    fun apply(data: ByteArray, keys: List<RecoveredKey>): Match {
        val match = match(data, keys)
        for (key in match.keys) {
            val trailer = trailerOffset(key.sector, data.size) ?: continue
            val offset = if (key.keyType == 'B') trailer + 10 else trailer
            writeKey(data, offset, key.key)
        }
        return match
    }

    /** Byte offset of the sector trailer, or null if the sector is not in this dump. */
    fun trailerOffset(sector: Int, size: Int): Int? = when (size) {
        320 -> if (sector in 0..4) (sector * 4 + 3) * 16 else null
        1024 -> if (sector in 0..15) (sector * 4 + 3) * 16 else null
        4096 -> when (sector) {
            in 0..31 -> (sector * 4 + 3) * 16
            in 32..39 -> (128 + (sector - 32) * 16 + 15) * 16
            else -> null
        }
        else -> null
    }

    /** First block of a sector, used to build a [RecoveredKey] for a sector. */
    fun firstBlockOfSector(sector: Int, size: Int): Int? = when (size) {
        320 -> if (sector in 0..4) sector * 4 else null
        1024 -> if (sector in 0..15) sector * 4 else null
        4096 -> when (sector) {
            in 0..31 -> sector * 4
            in 32..39 -> 128 + (sector - 32) * 16
            else -> null
        }
        else -> null
    }

    /** Emulation CONFIG for a classic dump, or null when there is no matching type. */
    fun classicConfig(size: Int, uidSize: Int): String? = when {
        size == 320 && uidSize == 4 -> "MF_CLASSIC_MINI_4B"
        size == 1024 && uidSize == 4 -> "MF_CLASSIC_1K"
        size == 1024 && uidSize == 7 -> "MF_CLASSIC_1K_7B"
        size == 4096 && uidSize == 4 -> "MF_CLASSIC_4K"
        size == 4096 && uidSize == 7 -> "MF_CLASSIC_4K_7B"
        else -> null
    }

    /** Detection CONFIG for a slot's card size and UID size. */
    fun detectionConfig(size: Int, uidSize: Int): String? = when {
        uidSize == 7 && size >= 4096 -> "MF_DETECTION_4K_7B"
        uidSize == 7 -> "MF_DETECTION_1K_7B"
        uidSize == 4 && size >= 4096 -> "MF_DETECTION_4K"
        uidSize == 4 -> "MF_DETECTION_1K"
        else -> null
    }

    fun uidHex(uid: Int): String = Integer.toHexString(uid).uppercase().padStart(8, '0')

    /** 48-bit key as the six bytes used by MIFARE Classic, big-endian. */
    fun keyBytes(key: Long): ByteArray = ByteArray(6) {
        (key ushr (40 - it * 8)).toByte()
    }

    private fun detectUidSize(data: ByteArray): Int? {
        val bcc4 = (data[0].toInt() xor data[1].toInt() xor data[2].toInt() xor data[3].toInt()).toByte()
        val atqa4 = le16(data, 6)
        val atqa7 = le16(data, 8)
        val plausible4 = data[4] == bcc4 && atqaMatches(atqa4, data.size, 4)
        val plausible7 = atqaMatches(atqa7, data.size, 7)

        if (plausible4 && !plausible7) return 4
        if (plausible7 && !plausible4) return 7
        if (plausible4) {
            // Both layouts look plausible. Block 0 byte 7 is the high ATQA
            // byte for a 4-byte card (normally 0) and the SAK for a 7-byte
            // card (normally 0x08/0x18/0x88/0x98).
            return if ((data[7].toInt() and 0xFF) == 0) 4 else 7
        }
        if (plausible7) return 7

        // Fall back for dumps with missing/odd ATQA bytes: a 4-byte card has
        // a matching BCC at byte 4, and its byte 7 is usually zero.
        if (data[4] == bcc4 && ((data[7].toInt() and 0xFF) == 0)) return 4
        return if (looksLikeSak(data[7])) 7 else 4
    }

    private fun atqaMatches(atqa: Int, dumpSize: Int, uidSize: Int): Boolean {
        val uidBits = (atqa ushr 6) and 0x3
        if (uidBits != if (uidSize == 7) 1 else 0) return false
        val base = atqa and 0xFF3F
        val expected = if (dumpSize == 4096) 0x0002 else 0x0004
        return base == expected
    }

    private fun looksLikeSak(byte: Byte): Boolean = (byte.toInt() and 0xFF) in setOf(
        0x08, 0x09, 0x18, 0x19, 0x28, 0x38, 0x88, 0x98, 0xB8,
    )

    private fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02X".format(it) }

    private fun writeKey(data: ByteArray, offset: Int, key: Long) {
        keyBytes(key).copyInto(data, offset)
    }

    private fun le16(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)

    private fun beInt(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 24) or
            ((b[offset + 1].toInt() and 0xFF) shl 16) or
            ((b[offset + 2].toInt() and 0xFF) shl 8) or
            (b[offset + 3].toInt() and 0xFF)
}
