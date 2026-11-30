# Next build Part 3: new themes, Settings redesign, Artwork in five parts, Keyboard shortcuts

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the owner-approved Part 3 mock-ups (9 boards, approved 2026-12-01) in SkyWing Windows.

**Architecture:** Themes stay one `SkyColors` token set per theme; six new palettes replace the five old ones and
the adaptive cover tint goes. Settings keeps its two-pane / sliding layout but gets groups, a search index, a
breadcrumb, a second level (the Artwork parts) and focus return. The shortcut list becomes one table that the
player's key handler reads, shown on its own page.

**Tech Stack:** Kotlin/JVM 17, Compose Desktop 1.8, JUnit 5 + Compose UI tests, `windows\tools\verify.ps1`.

**Spec:** the approved mock-ups (boards 1–9) and the owner's words: "4-6 new themes designed from scratch (modern,
easy on the eyes) replace all current ones; the saved choice moves to the nearest new theme" (Adaptive removed too);
"Settings redesign: sort, move and rename every setting by what it is used for, new layout; includes the search box,
breadcrumb and focus return; leaves room for M4 network drive and M5 Performance page"; Artwork split "like
Android's Review matches / Automatic artwork / Online matching / Thumbnails / Advanced"; "a setting that lists every
shortcut (player and app)". Astryx (meta/astryx) used for ideas only: a colour ladder and a readability test per theme.

## Global Constraints

- Change `windows/` only (plus `docs/`). No Android files, workflows or Gradle files.
- Keep the preference node `appearance`, key `theme`. Never rewrite a saved theme at load; only a pick writes it.
- Keep per-file settings, the MSI upgrade identity, native payload hashes and legal notices. x64 only.
- Generic names only in code, tests and docs (no media, performer, user path or host names).
- Text contrast ≥ 4.5 : 1, focus ring ≥ 3 : 1, for every theme (WCAG 2.2 AA).
- Touch targets ≥ 44 dp with touch input (existing `Adaptive.minTarget`).
- Nothing is pushed until the owner says "push".

## Review Focus

1. A saved id from any earlier build (M2 glass ids, M3 ids) lands on its new theme, and the stored value is unchanged.
2. A search with no match says "No settings match" and Esc clears it; a match on a part hidden today (artwork off)
   still opens its page and shows why the setting is not there.
3. Narrow window: Artwork part → Back → Artwork list → Back → Settings list, and the keyboard focus is on the row
   that was opened each time.
4. Review matches with nothing waiting: the row is disabled and says so; it never opens an empty window.
5. Switching theme while a menu or dialog is open repaints both, with no crash (no adaptive state left behind).

---

### Task 1: Six new themes, migration, readability test

**Files:**
- Modify: `windows/src/main/kotlin/com/skywing/desktop/ui/theme/Tokens.kt` (palettes), `SkyTheme.kt`, `Main.kt`,
  `ChangeCoverDialog.kt`, `Covers.kt`, `SkyUi.kt`, `SettingsScreen.kt` (`ThemeChoice`, `AppearancePage`)
- Delete: `windows/src/main/kotlin/com/skywing/desktop/AdaptiveTheme.kt`, test `WallpaperTest.kt`
- Test: `SkyTokensTest.kt` (rewrite), new `ThemeContrastTest.kt`, `PortSettingsTest.kt` (drop the adaptive and
  cover-colour cases), `AccessibilitySemanticsTest.kt`

**Interfaces:**
- Produces: `SkyPalettes.Graphite|Dusk|Ember|Ink|Paper|Mist: SkyColors`; `SkyTheme(id, label, mood, colors)`
  (no `adaptive`, no `withAccent`); `skyThemes` in the order GRAPHITE, DUSK, EMBER, INK, PAPER, MIST;
  `SkyThemeStore.themeFor(id: String?): SkyTheme` unchanged in shape.

Colours (from the approved ladders; stroke white 8 % on dark, black 8 % on light; `accentSubtle` = accent at 16 %;
`focus` = accent; scrim black 55 %):

| id | label | base | layer1 | layer2 | layer3 | control | text | textSecondary | textDisabled | accent | onAccent |
|---|---|---|---|---|---|---|---|---|---|---|---|
| GRAPHITE | Graphite | 0E1114 | 13161A | 191C21 | 212529 | 292D32 | EFF0F2 | B2B6BC | 6E7277 | 6EADFE | 0D1014 |
| DUSK | Dusk | 0D1220 | 111727 | 181E2E | 202637 | 282F3F | EDF0F7 | B0B9CE | 6C7488 | A5A8F8 | 0B1120 |
| EMBER | Ember | 16100C | 1C1511 | 231C17 | 2B241F | 342C27 | EDEAE8 | BCB2AC | 78706A | EFB05C | 19120E |
| INK | Ink | 000000 | 07080A | 0F1113 | 171A1C | 212326 | EAEBEC | AEB1B5 | 66696C | 48CFC8 | 0B0D10 |
| PAPER | Paper | F3F2F1 | F8F8F6 | FEFDFC | FFFFFF | E7E6E4 | 201E1A | 5D5A56 | 979590 | 2466C3 | FFFFFF |
| MIST | Mist | E0E3E7 | E7EAEC | EFF1F4 | F4F7F9 | D5DADE | 1B2127 | 50585E | 858D94 | 6250B2 | FFFFFF |

Status: dark themes danger F7726B, success 65C98C, warning F4B352; light themes danger C32A28, success 167645,
warning A25C01. Moods: the one-line texts of board 1.

Migration (`themeFor`): DARK, ADAPTIVE, LIQUID, SKYWING_CRYSTAL_DARK, ADAPTIVE_GLOW, ADAPTIVE_MIDNIGHT,
ADAPTIVE_VIVID → GRAPHITE; MIDNIGHT, SLATE → DUSK; OLED, AMOLED → INK; LIGHT, SKYWING_AURORA_LIGHT, LIQUID_GLASS →
PAPER; null or unknown → GRAPHITE.

- [ ] **Step 1: Write the failing tests.** `ThemeContrastTest.everyThemeReadsAtTheWcagMinimum` checks, per theme, the
  ten pairs of board 2 with the WCAG 2.2 relative-luminance formula (text on base / layer2 / the selected row
  (accentSubtle over layer2) ≥ 4.5; textSecondary on layer2 / layer3 ≥ 4.5; accent on layer2 ≥ 4.5; onAccent on
  accent ≥ 4.5; danger on layer3 ≥ 4.5; focus on base and on layer2 ≥ 3.0), the message naming the theme and pair.
  `SkyTokensTest`: the id order above; PAPER and MIST are the light ones; every migration row; null and unknown;
  `load()` never writes (existing pattern).
- [ ] **Step 2: Run** `.\gradlew.bat -p windows test --tests "*SkyTokensTest" --tests "*ThemeContrastTest"`: fail
  (no such palettes).
- [ ] **Step 3: Implement.** Palettes and `skyThemes`; drop `AdaptiveStyle`, `rememberShownTheme`, `skyWallpaper`,
  `ReportScreenColor`, `ScreenColors`, `CoverColors`; the window background becomes `background(colors.base)`.
  `AppearancePage`: three columns of `ThemeChoice` tiles (picture, name, mood), one line "Four dark themes and two
  light ones. The change shows at once."
- [ ] **Step 4: Run** the two tests and `--tests "*AccessibilitySemanticsTest" --tests "*PortSettingsTest"`: pass.
- [ ] **Step 5: Commit** "Next build: Six new themes replace the old five; a readability test for each".

### Task 2: Settings in groups, new pages, breadcrumb, focus return

**Files:**
- Modify: `SettingsScreen.kt` (list, navigation, pages), `Navigation.kt` (Back), automation `M3Checks.kt`,
  `M3Runner.kt`, `SkyWingTestApp.kt` and the tests that open a Settings page by name
- Test: `SettingsNavigationTest.kt`, new `SettingsStructureTest.kt`, `SettingsLibraryPageTest.kt`,
  `SettingsLayoutPageTest.kt`

**Interfaces:**
- Produces: `SettingsNavigation { open: String?; part: String?; back(listShown: Boolean): Boolean; openRow: String? }`
  (Back closes a part first, then the page; `openRow` is the row to focus after Back);
  `SETTINGS_GROUPS: List<SettingsGroup(name, pages: List<SettingsPage(title, subtitle, icon, later: String?)>)>`.

Groups and pages (board 3): Your library — Library and scanning, Folders, Artwork, Network drives (later: "Comes
with M4"); Look — Appearance, Pages and cards; Watching — Playback, Keyboard shortcuts; Help — Performance (later:
"Comes with M5"), About. Page contents follow board 6 exactly; nothing is dropped. A `later` row is greyed with a
dashed edge, cannot be clicked or focused.

- [ ] **Step 1: Failing tests.** Structure: group and page order; the later rows are disabled. Navigation: Back
  from a part goes to its page, from the page to the list (narrow), and the opened row then has the focus; the
  breadcrumb reads "Settings › Artwork › Online matching" and its links go up. Pages: Library and scanning shows
  the counts, Manage folders and shares and Rescan automatically; Pages and cards shows Actor page layout and
  Reset view settings; Folders shows the tabs and both name-rule panels.
- [ ] **Step 2: Run** them: fail.
- [ ] **Step 3: Implement** the list (group headings, icon tile, title, subtitle; selected row in accentSubtle),
  the breadcrumb above the page title in both layouts (the narrow layout keeps its Back button), the moved pages,
  and focus return through a `FocusRequester` per row.
- [ ] **Step 4: Update the tests and automation helpers that open pages by their old names** (`"Sync & scanning"`,
  `"Auto grouping"`, `"App layout"`, `"Library"` where it means the Settings page). Run the changed classes: pass.
- [ ] **Step 5: Commit** "Next build: Settings in four groups with a breadcrumb; Back puts you on the row you opened".

### Task 3: Search settings

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/SettingsSearch.kt`
- Modify: `SettingsScreen.kt`, the page composables (wrap each searchable setting), `Navigation.kt` (Ctrl+F)
- Test: new `SettingsSearchTest.kt`

**Interfaces:**
- Produces: `SettingEntry(id: String, title: String, page: String, part: String?, words: String)`;
  `SETTINGS_INDEX: List<SettingEntry>` (every setting on every page, ids unique);
  `searchSettings(query: String): List<SettingEntry>` (every typed word must appear in title, words or place;
  title matches first, then index order; blank → empty);
  `@Composable SettingAnchor(id: String, content)` that, when `SettingsNavigation.target == id`, scrolls itself into
  view, takes the focus and shows a 2 dp accent ring with an accentSubtle halo for 2 s, then clears `target`.

- [ ] **Step 1: Failing tests.** `searchSettings("portrait")` returns, in order, Allow internet portraits, Portraits
  on folders, Portraits on videos, How portraits are chosen, Look up portraits now, Clear looked-up portraits,
  Review matches; `"vrr"` finds Let VRR control refresh; `"  "` is empty; ids are unique; every `SettingAnchor` id
  used in the pages is in the index (a test that renders each page and collects anchors). UI: typing shows the
  results with their place ("Artwork › Online matching"), ↓/Enter opens it and the setting has the focus; Esc
  clears; no match shows "No settings match"; Ctrl+F in Settings focuses the box.
- [ ] **Step 2: Run:** fail.
- [ ] **Step 3: Implement** the index, the search box at the top of the list (both layouts; results replace the
  list while it has text) and the anchors.
- [ ] **Step 4: Run** `--tests "*SettingsSearchTest" --tests "*SettingsNavigationTest"`: pass.
- [ ] **Step 5: Commit** "Next build: Search settings; a result opens its page with the setting ringed".

### Task 4: Artwork in five parts

**Files:**
- Modify: `ArtworkSettingsPage.kt` (split), `ReviewWindow.kt` (title "Review matches"), `SkyUi.kt` (new
  `SkyDropdown`), `SettingsScreen.kt` (part routing)
- Test: `ArtworkTest.kt`, `ReviewWindowTest.kt`, new `ArtworkSettingsPartsTest.kt`

**Interfaces:**
- Consumes: `SettingsNavigation.part`, `SettingAnchor`.
- Produces: `@Composable SkyDropdown(label: String, value: String, options: List<String>, onPick: (Int) -> Unit)`
  (a button with the value and a chevron; opens `SkyMenu` with a dot on the current option);
  `ARTWORK_PARTS = listOf("Automatic artwork", "Online matching", "Thumbnails", "Advanced")`.

Board 8 is the content: Review matches is a row on the Artwork page that opens the review window (disabled,
"Nothing to review", when none wait); Automatic artwork = Use artwork, default cover per kind as `SkyDropdown`,
collage tiles, Portraits on folders / on videos (disabled until internet portraits are allowed, with the note
"Allow internet portraits in Online matching first."), the "Change picture wins" note; Online matching = Allow
internet portraits (same consent dialog), Look up after scans, the key, the address, How portraits are chosen,
Look up portraits now / Stop with progress; Thumbnails = today's Thumbnails card; Advanced = Matching (Videos:
first name only, Folders: whole name), Clear looked-up portraits, Reset your choices (Reset artwork, Reset
thumbnails, same confirm dialogs). With artwork off, every part but Thumbnails and Advanced › Reset says "Artwork
is off. Turn it on in Automatic artwork." While a lookup or thumbnails run, the Artwork page shows one status line
with Stop.

- [ ] **Step 1: Failing tests** for each paragraph above (rows, disabled review row, dropdown changes the default,
  portrait switches disabled without consent, consent dialog, matching switches in Advanced, reset confirmations,
  window title "Review matches").
- [ ] **Step 2: Run:** fail.
- [ ] **Step 3: Implement** the split; behaviour of every control is unchanged except where it now lives.
- [ ] **Step 4: Run** `--tests "*Artwork*" --tests "*ReviewWindowTest"`: pass.
- [ ] **Step 5: Commit** "Next build: Artwork settings in five parts, like Android".

### Task 5: Keyboard shortcuts page

**Files:**
- Create: `windows/src/main/kotlin/com/skywing/desktop/KeyboardShortcuts.kt`
- Modify: `Main.kt` (player keys read the table), `SettingsScreen.kt` (page; Playback loses its list)
- Test: new `KeyboardShortcutsTest.kt`

**Interfaces:**
- Produces: `enum class PlayerKey(val keyCodes: Set<Int>, val keys: List<String>, val what: String)` (PLAY_PAUSE
  Space/K, BACK Left 5 s, FORWARD Right 10 s, VOLUME_UP, VOLUME_DOWN, MUTE M, FULLSCREEN F, STOP S);
  `playerKeyFor(keyCode: Int): PlayerKey?` used by the dispatcher in `Main.kt`;
  `SHORTCUT_GROUPS: List<ShortcutGroup(name, rows: List<Shortcut(keys: List<String>, what: String)>)>` (board 9;
  the Player group is made from `PlayerKey`); `filterShortcuts(query): List<ShortcutGroup>`.

- [ ] **Step 1: Failing tests.** Each `PlayerKey` code maps back through `playerKeyFor`; every card row's key is
  recognised by its handler (`cardKeyShortcut`, `isSelectKey`, `viewKeyAction`, `isSearchKey`, `isAltBack`); the
  Player group lists Stop (missing today); `filterShortcuts("stop")` keeps only Player › S; the page shows every
  group and filters as you type; Playback no longer shows the list.
- [ ] **Step 2: Run:** fail.
- [ ] **Step 3: Implement** the table, the dispatcher switch over `playerKeyFor`, and the page (filter field, two
  columns from 1000 dp, one below).
- [ ] **Step 4: Run** `--tests "*KeyboardShortcutsTest" --tests "*PlaybackAutomationTest"` (automation needs the
  policy's prerequisites): pass.
- [ ] **Step 5: Commit** "Next build: Keyboard shortcuts page, made from the same list the player keys use".

### Task 6: Review, layout check, full verify

- [ ] One independent review agent over the branch; fix what is real, each fix test-first.
- [ ] Layout pictures (throwaway picture test, not committed): Settings list and every page, the search, the five
  Artwork parts and the shortcuts page at 680, 1024, 1280, 1440 dp and maximised, in all six themes (Graphite and
  Paper at every size; the others at 1280).
- [ ] `windows\tools\verify.ps1 -Mode full -AllowDesktopFocus`, installed SkyWing closed: PASS.
- [ ] Acceptance report in plain words, with the OneXPlayer checks for the owner.
