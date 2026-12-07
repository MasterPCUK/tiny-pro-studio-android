package dev.janis.tinypro.device

import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.nfc.tech.NfcA

/**
 * Reads a MIFARE Classic card through the phone's NFC reader.
 *
 * Uses the recovered keys for the sectors they cover and a small set of common
 * default keys for the rest. Every successful key is written back into the
 * dump's sector trailer, so the Tiny can answer the reader's authentication.
 */
object NfcClassicReader {
    enum class Error {
        NOT_MIFARE_CLASSIC,
        UNSUPPORTED_UID,
        UID_MISMATCH,
        UNSUPPORTED_SIZE,
        CONNECT_FAILED,
        READ_FAILED,
        NO_SECTORS,
    }

    data class Result(
        val dump: ByteArray?,
        /** Last four UID bytes, the value Crypto1/mfkey32 uses. */
        val authUid: Int,
        /** Full UID, 8 or 14 hex digits. */
        val uidHex: String,
        val uidSize: Int,
        val sectorsRead: Int,
        val sectorsTotal: Int,
        val unreadSectors: List<Int>,
        val keysApplied: Int,
        val error: Error? = null,
    )

    /** Common public transport/default keys. */
    private val DEFAULT_KEYS = longArrayOf(
        0xFFFFFFFFFFFFL,
        0xA0A1A2A3A4A5L,
        0xD3F7D3F7D3F7L,
        0x000000000000L,
    )

    fun read(
        tag: Tag,
        keys: List<RecoveredKey>,
        onProgress: (sector: Int, total: Int) -> Unit = { _, _ -> },
    ): Result {
        val id = tag.id
        val uidInfo = MifareDump.uidInfo(id)
            ?: return failure(Error.UNSUPPORTED_UID, id)
        val cardKeys = keys.filter { it.uid == uidInfo.authUid }
        if (keys.isNotEmpty() && cardKeys.isEmpty()) {
            return Result(
                null, uidInfo.authUid, uidInfo.hex, uidInfo.size,
                0, 0, emptyList(), 0, Error.UID_MISMATCH,
            )
        }

        val mc = MifareClassic.get(tag)
            ?: return Result(
                null, uidInfo.authUid, uidInfo.hex, uidInfo.size,
                0, 0, emptyList(), 0, Error.NOT_MIFARE_CLASSIC,
            )

        try {
            mc.connect()
        } catch (e: Exception) {
            return Result(
                null, uidInfo.authUid, uidInfo.hex, uidInfo.size,
                0, 0, emptyList(), 0, Error.CONNECT_FAILED,
            )
        }

        try {
            val size = mc.size
            if (!MifareDump.isClassic(size)) {
                return Result(
                    null, uidInfo.authUid, uidInfo.hex, uidInfo.size,
                    0, 0, emptyList(), 0, Error.UNSUPPORTED_SIZE,
                )
            }
            val sectors = mc.sectorCount
            val dump = ByteArray(size) { 0xFF.toByte() }
            // Keep a usable block 0 if sector 0 itself cannot be read.
            fillBlockZero(dump, id, NfcA.get(tag), uidInfo.size)

            val used = ArrayList<RecoveredKey>()
            val unread = ArrayList<Int>()
            var readCount = 0

            for (sector in 0 until sectors) {
                onProgress(sector, sectors)
                val usedKey = authenticate(mc, sector, cardKeys.filter { it.sector == sector })
                if (usedKey == null) {
                    unread += sector
                    continue
                }
                try {
                    val first = mc.sectorToBlock(sector)
                    val count = mc.getBlockCountInSector(sector)
                    for (block in first until first + count) {
                        val data = mc.readBlock(block)
                        if (data.size != 16) throw IllegalStateException("block size ${data.size}")
                        System.arraycopy(data, 0, dump, block * 16, 16)
                    }
                    readCount++
                    val block = MifareDump.firstBlockOfSector(sector, size)
                    if (block != null) {
                        used += RecoveredKey(uidInfo.authUid, block, usedKey.first, usedKey.second)
                    }
                } catch (e: Exception) {
                    unread += sector
                }
            }

            if (readCount == 0) {
                return Result(
                    null, uidInfo.authUid, uidInfo.hex, uidInfo.size,
                    0, sectors, unread, 0, Error.NO_SECTORS,
                )
            }

            // Write the keys that actually authenticated each sector into the
            // trailers, so the emulated card can authenticate to the reader.
            // `used` wins over `cardKeys`: a sector may read with a default key
            // even when a (wrong, superseded) key was recovered for it, and the
            // recovered keys only fill in sector/key-types that weren't read.
            val allKeys = (used + cardKeys).distinctBy { it.sector to it.keyType }
            val match = MifareDump.apply(dump, allKeys)
            return Result(
                dump = dump,
                authUid = uidInfo.authUid,
                uidHex = uidInfo.hex,
                uidSize = uidInfo.size,
                sectorsRead = readCount,
                sectorsTotal = sectors,
                unreadSectors = unread,
                keysApplied = match.keys.size,
            )
        } catch (e: Exception) {
            return Result(
                null, uidInfo.authUid, uidInfo.hex, uidInfo.size,
                0, 0, emptyList(), 0, Error.READ_FAILED,
            )
        } finally {
            runCatching { mc.close() }
        }
    }

    /**
     * Rebuilds the manufacturer block for the fallback dump. 7-byte Classic
     * cards store UID0..UID6, SAK, ATQA; they have no BCC in block 0.
     */
    private fun fillBlockZero(dump: ByteArray, id: ByteArray, nfcA: NfcA?, uidSize: Int) {
        if (dump.size < 16 || id.size !in setOf(4, 7)) return
        for (i in id.indices) dump[i] = id[i]

        val atqa = runCatching { nfcA?.atqa }.getOrNull()
        val sak = runCatching { nfcA?.sak?.toInt() }.getOrNull() ?: 0
        if (uidSize == 7) {
            dump[7] = (sak or 0x80).toByte()
            if (atqa != null && atqa.size >= 2) {
                dump[8] = atqa[0]
                dump[9] = atqa[1]
            }
        } else {
            dump[4] = (id[0].toInt() xor id[1].toInt() xor id[2].toInt() xor id[3].toInt()).toByte()
            dump[5] = (sak or 0x80).toByte()
            if (atqa != null && atqa.size >= 2) {
                dump[6] = atqa[0]
                dump[7] = atqa[1]
            }
        }
    }

    /** Tries the recovered keys first, then common defaults. Returns the key that worked. */
    private fun authenticate(
        mc: MifareClassic,
        sector: Int,
        recovered: List<RecoveredKey>,
    ): Pair<Char, Long>? {
        for (key in recovered) {
            if (auth(mc, sector, key.keyType, key.key)) return key.keyType to key.key
        }
        // Recovered keys should cover the reader's sectors, but defaults let
        // us fill in the card's remaining sectors.
        for (key in DEFAULT_KEYS) {
            if (auth(mc, sector, 'A', key)) return 'A' to key
        }
        for (key in DEFAULT_KEYS) {
            if (auth(mc, sector, 'B', key)) return 'B' to key
        }
        return null
    }

    private fun auth(mc: MifareClassic, sector: Int, type: Char, key: Long): Boolean =
        runCatching {
            if (type == 'B') {
                mc.authenticateSectorWithKeyB(sector, MifareDump.keyBytes(key))
            } else {
                mc.authenticateSectorWithKeyA(sector, MifareDump.keyBytes(key))
            }
        }.getOrDefault(false)

    private fun failure(error: Error, id: ByteArray): Result {
        val uid = MifareDump.uidInfo(id)
        return Result(
            dump = null,
            authUid = uid?.authUid ?: 0,
            uidHex = uid?.hex ?: "",
            uidSize = uid?.size ?: 0,
            sectorsRead = 0,
            sectorsTotal = 0,
            unreadSectors = emptyList(),
            keysApplied = 0,
            error = error,
        )
    }
}
