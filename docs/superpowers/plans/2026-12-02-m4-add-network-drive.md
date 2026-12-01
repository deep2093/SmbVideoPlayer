# M4 Add Network Drive (Replace or Keep) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the three-box network share row with an "Add network drive" dialog (Where, Sign in, Choose share,
New or replace), sign-in through Windows with passwords only in Credential Manager, Replace/Remove that forget a drive
completely, Check connection, background reconnect, long paths, and take item 5's moved-drive flows back out.

**Architecture:** New network code lives in `com.skywing.desktop.network` (`windows/src/main/kotlin/com/skywing/desktop/network/`):
pure decision code (addresses, errors, the dialog's flow, saved-drive rules, the connection check's advice) with unit
tests, and a thin JNA layer (`SmbApi`) behind an interface so tests use a fake. One `DriveForget` job serves Replace and
Remove. The page and dialog are Compose `DialogWindow`s wired in `FilesScreen.kt`.

**Tech Stack:** Kotlin/JVM 17, Compose Desktop, JNA (mpr.dll, netapi32.dll, advapi32.dll), kotlin.test, Java Access
Bridge automation runner.

**Spec:** `docs/superpowers/specs/2026-12-02-m4-add-network-drive-design.md` (owner-approved 2026-12-02). Also
`windows/docs/modernise/M4-PREP.md`, plan section 7 of `windows/docs/modernise/SkyWing-PC-modernise-plan.md`, board
`windows/docs/modernise/design/png/AddDrive.png`.

## Global Constraints

- Change only `windows/` and `docs/`. Commit messages start with `M4:`; no attribution lines. No push, no PR.
- Never write to, delete from or move anything on a network drive or share. Replace/Remove forget only this PC's data.
- A password lives only in Windows Credential Manager: never in SkyWing's files, the registry, logs, reports or tests;
  `CharArray` passwords are cleared after use.
- SkyWing changes or deletes only Credential Manager entries it wrote, marked with `Comment = "SkyWing"`.
- SkyWing cancels only network connections it made itself, and only on Remove or Replace; nothing happens at close.
- Credentials are written only when a drive is added or an Edit is saved: Cancel anywhere leaves nothing behind.
- No polling, nothing that keeps a drive awake; Find drives and Check connection run only when pressed; one background
  reconnect at start.
- No network or disk work on the screen thread.
- Documentation addresses only (192.0.2.x, 198.51.100.x, 203.0.113.x, `.invalid`); test user `test-user`.
- A drive is always a whole share `\\host\share`.
- Library paths of existing drives never change.
- Dialogs are `DialogWindow`s (like `PlaybackProblemDialog`), with `SkyUi.kt` components and theme tokens; every
  scrolling area also takes `fingerScroll` (FingerScrollTest); layouts checked at every size and 100–200% scaling.
- Screen-reader names: `M4-PREP.md` section 2, plus "New or replace", "Add as another drive", "Replace <name>",
  "Add drive", "Add network drive" (button), "Check connection", "Copy report".
- Copy fixed by the spec (exact): Replace confirm title "Replace <name>?", text "SkyWing forgets <name> and everything
  about it: its <n> videos in the library, where you stopped, watched marks, pictures and folder names. The files on the
  drive itself aren't touched. This can't be undone."; buttons "Replace"/"Cancel". Remove confirm: title
  "Remove <name>?", same text, buttons "Remove"/"Cancel". Results: "<new> replaced <old>." / "<new> was added.".
  Stop text: "SkyWing couldn't finish forgetting <name>. Try again.".
- Tests run one Gradle run at a time: `.\gradlew.bat -p windows test --rerun --tests <class> --no-daemon` from the repo
  root; focused verify per UI task, full verify at the end (`windows/tools/verify.ps1`, tell the owner first).
- Owner-approved test actions (M4-PREP section 5): a test-only Credential Manager target `skywing-m4-test.invalid`
  deleted afterwards; one failed sign-in to `\\localhost\IPC$` as `test-user`; a guest sign-in to this PC; the runner
  cancels only connections it made.

## Review Focus

1. Replace or Remove of the drive whose video is playing: refused with "Stop the video from <name> first." (Task 3
   test `forgetIsRefusedWhileItsVideoPlays`).
2. Replace of a drive on the same server as the new one (`\\192.0.2.250\USB` replaced by `\\192.0.2.250\USB2`): the
   new drive keeps the server's sign-in and connection (Task 3 test `replacingOnTheSameServerKeepsItsSignIn`, Task 9
   test `replaceOnTheSameServerStaysSignedIn`).
3. Two saved drives on one server, one removed: the server's sign-in stays for the other (Task 3 test
   `theServerSignInStaysWhileAnotherDriveUsesIt`).
4. A forget stopped part-way (SkyWing closed): running it again finishes, the drive stays listed until then (Task 3
   test `aStoppedForgetFinishesWhenRunAgain`).
5. A password with non-ASCII characters: passed to Windows exactly as typed and cleared from memory afterwards (Task 5
   test `aPasswordIsPassedAsTypedAndCleared`).

---

### Task 1: Item 5 comes out

Commits `6771356..9eece05` are item 5 only, so `git diff 00bcdd6 HEAD -- <file>` shows exactly item 5's hunks in each
file below.

**Files:**
- Delete: `windows/src/main/kotlin/com/skywing/desktop/{ShareMoves,ShareMatch,ShareMoveActions,ShareOffers,ShareMoveDialogs}.kt`,
  `windows/src/test/kotlin/com/skywing/desktop/{ShareMovesTest,ShareMatchTest,ShareMoveActionsTest,ShareOffersTest}.kt`
- Take out item 5's hunks: `PlayCheck.kt`, `PlayCheckTest.kt`, `VideoFiles.kt`, `WindowsShareBrowser.kt`,
  `VideoScanTest.kt`, `WatchedStore.kt`, `CardMenus.kt`, `CardMenusTest.kt`, `FoldersScreen.kt`, `FolderPickers.kt`,
  `ShareHosts.kt` (`reachable` and `canonical` as at `00bcdd6`; `mainAddress` goes), `Main.kt`
  (`ShareMoves.use(ShareMoveStore().load())` goes)
- Take out item 5's hunks except these, which stay: `Thumbnails.kt` (keeps hashing `ShareHosts.canonical(path)`; its
  comment loses "or place" and "(M4 item 5)"), `LibrarySync.kt` (keeps `refresh(onlySource)` and
  `replaceSource(..., onlyIfPresent = true)`; the place swap goes), `LibrarySyncTest.kt` (keeps the `onlySource` and
  `onlyIfPresent` cases), `WindowsLibraryData.kt` (keeps `onlyIfPresent`; `carryOver` goes), `FilesScreen.kt` (keeps
  the `updateShare` and `onHistoryChanged` parameters; the pencil, offer and join go), `Main.kt` (keeps passing them)
- Test: create `windows/src/test/kotlin/com/skywing/desktop/ShareHostsTest.kt`

**Interfaces (Produces):** `ShareHosts.canonical(path: String): String` (other address → main address; a mapped letter
→ its share) and `ShareHosts.reachable(path: String): String` as at `00bcdd6`. Later tasks rely on
`LibrarySync.refresh(onlySource: String? = null)` and `WindowsMediaIndex.replaceSource(..., onlyIfPresent: Boolean = false)`.

- [ ] **Step 1: Pin today's behaviour without moves.** These pass before and after: the removal is a deletion, so there
  is no failing-first test (record that as a ledger ruling):
  - `anOtherAddressIsFiledUnderTheMainOne`: `register("""\\192.0.2.250\USB""", "192.0.2.249")`;
    `canonical("""\\192.0.2.249\USB\a.mp4""") == """\\192.0.2.250\USB\a.mp4"""`.
  - `aPathIsReachedThroughTheAddressThatAnswered`: after `remember("192.0.2.250", "192.0.2.249")`,
    `reachable("""\\192.0.2.250\USB\a.mp4""") == """\\192.0.2.249\USB\a.mp4"""`.
  - `aPictureKeepsItsNameUnderAnOtherAddress`: `ThumbnailStore.keyOf` of the two paths above (same stamp) are equal.
  - Clean-up resets both hosts (`register(x, "")`, `remember(host, host)`).
- [ ] **Step 2: Run** `ShareHostsTest`, `PlayCheckTest`, `VideoScanTest`, `LibrarySyncTest`, `CardMenusTest`. Expected: PASS.
- [ ] **Step 3: Remove** as listed under Files. Then
  `rg "ShareMoves|ShareMatch|ShareOffers|ShareMoveActions|ShareMoveStore|mainAddress|placeOf|carryOver" windows/src`
  must find nothing.
- [ ] **Step 4: Run** the five classes again plus `WatchedStoreTest`, `PlaybackRecordsTest`, `FilesScreenTest`. Expected: PASS.
- [ ] **Step 5: Commit** — `M4: Item 5's moved-drive flows come out (replaced by Replace or Keep)`.

### Task 2: Stores tell "can't read" from "empty" and forget a drive's paths

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/network/DrivePaths.kt`
- Modify: `WindowsLibraryData.kt` (`WindowsPlaybackHistoryStore`), `WatchedStore.kt`, `NewVideos.kt`, `VideoLengths.kt`,
  `Thumbnails.kt`, `artwork/ArtworkRepository.kt`, `FolderOrganizer.kt`, `PageViews.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/DriveStoresTest.kt`

**Interfaces (Produces):**
- `object DrivePaths { fun isUnder(path: String, root: String): Boolean }`: case-insensitive, whole path parts, the root
  itself counts, a trailing `\` on either is ignored (`\\h\USB2` is not under `\\h\USB`).
- `WindowsPlaybackHistoryStore.forgetUnder(root: String): Boolean`, `WindowsWatchedStore.forgetUnder(root: String): Boolean`,
  `NewVideoStore.forgetUnder(root: String): Boolean`: remove every record or mark under `root` (hidden and finished
  too); false, and nothing written, when the file can't be read now.
- `VideoLengthStore.forget(keys: Collection<String>): Boolean`; `ThumbnailStore.forget(keys: Collection<String>): Int`
  (deletes `<key>.jpg` in its folder, returns how many went, forgets failure notes for those keys). `ThumbnailStore`'s
  folder is a private lazy value today: add an internal test override.
- `ArtworkRepository.clearUnder(root: String): Int` = `clear` of keys `ArtworkKeys.video(p)` and
  `ArtworkKeys.originalFolder(p)` for the stored paths `p` under `root`.
- `FolderOrganizerStore.read(): OrganizerData?` (null when the file exists but can't be read; `load()` unchanged) and
  `OrganizerData.withoutDrive(root: String): OrganizerData`: own folders and virtual sets lose `folders`, `files`,
  `directFolders`, `directFiles` and `manualGroups` entries under `root` (the folder or set itself stays, even empty;
  the set fields are saved to `folder-placements.bin` with the set); match folders whose `sourcePath` is under `root` go.
- `ViewsData.withoutDrive(root: String): ViewsData`: drops `pages` whose key is a page of a folder under `root`: the
  `"orig:" + path.lowercase()` keys built in `FoldersScreen.kt`; grep for any other path-keyed page prefix and include it.

- [ ] **Step 1: Write the failing tests** (temporary files; `\\192.0.2.250\USB` forgotten, `\\192.0.2.250\USB2` and
  `\\198.51.100.5\Media` kept): `isUnderTakesWholeParts`, `historyForgetsHiddenAndFinishedUnderTheRoot`,
  `historyThatCannotBeReadIsNotWritten` (history.json as a directory → false), `watchedForgetsUnderTheRoot`,
  `newMarksForgetUnderTheRoot`, `lengthsForgetTheirKeys`, `thumbnailsDeleteTheirPictures` (temp folder),
  `foldersLoseTheDrivesPathsAndKeepTheFolder`, `aMatchFolderOnTheDriveGoes`, `organizerThatCannotBeReadReturnsNull`,
  `viewsDropTheDrivesPages`, `artworkClearsTheDrivesRows`.
- [ ] **Step 2: Run** `DriveStoresTest`. Expected: FAIL (unresolved references).
- [ ] **Step 3: Implement** the Interfaces above; each store under its existing lock, one read and at most one write.
- [ ] **Step 4: Run** `DriveStoresTest`, `WatchedStoreTest`, `PlaybackRecordsTest`, `JsonStoresTest`, `NewVideosTest`,
  `FolderOrganizerTest`, `PageViewsTest`, `ArtworkTest`. Expected: PASS.
- [ ] **Step 5: Commit** — `M4: Stores can forget a drive's paths and say when they can't be read`.

### Task 3: Forgetting a drive

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/network/DriveForget.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/DriveForgetTest.kt`

**Interfaces:**
- Consumes: Task 2's store calls; `WindowsMediaIndex.load/removeWhere`; `ThumbnailStore.keyOf(path, stamp)`;
  `WindowsShareProfileStore.load/delete`; `ShareHosts.register`.
- Produces:
  ```kotlin
  internal sealed interface ForgetResult { data class Done(val videos: Int) : ForgetResult; data class Stopped(val message: String) : ForgetResult }
  internal class DriveForget(
      index: WindowsMediaIndex, history: WindowsPlaybackHistoryStore, watched: WindowsWatchedStore, news: NewVideoStore,
      lengths: VideoLengthStore, thumbnails: (Collection<String>) -> Int, artwork: suspend (String) -> Int,
      folders: (String) -> Boolean,   // live Organizer: drop the drive; false when its store can't be read
      views: (String) -> Unit,        // live LibraryViews: drop the drive's pages
      profiles: WindowsShareProfileStore,
      signOut: (root: String, keepServerSignIn: Boolean) -> Unit,  // Task 5: cancel own connection; delete SkyWing-marked credentials unless kept
  ) {
      fun blockedBy(playing: File?, root: String, name: String): String?  // "Stop the video from <name> first." or null
      suspend fun forget(root: String, name: String, nextHost: String? = null): ForgetResult  // nextHost: Replace's new drive
  }
  ```
- Order in `forget`: collect the drive's index entries (`sourceType == "SMB"` and under `root`) and their picture and
  length keys; then folders (false → stop with the spec's stop text), views, artwork, thumbnails, lengths, new marks,
  watched, history (each false → stop), index entries; last the saved drive(s) at `root`, `ShareHosts.register(root, "")`,
  and `signOut(root, keepServerSignIn = another saved drive or nextHost has the same host)`. Runs on `Dispatchers.IO`.

- [ ] **Step 1: Write the failing tests** (temp stores, fakes for the lambdas): `forgetRemovesEverythingUnderTheRoot`,
  `otherDrivesAreUntouched`, `anUnreadableStoreStopsBeforeTheSavedDriveGoes` (stop text exact; profile still there),
  `aStoppedForgetFinishesWhenRunAgain`, `theServerSignInStaysWhileAnotherDriveUsesIt`,
  `replacingOnTheSameServerKeepsItsSignIn` (`nextHost = "192.0.2.250"` → `signOut(…, keepServerSignIn = true)`),
  `forgetIsRefusedWhileItsVideoPlays`, `aSyncDoesNotBringTheDriveBack` (after forget,
  `replaceSource(id, …, onlyIfPresent = true)` returns false and adds nothing), `doneCountsTheVideos`.
- [ ] **Step 2: Run** `DriveForgetTest`. Expected: FAIL (unresolved `DriveForget`).
- [ ] **Step 3: Implement** `DriveForget.kt`.
- [ ] **Step 4: Run** `DriveForgetTest`, `DriveStoresTest`. Expected: PASS.
- [ ] **Step 5: Commit** — `M4: One job forgets a drive for Replace and Remove`.

### Task 4: Drive addresses and sign-in messages

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/network/DriveAddress.kt`, `.../network/SmbErrors.kt`
- Modify: `windows/src/test/kotlin/com/skywing/desktop/automation/M4Checks.kt` (its `DriveAddress` and the `M4Errors`
  table move to main: `M4Errors` delegates to `SmbErrors`, one table), `M4ChecksTest.kt` if it needs the import
- Test: `windows/src/test/kotlin/com/skywing/desktop/DriveAddressTest.kt`, `.../SmbErrorsTest.kt`

**Interfaces (Produces):**
- `internal data class DriveAddress(val host: String, val share: String?)` with `val root: String?` (`\\host\share`) and
  `object DriveAddresses { fun parse(typed: String): DriveAddress? }`: the `M4Addresses` cases, plus a typed folder
  becomes its share (`\\192.0.2.10\Videos\Films` → `DriveAddress("192.0.2.10", "Videos")`; add this case to `M4Addresses`).
- `object SmbErrors { enum class Kind {…as M4Errors.Kind}; val codes: List<Code>; fun kindOf(code: Int): Kind?; fun message(code: Int): String? }`
  Messages are `M4-PREP.md` section 3's text, unchanged, each with a full stop: NOT_FOUND "Can't find the drive at
  this address."; WRONG_SIGN_IN "The username or password is wrong."; GUEST_BLOCKED "Windows blocks guest access to
  this drive."; UNREACHABLE "The network isn't reachable from this PC."; DROPPED "The connection dropped.";
  NO_NETWORK "This PC isn't on a network."; CANCELLED → null. ACCOUNT "This account can't open the drive: <reason>."
  with the reasons 5 "it has no access", 1327 "its sign-in is restricted", 1330 "its password has expired", 1331 "it
  is turned off", 1909 "it is locked", 1385 "it may not sign in this way", 1240 "it may not sign in from this PC".
  1219 has no message (Task 5 retries once); if the retry fails with 1219 again: "Windows is already signed in to this
  drive's server with another account.". Any other code, OLD_OR_UNSIGNED included (no verified code yet): "Windows
  couldn't open the drive (error <code>).".

- [ ] **Step 1: Write the failing tests**: `everyAddressCaseParses` (iterates `M4Addresses.cases`),
  `aTypedFolderBecomesItsShare`, `everyCodeHasItsMessage` (each code in the table; ACCOUNT reasons exact),
  `anUnknownCodeIsShownAsIs`, `cancelledShowsNothing`.
- [ ] **Step 2: Run** `DriveAddressTest`, `SmbErrorsTest`. Expected: FAIL.
- [ ] **Step 3: Implement**; update `M4Checks.kt` to the main types.
- [ ] **Step 4: Run** both plus `M4ChecksTest`. Expected: PASS.
- [ ] **Step 5: Commit** — `M4: Drive addresses and plain sign-in messages`.

### Task 5: Signing in through Windows (`SmbConnector`)

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/network/SmbApi.kt` (JNA: `WNetAddConnection2W`,
  `WNetCancelConnection2W`, `WNetGetLastErrorW`, `NetShareEnum` level 1 + `NetApiBufferFree`, `CredWriteW`, `CredReadW`, `CredDeleteW`,
  `CredFree`; structs `NETRESOURCEW`, `SHARE_INFO_1`, `CREDENTIALW`), `.../network/SmbConnector.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/SmbConnectorTest.kt` (fake `SmbApi`),
  `.../SmbStructLayoutTest.kt`, `.../automation/SmbLoopbackTest.kt` (gated like `NetworkAndStabilityAutomationTest`)

**Interfaces (Produces):**
```kotlin
internal interface SmbApi { /* one method per call above, Kotlin types; returns Windows error codes */ }
internal sealed interface Connected { data object Ok : Connected; data class Failed(val code: Int, val message: String?) : Connected }
internal sealed interface Remembered { data object Saved : Remembered; data class NotSaved(val user: String) : Remembered }
internal data class RememberedSignIn(val user: String, val bySkyWing: Boolean)
internal class SmbConnector(api: SmbApi = WindowsSmbApi) {
    fun connect(host: String, share: String?, user: String?, password: CharArray?): Connected
        // CONNECT_TEMPORARY to \\host\share (\\host\IPC$ when share is null, for listing shares); user and password
        // null → Windows uses the sign-in it remembers; 1219 → cancelOwn + retry once; 1208 → WNetGetLastErrorW's
        // provider code is the Failed code; password cleared
    fun cancelOwn(remote: String)                       // only remote names this connector connected
    fun listShares(host: String): Result<List<String>>  // disk shares only, no names ending in "$"
    fun rememberedSignIn(host: String): RememberedSignIn?
    fun remember(targets: List<String>, user: String, password: CharArray): Remembered  // CRED_TYPE_DOMAIN_PASSWORD, LOCAL_MACHINE, Comment "SkyWing"; NotSaved when a non-SkyWing entry exists
    fun forget(targets: List<String>)                   // CredDeleteW only for Comment == "SkyWing"
}
```
x64 layouts to pin: `NETRESOURCEW` (dwScope 0, dwType 4, dwDisplayType 8, dwUsage 12, lpLocalName 16, lpRemoteName 24,
lpComment 32, lpProvider 40; 48 bytes), `SHARE_INFO_1` (netname 0, type 8, remark 16; 24 bytes), `CREDENTIALW` as
`CredentialProbe` (80 bytes). "Windows already remembers another sign-in for <server>, so this password isn't saved."
is the NotSaved message.

- [ ] **Step 1: Write the failing tests**: `aSecondAccountOnOneServerCancelsOnlyOurConnectionAndRetriesOnce`,
  `anExtendedErrorReportsTheProvidersCode`, `aPasswordIsPassedAsTypedAndCleared` (`"pässwörd-ü1"`), `rememberWritesHostAndEveryOtherAddressMarked`,
  `anotherSignInWindowsRemembersIsNotOverwritten`, `forgetLeavesEntriesSkyWingDidNotWrite`, `adminSharesAreNotListed`,
  `structLayoutsMatchWindows`; loopback (owner-approved): `aWrongPasswordToThisPcIs1326` (`\\localhost\IPC$`,
  `test-user`), `aGuestSignInToThisPcIsMappedToAMessage`, `aTestCredentialIsWrittenMarkedAndDeleted`
  (`skywing-m4-test.invalid`, checked with `CredentialProbe` before and after), `onlyOurConnectionsAreCancelled`
  (`NetUses` counts before and after).
- [ ] **Step 2: Run** `SmbConnectorTest`, `SmbStructLayoutTest`. Expected: FAIL.
- [ ] **Step 3: Implement** `SmbApi.kt` and `SmbConnector.kt`.
- [ ] **Step 4: Run** both, then `SmbLoopbackTest` and `M4ChecksTest`. Expected: PASS (loopback runs, not skipped).
- [ ] **Step 5: Commit** — `M4: Sign in to network drives through Windows; passwords only in Credential Manager`.

### Task 6: Saved drives

**Files:**
- Modify: `WindowsShareProfileStore.kt`, `WindowsLibraryData.kt` (`WindowsMediaIndex.renameSource`)
- Create: `windows/src/main/kotlin/com/skywing/desktop/network/SavedDrives.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/SavedDrivesTest.kt`

**Interfaces (Produces):**
- `enum class SignInKind { GUEST, PASSWORD, WINDOWS }`; `WindowsShareProfile(name, primaryAddress, alternateAddress, signIn: SignInKind = SignInKind.WINDOWS)`,
  stored as `signin.<i>` in the same preferences node (missing → WINDOWS).
- `WindowsShareProfileStore.adoptLibraryDrives(index: List<WindowsMediaEntry>): List<WindowsShareProfile>`: every
  network source whose share root isn't a saved drive's address becomes one (its source name; a taken name gets
  " (2)", " (3)"…), WINDOWS sign-in; stops at the 20-drive limit.
- `object SavedDrives`:
  `fun alreadyADrive(root: String, profiles: List<WindowsShareProfile>, othersOf: (String) -> List<String>): String?`
  (the name of the drive it already is: same root, or its host is another drive's other address),
  `fun nameTaken(name: String, profiles: List<WindowsShareProfile>): Boolean`,
  `fun sameServer(host: String, profiles: List<WindowsShareProfile>): WindowsShareProfile?`,
  `fun replaceChoices(profiles: List<WindowsShareProfile>, index: List<WindowsMediaEntry>): List<ReplaceChoice>`
  (one per saved drive, 0 videos when it isn't in the library), with
  `internal data class ReplaceChoice(val name: String, val address: String, val videos: Int)` defined in `SavedDrives.kt`.
- `WindowsMediaIndex.renameSource(oldId: String, newId: String, newName: String): Boolean`.

- [ ] **Step 1: Write the failing tests**: `oldProfilesLoadAsWindowsSignIn`, `theSignInKindIsSaved`,
  `libraryDrivesBecomeSavedDrives`, `aSavedDriveIsNotAdoptedTwice`, `aTakenNameGetsANumber`,
  `theSameShareIsAlreadyADrive`, `anOtherAddressIsAlreadyADrive`, `aTakenNameIsRefused`, `aDriveOnTheSameServerIsFound`,
  `replaceChoicesCountVideos`, `renamingASourceKeepsItsVideos`.
- [ ] **Step 2: Run** `SavedDrivesTest`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `SavedDrivesTest`, `SkyWingResetTest`, `WindowsMediaIndexSafetyTest`. Expected: PASS.
- [ ] **Step 5: Commit** — `M4: Saved drives keep their sign-in kind; library-only drives become saved drives`.

### Task 7: Check connection

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/network/ConnectionCheck.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/ConnectionCheckTest.kt`

**Interfaces (Produces):**
```kotlin
internal data class NetworkInfo(val kind: String, val ipv4: String?, val prefix: Int?, val public: Boolean?, val vpn: Boolean)
internal data class CheckStep(val name: String, val ok: Boolean, val detail: String)
internal data class CheckReport(val steps: List<CheckStep>, val advice: String?) { fun text(): String }
internal class ConnectionCheck(network: () -> NetworkInfo, port: (String) -> Long?, signIn: () -> Connected, shares: () -> Result<List<String>>) {
    fun run(addresses: List<String>): CheckReport   // stops at the first failing step
}
internal fun currentNetwork(): NetworkInfo         // NetworkInterface for IPv4/prefix/VPN-like adapters; Get-NetConnectionProfile (5 s timeout) for Public; unknowns are null
```
Steps "Network", "Port 445 on <address>" (ms or "no answer"), "Sign in", "Shares". Advice, first match: no IPv4 →
"This PC isn't on a network."; the drive's address outside the PC's subnet → "Your <kind> is on <a.b.c>.x but the drive
is on <d.e.f>.x. They're on different networks (often a guest Wi-Fi)."; Public and a name address → "This network is set
to Public, so Windows hides other devices. Use the drive's number address, or set the network to Private."; VPN on and no
port answer → "A VPN is on and may send this drive's traffic elsewhere. Try with the VPN off."; no port answer →
`SmbErrors.message(53)`; sign-in failed → `SmbErrors.message(code)`; no shares → "The drive answered but shares nothing
SkyWing can open.". `text()` lists every step and the advice; it never contains a password.

- [ ] **Step 1: Write the failing tests** (fakes): `aDifferentSubnetIsNamed`, `publicWithANameIsNamed`,
  `vpnIsNamedWhenNoPortAnswers`, `theFirstFailingStepWins`, `allGoodHasNoAdvice`, `theReportHasNoPassword`.
- [ ] **Step 2: Run** `ConnectionCheckTest`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `ConnectionCheckTest`. Expected: PASS.
- [ ] **Step 5: Commit** — `M4: Check connection names the first thing that fails`.

### Task 8: The Add network drive dialog

Load `skywing-desktop-design` first.

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/network/AddDriveFlow.kt`, `.../network/DriveFinder.kt`,
  `.../network/AddDriveDialog.kt`, `.../network/DriveConfirmDialog.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/AddDriveFlowTest.kt`, `.../DriveFinderTest.kt`

**Interfaces:**
- Consumes: `ReplaceChoice`, `SavedDrives` (Task 6); `SmbConnector`, `Connected`, `Remembered` (Task 5);
  `ConnectionCheck` (Task 7); `DriveAddresses`, `SmbErrors` (Task 4).
- Produces:
  ```kotlin
  internal enum class AddStep { WHERE, SIGN_IN, CHOOSE_SHARE, NEW_OR_REPLACE }
  internal class AddDriveFlow(val choices: List<ReplaceChoice>) {
      val steps: List<AddStep>            // NEW_OR_REPLACE only when choices isn't empty
      var replacing: ReplaceChoice?       // null = "Add as another drive" (default)
  }
  internal fun replaceConfirm(c: ReplaceChoice): Pair<String, String>   // spec title and text, exact
  internal fun removeConfirm(name: String, videos: Int): Pair<String, String>
  internal object DriveFinder { fun candidates(ipv4: String, prefix: Int): List<String>; suspend fun find(candidates: List<String>, answers: suspend (String) -> Boolean): List<String> }
  @Composable internal fun AddNetworkDriveDialog(state: AddDriveDialogState, onClose: () -> Unit)
  @Composable internal fun DriveConfirmDialog(title: String, text: String, action: String, onConfirm: () -> Unit, onCancel: () -> Unit)
  ```
- `candidates`: the PC's own /24 whatever the prefix (at most 254, without its own address); `find`: 32 at a time,
  300 ms per probe, results in address order.
- Dialog: steps "Where", "Sign in", "Choose share", "New or replace" and names per M4-PREP section 2 and Global
  Constraints; the board's look.
  - Where: Find drives lists what answers; Advanced holds "Other addresses" with the help "If your router sometimes
    gives the drive a different address".
  - Sign in: the guest note (board); "Show password"; "Remember password", on by default, with "saved in Windows
    Credential Manager, not in SkyWing"; Advanced holds "Domain or workgroup"; "Signs in as <user>, like <drive>" when
    `SavedDrives.sameServer` finds one; buttons Back, Check connection (shows Task 7's report with Copy report), Sign in
    and continue.
  - Choose share: the shares as cards; an address typed with a share opens this step with that share chosen; the name
    defaults to the share name. It refuses `SavedDrives.alreadyADrive` with "This is already <name> in your library."
    plus **Open** and **Edit**, and refuses a taken name.
  - New or replace as the spec's sketch. In the confirm, Esc = Cancel and focus starts on Cancel.
  - `AddDriveDialogState` holds the fields and calls `SmbConnector`/`ConnectionCheck` off the screen thread; on Add
    drive it hands the result (drive, sign-in, password if Remember, choice) to Task 9's `DriveActions`.

- [ ] **Step 1: Write the failing tests**: `aFirstDriveSkipsNewOrReplace`, `everyDriveIsAChoiceWithItsCount`,
  `addAsAnotherDriveIsTheDefault`, `replaceConfirmTextIsExact`, `removeConfirmTextIsExact`,
  `aBigNetworkIsProbedAsItsOwn24Only` (`candidates("192.0.2.77", 16)` has 253 entries, all `192.0.2.x`, not `.77`),
  `findListsWhatAnswersInOrder`.
- [ ] **Step 2: Run** `AddDriveFlowTest`, `DriveFinderTest`. Expected: FAIL.
- [ ] **Step 3: Implement** the flow, finder and both dialogs (`fingerScroll` on the dialog's scroll area).
- [ ] **Step 4: Run** both plus `FingerScrollTest`, `AccessibilitySemanticsTest`. Expected: PASS.
- [ ] **Step 5: Commit** — `M4: Add network drive dialog with New or replace`.

### Task 9: The Network shares page

**Files:**
- Modify: `FilesScreen.kt` (`NetworkSources`), `LocalFolderLibrary.kt` (mapped letters list), `Main.kt` (wiring)
- Create: `windows/src/main/kotlin/com/skywing/desktop/network/DriveActions.kt`, `.../network/DriveRows.kt`
- Test: `windows/src/test/kotlin/com/skywing/desktop/FilesScreenTest.kt`; create `.../DriveActionsTest.kt`,
  `.../MappedDrivesTest.kt`

**Interfaces:**
- Consumes: Tasks 3, 5, 6, 7, 8.
- Produces:
  ```kotlin
  internal class DriveActions(
      profiles: WindowsShareProfileStore, forget: DriveForget,
      remember: (targets: List<String>, user: String, password: CharArray) -> Remembered,
      scan: suspend (root: String, name: String) -> String?,   // today's Add to library scan of the whole share; null = done, else its problem text
  ) {
      suspend fun add(drive: WindowsShareProfile, signIn: Pair<String, CharArray>?, replacing: ReplaceChoice?, playing: File?): String
      suspend fun remove(name: String, playing: File?): String
  }
  ```
  `add` returns the page's message: Keep → save, remember (the NotSaved message is added to the result), scan,
  "<new> was added."; Replace → `blockedBy` (its text, nothing changed) → `forget(old, nextHost = new host)` (Stopped →
  its text; the new drive isn't added) → the same add → "<new> replaced <old>.". A scan problem leaves the drive saved
  and returns the scan's problem text. `remove` → `blockedBy` → `forget` → "<name> was removed.".
- `DriveLetters.mapped(): List<Pair<Char, String>>` (letter to `\\server\share`, connected or remembered; injectable
  lookup); new `FilesScreen(..., drives: DriveActions, connector: SmbConnector, nowPlaying: () -> File?)` parameters
  with defaults that keep `FilesScreenTest` building.
- Page: the three boxes go; an **Add network drive** button; saved drive rows (name, address, a status dot with
  "Connected via <address> · <Wi-Fi or Ethernet>" after a check or reconnect, **Open**, **Edit**, **Check connection**,
  **Remove**; Windows sign-in rows say "Uses this PC's Windows sign-in"); **Found on this PC** rows ("Y: on
  \\server\share", **Add Y:** opens the dialog at Choose share with Windows sign-in); the folder listing and the
  Add/Update library button on an opened drive as today.
- Remove → `DriveConfirmDialog` → `drives.remove`. Edit → dialog at Sign in for that drive, main address shown but not
  changeable (a rename uses `renameSource`; a sign-in change applies to every drive on that server, with "This changes
  the sign-in for every drive on <server>"). After add, remove or edit: `library.changed()` and `onHistoryChanged()`.
- At page start: `adoptLibraryDrives` once.

- [ ] **Step 1: Write the failing tests**: `DriveActionsTest` (temp stores, fake remember and scan):
  `keepAddsTheDriveAndSaysSo`, `replaceForgetsTheOldThenAdds`, `replaceOnTheSameServerStaysSignedIn`,
  `aStoppedForgetAddsNothing`, `aDriveThatCantBeScannedStaysSaved`, `removeIsRefusedWhileItsVideoPlays`,
  `aPasswordWindowsWontSaveIsSaid`; `FilesScreenTest`: `theNetworkPageHasAnAddButtonAndNoBoxes`,
  `aSavedDriveHasItsFourButtons`, `aWindowsSignInDriveSaysSo`; `MappedDrivesTest`:
  `mappedLettersAreListedOnceAndSavedOnesAreNot` (fake lookup: connected and remembered listed, a saved drive not, a
  local letter never).
- [ ] **Step 2: Run** `DriveActionsTest`, `FilesScreenTest`, `MappedDrivesTest`. Expected: FAIL.
- [ ] **Step 3: Implement** the page and wiring.
- [ ] **Step 4: Tell the owner, then run** `windows\tools\verify.ps1 -Mode focused -AllowDesktopFocus`. Expected: PASS
  for the focused classes.
- [ ] **Step 5: Commit** — `M4: Network shares page with saved drives, Found on this PC, Replace and Remove`.

### Task 10: Reconnect at start and signing in again

**Files:**
- Modify: `Main.kt` (the saved-shares `LaunchedEffect` and the play message), `PlayCheck.kt`, `FilesScreen.kt` (Open
  on a sign-in error opens the dialog at Sign in)
- Test: `windows/src/test/kotlin/com/skywing/desktop/PlayCheckTest.kt`; create `.../ReconnectTest.kt`

**Interfaces (Produces):**
- `PlayCheck.SignIn(val file: File, val drive: String)`; `VideoReach(..., needsSignIn: (shareRoot: String) -> String? = { null })`
  consulted when the host answered but the file can't be read: a PASSWORD drive with no connection → `SignIn`.
  In `Main.kt`, beside item 4's `NoAnswer` case and in its shape: status "Sign in needed: <drive>";
  `PlaybackProblem("Video not available", "<file name> can’t be reached: the network drive <drive> needs its sign-in.
  Sign in to <drive> again in Network shares.")`.
- `object Reconnect { suspend fun all(profiles: List<WindowsShareProfile>, connect: (WindowsShareProfile) -> Connected): Map<String, Connected> }`:
  PASSWORD drives only, each once, in the background at start (`ShareHosts.resolve` first; a drive that doesn't answer
  is skipped quietly). `connect` passes no user and password, so Windows uses the entry it remembers; a drive without
  one fails quietly and gets `SignIn` when played.

- [ ] **Step 1: Write the failing tests**: `aPasswordDriveThatIsNotSignedInSaysSignIn`, `aWindowsSignInDriveIsNotAsked`,
  `reconnectTriesPasswordDrivesOnceEach`, `aDriveThatDoesNotAnswerIsSkipped`.
- [ ] **Step 2: Run** `PlayCheckTest`, `ReconnectTest`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** both plus `NetworkAndStabilityAutomationTest`. Expected: PASS.
- [ ] **Step 5: Commit** — `M4: Saved drives reconnect at start; a drive that needs signing in says so`.

### Task 11: Long paths

**Files:**
- Create: `windows/src/test/kotlin/com/skywing/desktop/LongPathTest.kt` (uses `LongPathFixture`, gated like the native
  tests)
- Modify: only the layers the tests show failing (likely: `playback/EmbeddedMpv.kt`'s load path, the thumbnail
  worker's input path); a shared `internal object LongPaths { fun native(path: String): String }` in
  `windows/src/main/kotlin/com/skywing/desktop/LongPaths.kt` if a native layer needs `\\?\` or `\\?\UNC\` (paths of 260+
  characters only; shorter paths unchanged).

- [ ] **Step 1: Write the tests**, one per layer, on a 300+ character path, locally and on `\\localhost\C$`:
  `aLongPathIsScanned`, `aLongPathPlays`, `aLongPathGetsItsPicture`, `aLongPathKeepsItsPosition`; and for `LongPaths`:
  `shortPathsAreUnchanged`, `aLongLocalPathGetsThePrefix`, `aLongSharePathGetsTheUncPrefix`.
- [ ] **Step 2: Run** `LongPathTest`. Expected: the failing layers fail (record which in the ledger).
- [ ] **Step 3: Fix** each failing layer with `LongPaths.native` at the point the path goes to native code.
- [ ] **Step 4: Run** `LongPathTest`, `EmbeddedPlaybackNativeTest`, `ThumbnailExtractorNativeTest`, `VideoScanTest`.
  Expected: PASS.
- [ ] **Step 5: Commit** — `M4: Videos with long paths scan, play, get pictures and keep their place`.

### Task 12: Automation, records and the full verify

**Files:**
- Create: `windows/src/test/kotlin/com/skywing/desktop/automation/AddDriveAutomationTest.kt`,
  `windows/docs/modernise/M4-RESULTS.md`
- Modify: `docs/PRODUCTION_PROGRESS.md` (M4 items done, link to this plan, starting point)

- [ ] **Step 1: Write the automation tests** (Java Access Bridge runner, isolated preferences): `theDialogHasItsNames`
  (every name in M4-PREP section 2 and Global Constraints that steps 1–2 show), `aWrongPasswordIsSaidPlainly`
  (`\\localhost`, `test-user`, a made-up password → "The username or password is wrong."),
  `thePasswordIsNowhereInSkyWingsFolders` (`SecretScan` after that sign-in), `cancelClosesWithoutSaving`,
  `aGuestSignInToThisPcReachesChooseShare`. The spec's automation of Keep and Replace stops here: the only loopback
  share is `\\localhost\C$` (`LongPathFixture.loopback`), and a drive is a whole share, so adding it would scan all of
  C:. A successful username sign-in needs a real password, which the owner hasn't approved. `DriveActionsTest` (Task 9)
  and the owner's hand checks cover Keep, Replace and Remove. Record this as a ledger ruling.
- [ ] **Step 2: Tell the owner (it takes the desktop), then run** `AddDriveAutomationTest`. Expected: PASS.
- [ ] **Step 3: Write** `M4-RESULTS.md` (section "Report": what changed, tests and results, not tested, hand checks per
  machine, numbers where they apply, commits, risks) and the handover in `docs/PRODUCTION_PROGRESS.md`.
- [ ] **Step 4: Tell the owner, then run** `windows\tools\verify.ps1 -Mode full -AllowDesktopFocus`. Expected: PASS.
- [ ] **Step 5: Commit** — `M4: Add network drive automation, results and handover`.
