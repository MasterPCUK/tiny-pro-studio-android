# Recovery: how to rebuild everything from GitHub

Everything needed for the Tiny Pro setup is in three **private** GitHub repos:

| Repo | What | Local clone |
|---|---|---|
| **MasterPCUK/tiny-pro-studio** | Android app, docs, PC BLE tools, CI that builds signed APKs. APKs are attached to **Releases** | `~/Development/ChameleonTinyPro` |
| **MasterPCUK/tiny-pro-studio-signing** | Release signing key + passwords. **Keep private** | `~/.android-keys` |
| **MasterPCUK/tiny-pro-firmware** (branch `tinypro`) | Firmware source + fixes, prebuilt `.hex` on the device, slot **settings** snapshot (`meta.json`) | `~/Development/ChameleonMini` |

The signing key is also stored as Actions secrets in `tiny-pro-studio`, so GitHub can
build signed APKs without any PC.

What's **not** on GitHub, on purpose: **card memory dumps** (slot `.bin` files, the app's dump
library). They're only needed for your own keys, and those can be cloned again with the
Reader tab in a minute. Also not on GitHub: Android's Bluetooth bond (just pair again).

---

## Scenario: new phone

1. Download the APK on the phone: **tiny-pro-studio → Releases → latest →
   `TinyProStudio-<ver>-release.apk`** (you must be logged in to GitHub, since the repo is private),
   or `adb install` it from the PC.
2. Allow "Install unknown apps" for the browser/file manager when Android asks.
3. Pair the Tiny: [BLE-PAIRING.md → TL;DR](BLE-PAIRING.md#tldr-pairing-a-new-phone).
   USB data unplugged, **hold A (left)**, confirm "Pair & connect" quickly.
4. Optional: bring dumps over. On the old phone: Dumps → ⋮ → **Export .bin**; on the new phone:
   Dumps → **Import**. If the old phone is gone, just clone your keys again (Reader tab).

The slots themselves live **on the Tiny**, so a new phone sees them straight away.

## Scenario: new PC (or this one was wiped)

```sh
# 1. Tools: git, gh, JDK 17, Android SDK (platform 36, build-tools 36.x), adb, python3, avrdude
gh auth login

# 2. Repos
git clone https://github.com/MasterPCUK/tiny-pro-studio.git          ~/Development/ChameleonTinyPro
git clone https://github.com/MasterPCUK/tiny-pro-studio-signing.git  ~/.android-keys
git clone -b tinypro https://github.com/MasterPCUK/tiny-pro-firmware.git ~/Development/ChameleonMini
chmod 700 ~/.android-keys && chmod 600 ~/.android-keys/tinypro-*
# if your home dir is not /home/janis: fix storeFile= in ~/.android-keys/tinypro-keystore.properties

# 3. App
cd ~/Development/ChameleonTinyPro
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew :app:assembleRelease        # signed with your key, so it installs as an update
```

Then optionally: udev rules for USB/DFU ([FIRMWARE.md](FIRMWARE.md#flash)), pair the
PC over BLE ([BLE-PAIRING.md](BLE-PAIRING.md#pairing-the-pc-linux--bluez)), and wireless adb
to the phone (`adb pair` / `adb connect`).

## Scenario: no PC at all, need a new APK

GitHub → **tiny-pro-studio → Actions → Build signed APK → Run workflow**. Download the
artifact when it finishes (zip containing the APK). Or push a tag `v*` from anywhere
(e.g. the GitHub web UI: Releases → Draft a new release → new tag), and the APK is attached to
that release.

## Scenario: the Tiny lost its slots / settings (or after reflashing)

Set the slots and global settings back up from `Dumps/backup-20261205/meta.json`
(card type, UID, ATQA/SAK per slot, plus button/LED settings), then clone your keys again with
the Reader tab. See [FIRMWARE.md → Restore slots](FIRMWARE.md#restore-slots-after-flashing).

## Scenario: the Tiny's firmware is broken or needs reflashing

[FIRMWARE.md → Flash](FIRMWARE.md#flash) the prebuilt `.hex` from
`tiny-pro-firmware/Firmware/build-backup-f524d97-20260830/`. Back up the slots first if you
still can.

## Scenario: phone and Tiny won't talk anymore

Work through [BLE-PAIRING.md → Troubleshooting](BLE-PAIRING.md#troubleshooting). Usual causes:
USB data was connected (power-cycle the Tiny), the PC grabbed the connection, or the bond is
lost on one side (forget it in Android Settings and pair again).

## Scenario: signing key lost everywhere

Unlikely now that it's in two places. If it happens: generate a new key (see
[BUILD.md](BUILD.md)), update `EXPECTED_CERT_SHA256` in `.github/workflows/release.yml`,
run `tools/upload-signing-secrets.sh`, and uninstall/reinstall the app on each phone.
**Export dumps first**, because uninstalling deletes them.

---

## Keeping the backups current

| When | Do |
|---|---|
| Changed app code | commit + push `tiny-pro-studio` (tag `v*` for a new APK) |
| Changed slot setup / global settings | `chambackup.py`, then commit only its `meta.json` (not the `.bin` dumps) + push `tiny-pro-firmware` |
| Changed firmware | commit on `tinypro`, put the new build in a new `build-backup-*` folder, push |
