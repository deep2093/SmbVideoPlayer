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
