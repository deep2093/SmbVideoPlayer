# Banner Sizes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.
> Steps use checkbox (`- [ ]`) syntax for tracking.

**Status: the sizes are gone again (2026-12-17).** They were built ("yes look ok can build it") and tried on the owner's
tablet and phone as version 1710. Then the owner: "let remove xl all together on phone and tab as both are marginally
bigger. instead default is standard and bigger as an option toggle. dont make 2 toggles for tab and phone instead use one
toggle for both." So there is one switch again, **Bigger banner**, off at first: about a fifth taller, on the device it is
switched on (saved as `large`, as before the sizes; what 1710 saved is not read). A phone on its side keeps its height.

Kept from this work: a new height shows at once and when the device turns (points 8 and 9 below), and coming back from
Settings Videos is where the banner was left. The rest of this page tells how the sizes were built, and no longer how the
app is.

Left as it is (small, older than this work): a switch row in Settings tells a screen reader its name, and the switch at its
end tells on or off, as two things instead of one; so for every switch in Settings (`SwitchRow`).

**Goal:** Two settings, Phone banner size and Tablet banner size, each Standard, Bigger or XL with a small picture of it,
in place of the "Bigger banner" switch.

**Architecture:** One enum, `BannerSize`, and two saved choices that fall back on the old switch. Every height stays in the
one pure function that has them today, `bannerHeight`; the small pictures in Settings are drawn with the same function, so
they cannot differ from the banner.

**Tech Stack:** Kotlin, Jetpack Compose 1.8.2, SharedPreferences, JUnit, Compose UI tests. No new dependency.

**Spec:** the owner's brief of 2026-12-17 (section 1) and its seven pictures. Of the two tablet XL pictures the taller one
(42 %) counts. Mockup with sample pictures: the owner's private page "SkyWing banner sizes".

## 1. What it does

| Screen | Standard | Bigger | XL |
|---|---|---|---|
| Phone upright | as today: width x 1.08 + 44 dp, 300 to 520 dp, plus the bars above | as today: x 1.18, plus the bars | x 1.25, plus the bars; at most 78 % of the screen's height (bars included) and Bigger + 40 dp |
| Tablet upright | as today: the smaller of 42.5 % of the width and 64 % of the height, 440 to 820 dp | as today: x 1.18 | 42 % of the screen's height, without the other limits |
| Tablet on its side | as today (same rule) | as today: x 1.18 | x 1.25; at most 78 % of the screen's height and Bigger + 40 dp |
| Phone on its side (under 540 dp high) | as today: 86 % of the height | the same | the same |

XL is never smaller than Bigger. Worked out for the screens the existing tests use:

| Screen | Standard | Bigger | XL |
|---|---|---|---|
| Phone upright, 411 x 914 dp, 88 dp of bars | 576 dp (63 %) | 664 dp (73 %) | 698 dp (76 %) |
| Tablet upright, 1056 x 1691 dp | 449 dp (27 %) | 530 dp (31 %) | 710 dp (42 %) |
| Tablet on its side, 1691 x 1056 dp | 676 dp (64 %) | 797 dp (76 %) | 824 dp (78 %) |
| Phone on its side, 914 x 411 dp | 353 dp (86 %) | 353 dp | 353 dp |

So on a tablet on its side XL is only 26 dp taller than Bigger: the 78 % limit stops it there.

**Calls made here (the owner can change them):**

1. The banner's own layout picks the setting: 600 dp wide or more is a tablet, narrower a phone. So a narrow window on a
   tablet (split screen) follows the phone size, as its centred buttons already do.
2. Both settings are on every device, and each device keeps its own choice. The row that counts here says "In use on this
   phone" or "In use on this tablet"; the other says "For tablets" or "For phones".
3. "Bigger banner" on becomes Bigger for both, off becomes Standard. The old value is read, never rewritten, so going back
   to an older version of the app finds its switch as it was.
4. The tablet's small pictures are drawn the way the tablet is held, and upright on a phone.
5. The top left corner of Videos stays empty, as the owner asked on 2026-12-16. The brief's pictures show a "Videos" label
   there; its text does not ask for one.

**Decided while building:**

6. The small pictures are at most 150 dp wide each, and the chosen one has a ring, a lighter fill and a bolder word but no
   tick, as in the mockup the owner approved.
7. The banner in them is drawn in the theme's accent. The accent's fill, which the theme tiles use, is nearly clear glass in
   the glass themes, and the sizes could not be told apart (`ControlPaletteTest` checks every look).
8. The banner's videos depend on the library, the folders and the order only, no longer on every setting of the page, so a
   new size never empties it for a moment.
9. Coming back from Settings you are where you left the banner. Videos is built anew then and the banner arrives after the
   list, so anyone who had scrolled part of the way over it came back below it, the new size out of sight
   (`StayAtTopWhenARowArrives`; found by the review).

**Open, for the phone:** the 88 dp of bars above are the tests' phone. The owner's phone was measured on 2026-12-17: 384 x
832 dp, a status bar of 40 dp, so 104 dp of bars where the page has its line of buttons over the banner (Cinema Glass and
the like). Worked out with the app's own rule, Standard is 562 dp there, Bigger 645 and XL 649: the 78 % limit (bars
included) leaves XL under 1 mm taller than Bigger. The rule is the owner's, so it stands until the owner has tried it. With
a limit of 84 % for phones XL would be 677 dp, about 6 mm over Bigger. The tablet is not touched by it.

**Left as it is (small):** the small pictures show one fixed phone and one fixed tablet, so on a smaller tablet (800 x 1280
dp) Bigger and XL are closer together than their pictures; in a narrow split window on a tablet the note says "In use on
this phone"; at Android's largest letter size (2.0) the name "Standard" is cut on its tile.

**Not in it:** other sizes or a slider, a size for a phone on its side, sharing the choice between devices.

## Global Constraints

- The banner starts at the very top, behind the status bar and the floating bars, and grows downwards only.
- `ContentScale.Crop` and the picture's proportions stay; so do the fades (`BannerFoot`, `BannerFootOnLight`), which are
  shares of the height. Nothing darker or more faded at the top (owner, 2026-12-16).
- Controls: centred on phones, at the start side on tablets.
- Every theme, the animations, swiping, the automatic turning and playing work as before.
- A change shows at once, without a restart, and the height is worked out again when the device turns.
- Tests run on the emulator only, never on the owner's devices; sample videos only.

## Review Focus

- A short phone (360 x 640 dp) or a small tablet: the limits would make XL smaller than Bigger. (Task 1)
- Half of a tablet's screen (845 x 1056 dp): upright, but low. (Task 1)
- A saved size this version does not know. (Task 2)
- Nightwave's poster row and Sugar Pop's card at XL: the words and buttons stay clear of the picture's frame. (Task 2)
- The size is changed while Videos is scrolled down, or the device is turned. (Task 4)

## Tasks

### Task 1: The heights

**Files:** modify `ui/VideosBannerModel.kt`, `ui/VideosBanner.kt` (`bannerHeight`); create
`test/.../ui/BannerSizeTest.kt`; adapt `FullScreenAndClearGlassTest`, `StudioVideosTest`, `CinemaTabletTest`.

**Interfaces:** produces `enum class BannerSize(val label: String) { STANDARD("Standard"), BIGGER("Bigger"), XL("XL") }`
and `internal fun bannerHeight(width: Dp, screenHeight: Dp, bleed: Boolean, rise: Dp, size: BannerSize = BannerSize.STANDARD): Dp`.

- [x] **Step 1: Write the failing tests.** With `tall(width, height, size, rise = 88)`:
  - `(411 * 1.08f + 44f) * 1.25f + 88f` for 411 x 914 at XL, and at most 40 dp over Bigger;
  - `860 * 0.78f` for 411 x 860 at XL (Bigger is 664 there);
  - XL equals Bigger for 360 x 640, 700 x 1200 and 845 x 1056;
  - `1691 * 0.42f` for 1056 x 1691 at XL;
  - `1056 * 0.78f` for 1691 x 1056, and `820 * 1.18f + 40f` for 2600 x 1600;
  - one height, `411 * 0.86f`, for 914 x 411 at all three;
  - Standard <= Bigger <= XL over a grid of widths 320 to 2600 and heights 320 to 1700, with the page and as a card.
  The existing tests keep their numbers; only `large = true` becomes `size = BannerSize.BIGGER`.
- [x] **Step 2:** Run `:app:testDebugUnitTest --tests '*BannerSizeTest'`. Expected: it does not compile.
- [x] **Step 3: Implement.** Split today's `when` into the plain height and the inset that is added once (`rise` on a phone's
  page, else 0), return early for the low screen, then: `BIGGER` = plain x `BANNER_LARGE` + inset; `XL` = the larger of
  Bigger and, upright at 600 dp or wider on the page, `screenHeight * 0.42f`, else the least of plain x 1.25 + inset,
  `screenHeight * 0.78f` and Bigger + 40 dp.
- [x] **Step 4:** Run the four test classes. Expected: PASS.
- [x] **Step 5: Commit** `"Banner sizes: the heights of Standard, Bigger and XL"`.

### Task 2: The two choices, and the old switch

**Files:** modify `ui/VideosBannerModel.kt` (`BannerSettings`, `BannerPrefs`), `ui/VideosBanner.kt`, `ui/VideosScreen.kt:320`;
tests `VideosBannerModelTest`, `StudioVideosTest`.

**Interfaces:** `BannerSettings.phoneSize` and `.tabletSize` in place of `large`;
`internal fun bannerSizeOf(saved: String?, wasLarge: Boolean): BannerSize`; `BannerPrefs.setPhoneSize(BannerSize)` and
`setTabletSize(BannerSize)`, keys `size_phone` and `size_tablet`; `VideosBanner(phoneSize, tabletSize)` in place of `large`.

- [x] **Step 1: Write the failing tests.** `bannerSizeOf(null, true)` is BIGGER, `(null, false)` STANDARD, `("XL", true)` XL,
  `("STANDARD", true)` STANDARD, `("HUGE", false)` STANDARD. In `StudioVideosTest`: at XL Nightwave still has room for its
  posters, and the poster is no smaller than at Bigger.
- [x] **Step 2:** Run both classes. Expected: they do not compile.
- [x] **Step 3: Implement.** `load` reads each size through `bannerSizeOf(prefs.getString(key, null), prefs.getBoolean("large", false))`.
  In `VideosBanner` the size is `if (wide) tabletSize else phoneSize`.
- [x] **Step 4:** Run the whole unit suite. Expected: PASS.
- [x] **Step 5: Commit** `"Banner sizes: one choice for phones, one for tablets, taken over from Bigger banner"`.

### Task 3: The settings with their small pictures

**Files:** create `ui/BannerSizeRow.kt`; modify `ui/SettingsScreen.kt` (`BannerPage`), `ui/SettingsPages.kt:59`; test
`androidTest/.../SettingsScreenTest.kt`.

**Interfaces:** `@Composable internal fun BannerSizeRow(title: String, note: String, phone: Boolean, landscape: Boolean, selected: BannerSize, enabled: Boolean, onSelect: (BannerSize) -> Unit)`.

- [x] **Step 1: Write the failing test** `theBannerHasASizeForPhonesAndOneForTablets`: with `on` and the old `large` set, both
  rows show Bigger chosen; a tap on XL in the phone row saves `size_phone = XL`, leaves `size_tablet` unset and the tablet
  row on Bigger. "Bigger banner" is gone from the page and from the search; both new rows are found by it.
- [x] **Step 2:** Run the class on the emulator. Expected: FAIL, the rows are not there.
- [x] **Step 3: Implement.** Three tiles side by side, each one `selectable` with `Role.RadioButton` inside a
  `selectableGroup()`, named "Phone banner size, XL"; ring and tick as on the theme tiles (`ThemeSwatchRow`), dimmed while
  the banner is off. Inside: a small screen (411 x 914 dp with 88 dp of bars, or 1056 x 1691 dp, turned when `landscape`),
  the banner as a block of the theme's accent that fades at its foot, its height `bannerHeight` over the screen's height,
  and faint cards below. The group's footer gains "Each device keeps its own sizes. A phone on its side shows the banner as
  before."
- [x] **Step 4:** Run the class. Expected: PASS.
- [x] **Step 5: Commit** `"Banner sizes: choose them by picture in Settings"`.

### Task 4: On screen, both ways up

**Files:** test `androidTest/.../VideosBannerTest.kt`.

- [x] **Step 1: Write the tests.** `theBannerTakesItsNewSizeAtOnce`: Videos is showing, the size is saved, and the banner's
  height becomes that of `bannerHeight` for the window without anything being opened again, also when the list was scrolled
  down. `theBannerFollowsTheScreenWhenItTurns`: the same page with a window of 1056 x 1691 dp, then 1691 x 1056 dp, then
  back: 42 %, 78 % and 42 % of the height, starting at the very top each time.
- [x] **Step 2:** Run them, then break `if (wide) tabletSize else phoneSize` once to see both fail. Expected: PASS, FAIL, PASS.
- [x] **Step 3: Commit** `"Banner sizes: tests for changing it and for turning the device"`.

### Task 5: The whole check and the app file

- [x] **Step 1:** `:app:testDebugUnitTest :app:lintDebug`, then the whole `:app:connectedDebugAndroidTest` on the emulator.
  Expected: all pass (before: 581 unit tests; 297 on the emulator, 17 skipped), lint 0 errors.
  Result: 590 unit tests before the review's fix and 591 after it, 0 failed; 304 on the emulator (skywing_test, Android 16, API 36), 0 failed, 17 skipped; lint 0 errors, 257 warnings.
- [x] **Step 2:** Look at it: the emulator at the tablet's size (`wm size 1848x2960`, `wm density 280`) and at a phone's, with
  the sample videos of `onVideosTheBannerRunsEdgeToEdgeBehindTheTopBar`, all sizes, both ways up, in a dark and a light
  look and in one Studio theme. Then `wm size reset` and `wm density reset`. The pictures go to the owner.
- [x] **Step 3:** One independent review (`ecc:kotlin-reviewer`) of the branch since `f510d586`, with the Review Focus above.
  Important findings are fixed test first.
- [x] **Step 4:** Push, and build the APK (optimised, as 1708 and 1709 were, with the smoothing engine's files checked).
- [x] **Step 5:** With the owner's OK: install it on the tablet. The owner checks each size upright and on its side, turning the
  tablet, the previews in Settings, and that a film plays smoothly.

## Order of the work

1. The sharp banner's server part: the owner merges it, then the release, then the NAS update. It needs nothing from here.
2. This plan, on the same branch as the sharp banner (`feature/android-banner-pictures`), so both come in one APK.
3. The phone's build on GitHub, when the owner asks for it.
4. Build 2 (guided artwork setup and fingerprint unlock), in its own session, on top of this: it changes the same settings
   files.
