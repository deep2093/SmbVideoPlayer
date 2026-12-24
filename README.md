# SkyWing (Android)

SkyWing plays your home video library on Android phones and tablets (Android 10 or newer). This is version 0.18. The
library comes from a network drive (SMB), from SkyWing Server, or from both. Android work goes into the branch
`claude/android-audit-fixes` through pull requests; `main` is an older point of it.

## Setting up

A new device shows **Set up SkyWing** on Videos:

- **Use a SkyWing Server**: pair with the server using a pairing code, at home on the same Wi-Fi. There are no drive
  questions. Everything comes from the server, and there are no file actions (move, copy, rename, delete).
- **Use a drive (SMB)**: set up the network drive and scan it, as before. A drive library can be attached to SkyWing
  Server later, in Settings > SkyWing Server.

## What it does

- Five sections: Videos (the home page, with the banner), Folders (Custom, Virtual and Original folders), Files, Phone
  and Settings.
- With SkyWing Server, the server scans the library and each device fills its library from the server. Videos play from
  the server, at home and away. Covers, Continue watching, places and hides are the same on every device. Downloads come
  from the server. A video the server doesn't have plays from the drive; away from home, where the drive can't be reached,
  the player says so.
- Away from home a video plays as a smaller copy (1080p or 720p) that the server makes while you watch, in the size the
  connection can carry. On Auto the size follows the connection while the video plays: down before it would stop, up
  again to the full film when the connection is good. Quality in the player shows what is picked and changes it. It needs
  SkyWing Server 0.7. With SkyWing Server 0.8 the sound of a copy can be picked, and Dolby Vision films have copies too.
- HDR10, HLG and Dolby Vision films play in HDR where the device can. A film whose picture the device can't show plays as a
  smaller copy when the server has one; else the player says so while its sound plays.
- Videos play with Media3; WMV and ASF use the bundled VLC player. Smooth motion uses the native smoothing engine
  (`NATIVE-SVP-ENGINE.md`). Smart framing keeps faces in view on the Videos banner (`SMART-FRAMING.md`).
- On a drive library: move, copy, rename, delete and hide, at home or away with Remote access (`WIREGUARD.md`).
- Settings is one list in four groups: Connection, Library, Appearance and Support. What's new shows the latest changes
  once, and again from Settings.

## Installing a build

- From GitHub: open a successful **Android APK** run, download **SkyWing-arm64-apk**, unzip it and install
  `SkyWing-arm64.apk` over SkyWing Preview. It keeps the library, covers and settings.
- GitHub's builds are signed with the private preview key. A device that has installed one refuses later builds made
  on the PC, which still use the public test key. See `.ci/KEY-ROTATION.md`.
- Never uninstall SkyWing Preview to get past a refusal: that deletes its library and settings.

## Building on the PC

You need JDK 17, the Gradle 8.11.1 wrapper, Android platform 36 and build tools 35.0.0, and two things git does not
hold:

1. **The kit token.** The SkyWing Server client kit comes from a private GitHub Packages repository. Put
   `skywingKitUsername` and `skywingKitPassword` (a read-only token) in `%USERPROFILE%\.gradle\gradle.properties`.
   Never put them in the repository.
2. **The smoothing engine.** Its five libraries go in `app/src/main/jniLibs/arm64-v8a`, which git ignores:
   `libskywing_svp_stream.so`, `libopen_svpflow.so`, `libsvpflow1_vs.so`, `libsvpflow2_vs.so` and
   `libskywing_cl_trace.so`. Build them (`NATIVE-SVP-ENGINE.md`) or copy them from a GitHub APK. Without them the app
   still builds, with no warning, but falls back to the older, rougher smoothing.

Then:

```
./gradlew :schema-history:assembleDebug
python3 tools/prepare_schemas.py
./gradlew testDebugUnitTest lintDebug
./gradlew :app:assembleOptimized -PpreviewVersionCode=N
```

`N` must be higher than the app's version code on every device you install on. The phone and tablet APK is
`app/build/outputs/apk/optimized/app-arm64-v8a-optimized.apk`. Add `-PtrialCopy=true` to make **SkyWing Trial**
(`com.deepak.videolibrary.trial`), which installs next to SkyWing Preview with nothing set up.

## Checks

- GitHub's **Android APK** check runs the unit tests, lint, the search benchmark, the builds, an update test and the
  screen tests on Android 10 and Android 15 emulators. It starts by itself only for requests into `main`. For a request
  into `claude/android-audit-fixes`, start it by hand:
  `gh workflow run android.yml --repo deep2093/SmbVideoPlayer --ref <branch>`
- Screen tests on the PC need an emulator started with `-gpu host`; run the whole suite in two halves (see `CLAUDE.md`).
- Checks on a device: `PLAYBACK-TESTING.md`.
- The change notes (`CHANGES-v0.*.md`) stop at 0.11. Later changes are in the pull requests and in What's new.

## Other documents

- `.ci/README.md` and `.ci/KEY-ROTATION.md`: signing and the trial copy.
- `THIRD-PARTY-NOTICES.md`: the libraries, the face model and the fonts the app includes.
