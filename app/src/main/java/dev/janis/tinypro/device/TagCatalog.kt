package dev.janis.tinypro.device

/**
 * Names a detected ISO 14443-A tag from ATQA/SAK/UID length and picks the slot CONFIG that
 * emulates it. Needed because the firmware's IDENTIFY table matches the ATQA exactly, so a
 * MIFARE Classic with a 7-byte UID (ATQA 0x0044, SAK 08) comes back as "Unknown card type" and
 * its CLONE refuses it, although the firmware can emulate it (MF_CLASSIC_1K_7B).
 */
object TagCatalog {
    data class Kind(
        val name: String,
        /** Slot CONFIG that emulates this tag, or null if the Tiny can't. */
        val config: String?,
        val family: Family,
    )

    enum class Family { CLASSIC, ULTRALIGHT, SMARTCARD, OTHER }

    /** IDENTIFY prints the ATQA as raw bytes, low byte first: "4400" is 0x0044, "0400" is 0x0004. */
    fun atqaValue(printed: String): Int? {
        val h = printed.filter { it.isLetterOrDigit() }
        if (h.length != 4) return null
        val lo = h.substring(0, 2).toIntOrNull(16) ?: return null
        val hi = h.substring(2, 4).toIntOrNull(16) ?: return null
        return lo or (hi shl 8)
    }

    /** ATQA as a normal 16-bit hex value ("4400" from IDENTIFY -> "0044"), matching the slot editor. */
    fun atqaDisplay(printed: String): String = atqaValue(printed)?.let { "%04X".format(it) } ?: printed.ifBlank { "—" }

    /** Friendly name for a slot CONFIG value; the raw value stays visible in the slot editor. */
    fun label(config: String): String = when (config.trim()) {
        "NONE", "" -> "Empty"
        "MF_CLASSIC_1K" -> "MIFARE Classic 1K"
        "MF_CLASSIC_1K_7B" -> "MIFARE Classic 1K (7-byte UID)"
        "MF_CLASSIC_4K" -> "MIFARE Classic 4K"
        "MF_CLASSIC_4K_7B" -> "MIFARE Classic 4K (7-byte UID)"
        "MF_CLASSIC_MINI_4B" -> "MIFARE Classic Mini"
        "MF_ULTRALIGHT" -> "MIFARE Ultralight / NTAG"
        "MF_ULTRALIGHT_C" -> "MIFARE Ultralight C"
        "MF_ULTRALIGHT_EV1_80B" -> "MIFARE Ultralight EV1 (80 bytes)"
        "MF_ULTRALIGHT_EV1_164B" -> "MIFARE Ultralight EV1 (164 bytes)"
        "MF_DETECTION_1K" -> "Key collector (Classic 1K)"
        "MF_DETECTION_4K" -> "Key collector (Classic 4K)"
        "MF_DETECTION_1K_7B" -> "Key collector (Classic 1K, 7-byte UID)"
        "MF_DETECTION_4K_7B" -> "Key collector (Classic 4K, 7-byte UID)"
        "ISO14443A_READER" -> "Card reader"
        "ISO14443A_SNIFF" -> "Sniffer"
        else -> config
    }

    fun describe(t: TagInfo): Kind {
        val atqa = atqaValue(t.atqa)
        val sak = t.sak.trim().toIntOrNull(16)
        val uidHex = t.uid.filter { it.isLetterOrDigit() }.uppercase()
        val uidLen = uidHex.length / 2
        // ATQA bits 7-6 only encode the UID size (single/double/triple): ignore them.
        val base = atqa?.and(0xFF3F)
        // A 4-byte UID starting with 0x08 is a random ID that changes on every read.
        val random = uidLen == 4 && uidHex.startsWith("08")
        val uid = when {
            random -> " · random UID"
            uidLen > 0 -> " · $uidLen-byte UID"
            else -> ""
        }
        fun classic(name: String, c4: String?, c7: String?) =
            Kind("$name$uid", if (random) null else when (uidLen) { 4 -> c4; 7 -> c7; else -> null }, Family.CLASSIC)
        return when {
            // Every entry of the firmware's CardIdentificationList (Reader14443A.c), UID size ignored,
            // plus the common variants it lacks (MIFARE Plus SL1, Classic 2K, SmartMX with Classic).
            sak == 0x09 && base == 0x0004 -> classic("MIFARE Classic Mini", "MF_CLASSIC_MINI_4B", null)
            sak == 0x08 && base == 0x0004 -> classic("MIFARE Classic 1K (or Plus SL1)", "MF_CLASSIC_1K", "MF_CLASSIC_1K_7B")
            sak == 0x88 && base == 0x0004 -> classic("MIFARE Classic 1K (Infineon)", "MF_CLASSIC_1K", "MF_CLASSIC_1K_7B")
            sak == 0x19 && base == 0x0002 -> Kind("MIFARE Classic 2K$uid", null, Family.CLASSIC)
            sak == 0x18 && base == 0x0002 -> classic("MIFARE Classic 4K (or Plus SL1)", "MF_CLASSIC_4K", "MF_CLASSIC_4K_7B")
            sak == 0x38 && (base == 0x0002 || base == 0x0008) -> classic("MIFARE Classic 4K emulation (phone / SmartMX)", "MF_CLASSIC_4K", "MF_CLASSIC_4K_7B")
            sak == 0x28 && base == 0x0004 -> classic("Smart card with MIFARE Classic 1K (JCOP / SmartMX)", "MF_CLASSIC_1K", "MF_CLASSIC_1K_7B")
            sak == 0x00 && base == 0x0004 -> Kind("MIFARE Ultralight / NTAG$uid", if (uidLen == 7) "MF_ULTRALIGHT" else null, Family.ULTRALIGHT)
            sak == 0x10 || sak == 0x11 -> Kind("MIFARE Plus (SL2)$uid", null, Family.OTHER)
            sak == 0x20 && base == 0x0304 -> Kind("MIFARE DESFire$uid", null, Family.SMARTCARD)
            sak == 0x20 && base == 0x0008 -> Kind("JCOP smart card$uid", null, Family.SMARTCARD)
            sak == 0x98 && base == 0x0002 -> Kind("Gemplus MPCOS$uid", null, Family.SMARTCARD)
            atqa == 0x0C00 || atqa == 0x000C -> Kind("Innovision Jewel / Topaz$uid", null, Family.OTHER)
            sak != null && sak and 0x20 != 0 -> Kind(
                if (random) "ID card, passport or bank card (contactless smart card)$uid"
                else "Smart card: DESFire, MIFARE Plus SL3, JCOP…$uid",
                null, Family.SMARTCARD,
            )
            else -> Kind(t.type.takeUnless { it.isBlank() || it.contains("unknown", true) } ?: "Unknown card$uid", null, Family.OTHER)
        }
    }

    /** Why a tag can't be copied, or null if it can. */
    fun whyNotClonable(t: TagInfo): String? {
        val k = describe(t)
        if (k.config != null) return null
        val uidHex = t.uid.filter { it.isLetterOrDigit() }
        return when {
            uidHex.length == 8 && uidHex.startsWith("08") ->
                "This card shows a new random UID on every read and is protected by cryptography (ID cards, passports, bank cards and phone wallets work this way). It can't be copied."
            k.family == Family.SMARTCARD -> "Smart cards are protected by cryptography. The Tiny can't act as this card."
            else -> "The Tiny has no emulation mode for this card type."
        }
    }

    /** 4-byte UID starting 0x08: a random ID, different on every read. */
    fun isRandomUid(t: TagInfo): Boolean = t.uid.filter { it.isLetterOrDigit() }.let { it.length == 8 && it.startsWith("08") }

    /** True when the firmware's own IDENTIFY could not name the tag (so its CLONE won't work). */
    fun firmwareKnows(t: TagInfo) = t.type.isNotBlank() && !t.type.contains("unknown", true)
}
