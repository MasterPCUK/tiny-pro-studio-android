# Tiny Pro Studio

An open-source Android app for the **Chameleon Tiny Pro** NFC card emulator. Manage its 8 card
slots, read and copy your own cards and key fobs, and keep backups, over **Bluetooth LE** or
**USB-C**.

<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Slots">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="Reader">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Copy to a slot">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="200" alt="Pairing">
</p>

## Features

- **Slots:** see all 8 slots at a glance (card type, UID), switch the active one, edit UID and
  ATQA/SAK, read-only, back up, load a file, erase. Changes are saved on the Tiny straight away.
- **Reader:** put a card on the Tiny and the app tells you what it is: MIFARE Classic Mini / 1K / 4K
  (4- and 7-byte UID), Ultralight / NTAG, DESFire, smart cards, ID cards and bank cards. It also
  says whether the Tiny can act as that card. **Copy to a slot** in two taps.
- **Key recovery:** recover the MIFARE Classic sector keys a reader uses (mfkey32) from the
  Tiny's detection log, entirely on the phone. Supports 1K/4K cards with 4- and 7-byte UIDs.
  No server. Read the physical card with the phone's NFC, patch the keys into the dump, and load
  it into a slot (empty slots can be configured from the dump) — no PC.
- **Library:** card backups on the phone; import and export `.bin` / `.mfd` / `.dump` / `.eml`.
- **Settings:** button actions, LEDs, reader antenna, logging, in plain words. Raw terminal for experts.
- **Pairing guide** for the Tiny Pro's unusual Bluetooth pairing (hold button A).
- No internet permission, no tracking, no ads.

Only copy cards you own or are allowed to copy.

## Install

- **F-Droid:** coming soon.
- **GitHub:** download the APK from the latest [release](https://github.com/MasterPCUK/tiny-pro-studio-android/releases/latest).

Then open the app and follow **How to connect**, or read [docs/BLE-PAIRING.md](docs/BLE-PAIRING.md).
The Tiny Pro only pairs while **button A (the left button)** is held.

## Compatibility

- Chameleon Tiny Pro over Bluetooth LE or USB; Chameleon Tiny (non-Pro) over USB.
- ChameleonMini **RevG** firmware: the official ProxGrind firmware and custom RevG builds.
  Tested on a Tiny Pro with both. The matching custom firmware (with the 7-byte/4K detection
  logging that powers key recovery) is at
  **[chameleon-tiny-pro-firmware](https://github.com/MasterPCUK/chameleon-tiny-pro-firmware)**.
- Android 8.0 or newer.

## Docs

| | |
|---|---|
| [docs/USAGE.md](docs/USAGE.md) | What every tab and button does (and which device command it sends) |
| [docs/BLE-PAIRING.md](docs/BLE-PAIRING.md) | How pairing works, troubleshooting, protocol notes |
| [docs/BUILD.md](docs/BUILD.md) | Building, signing, releases |
| [docs/FIRMWARE.md](docs/FIRMWARE.md) | Firmware notes: flashing, backing up and restoring slots |
| [docs/PRIVACY.md](docs/PRIVACY.md) | Privacy policy |
| [CHANGELOG.md](CHANGELOG.md) | Release history |
| [tools/](tools/) | PC helpers: BLE pairing/terminal (Linux/BlueZ), USB slot backup/restore |

## Layout

```
app/src/main/java/dev/janis/tinypro/
  transport/  BleTransport, PairingReceiver, Transport interface
  usb/        USB CDC transport
  device/     Chameleon command layer, TagCatalog (card identification), DumpStore
  ui/         Compose screens (Slots, Reader, Library, Settings, Terminal, pairing guide)
fastlane/     store listing (F-Droid)
tools/        PC-side helpers
```

## Device notes

- **USB data and BLE don't mix:** once the Tiny receives USB data it ignores BLE input until
  it is power-cycled. Use a power-only charger while on BLE.
- Reader copying: the firmware's `CLONE` copies card type + UID (MIFARE Classic, Ultralight);
  `CLONE_MFU` also copies the first 64 bytes of Ultralight/NTAG memory. Classic sector data is
  not copied, so only systems that check just the UID accept the copy.
- Battery comes from the BLE bridge: unplugged it shows %, on USB it shows "Charging".

## License

[GPL-3.0](LICENSE). MIFARE Classic key recovery is a Kotlin port of crapto1 / mfkey32 from the
Proxmark3 project (GPL-3.0). Not affiliated with RfidResearchGroup / ProxGrind, the makers of the
Chameleon Tiny. "Chameleon" is used only to describe compatibility.
