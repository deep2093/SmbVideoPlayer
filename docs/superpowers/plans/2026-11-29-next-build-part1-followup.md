# Next build, Part 1 follow-up: owner's hand checks (2026-11-29)

> Executed inline (superpowers:executing-plans), one independent review at the end. Same branch as Part 1:
> `feature/windows-next-build-part1`. Windows only; no Android files.

**Goal:** the owner's points after trying the Part 1 build: bigger actor list photos, a smaller gap before the actor
list, Continue watching in one row with arrows and a menu (with Remove), Delete for videos and drive folders, and
folder tabs that can be dragged to swap.

**Spec (owner's answers, 2026-11-29):**
- Actor list photos: 72 dp wide in the 320 dp list, 60 dp in the 260 dp list (3:4).
- Delete: on video cards (and selected videos) and on real drive folders (Files and drives). Custom and virtual
  folders keep their own Remove/Delete, which only changes SkyWing's lists.
- On this PC Delete moves to the Recycle Bin. On a network drive (no Recycle Bin) it is allowed after a warning that
  it can't be undone.
- Remove from Continue watching keeps the place: the video leaves the row, Resume still works, and playing it again
  puts it back (as on Android).
- Folder tabs: drag one onto the other to swap them.

## Global constraints

- Only `windows/` and `docs/`. Keep per-file settings, the MSI identity, payload hashes and legal notices.
- Tests never delete or write on the owner's drives: only temporary folders. The Recycle Bin is never used by a test
  (it is passed in).
- With Windows' Animation effects off, nothing animates (arrow scrolling jumps).
- Public repo: invented names only in tests and docs.

## Review focus

1. A delete that fails (file in use, share gone, Recycle Bin refuses) changes nothing in the library and says why.
2. A PC path on a mapped network drive counts as network (no Recycle Bin claim): `NetworkPaths.isNetwork`.
3. A history file written by this build still reads in an older build (the new `hidden` field is extra, never required).
4. Continue watching arrows at the row's ends: the arrow there is disabled; keyboard arrows still move card to card.
5. Dragging a tab never loses a hidden tab or a tab name; a click without moving still selects the tab.

---

### Task 1: Bigger actor photos, smaller gap
- `actorListPhotoWidth`: 72 dp for the 320 dp list, 60 dp for the 260 dp list (`ActorPageTest`).
- New `pageStartPadding(pagePadding: Dp, actorPage: Boolean): Dp` = 16 dp on an actor page, else `pagePadding`
  (`Main.kt` content padding). Without the list (under 900 dp) the actor page adds the difference back itself, so its
  header doesn't move. Test: `NavigationTest`/`ActorPageTest` pure function.

### Task 2: Continue watching keeps the place when removed
- `WindowsWatchRecord(..., hidden: Boolean = false)`; JSON field `"hidden"` written only when true, read when present.
- `WindowsPlaybackHistoryStore.hide(files)`; `saveProgress` writes `hidden = false` (playing again shows it);
  `forget`/`renamePath` keep `hidden`. `PlaybackRecords.hideFromContinue(files)` raises the revision.
- Tests (`PlaybackRecordsTest`/`JsonStoresTest`): hide keeps position; play again un-hides; old file without the field
  reads; rename keeps hidden.

### Task 3: One Continue watching row with arrows, and its menu
- New `ContinueRow(items, title, onSeeAll?, menu, onOpen)` in a new `ContinueRow.kt`: one `LazyRow`, the header with
  ‹ › buttons ("Earlier" / "More", enabled by `canScrollBackward/Forward`), each moving by the cards in view
  (`animateScrollToItem`, or `scrollToItem` with animations off). Cards open the video menu (right-click, hold, menu
  key) with "Remove from Continue watching" last. Rows show only records that aren't hidden.
- Videos: the row replaces the wrapped grid items. Home: the row replaces its `LazyRow`; Home gets the same video menu
  wiring as Videos (also on Recently added, so every video card has the same menu).
- Tests (compose): › moves the row and ‹ comes on; at the end › is off; the menu has Remove; Remove calls hide and the
  card leaves.

### Task 4: Delete
- `VideoDeleteService(library, records, trash: (File) -> Unit, isNetwork: (String) -> Boolean)` in new
  `VideoDelete.kt`: deletes each target (network: permanently, folders with all inside; PC: `trash`), then drops the
  library entries at or under each deleted path, forgets their records and calls `library.changed()`. A failed target
  stops there; what was deleted before it is still followed in the library.
- `deleteWarning(targets)`: the dialog's words (Recycle Bin vs "can't be undone", "and everything inside").
- Video menu: "Delete…" last, after a divider, key "Del" (`cardKeyShortcut`). Selection bar: "Delete".
- Files and drives: right-click menu on network entries (Open or Play, Rename for videos, Delete…) and on PC folder
  rows (Show in File Explorer, Remove from SkyWing, Delete folder…).
- Tests: service with temp folders and a fake trash; menu has Delete with Del; the dialog words; Del on a card.

### Task 5: Drag folder tabs to swap
- `FolderTabs.moved(order: List<Int>, tab: Int, to: Int): List<Int>`.
- `FolderTabsRow`: press and drag a tab sideways; past the middle of its neighbour the two swap; letting go saves
  `prefs.tabs`. The tab's menu gets "Move left" / "Move right" for keyboard and touch.
- Tests: pure function; compose drag swaps and saves; the menu moves; a plain click still selects.

### Task 6: Pictures, review, full verify, report
- Layout pictures at 1440, 1280, 1024, 680 dp and maximised: actor pages, Home, Videos, Folders tabs.
- One fresh review; `verify.ps1 -Mode full -AllowDesktopFocus`; report and checklist in the acceptance folder.
