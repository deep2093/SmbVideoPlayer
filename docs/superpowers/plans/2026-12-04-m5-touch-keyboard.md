# M5 Part 1: touch keyboard Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** On a touch handheld, every SkyWing text box opens the Windows touch keyboard, stays visible above it, and
Enter does Search / Next / Done; nothing changes for mouse and keyboard on the laptop.

**Architecture:** A Windows layer (`platform/KeyboardWindows.kt`, plain JNA COM) and a pure opener
(`KeyboardOpener`: documented way first, guarded backup, remembers the way that worked) run on one background STA
thread inside a `TouchKeyboard` service. `SkyField` tells the service when a box gets or loses the cursor, through
`LocalTouchKeyboard`; pages, in-window dialogs and dialog windows read the keyboard's position through pure placement
math (`KeyboardPlacement.kt`) and Compose helpers (`KeyboardAware.kt`).

**Tech Stack:** Kotlin 2.1.21, Compose Multiplatform 1.8.2 (Desktop), JVM 17, JNA 5.14 (no jna-platform), JUnit4 +
`kotlin.test`, Compose `createComposeRule`.

**Spec:** `docs/superpowers/specs/2026-12-04-m5-touch-keyboard-design.md` (b45468d). Read it first; section numbers below
refer to it.

## Global Constraints

- Change only `windows/` and `docs/`. Branch `feature/windows-m5-handhelds`. Commit messages start with `M5:`. No push.
- No new dependency and no new DLL: plain JNA (`Native.load`, `Function.getFunction` on a vtable slot). Do not add
  `jna-platform`.
- COM IDs and slots exactly as spec section 3: `IInputPaneInterop` 75CF2C57-9195-4931-8332-F0B409E916AF (GetForWindow
  slot 6); `IInputPane2` 8a6b3f26-7090-4793-944c-c3f2cde26276 (TryShow 6, TryHide 7); `IFrameworkInputPane`
  5752238B-24F0-495A-82F1-2FD593056796 on CLSID D5120AA3-46BA-44C5-822D-CA8092C1FC72, in-proc (Location slot 6);
  `ITipInvocation` 37c994e7-432b-4834-a2f7-dce1f13b834b on CLSID 4ce576fa-83dc-4f88-951c-9d0782b4e376, local server
  (Toggle slot 3, argument `GetDesktopWindow()`). Activation class name `Windows.UI.ViewManagement.InputPane`.
- Every COM call runs on one background thread in a single-threaded apartment (`CoInitializeEx(null, 2)`), one at a
  time; never on the Compose/AWT event thread.
- Times: documented confirm 300 ms, backup confirm 500 ms, TabTip start wait 300 ms, hide confirm 300 ms, position
  check every 50 ms while confirming, poll every 200 ms only while a box has the cursor, close 150 ms after the cursor
  leaves every box, page space animation 200 ms (`snap()` when `LocalAnimationEffects` is false), margin 8 dp.
- Never close a keyboard SkyWing didn't open. Never toggle unless the position was read and says closed (to open) or
  open (to close). Never log typed text. Never change a Windows setting.
- Exact copy: page "Touch and controller", subtitle "Touch keyboard and game controller", row "Show touch keyboard",
  choices "Automatic", "Always", "Never", line "Automatic: when you tap a box with a finger or pen, or click one on a
  handheld." Preferences node `com/skywing/desktop/input`, key `touchKeyboard`, value the enum name.
- Corners only through `SkyRadius` (`CornerSystemTest`). Keep each file's stored line endings (`git ls-files --eol`).
- Public repo: no real addresses, hostnames, user paths or names in code, tests, docs or commits.

## Review Focus

1. A dialog window closes while the keyboard is open: it closes 150 ms later unless a box (in any window) has the
   cursor again → Task 5 `aBoxInAnotherWindowKeepsItAfterTheDialogGoes`.
2. Alt+Tab away or minimise while SkyWing's keyboard is open: it closes; a keyboard the user opened stays → Task 5
   `windowGoneClosesOnlyOurs`.
3. 200 % scaling, and a window on a screen left of the main one (negative coordinates) → Task 4
   `coverAt200PercentOnAScreenToTheLeft`.
4. Show password pressed while typing the password: the password scope follows → Task 6
   `showingThePasswordDropsThePasswordScope`.
5. The setting switched to Never while SkyWing's keyboard is open: nothing new opens; the open one closes when the
   cursor leaves, as usual → Task 5 `neverStopsOpeningButStillClosesOurs`.

---

### Task 1: Rules and the setting

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/platform/KeyboardRules.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/platform/KeyboardRulesTest.kt`

**Interfaces:**
- Produces: `enum class KeyboardSetting(val label: String) { AUTOMATIC("Automatic"), ALWAYS("Always"), NEVER("Never") }`;
  `enum class FocusCause { KEY, FINGER, MOUSE }`;
  `data class HandheldFacts(val builtInTouch: Boolean, val tabletPosture: Boolean, val controller: Boolean, val screenInches: Double?) { val handheld: Boolean }`;
  `fun shouldOpen(setting: KeyboardSetting, cause: FocusCause, handheld: () -> Boolean): Boolean`;
  `class KeyboardPreferences(node: Preferences = Preferences.userRoot().node("com/skywing/desktop/input")) { fun setting(): KeyboardSetting; fun setSetting(value: KeyboardSetting) }`.

- [ ] **Step 1: Write the failing tests**
  - `automaticOpensForAFinger`: `shouldOpen(AUTOMATIC, FINGER) { false }` is true.
  - `automaticOpensForAMouseOnlyOnAHandheld`: MOUSE with handheld true → true, false → false.
  - `automaticNeverOpensForKeys`: KEY → false, and the `handheld` lambda is not called (count calls).
  - `alwaysAndNever`: ALWAYS → true for KEY, FINGER, MOUSE; NEVER → false for all.
  - `handheldNeedsTouchTabletAndControllerOrSmallScreen`:
    `HandheldFacts(true, true, true, null).handheld` true; `(true, true, false, 8.8)` true; `(true, true, false, 13.3)`
    false; `(true, true, false, null)` false; `(false, true, true, 8.8)` false (the laptop: no touch);
    `(true, false, true, 8.8)` false (Windows says a keyboard is attached).
  - `settingIsSavedByName`: on a test node (`Preferences.userRoot().node("com/skywing/desktop/test-input-" + System.nanoTime())`,
    removed in `@After`), default `AUTOMATIC`; after `setSetting(NEVER)` a new `KeyboardPreferences(node)` reads
    `NEVER`; a stored `"BOGUS"` reads `AUTOMATIC`.
- [ ] **Step 2:** Run `.\gradlew.bat -p windows test --tests "com.skywing.desktop.platform.KeyboardRulesTest" --no-daemon`.
  Expected: FAIL (unresolved references).
- [ ] **Step 3:** Implement `KeyboardRules.kt`. `handheld` = `builtInTouch && tabletPosture && (controller || (screenInches ?: 99.0) < 10.0)`.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `M5: touch keyboard rules and setting`.

### Task 2: The opener (documented first, guarded backup)

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/platform/KeyboardOpener.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/platform/KeyboardOpenerTest.kt`,
  `windows/src/test/kotlin/com/skywing/desktop/platform/FakeKeyboardWindows.kt` (shared with Task 5)

**Interfaces:**
- Produces: `data class ScreenRect(val left: Int, val top: Int, val right: Int, val bottom: Int) { val isEmpty: Boolean }`;
  `interface KeyboardWindows { fun position(): ScreenRect?; fun tryShow(window: Long): Boolean; fun tryHide(window: Long): Boolean; fun toggle(startIfMissing: Boolean): Boolean; fun passwordScope(focusWindow: Long, password: Boolean) }`
  (`position()` null = can't tell; empty = closed; `toggle` false = Windows couldn't be reached);
  `enum class Way { DOCUMENTED, BACKUP }`; `data class Opened(val opened: Boolean, val way: Way?, val millis: Long)`;
  `class KeyboardOpener(windows: KeyboardWindows, now: () -> Long = { System.nanoTime() / 1_000_000 }, pause: (Long) -> Unit = Thread::sleep) { val ours: Boolean; val remembered: Way?; fun open(window: Long): Opened; fun close(window: Long): Boolean; fun seen(position: ScreenRect?) }`.
  `seen` with an empty rectangle sets `ours` false (the user closed it).

- [ ] **Step 1: Write the failing tests** with `FakeKeyboardWindows` (records calls; opens or closes after a set number
  of `position()` reads; its clock moves only through `pause`).
  - `alreadyOpenIsLeftAloneAndNotOurs`: position open at start → `Opened(true, null, _)`, no tryShow or toggle, `ours` false.
  - `documentedWayThatWorksIsRemembered`: tryShow, then open within 300 ms → `way == DOCUMENTED`, `remembered == DOCUMENTED`, no toggle.
  - `documentedYesIsNotTrusted`: tryShow returns true but it stays closed for 300 ms → one toggle; it opens →
    `way == BACKUP`, `remembered == BACKUP`.
  - `rememberedBackupSkipsTheDocumentedWay`: after a BACKUP open and a close, the next `open` makes no tryShow call.
  - `toggleOnlyWhileClosed`: the position turns open at the read right before the toggle → no toggle; `way == DOCUMENTED`.
  - `positionUnknownNeverToggles`: `position()` null throughout → tryShow called, toggle never; `Opened(false, null, _)`.
  - `startsTheKeyboardProgramOnlyWhenNeeded`: `toggle(false)` returns false → `toggle(true)` is called once; if that
    fails too → `Opened(false, null, _)`.
  - `closeOnlyOurs`: `close` while `ours` is false makes no call and returns false.
  - `closeUsesTryHideThenGuardedToggle`: ours, tryHide leaves it open for 300 ms → one toggle; closed → `ours` false.
  - `userClosedItThemselves`: after an open, `seen(ScreenRect(0, 0, 0, 0))` → `ours` false, and `close` makes no call.
- [ ] **Step 2:** Run with `--tests "com.skywing.desktop.platform.KeyboardOpenerTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement `KeyboardOpener`: confirm by reading `position()` every 50 ms up to the wait; read it once
  more right before any toggle; try `toggle(false)` first and `toggle(true)` only when that returns false (the Windows
  layer starts TabTip and waits itself).
- [ ] **Step 4:** Run again. Expected: PASS.
- [ ] **Step 5:** Commit `M5: touch keyboard opener with a guarded backup`.

### Task 3: The Windows calls and the handheld facts

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/platform/KeyboardWindows.kt`
- Modify: `windows/src/main/kotlin/com/skywing/desktop/playback/ScreenState.kt` (`Edid`, around `ScreenState.kt:54-177`)
- Test: `windows/src/test/kotlin/com/skywing/desktop/platform/KeyboardWindowsNativeTest.kt`; one test added to
  `windows/src/test/kotlin/com/skywing/desktop/playback/ScreenStateTest.kt`

**Interfaces:**
- Consumes: `KeyboardWindows`, `ScreenRect` (Task 2); `HandheldFacts` (Task 1).
- Produces: `object WindowsKeyboard : KeyboardWindows`; `object WindowsHandheld { fun read(): HandheldFacts }`;
  `fun windowHandle(window: java.awt.Window): Long` (0 when none); `fun focusedHandle(): Long?` (the native handle of
  the AWT focus owner); `Edid.sizeCm(edid: ByteArray): Pair<Int, Int>?` (bytes 21 and 22; null when either is 0 or
  the header is wrong) and `Edid.readSizeCm(devicePath: String): Pair<Int, Int>?`.

- [ ] **Step 1: Write the failing tests**
  - `ScreenStateTest.edidSizeIsInCentimetres`: a 128-byte EDID with the header and bytes 21 = 19, 22 = 12 → `19 to 12`;
    with byte 21 = 0 → null.
  - `KeyboardWindowsNativeTest` (`assumeTrue` Windows; `assumeTrue("the touch keyboard classes are registered", …)` when
    activation answers `REGDB_E_CLASSNOTREG`, as on a server CI image): `theDocumentedFactoryAnswers` (no exception,
    non-null interop pointer), `thePositionCanBeRead` (`WindowsKeyboard.position()` non-null),
    `handheldFactsRead` (`WindowsHandheld.read()` returns without throwing). It shows nothing and never calls
    `tryShow` or `toggle`.
- [ ] **Step 2:** Run both classes. Expected: FAIL.
- [ ] **Step 3:** Implement the COM calls of spec 6.1 through vtable slots; `toggle(true)` starts
  `%CommonProgramFiles%\microsoft shared\ink\TabTip.exe` when `CoCreateInstance` fails, waits 300 ms and tries once
  more; `passwordScope` calls `msctf.dll` `SetInputScope(hwnd, 31)` (IS_PASSWORD) or `0` (IS_DEFAULT);
  `WindowsHandheld.read`: `GetSystemMetrics(94)` has `0x01`, `GetSystemMetrics(0x2003) == 0`, `xinput1_4.dll`
  `XInputGetState(i, state) == 0` for any `i` in 0..3, and inches from the built-in screen (`Screens.paths()` entry
  with `outputTechnology == VrrScreen.INTERNAL`, `Edid.readSizeCm`, diagonal ÷ 2.54). Every failure returns the safe
  answer (null, false); nothing throws.
- [ ] **Step 4:** Run both classes. Expected: PASS (the native test runs on this laptop).
- [ ] **Step 5:** Commit `M5: Windows touch keyboard calls and handheld facts`.

### Task 4: Placement math

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/platform/KeyboardPlacement.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/platform/KeyboardPlacementTest.kt`

**Interfaces:**
- Consumes: `ScreenRect` (Task 2).
- Produces: `data class KeyboardCover(val top: Float, val left: Float, val right: Float, val docked: Boolean)` (window
  content units: AWT user space, equal to dp); `fun coverIn(keyboard: ScreenRect, scale: Float, content: java.awt.Rectangle): KeyboardCover?`
  (`content` = the window's content area on screen in user space; null when they don't overlap; user = pixels ÷ scale);
  `fun pageSpace(cover: KeyboardCover?, contentHeight: Float): Float`;
  `fun liftFor(top: Float, bottom: Float, cover: KeyboardCover?, margin: Float = 8f): Float`;
  `fun dialogAbove(dialog: java.awt.Rectangle, workArea: java.awt.Rectangle, keyboardTop: Int, margin: Int = 8): java.awt.Rectangle?`;
  `class DialogLift { fun lifted(original: java.awt.Rectangle, placed: java.awt.Rectangle); fun restore(current: java.awt.Rectangle): java.awt.Rectangle? }`.

- [ ] **Step 1: Write the failing tests**
  - `theOneXPlayerKeyboardFloats`: `ScreenRect(597, 536, 1323, 1136)`, scale 1.5, content `Rectangle(0, 0, 1280, 752)`
    → `docked == false`, `top` ≈ 357.33f, `left` 398f, `right` 882f.
  - `aFullWidthKeyboardAtTheBottomIsDocked`: `ScreenRect(0, 700, 1920, 1200)`, 1.5, content `(0, 0, 1280, 800)` →
    docked, top ≈ 466.67f.
  - `coverAt200PercentOnAScreenToTheLeft`: `ScreenRect(-3840, 1200, -1920, 2160)`, 2.0, content `(-1920, 0, 960, 1080)`
    → top 600f, docked.
  - `noOverlapIsNull`: a keyboard on another screen → null.
  - `pageSpaceOnlyWhenDocked`: docked top 466.67 in height 800 → ≈ 333.33f; floating → 0f; null → 0f.
  - `liftMovesTheBoxAboveTheKeyboard`: box 300..400, cover top 357.33 → ≈ 50.67f; a box above → 0f; the top never goes
    above 8 (box 20..700 → 12f).
  - `dialogMovesUpThenShrinks`: dialog `(340, 60, 600, 680)`, work area `(0, 0, 1280, 752)`, keyboard top 357 → top 0,
    height 349; dialog `(340, 40, 600, 300)` → moved to y 49, same height; a dialog already above → null.
  - `restoreOnlyWhenNotMovedByTheUser`: after `lifted(a, b)`, `restore(b)` → `a`; `restore(c)` with `c != b` → null.
- [ ] **Step 2:** Run with `--tests "com.skywing.desktop.platform.KeyboardPlacementTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement. Docked = the keyboard covers the content's full width (left ≤ content left + 1, right ≥
  content right − 1, in user space).
- [ ] **Step 4:** Run again. Expected: PASS.
- [ ] **Step 5:** Commit `M5: keyboard placement math`.

### Task 5: The TouchKeyboard service

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/platform/TouchKeyboard.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/platform/TouchKeyboardTest.kt`

**Interfaces:**
- Consumes: Tasks 1–3.
- Produces:
  `interface TouchKeyboardControl { val position: androidx.compose.runtime.State<ScreenRect?>; fun gotCursor(window: java.awt.Window?, cause: FocusCause, secret: Boolean); fun pressedInBox(window: java.awt.Window?, cause: FocusCause); fun lostCursor(); fun secretChanged(secret: Boolean); fun enterUsed(); fun windowGone(window: java.awt.Window) }`
  (`position`: the keyboard's rectangle while a box has the cursor and it is open, else null);
  `object NoTouchKeyboard : TouchKeyboardControl` (does nothing; `position` always null);
  `val LocalTouchKeyboard = staticCompositionLocalOf<TouchKeyboardControl> { NoTouchKeyboard }`;
  `val LocalKeyboardWindow = staticCompositionLocalOf<java.awt.Window?> { null }`;
  `class TouchKeyboard(scope: CoroutineScope, windows: KeyboardWindows = WindowsKeyboard, preferences: KeyboardPreferences = KeyboardPreferences(), handheld: () -> HandheldFacts = WindowsHandheld::read, handleOf: (java.awt.Window) -> Long = ::windowHandle, focusHandle: () -> Long? = ::focusedHandle, worker: CoroutineDispatcher = keyboardThread()) : TouchKeyboardControl { fun dispose() }`;
  `fun keyboardThread(): CoroutineDispatcher` (one daemon thread named "SkyWing touch keyboard" that calls
  `CoInitializeEx(null, 2)` before its first task).

- [ ] **Step 1: Write the failing tests** with `runTest` and a `StandardTestDispatcher` for both `scope` and `worker`,
  `FakeKeyboardWindows`, a test preferences node and fixed `HandheldFacts`.
  - `aFingerOpensIt`: `gotCursor(w, FINGER, false)` → one open; `position` non-null after the next poll.
  - `boxToBoxKeepsItOpen`: `lostCursor()` then `gotCursor` 100 ms later → no close.
  - `leavingClosesAfter150ms`: `lostCursor()` → no close at 149 ms, one close at 150 ms; no `position()` reads after
    another second.
  - `pressInTheFocusedBoxReopens`: after `enterUsed()` closed it, `pressedInBox(w, FINGER)` opens it again.
  - `aBoxInAnotherWindowKeepsItAfterTheDialogGoes`: `windowGone(dialog)` then `gotCursor(main, KEY, false)` within
    150 ms → no close; without the `gotCursor` → closed at 150 ms.
  - `windowGoneClosesOnlyOurs`: a keyboard open before `gotCursor` (the user's) → `windowGone` makes no close call;
    ours → closed.
  - `neverStopsOpeningButStillClosesOurs`: ours open, the setting saved as NEVER, `gotCursor(FINGER)` in another box →
    no new open; `lostCursor()` → closed at 150 ms.
  - `passwordScopeFollowsTheBox`: `gotCursor(w, FINGER, true)` → `passwordScope(h, true)`; `secretChanged(false)` →
    `passwordScope(h, false)`; `lostCursor()` after a secret box → `passwordScope(h, false)`.
  - `mouseOpensOnlyOnAHandheld`: MOUSE with `handheld == false` → no open; true → open.
- [ ] **Step 2:** Run with `--tests "com.skywing.desktop.platform.TouchKeyboardTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement. `shouldOpen` runs on the worker (the handheld facts are read only for MOUSE in AUTOMATIC);
  the setting is read from `preferences` at each decision. The poll (`windows.position()` every 200 ms on the worker,
  then `opener.seen(it)`) runs only while a box has the cursor. One `System.err.println("Touch keyboard: …")` line per
  open or close, with the way and the milliseconds only.
- [ ] **Step 4:** Run again. Expected: PASS.
- [ ] **Step 5:** Commit `M5: touch keyboard service`.

### Task 6: SkyField asks for the keyboard; Enter actions

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/SkyUi.kt` (`SkyField`, `SkyUi.kt:510-546`)
- Create: `windows/src/main/kotlin/com/skywing/desktop/KeyboardAware.kt` (only `LocalKeyboardCover` in this task)
- Test: `windows/src/test/kotlin/com/skywing/desktop/SkyFieldKeyboardTest.kt`

**Interfaces:**
- Consumes: `TouchKeyboardControl`, `LocalTouchKeyboard`, `LocalKeyboardWindow`, `FocusCause` (Tasks 1, 5);
  `KeyboardCover`, `liftFor` (Task 4); `LocalFocusVisible`, `LocalLiveInput`, `LocalFingerPress` (`ui/adaptive/Adaptive.kt`).
- Produces: `sealed interface EnterAction { data class Search(val then: () -> Unit = {}) : EnterAction; data class Next(val to: FocusRequester) : EnterAction; data class Done(val enabled: Boolean, val press: () -> Unit) : EnterAction }`;
  `SkyField(…, enter: EnterAction? = null)` (null keeps today's Enter behaviour);
  `val LocalKeyboardCover = staticCompositionLocalOf<KeyboardCover?> { null }` (the keyboard as this window sees it;
  Task 7 provides it).

- [ ] **Step 1: Write the failing tests** (a `RecordingKeyboard : TouchKeyboardControl` provided through
  `LocalTouchKeyboard`)
  - `aFingerPressAsksWithFinger`: `LocalFingerPress` true; click the box → `gotCursor(_, FINGER, false)`.
  - `aMouseClickAsksWithMouse`: finger false → `MOUSE`.
  - `focusByKeyAsksWithKey`: `LocalFocusVisible` true, `requestFocus()` → `KEY`.
  - `focusGivenRightAfterAFingerPressCountsAsFinger`: `LocalFocusVisible` false, `LocalLiveInput` says `Touch`,
    `requestFocus()` from code (a dialog opening on its box) → `FINGER`.
  - `aBoxUnderTheKeyboardIsBroughtAbove`: a box at y 600 in a scrolling 800 dp column, `LocalKeyboardCover` floating
    with top 357; focus it → its bottom is at most 349 dp.
  - `aSecondPressInTheBoxAsksAgain`: focused; click again → one `pressedInBox`.
  - `leavingTellsLostCursor`: focus moves to a button → `lostCursor()`.
  - `showingThePasswordDropsThePasswordScope`: focused with `secret = true`, recomposed with `secret = false` →
    `secretChanged(false)`.
  - `enterNextMovesTheCursor`: two boxes, the first with `Next(second)`; Enter → the second is focused; no `enterUsed`.
  - `enterDoneWhenEnabledPresses`: `Done(true) { pressed++ }` → `pressed == 1`, `enterUsed()` once.
  - `enterDoneWhenGreyedDoesNothing`: `Done(false) { pressed++ }` → `pressed == 0`, no `enterUsed`.
  - `enterSearchLetsTheCallerSeeEnter`: `Search { searched++ }` plus a caller `onPreviewKeyEvent` counting Enter →
    both count 1, `enterUsed()` once.
- [ ] **Step 2:** Run with `--tests "com.skywing.desktop.SkyFieldKeyboardTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement in `SkyField`: the cause is `KEY` when `LocalFocusVisible` is true, else `FINGER` when the
  live input is `Touch` or `LocalFingerPress` says finger, else `MOUSE`; a press seen at `PointerEventPass.Initial`
  (never consumed) while focused calls `pressedInBox`; the Enter handler (`Key.Enter`, `Key.NumPadEnter`, no modifier
  key) sits before the caller's `modifier` and returns false only for `Search`; while focused, each change of
  `LocalKeyboardCover` brings the box, plus `liftFor` extra space below it, into view through a
  `BringIntoViewRequester`.
- [ ] **Step 4:** Run again, then `SkyUiLogicTest` and `AccessibilitySemanticsTest`. Expected: PASS.
- [ ] **Step 5:** Commit `M5: text boxes ask for the touch keyboard; Enter actions`.

### Task 7: Keeping boxes and dialogs above the keyboard

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/KeyboardAware.kt`, `Main.kt` (`SkyWingWindowContent`: create `TouchKeyboard(rememberCoroutineScope())`, provide
  `LocalTouchKeyboard` and `LocalKeyboardWindow provides awtWindow` in the provider at `Main.kt:860`, `keyboardSpace()`
  on the page `Column` at `Main.kt:886`, a window listener calling `windowGone` on deactivate and iconify, `dispose()`
  when it leaves); `SkyUi.kt` (`NameDialog`: `keyboardLift()` on the `AlertDialog` modifier); `VideoRename.kt` (the
  same); `network/AddDriveDialog.kt` and `ChangeCoverDialog.kt` (inside each `DialogWindow`: provide
  `LocalKeyboardWindow provides window`, call `KeepDialogAboveKeyboard(window)`, and `windowGone(window)` on dispose).
- Test: `windows/src/test/kotlin/com/skywing/desktop/KeyboardAwareTest.kt`

**Interfaces:**
- Consumes: Tasks 4, 5, and `LocalKeyboardCover` (Task 6).
- Produces: `@Composable fun ProvideKeyboardCover(content: @Composable () -> Unit)` (provides `LocalKeyboardCover`,
  computed from `LocalTouchKeyboard.current.position` and `LocalKeyboardWindow`: the content area on screen and
  `graphicsConfiguration.defaultTransform.scaleX`; used at the main window's root and inside each dialog window; tests
  provide `LocalKeyboardCover` directly); `fun Modifier.keyboardSpace(): Modifier`;
  `fun Modifier.keyboardLift(): Modifier` (moves the element up by `liftFor`, and when it is taller than the space
  above the keyboard caps its height to that space); `@Composable fun KeepDialogAboveKeyboard(window: java.awt.Window)`.

- [ ] **Step 1: Write the failing tests**
  - `dockedKeyboardGivesThePageSpace`: `LocalKeyboardCover` docked, top 466 in an 800 dp tall content → the padded
    node's bottom padding is 334 dp after 200 ms; with `LocalAnimationEffects` false it is 334 dp at once.
  - `floatingKeyboardGivesNoSpace`: floating cover → 0 dp.
  - `aDialogLiftsAboveTheKeyboard`: a 200 dp box at y 300 with `keyboardLift()`, cover top 357 → its top at 149 dp.
  - `aTallDialogIsCappedAboveTheKeyboard`: a 500 dp box at y 150 with `keyboardLift()`, cover top 357 → its top at
    8 dp and its height at most 341 dp.
- [ ] **Step 2:** Run with `--tests "com.skywing.desktop.KeyboardAwareTest"`. Expected: FAIL.
- [ ] **Step 3:** Implement `KeyboardAware.kt` and the wiring. `KeepDialogAboveKeyboard` sets `window.bounds` on the
  event thread from `dialogAbove` (work area: `GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds`)
  and puts it back with `DialogLift.restore` when the cover goes.
- [ ] **Step 4:** Run `KeyboardAwareTest`, `HubBackNavigationTest`, `PlayerChromeTest`. Expected: PASS.
- [ ] **Step 5:** Commit `M5: pages and dialogs stay above the touch keyboard`.

### Task 8: Enter in every box

**Files:**
- Modify: `SearchBox.kt` (`SearchButton(…, onEnter: () -> Unit = {})` gives its `SkyField` `EnterAction.Search(onEnter)`);
  `VideoViews.kt:625` (`FolderSearchField(…, onEnter: () -> Unit = {})`); `FoldersScreen.kt:1055`, `FoldersScreen.kt:1385`
  and `ActorPage.kt:596` (pass `{ comeback.refocus.intValue++ }`); `ActorPage.kt:643` and `SettingsSearch.kt:213`
  (`Search()`); `ChangeCoverDialog.kt:538` (`Search { if (enabled && query.isNotBlank()) onSearch(query) }`);
  `network/AddDriveDialog.kt` (address: `Next(others)` while `othersOpen`, else `Done(state.canGoOn, state::primary)`;
  other addresses: `Done(state.canGoOn, state::primary)`; username: `Next(password)`; password: `Next(domain)` while
  `domainOpen`, else Done; domain and drive name: Done); `SkyUi.kt` `NameDialog` (Done with its confirm action,
  enabled `name.isNotBlank()`); `VideoRename.kt` (Done with the Rename action and its enabled rule, both lifted into
  vals); `ArtworkSettingsPage.kt:318` and `ArtworkSettingsPage.kt:330` (`Done(true) {}`).
- Test: in `SkyFieldKeyboardTest`, `pageSearchEnterCallsOnEnter` (a `SearchButton` with `onEnter` → called once); a new
  `windows/src/test/kotlin/com/skywing/desktop/AddDriveEnterTest.kt` rendering `AddDriveContent`:
  `usernameEnterGoesToPassword` and `passwordEnterSignsInWhenItCan` (a state that can go on → its primary action ran).

- [ ] **Step 1:** Write those failing tests. **Step 2:** Run them: FAIL. **Step 3:** Wire every call site.
- [ ] **Step 4:** Run them plus `SettingsSearchTest`, `ActorPageTest`, `GridFocusTest`, `AddDriveFlowTest`: PASS.
- [ ] **Step 5:** Commit `M5: Enter searches, moves on or finishes in every box`.

### Task 9: Settings › Touch and controller

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/TouchSettingsPage.kt`
- Modify: `SettingsScreen.kt` (`SETTINGS_GROUPS`, Watching: `SettingsPage("Touch and controller", "Touch keyboard and game controller", <icon>)`
  after Keyboard shortcuts; `pageContent`: `"Touch and controller" -> TouchAndControllerPage()`); `SettingsSearch.kt`
  (`entry("show-touch-keyboard", "Show touch keyboard", "Touch and controller", "touch keyboard on-screen tablet handheld typing osk")`
  after `keyboard-shortcuts`); `SettingsStructureTest.kt` (its page list); `automation/M3Checks.kt:62` if it lists the
  pages. Icon: an existing `SkyIcon` that suggests touch or a controller, else `SkyIcon.Keyboard`.
- Test: `windows/src/test/kotlin/com/skywing/desktop/TouchSettingsPageTest.kt`

**Interfaces:**
- Consumes: `KeyboardSetting`, `KeyboardPreferences` (Task 1).
- Produces: `@Composable fun TouchAndControllerPage(preferences: KeyboardPreferences = remember { KeyboardPreferences() })`,
  its row inside `SettingAnchor("show-touch-keyboard")`.

- [ ] **Step 1:** Failing tests: `choosingNeverSavesIt` (click "Never" → the test node reads `NEVER`);
  `theLineExplainsAutomatic` (the exact line from Global Constraints is shown).
- [ ] **Step 2:** Run them with `SettingsSearchTest` and `SettingsStructureTest`: FAIL.
- [ ] **Step 3:** Implement the page and the entries.
- [ ] **Step 4:** Run the four classes: PASS.
- [ ] **Step 5:** Commit `M5: Settings › Touch and controller`.

### Task 10: Test mapping, verification, hand-check build, handover

**Files:**
- Modify: `windows/tools/verify.ps1` (`$rules`: a new area `Touch keyboard`, pattern
  `windows/src/main/kotlin/com/skywing/desktop/(platform/\w+|KeyboardAware|TouchSettingsPage|SearchBox)\.kt$`, tests
  `platform.KeyboardRulesTest`, `platform.KeyboardOpenerTest`, `platform.KeyboardPlacementTest`,
  `platform.TouchKeyboardTest`, `platform.KeyboardWindowsNativeTest`, `SkyFieldKeyboardTest`, `KeyboardAwareTest`,
  `TouchSettingsPageTest`, `AddDriveEnterTest`, `SettingsSearchTest`, `SettingsStructureTest`; add
  `SkyFieldKeyboardTest` to the Accessibility / shared UI area and `AddDriveEnterTest` to SMB / shares);
  `windows/TESTING-POLICY.md` (the same in the section 3 table); `windows/docs/modernise/M5-RESULTS.md` (Part 1);
  `docs/PRODUCTION_PROGRESS.md` (the Part 1 handover).

- [ ] **Step 1:** Stage the pinned libmpv: copy `windows/build/native-resources/windows` from the `m4-work` worktree
  and compare `libmpv-2.dll`'s SHA-256 with `windows/legal/NATIVE-PROVENANCE.json`; stop if they differ.
- [ ] **Step 2:** `verify.ps1 -Mode focused -Base 6c87a43 -ListOnly`: every new class is selected. Tell the owner, then
  run focused, then full (three or more areas and `Main.kt` require it), both with `-AllowDesktopFocus`. Expected:
  PASS, 0 skipped.
- [ ] **Step 3:** One independent review of `6c87a43..HEAD` against the spec; fix its findings test first; rerun what
  the fixes touch.
- [ ] **Step 4:** Ask the owner how to get a build onto the OneXPlayer 3 for the spec section 7 hand check (a local
  `packageMsi` with `GITHUB_RUN_NUMBER` above the installed version, or CI after "push"), and give them the list.
- [ ] **Step 5:** Write the results and the handover (changed files, tests and outcomes, not tested, risks, hand
  checks) and commit `M5: Part 1 results and handover`.
