package dev.janis.tinypro

import dev.janis.tinypro.device.RecoveredKey
import dev.janis.tinypro.device.TagInfo
import dev.janis.tinypro.transport.PairStep
import java.security.SecureRandom

/**
 * Made-up device state for store screenshots (debug builds only, see MainActivity).
 * Every UID is freshly random, so no real card ever appears in a screenshot.
 */
internal object Demo {
    private val rnd = SecureRandom()

    private fun hex(n: Int, first: Int? = null): String {
        val b = ByteArray(n).also(rnd::nextBytes)
        if (first != null) b[0] = first.toByte()
        // 4-byte UIDs: avoid 0x08 (random-UID marker) and 0x88 (cascade tag) as first byte.
        if (n == 4 && (b[0] == 0x08.toByte() || b[0] == 0x88.toByte())) b[0] = 0x3A
        return b.joinToString("") { "%02X".format(it) }
    }

    val uid1 = hex(4)
    private val uid1Int = uid1.toLong(16).toInt()
    private val uid2 = hex(7, 0x04)
    private val uid3 = hex(7, 0x04)
    private val uid4 = hex(4)
    val readUid = hex(4)

    fun slots() = listOf(
        SlotInfo(1, "MF_CLASSIC_1K", uid1, "0004", "08", memSize = 1024, uidSize = 4, sakMode = "0"),
        SlotInfo(2, "MF_CLASSIC_1K_7B", uid2, "0044", "08", memSize = 1024, uidSize = 7, sakMode = "0"),
        SlotInfo(3, "MF_ULTRALIGHT", uid3, "0044", "00", memSize = 64, uidSize = 7),
        SlotInfo(4, "MF_CLASSIC_4K", uid4, "0002", "18", memSize = 4096, uidSize = 4, sakMode = "0"),
        SlotInfo(5, "ISO14443A_READER"),
        SlotInfo(6, "NONE"),
        SlotInfo(7, "NONE"),
        SlotInfo(8, "NONE"),
    )

    /** Library files with random content. */
    fun dumps() = listOf(
        "Office fob.bin" to 1024,
        "Gym card.bin" to 1024,
        "Bike locker tag.bin" to 64,
    ).map { (name, size) -> name to ByteArray(size).also(rnd::nextBytes) }

    /** A 1K dump whose UID matches the demo key-recovery results. */
    fun keyDump(): Pair<String, ByteArray> {
        val data = ByteArray(1024) { 0x55 }
        val uidBytes = uid1.chunked(2).map { it.toInt(16).toByte() }
        for (i in 0..3) data[i] = uidBytes[i]
        data[4] = (uidBytes[0].toInt() xor uidBytes[1].toInt() xor uidBytes[2].toInt() xor uidBytes[3].toInt()).toByte()
        return "Key test.bin" to data
    }

    fun state(scene: String, base: UiState): UiState {
        val connected = base.copy(
            conn = Conn.Connected,
            deviceName = "BLE · ChameleonTiny",
            version = "ChameleonMini RevG compiled at 260830 21:13:57(f524d97) using LUFA 151115 with AVR-GCC 16.1.0",
            rssi = "0 mV",
            batteryMv = 3950, batteryPct = 82,
            activeSlot = 1,
            threshold = 400,
            timeout = "5000 ms",
            ledMode = "1",
            buttons = mapOf("LBUTTON" to "CYCLE_SETTINGS", "LBUTTON_LONG" to "CYCLE_SETTINGS_DEC", "RBUTTON" to "CLONE", "RBUTTON_LONG" to "STORE_MEM"),
            leds = mapOf("LEDGREEN" to "SETTING_CHANGE", "LEDRED" to "FIELD_DETECTED"),
            logMode = "OFF",
            logMem = "14334 (from which 12286 non-volatile)",
            slots = slots(),
            configs = listOf("NONE", "MF_ULTRALIGHT", "MF_ULTRALIGHT_EV1_80B", "MF_ULTRALIGHT_EV1_164B", "MF_CLASSIC_1K", "MF_CLASSIC_1K_7B",
                "MF_CLASSIC_4K", "MF_CLASSIC_4K_7B", "MF_DETECTION_1K", "MF_DETECTION_4K",
                "MF_DETECTION_1K_7B", "MF_DETECTION_4K_7B", "ISO14443A_READER"),
            buttonActions = listOf("NONE", "UID_RANDOM", "CYCLE_SETTINGS", "CYCLE_SETTINGS_DEC", "STORE_MEM", "RECALL_MEM", "TOGGLE_FIELD", "CLONE"),
            ledFunctions = listOf("NONE", "POWERED", "SETTING_CHANGE", "FIELD_DETECTED"),
            logModes = listOf("OFF", "MEMORY"),
            showGuide = false, pairing = null, busy = null,
            savedBle = "00:00:00:00:00:00", savedBleName = "ChameleonTiny",
        )
        return when (scene) {
            "reader" -> connected.copy(
                activeSlot = AppViewModel.READER_SLOT,
                readerTag = TagInfo("MIFARE Classic 1K", readUid, "0400", "08"),
                readerPhase = ReaderPhase.Read,
            )
            "keys" -> connected.copy(
                keyRecoveryKeys = listOf(
                    RecoveredKey(uid1Int, 0, 'A', 0xFFFFFFFFFFFFL),
                    RecoveredKey(uid1Int, 0, 'B', 0xA0A1A2A3A4A5L),
                    RecoveredKey(uid1Int, 4, 'A', 0x010203040506L),
                ),
                keyRecoveryStatus = "Recovered keys: 3",
                keyRecoveryAttempts = 6,
            )
            "pairing" -> base.copy(conn = Conn.Connecting, pairing = PairStep.HoldButton(3), showGuide = false,
                savedBle = "00:00:00:00:00:00", savedBleName = "ChameleonTiny")
            "guide" -> base.copy(conn = Conn.Disconnected, showGuide = true, pairing = null,
                savedBle = "00:00:00:00:00:00", savedBleName = "ChameleonTiny")
            else -> connected
        }
    }
}
