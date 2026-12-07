# Changelog

## 1.1 (2026-12-07)
- **7-byte and 4K key recovery:** detection now supports `MF_DETECTION_1K`, `MF_DETECTION_4K`,
  `MF_DETECTION_1K_7B` and `MF_DETECTION_4K_7B`. The app picks the mode from the slot's UID length
  and memory size. For 7-byte cards, Crypto1/mfkey32 use the last four UID bytes, just like the
  firmware logs them; the results show both the full card UID and the auth UID. The slot's
  `SAKMODE` is preserved, and the detection config is stored while active so a reset in a reader's
  field does not silently stop logging.
- **Read a card with the phone's NFC:** Library → **Read card with phone…**. After key recovery, the
  app reads the physical MIFARE Classic card through the phone, using the recovered keys plus common
  defaults, writes the working keys into the dump and offers to load it into a slot. Works with
  4- and 7-byte UIDs. No MIFARE Classic Tool or PC needed when the phone supports MIFARE Classic.
- **Apply recovered keys to a dump:** Library → a MIFARE Classic dump → **Apply recovered keys…**.
  The app writes the keys into the matching sector trailers (Key A/B), keeps the access bits, saves
  a new `_keys` copy (the original is untouched) and opens the load-into-slot picker. Keys are
  matched on the card's Crypto1 auth UID (the last four bytes for 7-byte cards).
- **Load into an empty slot:** a full Classic dump can configure an empty slot as
  `MF_CLASSIC_MINI_4B`, `MF_CLASSIC_1K`, `MF_CLASSIC_1K_7B`, `MF_CLASSIC_4K` or
  `MF_CLASSIC_4K_7B`, then upload the dump and set the UID. Slots with the wrong UID length are
  disabled in the picker.
- **Key recovery (mfkey32):** Reader → Advanced tools → **Recover a reader's keys**. The app switches
  a slot to the matching detection CONFIG, clears the detection log, and asks you to tap the Tiny on
  the reader two or more times. It downloads `DETECTION?`, parses the firmware's 22-byte
  authentication records and recovers the reader's MIFARE Classic keys fully offline in Kotlin. The
  slot's previous `CONFIG`, UID and `SAKMODE` are restored; its card memory is untouched. Only use
  this on readers and cards you own or are allowed to test.

## 1.0.1 (2026-12-06)
- **Battery:** the app no longer keeps the Tiny busy while it's in the background. Polling stops
  right away, and after 1 minute the Bluetooth link is dropped so the Tiny can sleep; the app
  reconnects when you come back. Before, a backgrounded app kept the Tiny awake for hours.

## 1.0 (2026-12-06)
- **Pairing fix:** the app no longer swallows Android's pairing request (`abortBroadcast`), which
  hid the system "Pair" dialog. Android 17 refuses the silent confirmation, so that dialog is the
  only path that works. Verified from a forgotten bond on both the f524d97 build and the official
  ProxGrind 2020-06-22 firmware
- In-app "How to connect" guide (first launch and after a failed pairing) and a live
  "hold button A / tap Pair" card with countdown during pairing
- No automatic pairing attempt at app start: auto-reconnect only to a bonded Tiny
- Reader uses the hidden reader slot 9, leaving all 8 card slots free; Slots tab explains
  "LEDs 4 + 5 lit" (slot 9)
- Reader redesigned: **Start reading** stops after one card and shows the result at the top
  (name, UID with copy button, ATQA/SAK, can/can't copy and why); **Copy to a slot…** picker
  (empty slots first, "will be replaced" / "already this card"), then "Slot N is now this card".
  Raw tools moved under "Advanced reader tools"
- Card names from ATQA/SAK for every firmware IDENTIFY type plus 7-byte-UID Classic, Plus SL1,
  2K, SmartMX, random-UID ID cards/passports/bank cards; app-side clone for 7-byte-UID Classic
  (`MF_CLASSIC_1K_7B` + `UID=`)
- UX polish: friendly card-type names, green theme throughout, confirmations for erase / load file /
  type change / restore from flash, titled dialogs with action-named buttons, "Save/restore slot N
  to flash" (the firmware acts on the active slot only), empty Dumps state
- Connect screen: permission asked on Scan, Bluetooth-on request, only Tinies listed, signal bars,
  "No Tiny found" hint, one green status card (Searching / Connecting / Reading), Disconnect in ⋮ menu
- Background RSSI poll no longer floods the Terminal
- 4 tabs: Slots, Reader, Library, Settings (Terminal opens from Settings)
- Slot-by-slot progress dots while reading the Tiny
- Settings in plain words: button actions ("Next slot", "Save slot to flash"…), LED events, log
  modes, "Show the active slot on the LEDs" (LEDMODE), readable firmware/battery/log memory
- **Fix:** turning the phone's Bluetooth off went unnoticed (no GATT disconnect, writes failed
  silently). Now detected; auto-reconnect shows "Connection lost. Reconnecting (try N of 5)…"
  with Stop, and restores the active slot if the drop interrupted a slot scan
- **Fix:** slot edits, file loads, erase and app-side copies are now saved to flash at once; the
  firmware reloads slots from flash at power-up, so they could be lost on a reboot
- Independent UX review applied: plain-language progress/error messages (raw firmware text only in
  the terminal), consistent typography, TalkBack labels, whole-row switches, Library actions on tap
  and "Load into a slot…" with size check, "Remember this card", reader-mode banner with
  "Act as slot N again", slot editor Save changes / Discard, steady connect screen
- About section (version, responsible use, privacy, licenses); Android cloud backup off
- Pairing guide: animated A/B button diagram
- `UIDMODE` switch hidden when the firmware returns junk (official firmware)
- `tools/usb/tiny_backup.py`: back up / restore all slots + settings over USB
- Live reader: auto-detect tags, remember a tag (buzz on match), one-tap clone into a slot
  (`CLONE`, `CLONE_MFU`)
- Battery telemetry from the BLE bridge; shows "USB power" when plugged in
  (`CHARGING?` isn't wired on this firmware and is no longer used)
- Clearer card identity / MIFARE settings in the UI
- Docs: recovery runbook, usage guide, firmware guide; GitHub Actions builds signed APKs

## v1.0 (2026-12-05)
- First release with working BLE: bonding with the Tiny's non-standard legacy pairing
  (hold button A, confirm "Pair & connect"), slot scan, active-slot restore, terminal over BLE
- USB-C OTG transport
- Dump library with import/export (`.bin`, `.eml`)
- Release signing with a dedicated key
