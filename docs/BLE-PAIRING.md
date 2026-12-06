# Tiny Pro ↔ Android BLE pairing

How the Chameleon Tiny Pro's Bluetooth link works, why it fails by default, and
the exact steps to pair a **new phone** (or re-pair after a bond is lost).

Verified 2026-12-05 on a Pixel 10 Pro running Android 17, Tiny Pro with custom RevG
firmware (build f524d97), and FN Star BLE module firmware 2020-03-29 V2.1.

---

## TL;DR: pairing a new phone

> **Buttons on the Tiny Pro:** **A = left**, **B = right** (viewed from the front).
> The firmware reports them as `LBUTTON`/`RBUTTON`.

1. **Unplug the Tiny's USB data cable** from the PC/phone. A power-only charger is fine.
   (USB data blocks BLE input. See [USB lock](#2-the-avr-ignores-ble-while-usb-data-has-been-seen).)
2. Install the APK (`dist/TinyProStudio-<ver>-release.apk`, or the GitHub release asset).
3. Open **Tiny Pro Studio**. Grant **Nearby devices** when asked.
4. Wake the Tiny (press a button) so it advertises as `ChameleonTiny`. Tap **Scan**.
5. Tap **ChameleonTiny** in the list.
6. **Press and hold button A (the left button) on the Tiny**, then keep holding it.
7. Android shows a **"Pair & connect"** dialog. Confirm it **while still holding A (left)**.
   You have only about 1–2 seconds; the module gives up quickly.
8. Release A (left) once the app shows the slot list. Done: the bond is permanent and the app
   reconnects automatically from now on.

If step 7 times out, wake the Tiny again and repeat 5–7. It usually works on the first or second try.

**Sanity check** (with adb):
```sh
adb shell dumpsys bluetooth_manager | grep -A2 "Bonded devices"
# expect: ... [Pairing Algorithm ... LE:LE_LEGACY] ... ChameleonTiny
```

### Moving to a new phone: checklist

- [ ] Export your dumps from the old phone (Dumps tab → ⋮ → **Export .bin**) or pull them with adb.
- [ ] Install the **same signed APK** on the new phone (see [BUILD.md](BUILD.md)).
- [ ] Pair using the steps above. The Tiny can stay bonded to the old phone and the PC as well,
      but only one central can be **connected** at a time, so switch off Bluetooth on other bonded devices if the new
      phone can't connect.
- [ ] Import dumps (Dumps tab → **Import**).

---

## What was actually wrong

### 1. Non-standard legacy pairing with a ~1–2 s timeout

Seen in btmon/HCI snoop logs, the module's SMP behaviour is:

| Field | Value |
|---|---|
| Pairing | LE **Legacy** (not Secure Connections) |
| IO capability | NoInputNoOutput |
| MITM flag | **not** set |
| Then… | sends a **passkey / user-confirmation request anyway**, passkey **000000** |
| Timeout | ~1–2 s, then disconnect / `Authentication Failed` |

A NoInputNoOutput + no-MITM pairing should be "Just Works" with no confirmation
step. The module asks for one anyway and abandons the pairing almost immediately if
it isn't answered.

- **BlueZ (PC)** copes if the D-Bus agent is registered as `NoInputNoOutput` but still
  implements `RequestConfirmation` / `RequestPasskey` (return `0`).
  See `tools/pc-ble/tiny_dbus_pair.py`.
- **Android 17** does not answer it automatically. What works is the system
  **"Pair & connect"** consent dialog, confirmed fast enough. The resulting bond is
  `LE_LEGACY`, pairing variant `CONSENT`, `hciReason:0`.

The module also only accepts pairing while **button A (the left button) is held**, and that is easy to miss.

### 2. The AVR ignores BLE while USB data has been seen

The firmware sets a USB-terminal flag (`bUSBTerminal`) as soon as **any byte arrives over
USB CDC**. While it is set, input from the BLE UART is ignored. Symptom: BLE connects,
services and characteristics are discovered, notifications are enabled, but commands get no
reply.

→ **Unplug USB data** (or use a power-only charger) when using BLE. Power-cycle or
re-plug the Tiny after USB use if BLE stays silent.

### 3. What the app does to help

`app/src/main/java/dev/janis/tinypro/transport/`

- `BleTransport.ensureBonded()` shows a **"Hold button A (left) now"** card with a 5 s countdown,
  then calls `createBond()`. Android shows its **"Pair"** consent dialog; the user taps Pair while
  still holding A. The module gave up about 5 s after its request in our logs.
- It still tries the hidden `setPin/setPasskey/setPairingConfirmation` calls, but Android 17
  refuses them for normal apps (`setPairingConfirmation failed`). **The app must never
  `abortBroadcast()` the pairing request**: doing so hid the system dialog and made pairing
  impossible (fixed 2026-12-06, found by re-pairing from a forgotten bond).
- `PairingReceiver` (manifest, priority 1000) only logs/attempts the same calls for the saved
  address and lets the broadcast continue.
- The app never starts pairing by itself: at launch it only reconnects to an already bonded Tiny.
- The bond lives in the BLE module and in Android, **not** in the AVR firmware or the app:
  it survived reflashing the firmware and reinstalling the app.

Verified 2026-12-06 from a forgotten bond on **both** the f524d97 build and the official
ProxGrind firmware (2020-06-22, 4ac7154): bond `LE_LEGACY`, variant `CONSENT`.

---

## BLE protocol reference

| Item | Value |
|---|---|
| Advertised name | `ChameleonTiny` (short windows after a button press) |
| Service | `51510001-7969-6473-6f40-6b6f6c6c6957` |
| Write (no response) | `51510002-…` |
| Notify, AVR UART data | `51510003-…` |
| Notify/write, module control | `51510004-…` |
| Frame | `A5 <cmd> <len> <chk> <payload…>` where `chk = -(0xA5+cmd+len+Σpayload) & 0xFF` |
| cmd `0x75` | terminal line (e.g. `VERSION?\r\n`) |
| cmd `0x61` | keep-alive |

Module control channel (`…0004`): `A5 69 00 00` returns info (`A5 6A <len> <payload> <chk>`).
`0x6D` **reboots** the module. It is not a confirmed DFU entry.

---

## Pairing the PC (Linux / BlueZ)

```sh
cd tools/pc-ble
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
# hold button A (left), then:
PYTHON=.venv/bin/python TINY_ADDR=AA:BB:CC:DD:EE:FF sudo -E ./tiny_dbus_pair.sh
# talk to it once bonded:
TINY_ADDR=AA:BB:CC:DD:EE:FF .venv/bin/python tiny_ble_terminal.py
```
`tiny_dbus_pair.sh` records btmon and prints the SMP exchange. Use it to compare a
failed pairing with a good one. Remove a stale bond with `bluetoothctl remove <MAC>`.

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `ChameleonTiny` not in scan | Not advertising. Press a button, then scan again within a few seconds. |
| Pairing dialog vanishes / "couldn't pair" | Not holding A, or confirmed too slowly. Retry steps 5–7. |
| Connected, but commands time out | USB data was used. Unplug USB, power-cycle the Tiny. |
| Phone can't connect but PC can (or vice versa) | Another bonded central grabbed the link. Turn its Bluetooth off. |
| Was working, now pairing fails every time | Bond lost on one side only. "Forget" the device in Android Settings, then pair again. |
