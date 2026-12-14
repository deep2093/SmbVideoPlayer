# SkyWing design phase, part 1: compact and clean, five new themes

Owner's request (2026-12-14): menus, toolbars and the player have too many buttons; make the app compact, clean and
easy, screen by screen; replace all themes with five modern ones, one like liquidglass.onemorethink.dev; nothing
misaligned; test on the PC's emulators. Earlier the same day: Change cover and the review window are too busy (short
words, compact, big pictures), "Reject all" is hard to find.

## The rules everywhere

- **Nothing is lost.** Every action stays; the rarely used ones move one tap deeper ("More…").
- **Menus show at most 5 lines**, then "More…". "More…" swaps the menu to the rest, with "← Back".
- **Taps do the obvious thing**, so the menu doesn't repeat them: no "Play" or "Open" in menus.
- **A top bar shows at most 3 icons:** Search, the page's one main action, and ⋮. On tablets too.
- **Downloads shows only while something downloads.** Otherwise it lives in ⋮.
- **Short words.** "Hide" instead of "Take out of this list"; no explanations under switches.

## Long-press menus

Video (today 12 lines):
```
Play from start
Change cover
Download
Select
More…
  Rename · Cut · Copy · Paste
  Details · Delete… · Hide
```
In "Continue watching", "Remove from Continue" comes first.

Original folder (today 12 lines, two of them do the same thing):
```
Change cover
Fetch posters
Fetch scenes
Download
More…
  Select · Rename · Cut · Copy
  Paste · Details · Organized ✓
  Hide
```

Custom folder and Virtual folder (today 8 each):
```
Change cover
Choose folders and files
Download
Rename
More…
  Select · Organized ✓ · Hide
  (Virtual: Scan now)
```

A file in Files (today 10):
```
Download
Rename
Details
Select
More…
  Cut · Copy · Paste · Delete… · Hide
```
All nine hand-made menus use one shared menu, so they look and behave the same.

## Top bars

```
Before:  SkyWing      🔍 ＋ ▶ ⋮ ⬇
After:   SkyWing          🔍 ＋ ⋮
⋮ = Play all · View… · Refresh
```
- **"View…"** opens one small sheet with Sort, Grid or List, and Card shape. Today those are three separate items.
- **The main action per page:**
  - Custom: ＋
  - Virtual: ＋
  - Original: ＋ Add folders
  - An opened folder: ▶ Play all
  - Videos, Files, Phone: none
- **Fix:** the Virtual sub-folder's "Sort and folder options" menu, which opens empty today.

## The player

```
← a1.mp4                      CC  ⋮
      ⏮   ⟲10    ▶    ⟳10   ⏭
34:37 ━━━━━━━━━━━━━━━━━━━●━━ 34:40
1×  ◎60  ⤢  ⟳  ☰  🔒
```
- **The bottom row becomes small icons without pills or labels.** Only speed ("1×") and 60 fps ("◎60") keep a short label. It takes about half the space of today's six pills.
- **⏮ ⏭ show only** when the queue has more than one video.
- **Picture-in-picture moves** from the top bar into ⋮.

The ⋮ panel, narrower (280 dp instead of 320) and shorter:
```
Playback                         ✕
Hold to speed up  [1.5×][1.75×][2×]
Picture in picture  ○        Start
Keep playing in calls          ●
Smooth HDR (test)              ●
Show frame rate                ○
Reset zoom
Advanced ▸  (smoothing, tests, GPU)
```
- **No sub-lines.**
- **Rows are 44 dp tall.**
- **"Advanced" stays closed** until tapped.

## Change cover and the review window

- **Change cover:** tabs as small chips at the top, then the search box, then results as big pictures in a grid: 2 across on a phone, 4 on a tablet. The title and service sit under each picture in one line. The long explanation is gone.
- **The review window:**
  - your file on the left and the suggestions on the right, as now;
  - "Use this" as a filled button in the theme's colour;
  - "Not this one" as a plain button;
  - "Reject all for this file" as a clear button at the row's top right, not small text;
  - words cut to a few.

## The five themes (all of today's eight are removed)

1. **Liquid Glass:**
   - near-black background with soft colour glows taken from the covers on screen;
   - bars, the dock, menus and cards are frosted glass: blurred, lightly tinted, with a thin bright rim;
   - 24 dp corners, white text.
   - The glass is drawn with what the app already has (blur and the lens shader). Android 10 and 11 get a clear tint instead of blur.
2. **Midnight:** pure black (good for OLED screens), dark-grey cards, electric-blue accent, flat, no glass.
3. **Graphite:** soft dark grey, calm teal accent, rounded tonal cards.
4. **Daylight:** light and clean, white cards, indigo accent, soft shadows.
5. **Ember:** warm dark, amber-to-coral accent, for a cinematic look.

The theme page shows five preview tiles. One switch, "Glass effect", appears only for Liquid Glass. The blur slider goes. Each old saved theme moves to the nearest new one: the glass themes to Liquid Glass, Onyx to Midnight, Calm to Graphite, and the light ones to Daylight.

## The sweep, and how it's checked

- **Every screen in every theme**, on a phone-size and a tablet-size emulator: Phone, Folders (three tabs and an opened folder), Videos, Files, Settings and its pages, the player, Change cover, the review window.
- **What I look for:** crowded rows, misalignment and text cut off, fixing each one found.
- **Tests:**
  - every menu's lines, before and after "More…";
  - at most 3 top-bar icons;
  - the player panel's width;
  - the theme list and the moving of old saved themes;
  - the review window's buttons in line (that test exists).
- **Screenshots:** one of each theme on the main screens, sent to the owner.

## Order

1. Themes
2. Menus and top bars
3. The player
4. Change cover and the review window
5. The sweep on both emulators
6. One independent review, all tests, push, the app's CI, install on the tablet and phone

## Not in this part

- **The guided first-time artwork setup** comes next, as part 2.
- **Kept as they are:** the bottom dock's five places and the Phone folder dialog, which has only 4 items.

## Approaches considered

- **A. Five lines plus "More…" in the same menu (chosen).** Small change, nothing lost, works the same on phone and tablet.
- **B. A bottom sheet with an icon grid** (like a photos app). Modern, but bigger, and it covers half the screen on a tablet.
- **C. Delete rarely used actions.** Cleanest, but it loses features the owner may need.

**My calls**, open to change:
- which 4 or 5 lines stay on top in each menu;
- the theme names and accent colours;
- the slider removed;
- no separate builder check and no separate plan document, to keep usage low. The order above is the plan.
