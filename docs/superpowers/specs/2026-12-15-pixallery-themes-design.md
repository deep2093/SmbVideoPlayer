# Pixallery themes in SkyWing, and four more owner requests (2026-12-15)

Supersedes the Themes section of `2026-12-14-compact-design-design.md` (the five themes); the rest of that spec stands.

The owner's words (2026-12-14, late):

> take all themes from pixallery and replace current all themes of skywing. check how theme works in picallery with
> day and night, glass effects and port it skywing. also in pixallery when clear glass applied bottom toolbar shrink to
> current bar. put this function in every theme in skywing.

> currently pixallery some themes have clear tinted options when applied make port this function to all themes all
> themes should have glass effects and also button to off glass effects. remove aurora theme. dont pot this one. also
> all themes should have day night function too like pixallery. also make blur toolbar when glass effects on.

> fast scroll button in videos and other section doesnt work properly. it drag really fast to bottom even though i am
> only on a or b alphabet.

> add haptic feed back when interacting with the app, remove side swipe to jump between different sections.

Source: Pixallery at `E:\Projects\Pixallery` (`core/designsystem/.../GlassTheme.kt`, `Glass.kt`, `Haptics.kt`,
`ui/shell/.../AppScaffold.kt`, `SettingsScreen.kt`). SkyWing's theme engine is an older copy of Pixallery's, so this is
mostly a port of Pixallery's newer values and rules onto SkyWing's `LibraryTheme`.

## Themes

- Six families from Pixallery, each with a Day and a Night look: **Ocean, Pearl, Gallery, Prism, Liquid Glass, Clear
  Glass**. Aurora is left out (owner). The five themes of the compact-design build go.
- Gallery and Prism take their colours from the covers on screen (Pixallery: from the photos). Their day looks need a
  light cover wallpaper (a white veil and pastel colours): `AdaptiveStyle.light`.
- Settings > Look & layout > Theme: six tiles, each split into its day and night look; under them **As the phone / Day /
  Night** (default As the phone).
- Saved: `theme` holds the family key, `theme_mode` holds SYSTEM / DAY / NIGHT. An old saved theme moves to the nearest
  family (my call): LIQUID_GLASS → Liquid Glass; MIDNIGHT, ONYX* → Pearl; GRAPHITE, CALM_DARK → Gallery; DAYLIGHT,
  LIQUID_DAY, PEARL_MIST, CALM_LIGHT, AURORA_GLASS_LIGHT → Pearl; EMBER, ADAPTIVE_VIVID → Prism; ADAPTIVE_MIDNIGHT,
  CRYSTAL_GLASS_LIGHT → Gallery.
- Pearl keeps Pixallery's lustre (a faint band of colour across the page); the other themes have no sheen (Pixallery's
  calm finish).
- Clear Glass keeps iOS blue for chosen things and green switches.

## Glass, in every theme

- **Glass effect** switch (on by default). Off: solid bars, menus and panels, no blur.
- **Clear / Tinted** (two-part switch) for every theme, shown while glass is on, as Pixallery does it: Clear is the
  theme's own see-through glass (default); Tinted puts a thick frost of the theme's colour under the bars' words (90%),
  readable over any cover. On Liquid Glass and Clear Glass it changes the film over the lens bars the same way.
- **The bottom bar blurs what scrolls under it whenever glass is on**, in every theme. Liquid Glass and Clear Glass keep
  their bending lens edges on Android 13+ and blur as well. The top bars sit above the page (nothing scrolls under
  them), so there is nothing for them to blur; they stay as they are.
- Left for later (owner told): Clear Glass's bars that turn dark or light with what is behind them, and the light that
  moves as the phone tilts. They need the screen behind the bar measured every frame and the motion sensor.

## The shrinking bottom bar, in every theme

- Scrolling down a library page shrinks the bottom bar to one pill: the page you are on. Scrolling up, tapping the
  pill or opening any other page (a section, a folder, a Folders tab, Downloads) brings the whole bar back. A switch in Look & layout, **Shrink the bottom bar while scrolling**, on by default.
- Pixallery also shows a Search circle beside the pill; SkyWing's search lives in each page's top bar, which stays on
  screen, so no Search circle (my call).

## Fast scroll (bug)

- Cause: the Videos list loaded 90 videos, then 60 at a time, and counted only those, so the scroller's bottom was the
  end of the B's. Fix: the list holds a place for every video (as Original folders already did); empty cards show while
  a far jump loads. Done in 4712c6d.

## Haptics

- Pixallery's `Haptics` (tap, toggle, tick, long press), played only when the phone's own touch feedback is on.
- On: bottom bar tabs, top bar buttons and ⋮, menu lines, cards and folders (tap and hold), switches, chips and two-part
  switches, theme tiles, the player's buttons, fast-scroll letter changes.

## Side swipe

- Swiping sideways no longer moves between the app's sections or between the Folders tabs. Tabs and the bottom bar do.

## Checks

- Theme catalogue test: six families, day and night each, stable ids, old ids move as above, readable text (4.5:1) and
  readable buttons in all twelve looks.
- Unit tests for the mode choice, the bar-shrink rule and haptics on the shared pieces where they can be checked;
  screen tests for the shrinking bar and the theme tiles; screenshots of every look on phone and tablet sizes.
- Full suite, lint, the GitHub build, install on the owner's devices.
