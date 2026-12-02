# M4 item 5: a network share that moved keeps its history, pictures, folders and settings

Owner request (2026-12-01, `docs/PRODUCTION_PROGRESS.md`, M4 item 5): "A share that moved to a new address keeps its
history, pictures, folders and settings (Change address, and an offer when a new share matches an old one by path,
size and date, from folder listings only)." Owner decisions in the design talk: the share's **name** may change too
(for example a disk moved from a router's `\USB` share to another computer's `\Media` share), the approach is
**A, a hidden key** (below), and a drive the owner already added again under a new name is rescued (5.5a).

Windows app only (`windows/`). Addresses in this document are documentation addresses (192.0.2.x, 198.51.100.x).

## 1. Why

Everything SkyWing remembers about a network video is filed under its full path, `\\192.0.2.10\Videos\Film.mp4`:
history and Continue watching, watched and new marks, lengths, thumbnails and covers (their cache names are a hash of
the path), custom and virtual folders, folder display names, per-folder views, the library index. When the drive
answers at a new address, or under a new share name, all of it looks like a different drive. Today the owner would
lose it all, and adding the share again creates a second copy of every video.

## 2. Goals, non-goals, anti-goals

Goals
- After a move, every video keeps its history, marks, pictures, folders and settings, with no re-scan of pictures.
- Two ways in: **Change address…** on a saved share, and an **offer** when an opened share's files match an old one.
- Covers a new server address, a new share name, or both. The new place may be a folder inside a share
  (`\\198.51.100.5\Media\USB1`) through Change address.
- Moving again, or moving back, works.
- Rescue a drive the owner already added again at its new place under a **new name** (the owner has one): join the
  copy to the old share (5.5a).

Non-goals
- A drive added again under the **same** name before this feature (its old sizes and dates are gone from the index).
- Rewriting stored paths (approach B) or filing by a connection key (approach C).
- Finding moved drives on its own, in the background or at start.
- Sign-in and saved passwords for the new place (the Add network drive dialog, M4 prompt items 1–3).
- The offer looking inside sub-folders for the old files (Change address covers a folder place).
- Android changes.

Anti-goals (a failure even if it works)
- Writing anything to a share, or opening a video file to compare it. Matching uses folder listings only.
- Polling or keeping a drive awake. Every check is one user action, a few folder listings, then nothing.
- Joining two drives without the owner's yes, or losing data when the owner says no, cancels, or a check fails.
- A real address, host name, user path or personal name in code, tests, docs or commits (public repo).

## 3. Constraints

- Keep `ShareHosts` (other addresses) working: paths stay under a share's main address, files are reached through
  the address that answers ([ShareHosts.kt](../../../windows/src/main/kotlin/com/skywing/desktop/ShareHosts.kt)).
- Store writes are atomic (`JsonFile`, as the other library stores) and off the screen thread.
- The current Network shares row in `FilesScreen.kt` (three fields, saved-share chips) will be replaced by the Add
  network drive dialog later in M4. Item 5's button must be small and easy to carry into that dialog's Edit.
- Tests: documentation addresses only; never put the loopback share in the library (`TESTING-POLICY.md`).
- `SkyWingReset` "Reset everything" deletes `library/`, so a new store there is reset with the rest.

## 4. Approaches (owner picked A)

| | How | Good | Cost |
|---|---|---|---|
| **A. Hidden key** (picked) | The library keeps filing under the share's first `\\address\share` (its **key**). A small store says where the drive is **now** (its **place**). Opening a file swaps key for place; reading a path back swaps place for key. | Nothing stored is rewritten; pictures and every store keep working; undo is a move back; it widens a mechanism that already works (`reachable` / `canonical`). | The old address stays inside SkyWing's own files (rarely shown). Code that opens a stored path must go through the swap; almost all does already. |
| B. Rewrite | One-time rewrite of every stored path, and rename of hash-named picture caches. | What is stored matches what is shown. | About ten stores and two caches; needs a recovery journal; every future store must join in. |
| C. Connection key | Every store files under a share id plus the path inside the share, as Android does. | Address and name changes stop mattering; Android parity. | Every store and cache migrates; far bigger than M4 (M8 at most). |

## 5. Design (decided)

### 5.1 Words
- **Key:** the root the library files a share under, `\\host\share` (the first place SkyWing knew the drive). It never
  changes once videos are filed under it.
- **Place:** where the drive is now: `\\host\share` or `\\host\share\folder`.
- **Move:** key → place. At most one per key. A key with no move is its own place.

### 5.2 Store
`ShareMoves` in `%LOCALAPPDATA%\SkyWing\library\share-moves.json` (via `libraryFile`, `JsonFile`, atomic):
- `moves`: list of `{ key, place, since }`.
- `declined`: list of `{ key, place }` — offers the owner said no to; never offered again for that pair.
Loaded once at start, before the first scan or play (where `Main.kt` registers saved shares with `ShareHosts`), and
kept in memory; every change is written at once. A missing or unreadable file means no moves (reported once in the
log, never a crash).

Rules: roots compare case-insensitively, without a trailing `\`, and only on whole path parts (`\\a\USB` doesn't
match `\\a\USB2`). Moving a key to its own root removes the move. A place can belong to one key only: a second key
asking for a place another key already has is refused with a message, except a join (5.5a), where the place is a
copy's root and the copy stops being a library share. A key can't be inside another key's place.
Scans skip folders that are another key's place, so a place inside another library share (`\\198.51.100.5\Media\USB1`
while `\\198.51.100.5\Media` is in the library) isn't listed twice.

A move always has a saved share: when a key with no saved share is moved (by the offer), a saved share is created for
it (name = the library share's name, address = the place, no other addresses). Change address is then always there
for moving again or back.

### 5.3 The swap
Two directions, composed with today's other addresses:
- **To reach a stored path:** key → place first, then the other address that answered (`ShareHosts.reachable`).
  `\\192.0.2.250\USB\Films\a.mp4` → `\\198.51.100.5\Media\USB1\Films\a.mp4` → (if another address of
  198.51.100.5 answered) `\\198.51.100.6\Media\USB1\Films\a.mp4`.
- **To file a path read from disk:** other address → main address first (`ShareHosts.canonical`, which also turns a
  mapped drive letter into its share), then place → key.

`ShareHosts.reachable` and `ShareHosts.canonical` do both steps, so the callers that already use them (library
entries' `file`, history, watched, rename, delete, new marks, the scan's `replaceSource(..., ShareHosts::canonical)`)
follow a move with no change.

Callers that take the **host** of a stored path to ask whether it answers must first swap key → place:
- `LibrarySync.scanShares`: the root from the index is a key; scan the place (`browser.shareRoot(place)` accepts a
  folder place).
- `VideoReach.check` (`PlayCheck.kt`, item 4): resolve the place's host, not the key's; `NoAnswer` names the place.
- `FilesScreen.connect` for a saved share, and the `Main.kt` start-up registration of saved shares.
The builder audits every other use of `ShareHosts.hostOf`, `LibrarySync.shareRootOf` and `File(<stored path>)` that
opens a file (not those that only use names or folder structure) and routes it through the swap.

Thumbnails and lengths are filed under the stored path: `ThumbnailStore.keyOf` swaps the path back
(`ShareHosts.canonical`) before hashing. Today some callers pass the reached path (`entry.file`), so without this every
thumbnail and length would be made again after a move. Thumbnails made earlier while another address answered are
made once more; those made under the main address stay. Known limit: thumbnails and made covers also include the
file's date, so if a disk's dates shifted in the move (FAT/exFAT, 5.6) they are made again once. History, marks,
folders, names, chosen covers and settings don't depend on the date.

### 5.3a What is shown
Wherever SkyWing shows an address (video details, the Folders page's drive list, a library share's label when it has
no name, scan problems), it shows the place: key → place only, not the other address that happened to answer. One
helper does it.

### 5.4 Change address…
- Where: on each saved share in Network shares, an icon button (pencil, accessible name and tooltip
  "Change address of <name>") beside the existing Remove. It moves into the Add network drive dialog's Edit later.
- A dialog (a `DialogWindow` like `PlaybackProblemDialog`, so it shows above the video):
  - Title "Change address of <name>".
  - Line: "Use this when the drive moved to a new address or its share was renamed. Its history, pictures, folders
    and settings stay."
  - Field "New place", hint `\\server\share or \\server\share\folder`, filled with the current place. Same address
    checks as today's field (`WindowsShareBrowser.shareRoot`).
  - **Check** button: runs the match (5.6) of this share's key against the new place and shows one line:
    "11 of 12 sample videos found there." or "None of <name>'s videos were found there." or the error (doesn't
    answer, can't open).
  - **Save** (enabled after a check that reached the place): writes the move, updates the saved share's address to
    the place, and starts a library update of that share. When fewer than the offer's bar match (5.6), the line
    under the field says "Few videos match. Save only if this is the same drive." and Save still works.
  - **Cancel** / Esc: nothing changes.
- Other addresses of the saved share: kept when the server stayed the same (only the share or folder changed);
  emptied when the server changed, with the note "Other addresses were for the old server." (they were addresses of
  the old server).

### 5.5 The offer
- When: after **Open share** succeeds on a root that is not a key or place of a library share (a library share's own
  root goes to 5.5a), and the pair isn't declined. Once per opened root per session. In the background; the listing shown to the owner doesn't wait.
- What it compares: each library share (SMB source in the index), up to 5, against the opened root, by the match in
  5.6. Only the best match that clears the bar is offered.
- Dialog (a `DialogWindow`):
  - Title "Is this <old name>?"
  - "<n> of <m> sample videos from <old name> (<key>) are here, with the same names, sizes and dates. Use <place> for
    <old name>? Its history, pictures, folders and settings stay."
  - **Use the new place** (primary): as Save in 5.4 (move, saved share's address if one has this key, library
    update). **Keep them apart**: stored in `declined`.
- **Add to library** on a root that is not a key or place runs the match first (or waits for Open share's check, a
  few listings). If it clears the bar, the offer shows instead of adding. If a library share already has the same
  name at another root and the match doesn't clear the bar, nothing is added: "A share named <name> is already in the
  library at <place>. Use another name, or Change address if it's the same drive." (Today the same name silently
  replaces the old share's videos, cutting them off from their history.)

### 5.5a Joining a copy (a drive already added again under a new name)
The owner added a moved drive again at its new place under a new name, so the library has two shares for one drive:
the **old** share (its history, pictures, folders, settings; filed under its key, which no longer answers) and the
**copy** (filed under the new place). Both are in the index, so the normal match works.
- When: after **Open share** succeeds on a root that is a library share with no move (the copy) and another library
  share with no move (the old one) clears the bar against it (5.6, sampling the old share). Also from Change address
  on the old share's saved share with the copy's root as the new place. Not when the pair is declined.
- Dialog (a `DialogWindow`):
  - Title "Is <copy name> the same drive as <old name>?"
  - "<n> of <m> sample videos from <old name> (<key>) are in <copy name> (<copy root>), with the same names, sizes and
    dates. Join them? <old name> keeps its history, pictures, folders and settings at the new place. Where you were in
    videos you watched in <copy name> is kept too."
  - **Join them** (primary) / **Keep them apart** (stored in `declined`).
- Join, in this order, each step safe to run again if SkyWing stops part-way (opening the copy again finishes it):
  1. Write the move: old key → copy root.
  2. Carry over the copy's history (positions, Continue watching, hidden from Continue) and watched marks: each record
     under the copy's root is filed under the key instead; where both have a record, the newer one is kept.
  3. Remove the copy's index entries and its saved share (if any); the old share's saved share takes the copy's
     address (created if missing, 5.2).
  4. Start a library update of the old share, which files the videos under the key.
- Not carried over from the copy: its thumbnails (made again under the key once), custom and virtual folders, folder
  names, views and new marks. The old share's own are the ones kept.

### 5.6 The match (folder listings only)
- Sample: up to 12 of the old share's videos from the index (path, size, date), spread across as many folders as
  possible. A share with fewer than 3 videos is never offered or checked (the Check line says so).
- For each sampled video, its path inside the key (`Films\a.mp4`) is looked up at the new place by **listing its
  folder** there. One listing per distinct folder, at most 12 listings per share. No file is opened: names, sizes and
  dates come from the listing (`Files.newDirectoryStream` attributes; the builder confirms no per-file open on
  Windows).
- A video matches when the name is equal (ignoring case), the size is equal, and the date is within 2 s, or differs by
  a whole number of hours up to 14 (FAT and exFAT disks keep local time, so a disk moved between devices can shift).
- The bar for an offer: at least 3 matches and at least 80% of the sample.
- A listing that fails (folder missing) counts as no match for its videos; a place that doesn't answer stops the
  check with the answer from item 4 (2.5 s per address).

### 5.7 A different drive at an old key
If the owner opens a root equal to a key that has a move (a new drive now sits at the old address with the same share
name), SkyWing says "<key> is where <name> used to be; it now lives at <place>." and doesn't open it. Opening it
would file the new drive's videos under the moved drive's key. Changing <name> back to its key lifts this.

## 6. Tests

Unit tests (no network; documentation addresses; injected listing):
- Swap: key → place → other address and back; folder place; move back removes; second key for the same place
  refused; whole-part matching (`USB` vs `USB2`); `\\?\UNC\` and mapped-letter paths; case.
- Store: round trip; missing or broken file → no moves; declined pairs kept.
- Match: equal; date within 2 s; whole-hour shift; size differs; name case; fewer than 3; 80% bar; one listing per
  folder and at most 12; a failed listing; the listing function is the only file access.
- Join: the move is written; history and watched records under the copy move to the key with the newer one kept;
  the copy's index entries and saved share go; running a half-finished join again finishes it; declined pairs aren't
  offered again.
- Callers: `VideoReach` resolves the place's host; the scan scans the place and files under the key (with a fake
  browser if the builder can inject one); the "different drive at an old key" refusal as a pure function.
- Existing tests stay green: `FolderOrganizerTest` (other addresses), `PlayCheckTest`, `WindowsShareBrowserTest`,
  `NetworkAndStabilityAutomationTest`.
Focused verify while working; full verify at the phase's end (`ShareHosts`, `FilesScreen`, `Main.kt` change).

By hand (owner, laptop): change the address of a real saved share to its other address and back; history,
pictures and folders stay. No automated test uses a real share or puts the loopback share in the library.

## 7. Calls made in writing this design (not yet the owner's)
- The bar: 12 samples, at least 3 and 80% matching; dates within 2 s or a whole-hour shift up to 14 h.
- At most 5 library shares compared per offer; once per opened root per session.
- Change address allows Save with few matches (with a warning); the owner knows the drive best.
- Other addresses are emptied when the server changes, kept when only the share or folder changes.
- A different drive at an old key is refused rather than joined (5.7).
- The pencil button beside Remove, until the Add network drive dialog takes it over.
- Thumbnails and lengths keyed on the stored path (5.3); the place shown wherever an address is shown (5.3a).
- A moved share always gets a saved share (5.2); Add to library checks for a match first and never silently replaces
  a same-name share (5.5); scans skip another key's place (5.2).
- A join carries over the copy's history and watched marks (newer wins), not its pictures, folders, names, views or
  new marks; the copy's saved share is removed (5.5a).

## 8. A drive already added again at its new place (owner, 2026-12-01)
Before this feature, adding a moved drive again either replaced the old share's videos (same name: their old paths
are gone from the index, so there is nothing to compare by size and date) or created a second share (another name:
the old share is still in the index and can be compared). The owner has the second case: item 5 rescues it by joining
(5.5a). The same-name case is a non-goal.

## 9. Left to the builder
Class and file names; the dialogs' exact layout within the existing `DialogWindow` / `SkyButton` patterns (the
`skywing-desktop-design` skill); how the sample is spread across folders; where the library update is started; the
log line for an unreadable store; wording polish that keeps the meaning.
