package dev.janis.tinypro.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class Mfkey32Test {
    private fun i(hex: String): Int = hex.toLong(16).toInt()

    @Test
    fun `recovers key from published mfkey32v2 vector`() {
        val key = Mfkey32.recoverKey(
            uid = i("12345678"),
            nt0 = i("1AD8DF2B"),
            nr0Enc = i("1D316024"),
            ar0Enc = i("620EF048"),
            nt1 = i("30D6CB07"),
            nr1Enc = i("C52077E2"),
            ar1Enc = i("837AC61A"),
        )
        assertEquals(0xA0A1A2A3A4A5L, key)
    }

    @Test
    fun `recovers default key from published mfkey32v2 vector`() {
        val key = Mfkey32.recoverKey(
            uid = i("52B0F519"),
            nt0 = i("5417D1F8"),
            nr0Enc = i("4D545EA7"),
            ar0Enc = i("E15AC8C2"),
            nt1 = i("A1BA88C6"),
            nr1Enc = i("DAC1A7F4"),
            ar1Enc = i("5AE5C37F"),
        )
        assertEquals(0xFFFFFFFFFFFFL, key)
    }

    @Test
    fun `wrong pair does not produce a key`() {
        val key = Mfkey32.recoverKey(
            uid = i("12345678"),
            nt0 = i("1AD8DF2B"),
            nr0Enc = i("1D316024"),
            ar0Enc = i("620EF048"),
            nt1 = i("30D6CB07"),
            nr1Enc = i("C52077E2"),
            ar1Enc = i("11111111"),
        )
        assertNull(key)
    }

    @Test
    fun `detection log parses auth records`() {
        val raw = detectionLog(
            entry(0xC0, authPayload(0x60, 0, i("12345678"), i("1AD8DF2B"), i("1D316024"), i("620EF048"))),
            entry(0xA1, authPayload(0x69, 4, i("12345678"), i("30D6CB07"), i("C52077E2"), i("837AC61A"))),
        )

        val auths = DetectionLog.parse(raw)
        assertEquals(2, auths.size)

        val first = auths[0]
        assertEquals(i("12345678"), first.uid)
        assertEquals(0, first.block)
        assertEquals('A', first.keyType)
        assertEquals(false, first.nested)
        assertEquals(false, first.success)
        assertEquals(i("1AD8DF2B"), first.nt)
        assertEquals(i("1D316024"), first.nrEnc)
        assertEquals(i("620EF048"), first.arEnc)

        val second = auths[1]
        assertEquals(4, second.block)
        assertEquals('B', second.keyType)
        assertEquals(true, second.success)
    }

    @Test
    fun `empty detection log ignores xmodem padding`() {
        val raw = byteArrayOf(2, 0) + ByteArray(126) { 0x5A }
        assertEquals(0, DetectionLog.parse(raw).size)
    }

    @Test
    fun `detection log end to end recovers sector key`() {
        val raw = detectionLog(
            entry(0xC0, authPayload(0x60, 0, i("12345678"), i("1AD8DF2B"), i("1D316024"), i("620EF048"))),
            entry(0xC0, authPayload(0x60, 0, i("12345678"), i("30D6CB07"), i("C52077E2"), i("837AC61A"))),
        )
        val keys = DetectionLog.recoverKeys(DetectionLog.parse(raw))
        assertEquals(1, keys.size)
        assertEquals(0, keys[0].block)
        assertEquals(0, keys[0].sector)
        assertEquals('A', keys[0].keyType)
        assertEquals("A0A1A2A3A4A5", keys[0].keyHex)
    }

    @Test
    fun `blocks from the same sector are grouped into one key`() {
        val raw = detectionLog(
            entry(0xC0, authPayload(0x60, 0, i("12345678"), i("1AD8DF2B"), i("1D316024"), i("620EF048"))),
            entry(0xC0, authPayload(0x60, 1, i("12345678"), i("30D6CB07"), i("C52077E2"), i("837AC61A"))),
        )
        val keys = DetectionLog.recoverKeys(DetectionLog.parse(raw))
        assertEquals(1, keys.size)
        assertEquals(0, keys[0].sector)
        assertEquals("A0A1A2A3A4A5", keys[0].keyHex)
    }

    @Test
    fun `nested auth records are parsed but not used for recovery`() {
        val raw = detectionLog(
            entry(0xC0, authPayload(0x64, 0, i("12345678"), i("1AD8DF2B"), i("1D316024"), i("620EF048"))),
            entry(0xC0, authPayload(0x64, 0, i("12345678"), i("30D6CB07"), i("C52077E2"), i("837AC61A"))),
        )
        val auths = DetectionLog.parse(raw)
        assertEquals(2, auths.size)
        assertEquals(true, auths[0].nested)
        assertEquals(2, DetectionLog.nestedCount(auths))
        assertEquals(0, DetectionLog.recoverKeys(auths).size)
    }

    @Test
    fun `sector mapping handles 1K and 4K blocks`() {
        assertEquals(0, RecoveredKey(0, 0, 'A', 0).sector)
        assertEquals(1, RecoveredKey(0, 4, 'A', 0).sector)
        assertEquals(31, RecoveredKey(0, 124, 'A', 0).sector)
        assertEquals(32, RecoveredKey(0, 128, 'A', 0).sector)
        assertEquals(39, RecoveredKey(0, 240, 'A', 0).sector)
    }

    private fun authPayload(
        flags: Int,
        block: Int,
        uid: Int,
        nt: Int,
        nr: Int,
        ar: Int,
        at: Int = 0,
    ): ByteArray {
        val p = ByteArray(22)
        p[0] = flags.toByte()
        p[1] = block.toByte()
        putBe(p, 2, uid)
        putBe(p, 6, nt)
        putBe(p, 10, nr)
        putBe(p, 14, ar)
        putBe(p, 18, at)
        return p
    }

    private fun putBe(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value ushr 24).toByte()
        dst[offset + 1] = (value ushr 16).toByte()
        dst[offset + 2] = (value ushr 8).toByte()
        dst[offset + 3] = value.toByte()
    }

    private fun entry(type: Int, payload: ByteArray): ByteArray = byteArrayOf(
        type.toByte(),
        payload.size.toByte(),
        0,
        1,
    ) + payload

    private fun detectionLog(vararg entries: ByteArray): ByteArray {
        val body = entries.fold(ByteArray(0)) { acc, e -> acc + e }
        val end = 2 + body.size
        return byteArrayOf(
            (end and 0xFF).toByte(),
            ((end ushr 8) and 0xFF).toByte(),
        ) + body
    }
}
