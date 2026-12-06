# M5 results: handhelds

This is the report for M5 (`prompts/05-M5-handhelds.md`, plan sections 8.1–8.3). M5 runs in three parts, agreed with
the owner on 2026-12-03:

- **Part 1, the touch keyboard:** done (this report).
- **Part 2, the game controller and typing with it:** next.
- **Part 3, low-end PCs:** the owner changed it from "notice a handheld" to "notice a low-end PC" (handheld, laptop or
  any weak device).
  - Levels Full / Balanced / Light come from the hardware, the power state and measured smoothness.
  - Settings › Performance offers Automatic / Light / Full with a reason line. Light only makes things cheaper.
  - One rule replaces `thumbnailWorkers`, `MotionQuality.startFor` and `PictureMemory`.
  - EcoQoS while minimised and idle, never while playing; the level and its reason go in the playback report;
    smoothing turns off below 30% battery.

Player gestures stay in M6.

The report says what changed, what was tested and how, what wasn't, and what the owner should check by hand. It also
lists every decision made during the build on the owner's behalf, and every small point that waits for later. Keep real
addresses, host names, user paths and media names out of this file: the repository is public.

Links: design `docs/superpowers/specs/2026-12-04-m5-touch-keyboard-design.md` (b45468d), plan
`docs/superpowers/plans/2026-12-04-m5-touch-keyboard.md` (cc99509), handover `docs/PRODUCTION_PROGRESS.md`. Branch
`feature/windows-m5-handhelds`, on top of M4 (6c87a43). Nothing is pushed.

## Part 1: the touch keyboard

### 1. What changed

**When it opens** (owner's choice, "option 2"): a tap on a text box with a finger or pen opens Windows' touch keyboard.
A mouse click opens it only on a handheld, which means all three of these:

- a built-in touch screen;
- Windows says it is in tablet posture;
- a game controller, or a built-in screen under 10 inches.

A key (Tab, arrows) never opens it in Automatic. Settings › Touch and controller › **Show touch keyboard** offers
Automatic, Always and Never, with the line "Automatic: when you tap a box with a finger or pen, or click one on a
handheld." Settings search finds it.

**How it opens** (approach B, from the OneXPlayer 3 check of 2026-12-04):

1. Windows' documented way (`TryShow`) goes first. Its "yes" is not trusted: on the OneXPlayer it said yes and nothing
   opened. Only the keyboard's position on screen says whether it opened.
2. If it didn't, the backup (`ITipInvocation::Toggle`, what the taskbar's keyboard button uses) runs, but only while the
   position says the keyboard is closed.
3. If the keyboard program isn't running, SkyWing starts it, reads the position again, and toggles only if the keyboard
   is still closed.
4. The way that worked is remembered for the rest of the run.

SkyWing only ever closes a keyboard it opened itself.

**When it closes:**

- When no box has had the cursor for 150 ms, so Username → Password keeps it open.
- When the window or dialog holding the box closes, is minimised or loses the focus (Alt+Tab).
- When Enter searches or submits.
- When SkyWing closes: the exit waits up to 1 s for it.

**Keeping the box visible.** While a box has the cursor, SkyWing reads where the keyboard is every 200 ms (it can be
dragged), and only then.

- **A floating keyboard** (the OneXPlayer's): a box under it scrolls to just above it.
- **A docked keyboard:** the page gets room at its bottom, so the last results can scroll above it.
- **Rename and new-folder dialogs** move up above the keyboard, and get shorter if they must.
- **Add network drive and Change cover** (separate windows) move up. When there isn't room, they start at the top of the
  screen's work area and get shorter, even below their own minimum size. They go back when the keyboard closes, unless
  you moved them meanwhile.

**Enter, in every box.**

- **Search** (page searches, Settings search, actor search, cover search): closes the keyboard. On folder and actor pages
  with cards, the first card in view gets the focus. The Settings and actor searches keep what Enter did before.
- **Next:** Add drive's username → password → domain (when Advanced is open), and address → other addresses (when open).
- **Done:** presses the dialog's main button only when that button is usable. Add drive's last box signs in or goes on;
  Rename and New folder confirm.
- **The Artwork key and endpoint boxes** have no main button, so Enter only closes the keyboard.

**Passwords.** While a password box has the cursor, SkyWing tells Windows it holds a password (`SetInputScope`,
`IS_PASSWORD`), and puts that back when the cursor leaves. Show password changes it at once and keeps the cursor in the
box. SkyWing never logs typed text, only "opened by the documented/backup way in N ms" and "closed in N ms".

**New files** (all in `windows/src/main/kotlin/com/skywing/desktop/`):

- `platform/KeyboardRules.kt`: the setting, the rules and the handheld rule.
- `platform/KeyboardOpener.kt`: the guarded open and close.
- `platform/KeyboardWindows.kt`: the Windows calls through plain JNA, and the handheld facts.
- `platform/KeyboardPlacement.kt`: the placement maths and `DialogKeeper`.
- `platform/TouchKeyboard.kt`: the service. Every Windows call runs on its own thread.
- `KeyboardAware.kt`: the text box's side, page room, dialog lifting and dialog windows.
- `TouchSettingsPage.kt`.

**Changed:**

- `Main.kt`: creates the keyboard and closes it with the window.
- `SkyUi.kt`: `SkyField` gets `enter`; NameDialog.
- `SearchBox.kt`, `VideoViews.kt`, `FoldersScreen.kt`, `ActorPage.kt`, `ChangeCoverDialog.kt`, `VideoRename.kt`,
  `ArtworkSettingsPage.kt`, `network/AddDriveDialog.kt`: Enter, and lifting.
- `SettingsScreen.kt`, `SettingsSearch.kt`: the new page.
- `playback/ScreenState.kt`: the EDID screen size.
- `tools/verify.ps1` and `TESTING-POLICY.md`: a new "Touch keyboard" test area.

### 2. Tests and results

**Full verify PASS at 398ac7e** (2026-12-04, `verify.ps1 -Mode full -AllowDesktopFocus`, 25 min, with the owner's OK):

- **1239 tests:** 0 failed, 0 skipped, 140 classes. The build tool tests (16) are OK.
- **Isolation:** real preferences and library cache unchanged; no new temp folders; no lingering test processes; the
  installed SkyWing not running. All 86 SkyWing starts came from the image under test.
- **Memory** stayed level:
  - four player sessions: 930, 723, 698, 691 MB;
  - twelve rounds of open, play, seek and back: growth 16 MB from round 4 to 12.
- **The run includes `SmbLoopbackTest`'s owner-approved loopback actions**, as in M4.

**New tests**, all passing in that run:

| Class | Tests | What it covers |
|---|---|---|
| `KeyboardRulesTest` | 7 | the open rule, the handheld rule, the saved setting |
| `KeyboardOpenerTest` | 11 | documented first, its "yes" not trusted, the guarded backup, start-then-read-again, the remembered way, only SkyWing's own keyboard closed |
| `KeyboardPlacementTest` | 10 | docked or floating, 150% and 200% (a screen to the left too), page room, lift, dialog move and shrink, the way back (with a minimum size) |
| `TouchKeyboardTest` | 11 | 150 ms between boxes, the poll only while a box has the cursor, dialog windows, Alt+Tab, Never, the password scope (after leaving the window too), the exit |
| `KeyboardWindowsNativeTest` | 3 | on real Windows: the keyboard's classes answer, the position reads, the handheld facts read (shows nothing) |
| `SkyFieldKeyboardTest` | 13 | finger, mouse or key; a second press; leaving; Show password; Search, Next, Done; a covered box scrolls above the keyboard |
| `KeyboardAwareTest` | 5 | page room over 200 ms (at once without animation effects), none for a floating keyboard, dialogs lift and get shorter |
| `TouchSettingsPageTest` | 2 | Never is saved; the line explains Automatic |

Changed tests:

- `AddDriveFlowTest` +3: username → password, password signs in, Show password keeps the cursor.
- `ScreenStateTest` +1: the EDID size.
- `SettingsStructureTest` and `M3Checks`: the new page.

**Review.** One independent whole-branch review (read-only, on Opus) of 6c87a43..e9edf38 found:

- 0 critical;
- 6 important, all fixed test-first in 5d763e3..398ac7e;
- 10 minor: 1 fixed (a misplaced test comment), 9 deferred to section 8;
- 10 behaviours set aside by the reviewer, each ruled on in section 7.

**Device check before the design** (2026-12-04, OneXPlayer 3, a throwaway script outside the repository):

- `TryShow` said yes, but nothing opened.
- The backup opened the keyboard in 224 ms; `TryHide` closed it in 121 ms.
- The keyboard floats (726 × 600 px on a 1920 × 1200 screen at 150%).
- Windows' "occluded rectangle" is unusable (height 0).
- The tablet flag is on for both the laptop and the OneXPlayer, so the handheld rule also needs touch plus a controller
  or a small screen.

### 3. Not tested

- **The keyboard really opening or closing.** No automated test opens Windows' touch keyboard. The Windows test only
  checks that the keyboard's classes answer and its position can be read (it shows nothing). Everything else uses a
  played-back Windows. The OneXPlayer hand check (section 4) is the real test.
- **Whether `IS_PASSWORD` stops word suggestions** on the OneXPlayer's keyboard.
- **The handheld rule on the OneXPlayer itself:** its controller in each mode, its screen size from the EDID, and its
  tablet flag.
- **The Enter wiring** in NameDialog, Rename video, Change cover and the Artwork boxes. These dialogs have no UI tests of
  their own; the compiler and the shared text-box Enter tests check them.
- **A docked keyboard on a real device** (the OneXPlayer's floats), mixed-DPI screens, and the keyboard on another
  monitor.
- **Layout and alignment** at each window size with the keyboard open (owner rule "check layouts every build"): a hand
  check.

### 4. Hand checks (OneXPlayer 3 and the laptop)

**On the OneXPlayer 3, by finger:**

1. Every box: each page's search, Settings search, actor search, Add drive's address, username, password, domain and
   drive name, Rename video, New folder name, cover search, and the Artwork key and endpoint. The keyboard opens, and the
   floating keyboard never hides the box you type in.
2. Username → Password keeps the keyboard open. Closing the dialog hides it.
3. Enter does Search, Next or Done as in section 1. A greyed main button does nothing.
4. Add network drive:
   - the dialog moves up and its buttons stay above the keyboard;
   - it returns to its place and size when the keyboard closes;
   - if you moved it meanwhile, it stays where you put it.
5. Tap Show password while typing: the keyboard stays and typing goes on.
6. Password boxes: are word suggestions off?
7. Leave and come back (the overlay button or Alt+Tab), then tap the password box again: still no suggestions.
8. The first tap after a reboot (the keyboard program may not be running yet).
9. The controller's mouse-mode click on a box opens the keyboard (handheld rule).
10. Settings: Always opens it for any input; Never never opens it.
11. Drag the floating keyboard while typing: SkyWing's keyboard still closes when you leave the boxes.
12. Close SkyWing while its keyboard is open: the keyboard goes too.
13. The log: which way opened the keyboard ("documented" or "backup") and how long it took.

**On the laptop:** the mouse and the hardware keyboard never open it. Search, Next and Done work with the hardware
keyboard's Enter.

### 5. Commits

| Commit | What |
|---|---|
| b45468d | Part 1 design |
| cc99509 | Part 1 build plan |
| 093dfec | Rules and the setting |
| 8e79d6a | The opener with a guarded backup |
| beb41fc | Windows calls and handheld facts |
| 05b06de | Placement maths |
| c2013e3 | The touch keyboard service |
| b2f826c | Text boxes ask for the keyboard; Enter actions |
| a6839ab | Pages and dialogs stay above the keyboard |
| 77dfa4f | Enter in every box |
| 0e0d2a2 | Settings › Touch and controller |
| e9edf38 | Test mapping |
| 5d763e3 | Review fix: a press in a password box sets the password scope again |
| 26ab9de | Review fix: read the keyboard again after starting its program |
| 54370c6 | Review fix: the exit waits for SkyWing's keyboard to close |
| 1cdd684 | Review fix: dialog windows really get shorter and go back |
| 22442a6 | Review fix: Show password keeps the cursor in the box |
| 398ac7e | Review fix: the touch keyboard area also runs the search box's tests |
| 11d6b23 | Hand-check fix: open the keyboard once more when Windows hides it right after opening (section 9) |
| 05fd9e0 | Hand-check fix: reopen it the other way and keep that way (section 9, second check) |

### 6. Risks

- **The backup is undocumented.** A Windows update may break `ITipInvocation`; then nothing opens on PCs where `TryShow`
  doesn't work (the OneXPlayer today). The hand check would show it, and Part 2's on-screen keyboard could become the
  last fallback.
- **`TryShow` is called from the keyboard's own thread**, not the window's. If Windows needs the window's thread, every PC
  takes the backup; the position check keeps that safe.
- **The handheld rule may miss the OneXPlayer** when its controller hides the XInput device. The screen size covers
  that, and Always is the override.
- **Closing on Alt+Tab** can close the shared keyboard about 150–450 ms after you tap straight into another app's text
  box. That costs one more tap there.
- **SkyWing's exit can take up to 1 s longer**, only while its own keyboard is open.

### 7. Decisions made during the build

Each one with what it costs if it is wrong.

**From the build steps:**

1. The Windows layer has a check that the documented factory answers, used only by the Windows test. Cost: one extra
   internal function.
2. The plan's dialog-move test value was already above the keyboard; the test uses a dialog that has to move, as the
   plan meant. Cost: none.
3. The keyboard service takes its opener as a parameter, so tests don't sleep. Cost: one extra parameter.
4. The text box's keyboard part lives in `KeyboardAware.kt`, and `SkyField` only calls it. Cost: none.
5. The keyboard's place on the window is a normal (not static) composition local, so dragging the keyboard redraws
   only what reads it. Cost: none.
6. **Finger, mouse or key:**
   - A press in the box decides finger or mouse for a cursor that arrives within 1 s.
   - Otherwise it's a key while the focus ring shows, a finger while touch is in use, else the mouse.
   - A finger hold (a right press) doesn't ask again.

   Cost: a Tab into a box within 1 s of a press in it counts as that press.
7. A floating keyboard: a covered box scrolls by the band the keyboard covers down to the window's bottom, plus 8 dp.
   Cost: the box may scroll a little higher than needed.
8. The keyboard is created at the window's root, not inside the page shell. Cost: none.
9. **Add drive and Change cover** use one wrapper. It closes the keyboard when the dialog closes, is minimised or loses
   the focus. Cost: a file chooser opened from the dialog also closes the keyboard.
10. Dialog windows use the work area of their own screen. Cost: none on one screen.
11. A dialog lifted again (the keyboard was dragged) still goes back to its first place. Cost: none.
12. Dialogs inside the window move up with either kind of keyboard, with no side-by-side check (spec "with either
    kind"). Cost: a dialog moves up for a keyboard dragged beside it.
13. The two Add drive Enter tests live in `AddDriveFlowTest`, to reuse its played-back Windows. Cost: none.
14. Settings search gets its Enter behaviour through the shared search button; its own Enter stays. Cost: none.
15. The actor page's search reaches the card grid through a new parameter on its sort bar. Cost: none.
16. The new Settings page uses the keyboard icon, like Keyboard shortcuts, until Part 2 adds a controller icon.
    Cost: two neighbouring rows share an icon.
17. The whole-branch review ran before the desktop test run, so the desktop was needed only once. Cost: none.

**From the review fixes:**

18. Show password gives the cursor back to the password box after any toggle, by key too. Windows' own password reveal
    is part of the box. Cost: a keyboard user presses Tab once more to reach Remember password.

**Behaviours the reviewer set aside, ruled on:**

19. Closing on Alt+Tab (not only minimise) stays, as the plan's review focus asks. Cost: see risks.
20. A main-window box that gets the cursor back by key after a dialog closes keeps the keyboard. Cost: the keyboard
    stays until that box loses the cursor.
21. The position is read every 200 ms while a box has the cursor, even where nothing will open, so a keyboard the user
    opens is seen. Cost: one read per 200 ms while typing.
22. Done closes the keyboard even when Add drive's next step puts the cursor in its first box (spec 6.4). Cost: the
    keyboard closes and opens again.
23. Enter in a page search gives the first card the focus on the laptop too (spec 6.4). Cost: none found.
24. Whether the Windows calls work on the device, and whether passwords lose suggestions, are left to the hand check.
25. Mixed-DPI screens and Java 21+ screen coordinates are out of scope; Java 17 is the runtime. Cost: the keyboard's
    place may be off on a mixed-DPI setup.

### 8. Deferred minors

None blocks Part 1.

1. A dialog window's keyboard position is worked out before the window moves, and not again until the keyboard moves,
   so a box in Add drive or Change cover may scroll higher than needed.
2. Dialog windows don't track the input in use themselves. In Add drive, a Tab after a finger tap counts as a finger: on
   a touch PC that isn't a handheld it reopens the keyboard.
3. The page room for a docked keyboard redraws the page shell on each change and on each frame of its 200 ms
   animation. Reading it while laying out instead would fix it.
4. The Windows test's skip condition includes its own check, so a wrong ID would show as a skip, not a failure.
   `verify.ps1` still fails on a skip.
5. The spec's test "the room for a docked keyboard brings the box into view" is missing.
6. The handheld facts (controllers, screen size) are read in full on every mouse-caused focus, even without a touch
   screen.
7. A close after its dialog window has gone always takes the 300 ms wait and then the backup.
8. A keyboard on another monitor still moves a dialog window.
9. In one rare timing case the log says "backup" when the documented way opened the keyboard late.

### 9. Hand check on the OneXPlayer 3 (2026-12-06)

The owner installed the local test build 0.1.131 (from d88938b) and went through section 4. Everything passed except
two points:

- **The first tap of a run opened the keyboard for about half a second, then it closed; the next tap kept it open.**
  The same happened with Always after a fresh start. The keyboard log showed three opens, all "by the documented way"
  in 311–369 ms, and no "closed" line:
  - the backup toggle never ran, so it didn't close the keyboard;
  - SkyWing didn't close it either;
  - so Windows hid the first keyboard of the run by itself after it had shown.

  Why Windows does this is unknown. The handheld check was ruled out: it costs 124 ms the first time and 0 after on
  the laptop, but Always skips it and still failed. **Fix:** when the keyboard SkyWing opened is closed by someone
  else within 1 s, while the box still has the cursor, SkyWing opens it once more for that tap and logs "closed by
  Windows or the user … ms after opening" and "opened again by …". A close later than 1 s is taken for the user's and
  left alone, and so is SkyWing's own close (Enter, leaving the box). Regression test
  `TouchKeyboardTest.windowsClosingItJustAfterItOpenedOpensItOnceMore`: it failed with the reopen switched off and
  passes with it. Cost: the first tap of a run shows the keyboard, hides it and shows it again; if the user closes the
  keyboard within 1 s of it opening, it comes back once.
- **The log file didn't appear on the Desktop.** The checklist's command saved it to `%USERPROFILE%\Desktop`, which isn't
  the Desktop shown when OneDrive keeps it. The command now uses `[Environment]::GetFolderPath('Desktop')`.

**Second check, 0.1.132 (2026-12-07).** The keyboard stayed open, but the app "jumped" two or three times per tap. The
owner's phone video, read frame by frame, showed:
- the keyboard is the **docked** kind there, and Windows shrinks the maximised SkyWing window above it, with its own
  resize animation;
- each tap: the keyboard shows (window shrinks), Windows hides it (window grows back), SkyWing reopens it (window
  shrinks again);
- it happens on every tap that moves the cursor into a box (the Settings search and a Folders search in the video),
  not only the first of a run.

Compose switches Windows' text input on for the window when a box gets the cursor (`enableInputMethods`), at the same
moment SkyWing asks for the keyboard; Windows appears to drop a keyboard the documented way opened then. **Change:** the
reopen now uses the other way (the backup, which is what Windows' own keyboard button uses), and that way goes first
for the rest of the run. If Windows undid the backup too, the next reopen would go back to the documented way, so it
is never worse than 0.1.132. Tests: `KeyboardOpenerTest.theWayWindowsUndidGoesSecondNextTime`,
`TouchKeyboardTest.windowsClosingItJustAfterItOpenedOpensItOnceMoreTheOtherWay` and
`TouchKeyboardTest.theNextTapUsesTheWayThatStayed`; all three failed with the switch to the other way taken out.
Expected on the device: the first tap of a run still jumps (show, hide, show); later taps open the keyboard once, and the
window shrinks once, which is Windows' normal behaviour for a docked keyboard. Not yet confirmed on the device.
