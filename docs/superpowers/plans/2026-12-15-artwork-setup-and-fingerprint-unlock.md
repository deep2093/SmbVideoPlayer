# Build 2: Guided Artwork Setup and Fingerprint/PIN Admin Unlock Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A four-step guided artwork setup for an attached SkyWing Server, and admin actions unlocked by the phone's fingerprint or PIN instead of typing the admin password.

**Architecture:** One `AdminGate` holds the 9-minute admin unlock for the whole app. `SavedAdminPassword` seals the admin password with an Android Keystore AES-GCM key that needs strong biometric or screen lock for every use, plus a biometric-only "check key" that detects fingerprint changes. `AdminUnlockFlow` (plain Kotlin, JVM-tested) decides between the phone's prompt and the typed dialog; a small Compose layer shows the dialog and the platform `BiometricPrompt`. The setup is a Settings sub-page that writes the shared artwork row once at the end through `AttachedSettings.applySetup`.

**Tech Stack:** Kotlin, Jetpack Compose (Material 3), Android Keystore, platform `android.hardware.biometrics.BiometricPrompt` (API 30+), JUnit 4, Compose UI tests.

**Spec:** `docs/superpowers/specs/2026-12-15-artwork-setup-and-fingerprint-unlock-design.md` (read it first; section numbers below refer to it).

## Global Constraints

- **Do not start until the owner says yes.** Task 0 first: ask the owner which branch has the finished theme changes, rebase onto it.
- App-only: no change under `windows/`, the server repo or the kit. minSdk 29, compileSdk 36 stay.
- **No new dependency.** Use the platform `BiometricPrompt`; fingerprint/PIN unlock only on API 30+ (`Build.VERSION.SDK_INT >= Build.VERSION_CODES.R`). Android 10 keeps typing.
- Password key: alias `skywing-admin-<libraryId>`, AES-256, GCM, no padding, `setUserAuthenticationRequired(true)`, `setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)`, `setUnlockedDeviceRequired(true)`, StrongBox if available (on any `StrongBoxUnavailableException`, `ProviderException` or `KeyStoreException`, retry once without StrongBox).
- Check key: alias `skywing-admin-check-<libraryId>`, AES-256 GCM, `setUserAuthenticationRequired(true)`, `setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)`, `setInvalidatedByBiometricEnrollment(true)`; made only when a strong biometric is enrolled.
- Saved file: `filesDir/server-admin/<libraryId>.bin` through `FileByteStore`; layout `[version 1 = with check key | 2 = PIN only][12-byte IV][ciphertext + 16-byte tag]` of the UTF-8 password.
- Never log, show or send the password or key text. Logs carry exception class names only (`Log.w(tag, "...: ${e.javaClass.simpleName}")`, as today). Zero every `CharArray`/`ByteArray` that held the password in `finally`.
- Screen copy is exact as in the spec (sections 5.2-5.4); new fixed texts live in `server/AdminText.kt` as `const val`s.
- New screens use only the shared settings pieces (`SettingsStaticCard`, `SwitchRow`, `SettingsChoice`, `EqualButtons`, `PillTextField`, `ui/Haptics.kt`) and `MaterialTheme` colours; touch targets at least 48 dp.
- Git: commit per task, no attribution lines, push allowed; never merge; ask before any tag. Never touch the worktree `skywing-app-design`, its branches, or the PC's Y: and Z: drives. No film or folder names, server address or secrets in code, tests, commits or reports.
- Commands are PowerShell from the worktree root `E:\Projects\Skywing Player\skywing-app-build2`; `$INIT` is your scratchpad copy of `skywing-kit-local.init.gradle.kts` (it reads the kit token from `%USERPROFILE%\.gradle\gradle.properties`; never print it). Instrumented tests need emulator `skywing_test` running.
- Report compile, unit tests, emulator tests and device checks as separate lines; a check that didn't run is "not run".

## Review Focus

1. The owner rotates the phone or leaves the page while the phone's prompt is open: no half-saved copy, all password arrays zeroed, the action simply doesn't run. (Task 3: `cancelledSaveLeavesNothingSaved`; Task 2: `startSaveForgetsTheOldCopyFirst`.)
2. The server can't be reached when the saved copy is used: the copy is kept and the usual message shows. (Task 3: `unreachableKeepsTheCopy`.)
3. Two attached libraries on one phone: their saved copies never mix. (Task 4: `aliasesDifferPerLibrary`.)
4. The owner idles in the setup longer than 9 minutes: "Save and finish" asks for the unlock again and retries once, nothing lost. (Task 7: `finishAsksAgainWhenTheUnlockRanOut`.)
5. Double taps on "Allow and continue" or an admin button: one prompt, one unlock call. (Task 3: `secondAskWhileWaitingIsIgnored`.)

---

### Task 0: Get ready (after the owner's yes)

**Files:** none changed.

- [ ] **Step 1:** Ask the owner which branch holds the finished theme changes. `git fetch origin`, then `git rebase origin/<that branch>` on `feature/android-artwork-setup` (only docs differ, so it is clean).
- [ ] **Step 2:** Copy the init script into your scratchpad as `$INIT`.
- [ ] **Step 3:** Baseline: `.\gradlew.bat --init-script $INIT :app:testDebugUnitTest :app:lintDebug`. Expected: BUILD SUCCESSFUL; note the unit test count (470 on the Pixallery branch) and lint errors (0).

### Task 1: One admin gate

**Files:**
- Create: `app/src/main/java/com/deepak/videolibrary/server/AdminGate.kt`
- Modify: `server/SharedSettings.kt`, `server/AttachedSettings.kt`, `server/ServerServices.kt`, `ServiceLocator.kt` (lines ~160-170), `ui/ServerSettings.kt` (`ServerAdminPage`)
- Test: `app/src/test/java/com/deepak/videolibrary/server/AdminGateTest.kt`, modify `SettingsWriteTest.kt`, `app/src/androidTest/.../server/AttachedSettingsTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  class AdminGate(private val unlockCall: suspend (CharArray) -> ApiResult<*>, private val clock: () -> Long = System::currentTimeMillis) {
      fun isOpen(): Boolean
      suspend fun unlock(password: CharArray): ApiResult<*>   // opens on Ok; zeroes password in finally
      fun close()
      companion object { const val OPEN_MS = 9 * 60_000L }
  }
  ServerServices.gate: AdminGate                    // AdminGate({ session.admin.unlock(it) })
  SharedSettings(kept, save, keep, gate: AdminGate) // replaces clock/unlockedUntil/unlocked()
  AttachedSettings(art, scenes, shared, gate: AdminGate, scope, onChanged)  // replaces the unlock lambda
  suspend fun AttachedSettings.sendWaiting()        // after the gate opened by any path: clears passwordNeeded, sends the waiting change
  ```

- [ ] **Step 1: Write the failing tests** in `AdminGateTest`:
  - `opensOnlyWhenTheServerSaysYes`: unlock with `Refused("wrong_password")` → `isOpen()` false; with `Ok(Unit)` → true.
  - `zeroesThePasswordEveryTime`: for `Ok`, `Refused`, and an `unlockCall` that throws `IOException`, the array passed in is all `'\u0000'` afterwards (the throw still propagates).
  - `closesAfterNineMinutes`: open at `now = 0`; `now = OPEN_MS - 1` → open; `now = OPEN_MS` → closed.
  - `closeShutsAtOnce`.
  In `SettingsWriteTest`, build `SharedSettings` with a gate over a fake `unlockCall`; replace every `shared.unlocked()` with `gate.unlock("pw".toCharArray())` returning `Ok`. Keep all existing assertions.
- [ ] **Step 2:** Run `.\gradlew.bat --init-script $INIT :app:testDebugUnitTest --tests "com.deepak.videolibrary.server.AdminGateTest" --tests "com.deepak.videolibrary.server.SettingsWriteTest"`. Expected: compile FAIL (`AdminGate` unknown).
- [ ] **Step 3: Implement.** `AdminGate` as above. `SharedSettings.write` checks `gate.isOpen()`; `needsPassword()` calls `gate.close()`. `AttachedSettings.unlockAndSend(password)` = `gate.unlock` then `sendWaiting()`; `sendWaiting()` holds the existing logic after `shared.unlocked()`. `ServerServices` creates `gate`; `ServiceLocator` passes `built.gate`. `ServerAdminPage`: drop `unlockedUntil`; `unlocked()` uses `server.gate.isOpen()`; `report()` calls `server.gate.close()` on `UnlockRequired`/`unlock_required`; the password dialog calls `server.gate.unlock(chars)`; after a successful `changePassword` call `server.gate.close()`. Remove `UNLOCK_MS` from `ServerSettings.kt` and `SharedSettings`.
- [ ] **Step 4:** Run the Step 2 command. Expected: PASS. Then `.\gradlew.bat --init-script $INIT :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin`. Expected: all unit tests pass; androidTest compiles (fix `AttachedSettingsTest`'s constructor call to pass a gate).
- [ ] **Step 5: Commit** `git commit -m "One admin unlock for the whole app (admin page, artwork pages, setup)"` with the files above.

### Task 2: The saved password store

**Files:**
- Create: `server/SavedAdminPassword.kt` (with `UnlockKeys`, `SaveStart`, `ReadStart`), `server/PasswordChars.kt`
- Test: `app/src/test/.../server/SavedAdminPasswordTest.kt`, `PasswordCharsTest.kt`, shared fakes `app/src/test/.../server/UnlockFakes.kt`

**Interfaces:**
- Produces:
  ```kotlin
  interface UnlockKeys {
      fun makeKeys(withCheck: Boolean): SecretKey   // deletes old keys first; returns the password key; throws GeneralSecurityException/IllegalStateException when it can't
      fun passwordKey(): SecretKey?                 // null when gone or unreadable
      fun checkKeyValid(): Boolean                  // false when invalidated or missing
      fun strongBiometricEnrolled(): Boolean
      fun delete()
  }
  data class SaveStart(val cipher: Cipher, val withCheck: Boolean)
  sealed interface ReadStart { data class Ready(val cipher: Cipher) : ReadStart; data object Gone : ReadStart; data object NothingSaved : ReadStart }
  class SavedAdminPassword(private val keys: UnlockKeys, private val store: ByteStore) {
      fun isSaved(): Boolean
      fun startSave(): SaveStart?                       // forgets the old copy first; null when keys can't be made
      fun finishSave(start: SaveStart, password: CharArray)   // does not zero the caller's array
      fun startRead(): ReadStart                        // Gone (after forget()) on: bad layout, key null, version 1 and !checkKeyValid(), version 2 and strongBiometricEnrolled()
      fun finishRead(cipher: Cipher): CharArray?        // null (after forget()) on AEADBadTagException or any GeneralSecurityException
      fun forget()                                      // keys.delete() and store.clear(), each in runCatching
  }
  internal fun utf8Bytes(chars: CharArray): ByteArray   // via CharsetEncoder; zeroes its intermediate buffer
  internal fun utf8Chars(bytes: ByteArray): CharArray   // via CharsetDecoder; zeroes its intermediate buffer
  ```
  `ByteStore` is the kit's `com.skywing.client.android.ByteStore` (`read`, `write`, `clear`), implemented by `FileByteStore`.

- [ ] **Step 1: Write the failing tests.** In `UnlockFakes.kt`: `SoftwareKeys : UnlockKeys` (javax `KeyGenerator.getInstance("AES")`, flags `checkValid`, `enrolled`, counter `made`) and `MemoryStore : ByteStore`.
  - `savesAndReadsBack`: save `"pässwörd€"`, read back equal.
  - `fileIsVersionIvCiphertext`: `enrolled = true` → first byte 1; `false` → 2; size = 1 + 12 + utf8 length + 16.
  - `startSaveForgetsTheOldCopyFirst`: saved, then `startSave()` without `finishSave` → `isSaved()` false.
  - `forgetDeletesKeysAndFile`.
  - `changedEnrolmentWipes`: version 1, `checkValid = false` → `Gone`, `isSaved()` false.
  - `pinOnlyThenNewFingerprintWipes`: saved with `enrolled = false`, then `enrolled = true` → `Gone`.
  - `missingKeyWipes`, `corruptFileWipes` (store holds `byteArrayOf(1, 2, 3)`), `tamperedFileWipes` (flip the last byte → `finishRead` null, not saved).
  - `nothingSavedIsNothingSaved`.
  - `PasswordCharsTest.roundTripsUnicode` for `utf8Bytes`/`utf8Chars`.
- [ ] **Step 2:** Run `.\gradlew.bat --init-script $INIT :app:testDebugUnitTest --tests "com.deepak.videolibrary.server.SavedAdminPasswordTest" --tests "com.deepak.videolibrary.server.PasswordCharsTest"`. Expected: compile FAIL.
- [ ] **Step 3: Implement** as in Interfaces. `Cipher.getInstance("AES/GCM/NoPadding")`; encrypt with the key's own random IV (`cipher.iv`); decrypt with `GCMParameterSpec(128, iv)`. Zero the plaintext byte array after `doFinal`.
- [ ] **Step 4:** Run the Step 2 command. Expected: PASS.
- [ ] **Step 5: Commit** `"Saved admin password: sealed copy with fresh keys, wiped when the phone's fingerprints change"`.

### Task 3: The unlock flow (all decisions, JVM-tested)

**Files:**
- Create: `server/AdminUnlockFlow.kt` (with `PhonePrompt`, `PromptKind`, `PromptResult`, `UnlockAvailability`, `TypedExtra`, `TypedAsk`)
- Modify: `server/AdminText.kt` (new texts)
- Test: `app/src/test/.../server/AdminUnlockFlowTest.kt`

**Interfaces:**
- Consumes: `AdminGate` (Task 1), `SavedAdminPassword`, `SaveStart`, `ReadStart`, `utf8Chars` (Task 2), `adminProblem` (existing).
- Produces:
  ```kotlin
  enum class UnlockAvailability { READY, NEEDS_ANDROID_11, NO_SCREEN_LOCK, UNAVAILABLE }
  enum class TypedExtra { TICK_BOX, SCREEN_LOCK_LINE, NONE }
  data class TypedAsk(val extra: TypedExtra, val note: String?)
  enum class PromptKind { UNLOCK, SAVE, KEEP_AFTER_CHANGE }
  sealed interface PromptResult { data class Passed(val cipher: Cipher) : PromptResult; data object Cancelled : PromptResult; data object Failed : PromptResult }
  fun interface PhonePrompt { suspend fun confirm(kind: PromptKind, cipher: Cipher): PromptResult }
  class AdminUnlockFlow(
      private val gate: AdminGate, private val saved: SavedAdminPassword,
      private val availability: () -> UnlockAvailability, private val phone: PhonePrompt,
      private val scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO,
      private val onMessage: (String) -> Unit,
  ) {
      val typed: StateFlow<TypedAsk?>
      fun ask(then: () -> Unit, onCancel: () -> Unit = {})   // ignored while an ask is waiting
      fun submit(password: CharArray, remember: Boolean)     // from the typed dialog; zeroes password
      fun cancel()                                            // typed dialog Cancel/dismiss → onCancel
      suspend fun keepAfterChange(newPassword: CharArray)    // when saved: re-seal or forget + UNLOCK_OFF_AFTER_CHANGE; does not zero the caller's array
      fun isSaved(): Boolean
      fun forget()
  }
  // AdminText.kt
  const val SAVED_NO_LONGER_WORKS = "The saved password no longer works. Type it once again."
  const val KEYS_CHANGED_NOTE = "Fingerprint or PIN unlock was turned off because this phone's fingerprints or screen lock changed. Type the password once again."
  const val NOT_SAVED_NOTE = "Not saved. Tick the box next time to try again."
  const val SCREEN_LOCK_LINE = "To unlock with fingerprint or PIN, set a screen lock on this phone."
  const val UNLOCK_OFF_AFTER_CHANGE = "Fingerprint or PIN unlock is off. Tick the box next time you type the password."
  const val REMEMBER_TICK = "Use fingerprint or PIN next time"
  fun unlockLine(on: Boolean): String  // "Unlock with fingerprint or PIN: on" / "...: off"
  ```
  Flow rules (spec 5.2): gate open → `then()`. Saved and `READY` → `startRead()`; `Gone` → typed with `KEYS_CHANGED_NOTE`; `Ready` → `phone.confirm(UNLOCK, cipher)`; `Passed` → `finishRead` → `gate.unlock` on `io` → `Ok`: `then()`; `wrong_password`/`password_not_set`: `forget()`, typed with `SAVED_NO_LONGER_WORKS`; other results: `onMessage(adminProblem(result))`, keep the copy. `Cancelled`/`Failed` → typed (no note). Not saved → typed with extra `TICK_BOX` if `READY`, `SCREEN_LOCK_LINE` if `NO_SCREEN_LOCK`, else `NONE`. `submit`: unlock with a copy; on `Ok` and `remember`: `startSave()` (null → `onMessage(NOT_SAVED_NOTE)`), `phone.confirm(SAVE, …)`, `Passed` → `finishSave`, else `onMessage(NOT_SAVED_NOTE)`; then `then()`. On a refused unlock: `onMessage(adminProblem(result))`, dialog closes (as today). The tick shows only while nothing is saved, so the first save never replaces a working copy.

- [ ] **Step 1: Write the failing tests** with fakes: `unlockCall` recording every array it got, `SoftwareKeys` + `MemoryStore` from `UnlockFakes.kt`, a scripted `PhonePrompt`, `scope = CoroutineScope(Dispatchers.Unconfined)`, `io = Dispatchers.Unconfined`:
  - `openGateRunsAtOnce` (no prompt, no unlock call).
  - `savedCopyUsesThePhonePromptAndUnlocks` (unlock got the saved password; `then` ran once).
  - `phoneCancelShowsTypedDialog` (`typed.value == TypedAsk(TypedExtra.NONE, null)`; copy kept).
  - `wrongSavedPasswordForgetsAndAsksToType` (note `SAVED_NO_LONGER_WORKS`; `isSaved()` false).
  - `unreachableKeepsTheCopy` (message `"The server didn't answer. Try again."`; `isSaved()` true; no typed dialog).
  - `changedFingerprintsForgetAndAskToType` (`checkValid = false` → note `KEYS_CHANGED_NOTE`).
  - `typedWithTickSavesAfterThePhoneConfirms`, `cancelledSaveLeavesNothingSaved` (message `NOT_SAVED_NOTE`, `then` still ran, `isSaved()` false).
  - `tickBoxOnlyWhenReadyAndNothingSaved`, `screenLockLineWhenNoLock`, `nothingExtraOnAndroid10`.
  - `secondAskWhileWaitingIsIgnored` (two `ask` calls before `submit` → one `then`).
  - `keepAfterChangeResealsOrForgets` (Passed → new password reads back; Cancelled → not saved + `UNLOCK_OFF_AFTER_CHANGE`).
  - `passwordArraysAreZeroedOnEveryPath` (every array the fake `unlockCall` received is all `'\u0000'` after each scenario above).
- [ ] **Step 2:** Run `.\gradlew.bat --init-script $INIT :app:testDebugUnitTest --tests "com.deepak.videolibrary.server.AdminUnlockFlowTest"`. Expected: compile FAIL.
- [ ] **Step 3: Implement** `AdminUnlockFlow` and the texts per the rules above.
- [ ] **Step 4:** Run the Step 2 command, then the whole unit suite. Expected: PASS.
- [ ] **Step 5: Commit** `"Unlock flow: phone prompt first, typing always possible, opt-in save"`.

### Task 4: The Android pieces (Keystore keys, availability, the phone's prompt)

**Files:**
- Create: `server/KeystoreUnlockKeys.kt`, `ui/PhoneUnlockPrompt.kt`
- Modify: `server/ServerServices.kt` (`savedPassword`)
- Test: `app/src/test/.../server/KeystoreAliasTest.kt`, `app/src/androidTest/.../server/UnlockAvailabilityTest.kt`

**Interfaces:**
- Consumes: `UnlockKeys`, `UnlockAvailability`, `PhonePrompt`, `PromptKind`, `PromptResult` (Tasks 2-3).
- Produces:
  ```kotlin
  class KeystoreUnlockKeys(private val context: Context, private val libraryId: String) : UnlockKeys
  fun passwordAlias(libraryId: String) = "skywing-admin-$libraryId"
  fun checkAlias(libraryId: String) = "skywing-admin-check-$libraryId"
  fun unlockAvailability(context: Context): UnlockAvailability
  class PlatformPhonePrompt(private val activity: Activity) : PhonePrompt   // @RequiresApi(30) inside
  ServerServices.savedPassword: SavedAdminPassword   // KeystoreUnlockKeys(appContext, libraryId) + FileByteStore(File(filesDir, "server-admin/$libraryId.bin"))
  ```
  `checkKeyValid()`: `Cipher.init(ENCRYPT_MODE, checkKey)`; `KeyPermanentlyInvalidatedException`, `InvalidKeyException`, `UnrecoverableKeyException` or a missing key → false. `strongBiometricEnrolled()`: API 30+ and `BiometricManager.canAuthenticate(BIOMETRIC_STRONG) == BIOMETRIC_SUCCESS`. `unlockAvailability`: below API 30 → `NEEDS_ANDROID_11`; `canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL) == BIOMETRIC_SUCCESS` → `READY`; else `!KeyguardManager.isDeviceSecure` → `NO_SCREEN_LOCK`; else `UNAVAILABLE`. `PlatformPhonePrompt`: `BiometricPrompt.Builder(activity)` with title per kind ("Unlock admin actions" / "Confirm to save" / "Confirm to keep using fingerprint or PIN"), subtitle "SkyWing Server", `setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)`, **no** `setNegativeButton` (it throws with `DEVICE_CREDENTIAL`); `authenticate(CryptoObject(cipher), CancellationSignal, mainExecutor, callback)` inside `suspendCancellableCoroutine` (cancel the signal on cancellation); `ERROR_USER_CANCELED`/`ERROR_CANCELED`/`ERROR_NEGATIVE_BUTTON` → `Cancelled`, other errors → `Failed`; `onAuthenticationFailed` (one bad finger) does nothing.

- [ ] **Step 1: Write the failing tests.** `KeystoreAliasTest.aliasesDifferPerLibrary` (`passwordAlias("a") != passwordAlias("b")`, neither equals a `checkAlias`). `UnlockAvailabilityTest` (instrumented): `availabilityMatchesThisEmulator` (API 29 → `NEEDS_ANDROID_11`; API 30+ on the emulator with no screen lock → `NO_SCREEN_LOCK`); `savingWithoutAScreenLockFailsQuietly` (API 30+: `SavedAdminPassword(KeystoreUnlockKeys(context, "test-lib"), FileByteStore(tempFile)).startSave()` returns null, nothing saved, no crash).
- [ ] **Step 2:** Run the unit test (`--tests "com.deepak.videolibrary.server.KeystoreAliasTest"`) and the instrumented class with `.\gradlew.bat --init-script $INIT :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.deepak.videolibrary.server.UnlockAvailabilityTest"`. Expected: compile FAIL.
- [ ] **Step 3: Implement** per Interfaces and the Global Constraints key parameters. `startSave()` turns the exception from key generation without a screen lock into `null`.
- [ ] **Step 4:** Run both. Expected: PASS (if the Gradle runner hits the UTP listener error, install both APKs and use `adb shell am instrument -w -e class <class> <test package>/androidx.test.runner.AndroidJUnitRunner`, as the last round did).
- [ ] **Step 5: Commit** `"Keystore keys and the phone's own prompt for the admin unlock (Android 11+)"`.

### Task 5: The unlock on screen

**Files:**
- Create: `ui/AdminUnlock.kt`
- Modify: `ui/ServerSettings.kt` (`ServerAdminPage`: `unlocked()`, the password dialog, Change admin password, Admin card line), `ui/AttachedSettingsPrompts.kt`, `ServiceLocator.kt` (`detachServer`: forget the saved copy next to the device key)
- Test: `app/src/androidTest/.../ui/AdminPasswordDialogTest.kt`; `app/src/test/.../server/DetachOrderTest.kt` (only if the step order it checks changes)

**Interfaces:**
- Consumes: `AdminUnlockFlow`, `TypedAsk`, `TypedExtra`, texts (Task 3); `PlatformPhonePrompt`, `unlockAvailability`, `ServerServices.savedPassword` (Task 4); `ServerServices.gate` (Task 1).
- Produces:
  ```kotlin
  @Composable internal fun rememberAdminUnlock(server: ServerServices, onMessage: (String) -> Unit): AdminUnlockFlow   // also renders AdminPasswordDialog while flow.typed != null
  @Composable internal fun AdminPasswordDialog(ask: TypedAsk, onUnlock: (CharArray, Boolean) -> Unit, onCancel: () -> Unit)
  ```
  The dialog: title "Admin password", the note (if any) above a `PillTextField` (password), then per `extra`: a 48 dp checkbox row `REMEMBER_TICK` (unticked at start), or the `SCREEN_LOCK_LINE` text, or nothing; buttons "Unlock" / "Cancel".
  Wiring: `ServerAdminPage.unlocked(action)` = `if (server.gate.isOpen()) run(action) else unlock.ask(then = { run(action) })`; remove `waitingForPassword` and its dialog. Change admin password: after `changePassword` returns `Ok`, `gate.close()` and, if `unlock.isSaved()`, `unlock.keepAfterChange(new)` before zeroing. Admin card (spec 5.4): `Text(unlockLine(unlock.isSaved()))` with a "Forget" `TextButton` when on (calls `unlock.forget()`, then message "Forgotten. Type the password next time."). `AttachedSettingsPrompts`: it keeps observing `attached.passwordNeeded`; when true it calls `unlock.ask(then = { scope.launch { attached.sendWaiting() } }, onCancel = { attached.cancelPassword() })` instead of showing its own dialog. `detachServer`: `forgetKey = { runCatching { deviceKey(libraryId).forget() }; runCatching { running.savedPassword.forget() } }`.

- [ ] **Step 1: Write the failing test** `AdminPasswordDialogTest`: `tickBoxShowsWhenReady` (node with text `REMEMBER_TICK` exists, is off); `screenLockLineInsteadOfTheTickBox` (text `SCREEN_LOCK_LINE` shown, no `REMEMBER_TICK`); `unlockPassesTheTick` (type "x", tick, tap Unlock → callback got `true` and an array equal to "x"); `noteShowsAboveTheField` (`SAVED_NO_LONGER_WORKS`).
- [ ] **Step 2:** Run the class on the emulator. Expected: compile FAIL.
- [ ] **Step 3: Implement** the dialog, `rememberAdminUnlock` (`PlatformPhonePrompt(LocalContext.current as Activity)`, scope `rememberCoroutineScope()`), and the wiring above.
- [ ] **Step 4:** Run the class, then `.\gradlew.bat --init-script $INIT :app:testDebugUnitTest :app:lintDebug`. Expected: PASS, lint 0 errors.
- [ ] **Step 5: Commit** `"Admin actions unlock with fingerprint or PIN; Forget on the Admin card; detach forgets it"`.

### Task 6: The setup's choices

**Files:**
- Create: `server/ArtworkSetup.kt`
- Modify: `server/AttachedSettings.kt` (`applySetup`), `server/AdminText.kt` (setup texts)
- Test: `app/src/test/.../server/ArtworkSetupTest.kt`; `app/src/androidTest/.../server/AttachedSettingsTest.kt` (add cases)

**Interfaces:**
- Consumes: `ArtworkSettings`, `SceneMetadataSettings` (existing); `SharedSettings.write`, `SettingsWrite` (existing); `AdminGate` (Task 1).
- Produces:
  ```kotlin
  enum class SetupStep { PERMISSION, KEYS, ORDER, PLACES, DONE }
  fun SetupStep.next(): SetupStep
  fun SetupStep.back(): SetupStep?            // null on PERMISSION = leave the setup
  fun setupStepLine(step: SetupStep): String  // "Step 1 of 4 · Permission", "Step 2 of 4 · Keys", "Step 3 of 4 · Which service first", "Step 4 of 4 · Where pictures go"
  data class SetupChoices(val portraitsFirst: String, val videoPosters: Boolean, val movieSections: Set<String>, val portraitSections: Set<String>)
  fun setupChoicesFrom(art: ArtworkSettings, scenes: SceneMetadataSettings): SetupChoices   // portraitSections empty unless art.enabled && art.adultConsent && art.portraitsOnFolders
  fun applySetupChoices(art: ArtworkSettings, scenes: SceneMetadataSettings, choices: SetupChoices): Pair<ArtworkSettings, SceneMetadataSettings>   // spec 5.3 "Save and finish"
  fun leaveNeedsConfirm(start: SetupChoices, now: SetupChoices, finished: Boolean): Boolean
  fun keyStatusText(saved: Boolean, test: ApiResult<KeyTestResult>?): String
      // !saved → "No key yet"; saved, no test → "Key saved"; Ok(ok=true) → "Key saved · Works ✓"; Ok(ok=false) → "The service refused this key";
      // Unreachable → "The server didn't answer"; other → adminProblem(test) ?: "Key saved"
  suspend fun AttachedSettings.applySetup(art: ArtworkSettings, scenes: SceneMetadataSettings): SettingsWrite
      // as requestArt + requestScenes together: device-only fields (deviceOnly(...), e.g. portraitsOnVideos) go to the local prefs;
      // then one shared.write of both halves under the send lock; refresh() on Saved; returns the result
  ```

- [ ] **Step 1: Write the failing tests** in `ArtworkSetupTest`:
  - `startsFromTheServersValues` (portrait sections hidden while portraits are off).
  - `finishTurnsOnMatchOnlineAndKeepsTheRest` (`ServerArtSettings.toServer(result).matchOnline` true; `disabledProviders`, `stashDbEndpoint`, `videoMode` unchanged).
  - `portraitsTickedTurnOnPortraitConsent` (`enabled`, `adultConsent`, `portraitsOnFolders` true, `portraitsOnVideos` false).
  - `noPortraitsLeavesConsentAsItWas` (`portraitsOnFolders` false; `adultConsent` unchanged for both start values).
  - `stepsGoInOrderAndBackLeavesFromTheFirst`, `stepLines`.
  - `leaveAsksOnlyAfterChanges` (same choices → false; changed → true; finished → false).
  - `keyStatusTexts` (each branch above).
  In `AttachedSettingsTest` (instrumented): `applySetupSendsOnceAndReturnsSaved` (one save call carrying the choices; `portraitsOnVideos` false in the local prefs), `applySetupNeedsPasswordWhenTheGateIsClosed` (consent change with a closed gate → `SettingsWrite.NeedsPassword`, nothing sent).
- [ ] **Step 2:** Run `--tests "com.deepak.videolibrary.server.ArtworkSetupTest"` and the instrumented class. Expected: compile FAIL.
- [ ] **Step 3: Implement** per Interfaces. `applySetupChoices` sets on scenes `enabled = true`, `allowedOnlineLookup = true`, `primary`, `videoPosters`, `movieSections`, `portraitSections`; on art the portrait fields as spec 5.3; nothing else.
- [ ] **Step 4:** Run both. Expected: PASS.
- [ ] **Step 5: Commit** `"Artwork setup: choices from the server's values, one write at the end"`.

### Task 7: The setup page

**Files:**
- Create: `ui/ArtworkSetupPage.kt`
- Modify: `ui/SettingsScreen.kt` (route `"Connection/SkyWingServer/Setup"`, title "Set up artwork"), `ui/ServerSettings.kt` (attach card's last step: "Set up artwork" + "Later"; "Set up artwork…" button at the top of `ArtworkAdminCard`; `SkyWingServerSettings(onSetup: () -> Unit)`), step 2 key rows (extend `ServerKeyRow` with `testAfterSave: Boolean = false` and a status line, or a small new row; builder's choice per spec 8)
- Test: `app/src/androidTest/.../ui/ArtworkSetupPageTest.kt`

**Interfaces:**
- Consumes: everything from Tasks 1-6.
- Produces:
  ```kotlin
  interface SetupActions {   // the page's only way out; ServerServices-backed in the app, fake in tests
      fun startChoices(): SetupChoices
      fun keySaved(provider: String): Boolean
      suspend fun saveKey(provider: String, key: String): ApiResult<*>
      suspend fun testKey(provider: String): ApiResult<KeyTestResult>
      suspend fun finish(choices: SetupChoices): SettingsWrite
  }
  @Composable internal fun ArtworkSetupPage(actions: SetupActions, unlock: AdminUnlockFlow, gateOpen: () -> Boolean, onLeave: () -> Unit)
  ```
  Screens and copy exactly as spec 5.3 (sketches and texts). Step 1: "Allow and continue" → `unlock.ask(then = { step = KEYS })`; if the gate is already open it shows "Unlocked ✓" and Next. A refused or cancelled unlock keeps step 1 with the message (for `password_not_set`: "Set the admin password on the NAS first."); the owner can only Close from there, because steps 2 and 4 need the unlock. Step 2: "Save and test" → if `!gateOpen()` ask first, then `saveKey` then `testKey`; status via `keyStatusText`; the ThePornDB note only while that key is missing. Step 4: tick table of three rows × (Movie poster, Portraits) checkboxes with `contentDescription` "<row>, movie poster" / "<row>, portraits"; "Scene posters on videos" `SwitchRow`. "Save and finish" → `finish(choices)`; `NeedsPassword` → `unlock.ask(then = { retry once })`; `Failed(text)` → show text, stay; `Saved` → the "All set" screen with "Done" → `onLeave()`. Close (✕) and Back on step 1 → `leaveNeedsConfirm(...)` ? dialog "Leave without saving your choices?" (Leave / Stay) : `onLeave()`. Step and choices in `rememberSaveable` (a `Saver` for `SetupChoices`).

- [ ] **Step 1: Write the failing test** `ArtworkSetupPageTest` with a fake `SetupActions` and an `AdminUnlockFlow` over a fake gate:
  - `walksFourStepsAndSavesOnce` (Next ×3, tick "Virtual folders, portraits", "Save and finish" → `finish` called once with `"virtual" in portraitSections`; "All set" text shown).
  - `keyIsSavedThenTested` (type a key, "Save and test" → `saveKey` then `testKey`; "Key saved · Works ✓" shown; field empty).
  - `tpdbNoteOnlyWhileItsKeyIsMissing`.
  - `closeAfterChangesAsksFirst` ("Leave without saving your choices?" shown; "Stay" keeps the page).
  - `finishAsksAgainWhenTheUnlockRanOut` (`finish` returns `NeedsPassword` first, then `Saved`; the flow re-opens the gate → `finish` called twice, "All set" shown).
- [ ] **Step 2:** Run the class on the emulator. Expected: compile FAIL.
- [ ] **Step 3: Implement** the page, the route, the two entry points, and the `ServerServices`-backed `SetupActions`.
- [ ] **Step 4:** Run the class. Expected: PASS.
- [ ] **Step 5: Commit** `"Guided artwork setup: permission, keys, which service first, where pictures go"`.

### Task 8: Whole check and hand-over

**Files:** `app/build.gradle.kts` (versionName `0.14.0`, unless the theme work already moved it); the progress ledger (git-ignored) `.superpowers/sdd/build-2/progress.md` in this worktree.

- [ ] **Step 1:** `.\gradlew.bat --init-script $INIT :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Expected: all unit tests pass (baseline + the new ones), lint 0 errors.
- [ ] **Step 2:** Full emulator suite `:app:connectedDebugAndroidTest`. Expected: all pass (baseline 192 + the new ones; skips as before).
- [ ] **Step 3:** One independent review agent (`ecc:kotlin-reviewer`) over the branch diff, with the spec's section 6 as the security brief. Fix critical and important findings test-first; log minors in the ledger.
- [ ] **Step 4:** Push; open a PR into the theme branch the owner named (never merge); app CI "Android APK" runs (paid minutes are fine, keep reruns few).
- [ ] **Step 5:** Install the preview APK on the phone; the owner runs spec section 7's device checks 1-7 one at a time. Report compile, unit, emulator and device lines separately; update the hand-over note in the shared notes folder.
