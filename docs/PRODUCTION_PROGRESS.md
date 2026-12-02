# SkyWing Windows: production progress and handover

Updated 2026-12-02, at the end of M4 (network drives). Windows app only (`windows/`); the Android app (`app/`) is not
covered here. Earlier milestone results: `windows/docs/modernise/M0-RESULTS.md` to `M2-RESULTS.md` and
`M4-RESULTS.md`. The milestone order, brief and prompts: `windows/docs/modernise/`.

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
| M4 network drives | `04-M4-network-drive.md` | done, awaiting the owner's hand checks; see `M4-RESULTS.md` |
| M5 handhelds | `05-M5-handhelds.md` | next; OneXPlayer 3 only |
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
| Small batch | `feature/windows-small-batch` | #23 | draft, head 2b270ee | full PASS 954/0/0 at 036de3b; CI `windows-x64` pass |
| M4 network drives | `feature/windows-m4-network-drive` | none yet (not pushed) | local, on top of the small batch | full PASS 1173/0/0 at 89c7cde (2026-12-02); `M4-RESULTS.md` |

## This phase: M4 network drives, completed

Design `docs/superpowers/specs/2026-12-02-m4-add-network-drive-design.md` (6412bd2), plan
`docs/superpowers/plans/2026-12-02-m4-add-network-drive.md` (2114855), report `windows/docs/modernise/M4-RESULTS.md`
(what changed, tests, hand checks, 61 decisions made during the build, 91 deferred minors).

- **Items 1–4 of the owner's list:** example addresses instead of real ones (e489209, 59b91b0); the "Found on this PC"
  note (d2232e3); merging waits for M7 (owner, 2026-12-01); playing from a drive that can't be found no longer hangs
  (674c3dc).
- **Item 5 (moved drives) was built, then replaced** by the owner's later design: Replace or Keep both. Its code (Change
  address, the "moved drive" offer, join, `share-moves.json`) was removed in Task 1.
- **The Add network drive dialog** (Where, Sign in, Choose share, New or replace): Windows sign-in, Guest, or Username
  and password; Find drives; Other addresses; Check connection with a plain report; Edit; Remove; Replace (the old
  drive and all its data go, after a confirmation that counts them) or Keep both; "Found on this PC" with "Add Y:".
- **Passwords** go only into Windows Credential Manager, in entries SkyWing marks as its own. SkyWing never deletes an
  entry it didn't write, and never cancels a connection it didn't make.
- **At start** SkyWing reconnects saved drives once in the background; a drive that needs signing in says so, and Open
  or Check connection opens the dialog at Sign in.
- **Long paths** (over 260 characters) scan, play, get pictures and keep their place.
- **Tests:** full verify PASS at 89c7cde, 1173 tests, 0 failed, 0 skipped, 132 classes (24 min); the dialog's automation
  test 5/5, the loopback sign-in test 4/4, the long-path test 7/7; isolation clean. A whole-branch review and one fix
  wave (F1–F9, 565d9e4..89c7cde) came before it.
- **Tool notes:** (a) a focused `verify.ps1` run with `-Base` set before a commit that deleted test classes still maps
  those classes and reports them as "did not run", so it says FAIL although every existing test passed; the full run is
  binding then. (b) A focused run after a change to `windows/src/main/kotlin/com/skywing/desktop/network/*.kt` also
  runs `SmbLoopbackTest`, which makes the owner-approved loopback actions (one failed sign-in as `test-user`, one guest
  sign-in, one temporary Credential Manager entry for `skywing-m4-test.invalid`, deleted again).

### Standing decisions from earlier phases (keep them)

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

### Unresolved and deferred

- **M4:** 91 small points are listed in `M4-RESULTS.md` section 8 (none blocks the phase). Not built, by decision: spec
  5.2's "a This PC folder on a mapped drive letter becomes that whole share" ("Add Y:" gives the same result); Keep and
  Replace on a real share are not automated (hand checks); a reconnect can't cancel a connection SkyWing made in an
  earlier run.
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

## Context for the next phase: M5, handhelds

- Brief: `windows/docs/modernise/prompts/05-M5-handhelds.md` and, in `windows/docs/modernise/SkyWing-PC-modernise-plan.md`,
  sections 8.1–8.3 and 6.6, and findings B14 and B26. Two lines of the M5 prompt are out of date: work on a new branch
  made from the M4 branch (not `feature/windows-modern-pc`), and handheld checks run on the OneXPlayer 3 only.
- The owner decides M5's scope at the start of the session; don't build before asking (owner rule).
- Practical notes: never run two Gradle runs in one worktree at once. A fresh worktree has no staged libmpv: put the
  pinned one in `windows/build/native-resources/windows` (see `TESTING-POLICY.md` and `FULLSCREEN-REGRESSION.md`) and
  check its hash before the full verify (`m4-work` has it). Some files are stored with CRLF line endings in the index
  (`git ls-files --eol`); keep them that way.

## Exact starting point for M5

1. Worktree `m4-work` (`git worktree list`), branch `feature/windows-m4-network-drive`. Its head is the commit
   "M4: Add network drive results and handover", on top of 89c7cde (the verified code). That commit changes documents
   only, so the full verify at 89c7cde still stands. The working tree is clean.
2. Nothing on this branch is pushed, and there is no M4 PR. PRs stay drafts until M7; pushing needs the owner's
   "push" (then a draft PR on top of #23 with Auto-fix on).
3. For M5, make a new branch from this commit (name it with the owner, for example `feature/windows-m5-handhelds`) and
   a new worktree if the owner wants one. Don't start M5 work before the owner confirms the phase and its scope.
4. Open for the owner (hand checks from `M4-RESULTS.md` section 4, none yet done): on this PC, the dialog at each size,
   100–200% scaling, keyboard order, NVDA, all themes and over a playing video; Remember password in Edit and sign in
   again; reconnect at start; long-path videos (and smoothing on one); item 4's play from a switched-off drive. On a real
   NAS: add, Keep, Replace (including keeping the old name and the taken-name message), Remove, other addresses, guest,
   and a NAS that falls back to guest. On the OneXPlayer 3: the dialog and Network shares by touch, reconnect after
   sleep, long-path videos. Any code change after 89c7cde needs a new full verify.

## Start prompt for the next session (M5)

> Phase: M5 handhelds. Read CLAUDE.md, docs/PRODUCTION_PROGRESS.md and windows/docs/modernise/prompts/05-M5-handhelds.md.
> Continue this phase only, following "How each phase runs" and "Exact starting point" in PRODUCTION_PROGRESS.md.
