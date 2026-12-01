# Small batch Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.
> Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the owner's small batch: the Fold menu switch with the menu glide, the section fade, search icons, artwork
loading on every screen with a close popup, and Reset SkyWing.

**Architecture:** Compose Desktop changes in `windows/` only.
- The rail and section animations follow `LocalAnimationEffects`.
- The views file gains `foldMenu`.
- The close popup state lives beside the window's `onCloseRequest`.
- Reset is a small `SkyWingReset` file. "Everything" deletes SkyWing's preference tree and data folders (not `browser`),
  then relaunches the same command line.

**Tech Stack:** Kotlin/JVM 17, Compose Desktop 1.8.2, JUnit 4 + Compose UI tests, `java.util.prefs` (isolated in tests).

**Spec:** `docs/superpowers/specs/2026-12-01-small-batch-design.md`

## Global Constraints

- Only `windows/` and `docs/`. No Android files. No push or PR until the owner says "push".
- Test-first: each new test is run and seen failing before its code.
- Tests never touch the user's data: unit tests already get isolated preferences and their own `LOCALAPPDATA` (`build.gradle.kts`, `tasks.test`).
- Every animation is instant when `LocalAnimationEffects` is false. Nothing moves the video's SwingPanel/HWND.
- Never two Gradle runs at once in this worktree.
- Plain, short UI words, exactly as in the spec.

## Review Focus

1. **Fold menu toggled mid-glide or during a window resize across 1200 dp:** no jump, no clipped labels, and it ends in the right shape.
2. **Section change while a search box or menu is open:** the focus and Ctrl+F go to the new page as today.
3. **Close during a lookup that ends while the popup is open:** "Close anyway" still closes, and "Keep open" leaves nothing half-closed.
4. **Reset everything while a video plays or a lookup or scan runs:** everything stops first, and nothing is written back after the delete (placement, lengths, views).
5. **Relaunch command unknown** (tests, odd launch): SkyWing just closes, and nothing is left half-deleted.

---

### Task 1: Fold menu switch and the menu glide

**Files:** `PageViews.kt`, `Navigation.kt`, `Main.kt`, `SkyIcons.kt` (a `MenuOpen` icon); tests in `PageViewsTest`, `ActorPageTest`, new `NavigationRailTest`.

**Interfaces:**
- Produces: `ViewsData.foldMenu: Boolean = false` and `LibraryViews.setFoldMenu(fold: Boolean)`.
- Produces: `railShape(wideRail: Boolean, views: ViewsData): RailShape`, where `RailShape(wide, switch)` and `switch == wideRail`.
- Produces: `@Composable FoldMenuSwitch(wide: Boolean, on: Boolean, onToggle: () -> Unit)`. Its name is "Fold menu"; it is toggleable, with a tooltip when folded.
- `NavRail` animates its width (240 ↔ 72 dp, `tween(200)`, `snap()` without animations). It switches between the wide and narrow layouts at the midpoint, and labels fade.

- [ ] Tests:
  - `theFoldSwitchIsKeptAndTheOldPinTravelsUnchanged`: `foldMenu` round-trips, and `keepMenuOpen` round-trips untouched.
  - `railShapeFoldsEveryPageOnlyWhenTheSwitchIsOn`: replaces the actor-only cases in `ActorPageTest`.
  - `theSwitchFlipsAndSaysItsState`: the toggleable state is Off, then On after a click.
  - `theMenuGlidesWithAnimationsAndSnapsWithout`: with the main clock paused, the width 100 ms after folding is strictly between 72 and 240 dp; with animations off it is 72 at once.
- [ ] Run them and see them fail. Implement. Run `ActorPageTest PageViewsTest NavigationRailTest` and see them pass.
- [ ] Remove `KeepMenuOpenPin` and its uses. Commit: "Small batch: One Fold menu switch for every page, and the menu glides".

### Task 2: Section fade

**Files:** `Navigation.kt` (`SectionEnter`), `Main.kt` (wraps `when (selected)`); test `NavigationRailTest`.

**Interfaces:** `@Composable SectionEnter(section: String, content: @Composable () -> Unit)`.
- It uses `graphicsLayer` (alpha 0→1, translationY 8 dp→0, `tween(200)`).
- The first section shown doesn't animate. Without animations it is at 1 at once.

- [ ] Tests:
  - `aNewSectionIsThereAtOnceAndTheOldOneGoes`: after switching, the old page's text is gone and the new one's exists on the same frame.
  - `sectionEnterIsInstantWithoutAnimations`: a pure `sectionEnterMillis(animate)` returns 0 or 200.
- [ ] Fail, implement, pass. Commit: "Small batch: A new section fades in".

### Task 3: Search icons

**Files:** `SettingsSearch.kt`, `SettingsScreen.kt`, `KeyboardShortcuts.kt`; tests in `SettingsSearchTest`, `KeyboardShortcutsTest`.

**Interfaces:**
- `SettingsSearchField(nav, width: Dp)` wraps `SearchButton(nav.search, nav.query, …, "Search settings", width)`. The ↑ ↓ Enter handler goes in the modifier passed in. It sits in a row with the "Settings" title.
- `ShortcutsPage` keeps a `SearchBox` and shows `SearchButton(box, filter, …, "Filter shortcuts")` at the right of its note.

- [ ] Tests:
  - `settingsSearchIsAnIconUntilOpened`: the button is named "Search settings"; there is no text field until a click; after typing "vrr" the results show; Esc clears and closes.
  - `ctrlFOpensTheSettingsSearch`: an existing test, adjusted.
  - `theShortcutsFilterIsAnIcon`: the same checks for the shortcuts filter.
  - Existing search tests are adjusted so they open the box first.
- [ ] Fail, implement, pass. Commit: "Small batch: Settings and shortcuts search are icons".

### Task 4: Artwork loading line and the close popup

**Files:** `Navigation.kt`, `Main.kt`, `SettingsScreen.kt` (open a page on request), `VideoViews.kt` (`ConfirmDialog` gains `dismissLabel`); new test `ArtworkLoadingTest`.

**Interfaces:**
- `@Composable ArtworkLoading(progress: Pair<Int, Int>, wide: Boolean, onOpen: () -> Unit)`:
  - wide: the text "Loading artwork 12 of 40" and a 2 dp bar;
  - folded and top tabs: a 28 dp ring button named "Loading artwork 12 of 40".
- `NavRail` and `TopTabs` gain `artwork: Pair<Int, Int>?` and `onArtwork: () -> Unit`.
- `internal class CloseGuard { var progress: () -> Pair<Int, Int>? ; var asking: Boolean (state); fun mayClose(): Boolean }`. `mayClose` is true when nothing loads; otherwise it sets `asking` and returns false.
- `@Composable CloseWhileLoadingDialog(progress: Pair<Int, Int>, onKeepOpen: () -> Unit, onCloseAnyway: () -> Unit)`:
  - title "Artwork is still loading (12 of 40)";
  - text "If you close SkyWing now, loading stops.";
  - buttons "Keep open" and "Close anyway".
- `SettingsScreen(…, openPage: String?, onPageOpened: () -> Unit)` opens Artwork when asked.

- [ ] Tests:
  - `theLineShowsTheCountAndOpensArtwork`.
  - `foldedItIsARingWithTheSameName`.
  - `closeAsksOnlyWhileArtworkLoads`.
  - `thePopupSaysItShortAndKeepsOpenByDefault`.
- [ ] Fail, implement, pass. Commit: "Small batch: Artwork loading shows on every page and closing asks first".

### Task 5: Reset SkyWing

**Files:** new `SkyWingReset.kt`, `SettingsScreen.kt` (Help row, popup), `SettingsSearch.kt` (index entry), `Main.kt` (wiring and the reset exit); tests: new `SkyWingResetTest`, plus `SettingsStructureTest` and `SettingsSearchTest`.

**Interfaces:**
- `SettingsPage(…, dialog: Boolean = false)`: "Reset SkyWing", "Pictures only, or everything", `SkyIcon.Refresh`, `dialog = true`, the last row of Help.
- `SettingsNavigation.askReset: Boolean` (state). A dialog row and its search result set it instead of opening a page.
- `@Composable ResetDialog(onDismiss: () -> Unit, onPictures: () -> Unit, onEverything: () -> Unit)`:
  - two radio rows using the spec's wording, none picked at first;
  - Reset (danger) is greyed until a row is picked;
  - Cancel.
- `object SkyWingReset`:
  - `suspend fun pictures(art: ArtworkRepository, portraits: PortraitLookup)`: cancel, `clearAll()`, `ThumbnailStore.clearCache()`.
  - `fun everything(dataRoot: File, prefs: Preferences): List<String>`: `prefs.removeNode()` + flush, then deletes `artwork`, `library`, `motion-scripts`, `playback-logs` under `dataRoot` and keeps `browser`. It returns what couldn't be deleted.
  - `fun dataRoot(): File`: `%LOCALAPPDATA%\SkyWing`.
  - `fun relaunchCommand(info: ProcessHandle.Info): List<String>?`: the command plus arguments, or null.
- The reset exit in `Main.kt`, in this order:
  1. Stop the lookup, thumbnails and player.
  2. `LibraryViews.flushAll()`, `instance?.close()`.
  3. `everything`.
  4. Start the relaunch command if there is one.
  5. `exitApplication()`, without the placement and lengths saves.

- [ ] Tests:
  - `everythingDeletesTheDataAndSettingsButKeepsTheBrowserDownload`: a temp root and an isolated test node; afterwards `prefs.nodeExists("")` is false, the four folders are gone, and `browser/x` still exists.
  - `everythingReportsWhatItCouldNotDelete`.
  - `relaunchUsesTheSameProgramAndArguments`, and it gives null with no command.
  - `picturesClearsEveryArtworkRowAndKeepsTheSettings`.
  - `resetWaitsForAChoice`.
  - `helpEndsWithResetSkyWingWhichOpensThePopup`.
  - `searchingResetFindsIt`.
- [ ] Fail, implement, pass. Commit: "Small batch: Reset SkyWing, pictures only or everything".

### Task 6: Finish

- [ ] One independent review agent (`ecc:kotlin-reviewer`) of the whole branch. Fix the real findings test-first.
- [ ] Layout pictures: rail wide and folded, the loading line, the Settings search open and closed, and both popups. Taken at 680, 1024, 1280 and 1440 dp and maximised, in Graphite and Paper. Fix what's off.
- [ ] Frame times switching sections on the large library, before (`3c8b201`) and after.
- [ ] Full verify `verify.ps1 -Mode full -AllowDesktopFocus` with the installed SkyWing closed.
- [ ] Report in the acceptance folder outside the repository (`batch-acceptance\REPORT.md`), plain words, with the OneXPlayer checks.

## Add-ons (owner, later on 2026-12-01; run before Task 6's review, pictures and verify)

### Task 7: Finger scroll

**Files:** create `windows/src/main/kotlin/com/skywing/desktop/FingerScroll.kt`; modify `ui/adaptive/Adaptive.kt`
(`LocalFingerPress`), `GridSelection.kt` and every file with a scrolling list, grid, row or page. Test:
`FingerScrollTest.kt`.

- `internal val LocalFingerPress: ProvidableCompositionLocal<() -> Boolean>` (default: Windows' cursor-suppressed check).
- `internal fun Modifier.fingerScroll(state: ScrollableState, orientation: Orientation = Orientation.Vertical): Modifier`,
  placed before `verticalScroll`/`horizontalScroll`.
- [ ] Tests (fail first): `aFingerDragScrollsTheList`, `aMouseDragDoesNotScroll`, `aFingerDragDoesNotOpenTheCardUnderIt`,
  `aFingerTapStillOpensTheCard`, `aFlickKeepsGliding`, `aSidewaysRowTakesASidewaysDragAndThePageStays`,
  `aFingerOnAGridDrawsNoSelectionBox`, `everyScrollingAreaTakesAFinger` (reads the source: each file has as many
  `fingerScroll(` as scrolling lists, grids, rows and pages).
- [ ] Commit: "Small batch: Every list, grid and page scrolls with a finger".

### Task 8: Back arrow

**Files:** `Navigation.kt` (`BackArrow`, `NavRail`/`TopTabs` take `canGoBack` and `onBack`), `LibraryModel.kt`
(`HubState.canNavigateBack(data)`), `Main.kt`. Test: `NavigationRailTest.kt`.

- `internal fun shellCanGoBack(selected: String, previous: String, folderDepth: Boolean, picking: Boolean): Boolean`.
- [ ] Tests: `theBackArrowDoesWhatEscDoes`, `theBackArrowIsGreyOnlyWhenThereIsNowhereToGo`, `theTopTabsHaveTheBackArrow`.
- [ ] Commit: "Small batch: A Back arrow on screen".

### Task 9: Play icon, Select and View in ⋮

**Files:** `SkyUi.kt` (`PlayIconButton`), `VideoViews.kt` (`FolderHeader`), `VideosScreen.kt`, `FoldersScreen.kt`,
`ActorPage.kt`, `ActorStudio.kt`, `PageViews.kt` (`viewMenuAction`). Tests: `HeaderLineTest.kt`, `ActorPageTest.kt`,
`FolderTabsTest.kt`, the automation tests that press Play all and View.

- `internal fun viewMenuAction(page: String, actors: Boolean, videos: Boolean, views: LibraryViews): MenuAction` ("View",
  children = `viewMenu(...)`).
- [ ] Tests: `playAllIsARoundIconNamedPlayAll`, `theMenuStartsWithSelectAndView`, `selectFromTheMenuStartsSelectingWithNothingPicked`,
  `theActorPageHasOnePlayIconAndNoPlayAllButton`.
- [ ] Commit: "Small batch: Play is an icon; Select and View are in the ⋮".

### Task 10: Portrait lookup timing

**Files:** `artwork/PortraitLookup.kt`, `PerfMonitor.kt`. Test: `PortraitLookupTimingTest.kt`.

- [ ] One perf-log line per name: `search_ms`, `download_ms`, `kB`, `decode_ms`, `save_ms`; never the name, key or URL.
- [ ] Commit: "Small batch: The portrait lookup logs how long each step takes".

## Polish (owner, after the add-ons; run before Task 6's review, pictures and verify)

### Task 11: Icon-only bars, Shuffle icon, a finger's hold shows the name

**Files:** `SkyIcons.kt` (`SelectAll`, `LibraryAdd`), `SkyUi.kt` (`OverflowButtons` draws icons, `BarIconButton`,
`Modifier.fingerHoldName`), `VideoViews.kt` (`FolderSelectionBar`, `SelectionBar`), `FoldersScreen.kt`, `ActorPage.kt`,
`ActorStudio.kt`, `ContinueRow.kt`. Tests: `SelectionBarIconsTest.kt`, `FingerHoldNameTest.kt`.

- `internal fun selectAllShown(picked: Int, total: Int): Boolean` = `picked < total`.
- [ ] Tests: `theBarsShowIconsNamedForTheirAction`, `thereIsNoUnselectAll`, `selectAllGoesOnceEverythingIsPicked`,
  `deleteIsDrawnInTheDangerColour`, `shuffleIsAnIconEverywhere` (source), `aFingerHoldShowsTheNameAndDoesNotPress`,
  `aMouseClickStillPresses`.
- [ ] Commit: "Small batch: The selection bars are icons".

### Task 12: Watched at 90%

**Files:** `WatchedStore.kt` (`WATCHED_FRACTION = 0.9`, `finishedAt`), `WindowsLibraryData.kt` (history uses
`finishedAt`), `VideoViews.kt`, `FoldersScreen.kt`. Tests: `WatchedStoreTest.kt`, `SelectionBarIconsTest.kt`.

- `internal fun watchedActions(watched: Int, videos: Int): Pair<Boolean, Boolean>` (show watched, show unwatched).
- [ ] Tests: `finishedAtNinetyPercent`, `continueWatchingDropsAVideoPastNinetyPercent`, `markAsUnwatchedOnlyForWatchedVideos`.
- [ ] Commit: "Small batch: A video counts as watched at 90%".

### Task 13: Settings Back arrow in two panes

**Files:** `SettingsScreen.kt` (`SettingsNavigation.history`, `backLabel`), `Main.kt` (`onLeave`, `leaveTo`). Test:
`SettingsNavigationTest.kt` (or the existing Settings tests).

- [ ] Tests: `twoPanesBackGoesToThePageBefore`, `twoPanesBackFromTheFirstPageLeavesSettings`, `theArrowIsNamedForWhereItGoes`.
- [ ] Commit: "Small batch: Settings has its Back arrow in two panes too".

### Task 14: Settings opens smoothly

**Files:** `Navigation.kt` (`SectionEnter`), `SettingsScreen.kt` (page fade). Measure with a throwaway frame capture.

- [ ] Measure: capture frames while Settings and Videos open; say whether the fade shows.
- [ ] Tests: `theFadeStartsAfterTheFirstFrame`, `aSettingsPageFadesIn`, `noFadeWithAnimationEffectsOff`.
- [ ] Commit: "Small batch: Settings opens with the fade".

### Task 15: One corner system

**Files:** `ui/theme/Tokens.kt` (`SkyRadius.inner`), every file with a hand-picked corner. Test: `CornerSystemTest.kt`.

- [ ] Tests: `innerCornerIsOuterMinusTheGap`, `noHandPickedCorners` (source: no `RoundedCornerShape(<n>.dp)` or `(50)`
  outside the thin-line list).
- [ ] Commit: "Small batch: One corner system".
