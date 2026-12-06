# Using Tiny Pro Studio

Four tabs: **Slots**, **Reader**, **Library** (saved card files) and **Settings** (device settings and the terminal).
Every action is an ordinary ChameleonMini terminal command (shown in `code`); you can see them
all in the terminal (Settings → Open terminal).

## Connecting

- **Bluetooth (normal):** wake the Tiny (press a button), then tap **Scan for Tiny** and pick
  **ChameleonTiny**. Bluetooth permission is asked on the first scan (if it's denied, the app shows
  an **Open settings** button). Only Tinies are listed; **Show all Bluetooth devices** lists the rest.
  A green card at the top shows **Searching… → Connecting… → Reading slot N of 8…** (the slot dots
  fill in as each slot is read). If the link drops (or the phone's Bluetooth is turned off) the app
  says **Connection lost. Reconnecting…**, retries 5 times, and puts the Tiny back on the slot it was
  on if the drop hit in the middle of reading the slots; **Stop** cancels. The
  first time, follow the pairing steps in [BLE-PAIRING.md](BLE-PAIRING.md). After that the app
  remembers the Tiny and reconnects by itself. **Disconnect** and **How to connect** are in the ⋮ menu. **Forget** clears the remembered device in the app
  only; the Android bond stays.
- **USB:** plug the Tiny into the phone with a USB-C OTG cable. The app opens and connects.
  After USB data, BLE input is ignored until the Tiny is power-cycled (see BLE-PAIRING.md).

While connected and on screen, the app refreshes battery / field RSSI every 5 s. When the app goes
to the background it stops refreshing, and after 1 minute it disconnects Bluetooth so the Tiny can
sleep (not during a running operation, and never over USB). Back in the app, it reconnects by itself.

## Slots

8 slots, each with its own emulated card. Tap a slot to make it **active**, which is the same
as cycling with the left button (`SETTING=n`).

| Control | What it does |
|---|---|
| **Card type** | Emulation mode (`CONFIG=`), e.g. `MF_CLASSIC_1K`, `MF_ULTRALIGHT`, `ISO14443A_READER`, `ISO14443A_SNIFF`, `MF_DETECTION_1K` |
| **Card identity** | UID (`UID=`) and its size. The dice icon sets a random UID |
| **Handshake values** | ATQA / SAK the card answers with (`ATQA=`, `SAK=`); `SAKMODE` controls whether a custom SAK is used |
| **Read-only** | Reject writes from readers (`READONLY=1`) |
| **Apply** | Sends only the fields you changed |
| **Backup** | Downloads the slot memory to the dump library (`DOWNLOAD`, XMODEM) |
| **Load dump** | Uploads a dump from the library into the slot (`UPLOAD`) |
| **Reset** | Sets the slot to `NONE` and erases its memory (`CLEAR`). Back it up first |

"What do these card settings mean?" in the app explains each field.

## Reader

Turns the Tiny into a 13.56 MHz reader so it can copy a key fob or card.

1. **Start reading**: the app switches to the firmware's hidden 9th slot, which has no card memory
   and only accepts `ISO14443A_READER` (`SETTING=9`). None of your 8 card slots is touched. On the
   Tiny, **LEDs 4 and 5 light together** while it's active; the top bar says "reader mode".
2. Put the key/card **on top of the Tiny**. As soon as one card is read, reading **stops** and the
   result appears at the top: the card's name, its UID (tap the copy icon to put it on the
   clipboard), ATQA/SAK, and whether the Tiny can copy it and why not if it can't.
   The name comes from the app's own ATQA/SAK table (`TagCatalog`), which covers every type in the
   firmware's IDENTIFY table plus a few it lacks (e.g. a Classic 1K with a 7-byte UID, which the
   firmware calls "Unknown card type"). Cards with a random UID (ID cards, passports, bank cards)
   are named as such and can't be copied.
3. **Copy to a slot…** opens a picker: empty slots first (the first one pre-selected), full slots
   marked "will be replaced", and a slot that already holds this UID marked "already this card".
   For Ultralight/NTAG pick **UID only** or **UID + memory** (`CLONE_MFU`, first 64 bytes).
   Keep the card on the Tiny until it finishes. The target slot becomes active and the Tiny
   **acts as that card**; **View slot N** jumps to it. If it fails, the slot is put back the way it was.

   MIFARE Classic **sector data is not copied**, only type + UID. That's enough for UID-only
   door systems, not for systems that read sector data. For cards the firmware can't identify
   (7-byte-UID Classic) the app sets `CONFIG` + `UID=` itself instead of using `CLONE`.
4. **Read another card** reads again; **Act as slot N again** leaves reader mode and makes that slot
   active (the Slots tab shows the same button while the Tiny is in reader mode, since it won't open
   doors then). **Remember this card**: next time it's read the app says so and gives a long buzz.

**Advanced reader tools** (folded away): keep watching (read continuously instead of stopping),
identify once (`IDENTIFY`), read Ultralight/NTAG memory (`DUMP_MFU`, can be saved to the library),
calibrate the antenna (`AUTOCALIBRATE`) and the raw command log.

## Terminal (Settings → Open terminal)

Type any ChameleonMini command, e.g. `VERSION?`, `CONFIG=?`, `HELP`. Replies show with their status
code (`100:OK`, `101:OK WITH TEXT`, `2xx` = error).

## Library

Card backups stored inside the app. They are **deleted if the app is uninstalled** and are **not**
included in Android cloud backups (they can hold working door credentials), so export what matters.
Tap a file (or ⋮) for its actions:

| Action | |
|---|---|
| **Import** | Add a `.bin`/`.mfd`/`.dump`/`.eml` file from the phone |
| **Load into a slot…** | Pick any slot; slots too small for the file are greyed out. The slot is saved to flash right away |
| **Export .bin…** / **Export .eml (hex text)…** | Save a copy to phone storage / Drive / share |
| **Rename…** / **Delete…** | |
| **View raw data** | Read-only hex view (sectors/blocks for Classic dumps) |

## Settings

| Section | |
|---|---|
| Status | Firmware (`RevG · commit · build date`), connection, battery ("Charging (USB)" on USB power), whether a reader field is nearby, active slot, free log memory |
| Buttons | What A/B do on press and hold (`LBUTTON`, `LBUTTON_LONG`, `RBUTTON`, `RBUTTON_LONG`), in plain words ("Next slot", "Save slot to flash", …) |
| LEDs | **Show the active slot on the LEDs** (`LEDMODE`); when off, pick what the green/red LEDs show (`LEDGREEN`, `LEDRED`) |
| Reader antenna | `FIELD` on/off, **Reader threshold** slider with −/+ 10 (`THRESHOLD`) |
| MIFARE Classic | **Magic-card backdoor (UIDMODE)**: lets readers write block 0 like a Gen1 magic card (only on firmware that supports it) |
| Logging | Log mode, **Export log file…** (download to phone), **Save log to flash** (`LOGSTORE`), **Clear log…** (`LOGCLEAR`) |
| Device | **Reboot Tiny…** (`RESET`); the app reconnects |
| Terminal | **Open terminal**: raw commands and every reply |
| About | App version, privacy note, licenses |

Slot changes made in the app (edit, erase, load file, copy a card) are saved to flash
(`STORE`) straight away. The firmware reloads every slot from flash at power-up and only writes
the active slot back when you switch slots, so without this a change could be lost on a reboot.

## Buttons on the Tiny

**A = left** (`LBUTTON`), **B = right** (`RBUTTON`). Current setup: left = cycle slots,
right = store memory, right long = store log. Hold **A** while pairing.
