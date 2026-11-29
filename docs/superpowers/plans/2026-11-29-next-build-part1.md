# Next build, Part 1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix the M3 review's open findings and the owner's 27 November hand-test items that need no design choice
(keys, Home's Add folder, the Files page name, cut titles, the long-dash names, the black line, the actor page layout,
virtual folders, the OneXPlayer docs), then check every changed page at every window size.

**Architecture:** Small changes inside the existing Compose Desktop pages. Shared logic gets a pure function with a unit
test (`shellBack`, `actorListWidth`, `studioCardWidth`, the name rule); UI behaviour gets Compose tests in the style of
`GridFocusTest`; the app shell's key wiring gets one UI automation step. Nothing is added to Gradle.

**Tech Stack:** Kotlin/JVM 17, JetBrains Compose Desktop 1.8.2, JUnit as the repo uses it, the Access Bridge UI
automation in `windows/src/test/kotlin/com/skywing/desktop/automation/`.

**Spec:** the owner's items in work_state `next-build` (listed under "Items" below, with the owner's decisions) and
`windows/docs/modernise/evaluation-m3-new-look.md` (Major "Keyboard users…", Minor "Home's Add folder…", "One place
has three names", "A long card title…", Cosmetic "A thin black line…"). Android name rule:
`E:\Projects\Skywing Player\android-reference\SkyWing-Android-reference.md` lines 412-438.

## Items (the spec, from the owner)

1. Keys: Ctrl+F focuses the page's search, Esc and Alt+Left go back wherever the back button does, a grid is one Tab stop.
2. Home's "Add folder" opens the folder picker itself, not the Files page.
3. One name for the Files page: the title uses the navigation's full name ("Files and drives"); the short label stays.
4. A cut video title shows in full in a tooltip, as icon buttons do.
5. Remove the thin black line at the bottom of every page (the parked 1 dp video surface): keep it alive but out of sight.
6. Actor list wider in both Header and Studio layouts (about 320 dp in wide windows).
7. Actor list title = name of the folder the actors come from (the Virtual or Custom folder), not "Actors"; blank when
   there is no such folder.
8. Studio layout maximised: header, Continue watching and Up next line up with the grid's left edge and use the width.
9. Studio layout: the side menu folds to its 72 dp icon rail like the Header layout, with the Keep menu open pin.
10. Virtual folders: (a) "Add drive folders" on the Virtual folders page, like Custom folders has; each becomes a virtual
    folder reading that drive folder; (b) a "Reads from" row of the chosen folders with a remove ✕ on each; (c) one Add
    menu: folders to sort by name, a folder as it is (PC or network), new folder inside.
11. Name rule: long dashes and wide commas count like "-" and "," (Android's character sets).
12. Docs: handheld tests are now on the OneXPlayer 3 (the Claw was sold on 27 November).
13. Every build: check layouts and alignment at every window size (680, 1024, 1280, 1440 dp and maximised) and on the
    OneXPlayer (owner's hand check).

## Global Constraints

- Change only `windows/` and `docs/`. No Android code, no Android Gradle files, no workflows.
- No new libraries or Gradle dependencies; no installs.
- Keep the video surface's AWT Canvas and its HWND for the window's life (`EmbeddedMpv.attach` checks it never changes).
- Keep the MSI upgrade identity, per-file settings, native payload hashes and legal notices.
- Tests never touch the owner's preferences, library or shares (`IsolatedPreferencesFactory`, temporary `skywing-*` folders).
- The repo is public: test data uses invented names (Jane Roe, Mary Major), no user paths or host names.
- Commit messages start "Next build:", plain English, no attribution lines. Never stage `work/` or `.superpowers/`.
- No push and no PR until the owner says "push".
- Unit loop: `.\gradlew.bat -p windows test --tests "<class>" --no-daemon` (off-screen). Focused gate per task:
  `powershell -NoProfile -ExecutionPolicy Bypass -File windows\tools\verify.ps1 -Mode focused -Base 446bed2 -AllowDesktopFocus`.
  Full gate once at the end: `... -Mode full -AllowDesktopFocus`.

## Review Focus

1. Esc while a menu, a dialog or the folder chooser is open closes only that; it never also goes back a page.
2. Alt+Left while typing in the Videos search goes back and keeps the text; Esc in that search with text clears it first.
3. The parked video surface: after visiting other pages, opening a video still shows it full size, full screen goes in
   and out, and the Canvas is the same one (`FullscreenWindowTest` already pins the HWND; Task 6 adds the parked case).
4. The name rule change regroups only files whose names use the new dash or comma characters; renames and artwork keyed
   by ASCII-dash names keep their identity.
5. Removing the last folder from a virtual folder's "Reads from" leaves the "Nothing here yet" empty state, not an error.
6. Cancelling the folder chooser from Home leaves everything as it was, on Home.

---

### Task 1: Long dashes and wide commas in the name rule

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/WindowsLibraryData.kt:217-251` (`WindowsVirtualNames`)
- Test: `windows/src/test/kotlin/com/skywing/desktop/FolderOrganizerTest.kt`

**Interfaces:**
- Produces: `WindowsVirtualNames.DASHES: Set<Char>` = `-` U+2010 U+2011 U+2012 U+2013 U+2014 U+2015 U+2212 U+FE58 U+FE63
  U+FF0D; `WindowsVirtualNames.COMMAS: Set<Char>` = `,` U+FF0C U+3001 (both `internal`).

- [ ] **Step 1: Write the failing test** `otherDashesAndCommasCountLikeTheirPlainOnes` (Android's examples):

```kotlin
assertEquals(listOf("Jane Roe", "Mary Major"), WindowsVirtualNames.of("Jane Roe, Mary Major\u2013 Night Out - Studio- 23.07.22.mp4"))
assertEquals(listOf("Mary Major"), WindowsVirtualNames.of("Mary Major \u2014 Scene.mp4"))
assertEquals(listOf("Mary Major"), WindowsVirtualNames.of("Mary Major\u2212Scene.mp4"))
assertEquals(listOf("Jane Roe", "Mary Major"), WindowsVirtualNames.of("Jane Roe\uFF0CMary Major - Scene.mp4"))
assertEquals(listOf("Jane Roe", "Mary Major"), WindowsVirtualNames.of("Jane Roe\u3001Mary Major.mp4"))
// The switches still apply to every dash and comma.
assertEquals(listOf("Mary Major Scene"), WindowsVirtualNames.of("Mary Major \u2014 Scene.mp4", GroupingSwitches(stopAtHyphen = false, firstTwoWords = false)))
```
  (Check `GroupingSwitches`' parameter names in `FolderOrganizer.kt:29-33` and use them exactly.)

- [ ] **Step 2: Run** `.\gradlew.bat -p windows test --tests "com.skywing.desktop.FolderOrganizerTest" --no-daemon` — Expected: the new test FAILS (the en dash stays in the name).
- [ ] **Step 3: Implement**: the first index of any `DASHES` char replaces `indexOf('-')`; a split on any `COMMAS` char replaces `split(',')`; `clean()` also trims every `DASHES` and `COMMAS` char from both ends.
- [ ] **Step 4: Run** the same command — Expected: PASS, including `namesFollowTheThreeSwitches`.
- [ ] **Step 5: Commit** `Next build: Names from file names cut at long dashes and split at wide commas`.

### Task 2: Files page name, and Add folder opens the chooser

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/FilesScreen.kt:43-135`, `HomeScreen.kt:52-54,144`, `Main.kt` (Home, Videos and Files wiring near 742-758)
- Modify: `windows/src/test/kotlin/com/skywing/desktop/automation/M3Checks.kt:55` only if the title change breaks its match (it accepts "Files and drives" already)
- Test: create `windows/src/test/kotlin/com/skywing/desktop/FilesScreenTest.kt`

**Interfaces:**
- Produces: `internal fun chooseVideoFolder(): File?` (FilesScreen.kt; the current `JFileChooser`, title "Add a SkyWing video folder", directories only; null on cancel).
- Produces: `FilesScreen(..., pendingFolder: String? = null, onPendingTaken: () -> Unit = {})`: when `pendingFolder` is set, the This PC section adds it and scans, as the Add folder button does, then calls `onPendingTaken`.
- `HomeScreen`'s and `VideosScreen`'s `onAddFolder` keep their `() -> Unit` type; Main gives them `{ chooseVideoFolder()?.let { pending = it.absolutePath; go("Files") } }`.

- [ ] **Step 1: Write the failing tests** in `FilesScreenTest` (render `FilesScreen` with a `LibraryModel` on a temporary index, as `SettingsLibraryPageTest` does):
  - `theTitleIsTheNavigationsFullName`: `onNodeWithText("Files and drives")` exists; no node with text exactly "Files".
  - `aPendingFolderIsAddedAndScanned`: a temp folder holding one `.mp4` (zero bytes is enough if `LocalVideoScanner` accepts it; else copy `TestMedia`'s smallest clip); render with `pendingFolder = dir`; `waitUntil` the status line contains "1 videos found"; `LocalFolderStore().load()` contains the folder; `onPendingTaken` called once.
- [ ] **Step 2: Run** `--tests "com.skywing.desktop.FilesScreenTest"` — Expected: both FAIL.
- [ ] **Step 3: Implement**: title `PageTitle("Files and drives", …)`; the button's body becomes `addFolder(path: String)` inside `LocalSources`, used by the button (with `chooseVideoFolder()`) and by a `LaunchedEffect(pendingFolder)`; `FilesScreen` starts on This PC when `pendingFolder` is set. Main keeps `var pendingFolder by remember { mutableStateOf<String?>(null) }`.
- [ ] **Step 4: Run** the test class and `VideosSourceFilterTest`, `NavigationTest` — Expected: PASS (VideosSourceFilterTest still checks its callback runs).
- [ ] **Step 5: Commit** `Next build: Add folder opens the folder chooser; the Files page is titled Files and drives`.

### Task 3: A cut card title shows in full on hover

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/SkyUi.kt` (`VideoCard` title at ~703, `FolderCard` title at ~621)
- Test: `windows/src/test/kotlin/com/skywing/desktop/AccessibilitySemanticsTest.kt` (or a new `CardTitleTooltipTest.kt`)

**Interfaces:**
- Produces: `@Composable internal fun CardTitle(text: String, color: Color, style: TextStyle, modifier: Modifier = Modifier)`: one line with an ellipsis; only when the layout reports `hasVisualOverflow` is the Text wrapped in `TooltipArea(tooltip = { SkyTooltip(text) }, delayMillis = 600)`. The card's own semantics and focus stay as they are (the tooltip wraps the title Text, not the card).

- [ ] **Step 1: Write the failing tests**: `aCutTitleShowsInFullOnHover` (a `VideoCard` 120 dp wide with a 60-character title; `performMouseInput { moveTo(center) }`; `mainClock.advanceTimeBy(700)`; two nodes now hold the full title text — the card's and the tooltip's) and `aTitleThatFitsHasNoTooltip` (short title, same steps, one node).
- [ ] **Step 2: Run** — Expected: the first FAILS.
- [ ] **Step 3: Implement** `CardTitle` and use it for both cards' titles (keep `maxLines = 1`, `TextOverflow.Ellipsis`, the serif font for actor cards).
- [ ] **Step 4: Run** the new tests and `AccessibilitySemanticsTest`, `GridFocusTest` — Expected: PASS (card names unchanged).
- [ ] **Step 5: Commit** `Next build: A cut card title shows in full in a tooltip`.

### Task 4: Esc and Alt+Left go back wherever the back button does

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/Navigation.kt` (add `shellBack`), `Main.kt:392-414` (`mouseBack` uses it), `Main.kt:622-676` (Alt+Left on Now Playing), the page content `Box` in `Main.kt` (~733)
- Modify: `windows/src/main/kotlin/com/skywing/desktop/VideosScreen.kt:97` (search gets `escClears`)
- Test: `windows/src/test/kotlin/com/skywing/desktop/NavigationTest.kt`; `automation/SkyWingAutomationTest.kt`

**Interfaces:**
- Produces: `internal fun shellBack(selected: String, previous: String, folders: () -> Boolean, files: (() -> Boolean)?, settings: (() -> Boolean)?, videosSelection: SelectionState, goPrevious: () -> Unit): Boolean` — the mouse back button's order today, plus: on Videos an active selection ends first (as Folders already does through `navigateBack`). True when something moved.
- Rule (decided here): on Now Playing, Alt+Left goes back like the side button; **Esc does not** — Esc only leaves full screen there, so pressing Esc twice to leave full screen never pauses the video by leaving the player.

- [ ] **Step 1: Write the failing tests** in `NavigationTest`:
  - `backEndsAVideosSelectionFirst`: selected "Videos", selection active → returns true, selection inactive, `goPrevious` not called.
  - `backOnAPageWithNothingOfItsOwnGoesToThePreviousPage`: selected "Home", previous "Videos" → `goPrevious` called once, true.
  - `backOnFoldersTriesTheFolderFirst`, `backOnSettingsAsksSettingsFirst`: the lambdas are asked first; when they return true `goPrevious` is not called.
  - `backWithNoPreviousPageDoesNothing`: selected == previous → false.
- [ ] **Step 2: Run** `--tests "com.skywing.desktop.NavigationTest"` — Expected: FAIL (`shellBack` missing).
- [ ] **Step 3: Implement** `shellBack`; `mouseBack` calls it; the page content `Box` gets `.backKeys(goBack = { shellBack(...) }, onKeyboardBack = { focusVisible.value = true })` (Folders' own `backKeys` runs first and consumes when it moves); the AWT dispatcher handles `VK_LEFT` with only Alt on Now Playing by calling the same function (before the branch that skips keys with Alt). The Videos search uses `escClears`.
- [ ] **Step 4: Run** NavigationTest, GridFocusTest, SettingsNavigationTest — Expected: PASS.
- [ ] **Step 5: Add the automation step** to `SkyWingAutomationTest`: open Videos from Home, post Alt+Left to the window, the Home page title is found again; open Videos, post Esc, Home again. Run it through verify focused (`-Paths` with the test file) — Expected: PASS.
- [ ] **Step 6: Commit** `Next build: Esc and Alt+Left go back on every page, as the mouse back button does`.

### Task 5: Ctrl+F on every page with a search, and every grid one Tab stop

**Files:**
- Modify: `VideosScreen.kt` (root `.searchKey`, field `.focusRequester`), `FoldersScreen.kt` (the Folders root list header ~475, `MatchPage` ~743, `PhysicalFolderPage` ~1347: each page's own root gets `.searchKey(its FocusRequester)` — never `FoldersScreen`'s root, whose preview would run before the open page's), `VideoViews.kt:607-703` (`VideoGridView` one Tab stop), `HomeScreen.kt:80-112` (the Home grid in `OneTabStop`)
- Test: `windows/src/test/kotlin/com/skywing/desktop/GridFocusTest.kt`

**Interfaces:**
- Consumes: `Modifier.searchKey(FocusRequester)` (ActorCards.kt:184), `TabExits`/`TabExit`/`Modifier.oneTabStop` (VideoViews.kt:232-263), `OneTabStop` (VideoViews.kt:270).

- [ ] **Step 1: Write the failing tests**: `theVideosGridIsOneTabStop` (render `VideoGridView` with 6 entries between two buttons; Tab from the first button lands on a card, the next Tab lands on the second button; Right moves card to card), `ctrlFOnVideosFocusesItsSearch` (render `VideosScreen`; focus a card; Ctrl+F; the "Search videos" field is focused), `ctrlFOnTheFoldersListFocusesItsSearch` (the `showVirtualFolder()` harness's list level, before opening the folder).
- [ ] **Step 2: Run** `--tests "com.skywing.desktop.GridFocusTest"` — Expected: the new tests FAIL.
- [ ] **Step 3: Implement** as listed under Files. Home: the whole `LazyVerticalGrid` (Continue watching row, Recently added, See all) is one `OneTabStop`.
- [ ] **Step 4: Run** GridFocusTest, CtrlWheelPageTest, AccessibilitySemanticsTest — Expected: PASS.
- [ ] **Step 5: Commit** `Next build: Ctrl+F reaches every page's search; Videos and Home grids are one Tab stop`.

### Task 6: The parked video surface out of sight

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/Main.kt:774-787`
- Test: `windows/src/test/kotlin/com/skywing/desktop/FullscreenWindowTest.kt`

**Interfaces:**
- Produces: `internal val PARKED_VIDEO_OFFSET = (-4096).dp` (Main.kt): while no video is shown the panel keeps its 1 × 1 dp size and is placed this far left of its column, so the window clips it. Size, Canvas and HWND do not change.

- [ ] **Step 1: Write the failing test** `theParkedVideoCanvasIsOutsideTheWindowOnOtherPages`: `SkyWingWindowContent(window, player, false, initialSection = "Home")`, await `canvases(window).size == 1`; assert the Canvas `isDisplayable`, and its bounds converted to the frame (`SwingUtilities.convertRectangle`) do not intersect the frame's content pane rectangle.
- [ ] **Step 2: Run** `--tests "com.skywing.desktop.FullscreenWindowTest"` through verify focused (it needs the desktop) — Expected: the new test FAILS (the Canvas is a 1 dp strip inside the page).
- [ ] **Step 3: Implement**: parked modifier `Modifier.width(1.dp).height(1.dp).offset(x = PARKED_VIDEO_OFFSET)`; the playing modifier is unchanged. Update the comment above it.
- [ ] **Step 4: Run** the whole `FullscreenWindowTest` and `PlaybackAutomationTest` through verify focused — Expected: PASS (same Canvas, full size when playing, full screen in and out).
- [ ] **Step 5: Commit** `Next build: The idle video surface is kept out of sight, so no black line runs under the pages`.

### Task 7: Actor pages: wider list, its folder's name, Studio alignment and the folding rail

**Files:**
- Modify: `ActorPage.kt:299-332` (`LIST_WIDTH` → `actorListWidth`; new parameter `folderName`), `ActorPage.kt:597` (title), `FoldersScreen.kt:833,1129` (pass `folder.name` / `set.name`), `ActorStudio.kt:40,104-117,140` (cards row and card width), `Navigation.kt:161-171` (`railShape`)
- Test: `ActorPageTest.kt`, `GridFocusTest.kt` (title)

**Interfaces:**
- Produces: `internal fun actorListWidth(pageWidth: Dp): Dp` = 320 dp from 1200 dp, else 260 dp (the list shows from 900 dp, as now).
- Produces: `internal fun studioCardWidth(rowWidth: Dp): Dp` = `((rowWidth - 16.dp) / 2)` clamped to 260..400 dp.
- Produces: `ActorPage(..., folderName: String = "")`: the list's title; an empty name leaves the title line empty (same height, so the list keeps its place).
- `railShape`: an actor page folds the wide rail and shows the pin in **either** layout.

- [ ] **Step 1: Write the failing tests**: `theListIs320WideFrom1200` (`actorListWidth(1199.dp) == 260.dp`, `actorListWidth(1200.dp) == 320.dp`); `studioCardsShareTheRow` (`studioCardWidth(500.dp) == 260.dp`, `studioCardWidth(700.dp) == 342.dp`, `studioCardWidth(1200.dp) == 400.dp`); rename `theRailFoldsOnlyOnAnActorPageOfTheHeaderLayout` to `theRailFoldsOnAnActorPageInEitherLayout` asserting STUDIO folds too; `theActorListIsTitledByItsFolder` (the `showVirtualFolder()` harness opens an actor; a node with the virtual folder's name is in the list; no node "Actors").
- [ ] **Step 2: Run** `--tests "com.skywing.desktop.ActorPageTest"` and `GridFocusTest` — Expected: the new tests FAIL.
- [ ] **Step 3: Implement**: the cards row loses `padding(start = 54.dp)` and sits in a `BoxWithConstraints` so each `StudioCard` gets `Modifier.width(studioCardWidth(maxWidth))` (CARD_WIDTH goes); `railShape` drops the HEADER condition and its doc says "either layout".
- [ ] **Step 4: Run** ActorPageTest, GridFocusTest, ActorCardsTest, SettingsLibraryPageTest — Expected: PASS.
- [ ] **Step 5: Commit** `Next build: Actor lists are wider and named after their folder; Studio lines up and folds the menu`.

### Task 8: Virtual folders: Add drive folders, Reads from, one Add menu

**Files:**
- Modify: `FolderOrganizer.kt` (two functions), `FoldersScreen.kt:385-392` (`chooseDirectSet`: every root, new text), `:1036-1037` (Virtual list toolbar), `:1222-1235` (set page toolbar)
- Create: `windows/src/main/kotlin/com/skywing/desktop/VirtualSources.kt` (the Reads from row)
- Test: `FolderOrganizerTest.kt`, `GridFocusTest.kt` (or a new `VirtualSourcesTest.kt` using the same harness)

**Interfaces:**
- Produces: `Organizer.addDriveFoldersAsSets(paths: Collection<String>)`: one top-level `VirtualSet` per path, named after the folder (with " (2)" etc. when a top-level virtual folder has that name), `folders = listOf(path)`; a path some top-level set already reads alone is skipped.
- Produces: `Organizer.removeSetFolder(id: String, path: String)`: takes `path` out of the set's `folders` (case-insensitive), leaving `files`, `directFolders` and `directFiles`.
- Produces: `@Composable internal fun ReadsFromRow(folders: List<String>, onRemove: (String) -> Unit, onChange: () -> Unit, modifier: Modifier = Modifier)`: "Reads from" then one chip per folder (its leaf name; tooltip and screen-reader name = the full path; a ✕ icon button named "Stop reading <leaf>") and a subtle "Change…" button that opens `chooseSet`. Shown on a virtual folder's page under the header when `set.folders` is not empty and the page is not selecting.
- Set page toolbar becomes: Rename (icon), **Add ▾** (`MenuTextButton("Add", SkyIcon.Add, …)`: "Folders to sort by name…" → `chooseSet`; "A folder as it is…" with hint "PC or network" → `chooseDirectSet`; "New folder inside…" → the existing naming dialog), Show hidden actors (when any), Select, search, View, ⋮, Play all.
- Virtual folders list toolbar: **Add ▾** with "New virtual folder" and "Add drive folders" (picker `withFiles = false`, `subfolderChoice = false`, text: "Tick the folders to make virtual folders from. Each one becomes a virtual folder that sorts its videos into subfolders by the names in the file names."), then Select, View, ⋮.
- `chooseDirectSet`: `roots = roots` (PC folders and network drives); explanation "Choose folders on this PC or a network drive, or single videos, to show as they are on this folder's main page. The subfolders made from names stay as they are."

- [ ] **Step 1: Write the failing tests** in `FolderOrganizerTest`: `driveFoldersBecomeVirtualFolders` (two paths → two sets named by leaf, each reading its path; a second call with one same path adds nothing; a name clash gives "Name (2)"), `aFolderCanBeTakenOutOfAVirtualFolder` (folders A, B and a file → after `removeSetFolder(id, "a")` (other case) only B and the file stay; direct members untouched; removing the last folder leaves `isEmpty` true when nothing else is chosen). In the UI harness: `theVirtualFolderPageListsTheFoldersItReads` (chip with the leaf name present) and `theCrossTakesAFolderOut` (click "Stop reading <leaf>" → organizer's set no longer reads it), `theAddMenuHoldsTheThreeWaysToAdd`.
- [ ] **Step 2: Run** `--tests "com.skywing.desktop.FolderOrganizerTest"` and the UI test class — Expected: FAIL.
- [ ] **Step 3: Implement** as in Interfaces. Remove the buttons "Add or remove files/folders", "Add SMB directly" and the New folder inside icon from the set page only (Custom folder pages keep theirs).
- [ ] **Step 4: Run** FolderOrganizerTest, GridFocusTest, HubBackNavigationTest, the UI test class — Expected: PASS.
- [ ] **Step 5: Commit** `Next build: Virtual folders take drive folders, show what they read, and gather the ways to add in one menu`.

### Task 9: Handheld tests on the OneXPlayer 3 in the docs

**Files:**
- Modify: `windows/docs/modernise/SkyWing-PC-modernise-plan.md:30,384,1067`, `prompts/02-…:38`, `03:36`, `04:36`, `05:27,34`, `06:39`, `07:34`, `08:34`, `09:34`, `10:37`, `M3-DESIGN-PREP.md:25,449`, `M3-RUNNER.md:79`; add one dated line under `M2-RESULTS.md:232` (history stays as written).

- [ ] **Step 1**: Replace each Claw-only sentence with: handheld runs are on the OneXPlayer 3 (Intel Arc B390); the MSI Claw 8 left the test machines on 27 November 2026; results recorded on the Claw stay as history. Keep each file's own wording style; no other edits.
- [ ] **Step 2**: `rg -n "Claw" windows/docs/modernise` — Expected: only history lines and the new sentence.
- [ ] **Step 3: Commit** `Next build: Handheld tests run on the OneXPlayer 3`.

### Task 10: Layout check at every size, and the full gate

**Files:**
- Modify (only if needed for pictures): `windows/src/test/kotlin/com/skywing/desktop/automation/M3Runner.kt` `pagesOf` — add a seeded virtual folder's page and one actor page (Header and Studio) to the pictured pages, reusing `ActorAutomationTest`'s seeding.

- [ ] **Step 1**: Copy `m1-media` and `m3-images` from `E:\Projects\Skywing Player\m3-work\windows\build` into this worktree's `windows\build` (runner inputs; git-ignored).
- [ ] **Step 2**: Run the runner's `pages` check on this branch (as `M3-RUNNER.md` says) and look at every changed page at 1440 × 900, 1280 × 800, 1024 × 720, 680 × 720 dp and maximised: edges line up, nothing wraps or is cut, the actor list is 320 dp when maximised, Studio's cards start at the grid's edge, the Virtual folder toolbar fits, no black line at the bottom. List what was looked at in the report.
- [ ] **Step 3**: `verify.ps1 -Mode full -AllowDesktopFocus` — Expected: PASS (0 failed, 0 skipped).
- [ ] **Step 4**: One independent whole-branch review (most capable model), fix Critical/Important findings test-first, rerun the affected tests, then report to the owner in simple words with the manual checks left: the OneXPlayer 3 sizes, playback, full screen, Alt-Tab, closing.
