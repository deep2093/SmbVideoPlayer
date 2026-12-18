# SkyWing Android: rules for Claude

`README.md` describes the app. These are the working rules for this line, `claude/android-audit-fixes`.

## Requests

- Work on a new branch cut from `origin/claude/android-audit-fixes`, and open the request into it. The owner merges;
  never merge a request yourself.
- The repository is public. Never put secrets, the server's public address, or film or folder names in it.

## Building app files

- Build with `./gradlew :app:assembleOptimized -PpreviewVersionCode=N`. N must be above the highest app file on any
  device (1724 is next, as of 2026-12-19). Read a device's number with
  `adb -s <device> shell dumpsys package com.deepak.videolibrary.preview | grep versionCode`.
- First put the smoothing engine's five files in `app/src/main/jniLibs/arm64-v8a`, which git ignores:
  `libskywing_svp_stream.so`, `libopen_svpflow.so`, `libsvpflow1_vs.so`, `libsvpflow2_vs.so` and
  `libskywing_cl_trace.so`. Without them the build passes, with no warning, but the app has no smoothing engine. Check
  an APK with `unzip -l <apk> | grep svp`.
- The kit token is in `%USERPROFILE%\.gradle\gradle.properties` (`skywingKitUsername`, `skywingKitPassword`). Never
  print, log or copy it.
- `-PtrialCopy=true` makes the trial copy: SkyWing Trial, `com.deepak.videolibrary.trial`, next to SkyWing Preview.
- PC builds are signed with the public test key, and a device with a GitHub build refuses them
  (`.ci/KEY-ROTATION.md`). Never uninstall the app on a device to get past that: it deletes the library and settings.

## Tests

- Unit tests: `./gradlew testDebugUnitTest`.
- Start the test emulator with `-gpu host`; without it, it crashes. On it, turn the launcher off
  (`pm disable-user --user 0 com.google.android.apps.nexuslauncher`) and set `window_animation_scale` and
  `transition_animation_scale` to 0 (leave `animator_duration_scale`: the app reads it).
- Run the full screen-test suite in two halves, each on a freshly started emulator:
  `adb shell am instrument -w -e numShards 2 -e shardIndex 0 com.deepak.videolibrary.preview.test/androidx.test.runner.AndroidJUnitRunner`,
  then the same with `shardIndex 1`.
- GitHub's check runs by itself only for requests into `main`. For a request into this line, start it by hand:
  `gh workflow run android.yml --repo deep2093/SmbVideoPlayer --ref <branch>`. The repository is public, so its
  checks are free.
