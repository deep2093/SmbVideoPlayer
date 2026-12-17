# Build 2: guided artwork setup and fingerprint/PIN admin unlock (design)

Date: 2026-12-15. App: SkyWing Android (`app/`). Branch: `feature/android-artwork-setup`, cut from
`feature/android-pixallery-themes` (PR #28). Before building, rebase onto the branch that has the owner's finished
theme changes (ask the owner which one). App-only: no server change, no kit change. Follows part 1 of the design phase
(`2026-12-14-compact-design-design.md`, which names this as part 2). Task plan:
`docs/superpowers/plans/2026-12-15-artwork-setup-and-fingerprint-unlock.md`.

## 0. Brought up to date (2026-12-17, before any code)

These points replace what the sections below say where they differ. Reasons are in the plan's ledger.

1. **Settings is a plain list of rows now** (owner, 2026-12-15). The setup is the page `"Server/Setup"` ("Set up
   artwork"), built from `SettingsGroup`, `RowState`, `RowPick`, `RowInfo`, `RowGo`, `RowDo`, `SwitchRow`, `SkyCheckbox`
   and `PasswordPillField`. It is opened by a row "Set up artwork" at the top of the Artwork group. After attaching, the
   Connected row's one button is "Set up artwork" and a row under it says "Later".
2. **The permission is written in step 1**, by "Allow and continue" (the server's `matchOnline`). The server tests a
   provider key only once a permission is on (`ProviderGate.keyTest`), so writing it at the end, as 5.3 says, would make
   every "Save and test" of a first setup fail. Leaving afterwards keeps the permission and the keys; the question says
   so. Portraits' own permission (`adultConsent`) is still written at the end, when portraits are ticked.
3. **A server whose settings were never saved** starts the setup from this device's own artwork settings, with the
   server's permissions and StashDB address: what the server itself takes over at the first artwork sync (D-093). Else a
   setup right after attaching would put the server's defaults in their place.
4. **A failed key test shows the server's own sentence** (as the key sheet does): it also covers a service that is down
   or busy, for which "The service refused this key" would be wrong.
5. **A refused typed password keeps the dialog open** and says why above the field, everywhere (the artwork pages do so
   today; the admin page closed it).
6. **Admin group:** a row "Fingerprint or PIN unlock" with On or Off, and while on a row "Forget the saved password".
   The rows are absent on a phone that can't do it.
7. **The manifest needs `USE_BIOMETRIC`** (no question to the owner; the platform prompt refuses to work without it).
8. **`setUnlockedDeviceRequired` only from Android 15 (API 35).** Before that, unlocking the phone by a weak face unlock
   left such a key unusable, and the saved password would be wiped for no reason. Every use asks for fingerprint or PIN
   in any case.
9. **Leaving the setup by the page's own back arrow, Back, or another page of the list** asks the same question; there
   is no separate ✕.
10. **The server queues look-ups as soon as its settings are saved**; its progress is under "Server details" now.

## 1. Why

The owner attaches SkyWing to their own SkyWing Server on the NAS for artwork. Today the artwork choices are spread
over four Settings pages and the admin page, and every admin action asks for the server's admin password by typing.

1. **Guided first-time artwork setup** (owner's idea, agreed 2026-12-14): after attaching, walk the owner through the
   four things the server needs, one step at a time: (a) permission, (b) keys for the picture services, each tested in
   place, (c) which service is tried first for what, (d) where portraits, movie posters and scene posters go. Skippable,
   and it can be run again from Settings.
2. **Unlock admin actions with the phone's fingerprint or PIN** ("way A", owner's choice 2026-12-15): type the admin
   password once and tick "Use fingerprint or PIN next time"; afterwards the phone's own prompt replaces typing.

The owner was told and accepted (2026-12-15): anyone who knows the phone's PIN can do admin actions from that phone;
this reverses decision D-040 ("never store the admin password") for an owner who opts in; on many Samsung phones face
unlock is not strong enough, so fingerprint and PIN work and face may not be offered. Way B (per-device admin keys on
the server) was declined as too big.

## 2. Goals, non-goals, anti-goals

Goals
- One short guided flow that leaves the server with consent, working keys, the portrait order and the picture places.
- Fingerprint or PIN instead of typing the admin password, opt-in, per phone, per attached library.
- Every place that asks for the admin password today asks the same way: the admin page's actions, a consent or
  StashDB address change from the artwork pages, and the setup.

Non-goals
- No server or kit change (so no new "service order" for scene pictures or movie posters: see 5.3).
- No change to which actions need the admin password (the server decides that).
- No face unlock work-around: only what Android rates as strong biometrics, or the screen-lock PIN/pattern/password.
- Android 10 (API 29) keeps typing the password (see 4.2).
- No new setup steps beyond the four agreed ones; no redesign of the existing artwork pages.

Anti-goals (a failure even if it works)
- The admin password ever shown, logged, sent anywhere but the server's unlock call, or kept outside the
  Keystore-sealed file.
- A saved password that keeps working after a new fingerprint is added, or after the screen lock is removed.
- A dead end: whatever goes wrong with the fingerprint path, typing the password must still be offered.
- A setup that changes server settings the owner did not see on a step.

## 3. Constraints and facts found in the code

- Admin unlock today: `ServerAdminPage` (`ui/ServerSettings.kt`) keeps its own 9-minute window (`unlockedUntil`,
  `UNLOCK_MS`; the server's unlock lasts 10 minutes) and shows a password dialog (`waitingForPassword`) before a
  marked action; "Change admin password" unlocks with the current password, then calls `changePassword`.
  `SharedSettings` (`server/SharedSettings.kt`) keeps a second, separate 9-minute window for consent and StashDB address
  changes, asked by `AttachedSettingsPrompts` through `AttachedSettings.unlockAndSend`. Both call the kit's
  `admin.unlock(CharArray)` and zero the characters afterwards.
- Provider keys while attached live on the server only (`ServerKeyRow`: Save key, Test, Remove; D-110). Saving and
  removing need the unlock; testing does not.
- The shared artwork row (`com.skywing.api.ArtworkSettings`, mapped by `ServerArtSettings`) holds, among others:
  `matchOnline` and `adultConsent` (the consents; changing them needs the unlock), `portraitsFirst` (`stashdb` | `tpdb`),
  `videoPosters`, `movieSections`, `portraitSections` (sections `original`, `virtual`, `custom`), `portraitsOnFolders`,
  `enabled`, `disabledProviders`.
- What the server asks for each kind of picture (server `artwork/match`): portraits ask both services, the
  `portraitsFirst` one first; scene matching asks both by fingerprint at once, then ThePornDB by name; scene pictures
  and movie posters come from ThePornDB only. So "which service first" is a real choice only for portraits.
- `MainActivity` is a `ComponentActivity`; `androidx.biometric`'s prompt needs a `FragmentActivity`. The platform
  `android.hardware.biometrics.BiometricPrompt` needs no new library and, from Android 11 (API 30), supports a
  Keystore key unlocked by "strong biometric or screen lock" (`setAllowedAuthenticators`,
  `KeyGenParameterSpec.setUserAuthenticationParameters`).
- The app already seals secrets with Keystore AES-GCM (`artwork/online/ProviderKeys.kt`) and stores sealed bytes with
  `FileByteStore` (whole-or-nothing writes). Backup is off (`allowBackup="false"`, and `data_extraction_rules.xml`
  excludes every domain), so the sealed file is never copied off the phone.
- Settings sub-pages are routes like `"Connection/SkyWingServer"`; Back goes to the parent route
  (`settingsParent` in `ui/SettingsScreen.kt`).
- The theme work is changing colours and shapes in another session: the new screens use only the shared settings
  pieces (`SettingsStaticCard`, `SwitchRow`, `SettingsChoice`, `EqualButtons`, `PillTextField`, `ui/Haptics.kt`) and
  `MaterialTheme` colours, so they follow whatever theme lands.

## 4. Approaches considered

### 4.1 How the admin unlock is remembered
- **Way A, chosen by the owner:** keep the admin password on the phone, sealed by a Keystore key that needs the
  phone's fingerprint or PIN for every use; decrypt it and call the existing unlock. App-only.
- Way B, declined: per-device admin keys on the server. Safer (revocable per device, no password on phones) but needs
  a server, kit and app change.

### 4.2 Which prompt (my call; it removes the new-dependency question)
- **Platform `BiometricPrompt`, Android 11 and newer (chosen).** No new library, no change of `MainActivity`'s type.
  Android 10 phones keep typing the password; the tick box does not show there.
- `androidx.biometric`: a new dependency (needs the owner's approval) and `MainActivity` would have to become a
  `FragmentActivity`. On Android 10 it could offer fingerprint only (no PIN with a sealed key there). Not worth it for
  two Samsung devices on current Android.

### 4.3 Which kind of key (my call)
- **AES-256-GCM, unlocked per use (chosen).** Simple and already used in the app. Saving needs one prompt too, which
  doubles as "check that it works" when the owner ticks the box.
- RSA public-key sealing (save without a prompt, read with one): saves a prompt after "Change admin password" but adds
  RSA/OAEP Keystore quirks. Not worth it.

### 4.4 How "a new fingerprint wipes it" is made reliable (my call)
A key that allows "fingerprint **or** PIN" is not reliably invalidated by a new fingerprint (Android applies
`setInvalidatedByBiometricEnrollment` to biometric-only keys). So next to the password key the app keeps a small
**check key** that is biometric-only and invalidated by enrolment. Before each use the app initialises a cipher with
the check key; if Android says it is permanently invalidated, the saved password is wiped. If no fingerprint was
enrolled when the password was saved (PIN only, so no check key), and a strong biometric is enrolled now, that also
counts as a new enrolment and wipes it.

### 4.5 Where the setup lives (my call)
- **A Settings sub-page, `"Connection/SkyWingServer/Setup"`, one step at a time (chosen):** reuses Settings'
  navigation, Back and theming; offered right after attaching and from the SkyWing Server page.
- A dialog: too cramped for keys and the places table on a phone. A separate activity: more code, new navigation.

## 5. Design

### 5.1 One admin gate for the whole app
New `server/AdminGate.kt`, one per `ServerServices` (`server.gate`):
- `isOpen()`: true for 9 minutes after an accepted unlock (as today).
- `suspend fun unlock(password: CharArray): ApiResult<*>`: calls the kit's `admin.unlock`, opens on `Ok`, zeroes the
  characters in every case.
- `close()`: on `unlock_required` from the server, after a password change, and on detach.

`ServerAdminPage`, `SharedSettings` and `AttachedSettings` use the gate instead of their own windows (one unlock now
covers the admin page, the artwork pages and the setup, as the server already does).

### 5.2 Fingerprint or PIN instead of typing

**Saved copy.** New `server/SavedAdminPassword.kt`:
- File `filesDir/server-admin/<libraryId>.bin` via `FileByteStore`: one version byte, the 12-byte GCM IV, the
  ciphertext of the UTF-8 password.
- Password key alias `skywing-admin-<libraryId>`: AES-256, GCM, no padding, randomized encryption,
  `setUserAuthenticationRequired(true)`, `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG or
  AUTH_DEVICE_CREDENTIAL)` (every use asks), `setUnlockedDeviceRequired(true)`, StrongBox when the phone has it (on
  `StrongBoxUnavailableException`, `ProviderException` or `KeyStoreException`, retry once without it).
- Check key alias `skywing-admin-check-<libraryId>`: AES-256 GCM, `setUserAuthenticationRequired(true)`,
  `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)`, `setInvalidatedByBiometricEnrollment(true)`. Made only
  when a strong biometric is enrolled; whether it was made is stored in the file's version byte (1 = with check key,
  2 = PIN only).
- Each save makes fresh keys (the old copy and keys are deleted first). The tick box shows only while nothing is saved,
  so a first save never replaces a working copy; only "Change admin password" re-saves over one (which no longer works
  anyway).
- The check key counts as "missing" on `KeyPermanentlyInvalidatedException`, `InvalidKeyException`,
  `UnrecoverableKeyException` or no key under its alias. Removing all fingerprints also invalidates it, which wipes the
  copy too (type once again).
- Behind a small `UnlockKeys` interface (make keys, get keys, "enrolment changed?", delete), so the JVM unit tests use
  plain software AES keys; the Android implementation uses the Keystore.

**When it is offered.** `UnlockAvailability`: `Ready` when Android 11+ and
`BiometricManager.canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL) == SUCCESS`; `NeedsAndroid11` below API 30;
`NoScreenLock` when `KeyguardManager.isDeviceSecure` is false (the `canAuthenticate` error alone can't tell "no lock"
apart from other cases); `Unavailable` otherwise. The prompt never sets a negative button (Android refuses one together
with the screen-lock option).

**Asking for the unlock** (one composable controller, `rememberAdminUnlock(server)`, used by the admin page, the
artwork-page consent prompt and the setup):
1. If the gate is open: run the action.
2. If a copy is saved and availability is `Ready`: start the read (check key first; wiped if changed, see 4.4). Show
   the phone's prompt (title "Unlock admin actions", subtitle "SkyWing Server", strong biometric or screen lock) with
   the password key's cipher. On success: decrypt to a `CharArray`, `gate.unlock(chars)`, zero the bytes and
   characters, run the action.
   - Server says `wrong_password` or `password_not_set`: wipe the copy, show the typed dialog with "The saved password
     no longer works. Type it once again."
   - Server unreachable or too many tries: show the usual message, keep the copy.
   - Prompt cancelled, locked out, or any prompt error: show the typed dialog (the owner can always type or cancel).
   - Key invalidated (`KeyPermanentlyInvalidatedException`, key missing, or screen lock removed) or the file can't be
     read: wipe, show the typed dialog with "Fingerprint or PIN unlock was turned off because this phone's
     fingerprints or screen lock changed. Type the password once again."
3. Otherwise the typed dialog: the password field, and under it
   - availability `Ready` and nothing saved: a tick box "Use fingerprint or PIN next time" (off by default);
   - `NoScreenLock`: one line "To unlock with fingerprint or PIN, set a screen lock on this phone.";
   - `NeedsAndroid11` or `Unavailable`: nothing.
   On "Unlock": `gate.unlock` with a copy of the characters. If accepted and ticked: the phone's prompt "Confirm to
   save" with a fresh password key's cipher; on success seal and save; on cancel say "Not saved. Tick the box next
   time to try again." Then run the action. Zero every copy at the end.

**Change admin password.** Unchanged dialog. After the server accepts the new password, `gate.close()`; if a copy is
saved, the phone's prompt "Confirm to keep using fingerprint or PIN" seals the new password with fresh keys. If that
is cancelled the old copy is wiped (it no longer works) and the page says "Fingerprint or PIN unlock is off. Tick the
box next time you type the password."

**Forget.** The Admin card shows one line: "Unlock with fingerprint or PIN: on" with a "Forget" text button (no
unlock needed; deletes both keys and the file), or "off" with no button. Also forgotten: on "Stop using SkyWing
Server" (detach, next to the device key), on `wrong_password` / `password_not_set`, and on invalidation.

**Memory.** The decrypted bytes go straight into a `CharArray` through a `CharsetDecoder`; the byte array, the
intermediate buffers and the characters are zeroed in `finally` blocks. Nothing about the password or the keys is
logged (only exception class names, as the page does today). Limit, unchanged from today: the typed password passes
through a Compose `String`, which can't be wiped.

### 5.3 Guided artwork setup

**Where and when.**
- Offered once, right after attaching: the attach card's last step gets "Set up artwork" (main button) next to
  "Later" (today's "Done").
- Always available on the SkyWing Server page: a "Set up artwork…" button at the top of the Artwork card.
- Route `"Connection/SkyWingServer/Setup"`. The step and the choices survive rotation (`rememberSaveable`); a typed
  password does not.
- Every step: a step line ("Step 2 of 4 · Keys") with four small marks, Back and Next at the bottom, Close (✕) at the
  top. Back on step 1 or Close leaves; if steps 3–4 were changed and not saved, ask "Leave without saving your
  choices?" (Leave / Stay). Keys saved in step 2 stay saved either way.
- The steps start from the server's current values, so running it again shows what is set now.

**Step 1 of 4: Permission.**
```
 Set up artwork                                    ✕
 ●───○───○───○   Step 1 of 4 · Permission

 SkyWing Server finds posters and portraits online.
 To do that it sends cleaned file and folder names,
 performer names and file fingerprints to StashDB
 and ThePornDB. Never addresses, passwords or
 full paths.

 This needs the server's admin password.

                        [ Back ]  [ Allow and continue ]
```
"Allow and continue" asks for the unlock (5.2: the phone's prompt if saved, else the typed dialog with the tick box).
Once the gate is open the step shows "Unlocked ✓" and Next. Nothing is written yet; the consent is written with the
other choices at the end. My calls (from the builder check): the unlock is asked on every run, also when consent is
already on, because saving keys in step 2 and the final write need it (with a saved copy it is one touch). A cancelled
or refused unlock keeps step 1 with the message (for `password_not_set`: "Set the admin password on the NAS first.");
from there the owner can only Close. This one consent covers both server consents: `matchOnline`, and `adultConsent`
when portraits are ticked in step 4 (its text names performer names, as the existing portrait pop-up does).

**Step 2 of 4: Keys.**
```
 ●───●───○───○   Step 2 of 4 · Keys

 Each service needs your own key, from your account
 page on its website. Keys are kept on the server only.

 StashDB                        Key saved · Works ✓
 [ API key  ••••••••••          ]  [ Save and test ]

 ThePornDB                      No key yet
 [ API key                      ]  [ Save and test ]

 Without a ThePornDB key there are no scene pictures
 or movie posters.

                                  [ Back ]  [ Next ]
```
"Save and test" saves the key on the server (needs the open gate; asks again if it closed) and runs the server's test
right away; the line beside the name shows the result ("Works ✓", "The service refused this key", "The server didn't
answer"). A saved key can be tested again with a "Test" text button. The ThePornDB note shows only while that key is
missing. Next is always allowed (a key can be added later). The key text is cleared from the field after sending and
never shown again (as `ServerKeyRow` today; reuse it with a save-then-test option).

**Step 3 of 4: Which service first.**
```
 ●───●───●───○   Step 3 of 4 · Which service first

 People portraits: try first
 [  StashDB  |  ThePornDB  ]
 If the first has no picture, the other one is asked.

 Scene pictures and movie posters
 ThePornDB. StashDB also helps recognise scenes.

                                  [ Back ]  [ Next ]
```
Only portraits have a real order on the server (section 3). Making the order choosable for scene pictures and movie
posters would need a server change: listed as a follow-up, not built here.

**Step 4 of 4: Where pictures go.**
```
 ●───●───●───●   Step 4 of 4 · Where pictures go

                      Movie poster   Portraits
 Original folders         [✓]          [ ]
 Virtual folders          [ ]          [✓]
 Custom folders           [ ]          [ ]

 Scene posters on videos                [ on ]

                       [ Back ]  [ Save and finish ]
```
The same three sections and wording as the existing "Show movie posters in" and "Show performer portraits in" pages
("Movie folders inside the folders you added", "Folders made from file names", "Your folders and their name groups"
as each row's small second line; on narrow phones the second line may be dropped, the builder decides by layout).
Each tick box is at least 48 dp and is read by TalkBack as "Original folders, movie poster, ticked".

**Save and finish.** One write of the shared row, built from the current settings plus the choices:
- scenes: `enabled = true`, `allowedOnlineLookup = true` (so `matchOnline` is on: the step 1 consent),
  `primary` = the portrait choice, `videoPosters`, `movieSections`, `portraitSections`;
- artwork: with any portrait section ticked, `enabled = true`, `adultConsent = true`, `portraitsOnFolders = true`,
  `portraitsOnVideos = false` (as the existing portrait page does); with none, `portraitsOnFolders = false` and
  `adultConsent` as it was;
- everything else as it is now (including `disabledProviders` and the StashDB address).
New `AttachedSettings.applySetup(art, scenes): SettingsWrite` works like today's two change paths together: the
device-only fields (`portraitsOnVideos` among them, which the shared row never carries) go to this device's own
settings, then one send of both halves under the existing send lock, returning the result. If the gate closed meanwhile the result is `NeedsPassword`: the setup asks for the unlock again and
retries once. On `Saved`:
```
 All set. SkyWing Server looks for pictures on its own.
 Progress shows on the SkyWing Server page, under Artwork.
                                               [ Done ]
```
(Builder: check whether the server queues the look-ups when the row changes or on its next run, and word the line to
match.) On `Failed` the step stays with the message.

### 5.4 Admin card after Build 2
```
 Admin
 [ Change admin password ] [ Make a pairing code ]
 Unlock with fingerprint or PIN: on        [ Forget ]
 [        Stop using SkyWing Server         ]
```

## 6. Security notes (ecc:security-review)

- Threat accepted by the owner: whoever unlocks the phone (fingerprint or PIN) can unlock admin actions from it for 9
  minutes. Mitigations kept small: opt-in per phone; per-use prompt; wiped on new fingerprint, screen-lock removal,
  wrong password, detach; "Forget" one tap away.
- The key never leaves the Keystore (StrongBox when present); the file is useless without it and is excluded from
  backup and device transfer.
- No password text in logs, crash reports, notices or UI. Messages are the app's own fixed texts.
- The server's own limit on wrong tries still applies; a saved copy that stops working is wiped after the first
  `wrong_password`, so it can never hammer the limit.
- Record a decision in the server repo's decision log when its docs are next touched: "D-040 reversed for an owner who
  opts in (Build 2)". Not done in this app branch.

## 7. How it is checked

Unit tests (JVM, `app/src/test`):
- `AdminGate`: opens only on `Ok`; zeroes the password on every path; 9-minute window with a fake clock; `close()`.
- `SharedSettings` and `AttachedSettings` with the gate (existing `SettingsWriteTest` adapted); `applySetup` sends
  once and returns the result.
- `SavedAdminPassword` with software keys: save/read round trip; file layout; fresh keys on each save; forget deletes
  everything; enrolment changed, key gone, PIN-only file plus a new biometric, and a corrupt file all wipe and return
  "gone".
- The unlock decisions as a pure function (saved/available/gate/result → next step): every branch in 5.2, including
  "wrong password wipes", "unreachable keeps", "cancel shows the typed dialog", "tick plus accepted asks to save".
- Setup: prefill from settings; the step order and Back; "leave without saving" only after changes; the final row for
  each combination of choices; the key-status texts.

Instrumented (emulator `skywing_test`, Compose tests):
- The setup page walked end to end with fake actions: four steps, the table's ticks, one `applySetup` call with the
  right choices, "Leave without saving" on Close.
- The typed dialog on the emulator (no screen lock): no tick box, the "set a screen lock" line shown;
  `UnlockAvailability` is `NoScreenLock`.

Device checks (owner, preview APK on the phone; one at a time):
1. Type the password with the box ticked, confirm with fingerprint; the next admin action shows the phone's prompt and
   works.
2. In the prompt choose "Use PIN"; it works.
3. Add a new fingerprint in the phone's settings; the next admin action asks to type the password (then delete it
   again if wanted: that also turns it off once more).
4. Change the admin password, confirm with fingerprint; the next action works by fingerprint.
5. Forget; the next action asks to type.
6. Run "Set up artwork" from Settings: keys tested in place, choices saved, the Artwork pages show them.
7. Face: note whether the phone offers it (information only).

Reported as separate lines: compile, unit tests, emulator tests, device checks; anything not run says "not run".

## 8. Left to the builder

- Exact Compose layout of the step line, the table's column widths on phones and tablets, and whether rows show their
  second line on narrow screens.
- Reusing `ServerKeyRow` with a save-then-test option versus a small new row for step 2.
- How `rememberAdminUnlock` is shaped (a controller object with `ask(action)`, or a dialog host), as long as all three
  callers use it.
- Exact wording of the "All set" line after checking the server's behaviour.
- The versionName (0.14.0 unless the theme work already moved it).

## 9. Follow-ups (not in Build 2)

- A choosable service order for scene pictures and movie posters (needs a server change).
- The D-040 decision entry in the server repo.
