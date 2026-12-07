# Privacy policy: Tiny Pro Studio

_Last updated: 6 December 2026_

Tiny Pro Studio is an Android app for configuring a Chameleon Tiny / Tiny Pro NFC device over
Bluetooth or USB.

## What the app collects

Nothing. The app has **no internet permission**: it cannot send data anywhere. There are no
accounts, analytics, advertising, crash reporting or third-party SDKs.

## Data on your phone

- **Card backups** you create or import (card memory dumps) are stored in the app's private
  storage on your phone. They are not shared with anyone and are **excluded from Android cloud
  backup**, because they can contain working access credentials. Uninstalling the app deletes
  them; export any you want to keep.
- **Settings**: the last connected Tiny's Bluetooth address and name, whether you've seen the
  pairing guide, and a card UID you chose to "remember". Stored on the phone only.
- **Key recovery**: the detection log is downloaded from the Tiny into the app's memory, and
  recovered keys stay there until you start over or close the app. Neither is saved to storage
  or uploaded; copying a key puts it on the clipboard only because you asked.

## Permissions

| Permission | Why |
|---|---|
| Nearby devices (Bluetooth scan/connect) | Find and connect to your Tiny. Not used for location. |
| Location (Android 11 and older only) | Required by those Android versions for any Bluetooth scan. The app doesn't read your location. |
| USB host | Connect to the Tiny with a USB cable. |
| NFC | Read a MIFARE Classic card with the recovered keys to make a dump. The app does not use NFC for anything else. |
| Vibrate | Buzz when a card is read. |

## Children

The app isn't directed at children.

## Contact

Questions: open an issue on the project's GitHub page.

## Not affiliated

Tiny Pro Studio is an independent app, not affiliated with RfidResearchGroup / ProxGrind, the
makers of the Chameleon Tiny.
