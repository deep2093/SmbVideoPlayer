# M4 results: network drives

This is the report for M4 (`prompts/04-M4-network-drive.md`, plan section 7). It says what changed, what was tested and
how, what wasn't, and what the owner should check by hand on each machine. It also lists every decision made during the
build on the owner's behalf, and every small point that waits for later. Keep real addresses, host names, user paths and
media names out of this file: the repository is public. Examples use `192.0.2.x`, `.invalid` names and `test-user`.

Links: design `docs/superpowers/specs/2026-12-02-m4-add-network-drive-design.md` (6412bd2), plan
`docs/superpowers/plans/2026-12-02-m4-add-network-drive.md` (2114855), earlier prep `M4-PREP.md`, handover
`docs/PRODUCTION_PROGRESS.md`. Nothing is pushed. The PRs stay drafts until M7.

## Report

### 1. What changed

**The Add network drive dialog.** A new dialog replaces the old row of three fields. It has four steps.
- **Where.** Type the drive's address (`\\server\share`, `smb://server/share`, a name or a number), or press "Find
  drives". Other addresses for the same server can be added here.
- **Sign in.** Windows sign-in, Guest, or Username and password (with an optional domain). "Show password" and
  "Remember password" are boxes. "Check connection" tells you the first thing that fails, in plain words, and has
  "Copy report".
- **Choose share.** The server's shares are listed. Pick one, and the name of the drive.
- **New or replace.** If the share is already a saved drive, SkyWing says so and opens that drive. If the new drive
  looks like an old one at another address, you choose **Replace** (the old drive and all its data are removed first,
  after a confirmation that counts what goes) or **Keep both** (add it as another drive). A name that is already taken
  is refused with "Choose another name", except when Replace reuses the old drive's own name.

**Network shares page.** Saved drives with Open, Edit and Remove; "Found on this PC" lists mapped drive letters with
"Add Y:" (the dialog opens at Choose share). Each drive shows a status line after a check or a reconnect.

**Remove, Replace and Edit.** Remove forgets one drive and never touches another: one job (`DriveForget`) removes its
history, watched marks, pictures, lengths, folder and page entries, hand-filed videos and artwork, and signs the drive
out. It stops at the first thing it can't read, and says so. Edit opens the dialog at Sign in (the name and Other
addresses can change). Unticking "Remember password" in Edit, or when signing in again, forgets SkyWing's saved
password for that server. The box starts as it is saved.

**Check connection.** Names the first thing that fails: this PC's network, the server's address, port 445 on each
address, the sign-in, the share list. It reads the right adapter (not Hyper-V or WSL switches), says when the PC and
the drive are on different subnets or the network profile is Public, and counts a VPN or TAP adapter as a VPN.

**Reconnect at start, and sign in again.** At start SkyWing makes one background attempt to reconnect each saved
Username and password drive with the password saved in Windows Credential Manager (or Windows' own sign-in).
A drive that needs signing in says so, and Open or Check connection opens the dialog at Sign in. Playing a video from
such a drive says "needs its sign-in" instead of "can't be found".

**Credential Manager.** SkyWing never stores a password itself. A remembered password goes only into Windows Credential
Manager, in entries SkyWing marks as its own. SkyWing never deletes an entry it didn't write, and never cancels a
connection that already existed. Password copies in memory are cleared after use (the text field's own string lives
until garbage collection; see the decisions).

**Long paths.** Videos whose path is longer than 260 characters now scan, play, get pictures and keep their place, on
this PC and on a share (`LongPaths.kt`).

**Item 5 removed.** M4 item 5's moved-drive flows (Change address, the "moved drive" offer, join, `share-moves.json`)
came out in Task 1, replaced by Replace and Keep both. Their code, dialogs and tests are gone.

**M4 items 1–4 (from the handover).**
1. Real LAN addresses in code, tests and docs replaced by documentation example addresses (e489209, 59b91b0), and the
   design board's sample username became `test-user`.
2. The "Found on this PC" plan note committed (d2232e3).
3. The owner's answer on merging: PRs #17–#23 wait for M7; every PR stays a draft.
4. Playing from an SMB drive that can't be found no longer hangs the app (674c3dc): one check off the screen thread
   (`PlayCheck.kt`), "Connecting to drive…" with Cancel after 0.4 s, and the message names the drive.

**Size.** 73 files changed against the plan commit (about 7,850 lines added, 1,800 removed). New code is in
`windows/src/main/kotlin/com/skywing/desktop/network/` (15 files) plus `LongPaths.kt`; five moved-drive files were
deleted. 17 new test classes. `verify.ps1` and `TESTING-POLICY.md` know the new code and tests.

### 2. Tests and results

**Full verify** (binding): `windows\tools\verify.ps1 -Mode full -AllowDesktopFocus` at 89c7cde on 2026-12-02 07:29,
24 minutes. Report: `windows/build/reports/verification/verify-full-20261202-072902.md`.
- Verdict **PASS**: 1173 tests, 0 failed, 0 skipped, 132 classes. Build tool tests: 16 OK.
- `automation.AddDriveAutomationTest` 5/5 (31 s), `automation.SmbLoopbackTest` 4/4, `LongPathTest` 7/7.
- Isolation clean: the real preferences and library cache were unchanged, no new temporary folders, no lingering
  processes, and the installed SkyWing was not running.
- Private memory: grew 49 MB over the player sessions 2 → 4, and 26 MB over the rounds 4 → 12.
- Afterwards no test Credential Manager entry and no loopback connection remained.
- Previous M4 full verify (item 5): PASS 1046/0/0 on 2026-12-01.

**What the tests cover.**
- Unit and screen tests for each part: addresses, error texts, the Windows calls' structure layouts, the connector
  (never owns a pre-existing connection, retries once on 1219, clears passwords), saved drives, forgetting a drive,
  stores, Check connection, the dialog's flow, drive actions, reconnect at start, long paths.
- `SmbLoopbackTest` (opens no window) makes owner-approved actions on this PC: one failed sign-in as `test-user`, one
  guest sign-in, one temporary Credential Manager entry for `skywing-m4-test.invalid`, deleted again. It skips its
  wrong-password case when `\\localhost\IPC$` already exists, so it can't make a second failed sign-in.
- `AddDriveAutomationTest` drives the real app's dialog: names, Cancel, a wrong password reported plainly, the password
  box and Remember behaviour, and the guest answer. On this PC the guest account is off, so the guest test checks that
  Windows' answer is shown in plain words.
- `LongPathTest` and the native classes prove scan, play, pictures and resume on a path of about 306 characters, on a
  disk and on a share (`\\localhost\C$`).

**Plain-suite size by task** (all 0 failed; skips are native and automation tests that need `verify.ps1`): 1003 after
Task 2, 1017, 1025, 1037, 1050, 1064, 1095 after Task 8, 1152 after Task 11, 1173 after the fix wave (71 skipped).

**A failing-first test was written for each behaviour fix** (red then green is logged in the build workspace, which is
not kept). Task 1 was a deletion: its pinning tests pass before and after, by design.

**Final review.** An independent whole-branch review (2114855..565d9e4) found 0 critical, 3 important and 5 minor
problems, plus one minor re-graded to important. One fix wave (F1–F9, 565d9e4..89c7cde, 9 commits) fixed all of them;
a second review found all addressed and nothing new:
- F1: a server keeps the Other addresses of all its saved drives at start and after a forget (the last drive used to
  win).
- F2: unticking Remember password in Edit / sign in again forgets SkyWing's saved password; the box starts as saved.
- F3: forgetting a drive signs out first and deletes the saved drive last; a failed sign-out is a note, not a crash.
- F4: Replace can keep the old drive's name; a taken name is asked about at New or replace.
- F5–F6: the screen reader hears "Replace <name>" alone; the TAP adapter is counted as a VPN.
- F7: `verify.ps1` maps `network/*.kt` and the new tests (15 files were unmapped before).
- F8–F9: unused rule and import removed; `LibrarySyncTest` wording.

**Numbers.** No speed, start-time, scan-time or memory comparison was measured for M4 (no "before → after" table): the
phase adds a dialog and background reconnects, not a playback change, and no speed claim is made. The only measured
numbers are the full verify's above.

### 3. Not tested

- **A real NAS or any real server.** Every sign-in test went to this PC (`\\localhost`). Real servers, their guest
  accounts, SMB signing and SMB1 refusals, wrong codes from a router's USB share, and a NAS that falls back to guest on
  its own were never reached.
- **Keep, Replace and Remove on a real share by automation.** The only loopback share is `\\localhost\C$`; a run would
  scan all of C: into the library. They are covered by `DriveActionsTest`, `DriveForgetTest` and `AddDriveFlowTest`, and
  need the owner's hand checks.
- **Guest sign-in that works.** The guest account is off on this PC (Windows answered 1331).
- **The remembered drive-letter registry read** (for "Add Y:" on a mapped letter) on hardware.
- **Smoothing on a long-path video** (the motion reload path), Show in Explorer and the external `mpv.exe` fallback
  under long paths.
- **Layouts at each window size and 100–200% scaling, keyboard order, a screen reader (NVDA), all themes, and the
  dialog over the playing video.** Automation checks names and flow, not how it looks.
- **The handheld (OneXPlayer 3)** and touch: not run.
- **Drives that drop while a video plays**, and a drive that answers only on the old port 139 (the check asks 445).
- **Hosted CI** can't certify any of the above.

### 4. Hand checks, per machine

All checks need a build of this branch. Say what you see. Use no real names in anything you send back.

**This PC (the laptop).**
1. **Add a drive** with the dialog, once with Windows sign-in and once with Username and password. Look at each of the
   four steps at 100% and 200% scaling and at the smallest window size. Check the keyboard order (Tab, Shift+Tab, Enter,
   Esc), then each of the themes.
2. **The dialog over a playing video.** It opens, closes and doesn't stop the video or break full-screen exit.
3. **A screen reader (NVDA).** Step names, "Drive address", "Find drives", "Other addresses", "Guest (no password)",
   "Username and password", "Show password", "Remember password", "Replace <name>" are each read once, plainly.
4. **Modal close.** With the dialog open the taskbar's Close is ignored (the dialog is modal) and Alt+F4 closes the
   dialog. That is normal Windows behaviour; confirm it feels right.
5. **Check connection** on a good drive, a switched-off drive, a wrong address and a wrong password: each message names
   the first thing that fails. A PC on a Public network profile and a PC on another subnet get the matching advice.
6. **Remember password.** In Edit and in sign in again, the box starts as it is saved (ticked only when SkyWing saved a
   password). Untick it and save: SkyWing's saved password is gone from Windows Credential Manager (look at it there)
   and an entry SkyWing didn't write is still there. Restart SkyWing: the drive asks to sign in again.
7. **Reconnect at start.** Restart SkyWing with a saved Username and password drive: the status shows connected without
   typing. Switch the drive off, restart, and check that the app starts at once and the drive says it didn't answer.
   A drive that needs signing in says so; Open opens the dialog at Sign in.
8. **A drive skipped at start** (Windows sign-in or Guest) says "needs its sign-in" for a genuinely missing file until
   you press Open or Check connection. Confirm it is clear enough.
9. **Long paths** (installed SkyWing): play, thumbnails and resume on a video whose path is over 260 characters, on this
   PC and on a share. Then turn smoothing on for that video and check it starts (the motion reload path is untested).
10. **Item 4 from the handover:** play from a switched-off drive (a card, Continue watching, Next in full screen) and
    see the message name the drive; press Cancel or Esc on "Connecting to drive…"; then check that keyboard shortcuts,
    full-screen exit and Alt+Tab still work.

**A real NAS (the owner's, read-only; nothing is ever written to it).**
1. **Add the drive** with Username and password. Choose share lists the NAS's shares. Add it, then Open it.
2. **Keep.** Add the same share at a second address and choose "Keep both": two drives, each with its own videos.
3. **Replace.** Add the same share at a new address and choose Replace: the confirmation counts what goes; after it the
   old drive and its data are gone and the new drive has the videos. Then Replace again keeping the same name: the
   dialog doesn't refuse the name, the library shows the new drive's videos, and nothing from the old drive returns.
   Try "Keep both" with a name already taken: it asks for another name at New or replace.
4. **Remove** a drive. Another drive on the same NAS keeps its videos, history and sign-in. Removing the last drive on
   a server removes SkyWing's saved password for it.
5. **A NAS that falls back to guest** may accept the no-password reconnect at start. A video can then say "can't be
   found" instead of "needs its sign-in". Check what yours says.
6. **Other addresses.** Give a server a second address; add a second drive on the same server with none. After a
   restart both drives still try the second address when the first doesn't answer.
7. **Guest** works on a NAS that allows it, and is answered plainly when Windows blocks it (error 1272). A router's USB
   share (SMB signing or SMB1) says something understandable. Tell me the code if it shows "(error N)".
8. **Sign out and back in** to Windows: Remove can't cancel connections made in an earlier run (see the decisions), so a
   conflict message at most clears after a Windows sign-out.

**OneXPlayer 3 (handheld).**
1. The dialog and the Network shares page with a finger and with the on-screen keyboard: every text box brings the
   keyboard up and stays visible (the full touch-keyboard work is M5).
2. The dialog at the handheld's window size and scaling; Cancel and Back reachable by touch; scrolling the share list
   by finger.
3. Reconnect at start, and a saved drive after the handheld wakes from sleep or changes Wi-Fi network.
4. Long-path videos play and keep their place on the handheld's own disk and on a share.
5. Remove, Replace and Edit by touch.

### 5. Commits

Branch `feature/windows-m4-network-drive`. Items 1–5 are earlier on the branch; the plan's tasks are below.

| Work | Commits |
|---|---|
| M4 items 1–4 | e489209, 59b91b0, d2232e3, c0dc94a, 674c3dc, e359877 |
| Item 5 (moved drives; removed by Task 1) | 00bcdd6 plan, 6771356 .. aaae7e8 |
| Design | 6412bd2 |
| Plan | 2114855 |
| Task 1: item 5's moved-drive flows come out | 2114855..f3a4d49 |
| Task 2: stores forget a drive's paths | f3a4d49..8818f23 |
| Task 3: one job forgets a drive | 8818f23..5aaf9c9 |
| Task 4: drive addresses and plain messages | 5aaf9c9..922241b |
| Task 5: sign in through Windows, passwords in Credential Manager | 922241b..3d97ff4 |
| Task 6: saved drives keep their sign-in kind | 3d97ff4..4150943 |
| Task 7: Check connection | 4150943..162e2eb |
| Task 8: the Add network drive dialog | 162e2eb..35eeb6b |
| Task 9: the Network shares page and Remove | 35eeb6b..55713a1 |
| Task 10: reconnect at start, sign in again | 55713a1..b2cf6dd |
| Task 11: long paths | b2cf6dd..ebfbc4a |
| Task 12a: the dialog's automation test | ebfbc4a..565d9e4 |
| Fix wave F1–F9 (final review) | 565d9e4..89c7cde |
| Results and handover (this documents commit) | the commit after 89c7cde, "M4: Add network drive results and handover" |

### 6. Risks

- **Only this PC was tried.** The sign-in code is proven against `\\localhost` and by unit tests. A NAS can answer in
  ways this PC never did (guest fallback, SMB signing, odd error codes). The first real NAS run may show a message that
  needs rewording.
- **The Windows calls are called through JNA with layouts taken from Microsoft's pages** (no Windows SDK headers here);
  a test pins each layout, but only real servers prove them.
- **Credential Manager.** SkyWing writes and deletes only its own marked entries. A delete that Windows refuses is shown
  as a note, never a crash.
- **Replace and Remove delete the drive's data from SkyWing** (never from the drive). Both ask first and count what
  goes. A bug in the counting or the confirmation is the highest-impact risk; hand-check them.
- **Screen-thread file work.** `Organizer.forgetDrive` reads and writes `folders.bin` on the screen thread, like every
  existing folder edit. A very large folder list could pause for a moment during Remove or Replace.
- **Connections last until Windows signs out.** A connection SkyWing made in an earlier run, or one left by a Cancel,
  stays until sign-out. A 1219 conflict from such a connection clears only then.
- **The dialog's long files.** `AddDriveFlow.kt` and `AddDriveDialog.kt` are about 500 lines each.
- **Tool notes for the owner.**
  - (a) A focused `verify.ps1` run with `-Base` set before a commit that deleted test classes still maps those deleted
    classes and reports them as "did not run", so it says FAIL although every existing test passed. The full run is
    binding then.
  - (b) Since the fix wave, a focused run after a change to `network/*.kt` also runs `SmbLoopbackTest`, which makes the
    owner-approved loopback actions: one failed sign-in as `test-user`, one guest sign-in, one temporary Credential
    Manager entry for `skywing-m4-test.invalid`, deleted again.

### 7. Decisions made during the build

Each was made for the owner, in the order of the build, with its cost if it was wrong. "R" numbers are the build's
own labels.

Before the build
1. **R1.** `ArtworkRepository.clearUnder(root)` is a `suspend` function, because clearing keys already is. Cost if
   wrong: a blocking wrapper on the caller's thread.
2. **R2.** Task 2 also adds `Organizer.forgetDrive(root)` and `LibraryViews.forgetDrive(root)`, so the live folder and
   page objects don't save a forgotten drive back. Cost if wrong: an extra small method each.
3. **R3.** Tests that take the desktop (`-AllowDesktopFocus`, `*AutomationTest`, `*NativeTest`, the native parts of
   `LongPathTest`) are run by the controller after telling the owner; helpers run plain Gradle classes and
   `SmbLoopbackTest` with its switch. Cost if wrong: slower tasks, no risk.
4. **R4.** Task 1's pinning tests pass before the removal, by design (a deletion has no failing-first test). Cost if
   wrong: none.
5. **R5.** Two failed sign-ins as `test-user` (Task 5's loopback test, Task 12's automation) fall within the owner's
   "yes you can do it harmless things"; `test-user` isn't an account here, so nothing can lock. Cost if wrong: two
   failed-logon events in the PC's security log.

Task 2 (stores)
6. Dropping a drive also drops hand-filed videos under it from Custom and Virtual folders (spec 5.4). Cost if wrong:
   none; stale rows would otherwise stay.
7. **R2 amended.** `Organizer.forgetDrive` writes nothing unless its start-up data came from a good read. Cost if
   wrong: a drive can't be forgotten until SkyWing restarts with a readable `folders.bin`.

Task 3 (forget a drive)
8. **R6.** Forgetting a drive also clears the artwork of match folders on it (spec 5.4); two extra constructor
   parameters. Cost if wrong: those two parameters.
9. **R7.** The folder and page steps are `suspend` and run on the screen thread, because those objects change screen
   state unlocked. Cost if wrong: none.
10. The host's other addresses are cleared only when no remaining saved drive uses that host; otherwise the remaining
    drives' addresses are registered again. Cost if wrong: none.
11. R6's order stands (match covers cleared after the folders step succeeds), because clearing first would strip covers
    from folders that stay when the folder store is unreadable. Cost if wrong: an orphan cover file after a crash
    between the steps.

Task 5 (sign in)
12. **R8.** A Guest sign-in passes user "guest" and an empty password; a Windows sign-in passes none. Cost if wrong: a
    NAS whose guest account has another name needs "Username and password".
13. **R9.** `SmbLoopbackTest` is gated on `SKYWING_TEST_AUTOMATION=true` (`verify.ps1` sets it); it opens no window.
    Cost if wrong: none.
14. The wrong-password loopback test skips when `\\localhost\IPC$` exists, so it can't make a second failed sign-in
    (the owner approved one). Cost if wrong: none.

Task 6, 7
15. **R10.** The saved-drive store takes a preferences node name (default the real one) so tests use a unique node.
    Cost if wrong: none.
16. **R11.** One "Port 445 on <address>" step per address, all probed; the check stops only when no address answers;
    sign-in and shares use the first that answered. Cost if wrong: none.
17. **R12.** The different-subnet advice applies only when the drive's address is an IPv4 number and the PC's IPv4 and
    prefix are known. Cost if wrong: a name on another subnet gets the general no-answer advice.
18. **R13.** `ConnectionCheck` passes the answering address to its sign-in and share lambdas. Cost if wrong: none.
19. `currentNetwork(target)` picks the adapter Windows routes to the target, else the default-route adapter, else the
    first non-virtual one (fixes false "different networks" on Hyper-V/WSL PCs). Cost if wrong: none.

Task 8 (dialog)
20. **R14.** The dialog hands the wiring an `AddDriveRequest` (drive, sign-in, replace choice) and calls
    `onOpen`/`onEdit` when the share is already a drive. Cost if wrong: none.
21. **R15.** The dialog can start at Where, Choose share ("Add Y:") or Sign in (Edit, sign in again); Edit shows the
    main address read-only, Other addresses and the name editable, and a "Save" button. Cost if wrong: the wiring
    adjusts.
22. **R16.** Taken-name text: "There's already a drive called <name>. Choose another name." Cost if wrong: a copy
    change.
23. "its 1 video" stays singular in the confirmation. Cost if wrong: one word.
24. The start-up lookup moved from `init` to `start()` called by `LaunchedEffect`, so building the state never launches
    work. Cost if wrong: none.

Task 9 (page and Remove)
25. **R17.** `DriveActions.edit(old, request)` added (rename, replace the profile, change the sign-in for every drive
    on that server); message "<name> was saved." Cost if wrong: copy or wiring.
26. **R18.** Credential targets for a server (host, saved alternate address, other addresses) are collected before the
    forget clears them; sign-out forgets SkyWing-marked entries for all of them and cancels SkyWing's own `IPC$`
    connection when the server sign-in isn't kept. Cost if wrong: none.
27. **R19.** Exceptions from the forget, the connector and the scan become the page message, never a crash. Cost if
    wrong: none.
28. `FilesScreen`'s `updateShare` parameter and Main's `sync.refresh` argument were removed instead of re-documented,
    since nothing used them after item 5. Cost if wrong: re-add one parameter.
29. `Organizer.forgetDrive` runs on the main dispatcher and so reads and writes `folders.bin` on the screen thread, as
    every existing folder edit does. Cost if wrong: a short pause on a slow disk (restated in the final review).
30. "Same server" means the main host or an Other address, everywhere in `DriveActions`; sign-out never deletes or
    cancels a target a remaining drive uses; Edit touches credentials only when the sign-in changes, then for every
    drive on that server. Cost if wrong: none.
31. The busy gate and the "running" text live as long as the app, and the page re-reads drives after a change, so a
    running sync doesn't bring a drive back. Cost if wrong: none.
32. A saved drive with no share in its address, or one of two saved drives on one share, is removed or replaced as a
    saved entry only (no data forgotten). Cost if wrong: its videos stay in the library until the share's last drive is
    removed.
33. Edit skips the library rename for a drive that owns no share data, so a rename can't rename another drive's
    videos. Cost if wrong: none.
34. The focused FAIL after Task 9 was the tool mapping deleted files to deleted test classes, not a test failure; the
    full run is binding. Cost if wrong: none.

Task 10 (reconnect and sign in again)
35. Check connection that fails at Sign in with a wrong or missing credential also opens the dialog at Sign in. Cost
    if wrong: none.
36. Check connection opens Sign in for any sign-in kind; Open only for Username and password drives. Cost if wrong:
    one line in `checkDrive`.
37. A drive never checked or reconnected (skipped at start, Guest or Windows sign-in) shows no status line. Cost if
    wrong: a copy change.

Task 11 (long paths), Task 12
38. **R3b.** The Task 11 helper ran the native long-path tests itself (they open a player window), because the owner
    had been told they would run unattended. Cost if wrong: none.
39. **R20.** Task 12 was split: 12a (the dialog's automation test, run once and committed), then the final review and
    one fix wave, then the full verify, then this report, so the report records the final code's results. Cost if
    wrong: none.
40. **R21.** The guest automation test asserts Windows' answer is shown plainly (the guest account is off on this PC);
    it is named `aGuestSignInToThisPcIsAnsweredPlainly`. Cost if wrong: on a PC with guest on, the test must accept
    Choose share too.
41. **R3c.** The 12a helper ran `AddDriveAutomationTest` itself through `verify.ps1 -Mode focused -Paths <test file>
    -AllowDesktopFocus`. Cost if wrong: none.
42. Up to two more runs of `AddDriveAutomationTest` were allowed (each makes one failed `test-user` sign-in and one
    guest attempt). Cost if wrong: a few more failed-logon events.
43. A possible close hang (SkyWing not exiting after a close request with the dialog open) was investigated before the
    review by a more capable helper with systematic debugging, because close and shutdown are release-blocking. Cost
    if wrong: time. Outcome: it was the modal dialog ignoring the taskbar's Close (see the hand checks).

Final review and fix wave
44. "Replace can't keep the old drive's name" was re-graded from Minor to Important: Replace's main use is the same
    share at a new address, and the name check refused it. Cost if wrong: one more dialog rule to hand-check.
45. Seven cheap deferred minors went into the same fix wave (the TAP match, "Replace <name>" for screen readers,
    `verify.ps1` mapping of `network/*.kt`, the unused `replaceChoices` and import, the `LibrarySyncTest` wording).
    Cost if wrong: a slightly larger fix diff.
46. Spec 5.2's "a This PC folder on a mapped drive letter becomes that whole share" is **not built**: the plan never
    scheduled it, This PC refuses such a folder with guidance, and "Add Y:" gives the same result. Cost if wrong: one
    small task later (`LocalFolderLibrary.kt:173`).
47. Keep and Replace are not automated: the only loopback share is `\\localhost\C$`, and a run would scan all of C:
    into the library. Cost if wrong: a Keep or Replace wiring fault found only by hand.
48. `Organizer.forgetDrive` on the screen thread stands (a small local file, like every folder edit). Cost if wrong: a
    brief hitch with a very large folder list.
49. Connections SkyWing made in an earlier run aren't its own after a restart, so Remove can't cancel them; a 1219
    stays until Windows signs out. Cost if wrong: one more sign-out in a rare case.
50. Cancel in the dialog leaves its signed-in session connection until Windows signs out (spec 5.3; no credential is
    stored). Cost if wrong: an idle session to the NAS until sign-out.
51. The typed password string in the Compose text field lives until garbage collection; every `CharArray` copy is
    cleared. Cost if wrong: a password in process memory a little longer.
52. With "Remember password" off, a Username and password drive gets one Windows sign-in attempt at each start (spec
    5.3). Cost if wrong: one failed-logon event per start.
53. Background thumbnail or length work, or a video started from the drive during a forget, may leave an invisible
    orphan picture, length or history record. Cost if wrong: a few stray small files.
54. `FolderPrefs.tallPages` and a Virtual folder's renames and hidden items aren't cleaned by a forget: they belong to
    the user's own folders. Cost if wrong: a few unused keys.
55. The "sign in again" dialog is titled "Edit network drive" for now. Cost if wrong: a title change.
56. `DriveForgetTest` uses the production preferences node under Gradle's isolated preferences, the repo's convention.
    Cost if wrong: none while Gradle isolates preferences.
57. (Fix wave, F4) When New or replace follows Choose share, the taken-name check runs there; Edit and a first drive
    still check at Choose share. Cost if wrong: the user learns the name is taken one step later.
58. (Fix wave, F4) A Replace that reuses the old name gives the new drive a fresh library source id (for example
    "SMB:usb (2)"), and the old ids are passed as retired so a running sync can't put old videos back. Cost if wrong:
    code that derives the source id from the name wouldn't find the new drive's videos.
59. (Fix wave, F4) Replace also clears the old drive's row status, and `DriveActions.add` refuses a taken name itself.
    Cost if wrong: none.
60. (Fix wave, F3) The same order fix applies to `DriveActions.forgetEntry`: sign out first; a failed sign-out is the
    page note. Cost if wrong: none.
61. (Fix wave, F7) `SmbLoopbackTest` joins the focused SMB area (and a `TESTING-POLICY.md` row), so a focused run after
    a network change makes the owner-approved loopback actions; `DriveStoresTest` and `MappedDrivesTest` were mapped
    too. Cost if wrong: a few failed-logon events per focused network run.

### 8. Deferred minors

Small points that wait for later (91). Each is one line; the file and line are as the review saw them.

Task 1
1. `FilesScreen.kt:56,58`: the notes on `updateShare` and `onHistoryChanged` still mention moves and joins. (Fixed in
   Task 9 when the parameters came out.)
2. `LibrarySyncTest.kt:11`: the class note still said "after a share moved or was joined". (Fixed in the fix wave.)
3. `NetworkSources` took `updateShare` and `onHistoryChanged` unused until Task 9.

Task 2
4. `ThumbnailStore.forget` can't evict decoded pictures from `CardPictures.memory`; they go at restart and are
   unreachable once the videos are gone.
5. `Organizer.forgetDrive` rewrites both files, and clears `problem`, even when nothing is on the drive
   (`FolderOrganizer.kt:524`).
6. `FolderOrganizerStore.read()` uses `Files.exists` (`:333`, `:371`); `Files.notExists` would treat "can't tell" as
   can't-read.
7. `clearUnder` hard-codes the "video:" and "original:" prefixes instead of `ArtworkKeys.scopeOf`
   (`ArtworkRepository.kt:175-182`).
8. `thumbnailsDeleteTheirPictures` doesn't check that failure notes are forgotten (`DriveStoresTest.kt:163-176`).

Task 3
9. The profile was deleted before sign-out (`DriveForget.kt:77-79`). (Fixed in the fix wave, F3.)
10. `DriveForgetTest` uses the production node `smb-share-profiles`; isolated only under Gradle (also decision 56).
11. Coverage gaps: `blockedBy` via another address or a mapped letter, a case-insensitive host keep, saved-drive match
    variants.
12. The drive predicate is repeated at `DriveForget.kt:55` and `:68`.
13. With two or more remaining drives on one host, each register overwrites the last (`DriveForget.kt:58`). (Fixed in
    the fix wave, F1.)
14. A null host (a non-UNC root) matches any non-UNC saved drive in the remaining-host filter (`DriveForget.kt:52`).

Task 4
15. The address reader accepts mixed separators and ports in the host (`\192.0.2.10/Videos`, `smb://host\share`,
    `\host:445\share`) and refuses IPv6 (`DriveAddress.kt:37-42`); they fail later as "Can't find the drive".
16. `\host\share` with an empty segment becomes host-only (`DriveAddress.kt:44`).
17. `DriveAddressTest` has a trivial null assert (`:150`) and no `smb://host/share/folder` or two-level folder case.

Task 5
18. `NetShareEnum` answer 234 (more data) is treated as a failure, with no resume loop (`SmbApi.kt:194-197`).
19. `SmbLoopbackTest` prints this PC's connection names when a set comparison fails (`:46`, `:85`); compare with a
    counts-only message.
20. The loopback "marked" check goes through `rememberedSignIn`, not the independent `CredentialProbe` (`:69`).
21. `remember` leaves earlier marked entries when a later target's write fails, with no rollback
    (`SmbConnector.kt:121-124`); the page handles the failure.
22. A `cancelOwn` race can drop a live own connection from the set (the safe direction) (`SmbConnector.kt:79-84`).
23. The 1219 path retries even when nothing was cancelled (`SmbConnector.kt:56-60`).
24. Unit gaps: a failed cancel keeps the name; the `remember` throw paths; failures collected in `forget`.
25. The loopback skip checks only `\\localhost\IPC$`; another `\\localhost\` share under a different account would
    still cause a 1219 and one retry.

Task 6
26. An unused `java.util.Locale` import in `SavedDrives.kt:5`. (Fixed in the fix wave.)
27. `WindowsShareProfileStore.save` replaces by name without trimming, while `nameTaken` trims (`:96`).
28. No tests for `renameSource` on an unreadable index, adoption skipped through another address, or a mapped-letter
    SMB source not adopted.
29. `adoptLibraryDrives` takes a source's share root from its first entry only.

Task 7
30. `currentNetwork` failing as a whole gives no IPv4, so the check says "This PC isn't on a network" although it
    doesn't know (`:164-166`).
31. The PowerShell process isn't destroyed and the interrupt flag isn't restored on `InterruptedException`; streams
    aren't closed (`:169-186`).
32. A cmdlet error text with exit code 0 reads as "not Public" (`:173`).
33. "Public" is true if any connected profile is Public, not the chosen adapter's (`:182`).
34. The DNS lookup before the 445 probe has no timeout, and N addresses are probed one after another (N × 2.5 s)
    (`:127-135`).
35. An IPv6 literal is treated as a name for the Public advice (`:95`).
36. Coverage gaps: timeout and kill, subnet edge prefixes, same-subnet no answer with Public, kind detection; the
    sign-in and share lambdas can throw unguarded in `run`.
37. The VPN name pattern `\btap\b` in a normal string compiled to backspaces, so a bare "TAP" never matched
    (`ConnectionCheck.kt:93`). (Fixed in the fix wave, F5/F6.)
38. A non-`SmbFailure` share-listing failure shows its raw message in the report, and no test shows it carries no
    credentials.
39. A route that points at a virtual adapter still picks it (kind "network"), per decision 19.

Task 8
40. Find drives waits for `currentNetwork()` including `Get-NetConnectionProfile` (up to 5 s) before probing, though
    only IPv4 and prefix are needed.
41. `AddDriveFlow.kt` and `AddDriveDialog.kt` are about 500 lines each.
42. The password string stays in state after hand-over, and `request()` is public and makes uncleared copies
    (`AddDriveFlow.kt:173`, `:358`, `:343`).
43. After Back and a new address, the old saved user, domain and sign-in note stay until the lookup returns, so a
    sign-in to the new host could go with no credentials (`:448-474`, `:232`).
44. The "Replace <name>" row merges its detail line into the name (`AddDriveDialog.kt:422-440`); the test matcher checks
    the first text only. (Fixed in the fix wave, F5.)
45. `step` and `report` are publicly settable (`AddDriveFlow.kt:158`, `:180`).
46. Raw exception messages reach the user (`:509`, `:436`).
47. A hand-made `DangerButton` has no hover or pressed state instead of a `SkyButton` danger variant; the contrast of
    the base colour on the danger colour is unverified (`DriveConfirmDialog.kt:91-101`).
48. `AddDriveFlow.kt` is 523 lines with a state class of about 390 lines; `AddDriveDialog.kt` is 506 lines.
49. A detached note above `TestScope.state` in `AddDriveFlowTest`.
50. A sign-in already inside `WNetAddConnection2W` when the dialog closes still leaves SkyWing's own connection until
    Windows signs out (the blocking call can't be interrupted).

Task 9
51. Replace checks the new address only after forgetting the old drive (`DriveActions.kt:45-49`); unreachable through
    the dialog.
52. Rename says "<name> was saved." even when `renameSource` returned false (`DriveActions.kt:152`).
53. `act` and the opened-drive Add/Update library have `try/finally` without a last-resort catch (`FilesScreen.kt:423`,
    about `:587`).
54. Unreadable saved drives show "No network drives yet…" (`FilesScreen.kt:319-322`).
55. Wording: "…one Windows already has below." with an empty Found list; Replace shows "Adding <new>…"; raw store
    exceptions with the old "share profiles" wording; a Credential Manager delete failure is appended as "Windows
    couldn't open the drive (error N)."
56. `WindowsShareProfileStore()` is built in `remember` on the screen thread (`Main.kt:428`).
57. Test gaps: an exception before or after the profile delete in Replace, the scan exception message, `scanDrive`.
58. `FilesScreen.kt:97`: a conditional `remember` creates a second `SmbConnector` in tests.
59. `adoptLibraryDrives` at page start runs outside the busy gate (`FilesScreen.kt:326-329`), a narrow window to re-save
    a drive being forgotten.
60. The confirmation for an entry-only drive still says history, marks and pictures go (`forgetText`,
    `AddDriveFlow.kt:63-65`).
61. `blockedBy` over-refuses for host-only or sibling drives (`DriveActions.kt:74`, `:103`).
62. Open and Check connection are disabled during any app-wide drive change (`FilesScreen.kt:546`).
63. `SavedDrives.replaceChoices` is unused in production. (Removed in the fix wave.)
64. `DriveForget` keeps a removed drive's own-only address entry when another drive on the same main host remains
    (`:75-78`).
65. An Edit that drops an Other address and switches away from Username and password leaves SkyWing's saved entry at
    the dropped address (`DriveActions.kt:144`).

Task 10
66. A failed start reconnect shows red "Not connected", and a drive that doesn't answer gets no status.
67. Main registers each drive's other addresses one by one, so the last drive on a server wins (also Task 3's minor 13).
    (Fixed in the fix wave, F1.)
68. A reconnect writes all statuses at the end and can overwrite a newer Check result (`Main.kt:446-449`).
69. A check or reconnect finishing after its drive is removed or renamed re-adds a stale status and can open Sign in
    for a removed drive (`FilesScreen.kt:529-533`, `:344`, `:394`, `:485`, `:512`).
70. Two calls can race past `showDialog`'s `dialog != null` guard (`FilesScreen.kt:487`).
71. Servers with other addresses are probed twice at start (`Main.kt:442`, `Reconnect.kt:37`).
72. A Username and password drive skipped at start says "needs its sign-in" for a genuinely missing file until Open or
    Check (the lookup-only design). It is a hand check (section 4).
73. `DriveStatus.needsSignIn` is a one-shot signal kept in lasting state (`DriveRows.kt:45`).
74. Test gaps: opening the dialog isn't asserted, `distinctBy` is untested, the case-insensitive `keepStatuses` isn't
    pinned.

Task 11
75. `LongPaths.native` doesn't normalise `.` and `..` before measuring; raw command-line paths of 260 or more with dot
    segments now fail (`Main.kt:142`, `SingleInstance.kt:110`).
76. No unit tests for a 260+ relative path, a URL, a forward-slash path, or a `\\.\` path falling through.
77. The motion reload and the smoothing path check under long paths are untested (`EmbeddedMpv.kt:388`, `:535`); a hand
    check.
78. `aLongPathKeepsItsPosition` simulates resume with `seekAbsolute` instead of the app's resume path.

Task 12a
79. The shared runner's close goes to every window at once; any test closing SkyWing with a modal dialog open hits the
    same effect.
80. One 500 ms pause remains after typing into the hidden password field, and the guest answer isn't recorded.
81. `verify.ps1`'s SMB area pattern (`:102`) missed `network/*.kt`, so changes to the dialog code never selected
    `AddDriveAutomationTest`. (Fixed in the fix wave, F7.)
82. A dead assertion (`:229`); `app.close()` after `close(keepData=true)` relies on being safe to repeat (`:190`); the
    guest test leaves a localhost connection if it fails on Choose share; `assertEquals` on real preferences prints
    whole strings (`:158`, `:195`); "(error N)" accepted as plain hides a missing `SmbErrors` entry.
83. A failure while the made-up password is shown would put it in the runner's diagnostics under
    `build/reports/automation` (a test value, a local file).
84. If the untick or retry waits time out while the password is shown, the diagnostics' tree dump would hold the
    made-up test password (`SkyWingTestApp.kt:198`, `:219-227`; `AddDriveAutomationTest.kt:268`).

Final review and fix wave
85. A new Other address added in Edit without retyping the password gets no Credential Manager entry
    (`DriveActions.kt:161-167`); a reconnect through it falls back to sign in again.
86. An old host-only drive (`\\nas`) can't be edited when the server has several shares (`AddDriveFlow.kt:222`, `:332`,
    `:446-455`, `:487`); rare, and it couldn't be opened before M4 either.
87. Adding a new drive on a server whose SkyWing-saved password another drive uses, with Remember off, doesn't delete
    that password (it is still in use).
88. A Replace that keeps the name says "USB replaced USB." (the spec text taken literally).
89. A retired source id can come back through Update library on a new drive with no entries yet
    (`DriveActions.kt:187`), or by a rename back into it (`:265`); it needs a long sync overlapping both steps.
90. `ConnectionCheckTest.kt:190`'s negative case ("Desktop Adapter net8") contains no "tap", so "tap inside a word" is
    untested.
91. Removing an Other address in Edit leaves SkyWing's Credential Manager entry for it (`DriveActions.kt:170-171`); an
    existing pattern.
