package dev.janis.tinypro.device

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MifareDumpTest {
    private val uid = 0xB03C64B3.toInt()
    private val uid7Auth = 0x5A4A1391.toInt()
    private val uid7 = byteArrayOf(0x04, 0x9F.toByte(), 0xEB.toByte(), 0x5A, 0x4A, 0x13, 0x91.toByte())
    private val keyA = 0xA0A1A2A3A4A5L
    private val keyB = 0x010203040506L

    private fun dump4(size: Int, uidBytes: ByteArray = byteArrayOf(0xB0.toByte(), 0x3C, 0x64, 0xB3.toByte())): ByteArray {
        val data = ByteArray(size) { 0x55 }
        for (i in uidBytes.indices) data[i] = uidBytes[i]
        data[4] = (data[0].toInt() xor data[1].toInt() xor data[2].toInt() xor data[3].toInt()).toByte()
        data[5] = 0x08
        data[6] = if (size == 4096) 0x02 else 0x04
        data[7] = 0
        return data
    }

    private fun dump7(size: Int = 1024, uidBytes: ByteArray = uid7): ByteArray {
        val data = ByteArray(size) { 0x00 }
        for (i in uidBytes.indices) data[i] = uidBytes[i]
        // 7-byte block 0: UID0..6, SAK, ATQA. No BCC.
        data[7] = 0x88.toByte()
        data[8] = if (size == 4096) 0x42 else 0x44
        data[9] = 0
        // Default transport trailers, so applying keys has a realistic target.
        for (sector in 0 until if (size == 4096) 40 else 16) {
            val trailer = MifareDump.trailerOffset(sector, size) ?: continue
            for (i in 0..5) data[trailer + i] = 0xFF.toByte()
            data[trailer + 6] = 0x07
            data[trailer + 7] = 0x80.toByte()
            data[trailer + 8] = 0x69
            for (i in 10..15) data[trailer + i] = 0xFF.toByte()
        }
        return data
    }

    @Test
    fun `writes key A and B and keeps access bits`() {
        val data = dump4(1024)
        val trailer = MifareDump.trailerOffset(0, 1024)!!
        data[trailer + 6] = 0x7F
        data[trailer + 7] = 0x07
        data[trailer + 8] = 0x88.toByte()
        data[trailer + 9] = 0x40

        val match = MifareDump.apply(
            data,
            listOf(
                RecoveredKey(uid, 0, 'A', keyA),
                RecoveredKey(uid, 0, 'B', keyB),
            ),
        )

        assertEquals(null, match.error)
        assertEquals(2, match.keys.size)
        assertArrayEquals(
            byteArrayOf(0xA0.toByte(), 0xA1.toByte(), 0xA2.toByte(), 0xA3.toByte(), 0xA4.toByte(), 0xA5.toByte()),
            data.copyOfRange(trailer, trailer + 6),
        )
        assertEquals(0x7F, data[trailer + 6].toInt() and 0xFF)
        assertEquals(0x07, data[trailer + 7].toInt() and 0xFF)
        assertEquals(0x88, data[trailer + 8].toInt() and 0xFF)
        assertEquals(0x40, data[trailer + 9].toInt() and 0xFF)
        assertArrayEquals(
            byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06),
            data.copyOfRange(trailer + 10, trailer + 16),
        )
    }

    @Test
    fun `4K sector 32 uses the large-sector trailer`() {
        val data = dump4(4096)
        val trailer = MifareDump.trailerOffset(32, 4096)!!
        assertEquals(2288, trailer)
        val match = MifareDump.apply(data, listOf(RecoveredKey(uid, 128, 'A', keyA)))
        assertEquals(1, match.keys.size)
        assertEquals(0xA0, data[trailer].toInt() and 0xFF)
        assertEquals(0xA5, data[trailer + 5].toInt() and 0xFF)
    }

    @Test
    fun `mini sector 4 uses the last trailer`() {
        val data = dump4(320)
        val trailer = MifareDump.trailerOffset(4, 320)!!
        assertEquals(304, trailer)
        MifareDump.apply(data, listOf(RecoveredKey(uid, 16, 'B', keyB)))
        assertEquals(0x01, data[trailer + 10].toInt() and 0xFF)
        assertEquals(0x06, data[trailer + 15].toInt() and 0xFF)
    }

    @Test
    fun `keys for a different UID are not applied`() {
        val data = dump4(1024)
        val original = data.copyOf()
        val match = MifareDump.apply(
            data,
            listOf(RecoveredKey(0x12345678, 0, 'A', keyA)),
        )
        assertEquals(MifareDump.Error.UID_MISMATCH, match.error)
        assertEquals(0, match.keys.size)
        assertArrayEquals(original, data)
    }

    @Test
    fun `7-byte dump parses full UID and Crypto1 auth UID`() {
        val data = dump7(1024)
        val info = MifareDump.readUid(data)
        assertEquals(7, info?.size)
        assertEquals("049FEB5A4A1391", info?.hex)
        assertEquals(uid7Auth, info?.authUid)
        assertArrayEquals(uid7, info?.bytes)
    }

    @Test
    fun `7-byte keys match on the last four UID bytes`() {
        val data = dump7(1024)
        val trailer = MifareDump.trailerOffset(0, 1024)!!
        val match = MifareDump.apply(data, listOf(RecoveredKey(uid7Auth, 0, 'A', keyA)))
        assertEquals(null, match.error)
        assertEquals(1, match.keys.size)
        assertEquals(0xA0, data[trailer].toInt() and 0xFF)

        val wrong = dump7(1024)
        val wrongMatch = MifareDump.apply(wrong, listOf(RecoveredKey(0x049FEB5A, 0, 'A', keyA)))
        assertEquals(MifareDump.Error.UID_MISMATCH, wrongMatch.error)
    }

    @Test
    fun `4-byte UID starting with 88 is accepted`() {
        val data = dump4(1024, byteArrayOf(0x88.toByte(), 0x11, 0x22, 0x33))
        val info = MifareDump.readUid(data)
        assertEquals(4, info?.size)
        assertEquals("88112233", info?.hex)
        assertEquals(0x88112233.toInt(), info?.authUid)
    }

    @Test
    fun `7-byte UID starting with 88 is accepted`() {
        val data = dump7(1024, byteArrayOf(0x88.toByte(), 0x11, 0x22, 0x33, 0x44, 0x55, 0x66))
        val info = MifareDump.readUid(data)
        assertEquals(7, info?.size)
        assertEquals("88112233445566", info?.hex)
        assertEquals(0x33445566, info?.authUid)
    }

    @Test
    fun `4K 7-byte dump uses the large-sector trailer`() {
        val data = dump7(4096)
        val trailer = MifareDump.trailerOffset(32, 4096)!!
        val match = MifareDump.apply(data, listOf(RecoveredKey(uid7Auth, 128, 'A', keyA)))
        assertEquals(1, match.keys.size)
        assertEquals(0xA0, data[trailer].toInt() and 0xFF)
    }

    @Test
    fun `unsupported UID lengths are refused`() {
        assertNull(MifareDump.uidInfo(ByteArray(10)))
        val data = dump4(1024)
        data[6] = 0x44
        data[7] = 0x00
        // A 4-byte BCC plus 7-byte-looking ATQA is still a 4-byte card.
        assertEquals(4, MifareDump.readUid(data)?.size)
    }

    @Test
    fun `keys on sectors not present are skipped`() {
        val data = dump4(1024)
        val match = MifareDump.apply(data, listOf(RecoveredKey(uid, 128, 'A', keyA)))
        assertEquals(MifareDump.Error.NO_SECTORS, match.error)
        assertEquals(0, match.keys.size)
        assertEquals(1, match.skipped.size)
    }

    @Test
    fun `non-classic dump is refused`() {
        val match = MifareDump.match(ByteArray(64), listOf(RecoveredKey(uid, 0, 'A', keyA)))
        assertEquals(MifareDump.Error.NOT_CLASSIC, match.error)
        assertEquals(false, MifareDump.isClassic(64))
    }

    @Test
    fun `dump UID reads the full UID big endian`() {
        assertEquals(uid, MifareDump.readUid(dump4(1024))?.authUid)
        assertEquals("B03C64B3", MifareDump.readUid(dump4(1024))?.hex)
        assertEquals("B03C64B3", MifareDump.uidHex(uid))
    }

    @Test
    fun `classic config maps dump size and UID size`() {
        assertEquals("MF_CLASSIC_MINI_4B", MifareDump.classicConfig(320, 4))
        assertEquals("MF_CLASSIC_1K", MifareDump.classicConfig(1024, 4))
        assertEquals("MF_CLASSIC_1K_7B", MifareDump.classicConfig(1024, 7))
        assertEquals("MF_CLASSIC_4K", MifareDump.classicConfig(4096, 4))
        assertEquals("MF_CLASSIC_4K_7B", MifareDump.classicConfig(4096, 7))
        assertNull(MifareDump.classicConfig(1024, 10))
    }

    @Test
    fun `detection config maps card size and UID size`() {
        assertEquals("MF_DETECTION_1K", MifareDump.detectionConfig(1024, 4))
        assertEquals("MF_DETECTION_4K", MifareDump.detectionConfig(4096, 4))
        assertEquals("MF_DETECTION_1K_7B", MifareDump.detectionConfig(1024, 7))
        assertEquals("MF_DETECTION_4K_7B", MifareDump.detectionConfig(4096, 7))
        assertEquals("MF_DETECTION_1K", MifareDump.detectionConfig(320, 4))
        assertNull(MifareDump.detectionConfig(1024, 10))
    }

    @Test
    fun `first block mapping covers 1K 4K and mini sectors`() {
        assertEquals(0, MifareDump.firstBlockOfSector(0, 1024))
        assertEquals(60, MifareDump.firstBlockOfSector(15, 1024))
        assertEquals(124, MifareDump.firstBlockOfSector(31, 4096))
        assertEquals(128, MifareDump.firstBlockOfSector(32, 4096))
        assertEquals(240, MifareDump.firstBlockOfSector(39, 4096))
        assertEquals(16, MifareDump.firstBlockOfSector(4, 320))
        assertNull(MifareDump.firstBlockOfSector(5, 320))
    }

    @Test
    fun `key bytes are big endian`() {
        assertArrayEquals(
            byteArrayOf(0xA0.toByte(), 0xA1.toByte(), 0xA2.toByte(), 0xA3.toByte(), 0xA4.toByte(), 0xA5.toByte()),
            MifareDump.keyBytes(keyA),
        )
    }
}
