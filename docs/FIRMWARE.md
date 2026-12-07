# Tiny Pro firmware

What runs on the Tiny Pro, where its source and binaries live, and how to back up,
rebuild, flash and restore it.

## What is on the device

```
VERSION? -> ChameleonMini RevG compiled at 261206 21:13:49(cfa533c) using LUFA 151115 with AVR-GCC 16.2.0.
```

| | |
|---|---|
| MCU | ATxmega128A4U (AVR) |
| Base | [RfidResearchGroup/ChameleonMini](https://github.com/RfidResearchGroup/ChameleonMini), branch `proxgrind`, commit **f524d97** |
| Local changes | MIFARE Classic auth UID buffer fix, reader clone UID fix (2026-08-30); 7-byte/4K detection configs, 7-byte SAKMODE offsets and 4K detection-logging fix (2026-12-06) |
| Extra commands vs. stock RevG | `UIDMODE`, `SAKMODE`, `LEDMODE`, `DETECTION`, `BAUDRATE`, `CLONE`, `CLONE_MFU` (from the proxgrind branch) |
| Slots | 8 physical slots, 8 KB card memory each. `SETTING=9` is a hidden extra slot with no memory; the app ignores it |
| BLE | Separate FN Star BLE module (fw 2020-03-29 V2.1) bridged to the AVR UART. See [BLE-PAIRING.md](BLE-PAIRING.md) |
| USB | `16d0:04b2` CDC serial (`/dev/ttyACM0`). DFU bootloader is `03eb:2fde` |

## Where the source and binaries are

Local checkout: `~/Development/ChameleonMini`, branch **`tinypro`**, on top of upstream `f524d97`.

| Commit (branch `tinypro`) | Contents |
|---|---|
| Tiny Pro: fixes and tooling in the running build | Source changes in the **flashed** build, plus `Software/chambackup.py`, tests, udev rules |
| Diagnostics: UARTSTAT command | BLE UART debug command. **Not** in the flashed build |
| Prebuilt rollback firmware | `Firmware/build-backup-f524d97-20260830/` with `.hex`, `.eep`, `.bin`, `.elf` and `SHA256SUMS` |
| Current build | `Firmware/Chameleon-Mini/Chameleon-RevG.hex` / `.eep`, built from `tinypro` with the 7-byte/4K detection changes |
| Slot settings snapshot 2026-12-05 | `Dumps/backup-20261205/meta.json`: global settings + per-slot CONFIG/UID/ATQA/SAK/size. **No card data**: memory dumps are deliberately not committed (kept local only, listed in `.git/info/exclude`) |

Flash the current `Firmware/Chameleon-Mini/Chameleon-RevG.hex` for the 7-byte/4K detection
support. The `build-backup-f524d97-20260830` files are the previous known-good build for
rollback. Rebuilding with a different compiler produces a different binary.

## Back up the slots first (always)

Flashing **erases all slot memory and the EEPROM settings**. Back up over USB first.
The `.bin` dumps stay on this PC (don't commit them). `meta.json` is the part worth committing:

```sh
cd ~/Development/ChameleonMini/Software
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt   # once
.venv/bin/python chambackup.py ../Dumps/backup-$(date +%Y%m%d)
```

Or from the phone: Slots tab → each slot → **Backup**, which saves to the app's dump library.
Then export the dumps.

Write down the global settings too (`chamtool.py --info --setting --config --uid`, or
copy them from `meta.json`): button actions, LED actions, `LOGMODE`, `THRESHOLD`, `TIMEOUT`.

## Flash

Requires `avrdude` (≥ 7 with `flip2`) and `pyusb` for the final "start application" step.
The udev rules in `Drivers/98-ChameleonMini.rules` give your user access to the
runtime tty and to the DFU device:

```sh
sudo cp ~/Development/ChameleonMini/Drivers/98-ChameleonMini.rules /etc/udev/rules.d/
sudo udevadm control --reload && sudo udevadm trigger
```

1. Plug the Tiny into the PC over USB.
2. Enter the bootloader: send `UPGRADE` on the terminal
   (`.venv/bin/python chamtool.py --upgrade`, or `printf 'UPGRADE\r\n' > /dev/ttyACM0`).
   `lsusb` should now show `03eb:2fde`.
3. Flash:
   ```sh
   cd ~/Development/ChameleonMini/Firmware/build-backup-f524d97-20260830
   sha256sum -c SHA256SUMS
   avrdude -p atxmega128a4u -c flip2 -P usb -U application:w:Chameleon-RevG.hex:i
   ```
4. Leave the bootloader and start the app. Either unplug and replug the Tiny, or send FLIP
   "start application" with pyusb:
   ```python
   import usb.core
   d = usb.core.find(idVendor=0x03eb, idProduct=0x2fde)
   # FLIP v2 "start application": DFU_DNLOAD [04 03 00], then an empty DFU_DNLOAD
   d.ctrl_transfer(0x21, 0x01, 0, 0, bytes([0x04, 0x03, 0x00]))
   try:
       d.ctrl_transfer(0x21, 0x01, 0, 0, b"")
   except usb.core.USBError:
       pass  # the device resets and drops off the bus here, so an error is expected
   ```
   If that fails, replugging always works.
5. Check: `VERSION?` should report the `260830 21:13:57(f524d97)` build string above.

## Restore slots after flashing

Per slot, over USB with `chamtool.py`, using the values from `meta.json`. If you still have a
local `.bin` dump, add `--upload ../Dumps/backup-YYYYMMDD/slot6.bin` at the end:

```sh
.venv/bin/python chamtool.py --setting 6 --config MF_CLASSIC_1K --uid <UID from meta.json>
```

Or from the phone (BLE, USB unplugged): Slots tab → slot → set the **Card identity**
(→ **Load dump** if you have one). Simplest for your own keys: Reader tab → **Start reading** → **Copy to a slot…**. Restore the global settings last (Settings tab, or `LBUTTON=…`, `RBUTTON=…`, etc.).

## Rebuild from source (optional)

```sh
cd ~/Development/ChameleonMini/Firmware/Chameleon-Mini
make            # needs avr-gcc, avr-libc; output: Chameleon-RevG.hex/.eep
```
To get the build that is on the device, check out `tinypro~1` (the commit before the UARTSTAT
diagnostics) or revert that commit. The diagnostics are harmless, but they aren't what is flashed.

## Tested: firmware is not the cause of the BLE problems

The official ProxGrind firmware (2020-06-22) was flashed and tested on 2026-12-05. BLE
failed in exactly the same way, so the AVR firmware wasn't the cause. The fix was
pairing plus the USB lock (see [BLE-PAIRING.md](BLE-PAIRING.md)). The device was then
flashed back to the build above.
