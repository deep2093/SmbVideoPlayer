# SkyWing Windows: production progress and handover

Updated 2026-12-04, at the end of M5 Part 1 (the touch keyboard). Windows app only (`windows/`); the Android app
(`app/`) is not covered here. Earlier milestone results: `windows/docs/modernise/M0-RESULTS.md` to `M2-RESULTS.md`,
`M4-RESULTS.md` and `M5-RESULTS.md` (Part 1 so far). The milestone order, brief and prompts: `windows/docs/modernise/`.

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
| M4 network drives | `04-M4-network-drive.md` | done; owner tested it 2026-12-03; draft PR #24; see `M4-RESULTS.md` |
| M5 handhelds | `05-M5-handhelds.md` | in progress, OneXPlayer 3 only: Part 1 (touch keyboard) done; Part 2 (game controller) next, then Part 3 (low-end PCs); see `M5-RESULTS.md` |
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
| M4 network drives | `feature/windows-m4-network-drive` | #24 | draft, head 6c87a43 | full PASS 1173/0/0 at 89c7cde (2026-12-02); `M4-RESULTS.md` |
| M5 handhelds, Part 1 | `feature/windows-m5-handhelds` | none yet (not pushed) | local, on top of M4 (6c87a43) | full PASS 1239/0/0 at 398ac7e (2026-12-04); hand-check fixes 11d6b23 focused PASS 222/0/0 (2026-12-06) and 05fd9e0 focused PASS 224/0/0 (2026-12-07); `M5-RESULTS.md` |

## This phase: M5 handhelds, Part 1 (the touch keyboard) done

Scope agreed with the owner (2026-12-03):

- **Part 1:** the touch keyboard.
- **Part 2:** the game controller, and typing with it.
- **Part 3:** low-end PCs instead of handhelds.
  - Full / Balanced / Light from the hardware, the power state and measured smoothness.
  - Settings › Performance with Automatic / Light / Full and a reason line; Light only makes things cheaper.
  - One rule replaces `thumbnailWorkers` / `MotionQuality.startFor` / `PictureMemory`.
  - EcoQoS while minimised and idle, never while playing.
  - The level and its reason go in the playback report; smoothing turns off below 30% battery.

Player gestures stay in M6.

Part 1 documents: design `docs/superpowers/specs/2026-12-04-m5-touch-keyboard-design.md` (b45468d), plan
`docs/superpowers/plans/2026-12-04-m5-touch-keyboard.md` (cc99509), report `windows/docs/modernise/M5-RESULTS.md`
(what changed, tests, 13 hand checks, 25 decisions, 9 deferred minors).

- **When it opens** (owner: "option 2"):
  - A finger or pen tap on a text box opens Windows' touch keyboard.
  - A mouse click opens it only on a handheld: touch, tablet posture, and a controller or a screen under 10 inches.
  - Keys never open it.
  - Settings › Touch and controller › Show touch keyboard: Automatic / Always / Never.
- **How it opens** (approach B, from the OneXPlayer check):
  1. `TryShow` first, confirmed only by the keyboard's position.
  2. A guarded `ITipInvocation` toggle as the backup.
  3. The way that worked is remembered.
  SkyWing only closes a keyboard it opened. All Windows calls run on one thread of its own.
- **Closes** 150 ms after the last box loses the cursor, when its window or dialog closes, is minimised or loses the
  focus, on an Enter that searches or submits, and at exit.
- **Boxes stay visible:**
  - A box under the floating keyboard scrolls above it.
  - A docked keyboard gives the page room.
  - In-window dialogs move up; the Add drive and Change cover windows move up, shrink below their minimum if needed, and
    go back.
- **Enter in every box** (Search, Next, Done). Password boxes tell Windows they hold a password.
- **Tests:** full verify PASS at 398ac7e (2026-12-04, 25 min), 1239 tests, 0 failed, 0 skipped, 140 classes; isolation
  clean. Before it, a whole-branch review (0 critical, 6 important) and one fix wave (5d763e3..398ac7e), each fix with
  a test that failed first.
- **Hand checks open** (none done yet; `M5-RESULTS.md` section 4): every box by finger on the OneXPlayer 3, Add drive
  above the keyboard and back, Show password, password suggestions, the first tap after a reboot, Always and Never,
  closing SkyWing with its keyboard open, the log's "documented"/"backup" line; on the laptop, the mouse and keys never
  open it.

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

- **M5 Part 1:** 9 small points are listed in `M5-RESULTS.md` section 8 (none blocks the part). The worst: the
  page room for a docked keyboard redraws the page shell on each frame of its 200 ms animation, and dialog windows
  don't track the input in use themselves.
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

## Context for the next part: M5 Part 2, the game controller

- **Brief:**
  - `windows/docs/modernise/prompts/05-M5-handhelds.md`;
  - in `windows/docs/modernise/SkyWing-PC-modernise-plan.md`: sections 8.1–8.3 and 6.6, and findings B14 and B26;
  - the scope above.

  Two lines of the M5 prompt are out of date: the branch is `feature/windows-m5-handhelds` (made from M4, not
  `feature/windows-modern-pc`), and handheld checks run on the OneXPlayer 3 only.
- **Part 2 is the game controller and typing with it.** Its settings go on the Settings page "Touch and controller",
  which Part 1 made. Part 1's spec (section 9) names an on-screen keyboard of SkyWing's own as the last fallback, if
  Windows' backup ever stops working. Discuss Part 2's scope with the owner before building (owner rule); Part 3 comes
  after it.
- **What Part 1 gives Part 2:**
  - `platform/WindowsHandheld.read()` already says whether an XInput controller is connected.
  - `FocusCause` has KEY / FINGER / MOUSE; a controller would be a new cause.
  - `SkyField`'s `EnterAction` (Search / Next / Done) is how a box says what its "confirm" does.
- **Practical notes:**
  - Never run two Gradle runs in one worktree at once.
  - A fresh worktree has no staged libmpv: copy the pinned one into `windows/build/native-resources/windows` and check its
    hash before the full verify. This worktree and `m4-work` have it. See `TESTING-POLICY.md` and
    `FULLSCREEN-REGRESSION.md`.
  - Some files are stored with CRLF line endings in the index (`git ls-files --eol`); keep them that way.
  - **Two `verify.ps1` quirks:**
    1. A focused run with `-Base` set before a commit that deleted test classes still maps those classes and says FAIL;
       the full run is binding then.
    2. A change to `network/*.kt` also runs `SmbLoopbackTest`, with its owner-approved loopback actions: one failed
       sign-in as `test-user`, one guest sign-in, and one temporary Credential Manager entry for
       `skywing-m4-test.invalid`, deleted again.

## Exact starting point for M5 Part 2

1. **Where:** worktree `.claude/worktrees/m5-handhelds-076899` (`git worktree list`), branch
   `feature/windows-m5-handhelds`, made from the M4 branch at 6c87a43. Its head is the commit
   "M5: Part 1 second hand-check fix results", on top of 05fd9e0 (the second hand-check fix). The full verify ran at
   398ac7e (1239 tests, 0 failed, 0 skipped); 05fd9e0 has a focused PASS (224 tests, 0 failed, 0 skipped, 2026-12-07),
   so a full verify is due before "push". The working tree is clean.
2. **Nothing on this branch is pushed**, and there is no M5 PR. PRs stay drafts until M7. Pushing needs the owner's
   "push"; then open a draft PR on top of #24 (`feature/windows-m4-network-drive`) with Auto-fix on.
3. **Part 1 hand check** (`windows/docs/modernise/M5-RESULTS.md` sections 4 and 9): the owner checked every item on
   the OneXPlayer 3 with the local test build 0.1.131 on 2026-12-06. All passed except the first tap (Windows hid the
   keyboard right after it opened), fixed in 11d6b23 (reopen once). 0.1.132 kept it open, but the window jumped 2–3
   times per tap (docked keyboard: Windows resizes the window at each show and hide); 05fd9e0 reopens the other way
   and keeps it. Open: the owner checks 0.1.133 (`m5-part1-acceptance/` in the workspace). Test builds are local MSIs with `GITHUB_RUN_NUMBER` above the last
   one; a later CI build with the same number can't install over them.
4. **Open for the owner, M4** (hand checks from `M4-RESULTS.md` section 4, none done yet):
   - on this PC: the dialog at each size, 100–200% scaling, keyboard order, NVDA, all themes and over a playing video;
     Remember password in Edit and sign in again; reconnect at start; long-path videos (and smoothing on one); item 4's
     play from a switched-off drive;
   - on a real NAS: add, Keep, Replace (including keeping the old name and the taken-name message), Remove, other
     addresses, guest, and a NAS that falls back to guest;
   - on the OneXPlayer 3: the dialog and Network shares by touch, reconnect after sleep, long-path videos.
5. **Don't start Part 2 before the owner confirms it and its scope.** Any code change after 05fd9e0 needs a new focused
   verify, and the branch a full verify before "push".

## Start prompt for the next session (M5 Part 2)

> Phase: M5 handhelds, Part 2 (game controller). Read CLAUDE.md, docs/PRODUCTION_PROGRESS.md,
> windows/docs/modernise/prompts/05-M5-handhelds.md and windows/docs/modernise/M5-RESULTS.md. Work in the worktree
> `.claude/worktrees/m5-handhelds-076899` on `feature/windows-m5-handhelds`. Continue Part 2 only, following
> "How each phase runs" and "Exact starting point for M5 Part 2" in PRODUCTION_PROGRESS.md. Confirm Part 2's scope
> with the owner before building.
