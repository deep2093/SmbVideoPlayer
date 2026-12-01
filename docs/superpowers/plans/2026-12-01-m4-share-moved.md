# M4 item 5: a share that moved keeps its data — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A network share that moved (new address, new share name, or a folder inside another share) keeps its
history, marks, pictures, folders and settings, through Change address…, an offer when its files are found elsewhere,
and a join for a copy the owner already added again under a new name.

**Architecture:** The library keeps filing a share under its first `\\host\share` (the key). A new `ShareMoves` store
says where each moved key lives now (its place). `ShareHosts.reachable` / `canonical`, which every file access and
every stored path already go through, swap key ↔ place before today's other-address step. A listing-only matcher
(`ShareMatch`) decides offers; `ShareMoveActions` writes moves and joins; `ShareOffers` decides what opening a share
leads to; `FilesScreen` shows the dialogs.

**Tech Stack:** Kotlin/JVM 17, Compose Desktop, Gson (`JsonFile`), kotlin.test + JUnit 4, `windows/tools/verify.ps1`.

**Spec:** `docs/superpowers/specs/2026-12-01-m4-share-moved-design.md` (approved by the owner 2026-12-01). Read it
first; section numbers below refer to it.

## Global Constraints

- Change only `windows/` and `docs/`. Commit messages start with `M4:`. No push, no PR.
- Tests use documentation addresses only (192.0.2.x, 198.51.100.x, 203.0.113.x) and touch no network: listings and
  host checks are injected. Never put the loopback share in the library.
- Never write to a share; never open a video to compare it; no background or start-up checks (spec 2, anti-goals).
- Store writes go through `JsonFile` (atomic) and off the screen thread; a store that can't be read is never written
  over.
- Roots compare case-insensitively, without a trailing `\`, on whole path parts only.
- Copy text exactly as in spec 5.4, 5.5, 5.5a and 5.7.
- Never two Gradle runs at once in `m4-work`. Focused verify after each task that touches `src/main`
  (`powershell -NoProfile -ExecutionPolicy Bypass -File windows\tools\verify.ps1 -Mode focused -AllowDesktopFocus`,
  after telling the owner it takes the desktop); the full verify is at the phase's end.
- Files keep their line endings (`git ls-files --eol`; LF in the index, CRLF in the working tree).

## Review Focus

1. A stored path whose key differs only in case or a trailing `\` from the move's key (`\\HOST\usb\`) must still be
   reached at the place (Task 1 test `caseAndTrailingSlashStillMatch`).
2. A folder place on a server that has other addresses: key → place → answering address, and back (Task 2 test
   `aMovedShareIsReachedThroughThePlacesOtherAddress`).
3. A join stopped after the move was written: opening the copy again finishes it without carrying history twice
   (Task 5 test `aJoinStoppedAfterTheMoveFinishesWhenRunAgain`, Task 6 test `aHalfJoinedCopyIsFinished`).
4. A share whose videos sit in one folder, and one spread over hundreds: one listing per folder, never more than 12
   (Task 4 tests `oneFolderIsListedOnce`, `atMostTwelveListings`).
5. A video on a mapped drive letter whose share moved is checked at the place and filed under the key (Task 3 test
   `aMappedLetterOnAMovedShareIsAskedAtThePlace`).

---

### Task 1: The move store and the key ↔ place swap

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/ShareMoves.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/ShareMovesTest.kt`

**Interfaces:**
- Produces:
  - `internal data class ShareMove(val key: String, val place: String, val since: Long)`
  - `internal data class ShareMoveState(val moves: List<ShareMove> = emptyList(), val declined: List<Pair<String, String>> = emptyList())`
  - `internal class ShareMoveStore(path: Path = libraryFile("share-moves.json"))` with `fun load(): ShareMoveState`
    (missing or broken file → empty state, one `System.err` line for a broken one) and `fun save(state: ShareMoveState)`.
  - `internal object ShareMoves` (in-memory, thread-safe):
    `fun use(state: ShareMoveState)`, `fun state(): ShareMoveState`,
    `fun placeOf(path: String): String` (key prefix → place, else `path` unchanged),
    `fun keyOf(path: String): String` (place prefix → key, else unchanged),
    `fun moveOf(key: String): ShareMove?`, `fun keyOfPlace(root: String): String?`,
    `fun refusal(key: String, place: String): String?` (null when allowed; else the message),
    `fun moved(key: String, place: String, now: Long): ShareMoveState` (adds or updates; `place` equal to `key`
    removes; does not apply it — callers `use` and `save` the result),
    `fun isDeclined(key: String, place: String): Boolean`, `fun declining(key: String, place: String): ShareMoveState`,
    `fun isOtherPlace(path: String, exceptKey: String): Boolean` (true when `path` is exactly the place of a move whose
    key isn't `exceptKey`).

- [ ] **Step 1: Write the failing tests** (`@AfterTest` calls `ShareMoves.use(ShareMoveState())`)
  - `aKeyPathIsReachedAtItsPlace`: move `\\192.0.2.250\USB` → `\\198.51.100.5\Media\USB1`;
    `placeOf("\\\\192.0.2.250\\USB\\Films\\a.mp4") == "\\\\198.51.100.5\\Media\\USB1\\Films\\a.mp4"`.
  - `aPlacePathIsFiledUnderItsKey`: `keyOf("\\\\198.51.100.5\\MEDIA\\usb1\\Films\\a.mp4") == "\\\\192.0.2.250\\USB\\Films\\a.mp4"`.
  - `caseAndTrailingSlashStillMatch`: move key given as `\\192.0.2.250\USB\`; `placeOf("\\\\192.0.2.250\\usb\\a.mp4")` starts with the place.
  - `onlyWholePartsMatch`: `placeOf` of `\\192.0.2.250\USB2\a.mp4` and `keyOf` of `\\198.51.100.5\Media\USB10\a.mp4` are unchanged.
  - `movingAKeyToItsOwnRootRemovesTheMove`: `moved(key, key, 0).moves.isEmpty()`.
  - `aSecondKeyCannotTakeAPlaceInUse`: with the move above, `refusal("\\\\192.0.2.9\\Old", "\\\\198.51.100.5\\Media\\USB1")` is not null; `refusal` for a new place is null.
  - `aKeyCannotBeInsideAnotherKeysPlace`: `refusal("\\\\198.51.100.5\\Media\\USB1\\Sub", "\\\\203.0.113.4\\X")` is not null.
  - `theStoreRoundTrips` (temp file: save then load gives the same state, declined pairs included) and
    `aMissingOrBrokenStoreMeansNoMoves` (missing file and a file containing `{` both load as `ShareMoveState()`).
  - `otherPlacesAreRecognised`: `isOtherPlace("\\\\198.51.100.5\\Media\\USB1", "\\\\203.0.113.4\\X")` is true; with
    `exceptKey` equal to the move's key it is false; for `\\198.51.100.5\Media` it is false.

- [ ] **Step 2: Run them and see them fail**
  Run: `.\gradlew.bat -p windows test --tests "com.skywing.desktop.ShareMovesTest" --no-daemon`
  Expected: compilation fails (`ShareMoves` doesn't exist).

- [ ] **Step 3: Implement `ShareMoves.kt`** — JSON shape `{"version":1,"moves":[{"key","place","since"}],"declined":[{"key","place"}]}`;
  one private `restAfter(path, root): String?` (whole-part, case-insensitive prefix) shared by every lookup;
  `@Volatile` state replaced as a whole by `use`.

- [ ] **Step 4: Run the tests and see them pass** (same command; expected PASS, 0 failed).

- [ ] **Step 5: Commit** — `git add` both files; `git commit -m "M4: Share moves: a store of where a moved share lives now, and the key-place swap"`.

### Task 2: Every path goes through the swap; thumbnails keep their names

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/ShareHosts.kt` (`reachable`, `canonical`; new `mainAddress`)
- Modify: `windows/src/main/kotlin/com/skywing/desktop/Thumbnails.kt:53` (`keyOf`)
- Test: `windows/src/test/kotlin/com/skywing/desktop/ShareMovesTest.kt`

**Interfaces:**
- Consumes: `ShareMoves.placeOf`, `ShareMoves.keyOf` (Task 1).
- Produces: `ShareHosts.mainAddress(path: String): String` (today's `canonical`: mapped letter → share, other address
  → main address; no moves). `ShareHosts.canonical(path) = ShareMoves.keyOf(mainAddress(path))`.
  `ShareHosts.reachable(path)` = today's other-address step applied to `ShareMoves.placeOf(path)`.

- [ ] **Step 1: Write the failing tests** (`@AfterTest` also clears what `ShareHosts.remember` set)
  - `aMovedShareIsReachedThroughThePlacesOtherAddress`: move `\\192.0.2.250\USB` → `\\198.51.100.5\Media\USB1`;
    `ShareHosts.register("\\\\198.51.100.5\\Media", "198.51.100.6")`; `ShareHosts.remember("198.51.100.5", "198.51.100.6")`;
    `reachable("\\\\192.0.2.250\\USB\\Films\\a.mp4") == "\\\\198.51.100.6\\Media\\USB1\\Films\\a.mp4"` and
    `canonical` of that is `\\192.0.2.250\USB\Films\a.mp4`.
  - `thumbnailsOfAMovedVideoKeepTheirName`: `ThumbnailStore.keyOf(<place path>, 7L) == ThumbnailStore.keyOf(<key path>, 7L)`.
  - `pathsOfAShareThatDidNotMoveAreUnchanged`: `reachable` and `canonical` of `\\203.0.113.4\X\a.mp4` are unchanged.

- [ ] **Step 2: Run and see them fail** (`--tests "com.skywing.desktop.ShareMovesTest"`; the two moved-path tests fail).
- [ ] **Step 3: Implement** — rename today's `canonical` body to `mainAddress`, define `canonical` and change `reachable` as
  above; `ThumbnailStore.keyOf` hashes `ShareHosts.canonical(path).lowercase()`.
- [ ] **Step 4: Run** `ShareMovesTest`, `FolderOrganizerTest`, `PlayCheckTest`, `VideoDeleteTest`, `NewVideosTest`,
  `WatchedStoreTest`, `PlaybackRecordsTest`: all PASS.
- [ ] **Step 5: Commit** — `"M4: Stored paths reach a moved share at its place; thumbnails keep their names"`.

### Task 3: Host checks and scans use the place; start-up loads the moves

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/PlayCheck.kt` (`VideoReach.check`, `driveName`)
- Modify: `windows/src/main/kotlin/com/skywing/desktop/VideoFiles.kt` (`walk`), `WindowsShareBrowser.kt` (`scan`)
- Modify: `windows/src/main/kotlin/com/skywing/desktop/LibrarySync.kt:113-140` (`scanShares`)
- Modify: `windows/src/main/kotlin/com/skywing/desktop/Main.kt:410-419` (load moves first)
- Test: `windows/src/test/kotlin/com/skywing/desktop/PlayCheckTest.kt`, `VideoScanTest.kt`

**Interfaces:**
- Consumes: `ShareMoves.placeOf`, `ShareMoves.moveOf`, `ShareMoves.isOtherPlace`, `ShareMoveStore.load`, `ShareHosts.canonical`, `ShareHosts.mainAddress`.
- Produces: `VideoFiles.walk(start, found, limit, checkCancelled = {}, skip: (Path) -> Boolean = { false })`
  (a directory other than `start` for which `skip` is true is not entered);
  `WindowsShareBrowser.scan(root, directory = root, limit = 20_000, skip: (Path) -> Boolean = { false })`.

- [ ] **Step 1: Write the failing tests** (`PlayCheckTest` gets an `@AfterTest` that calls `ShareMoves.use(ShareMoveState())`)
  - `PlayCheckTest.aMovedShareIsAskedAtItsPlace`: move `\\198.51.100.10\Videos` → `\\198.51.100.20\Media\Old`; a stored
    `\\198.51.100.10\Videos\Film.mp4` with `resolve = { asked += it; null }` gives
    `NoAnswer(file, "\\\\198.51.100.20\\Media\\Old")` and `asked == listOf("198.51.100.20")`.
  - `PlayCheckTest.aMovedShareThatAnswersPlaysFromItsPlace`: `resolve = { it }`, `exists` records its argument →
    `Ready(File("\\\\198.51.100.20\\Media\\Old\\Film.mp4"), …)`.
  - `PlayCheckTest.aMappedLetterOnAMovedShareIsAskedAtThePlace`: `mappedShare` maps `Y:` to the place; `Y:\Film.mp4`
    asks `198.51.100.20` and `NoAnswer.drive` is `"Y: (\\\\198.51.100.20\\Media\\Old)"`.
  - `VideoScanTest.aFolderItIsToldToSkipIsNotEntered`: temp tree `root\a.mp4`, `root\Other\b.mp4`; `walk` with
    `skip = { it.fileName.toString() == "Other" }` finds only `a.mp4`.
- [ ] **Step 2: Run and see them fail** (`--tests` the two classes).
- [ ] **Step 3: Implement** — `VideoReach.check`: after `canonical`, use `ShareMoves.placeOf(main)` for the host to
  resolve, for `driveName` (a moved share is named by its whole place) and inside `moved()`; `walk` returns
  `SKIP_SUBTREE` from `preVisitDirectory`; `scanShares`: `place = ShareMoves.placeOf(root)`, resolve its host, scan
  `withHost(place, answering)` with `skip = { ShareMoves.isOtherPlace(ShareHosts.mainAddress(it.toString()), root) }`;
  `Main.kt`: first line of the `withContext(Dispatchers.IO)` block is `ShareMoves.use(ShareMoveStore().load())`.
  Then the spec 5.3 audit: `rg "ShareHosts.hostOf|shareRootOf|File\(" windows/src/main/kotlin`; every use that opens a
  file or asks a host from a **stored** path goes through `ShareHosts.reachable` or `ShareMoves.placeOf` first (uses
  that only take names or folder structure stay). List what was changed in the commit message body.
- [ ] **Step 4: Run** `PlayCheckTest`, `VideoScanTest`, `WindowsShareBrowserTest`: PASS.
- [ ] **Step 5: Commit** — `"M4: A moved share is checked, scanned and loaded at its place"`.

### Task 4: The listing-only match

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/ShareMatch.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/ShareMatchTest.kt`

**Interfaces:**
- Produces:
  - `internal data class Listed(val name: String, val size: Long, val modified: Long)`
  - `internal data class MatchResult(val found: Int, val sampled: Int) { val clears: Boolean }` —
    `clears = sampled >= 3 && found >= 3 && found * 5 >= sampled * 4`.
  - `internal object ShareMatch`: `const val SAMPLE = 12`, `const val MAX_LISTINGS = 12`;
    `fun sample(entries: List<WindowsMediaEntry>): List<WindowsMediaEntry>` (≤ 12, one per folder in turn until 12);
    `fun sameFile(entry: WindowsMediaEntry, listed: Listed): Boolean`;
    `fun check(entries: List<WindowsMediaEntry>, key: String, place: String, list: (String) -> List<Listed>?): MatchResult`
    (`entries` are one share's index entries; `list(folder)` returns null when the folder can't be listed);
    `fun listFolder(folder: String): List<Listed>?` (the real lister: `Files.newDirectoryStream` and the listing's
    `BasicFileAttributes`; no file is opened).

- [ ] **Step 1: Write the failing tests** (entries under key `\\192.0.2.250\USB`, place `\\198.51.100.5\Media`; a fake
  lister answers from a map and counts calls)
  - `allSampledVideosFound` → `MatchResult(5, 5)`, `clears`.
  - `aDateTwoSecondsOffStillMatches`, `aWholeHourShiftMatches` (+3 600 000 ms), `aFifteenHourShiftDoesNot`,
    `aDifferentSizeDoesNot`, `nameCaseIsIgnored` (all via `sameFile`).
  - `fewerThanThreeVideosNeverClear`: 2 entries, both found → `clears == false`.
  - `eightyPercentIsTheBar`: 10 sampled, 8 found clears; 7 found doesn't.
  - `oneFolderIsListedOnce`: 12 entries in one folder → 1 listing.
  - `atMostTwelveListings`: 30 entries in 30 folders → ≤ 12 listings, `sampled == 12`.
  - `theSampleReachesSmallFolders`: 100 entries in `A`, one each in `B`–`E` → the sample includes `B`–`E`.
  - `aFolderThatCannotBeListedCountsAsNotFound`: lister returns null for one folder → its videos aren't found.
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement `ShareMatch.kt`** — a sampled entry's folder at the place is `place + entry.path.parent part after key`;
  `sameFile`: names equal ignoring case, sizes equal, and `d = |a - b|` with `d <= 2000` or
  (`d <= 14 h` and `d % 3_600_000 <= 2000 || 3_600_000 - d % 3_600_000 <= 2000`).
- [ ] **Step 4: Run and see them pass.**
- [ ] **Step 5: Commit** — `"M4: Share match: a moved drive is recognised by names, sizes and dates from folder listings"`.

### Task 5: Moving, joining and declining

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/ShareMoveActions.kt`
- Modify: `windows/src/main/kotlin/com/skywing/desktop/WindowsLibraryData.kt` (`WindowsPlaybackHistoryStore.carryOver`)
- Modify: `windows/src/main/kotlin/com/skywing/desktop/WatchedStore.kt` (`WindowsWatchedStore.carryOver`)
- Test: `windows/src/test/kotlin/com/skywing/desktop/ShareMoveActionsTest.kt`

**Interfaces:**
- Consumes: `ShareMoveStore`, `ShareMoves.moved/refusal/declining/use`, `WindowsMediaIndex.removeWhere`,
  `WindowsShareProfileStore.load/save/delete`, `LibrarySync.shareRootOf`.
- Produces:
  - `WindowsPlaybackHistoryStore.carryOver(fromRoot: String, toRoot: String)` and
    `WindowsWatchedStore.carryOver(fromRoot: String, toRoot: String)`: every record under `fromRoot` (all records,
    finished and hidden included) is filed under `toRoot`; where one already exists there, the one with the later
    `updated` (history) or `at` (watched) is kept. One read, at most one write; nothing written when unreadable.
  - `internal class ShareMoveActions(moves: ShareMoveStore, index: WindowsMediaIndex, history: WindowsPlaybackHistoryStore, watched: WindowsWatchedStore, profiles: WindowsShareProfileStore, now: () -> Long = System::currentTimeMillis)`:
    `fun move(key: String, place: String, name: String): String?` (null on success, else the refusal; writes the
    move, `use`s it, points the saved share whose address is the key or the key's old place at `place` — other
    addresses emptied when the host changed, kept otherwise — or creates `WindowsShareProfile(name, place, "")`);
    `fun join(key: String, name: String, copyRoot: String, copySourceId: String): String?` (spec 5.5a steps 1–3,
    each skipped when already done); `fun decline(key: String, place: String)`.
  The library update (spec 5.5a step 4) is started by the caller (`library.changed()` and a sync), not here.

- [ ] **Step 1: Write the failing tests** (temp files for every store, a temp `WindowsMediaIndex`, isolated
  preferences as the other store tests use; addresses `\\192.0.2.250\USB` key, `\\198.51.100.5\Media` place/copy)
  - `moveWritesTheMoveAndPointsTheSavedShareAtThePlace`
  - `aNewServerEmptiesOtherAddresses` / `theSameServerKeepsThem`
  - `aMoveCreatesASavedShareWhenThereIsNone`
  - `aRefusedMoveWritesNothing`
  - `joinCarriesOverHistoryKeepingTheNewer`: key record updated 100, copy record for the same file updated 200 →
    one record under the key with `updated == 200`; a copy-only record moves under the key.
  - `joinCarriesOverWatchedMarks`
  - `joinDropsTheCopysEntriesAndSavedShare`: index has entries of `copySourceId`; after `join` none remain; the
    copy's saved share is gone and the old one's address is the copy root.
  - `aJoinStoppedAfterTheMoveFinishesWhenRunAgain`: write the move by hand first, then `join` → history carried
    once, entries dropped.
  - `declineIsRemembered`: `ShareMoves.isDeclined(key, place)` after `decline`, also after a reload of the store.
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement** `carryOver` in both stores and `ShareMoveActions.kt` (writes the store, then `ShareMoves.use`).
- [ ] **Step 4: Run** `ShareMoveActionsTest`, `WatchedStoreTest`, `PlaybackRecordsTest`, `JsonStoresTest`: PASS.
- [ ] **Step 5: Commit** — `"M4: Share moves and joins carry history and watched marks; declined offers are remembered"`.

### Task 6: What opening or adding a share leads to

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/ShareOffers.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/ShareOffersTest.kt`

**Interfaces:**
- Consumes: `ShareMatch.check`, `MatchResult`, `Listed`, `ShareMoves`, `LibrarySync.shareRootOf`.
- Produces:
  - `internal sealed interface OpenedShare` with `data object Nothing`, `data class Refuse(val message: String)`,
    `data class Offer(val key: String, val name: String, val result: MatchResult)`,
    `data class Join(val key: String, val name: String, val copySourceId: String, val copyName: String, val result: MatchResult)`,
    `data class FinishJoin(val key: String, val name: String, val copySourceId: String)`.
  - `internal object ShareOffers`:
    `fun refusal(root: String): String?` (pure; spec 5.7 text for a key that has a move);
    `fun opened(root: String, index: List<WindowsMediaEntry>, list: (String) -> List<Listed>?): OpenedShare`
    (blocking; order: a place whose index still holds another source at that root → `FinishJoin`; a place →
    `Nothing`; a library share's own root → best clearing other share → `Join`; an unknown root → best clearing
    share among at most 5 (same share name first, then the most videos) → `Offer`; declined pairs skipped);
    `fun beforeAdd(root: String, name: String, index: List<WindowsMediaEntry>, list: (String) -> List<Listed>?): OpenedShare`
    (`Offer`/`Join` when one clears; `Refuse` with spec 5.5's same-name text when a share of that name is at
    another root; else `Nothing`).

- [ ] **Step 1: Write the failing tests** (`ShareOffersTest`, fake lister, index entries built in the test)
  - `anOldKeyIsRefused`: move key → place; `refusal(key)` is the 5.7 text with the name and place.
  - `anUnknownShareThatMatchesIsOffered` / `anUnknownShareThatDoesNotMatchIsLeftAlone`.
  - `aDeclinedPairIsNotOfferedAgain`.
  - `aCopyThatMatchesAnOldShareIsOfferedAJoin`.
  - `aHalfJoinedCopyIsFinished`: move key → copy root, index still holds the copy's source → `FinishJoin`.
  - `aPlaceIsLeftAlone`: move key → place, no copy entries → `Nothing`.
  - `addingASameNameShareElsewhereIsRefused` and `addingAMatchingShareOffersInstead` (`beforeAdd`).
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement `ShareOffers.kt`.**
- [ ] **Step 4: Run `ShareOffersTest`: PASS.**
- [ ] **Step 5: Commit** — `"M4: What opening or adding a share leads to: offer, join, refusal"`.

### Task 7: The dialogs in Network shares

Load the `skywing-desktop-design` skill first.

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/ShareMoveDialogs.kt`
- Modify: `windows/src/main/kotlin/com/skywing/desktop/FilesScreen.kt` (`connect`, Add to library, saved-share row)

**Interfaces:**
- Consumes: `ShareOffers`, `OpenedShare`, `ShareMatch.check/listFolder`, `ShareMoveActions`, `ShareMoves.keyOfPlace`.
- Produces:
  - `@Composable internal fun ChangeAddressDialog(name: String, current: String, onCheck: suspend (String) -> String, onSave: (String) -> String?, onClose: () -> Unit)`,
    `@Composable internal fun MoveOfferDialog(offer: OpenedShare.Offer, key: String, place: String, onUse: () -> Unit, onApart: () -> Unit)`,
    `@Composable internal fun JoinDialog(join: OpenedShare.Join, copyRoot: String, onJoin: () -> Unit, onApart: () -> Unit)` —
    `DialogWindow`s like `PlaybackProblemDialog`, Esc = Cancel / Keep them apart, copy text from spec 5.4, 5.5, 5.5a.

- [ ] **Step 1: Build `ShareMoveDialogs.kt`** with the three dialogs above.
- [ ] **Step 2: Wire `connect`** — `ShareOffers.refusal` before listing (show it, stop); after a successful listing,
  once per root per session, `ShareOffers.opened` on `Dispatchers.IO` with `ShareMatch::listFolder`, then the
  matching dialog; `FinishJoin` runs `join` quietly and says "Finished joining <name>.".
- [ ] **Step 3: Wire the answers** — Use the new place → `move`; Join them → `join`; Keep them apart → `decline`;
  each off the screen thread, then `library.changed()` and a library update of that share. Add to library calls
  `beforeAdd` first and shows its dialog or refusal instead of adding.
- [ ] **Step 4: Wire Change address** — each saved share gets `SkyIconButton(SkyIcon.Edit, "Change address of " + name, …)`
  beside Remove. Its key is `ShareMoves.keyOfPlace(address) ?: address`. Check resolves the new place's host (item 4's
  2.5 s per address) and runs `ShareMatch.check` against the key's index entries, showing "<n> of <m> sample videos
  found there.", "None of <name>'s videos were found there.", "<name> has too few videos to compare." or the drive
  error; Save is enabled after a check that reached the place, with "Few videos match. Save only if this is the same
  drive." under the field when the result doesn't clear; when the server part changed, the dialog shows "Other
  addresses were for the old server."; Save calls `join` when the new place is another library share's root, else
  `move`, then the same library update.
- [ ] **Step 5: Verify** — the build compiles; `ShareOffersTest`, `FilesScreenTest` PASS. The dialogs themselves are
  checked by the owner by hand (Task 8's list); no automated test touches a real share.
- [ ] **Step 6: Commit** — `"M4: Change address, the moved-drive offer and the join in Network shares"`.

### Task 8: Show the place, record the work, verify

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/CardMenus.kt:190` (`videoDetailsText`)
- Modify: `windows/src/main/kotlin/com/skywing/desktop/FoldersScreen.kt` (where a share root from `library.shareRoots` is labelled)
- Modify: `docs/PRODUCTION_PROGRESS.md` (item 5 done, starting point)
- Test: `windows/src/test/kotlin/com/skywing/desktop/CardMenusTest.kt`

**Interfaces:**
- Consumes: `ShareMoves.placeOf`.

- [ ] **Step 1: Write the failing test** `CardMenusTest.detailsShowAMovedVideosPlace`: with a move, the first line of
  `videoDetailsText` for a key-path entry is the place path.
- [ ] **Step 2: Run and see it fail.**
- [ ] **Step 3: Implement** — `videoDetailsText` shows `ShareMoves.placeOf(entry.path)`; the Folders share label is
  taken from `ShareMoves.placeOf(root)`. Grep for any other place a stored network path is shown as text and route it
  the same way.
- [ ] **Step 4: Verify** — `CardMenusTest` PASS; then tell the owner and run the focused verify (Global Constraints):
  expected PASS for the focused classes (full mode still required at the phase's end).
- [ ] **Step 5: Record and commit** — item 5 in `docs/PRODUCTION_PROGRESS.md`: "Done (<commits>)", the hand checks
  (change a saved share to its other address and back; open a share at a new place; the join on the owner's copy),
  the full verify still due; commit `"M4: Moved shares show their place; handover: item 5 done"`.
