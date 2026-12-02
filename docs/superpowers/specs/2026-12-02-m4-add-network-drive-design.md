# M4: Add network drive, with "Replace or keep" — design

Status: draft for the owner (2026-12-02). Windows app only (`windows/`). Addresses here are documentation addresses
(192.0.2.x, 198.51.100.x, 203.0.113.x). It builds on the M4 brief (`windows/docs/modernise/prompts/04-M4-network-drive.md`),
plan section 7 (`windows/docs/modernise/SkyWing-PC-modernise-plan.md`), `windows/docs/modernise/M4-PREP.md` and the board
`windows/docs/modernise/design/png/AddDrive.png`. Where this document and those disagree, this document wins; where it
is silent, they hold. It replaces the user-facing flows of `2026-12-01-m4-share-moved-design.md` (item 5).

## 1. Why

- Today a network drive is added through three unlabelled boxes, and SkyWing can only open a drive with the PC's own
  Windows sign-in (B2, B3). Drives that need their own username and password, and router drives that Windows 11 blocks
  for guests, can't be added.
- M4 item 5 made a drive that moved to a new address keep its history (a "Change address" pencil, a pop-up offer, a
  join). It works, but the owner judged it confusing (2026-12-02). The owner's simpler rule replaces it: **when you add
  a drive, you either replace an old drive (it goes, with all its data) or keep it (both drives stay).**

## 2. Goals, non-goals, anti-goals

Goals
- A dialog that adds a drive in a few clear steps: Where, Sign in, Choose share, and (when you already have a drive)
  New or replace.
- Sign-in with a username and password, or as a guest; the password kept only in Windows Credential Manager.
- Plain messages for every sign-in failure, including the Windows 11 guest block.
- **Replace** removes the chosen old drive and everything SkyWing keeps about it, then adds the new one. **Keep** adds
  the new drive beside the old one; both drives' videos are in the library at once (owner).
- **Remove** on a saved drive also removes everything SkyWing keeps about it (owner).
- Check connection with a copyable report; reconnect saved drives in the background at start.
- Long paths (over 260 characters) work everywhere (brief item 7), as a separate piece after the dialog.
- Item 5's moved-drive flows come out.

Non-goals
- Keeping a drive's history across an address change. "Other addresses" (under Advanced) stays for a router that gives
  the same drive another address; that keeps everything without any replacing.
- Guessing which old drive a new one is (owner: the user picks).
- Changing a saved drive's main address in Edit (a new address is added as a drive, then Replace or Keep).
- Android changes.

Anti-goals (a failure even if it works)
- Deleting, moving or writing anything on a drive. Replace and Remove only forget what SkyWing keeps on this PC.
- Removing data without a clear, named confirmation. Replace and Remove always say what goes and that it can't be undone.
- A password anywhere but Windows Credential Manager: not in SkyWing's files, the registry, logs, reports or tests.
- Polling a drive or keeping it awake. Every check is one user action, or one background reconnect at start.
- Blocking the screen thread on the network.
- A real address, host name, user path or personal name in code, tests, docs or commits (public repo).

## 3. Constraints

- Kotlin/JVM 17 + Compose Desktop; JNA for Windows calls, following `LocalFolderLibrary`'s `GetDriveTypeW` /
  `WNetGetConnectionW` pattern. No new dependencies.
- The dialog is a `DialogWindow` (like `PlaybackProblemDialog`) so it shows above the video; theme tokens and
  components from `SkyUi.kt`; layout checked at every window size and at 100–200% scaling (owner rule).
- Screen-reader names from `M4-PREP.md` section 2 are the contract for the automation runner; the new step adds its own
  (section 5.2).
- Library paths of existing drives must not change (stored paths, covers, history, folders depend on them).
- Never run two Gradle runs at once in the worktree; `windows/tools/verify.ps1` per `windows/TESTING-POLICY.md`.

## 4. Approaches

- **Chosen: the planned dialog (plan 7.2–7.4) with one extra step, one "forget this drive" job shared by Replace and
  Remove, and item 5 taken out in a commit of its own.** The owner handed over the "how" ("wherever you feel it fits").
- Considered and dropped:
  - *Ask only when SkyWing thinks the new drive is an old one* (by name or matching files). The owner chose to ask on
    every add: Replace deletes data, so the user names the drive; no guess sits next to a delete.
  - *Keep item 5's engine hidden for later.* Dead code that still changes how every path is read; it would keep the
    complexity the owner wants gone.
  - *Revert item 5's commits one by one.* Its review fixes are interleaved with parts worth keeping (section 5.9); one
    hand-made removal commit, test first, is clearer.

## 5. The design

### 5.1 Network shares page (replaces the three boxes, B3)
- An **Add network drive** button opens the dialog.
- **Saved drives**, one row each: name, address, a status dot ("Connected via 192.0.2.249 · Wi-Fi" after a check or
  reconnect), and **Open**, **Edit**, **Check connection**, **Remove**. Open lists the drive as today.
- **Found on this PC** (plan 7.2, owner 25 November): each mapped drive letter that isn't a saved drive, "Y: on
  \\server\share", with **Add Y:**. Add opens the dialog at Choose share (Windows already holds the sign-in) and still
  goes through New or replace.
- The library's Add/Update library button on an opened drive stays (it scans the opened drive into the library).

### 5.2 The dialog "Add network drive"
Steps 1–3 as plan 7.2 and the board, with the names in `M4-PREP.md` section 2:
1. **Where**: "Drive address" (accepts `192.0.2.250`, `\\192.0.2.250\USB`, `smb://…`, a computer name; cases in
   `M4Addresses`), **Find drives** (port 445 on the current subnet, only when pressed), and under Advanced "Other
   addresses" with the help "If your router sometimes gives the drive a different address".
2. **Sign in**: "Guest (no password)" or "Username and password"; Username, Password with "Show password", "Remember
   password" (on by default; "saved in Windows Credential Manager, not in SkyWing"); Advanced "Domain or workgroup".
   The Windows 11 guest note (board). Buttons Back, Check connection, Sign in and continue.
3. **Choose share**: the drive's shares as cards (`NetShareEnum`); pick one. The name defaults to the share name.
   **A drive is always a whole share** (owner, 2026-12-02): an address typed with a folder (`\\192.0.2.250\USB\Films`)
   becomes its share (`\\192.0.2.250\USB`), and a This PC folder on a mapped drive letter becomes that whole share (this
   replaces plan 7.2's "that share and folder"). Open can still start in any folder; Add/Update library and every
   update scan the whole share, as the library update already does.
   - A share that is already a drive (the same `\\host\share`, or a host that is another drive's Other address) isn't
     added again: "This is already <name> in your library." with **Open** and **Edit**. Keep would list the same files
     twice and Remove of either would forget both; to start a drive over, Remove it and add it again.
4. **New or replace** (new; shown only when SkyWing already has at least one network drive, saved or in the library;
   owner: asked on every such add, the user picks the drive):
   ```
   Is this a new drive?
   (●) Add as another drive                         ← default
   ( ) Replace USB    \\192.0.2.250\USB · 1,240 videos
   ( ) Replace Media  \\198.51.100.5\Media · 310 videos
   Back                                   [ Add drive ]
   ```
   - One row per drive: its name, its address, and its number of videos in the library (0 for a saved drive that was
     never added to the library).
   - Screen-reader names: the step "New or replace", the choices "Add as another drive" and "Replace <name>", the button
     "Add drive".
   - With a Replace choice, **Add drive** first asks (a `DialogWindow`): title "Replace <name>?", text "SkyWing forgets
     <name> and everything about it: its <n> videos in the library, where you stopped, watched marks, pictures and
     folder names. The files on the drive itself aren't touched. This can't be undone." Buttons **Replace** (danger
     style) and **Cancel** (default focus; Esc).
   - Then: the old drive is forgotten (5.4), the new drive is saved and scanned into the library the way Add to
     library does today (`WindowsShareBrowser.scan` + `replaceSource` with `ShareHosts::canonical`;
     `LibrarySync.refresh(onlySource)` can't add a source that isn't in the index yet), and the page says "<new name>
     replaced <old name>." Keep says "<new name> was added." If the new drive can't be scanned, it stays saved and the
     problem shows as today.
- Adding a drive whose name is already taken by a saved drive asks for another name (today the same name silently
  replaces the old share's videos).

### 5.3 Signing in (`SmbConnector`, plan 7.3)
- `WNetAddConnection2W` with `CONNECT_TEMPORARY` (no drive letter); Java then reads `\\host\share` as today.
- **One sign-in per server.** Windows allows one account per server per sign-in session (error 1219), so every drive
  on one server shares its sign-in. Adding a drive on a server SkyWing already signs in to shows "Signs in as <user>,
  like <other drive>" and reuses it; changing the sign-in in Edit says "This changes the sign-in for every drive on
  <server>" and applies to all of them.
- **Three kinds of sign-in:** Guest, Username and password, and **Windows sign-in** (the PC's own sign-in, or one
  Windows already remembers, e.g. for a mapped drive). Drives carried over (5.7) and Found on this PC drives start as
  Windows sign-in; their row says "Uses this PC's Windows sign-in".
- Remember password: `CredWriteW`, `CRED_TYPE_DOMAIN_PASSWORD`, target = the host and each other address,
  `CRED_PERSIST_LOCAL_MACHINE`; the username is kept there too, not in SkyWing. SkyWing marks the entries it writes
  (its `Comment`) and only ever changes or deletes entries with its mark. When Windows already remembers a sign-in for
  that server that SkyWing didn't write, SkyWing doesn't overwrite it: it signs in with what was typed for this
  session and says "Windows already remembers another sign-in for <server>, so this password isn't saved."
- Error 1219: cancel SkyWing's own connection to that host (never one it didn't make) and retry once.
- **Remember password off:** after a restart SkyWing has no password. Opening the drive or Check connection then opens
  the dialog at Sign in for it; playing one of its videos shows item 4's message with "Sign in to <name> again in
  Network shares."
- SkyWing's connections last until Windows signs out; SkyWing cancels its own connection to a drive when that drive is
  removed or replaced, and does nothing at close (closing stays as it is).
- Messages: the table in `M4-PREP.md` section 3 (`M4Errors`), unchanged, including its open points (SMB signing/SMB1
  code to be seen on a real router drive; 1208 through `WNetGetLastErrorW`).
- At start: reconnect saved drives in the background (credentials from Credential Manager, `ShareHosts.resolve` for
  other addresses); never blocks the window; a drive that doesn't answer is simply not connected yet (item 4's play
  check names it when a video is played).

### 5.4 Forgetting a drive (Replace and Remove)
One job, `forgetDrive(drive)`, used by both. A drive is its address (`\\host\share`, its main address) and its
library source(s): every network source in the index whose share root is that address.
It removes, for every video stored under that address:
- library index entries;
- history and Continue watching (hidden records too), watched marks, new marks;
- lengths and thumbnails (their keys come from the entries' paths and dates: compute them before the entries go);
- artwork rows and cover files keyed by those videos or by folders on the drive;
- in folders (`folders.bin`): the drive's folders and videos are taken out of Custom and Virtual folders; a folder
  that was only about this drive (a filename/match folder whose source path is on the drive) goes; a folder you made
  stays, with its other contents, even if it ends up empty;
- page views and folder placements saved for pages on the drive;
- finally the saved drive, its other addresses in `ShareHosts`, SkyWing's own connection to it, and, when no other
  saved drive uses the same server, the Credential Manager entries SkyWing wrote for it (never others).
Rules:
- Runs off the screen thread. Each part is safe to run again; the saved drive goes last, so if SkyWing stops part-way
  the drive is still listed and Remove finishes the job.
- A sync running at the time doesn't bring the drive back (`replaceSource(onlyIfPresent = true)`, kept from item 5).
- A store that can't be read now stops the job before anything else is removed, with "SkyWing couldn't finish
  forgetting <name>. Try again." (nothing half-removed is hidden). Every store must tell "can't be read now" apart from
  "empty" for this: today `FolderOrganizerStore.load()` returns empty folders when its file can't be read, so it needs a
  read status first, or forgetting one drive could wipe every folder.
- Nothing on the drive is touched.
**Remove** on a saved drive asks first: title "Remove <name>?", the same text as Replace's, buttons **Remove** (danger)
and **Cancel** (default; Esc).

### 5.5 Edit
Edit opens the dialog at Sign in for that drive: name, Guest or username and password, Remember password, Other
addresses. The main address can't be changed (a new address is added as a drive; then Replace or Keep). Renaming
keeps the drive's videos and everything else: the library source is renamed in place, not re-scanned under a new id
(today the source id comes from the name).

### 5.6 Check connection (plan 7.4)
On a saved drive's row and in the dialog's Sign in step: network (Wi-Fi or Ethernet, IPv4 and subnet, Private or
Public, VPN), TCP 445 to every address (ms or timeout), sign-in result, share list. It shows the first failing step
with one suggestion (e.g. different subnets) and **Copy report**. The report never contains a password and shows
addresses only for the user's own copy.

### 5.7 Moving saved drives to the new format
Existing saved shares (`WindowsShareProfileStore`: name, primary, alternate) carry over unchanged in meaning: same
address, same name, same other addresses, Windows sign-in until edited. Library paths don't change. A network drive
that is in the library but was never saved (Open share, then Add to library without Save) becomes a saved drive too:
named after its library source, at its share root, Windows sign-in, so it gets a row with Edit, Check connection and
Remove.

### 5.8 Long paths (separate piece, after 5.1–5.7)
Brief item 7 and plan 7.3: a file over 260 characters scans, plays, gets its thumbnail and keeps its position; each
layer verified with `LongPathFixture` on the loopback share.

### 5.9 Item 5 comes out
One commit, before the dialog work, with tests first that pin today's behaviour without moves.
- Removed: `ShareMoves.kt`, `ShareMatch.kt`, `ShareMoveActions.kt`, `ShareOffers.kt`, `ShareMoveDialogs.kt` and their
  tests; the moved-share parts of `ShareHosts` (`reachable`/`canonical` without `ShareMoves`), `PlayCheck` (item 4's
  behaviour stays), `VideoFiles.walk`'s skip, `WindowsShareBrowser.scan`'s skip, `LibrarySync`'s place swap,
  `carryOver` in the history and watched stores, the FilesScreen pencil/offer/join wiring, `ShareMoves` loading in
  `main()`, and the place shown in Details, folder Details and the drive picker.
- Kept: thumbnails and lengths named by the drive's main address (`ShareHosts.canonical`/`mainAddress`, so other
  addresses don't make them again), `LibrarySync.refresh(onlySource)` (5.2), `replaceSource(onlyIfPresent)` (5.4), and
  `LibrarySyncTest`.
- `share-moves.json` is no longer read, and no code deals with the one left on the owner's PC by the hand checks: the
  owner resets SkyWing and sets it up again (owner, 2026-12-02: "its not that important").

## 6. Tests
- Unit: `forgetDrive` against temporary copies of every store (each item in 5.4 gone, other drives untouched, a re-run
  finishes, an unreadable store stops it, a running sync doesn't bring it back); the New or replace step's rules (shown
  only with a drive; rows, counts, default); confirm texts; `M4Errors` mapping; `M4Addresses`; credential targets
  (host plus every other address); profile carry-over keeps paths; Edit rename keeps the videos; the item 5 removal
  (stored paths read and filed as before item 5).
- Automation (Java Access Bridge runner): the dialog's names, a guest and a username sign-in on the loopback share,
  New or replace with Keep and with Replace on test data only; `SecretScan`, `CredentialProbe`, `NetUses` from
  `M4Checks.kt`; `LongPathFixture`.
- Verify: focused per task; full mode at the end (`Main.kt` changes).

## 7. Calls made in this design (not the owner's words)
- Step 4 is skipped for the first drive; counts shown per drive; Cancel is the default in the confirm.
- What "all its data" covers (5.4), including folders you made staying (possibly empty) and match folders going.
- The saved drive goes last; an unreadable store stops the job.
- Edit can't change the main address; rename keeps videos.
- Same-name adds ask for another name; a share that is already a drive isn't added twice.
- One sign-in per server; a third kind, Windows sign-in; SkyWing only changes Credential Manager entries it marked.
- Remember password off: sign in again from Open, Check connection, or the play message.
- SkyWing cancels only its own connections, only on Remove or Replace; nothing at close.
- Library drives that were never saved become saved drives.
- Item 5 removed by hand in one commit; the kept parts in 5.9.

## 8. Left to the builder
- Where `forgetDrive` lives and how each store gets its "remove under root" call; JNA struct layouts (pinned by tests
  against `M4-PREP.md`); the dialog's composable split; the saved-drive store format, as long as 5.7 holds.

## 9. Decided by the owner (2026-12-02)
- Replace removes the old drive with all its data; Keep keeps both drives, both usable.
- Asked on every add while a drive exists; the user picks the drive; default "Add as another drive".
- Remove on a saved drive also removes all its data, with the same warning.
- A drive is always a whole share ("whole drive").
- The owner's own test data from item 5's hand checks needs no code: the owner resets SkyWing and sets it up again.
- `M4-PREP.md` section 5, all four test permissions: yes ("yes you can do it harmless things"): a test-only Credential
  Manager target, deleted afterwards; one failed sign-in to this PC as `test-user` for error 1326; a guest sign-in to
  this PC; the runner disconnects only the connections it made.
