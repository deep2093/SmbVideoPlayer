# SkyWing Windows: production progress and handover

Updated 2026-12-01, at the end of the "next build" phase (Parts 1–3 and the small batch). Windows app only (`windows/`);
the Android app (`app/`) is not covered here. Earlier milestone results: `windows/docs/modernise/M0-RESULTS.md` to
`M2-RESULTS.md`. The milestone order, brief and prompts: `windows/docs/modernise/`.

## How each phase runs (owner, 2026-12-01)

Every phase starts in its own new session, to save tokens. A session works on one phase and never starts the next.

1. **Start.** A new session in the phase's worktree, with the short prompt below. It reads `CLAUDE.md`, this file and
   the phase's prompt file in `windows/docs/modernise/prompts/`, and loads only the skills, documents and files the
   phase needs: no repo-wide scans, no redoing finished work. This file and the code are the source of truth; where a
   prompt file disagrees with this file, the prompt file is out of date.
2. **Work.** Discuss before building, test first, one item at a time, under the rules below.
3. **End.** When the owner asks to finalise: run the tests `windows/TESTING-POLICY.md` asks for (a full verify at a
   phase's end), write the milestone's `windows/docs/modernise/Mx-RESULTS.md`, update this file, commit if the
   required tests pass (no push without "push"), and give the owner the next phase's start prompt. Keep this file
   short: the finished phase shrinks to its row in "Where things stand", and the other sections describe only the
   latest phase and the next one.
4. **A big phase** (the modernise README sizes some at 3–5 sessions) may end a session part-way with the same handover;
   "Exact starting point" then names the next part.

Start prompt (fill in the phase and its prompt file):

> Phase: <name>. Read CLAUDE.md, docs/PRODUCTION_PROGRESS.md and windows/docs/modernise/prompts/<file>. Continue this
> phase only, following "How each phase runs" and "Exact starting point" in PRODUCTION_PROGRESS.md.

## Owner rules for every phase

- Ask before building any new feature, fix or experiment; one question at a time, with a recommendation.
- A failing test before each fix or feature. Test with `windows/tools/verify.ps1` as `windows/TESTING-POLICY.md` says;
  a skipped mandatory test is never a pass.
- Change only `windows/` and `docs/`; `app/` (Android) only after the owner's yes. Never touch
  `codex/adaptive-motion-interpolation`. Never merge to `main`.
- Commit messages start with the phase ("M4:", "M5:" …). No push and no PR until the owner says "push"; then a draft PR
  on top of the previous one, with Auto-fix on. No force-push, no history rewrite.
- Never write to the owner's network drives or shares, and never keep a drive awake with polling.
- Public repo: no real addresses, hostnames, user paths, personal or media names, or keys in code, docs, commits or PR
  text.
- Keep the MSI upgrade identity, per-file settings, native payload hashes and legal notices. Don't change the installed
  SkyWing, install or uninstall software, or change Windows security settings.
- Handheld checks run on the OneXPlayer 3 (the Claw is gone; older prompt files still name it).
- Reports to the owner in plain, easy words.

## Phases left before beta

The owner picks the next phase at each handover. The default is this order (the modernise README allows M4–M6 in any
order and M8–M10 by priority).

| Phase | Prompt file | Notes |
|---|---|---|
| M4 network drives | `04-M4-network-drive.md` | next; see below |
| M5 handhelds | `05-M5-handhelds.md` | OneXPlayer 3 only |
| M6 the new player | `06-M6-player.md` | |
| M7 tests, release, licences | `07-M7-tests-release-licences.md` | merges the whole PR stack (#4–#23 and newer), including the gap between #13 and #17; needs the owner |
| M8 Android parity and backup | `08-M8-android-parity.md` | Android changes need the owner's yes |
| M9 daily-use features | `09-M9-daily-use-features.md` | phone sync touches Android: ask first |
| M10 extras | `10-M10-extras.md` | the signing account and winget need the owner |
| Smart names (Part 4) | — | an experiment, at the end of the last phase |
| Polish before beta | — | the list under "Unresolved and deferred" |

## Where things stand

Nothing is merged into `main`. Each open PR is a draft whose base is the PR before it, so they form one stack (older
drafts #9–#13 sit below #15).

Merging (owner, 2026-12-01): not now. Keep every PR a draft and stack new phases on top; M7 merges the whole stack.
There is a gap to close then: `feature/windows-modern-pc`, the base of #17, has 30 commits that
`feature/windows-motion-engine` (#13) lacks.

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
     commit (no history rewrite). Done (e489209, 59b91b0). With the owner's yes this also covered `app/`,
     `WIREGUARD.md` and the design board's sample username, now `test-user`.
  2. Commit the "Found on this PC" plan note (mapped drive letters listed under Network shares; a This PC folder on a
     mapped letter becomes its share). Done (d2232e3).
  3. Ask the owner when PRs #17–#23 are ready to merge, and in what order. Done (owner, 2026-12-01). Answer: merging
     waits for M7.
  4. Playing a video from an SMB drive that can't be found hangs the app: it must say why and stay responsive
     (regression test with an unreachable address first). Done (674c3dc): every way of playing goes through one check
     off the screen thread (`PlayCheck.kt`), the drive's SMB port first (2.5 s per address, other addresses too);
     "Connecting to drive…" with Cancel after 0.4 s; the message names a drive that didn't answer. Focused verify
     PASS 943/0/0; the full verify waits for the phase's end.
  5. A share that moved to a new address keeps its history, pictures, folders and settings (Change address, and an
     offer when a new share matches an old one by path, size and date, from folder listings only). Done (design
     68add11, plan 00bcdd6, code from 6771356 to "Moved shares show their place"): approach A, a hidden key. The library keeps filing a moved share
     under its first `\\server\share` (its key); `share-moves.json` in the library folder says where it lives now (its
     place, which may be a folder), and every play, scan and picture goes there; Details and the drive list show the
     place. Three ways in: **Change address…** (the pencil beside each saved share's Remove; Check lists a few folders
     at the new place, Save moves it, or joins it when the new place is another library share), an **offer** after
     Open share or before Add to library when a share's videos match an old one (names, sizes and dates of up to 12
     sample videos from at most 12 folder listings; at least 3 and 80% found), and a **join** for a drive already
     added again under a new name (its history and watched marks are carried over, the newer one kept; the copy
     leaves the library and Network shares). A new drive at a moved share's old address is refused; "Keep them apart"
     is remembered. Nothing is written to a share and no video is opened. A whole-branch review found 1 critical and 7
     important problems, all fixed with tests first (9eece05): Add and Update library now skip another moved share's
     place; a running sync can't bring a joined copy back; a moves file that couldn't be read at start is never written
     over; a share moved onto a server keeps that server's other addresses; a join whose history can't be read keeps
     the copy; Change address says when Save would join another share; listings no longer ask the drive about each
     file. 14 small points wait for later (moved-share notes outside the repo). Full verify PASS 1046/0/0
     (2026-12-01 18:10, 24 min).
- Practical notes: never run two Gradle runs in one worktree at once. A fresh worktree has no staged libmpv: put the
  pinned one in `windows/build/native-resources/windows` (see `TESTING-POLICY.md` and `FULLSCREEN-REGRESSION.md`) and
  check its hash before the full verify (m4-work has it, copied from batch-work, hash checked 2026-12-01). Some files are stored with CRLF line endings in the index
  (`git ls-files --eol`); keep them that way.

## Exact starting point for M4

1. The M4 worktree (`git worktree list`) is on `feature/windows-m4-network-drive`. `feature/windows-small-batch` is
   merged in (a3cdb6b), so the branch has M3, the M4 prep commit 7ccdb50 (error table, address cases, test-only
   checks), Parts 1–3, the small batch and this file.
2. Items 1–5 of the M4 list above are done. Nothing on this branch is pushed.
3. Next: record M4's results in `windows/docs/modernise/M4-RESULTS.md` and in this file. Any other item of the M4
   prompt (the Add network drive dialog and the rest) waits for the owner's yes.
4. Before the phase ends: the owner's hand checks on the laptop (the full verify passed after items 4 and 5, 1046/0/0
   on 2026-12-01; run it again after any later code change).
   - Item 4: play from a switched-off drive (from a card, Continue watching, Next in full screen) and see the
     message name the drive; press Cancel or Esc on "Connecting to drive…"; then check that keyboard shortcuts, full
     screen exit and Alt+Tab still work. Not covered: a drive that drops while a video plays, and a drive that
     answers only on the old NetBIOS port 139 (the check asks port 445).
   - Item 5: on a saved share, Change address to its other address, Check, Save, then play a video and look at
     Continue watching, watched marks and pictures; change it back. Open a share at a new place and answer the offer
     (try Keep them apart once: it isn't offered again). On the owner's re-added copy, answer the join and check
     that history from both is there and the copy is gone from Network shares and the library. Then type the old
     address in Open share and see it refused. The dialogs were not seen on screen by automation: look at them at
     100% and 200% scaling, with the keyboard only (Tab, Esc).
