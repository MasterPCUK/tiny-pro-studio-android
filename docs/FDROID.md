# Publishing on F-Droid

F-Droid builds the app **from source** on its own servers and signs it with **its own key**.
So the F-Droid APK and the GitHub APK can't update each other: a user who wants to switch has to
uninstall first (and export their Library backups before doing so).

## What's already in this repo

| | |
|---|---|
| License | `LICENSE` (GPL-3.0) |
| Store listing | `fastlane/metadata/android/en-US/`: title, short + full description, icon, feature graphic, 7 screenshots, `changelogs/<versionCode>.txt` |
| Build | Only AndroidX / Kotlin from Google Maven + Maven Central, no Play Services, no tracking, no INTERNET permission. Release builds without a key are **unsigned** (what F-Droid expects). `dependenciesInfo` is off |
| Version | `versionCode`/`versionName` in `app/build.gradle.kts`; each release is a git tag `v<versionName>` |

F-Droid reads the listing from `fastlane/` automatically, so text and screenshots are edited here,
not in F-Droid.

## Taking new screenshots (random UIDs only)

Debug builds have a demo mode with made-up slots and cards. Every UID is random on each start,
so no real card ever ends up in a screenshot. It needs no Tiny.

```sh
./gradlew assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk
# clean status bar (12:00, full battery, no notifications)
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1200
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false
# scenes: slots | reader | pairing | guide
adb shell am start -n dev.janis.tinypro.debug/dev.janis.tinypro.MainActivity --es demo slots
adb exec-out screencap -p > fastlane/metadata/android/en-US/images/phoneScreenshots/1.png
# when done
adb shell am broadcast -a com.android.systemui.demo -e command exit
```

The debug app is `dev.janis.tinypro.debug` and installs next to the real one. Demo mode does nothing
in release builds.

## First submission (one time)

1. **Make sure the release is tagged** on the public repo: `git tag v1.0 && git push --tags`.
2. Create a GitLab.com account, then **fork** <https://gitlab.com/fdroid/fdroiddata>.
3. In your fork, add the file `metadata/dev.janis.tinypro.yml`:

   ```yaml
   Categories:
     - Connectivity
     - System
   License: GPL-3.0-only
   AuthorName: MasterPCUK
   SourceCode: https://github.com/MasterPCUK/tiny-pro-studio-android
   IssueTracker: https://github.com/MasterPCUK/tiny-pro-studio-android/issues
   Changelog: https://github.com/MasterPCUK/tiny-pro-studio-android/blob/HEAD/CHANGELOG.md

   AutoName: Tiny Pro Studio

   RepoType: git
   Repo: https://github.com/MasterPCUK/tiny-pro-studio-android.git

   Builds:
     - versionName: '1.0'
       versionCode: 1
       commit: v1.0
       subdir: app
       gradle:
         - yes

   AutoUpdateMode: Version
   UpdateCheckMode: Tags
   CurrentVersion: '1.0'
   CurrentVersionCode: 1
   ```

   Easiest: do it in the GitLab web editor (fork → `metadata` folder → **+** → New file).
4. Open a **merge request** to `fdroid/fdroiddata` with the title `New App: dev.janis.tinypro`.
   Tick the template's checklist. In the description, mention:
   - it controls a Chameleon Tiny Pro (NFC emulator) over BLE/USB,
   - no network access, no trackers,
   - the **anti-features** question: none apply (no ads, tracking, non-free deps or network
     services). F-Droid reviewers may still discuss the copy function; the app only copies
     what the firmware's own `CLONE` command does, and shows a "only copy cards you own" note.
5. The CI pipeline on the merge request builds the app. If it fails, the log says why. Reviewers
   usually reply within days to a few weeks. Answer their comments in the MR.
6. Once merged, the app appears in the F-Droid client within about 1–3 days (the next index build).

Optional, for local testing before submitting: with `fdroidserver` installed, in the fdroiddata
fork run `fdroid readmeta`, `fdroid lint dev.janis.tinypro` and
`fdroid build -v -l dev.janis.tinypro`.

## Every later release

1. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`.
2. Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (max 500 characters) and
   update `CHANGELOG.md`.
3. Commit, then `git tag v<versionName> && git push && git push --tags`.

Nothing else: `UpdateCheckMode: Tags` + `AutoUpdateMode: Version` make F-Droid's bot pick up the
new tag and build it within a few days.

## Reproducible builds (optional, later)

F-Droid can ship **your** signature instead of its own if its build is byte-identical to the APK
you publish on GitHub. Then the F-Droid and GitHub APKs can update each other. That takes extra
setup (`Binaries:` + `AllowedAPKSigningKeys:` in the yml, and a build that's reproducible); start
with the normal F-Droid signing and switch later if wanted.
