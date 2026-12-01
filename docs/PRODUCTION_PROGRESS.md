# SkyWing Windows: production progress and handover

Updated 2026-12-01, at the end of the "next build" phase (Parts 1–3 and the small batch). Windows app only (`windows/`);
the Android app (`app/`) is not covered here. Earlier milestone results: `windows/docs/modernise/M0-RESULTS.md` to
`M2-RESULTS.md`. The milestone order, brief and prompts: `windows/docs/modernise/`.

## Where things stand

Nothing is merged into `main`. Each open PR is a draft whose base is the PR before it, so they form one stack (older
drafts #9–#13 sit below #15).

| Work | Branch | PR | State | Last check |
|---|---|---|---|---|
| M1 | `feature/windows-modern-pc` | #15 | merged into `feature/windows-motion-engine` | M1-RESULTS.md |
| M2 | `feature/windows-m2-gpu-screens` | #16 | merged into `feature/windows-modern-pc` | M2-RESULTS.md |
| M2 follow-ups | `feature/windows-start-quality` | #17 | draft | — |
| M3 new look | `feature/windows-m3-new-look` | #18 | draft | full verify PASS |
| Actor pages, step 1 | `feature/windows-m3-actor-pages` | #19 | draft | full verify PASS |
| Next build, Part 1 | `feature/windows-next-build-part1` | #20 | draft, head d6c568e | full 721/0 at 37936ab; later fixes focused PASS |
| Next build, Part 2 | `feature/windows-next-build-part2` | #21 | draft, head 6656c9c | full PASS 833/0/0 |
| Next build, Part 3 | `feature/windows-next-build-part3` | #22 | draft, head 3c8b201 | full PASS 872/0/0 |
| Small batch | `feature/windows-small-batch` | #23 | draft, this commit | full PASS 954/0/0 at 036de3b; CI `windows-x64` pass |

## This phase: completed

- **Part 1:** keys, Home and Files fixes, cards, actor pages (bigger photos, sliding titles), virtual folders, a Continue
  watching row with arrows, Delete… on videos and drive folders, selection bars, dragging the Folders tabs.
- **Part 2:** one menu style for every menu, a View menu, toolbars that fit (search is a button that slides open), a
  large Review matches window, selecting several Continue watching cards, a finger hold that selects a card.
- **Part 3:** new themes with a contrast test (`ThemeContrastTest`), Settings in groups with a breadcrumb and search,
  Artwork settings in parts, a Keyboard shortcuts page built from the same key list the player uses.
- **Small batch** (design `docs/superpowers/specs/2026-12-01-small-batch-design.md`, plan
  `docs/superpowers/plans/2026-12-01-small-batch.md`): one Fold menu switch with a 0.2 s glide; pages and Settings pages
  fade in; Settings and shortcuts search are icons; artwork loading shows in the menu and closing asks first; Settings ›
  Help › Reset SkyWing (pictures only, or everything and restart); finger scrolling everywhere; a Back arrow on screen;
  Play and Shuffle as icons; icon-only selection bars; watched at 90%; Settings Back arrow in both layouts; one corner
  system; a portrait lookup timing log.

### Implementation decisions (keep them)

- **Watched = 90% played** (`WATCHED_PERCENT` and `finishedAt` in `WatchedStore.kt`). Continue watching and Resume use
  the same rule. Android counts its last 10 s, so the two apps differ here. At startup `PlaybackRecords.settleFinished`
  marks history that an older rule kept past 90% as watched, and drops a record only after its mark is saved.
- **Mark as watched / unwatched** show only when they change something (`watchedActions`).
- **Corners:** only `SkyRadius.control` 8 dp, `card` 12 dp, `panel` 16 dp. A box inside a box uses
  `SkyRadius.inner(outer, gap)`; thin lines use `LineShape`; `CircleShape` only for round buttons, dots and avatars.
  `CornerSystemTest` reads every source file and fails on a hand-picked corner.
- **Icon-only bars:** `RoundIconButton` in `SkyUi.kt`. The name is the tooltip, the accessible name, and what a finger
  hold shows (`HeldName.kt`). No Unselect all (the X does it); Select all only while something is not picked.
- **Touch:** Windows delivers a finger as mouse input. `LocalFingerPress` says whether a press is a finger;
  `fingerScroll` (`FingerScroll.kt`) gives every scroll area drag and fling.
- **Settings Back:** with two panes, Back goes to the page shown before (`SettingsNavigation.visited`), then leaves
  Settings for the section you came from; with one pane, a page goes back to the list. Esc, Alt+← and the mouse back
  button do the same (`shellBack` in `Navigation.kt`).
- **Animations:** `SectionEnter` fades a new page in while it rises 16 dp over `SkyMotion.PAGE_MS` (250 ms); with
  Windows' animation effects off, pages show at once.
- **Sort by** keeps the direction you chose when the sort changes (confirmed by the owner).
- **Folders tab switch:** the pencil is a tab's height and the row is centred, so the selected tab's box has even gaps.

### Files and dependencies

- Small batch: 66 files against 3c8b201 (about 3,100 lines added, 380 removed). New: `CloseGuard.kt`,
  `FingerScroll.kt`, `HeldName.kt`, `SkyWingReset.kt`, and the tests `ArtworkLoadingTest`, `CornerSystemTest`,
  `FingerHoldNameTest`, `FingerScrollTest`, `NavigationRailTest`, `PageButtonsTest`, `PortraitLookupTimingTest`,
  `SelectionBarIconsTest`, `SettingsBackArrowTest`, `SkyWingResetTest`. Most changed: `SkyUi.kt`, `SettingsScreen.kt`,
  `Navigation.kt`, `FoldersScreen.kt`, `VideoViews.kt`, `Main.kt`, `WatchedStore.kt`, `PlaybackRecords.kt`,
  `WindowsLibraryData.kt`, `ui/theme/Tokens.kt`.
- No new libraries in this phase. `windows/gradle.properties` gives the Kotlin compile 2 GB (Part 2, a CI
  out-of-memory fix). Native payloads (libmpv, motion files), their hashes, legal notices and the MSI upgrade identity
  are unchanged. No change under `app/`.

### Tests

- Full verify (`windows/tools/verify.ps1 -Mode full -AllowDesktopFocus`) at 036de3b: **PASS**, 954 tests, 0 failed,
  0 skipped (898 unit and screen, 27 native player, 29 automation of the real app), plus 16 build-tool tests. The
  commits after it change documents only.
- CI `windows-x64` on PR #23: pass.
- Checked by hand on the handheld (OneXPlayer 3) by the owner: OK.
- Not certified by CI: HDR, VRR and GPU behaviour.

### Unresolved and deferred

- **Polish before beta (owner, 2026-12-01):** the finger-hold name popup is not kept inside the window at its top edge;
  the Videos selection bar works out the watched state on every redraw; Ctrl+F with one pane keeps the Back history;
  no layout pictures with the menu folded; a finger tap that stops a gliding list also opens the card under it (the
  stopping press is not consumed in `FingerScroll.kt`); make the layout-picture test an opt-in repo tool with generic
  names.
- **Decided, not built (needs the owner's go):** an All / This PC / Network choice on Home and on Folders, one choice per
  page; on Folders, folders and actors with no videos in the chosen source are hidden and not counted.
- **Not measured:** why the portrait lookup is slow. The timing log is in place (set `SKYWING_PERF_LOG`; one line per
  name with search, download, decode, save and pause times, never a name or key). It needs "Look up portraits now"
  pressed with a provider key. With a retry, the log keeps only the last try's times.
- **Later phases:** the smart-names experiment (Part 4) moves to the end of the last phase, before beta. Ideas for after
  the phases wait for beta testing.

## Context for the next phase: M4, network drives

- Brief: `windows/docs/modernise/prompts/04-M4-network-drive.md`, `windows/docs/modernise/M4-PREP.md` and section 7 of
  `windows/docs/modernise/SkyWing-PC-modernise-plan.md`. Two lines of the M4 prompt are out of date: work on
  `feature/windows-m4-network-drive` (not `feature/windows-modern-pc`), and handheld checks run on the OneXPlayer 3.
- Added to M4 by the owner, in this order:
  1. Replace the real LAN addresses that appear in code, tests and docs with documentation example addresses, in a new
     commit (no history rewrite).
  2. Commit the "Found on this PC" plan note (mapped drive letters listed under Network shares; a This PC folder on a
     mapped letter becomes its share).
  3. Ask the owner when PRs #17–#23 are ready to merge, and in what order.
  4. Playing a video from an SMB drive that can't be found hangs the app: it must say why and stay responsive
     (regression test with an unreachable address first).
  5. A share that moved to a new address keeps its history, pictures, folders and settings (Change address, and an
     offer when a new share matches an old one by path, size and date, from folder listings only).
- Working rules: discuss before building anything new; a failing test before each fix or feature; test with
  `verify.ps1` as `windows/TESTING-POLICY.md` says; never write to the owner's network drives or keep one awake; no push
  or PR until the owner says "push"; commit messages start with "M4:".
- Practical notes: never run two Gradle runs in one worktree at once. A fresh worktree has no staged libmpv: put the
  pinned one in `windows/build/native-resources/windows` (see `TESTING-POLICY.md` and `FULLSCREEN-REGRESSION.md`) and
  check its hash before the full verify. Some files are stored with CRLF line endings in the index
  (`git ls-files --eol`); keep them that way.

## Exact starting point for M4

1. The M4 worktree (`git worktree list`) is on `feature/windows-m4-network-drive` at 81d9ade: M3 merged, the M4 prep
   commit 7ccdb50 (error table, address cases, test-only checks) and a plan note. It has two uncommitted edits:
   `windows/docs/modernise/M4-PREP.md` and the plan (the "Found on this PC" note).
2. It is still based on M3. With the owner's yes, merge `feature/windows-small-batch` into it (a merge, no history
   rewrite). That brings Parts 1–3, the small batch and this file.
3. Then work through the M4 list above, in order, and record M4's results in `windows/docs/modernise/M4-RESULTS.md`
   and in this file.
