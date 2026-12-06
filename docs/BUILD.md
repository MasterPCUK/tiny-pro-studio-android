# Building & signing Tiny Pro Studio

## Requirements

- JDK 17+
- Android SDK with platform 36 (set `sdk.dir` in `local.properties`, which is not committed)
- Gradle wrapper included (Gradle 9.2.1, AGP 9.0.1)

> If OpenSnitch is running, allow `java` (Gradle) to reach `dl.google.com`,
> `repo.maven.apache.org` and `services.gradle.org`, and allow `adb`.

## Build

```sh
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

Install on a phone (USB or wireless adb):
```sh
adb install -r app/build/outputs/apk/release/app-release.apk
```

## Release signing key (important)

Android only installs an **update** if it is signed with the **same key** as the
installed app. Lose the key and every phone needs an uninstall plus a reinstall, which
deletes the app's dumps.

The release key is kept **outside the repo**:

```
~/.android-keys/tinypro-release.jks            # PKCS12 keystore, alias "tinypro"
~/.android-keys/tinypro-keystore.properties    # storeFile / storePassword / keyAlias / keyPassword
```

`app/build.gradle.kts` looks for the properties file in this order:

1. `-Ptinypro.keystore=/path/to/tinypro-keystore.properties`
2. env `TINYPRO_KEYSTORE_PROPERTIES`
3. `~/.android-keys/tinypro-keystore.properties`

If none exists, the release APK is left **unsigned**. That's what F-Droid's build server
expects: it builds unsigned, checks the result is identical to the signed GitHub APK and then ships
the GitHub APK (see [FDROID.md](FDROID.md)). Sign it yourself with `apksigner`, or install a debug build.

Certificate: `CN=Tiny Pro Studio`, valid until 2126,
SHA-256 `E4:35:A7:46:BE:B5:B1:12:67:EC:9D:A5:D8:9D:64:43:CA:BF:38:1F:6D:06:89:F7:B1:E6:87:85:A1:AC:41:A9`.

Verify an APK was signed with it:
```sh
$ANDROID_HOME/build-tools/<ver>/apksigner verify --print-certs some.apk | grep SHA-256
```

### Key backup

Keep `~/.android-keys/` (keystore + properties) backed up somewhere private, e.g. a private git
repo or an encrypted drive. Never commit the key to this repo: losing or leaking it means
users of the GitHub APK can't update.

### Signed builds on GitHub (no PC needed)

`.github/workflows/release.yml` builds a signed release APK on GitHub Actions using
the key stored in repo **secrets** (`TINYPRO_KEYSTORE_B64`, `TINYPRO_KEYSTORE_PASSWORD`,
`TINYPRO_KEY_ALIAS`). It fails if the APK's certificate doesn't match the expected SHA-256.

One-time setup (from a PC that has the key):
```sh
./tools/upload-signing-secrets.sh
```

- **Actions → Build signed APK → Run workflow**: the APK is attached as a workflow artifact.
- **Push a tag `v*`**: the APK and `SHA256SUMS` are attached to that GitHub release.

## Releasing

The normal way: GitHub builds and signs it.

1. Bump **`versionCode`** (+1, must always increase or Android refuses the update) and
   `versionName` in `app/build.gradle.kts`.
2. Add an entry to `CHANGELOG.md`.
3. Commit and push, then tag:
   ```sh
   git tag v1.1 && git push origin v1.1
   ```
4. The **Build signed APK** workflow builds, checks the signature, and attaches
   `TinyProStudio-<ver>-release.apk` + `SHA256SUMS` to the `v1.1` release (≈5 min).
   Watch it with `gh run watch`.
5. Install on the phone: download from the release page, or
   `gh release download v1.1 -p '*.apk' && adb install -r TinyProStudio-1.1-release.apk`.

Building locally gives the same signed APK (same key), useful for quick testing:
```sh
./gradlew :app:assembleRelease && adb install -r app/build/outputs/apk/release/app-release.apk
```

`dist/*.apk` is git-ignored. APKs are distributed as GitHub release assets.

> Don't install a **debug** build on the phone: it's signed with a different (debug) key, so
> Android refuses it over the release build unless you uninstall first, which deletes the dumps.
