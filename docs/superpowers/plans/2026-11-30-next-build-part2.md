# Next build Part 2 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (the owner chose native execution
> with one review at the end, as in Part 1). Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the five Part 2 designs the owner approved on the design canvas (2026-11-30): one menu style, the View
menu, toolbars that fit with search as a button, Continue watching selection, and the bigger review window.

**Architecture:** Every menu already goes through `SkyMenu` (`SkyUi.kt`), so the new look is one change there plus new
`MenuAction` fields. Page bars get one shared layout (`BarActions`) and one search box state (`SearchBox`) that
replaces the fixed search fields and the `FocusRequester` in `searchKey`/`SearchTargets`. Continue watching keeps its
selection inside `ContinueRow`; the pages keep the Undo notice, because the row can vanish when its last card goes.

**Tech Stack:** Kotlin/JVM 17, Compose Desktop 1.8.2 (material3), JUnit 4 compose UI tests.

**Spec:** the design canvas (private artifact) boards 1-5; decisions in work_state `next-build` (part2_mockups,
round2, round3). Branch `feature/windows-next-build-part2` from Part 1 (`d6c568e`), worktree `part2-work`.

## Global Constraints

- Only `windows/` (and `docs/` for notes). Never `app/`. x64 only. No new dependencies.
- Generic names only in tests and docs (Folder name, Actor name, Video 1). No user paths, media or performer names.
- Every item of every menu stays; only the look and the order change (canvas board 1).
- Rows 32 dp with a mouse, 44 dp with touch (`LocalAdaptive.current.input`). Icons grey (`theme.muted`); colour only
  for a chosen dot (`theme.accent`) and for Delete (`theme.colors.danger`).
- Animations: 200 ms, and at once when `LocalAnimationEffects.current` is false.
- Commit messages start "Next build:"; no attribution lines; no push until the owner says "push".
- Each task ends with `windows\tools\verify.ps1 -Mode focused`; the build ends with `-Mode full` and the layout check
  at 680, 1024, 1280, 1440 dp and maximised.

## Review Focus

1. A submenu near the right screen edge: it opens on the left of the menu, never off screen.
2. Keyboard only: → opens a submenu and focuses its first row, ← and Esc close only the submenu, Enter chooses.
3. Ctrl+F with the search closed, on every page: the box opens and the cursor is in it; Esc clears and closes.
4. Removing every Continue watching card: the row goes, and Undo still brings them back.
5. A narrow window (640 dp) with the search open: one line, nothing cut; buttons that don't fit are in the ⋮.

---

### Task 1: One menu style

**Files:** `SkyUi.kt` (MenuAction, SkyMenu), `SkyIcons.kt` (new icons), `CardMenus.kt` (video and actor menus),
`FoldersScreen.kt` (`sortActions` → one "Sort by ›"), `ChangeCoverDialog.kt` (says where the picture comes from).
Tests: `CardMenusTest.kt`, new `SkyMenuTest.kt`.

**Interfaces:**
- `MenuAction` gains `danger: Boolean = false`, `chosen: Boolean? = null` (a choice row: a dot when true),
  `heading: Boolean = false` (a group title, not clickable).
- New `SkyIcon`s: `Visibility`, `VisibilityOff`, `Replay`, `FolderAdd`, `SelectBox`, `Shuffle`, `ViewList`, `Movie`,
  `AspectRatio`.
- `internal fun sortMenu(sort: String, descending: Boolean, onSort: (String) -> Unit, onOrder: (Boolean) -> Unit): MenuAction`
  ("Sort by" with the current sort as its hint; children: heading Sort by, the four sorts, divider, heading Order,
  Ascending, Descending).

- [ ] Write failing tests: video menu order and groups as on board 1 (Add to › with Folder… and Virtual folder…,
  Change picture… without a hint, Delete… danger and last, eye icons, Select box); actor menu order (Shuffle icon,
  Hide uses VisibilityOff); `sortMenu` children and chosen dots; SkyMenu UI: a row is 32 dp (mouse) / 44 dp (touch),
  hovering a row with children shows them beside the menu, → opens and ← closes, choosing a child runs it and closes
  everything, a chosen row is `selected` in semantics.
- [ ] Run them: they fail.
- [ ] Implement (side submenu: a second `DropdownMenu` anchored on the row, `offset = DpOffset(rowWidth, -rowHeight)`,
  so the material position provider flips it to the left when there is no room).
- [ ] Tests pass; focused verify; commit.

### Task 2: View menu

**Files:** `PageViews.kt` (`ViewButton`), `FoldersScreen.kt` (pass `videos` only when the page has video cards).
Tests: `PageViewsTest.kt`.

**Interfaces:** `internal fun viewMenu(view: PageView, actors: Boolean, videos: Boolean, change: ..., setSize: ...): List<MenuAction>`
used by `ViewButton`: rows Folder pictures (Portrait/Landscape), Video pictures (Scene (16:9)/Poster (2:3)), Size
(Small / Medium "Ctrl+0" / Large), Show as (Grid/List); each row's hint is the current choice.

- [ ] Failing tests: folder page with videos has four rows; actors only has three (no Video pictures); videos only has
  no Folder pictures; hints show the current choice; choosing a child changes the view.
- [ ] Implement; the three Folders pages pass `videos = <page has video cards>`.
- [ ] Tests pass; focused verify; commit.

### Task 3: Toolbars that fit, search as a button

**Files:** `SkyUi.kt` (`BarActions`, `BarButton`), `ActorCards.kt` (`SearchTargets`, `searchKey`), new
`SearchBox.kt`, `VideoViews.kt` (`FolderHeader`, `FolderSearchField`), `FoldersScreen.kt`, `ActorPage.kt`,
`VideosScreen.kt`, `Main.kt` (leftover Ctrl+F). Tests: new `SearchBoxTest.kt`, `HeaderLineTest.kt`, page tests that
find search fields.

**Interfaces:**
- `internal class SearchBox { var open: Boolean; fun open(): Boolean }` and
  `@Composable fun SearchButton(box: SearchBox, text: String, onText: (String) -> Unit, placeholder: String)`:
  a 40 dp button that widens to the box in 200 ms (at once with animations off); it stays open while it has text;
  Esc clears and closes (focus back on the button); an empty box closes when it loses the focus.
- `SearchTargets` holds `SearchBox`es; `focusNewest()` opens the newest. `Modifier.searchKey(box: SearchBox)`.
- `@Composable fun BarActions(optional: List<BarButton>, search: (@Composable () -> Unit)?, view: (@Composable () -> Unit)?, more: List<MenuAction>, primary: MenuAction?, modifier: Modifier)`:
  one line; Search, View, ⋮ and the primary always show; optional buttons show while there is room, and the rest go,
  from the first one on, to the top of the ⋮, before `more`.
- Pages: folder pages (Rename, New folder inside, Select optional; Add or remove… and Group in the ⋮; Sort by › and
  Show as list after them), Folders lists (Add, Select, Search, View, ⋮), Videos (Select optional, Sort by › in the
  ⋮), actor pages (search, View, Add optional).

- [ ] Failing tests: Ctrl+F opens a closed box and focuses it; typing keeps it open; Esc clears and closes; an empty
  box closes on focus loss; `BarActions` at 400 dp puts the optional buttons in the ⋮, at 1200 dp shows them.
- [ ] Implement; move each page; update tests that typed into the old fields.
- [ ] Tests pass; focused verify; commit.

### Task 4: Continue watching: select several

**Files:** `ContinueRow.kt`, `HomeScreen.kt`, `VideosScreen.kt`, `Main.kt`, `PlaybackRecords.kt` +
`WindowsLibraryData.kt` (`showInContinue`). Tests: `ContinueRowTest.kt`, `PlaybackRecordsTest.kt`.

**Interfaces:** `ContinueRow(..., onRemove: (List<WindowsMediaEntry>) -> Unit)`; the card menu's Select starts the
row's own selection. `PlaybackRecords.showInContinue(files: Collection<File>)` clears the hidden flag (Undo).

- [ ] Failing tests: Ctrl+click and Shift+click select without opening; the heading becomes "N selected · in Continue
  watching" with Select all (N) and Remove from Continue watching; Remove passes the chosen videos; Esc and ✕ stop;
  menu Select starts the selection; `showInContinue` brings a hidden record back.
- [ ] Implement; Home and Videos show "N videos removed from Continue watching. They keep where they stopped." with
  Undo, at page level.
- [ ] Tests pass; focused verify; commit.

### Task 5: Review suggestions window, bigger

**Files:** `ArtworkSettingsPage.kt` (`ReviewSuggestionsDialog`), new `ReviewWindow.kt` if it grows.

Same design as board 4, bigger: a dialog up to 1488 × 880 dp (92 % × 85 % of the window), title with "N of M"
and a progress bar, where line, frames from up to four of the folder's videos, numbered people (photo, name, the
note that tells people apart, source) with Use this, keys 1-9 / S / Esc, None of these (today's Skip: no more
suggestions), Skip (later, this session), Search again… (another name), Close. Open folder, Show in File Explorer
and ▶ on a frame need the folder's videos and a way back to the review; the pieces the current data can't give are
reported to the owner before they are built.

- [ ] Failing tests for the pure parts (queue position and progress, key 1-9/S mapping, Skip keeps the folder for
  later, None of these forgets it).
- [ ] Implement; tests pass; focused verify; commit.

### Finish

- [ ] `verify.ps1 -Mode full`; layout check at every size, dark and light; one independent review agent; fix what
  it finds; report in plain words with what the owner checks on the OneXPlayer.

### Follow-up (owner, 2026-11-30, after the OneXPlayer test): hold to select

Owner: "on videos and folder when right click and hold into it will act like select button. remove select button
from top and right click menu. instead off add+ use + button only". Agreed: Part 2; the menu stays reachable by a
mouse or the controller's trigger (a real right click).

- Hold (finger, or a mouse button held) on a selectable card (grid video, folder or actor card, Continue card) picks
  it and starts selecting. While selecting, hold and right click pick or unpick, as today.
- A right click opens the card's menu. Windows turns a finger hold into a right click; a right click while the
  input is touch (the live input mode, read at the click) counts as a hold.
- Ctrl+Space on a focused card picks or unpicks it (as in File Explorer), since Select leaves the menu.
- Select leaves every card menu (video, actor, folder) and every bar (Videos, folder pages); the actor page's
  "Select" path (tickOnGrid / tickAfterMove) goes with it. Ctrl/Shift-click, the drag box and Select all stay.
- The folder pages' "Add" button is a + icon button named Add (tooltip); in the ⋮ it stays "Add ›".

- Review (2026-11-30): one finger hold may reach a card twice (long press, then the right click Windows makes when
  the finger lifts), so a right click within 1.5 s of the same card's hold is dropped (`HoldEcho`). Unpicking the
  last card ends selecting on Videos and Continue watching too (`SelectionState.toggle`), as on the folder pages.
  The `SelectBox` icon added in Task 1 is removed again.
- [ ] Failing tests: the pure rule (hold / right click / touch / selecting / no menu), a hold on a Continue card
  and on a grid card selects, a mouse right click opens a menu with no Select, Ctrl+Space selects, no Select on the
  bars, Add is an icon button.
- [ ] Implement; update the tests that used Select; focused verify; layout pictures; full verify; one review.
