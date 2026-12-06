# Publishing on F-Droid

Tiny Pro Studio is submitted to F-Droid with **reproducible builds**: F-Droid builds the app from
source, checks that the result is identical to the signed APK on the GitHub release, and then
ships **that APK, with this project's own signature**. So the F-Droid and GitHub APKs are the
same app and update each other; users can switch without uninstalling.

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

## Submission

- Merge request: <https://gitlab.com/fdroid/fdroiddata/-/merge_requests/60928>
  (fork: `MasterPCUK/fdroiddata`, branch `dev.janis.tinypro`). All pipeline jobs pass,
  including `fdroid build`, which verifies the reproducible build.
- Reviewers answer in the merge request (GitLab notifications). Push fixes as **new commits** to
  the same branch; don't rebase unless there's a conflict.
- After the merge, the app appears in the F-Droid client within about 1–3 days.

The submitted `metadata/dev.janis.tinypro.yml` (in fdroiddata, not in this repo):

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
Binaries: 
  https://github.com/MasterPCUK/tiny-pro-studio-android/releases/download/v%v/TinyProStudio-%v-release.apk

Builds:
  - versionName: '1.0'
    versionCode: 1
    commit: cc994074c0ff87ab44abe291b74f680d330fac7e
    subdir: app
    gradle:
      - yes

AllowedAPKSigningKeys: e435a746beb5b11267ec9da5d89d6443cabf381f6d0689f7b1e68785a1ac41a9

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: '1.0'
CurrentVersionCode: 1
```

What the fields mean:

- `Binaries`: where F-Droid downloads the signed APK to compare with its own build (`%v` =
  versionName). The release workflow must keep producing exactly this file name.
- `AllowedAPKSigningKeys`: SHA-256 of the release signing certificate. Only APKs signed with this
  key are accepted. **Losing the key means no more F-Droid updates**, so keep its backup safe.
- `commit`: full hash of the release commit (F-Droid requires the hash, not the tag name).
- `Binaries:` has a trailing space and the URL on the next line. That's the layout F-Droid's
  `fdroid rewritemeta` check expects for long URLs; the pipeline fails without it.

## Every later release

1. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`.
2. Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (max 500 characters) and
   update `CHANGELOG.md`.
3. Commit, then `git tag v<versionName> && git push && git push --tags`.
4. Check that the GitHub release for the tag has `TinyProStudio-<versionName>-release.apk` (the
   *Build signed APK* workflow attaches it in a few minutes).

Nothing to do in fdroiddata: `UpdateCheckMode: Tags` + `AutoUpdateMode: Version` make F-Droid's
bot add the new version, build it and compare it with the GitHub APK, usually within a few days.

If F-Droid reports that the build **doesn't match** the GitHub APK, the new version isn't
published (the old one stays). Usual causes: the GitHub APK was built from a different commit than
the tag, or something machine-specific got into the build (timestamps, absolute paths). Check
locally before tagging if unsure:

```sh
# build the release commit without the key -> app-release-unsigned.apk
TINYPRO_KEYSTORE_PROPERTIES=/nonexistent ./gradlew :app:assembleRelease
# compare with the signed GitHub APK (pip install apksigcopier)
apksigcopier compare TinyProStudio-<ver>-release.apk --unsigned app/build/outputs/apk/release/app-release-unsigned.apk
```

No output and exit code 0 means F-Droid will accept it.
