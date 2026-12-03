# M5 Part 1: the touch keyboard (design)

Date 2026-12-04. Branch `feature/windows-m5-handhelds` (from 6c87a43, the M4 head). Windows app only (`windows/`).
Brief: `windows/docs/modernise/SkyWing-PC-modernise-plan.md` 8.2 (ask 10, finding B26), prompt
`windows/docs/modernise/prompts/05-M5-handhelds.md` item 1. Where this design and the brief differ, this design wins:
the differences come from the checks in section 3.

## 1. Why

On a handheld (the owner's OneXPlayer 3: touch screen, built-in controller, no keyboard), tapping a SkyWing text box
does nothing: the Windows touch keyboard never appears, so search, a drive's address, username and password, and
rename can't be typed. Windows opens its keyboard by itself only for text boxes it can see through UI Automation, and it
sees none of SkyWing's (Compose draws them inside one canvas; confirmed 20 November). SkyWing must open and close the
keyboard itself, keep the box being typed in visible, and make Enter useful.

Success: on the OneXPlayer 3 every text box brings up the keyboard and stays visible; Username → Password keeps it
open; closing the dialog hides it; on the laptop with a mouse and keyboard nothing changes.

## 2. Owner decisions (2026-12-04)

- M5 is split in three parts; this is Part 1 ("ok add these and start part 1"). Part 2 is the controller, Part 3
  performance levels and battery.
- **When it opens (option 2, "Yes, option 2"):** a finger or pen tap into a box opens it; a mouse-pointer click (the
  handheld controller's mouse mode) also opens it when the PC has no keyboard attached. A setting overrides this.
- **How it opens:** Windows' documented way first, the older undocumented way as a guarded backup (approach B below).
- A check on the OneXPlayer 3 before the design ("Yes, send the check"); its results are in section 3.

## 3. Facts found

**Code today**
- All 13 text boxes go through `SkyField` (`SkyUi.kt`): page searches (`SearchButton` in `SearchBox.kt`, used by
  `FolderSearchField` and the Settings search), the actor-list search (`ActorPage.kt`), the Add network drive boxes
  (address, other addresses, username, password, domain, drive name), `NameDialog`, `VideoRename`, the cover search
  (`ChangeCoverDialog.kt`) and the Artwork API key and endpoint.
- Boxes live in three kinds of place: the main window's pages; dialogs inside the main window (`AlertDialog`:
  `NameDialog`, `VideoRename`); separate dialog windows (`DialogWindow`: `AddNetworkDriveDialog`, `ChangeCoverDialog`).
- Enter does nothing in any box today except the Settings search (opens the picked result) and the actor search (opens
  the first actor).
- There is no text box in the player, so the brief's step 7 (fullscreen player) has nothing to do now.
- Already built and kept: `InputMode` Mouse/Touch from the last pointer press (`Adaptive.kt`, using Compose's
  `PointerType.Touch` or Windows' hidden-cursor flag, because Windows delivers a finger as mouse input);
  `LocalFocusVisible` (true while the keyboard is in use); `LocalAnimationEffects` (Windows' animation setting).
- The Windows SDK is not installed on the laptop, so the interface IDs could not be read from its headers. Instead:
  `IInputPane` 640ada70-06f3-4c87-a678-9829c9127c28 and `IInputPane2` 8a6b3f26-7090-4793-944c-c3f2cde26276, and their
  method order (IInputPane: add_Showing, remove_Showing, add_Hiding, remove_Hiding, get_OccludedRect at slots 6–10;
  IInputPane2: TryShow 6, TryHide 7), come from Windows' own WinRT metadata. `IInputPaneInterop`
  75CF2C57-9195-4931-8332-F0B409E916AF (on the `Windows.UI.ViewManagement.InputPane` activation factory),
  `IFrameworkInputPane` 5752238B-24F0-495A-82F1-2FD593056796 (CLSID D5120AA3-46BA-44C5-822D-CA8092C1FC72) and
  `ITipInvocation` 37c994e7-432b-4834-a2f7-dce1f13b834b (CLSID 4ce576fa-83dc-4f88-951c-9d0782b4e376, "UIHostNoLaunch",
  local server) were confirmed by Windows answering S_OK where a made-up IID gets E_NOINTERFACE (build 26300).
  `ITipInvocation` is undocumented; its `Toggle(HWND)` at slot 3 is confirmed only by the device check below.
  `IFrameworkInputPane::Location` is at slot 6 (Advise, AdviseWithHWND, Unadvise before it), confirmed by the check
  returning real rectangles.

**The OneXPlayer 3 check** (a throwaway script outside the repo; a maximised plain window, buttons tapped by finger;
build 26300, 1920 × 1200 px at 150 % = 1280 × 800 dp)
- Documented `TryShow` on the window: S_OK and "yes", but **the keyboard did not open** within 2 s.
- Backup `ITipInvocation::Toggle(GetDesktopWindow())`: **opened it in 224 ms.**
- Documented `TryHide`: **closed it in 121 ms.**
- The keyboard is the **floating** kind there: 726 × 600 px at left 597, top 536 (half the screen's height, not full
  width, not at the bottom edge). The user can drag it.
- `IFrameworkInputPane::Location` gave that rectangle in screen pixels, and an empty one while closed.
  `IInputPane::get_OccludedRect` said height 0 for the floating keyboard: not usable.
- Windows' tablet-posture flag (`SM_CONVERTIBLESLATEMODE` = 0) is on for both the OneXPlayer and the laptop (which has
  a keyboard and no touch screen), so it can't tell them apart alone. `SM_DIGITIZER`: built-in touch on the
  OneXPlayer, none on the laptop. The Raw Input list shows 2 keyboards on the OneXPlayer (its button pads) and 7 on the
  laptop: not usable to tell "keyboard attached".

## 4. Goals, non-goals, anti-goals

Goals: the keyboard opens for every box under the rules in 6.2; the box being typed in, and a dialog's buttons, stay
above it; Enter does Search, Next or Done; a setting Automatic / Always / Never; password boxes tell Windows they are
password boxes.

Non-goals: the controller (Part 2; it adds "Y opens search with the keyboard"); a SkyWing on-screen keyboard (Part 2,
only if the Windows keyboard can't be driven by the controller); player text boxes (none exist); changing any Windows
setting (docked or floating, suggestions, the Windows touch keyboard settings).

Anti-goals (a failure even if it "works"):
- The keyboard popping up on the laptop when the owner clicks or tabs into a box with mouse and keyboard.
- SkyWing closing a keyboard the user opened themselves, or the backup's toggle closing a keyboard that was already
  open.
- Polling or work while nobody types: nothing runs unless a box has the cursor.
- The Compose (screen) thread waiting on Windows: the opening and checking happen off it.
- Typed text, passwords included, in any log.

## 5. Approaches

A. **Documented way only** (`InputPane.TryShow` / `TryHide`). Clean and future-proof, but the check shows it doesn't
   open the keyboard on the OneXPlayer: by itself it fails the owner's device.
B. **Documented way first, guarded backup** (chosen by the owner). Try `TryShow`; confirm with the keyboard's position;
   if it isn't open, use `ITipInvocation::Toggle`, only after the position says the keyboard is closed. Covers the
   OneXPlayer and PCs where the documented way works. The backup is undocumented and could break in a future Windows
   update; then it does nothing, and the setting text and the report say so.
C. **SkyWing's own on-screen keyboard for touch.** Works everywhere, but loses what the Windows keyboard gives (the
   user's languages, swipe typing, emoji, voice typing, clipboard) and is much more work.

Within B, the check adds one rule: Windows' "yes" from `TryShow` is not trusted; only the position decides.

## 6. Design

### 6.1 Opening and closing (`platform/TouchKeyboard.kt`, JNA, no new DLL)

- **Open:** if the keyboard is already open, do nothing and remember that SkyWing didn't open it. Otherwise call
  `TryShow` on the window that holds the box (the main window or the dialog window) and watch the position for up to
  300 ms. If it opened, remember for this run that the documented way works. If not, use the backup: only while the
  position says closed, create `ITipInvocation` (local server); if Windows can't reach it because the keyboard program
  isn't running, start `%CommonProgramFiles%\microsoft shared\ink\TabTip.exe`, wait 300 ms and try once more; call
  `Toggle(GetDesktopWindow())` and watch up to 500 ms. If the backup worked, remember it and go straight to it next time
  in this run (still guarded), so only the first open of a run pays the extra 300 ms. If neither works, nothing opens;
  the next tap tries again. The position is read once more just before the toggle; a keyboard that `TryShow` opens
  later than 300 ms and inside the few milliseconds after that read could still be closed by the toggle. That small risk
  is accepted: the log line shows it, and the hand check looks for it (builder check, my call).
- **Close:** only a keyboard SkyWing opened. `TryHide` first (it worked on the device); if it is still open after
  300 ms, the guarded backup toggle (only while the position says open).
- **Position:** `IFrameworkInputPane::Location`, screen pixels, empty when closed.
- **Threads:** all COM calls run on one background thread of their own, in a single-threaded apartment, one at a time;
  the screen thread only asks and is told. A call that fails is a quiet "not opened", never an error dialog.
- **Log:** one line when SkyWing opens or closes the keyboard, with the way that worked and the time it took; never
  text.

### 6.2 When it opens and closes

Setting **Show touch keyboard: Automatic / Always / Never**, default Automatic.

- **Automatic:** a box gains the cursor because of a pointer press (not Tab or arrow keys), and either the press was a
  finger or pen (`InputMode.Touch`), or the PC is a handheld: a built-in touch screen (`SM_DIGITIZER` has
  `NID_INTEGRATED_TOUCH`), the tablet-posture flag on, and either an XInput controller connected or a built-in screen
  under 10 inches (from its EDID size, which SkyWing already reads for screens). Focus a page or dialog gives a box right
  after such a press (the search button opening its box, a dialog opening on its first box) counts as that press.
- **A box that already has the cursor:** a press inside it that would open the keyboard under the rules above opens it
  again when it is closed (the user closed it with its own button, or Enter closed it), as Windows does for its own
  boxes. SkyWing sees from the position that the keyboard is closed, so a keyboard it opens again this way counts as
  its own (builder check, my call).
- **Always:** any time a box gains the cursor, by any input, and any press inside a box while the keyboard is closed.
- **Never:** SkyWing never opens it.
- **Closes:** when no box has had the cursor for 150 ms (so Username → Password keeps it open); when the dialog or window
  holding the box closes or is minimised; on an Enter that searches or submits (6.4).

### 6.3 Keeping the box visible

While a box has the cursor and the keyboard is open, SkyWing reads its position every 200 ms (it can be dragged) and
turns it into each window's own coordinates. The poll stops as soon as no box has the cursor.

- **Docked keyboard** (it spans the window's width at its bottom): the page gets a space at the bottom as tall as the
  keyboard covers, so everything, including the last search results, can scroll above it; the box is brought into view.
  The space grows and shrinks over 200 ms (at once with Windows' animation effects off).
- **Floating keyboard** (the OneXPlayer today): the page keeps its layout; only when the box with the cursor is under
  the keyboard is it scrolled to just above the keyboard's top. The rest of the page stays usable around the keyboard.
- **Dialogs inside the main window** (`NameDialog`, `VideoRename`): with either kind, the dialog moves up to sit in the
  space above the keyboard's top, and gets shorter if it must.
- **Dialog windows** (Add network drive, Change cover): with either kind, the window moves up so its bottom is above the
  keyboard's top; if it can't fit, its top goes to the top of the screen's work area and it gets shorter (the Add drive
  middle already scrolls while its title and buttons stay). When the keyboard closes, the window goes back to its place
  and size, unless the user moved or resized it meanwhile.

### 6.4 Enter

Each box says what Enter does; SkyWing handles Enter itself, so it works with a hardware keyboard too.

- **Search** (page searches, Settings search, actor search, cover search): closes the touch keyboard. The Settings and
  actor searches keep what Enter does today. A page search whose results are a `TileGrid` (`VideoViews.kt`) gives the
  focus to the first card in view, with the grid's existing `landInView`; every other search only closes the keyboard
  (builder check, my call: no new focus code in other screens).
- **Next** (a box followed by another in the same form): moves the cursor to the next box, so the keyboard stays.
  Add drive: address → other addresses; username → password → domain (when Advanced is open).
- **Done** (the last box of a form, and single-box dialogs): presses the form's main button when it is enabled
  (Add drive's Next / Sign in and continue, Rename's Save, `NameDialog`'s confirm) and closes the keyboard. While the
  main button is greyed (an empty address, a name not changed yet), Enter does nothing and the keyboard stays open, as
  a greyed button would (builder check, my call). A box with no main button (the Artwork key and endpoint) just closes
  the keyboard.

### 6.5 Password boxes

While a `secret` box has the cursor, SkyWing tells Windows the box holds a password (the documented `SetInputScope`
with `IS_PASSWORD` on the window that has the keyboard focus), and sets it back when the cursor leaves. If on the device
the keyboard still offers word suggestions for a password, the report says so; nothing else changes.

### 6.6 The setting

A new Settings page **Touch and controller** ("Touch keyboard and game controller"), in the Watching group after
Keyboard shortcuts; Part 2 adds its controller settings there. The row "Show touch keyboard" uses `SkySegmented`
(Automatic / Always / Never) with the line "Automatic: when you tap a box with a finger or pen, or click one on a
handheld." Saved in the preferences node `com/skywing/desktop/input` as `touchKeyboard`; Settings search finds it.

## 7. Testing

- **Unit tests (pure Kotlin):** the open rule (setting × input × focus by key or press × handheld facts); the handheld
  rule; the close timing (box to box keeps it; 150 ms); "never close what SkyWing didn't open"; the guarded backup and
  "remember the way that worked", with a fake keyboard; docked versus floating; coordinates at 100–200 % scaling; dialog
  move and shrink, and putting it back.
- **Compose UI tests** (with the fake keyboard): a touch press into a `SkyField` asks to open, a Tab doesn't; Next moves
  the cursor; Done presses the main button; the space for a docked keyboard brings the box into view.
- **Windows test** (native, gated like the other native tests; shows nothing): the five IDs answer, the position reads.
- **Test runs** follow `windows/TESTING-POLICY.md` (focused during the work, as the policy says at the end of Part 1;
  new files mapped in `verify.ps1`). A test that really opens the keyboard on the laptop takes the desktop: ask first.
- **Hand check on the OneXPlayer 3** (needs a build): every box by finger (search on each page, Settings search, actor
  search, drive address, username, password, domain, drive name, rename, new folder name, cover search, API key); the
  floating keyboard never hides the box; Username → Password keeps it open; closing the dialog hides it; Enter does
  Search / Next / Done; the controller's mouse mode click opens it; password suggestions; the setting's Always and Never.
  On the laptop: mouse and keyboard never open it.

## 8. Left to the builder

The shape of the keyboard state and how it reaches pages and dialogs (a CompositionLocal is expected); finding the
focused window handle for `SetInputScope` and the dialog's handle for `TryShow`; how a page focuses its first result;
the EDID size read and the XInput "connected" check; the log line's wording.

## 9. Risks

- `TryShow` may behave differently in SkyWing's own window than in the check's window; the position check handles both.
- A Windows update may break the undocumented backup; then nothing opens on such PCs (the hand check would show it, and
  Part 2's on-screen keyboard could become the last fallback).
- The handheld rule may miss the OneXPlayer when its controller is in a mode that hides the XInput device; the screen
  size covers that, and Always is the override.
