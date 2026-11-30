# SkyWing Windows: small batch (after next build Part 3)

Owner, 2026-12-01: "start small batch first finished that then we will start m4". Windows only, on top of Part 3
(`3c8b201`), branch `feature/windows-small-batch`. No Android files.

## Why

Requests the owner made while testing Part 3 on the OneXPlayer:
- the side menu should fold on Settings, like on actor pages, with one switch for every page;
- moving between sections should be smooth;
- every search box should be a search icon;
- artwork loading should show on every screen, and closing SkyWing during it should ask first;
- a Reset button so a fresh start doesn't mean deleting folders and registry keys by hand.

## What gets built

1. **Fold menu switch** (design shown 2026-12-01, approved by "start small batch").
   - A "Fold menu" toggle at the bottom of the side menu. It shows only in the wide-menu window class (1200 dp and up).
   - On: icons only on every page. Off: the full menu.
   - Folded, it is an icon with a tooltip. A screen reader hears "Fold menu" with its state, and Enter or Space flips it.
   - It is kept in `views.json` as `foldMenu`.
   - Actor pages no longer fold by themselves, and the Keep menu open pin is removed.
   - `keepMenuOpen` is still read and written unchanged, so an older SkyWing keeps its choice.
   - The menu glides between 240 and 72 dp in 200 ms, and the labels fade.
2. **Section change.** The new page fades in with an 8 dp rise in 200 ms; the old page goes at once.
   - Moving inside a section and the player don't animate.
   - With Windows' Animation effects off, both this and the glide are instant.
   - Focus behaves as today.
3. **Search icons.** "Search settings" and "Filter shortcuts" become `SearchButton`s.
   - Behaviour: click or Ctrl+F slides the box open, Esc clears and closes.
   - Settings: results still replace the list while the box has text, and ↑ ↓ Enter work as now.
   - The Settings button sits at the right of the "Settings" title. The shortcuts button sits at the right of the note.
   - The Change picture window's Name box stays a box (typing a name is that window's job).
4. **Artwork loading on every screen, and asking before closing.**
   - While a portrait lookup runs, the side menu shows "Loading artwork 12 of 40" with a thin bar, above Settings.
   - Folded, that line becomes a ring. With top tabs, the ring sits before Settings.
   - Clicking the line or ring opens Settings › Artwork, where Stop is.
   - Thumbnail making is not shown: it restarts by itself when cards show.
   - Closing the window during a lookup asks (wording approved by the owner):
     - **Artwork is still loading (12 of 40)**
     - If you close SkyWing now, loading stops.
     - Buttons: **Keep open** (Esc) and **Close anyway**.
5. **Reset SkyWing** (owner's answers, 2026-12-01).
   - Where: a third row under Settings › Help, "Reset SkyWing". Search "reset" finds it.
   - The row opens a popup with two choices (none picked at first) and Cancel / Reset (Reset stays greyed until one is picked).
   - **Reset pictures**: "removes all covers, portraits, photos you added and thumbnails. Your videos, folders, history
     and settings stay." It stops the lookup, then clears every artwork row with its images (`clearAll`) and the
     thumbnail cache. Settings, the StashDB key and the library stay. No restart.
   - **Reset everything**: "removes everything SkyWing saved (library, pictures, watch history, settings, StashDB key and
     network drives). SkyWing restarts and you set it up from the start."
     - First it stops the lookup, the thumbnail job and the player.
     - It deletes the preference tree `com/skywing/desktop` (the StashDB key with it), and `artwork`, `library`,
       `motion-scripts` and `playback-logs` under `%LOCALAPPDATA%\SkyWing`.
     - It keeps `browser` (a 352 MB download, not your data).
     - It doesn't touch Windows' own mapped drives or saved Windows passwords.
     - Then it starts SkyWing again and exits without saving anything on the way out.
     - If the new start can't be launched, SkyWing just closes.
   - Under both choices: "Your video files are never touched. This can't be undone."

## Calls I made (the owner can change them)

- **No backup copy before a reset.** The owner asked for a fresh start, and a backup would keep the StashDB key in a file.
- **Thumbnails don't count as "artwork loading".** No line, no close popup: they are made again when shown.
- **Fold menu off by default.** So actor pages now open with the full menu until the switch is on.

## Approaches considered

- **Section change:**
  - Fade-in only, chosen: one page drawn at a time.
  - A cross-fade (rejected): two big grids drawn together, and both pages would fight over Ctrl+F and the focus.
- **Reset everything:**
  - Delete and restart, chosen: no stale state in memory.
  - Clear each store in place (rejected): every store, cache and composition local would need its own reset, and a
    missed one leaves old data in the window.
- **Reset row:**
  - A row that opens the popup directly, chosen: the owner asked for "own row under Help".
  - A Reset page with a button on it (rejected): an extra click.

## Checks

- Every change is written test-first.
- Then one independent review, layout pictures at 680, 1024, 1280 and 1440 dp and maximised in two themes, and the full
  verify (`verify.ps1 -Mode full`).
- Frame times while switching sections, before and after, on the large test library.
- Reset tests run only on the isolated preferences and data folder that the test setup already redirects.

## Add-ons (owner, later on 2026-12-01)

After a test on the handheld, the owner asked: "I can't scroll any page with touch. Make this app touch friendly …
Every page, section should be touch friendly. Also there should be back button to go back in pages. Make play button
just icon remove play all button also add select button in 3 dot menu also move view toolbar in 3 dot menu. Check why
internet portrait takes too long on window app". Shown a sketch of the buttons, the owner answered "Yes, every page".

### Finger scroll

- **Cause.** Windows gives SkyWing a finger as mouse input, and Compose 1.8.2's scrolling never scrolls on a mouse drag
  (`Scrollable`'s `CanDragCalculation` rejects `PointerType.Mouse`). So no list, grid or page scrolls by finger.
- **Design.** `Modifier.fingerScroll(state, orientation)` on every scrolling list, grid, row and page. At each press it
  asks whether the press is a finger that Windows turned into mouse input (`LocalFingerPress`, by default the cursor
  check `InputModes` already uses). For a finger, a drag past the touch slop along its own direction scrolls the state;
  the moves are consumed, so the card under the finger isn't opened; letting go with speed glides on with Compose's
  default fling, and a finger on a gliding list stops it. A drag a child already took (a row inside a page, a slider) is
  left to the child. A mouse drag does what it did.
- Box selection on grids stays mouse-only.

### Back arrow

- One Back arrow at the top of the side menu (left of the SkyWing mark on the wide menu, above it when folded) and at
  the left of the top tabs. It does what Esc, Alt+← and the mouse's back button do (`shellBack`).
- Greyed only when Back has nowhere to go: the page before is this page, nothing is picked, and a Folders page is at
  its top (Files and Settings keep it on; there it may do nothing at their top level).

### Page buttons (every page that has them)

- Play all becomes a round accent ▶ icon named "Play all" (tooltip and screen reader).
- Actor and Studio pages: the first button (Play newest or Resume) becomes the round ▶, named with its label; the Play
  all button goes (Play all stays in ⋮); Shuffle stays.
- The ⋮ starts with **Select** (starts selecting with nothing picked; the bar shows "0 selected") and **View ›** (the
  View menu's items), then what it had. The View button leaves the bar. Select comes back only here: card menus stay
  without it (Part 2).

### Portrait lookup time

- Android and Windows both look up one name at a time with a 1.2 s pause, so the pause isn't the difference. Measured
  before anything changes: one perf-log line per looked-up name with the search, download (ms and kB), decode and save
  times. No names, keys or addresses. A lookup with the owner's key is run only with the owner's OK.

## Polish (owner, after the handheld test of the add-ons)

The owner wrote: "shuffle button should be shuffle icon only everywhere", "no back button in setting still", "all of
these selected section highlighted borders radius should match main box radius … should do this to every box in app",
"instead of showing unselect, play, mark watched and other button full text can we just use button? … current buttons
look too big", "mark unwatched button should only come if app can tell this videos already been played fully like 85%
or 90%", "remove add this to folder text just icon should be fine from everywhere", "remove unselect button from
everywhere as we already have x", "match the radius everywhere … it should be one radius shape everywhere", "when i open
setting it just opens without any kind of animation make it animation and smooth". Shown three bar styles, the owner
chose **icons only**. Hold-and-drag to select waits for after the phases (owner: "can add this in another phase").

### Approaches (bar buttons)

- **Icons only** (chosen): round icon buttons; the name shows as a tooltip on hover, after a finger holds the button, and
  to screen readers. Smallest bar; fits a handheld without ⋮.
- Icon with a small name under it: readable without hovering, but nearly as wide as today's buttons.
- Icons for the common actions and words for Delete only: two styles in one bar.

### Design

- **Selection bars** (Videos, every Folders page, actor and Studio pages): each action is a round icon button with a
  thin ring, at the touch size. Delete is drawn in the danger colour. Icons: Select all ✓✓ (new), Play ▶, Shuffle
  (the Shuffle icon, not Queue), Mark as watched 👁, Mark as unwatched 👁̸, Add to folder (folder +), Add to virtual
  folder (stack +, new), Add to Custom folders (+), Hide and Take out (⊖), Delete 🗑. What doesn't fit still goes into
  ⋮, where the words stay. Menus keep their words everywhere.
- **No Unselect all.** The ✕ ends selecting. Select all shows only while something on the page isn't picked.
- **Shuffle is an icon** wherever it is a button (actor and Studio headers: a round icon next to the round ▶).
- **A finger holding an icon button** (half a second) shows its name, and letting go then doesn't press it. Every
  icon-only button gets this, not only the bars.
- **Watched.** A video counts as watched once it has played to **90%** of its length (was: its last 30 s), or when you
  mark it. The same line drops it from Continue watching and from Resume. Android uses its last 10 s, so the two apps
  differ here (owner's choice). Records saved under the old rule between 90% and the last 30 s leave Continue watching
  without a watched mark; nothing is migrated.
- **Mark as watched** shows only when a picked video isn't watched; **Mark as unwatched** only when one is.
- **Settings Back arrow, two panes.** The page gets the arrow before its breadcrumb, as one pane has. It goes back to the
  Settings page you were on before (Settings keeps the pages you opened, while it stays open); with none, it leaves
  Settings to the section before, as Esc does. Esc, Alt+← and the mouse back button do the same. It is named for where
  it goes ("Back to Appearance", "Back to Home"); with nowhere to go it isn't shown.
- **Settings opens smoothly.** Measured first: frames are captured while Settings opens, to see whether the 0.2 s fade
  is drawn at all. If its first frames are slow, the fade starts after the first frame is drawn. Switching between
  Settings pages fades and rises the same way. With Windows' animation effects off, nothing moves.
- **One corner system.** Three sizes only: `SkyRadius.control` 8 dp (buttons, fields, chips, list rows, small tiles,
  badges), `card` 12 dp (cards, bars, tab switches, picture tiles), `panel` 16 dp (panels, popups, the player's control
  panel). Circles only for round icon buttons, dots and avatars; thin progress lines keep half their height. Something
  that sits inside a box with a gap smaller than the box's corner takes the box's corner minus the gap
  (`SkyRadius.inner(outer, gap)`, at least 4 dp), so the curves run side by side. The pill bars (selection bars,
  Virtual/Custom switch, the undo note) become 12 dp boxes. A source test keeps hand-picked corners out.
