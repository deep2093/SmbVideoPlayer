package com.skywing.desktop

import com.skywing.desktop.ui.theme.LineShape
import com.skywing.desktop.artwork.PortraitLookup
import com.skywing.desktop.playback.SmoothingMode
import com.skywing.desktop.playback.SmoothingStatus

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.theme.SkyRadius
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * One page of Settings. A page that comes with a later milestone is shown, greyed and dashed, but doesn't open. A
 * [dialog] row opens a popup instead of a page (Reset SkyWing).
 */
internal class SettingsPage(val title: String, val subtitle: String, val icon: SkyIcon, val later: Boolean = false, val dialog: Boolean = false)

internal class SettingsGroup(val name: String, val pages: List<SettingsPage>)

/** The pages in four groups, sorted by what you use them for (next build Part 3, board 3). */
internal val SETTINGS_GROUPS = listOf(
    SettingsGroup(
        "Your library",
        listOf(
            SettingsPage("Library and scanning", "Folders, shares and rescans", SkyIcon.VideoLibrary),
            SettingsPage("Folder options", "Tabs and folders from file names", SkyIcon.Folder),
            SettingsPage("Artwork", "Covers, portraits and thumbnails", SkyIcon.Image),
            SettingsPage("Network drives", "Coming soon", SkyIcon.Cloud, later = true),
        ),
    ),
    SettingsGroup(
        "Look",
        listOf(
            SettingsPage("Appearance", "Theme and window size", SkyIcon.Palette),
            SettingsPage("Pages and cards", "Columns, size, list or grid", SkyIcon.Grid),
        ),
    ),
    SettingsGroup(
        "Watching",
        listOf(
            SettingsPage("Playback", "Smoothing, graphics and screen", SkyIcon.Play),
            SettingsPage("Keyboard shortcuts", "Every key in one list", SkyIcon.Keyboard),
            SettingsPage("Touch and controller", "Touch keyboard and game controller", SkyIcon.Keyboard),
        ),
    ),
    SettingsGroup(
        "Help",
        listOf(
            SettingsPage("Performance", "Coming soon", SkyIcon.Computer, later = true),
            SettingsPage("About", "Version and licences", SkyIcon.Info),
            // Owner, 2026-12-01: its own row under Help; it opens the two-choice popup.
            SettingsPage("Reset SkyWing", "Pictures only, or everything", SkyIcon.Refresh, dialog = true),
        ),
    ),
)

/**
 * Gives the row [requester] the focus back, trying for a few frames (a slide places it a frame or two later), then
 * forgets [SettingsNavigation.returnTo] either way: a row hidden behind search results can't take it, and the next
 * Back to the same row must still work.
 */
internal suspend fun SettingsNavigation.focusReturn(requester: FocusRequester) {
    for (attempt in 0 until FOCUS_TRIES) {
        withFrameNanos {}
        if (tookFocus(requester)) break
    }
    returnTo = null
}

/** The page two panes show before you choose one. */
private val FIRST_PAGE = SETTINGS_GROUPS.first().pages.first().title

/**
 * Which Settings page and part are open, and what Back does (M3 design brief 5.6; next build Part 3, boards 5 and 6).
 * [returnTo] names the row the focus goes back to after Back: the page's row in the list, or the part's row on its page.
 */
internal class SettingsNavigation {
    var open by mutableStateOf<String?>(null)
    var part by mutableStateOf<String?>(null)
    var returnTo by mutableStateOf<String?>(null)

    /** The setting a search result opened, until its [SettingAnchor] has the focus. */
    var target by mutableStateOf<String?>(null)

    /** What is typed in the search box, and the result ↑ and ↓ have reached. */
    var query by mutableStateOf("")
    var picked by mutableStateOf(0)

    /** The search box, for Ctrl+F (always shown: from an open page Ctrl+F goes back to the list). */
    val search = SearchBox(stayShown = true)

    /**
     * The pages shown before, newest last (null: the first page, which two panes show unasked), so Back with two panes
     * goes to them (small batch polish, owner 2026-12-01: "no back button in setting still"). Kept while Settings is open.
     */
    private val visited = mutableStateListOf<String?>()

    fun openPage(title: String) {
        // Two panes show the first page unasked (open is null), so choosing its row adds nothing to go back to.
        if (title != (open ?: FIRST_PAGE)) visited += open
        open = title
        part = null
        target = null
    }

    /**
     * What the page's Back arrow is called, for where it goes; null when it goes nowhere (no arrow). [shown] is the page
     * the arrow sits on: with one pane a page still sliding out after Back keeps its arrow.
     */
    fun backLabel(listShown: Boolean, leaveTo: String?, shown: String? = open): String? = when {
        part != null -> "Back to ${open ?: FIRST_PAGE}"
        !listShown -> if (shown != null) "Back to Settings" else null
        visited.isNotEmpty() -> "Back to ${visited.last() ?: FIRST_PAGE}"
        else -> leaveTo?.let { "Back to $it" }
    }

    fun openPart(name: String) {
        part = name
        target = null
    }

    /** The Reset SkyWing popup is showing. */
    var askReset by mutableStateOf(false)

    /**
     * A search result: its page and part, with the setting ringed and focused there. The search stays. A row that opens
     * a popup (Reset SkyWing) opens its popup.
     */
    fun openSetting(entry: SettingEntry) {
        if (SETTINGS_GROUPS.any { group -> group.pages.any { it.dialog && it.title == entry.page } }) {
            askReset = true
            return
        }
        openPage(entry.page)
        entry.part?.let { openPart(it) }
        target = entry.id
    }

    fun clearSearch() {
        query = ""
        picked = 0
    }

    /** Settings › page › part, as the breadcrumb shows it. [shown] is the page on screen: two panes show the first unasked. */
    fun breadcrumb(shown: String? = open): List<String> = listOfNotNull("Settings", shown, part?.takeIf { shown != null })

    /** The page's link in the breadcrumb: closes the part, and its row on the page has the focus again. */
    fun upToPage() {
        if (part == null) return
        returnTo = part
        part = null
        target = null
    }

    /** The Settings link: back to the list, with the page's row under the focus. Two panes keep the page beside it. */
    fun upToList(twoPanes: Boolean, shown: String? = open) {
        part = null
        target = null
        returnTo = shown
        if (!twoPanes) open = null
    }

    /**
     * Back inside Settings: a part goes back to its page; with two panes a page goes to the page shown before it, and
     * with one to the list. True when it did, false to leave it to the shell (which leaves Settings).
     */
    fun back(listShown: Boolean): Boolean {
        if (part != null) {
            upToPage()
            return true
        }
        if (listShown) {
            if (visited.isEmpty()) return false
            val before = visited.removeAt(visited.lastIndex)
            open = before
            target = null
            returnTo = before ?: FIRST_PAGE
            return true
        }
        if (open == null) return false
        returnTo = open
        open = null
        target = null
        visited.clear()
        return true
    }
}

/**
 * Settings (M3 design brief 5.6, decision O1; next build Part 3, boards 3, 5 and 6). From 900 dp the list stays at the
 * left and the chosen page shows beside it. Narrower, the list is a page of its own and each page slides in with a
 * back arrow; Back, Esc, the mouse back button and Settings again return to the list through [onBackHandler], with
 * the row you opened under the focus. A breadcrumb above the title says where you are.
 */
@Composable
internal fun SettingsScreen(
    current: SkyTheme,
    onTheme: (SkyTheme) -> Unit,
    library: LibraryModel,
    organizer: Organizer,
    portraits: PortraitLookup,
    sync: LibrarySync,
    smoothingMode: SmoothingMode,
    smoothingStatus: SmoothingStatus,
    onSmoothingMode: (SmoothingMode) -> Unit,
    /** Receives what Back does here: closes the open part or page, and says whether it did. */
    onBackHandler: ((() -> Boolean)?) -> Unit = {},
    /** "Reset window size" in Appearance. */
    onResetWindow: () -> Unit = {},
    /** A page to open now (the menu's artwork line opens Artwork); [onPageOpened] says it was. */
    openPage: String? = null,
    onPageOpened: () -> Unit = {},
    /** The two choices of Help › Reset SkyWing. */
    onResetPictures: () -> Unit = {},
    onResetEverything: () -> Unit = {},
    /** The section Back leaves Settings for ("Home"), named on the page's Back arrow; null: Back has nowhere to go. */
    leaveTo: String? = null,
    /** Leaves Settings for [leaveTo], as Esc does when Settings has nothing to go back to. */
    onLeave: () -> Unit = {},
    onOpenFiles: () -> Unit,
) {
    val adaptive = LocalAdaptive.current
    val twoPanes = adaptive.settingsTwoPanes
    val nav = remember { SettingsNavigation() }
    LaunchedEffect(openPage) {
        val page = openPage ?: return@LaunchedEffect
        nav.clearSearch()
        nav.search.open = false
        nav.openPage(page)
        onPageOpened()
    }
    val listShown by rememberUpdatedState(twoPanes)
    DisposableEffect(nav) {
        onBackHandler { nav.back(listShown) }
        onDispose { onBackHandler(null) }
    }
    // Ctrl+F on an open page of one pane goes back to the list, where the search box takes the cursor.
    LaunchedEffect(nav.search.focusBox) {
        if (nav.search.focusBox && !listShown && nav.open != null) {
            nav.part = null
            nav.open = null
        }
    }
    // Keyed by the part too, so a part opens at its top, and so does its page when you come back.
    val pageContent: @Composable (String) -> Unit = { page -> key(nav.part) {
        val scroll = rememberScrollState()
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(end = 14.dp).fingerScroll(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (page) {
                    "Library and scanning" -> LibraryScanningPage(library, organizer, sync, onOpenFiles)
                    "Folder options" -> FoldersSettingsPage(organizer)
                    "Artwork" -> ArtworkPage(library, organizer, portraits, nav)
                    "Appearance" -> AppearancePage(current, onTheme, onResetWindow)
                    "Pages and cards" -> PagesAndCardsPage(organizer)
                    "Playback" -> PlaybackPage(smoothingMode, smoothingStatus, onSmoothingMode)
                    "Keyboard shortcuts" -> ShortcutsPage()
                    "Touch and controller" -> TouchAndControllerPage()
                    else -> AboutPage()
                }
            }
            ColumnScrollbar(scroll, Modifier.align(Alignment.CenterEnd))
        }
    } }
    // Ctrl+F anywhere in Settings goes to its search box; an Esc nothing else used clears the search first.
    CompositionLocalProvider(LocalSettingsNavigation provides nav) {
        Box(Modifier.fillMaxSize().searchKey(nav.search)) {
            if (twoPanes) SettingsTwoPanes(nav, leaveTo, onLeave, pageContent) else SettingsOnePane(nav, leaveTo, onLeave, pageContent)
        }
    }
    if (nav.askReset) {
        ResetDialog(
            onDismiss = { nav.askReset = false },
            onPictures = { nav.askReset = false; onResetPictures() },
            onEverything = { nav.askReset = false; onResetEverything() },
        )
    }
}

/** From 900 dp: the list at the left and the chosen page beside it. */
@Composable
private fun SettingsTwoPanes(nav: SettingsNavigation, leaveTo: String?, onLeave: () -> Unit, pageContent: @Composable (String) -> Unit) {
    val adaptive = LocalAdaptive.current
    val shown = nav.open ?: FIRST_PAGE
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(adaptive.pagePadding)) {
        SettingsList(nav, twoPanes = true, Modifier.width(adaptive.settingsListWidth).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SettingsBackRow(nav, twoPanes = true, leaveTo, onLeave, shown = shown)
            PageTitle(nav.part ?: shown)
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
                // A page's own state (its scroll) starts again when another page is chosen, and the page (or part) fades
                // and rises in as a section does (small batch polish: "make it animation and smooth").
                SectionEnter(shown + "›" + nav.part.orEmpty()) { key(shown) { pageContent(shown) } }
            }
        }
    }
}

/** Narrower: the list is a page of its own, and each page slides in over it with a back arrow. */
@Composable
private fun SettingsOnePane(nav: SettingsNavigation, leaveTo: String?, onLeave: () -> Unit, pageContent: @Composable (String) -> Unit) {
    AnimatedContent(
        targetState = nav.open,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            if (targetState != null) {
                slideInHorizontally(initialOffsetX = { it }) togetherWith slideOutHorizontally(targetOffsetX = { -it })
            } else {
                slideInHorizontally(initialOffsetX = { -it }) togetherWith slideOutHorizontally(targetOffsetX = { it })
            }
        },
    ) { page ->
        if (page == null) {
            SettingsList(nav, twoPanes = false, Modifier.fillMaxSize())
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsBackRow(nav, twoPanes = false, leaveTo, onLeave, shown = page)
                PageTitle(nav.part ?: page)
                Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) { pageContent(page) }
            }
        }
    }
}

/**
 * The page's Back arrow and its breadcrumb, with one pane or two (small batch polish, owner 2026-12-01: "no back button
 * in setting still"). The arrow goes where [SettingsNavigation.back] goes, else leaves Settings for [leaveTo] as Esc does,
 * and is named for where it goes; with nowhere to go there is no arrow.
 */
@Composable
internal fun SettingsBackRow(
    nav: SettingsNavigation,
    twoPanes: Boolean,
    leaveTo: String?,
    onLeave: () -> Unit,
    shown: String? = nav.open ?: FIRST_PAGE.takeIf { twoPanes },
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        nav.backLabel(listShown = twoPanes, leaveTo = leaveTo, shown = shown)?.let { label ->
            SkyIconButton(SkyIcon.Back, label, {
                // One pane: a page sliding out after Back is no longer the open page, and its arrow does nothing.
                if ((twoPanes || shown == nav.open) && !nav.back(listShown = twoPanes)) onLeave()
            })
        }
        SettingsBreadcrumb(nav, twoPanes = twoPanes, shown = shown)
    }
}

/**
 * The Settings list (board 3): four groups of rows, each with its icon, its name and what it holds. With two panes the
 * rows are tabs and the open page's is selected; with one they are buttons that open the page. After Back the row
 * you came from has the focus again ([SettingsNavigation.returnTo]).
 */
@Composable
internal fun SettingsList(nav: SettingsNavigation, twoPanes: Boolean, modifier: Modifier = Modifier) {
    val c = LocalSkyTheme.current.colors
    val requesters = remember { SETTINGS_GROUPS.flatMap { it.pages }.associate { it.title to FocusRequester() } }
    val returnTo = nav.returnTo
    LaunchedEffect(returnTo) {
        val requester = requesters[returnTo] ?: return@LaunchedEffect
        nav.focusReturn(requester)
    }
    val shown = nav.open ?: FIRST_PAGE.takeIf { twoPanes }
    val scroll = rememberScrollState()
    Box(modifier) {
        Column(Modifier.fillMaxWidth().padding(end = 14.dp).fingerScroll(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SettingsSearchField(nav)
            if (nav.query.isNotBlank()) {
                SettingsResults(nav)
            } else SETTINGS_GROUPS.forEach { group ->
                Text(
                    group.name, color = c.textSecondary, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp).semantics { heading() },
                )
                group.pages.forEach { page ->
                    // A popup row is a button, never the selected tab.
                    SettingsListRow(page, selected = twoPanes && !page.dialog && page.title == shown, tab = twoPanes && !page.dialog,
                        requesters.getValue(page.title)) {
                        if (page.dialog) nav.askReset = true else nav.openPage(page.title)
                    }
                }
            }
        }
        ColumnScrollbar(scroll, Modifier.align(Alignment.CenterEnd))
    }
}

/** One row of the list: an icon tile, the name and what the page holds. A later page is greyed, dashed and can't be chosen. */
@Composable
private fun SettingsListRow(page: SettingsPage, selected: Boolean, tab: Boolean, focus: FocusRequester, onClick: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val dashes = c.text.copy(alpha = 0.22f)
    // The selected row has the page boxes' corner, and its icon tile sits 8 dp in with the corner that follows it
    // (small batch polish, owner: "selected section highlighted borders radius should match main box radius").
    val rowShape = RoundedCornerShape(SkyRadius.panel)
    val base = Modifier.fillMaxWidth().heightIn(min = maxOf(48.dp, LocalAdaptive.current.rowHeight))
        .clip(rowShape)
        .background(if (selected) c.accentSubtle else Color.Transparent)
    val row = if (page.later) {
        base.drawBehind {
            val line = 1.dp.toPx()
            drawRoundRect(
                dashes, cornerRadius = CornerRadius(SkyRadius.panel.toPx()),
                style = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
            )
        }.semantics(mergeDescendants = true) { disabled() }
    } else {
        base.focusRequester(focus).skyClickable(onClick, role = if (tab) Role.Tab else Role.Button, ringShape = rowShape)
            .semantics { if (tab) this.selected = selected }
    }
    Row(
        row.padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(SkyRadius.inner(SkyRadius.panel, 8.dp))).background(c.accentSubtle), contentAlignment = Alignment.Center) {
            SkyIconView(page.icon, if (page.later) c.textSecondary else c.accent, size = 18.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(
                page.title, color = if (page.later) c.textSecondary else c.text, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            // Two lines where the list is narrow (a 1024 dp window), so what the page holds isn't cut.
            Text(page.subtitle, color = c.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Settings › page › part (boards 3, 5 and 6). The earlier steps are links up; the last is where you are, which the
 * title below names too, so a screen reader hears it once.
 */
@Composable
internal fun SettingsBreadcrumb(nav: SettingsNavigation, twoPanes: Boolean, shown: String? = nav.open ?: FIRST_PAGE.takeIf { twoPanes }) {
    val c = LocalSkyTheme.current.colors
    val steps = nav.breadcrumb(shown)
    Row(verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { index, name ->
            if (index > 0) {
                Text("›", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp).clearAndSetSemantics {})
            }
            if (index < steps.lastIndex) {
                Text(
                    name, color = c.accent, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.skyClickable({ if (index == 0) nav.upToList(twoPanes, shown) else nav.upToPage() }, role = Role.Button)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                )
            } else {
                Text(
                    name, color = c.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp).clearAndSetSemantics {},
                )
            }
        }
    }
}

@Composable
private fun AppearancePage(current: SkyTheme, onTheme: (SkyTheme) -> Unit, onResetWindow: () -> Unit) {
    val theme = LocalSkyTheme.current
    Text("Theme", color = theme.ink, style = MaterialTheme.typography.titleMedium)
    Text("Four dark themes and two light ones. The change shows at once.", color = theme.muted, style = MaterialTheme.typography.bodySmall)
    // Board 3: three themes to a row, each with its name and mood.
    SettingAnchor("theme") {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            skyThemes.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { option -> ThemeChoice(option, option.id == current.id, Modifier.weight(1f)) { onTheme(option) } }
                }
            }
        }
    }
    // Plan 6.8 rule 6.
    Text("Window at start", color = theme.ink, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp))
    Text(
        "Remember last opens SkyWing as you left it, on the same screen. Small, Medium and Large take 60, 75 and 90 % of the screen.",
        color = theme.muted, style = MaterialTheme.typography.bodySmall,
    )
    val store = remember { WindowPlacementStore() }
    var mode by remember { mutableStateOf(store.mode()) }
    SettingAnchor("window-at-start") {
        SkySegmented(StartMode.entries.map { it.label }, StartMode.entries.indexOf(mode), { index ->
            mode = StartMode.entries[index]
            store.setMode(mode)
        })
    }
    SettingAnchor("reset-window-size") {
        SkyButton("Reset window size", onResetWindow, primary = false)
    }
}

@Composable
internal fun ThemeChoice(option: SkyTheme, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val theme = LocalSkyTheme.current
    val shape = RoundedCornerShape(SkyRadius.card)
    Column(
        modifier.skyClickable(onClick, role = Role.RadioButton).semantics { this.selected = selected },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // A small picture of the theme: its rail, accent, two cards and a line of grey text.
        Box(
            Modifier.fillMaxWidth().height(124.dp).clip(shape).background(option.colors.base)
                .border(if (selected) 3.dp else 1.dp, if (selected) option.accent else option.ink.copy(alpha = 0.2f), shape)
                .padding(10.dp),
        ) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.width(36.dp).fillMaxHeight().clip(RoundedCornerShape(SkyRadius.inner(SkyRadius.card, 8.dp))).background(option.surface))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.width(70.dp).height(10.dp).clip(LineShape).background(option.accent))
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(SkyRadius.inner(SkyRadius.card, 8.dp))).background(option.card))
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(SkyRadius.inner(SkyRadius.card, 8.dp))).background(option.card))
                    }
                    Box(Modifier.fillMaxWidth(0.6f).height(6.dp).clip(LineShape).background(option.muted))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (selected) SkyIconView(SkyIcon.Check, theme.accent, size = 16.dp)
            Text(option.label, color = if (selected) theme.accent else theme.ink, style = MaterialTheme.typography.bodyMedium)
        }
        Text(option.mood, color = theme.muted, style = MaterialTheme.typography.bodySmall)
    }
}

/** Settings › Library and scanning: what the library holds, the button for folders and shares, then the rescans. */
@Composable
internal fun LibraryScanningPage(library: LibraryModel, organizer: Organizer, sync: LibrarySync, onOpenFiles: () -> Unit) {
    val theme = LocalSkyTheme.current
    val pc = library.all.count { it.sourceType == "PC" }
    val network = library.all.count { it.sourceType == "SMB" }
    Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${library.all.size} videos in your library", color = theme.ink, style = MaterialTheme.typography.titleMedium)
        Text("$pc on this PC  ·  $network on network shares", color = theme.muted, style = MaterialTheme.typography.bodyMedium)
        val data = organizer.data
        Text(
            "${data.own.size + data.match.size} custom folders  ·  ${data.sets.size} virtual folders",
            color = theme.muted, style = MaterialTheme.typography.bodyMedium,
        )
    }
    SettingAnchor("manage-folders") {
        Row { SkyButton("Manage folders and shares", onOpenFiles, icon = SkyIcon.Folder) }
    }
    ScanningPanels(library, sync)
}

/** A labelled on/off switch with a line of explanation, as on the Android settings pages. [enabled] false greys it out. */
@Composable
internal fun SwitchRow(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val theme = LocalSkyTheme.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) theme.ink else theme.muted, style = MaterialTheme.typography.bodyMedium)
            Text(detail, color = theme.muted, style = MaterialTheme.typography.bodySmall)
        }
        SkySwitch(
            checked = checked,
            onCheckedChange = onChange,
            name = title,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = theme.accent, checkedThumbColor = theme.onAccent),
        )
    }
}

/** Settings › Folder options: which Folders tabs show and their order, then how file names become folders. */
@Composable
internal fun FoldersSettingsPage(organizer: Organizer) {
    val theme = LocalSkyTheme.current
    val prefs = organizer.data.prefs
    SettingAnchor("folder-tabs") {
        Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Folder tabs", color = theme.ink, style = MaterialTheme.typography.titleMedium)
            Text("Choose which tabs Folders shows and their order. At least one stays on. Hold a tab to rename it.", color = theme.muted, style = MaterialTheme.typography.bodySmall)
            FolderTabs.arranged(prefs.tabs).forEach { tab ->
                val on = tab in prefs.tabs
                val at = prefs.tabs.indexOf(tab)
                FolderTabRow(
                    name = prefs.tabName(tab),
                    on = on,
                    canTurnOff = prefs.tabs.size > 1,
                    canMoveEarlier = on && at > 0,
                    canMoveLater = on && at in 0 until prefs.tabs.lastIndex,
                    onTick = { tick -> organizer.updatePrefs { it.copy(tabs = if (tick) it.tabs + tab else it.tabs - tab) } },
                    onEarlier = { organizer.updatePrefs { it.copy(tabs = it.tabs.toMutableList().apply { add(at - 1, removeAt(at)) }) } },
                    onLater = { organizer.updatePrefs { it.copy(tabs = it.tabs.toMutableList().apply { add(at + 1, removeAt(at)) }) } },
                )
            }
        }
    }
    FileNameRules(organizer)
}

/**
 * The three switches that turn file names into folder names, set separately for Virtual folders and for the single
 * videos inside Custom folders. Changing them regroups at once; folders filed by hand stay.
 */
@Composable
private fun FileNameRules(organizer: Organizer) {
    val theme = LocalSkyTheme.current
    val prefs = organizer.data.prefs
    SettingAnchor("file-name-folders") {
        Text("Folders made from file names", color = theme.ink, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp))
        Text(
            "How names in your file names become folders. With all three on, \"Ava Stone, Mira Lake - Movie\" goes into Ava Stone and Mira Lake, " +
                "and \"Ava Stone movie\" into Ava Stone. Videos you filed by hand keep their folder.",
            color = theme.muted, style = MaterialTheme.typography.bodySmall,
        )
        listOf(
            Triple("Virtual folders", prefs.virtualRules) { rules: GroupingSwitches -> organizer.updatePrefs { it.copy(virtualRules = rules) } },
            Triple("Custom folders", prefs.customRules) { rules: GroupingSwitches -> organizer.updatePrefs { it.copy(customRules = rules) } },
        ).forEach { (title, rules, save) ->
            Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = theme.ink, style = MaterialTheme.typography.titleMedium)
                SwitchRow("Stop at the first hyphen", "Only the text before the first \"-\" names the folder.", rules.stopAtHyphen) { save(rules.copy(stopAtHyphen = it)) }
                SwitchRow("Split at commas", "Each name before the hyphen gets its own folder; the video is listed in each.", rules.splitAtCommas) { save(rules.copy(splitAtCommas = it)) }
                SwitchRow("First two words", "A name with no hyphen or comma uses its first two words.", rules.firstTwoWords) { save(rules.copy(firstTwoWords = it)) }
            }
        }
    }
}

/** One Folders tab on Settings › Folder options: shown or not, and moved earlier or later. */
@Composable
internal fun FolderTabRow(
    name: String,
    on: Boolean,
    canTurnOff: Boolean,
    canMoveEarlier: Boolean,
    canMoveLater: Boolean,
    onTick: (Boolean) -> Unit,
    onEarlier: () -> Unit,
    onLater: () -> Unit,
) {
    val theme = LocalSkyTheme.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Checkbox(
            checked = on,
            enabled = !on || canTurnOff,
            onCheckedChange = onTick,
            // Named like the folder picker's boxes, so a screen reader says which tab it shows.
            modifier = Modifier.accessibleDescription(name),
            colors = CheckboxDefaults.colors(checkedColor = theme.accent, checkmarkColor = theme.onAccent, uncheckedColor = theme.muted),
        )
        Text(name, color = if (on) theme.ink else theme.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        SkyButton("Earlier", onEarlier, enabled = canMoveEarlier, primary = false)
        SkyButton("Later", onLater, enabled = canMoveLater, primary = false)
    }
}

/**
 * Settings › Pages and cards: the number of columns, the picture size, list or grid, the actor page layout, and
 * Reset view settings.
 */
@Composable
internal fun PagesAndCardsPage(organizer: Organizer) {
    val theme = LocalSkyTheme.current
    val prefs = organizer.data.prefs
    val views = LocalLibraryViews.current
    Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Grid columns", color = theme.ink, style = MaterialTheme.typography.titleMedium)
        Text(
            "Auto fits as many cards as the window allows. Each page's View menu sets the card shape.",
            color = theme.muted,
            style = MaterialTheme.typography.bodySmall,
        )
        SettingAnchor("grid-columns") {
            SkyChipBar(listOf("Auto", "2", "3", "4", "5"), if (prefs.columns in 2..5) prefs.columns - 1 else 0, { index ->
                organizer.updatePrefs { it.copy(columns = if (index == 0) 0 else index + 1) }
            })
        }
        Text("Picture size", color = theme.ink, style = MaterialTheme.typography.titleMedium)
        Text(
            "New pages start at this size. Each page's View menu can change its own.",
            color = theme.muted,
            style = MaterialTheme.typography.bodySmall,
        )
        val sizes = listOf(CardSizes.SMALL, CardSizes.NORMAL, CardSizes.LARGE)
        val sizeNames = listOf("Small", "Medium", "Large")
        // Shows the size new pages start at: the last size picked anywhere, so a page's View menu moves it too.
        SettingAnchor("picture-size") {
            SkyChipBar(sizeNames, sizeNames.indexOf(CardSizes.named(views.data.last.size)).coerceAtLeast(0), { index ->
                views.setSizeForNewPages(sizes[index])
            })
        }
        // Shows the last choice made on any page's View menu; turning it on or off sets every page.
        SettingAnchor("show-as-list") {
            SwitchRow("Show as list", "One folder or video per line, with a small picture.", views.data.last.list) { list ->
                views.setListEverywhere(list)
                organizer.updatePrefs { it.copy(listMode = list) }
            }
        }
    }
    val layouts = listOf(ActorLayout.HEADER to "Header", ActorLayout.STUDIO to "Studio")
    Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Actor page layout", color = theme.ink, style = MaterialTheme.typography.titleMedium)
        Text(
            "Header folds into a slim bar as the videos scroll. Studio keeps a small header with Continue watching and Up next.",
            color = theme.muted, style = MaterialTheme.typography.bodySmall,
        )
        SettingAnchor("actor-page-layout") {
            SkyChipBar(layouts.map { it.second }, layouts.indexOfFirst { it.first == views.data.actorLayout }, { views.setLayout(layouts[it].first) })
        }
    }
    var confirmReset by remember { mutableStateOf(false) }
    SettingAnchor("reset-view-settings") {
        Row { SkyButton("Reset view settings", { confirmReset = true }, primary = false) }
    }
    if (confirmReset) {
        ConfirmDialog(
            "Reset view settings?",
            "Every folder, actor and page goes back to the standard view: landscape pictures, medium size, as a grid.",
            "Reset",
            { confirmReset = false },
        ) { views.reset() }
    }
}

@Composable
private fun PlaybackPage(mode: SmoothingMode, status: SmoothingStatus, onMode: (SmoothingMode) -> Unit) {
    val theme = LocalSkyTheme.current
    SettingAnchor("motion-smoothing") {
        SmoothingOptions(mode, status, onMode)
    }
    MotionPlaybackSettings()
    SettingAnchor("graphics-for-video") {
        GraphicsForVideoSetting()
    }
    SettingAnchor("screen") {
        ScreenSetting()
    }
    Text(
        "You can also drop a video onto the window, or choose SkyWing from Open with in Explorer.",
        color = theme.muted, style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun AboutPage() {
    val theme = LocalSkyTheme.current
    SettingAnchor("about") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SkyMark(64.dp)
            Column {
                Text("SkyWing for Windows", color = theme.ink, style = MaterialTheme.typography.titleLarge)
                Text("Development preview", color = theme.muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.size(4.dp))
        Text(
            "Videos play with the bundled libmpv player. SkyWing is free software under the GPL-3.0-or-later; " +
                "licences and sources are installed in the app's legal folder.",
            color = theme.muted, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/**
 * The scanning half of Settings › Library and scanning, as on Android: automatic rescan, then the library scan with
 * its numbers, Refresh library and the problems of the last scan.
 */
@Composable
private fun ScanningPanels(library: LibraryModel, sync: LibrarySync) {
    val theme = LocalSkyTheme.current
    var showProblems by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Automatic sync", color = theme.ink, style = MaterialTheme.typography.titleMedium)
        SettingAnchor("rescan-automatically") {
            SwitchRow(
                "Rescan automatically",
                if (sync.auto) "SkyWing checks for changes at every startup and every 12 hours while open. Your names and covers are kept."
                else "SkyWing checks for changes at every startup. Use Refresh library to check again while open.",
                sync.auto,
            ) { sync.updateAuto(it) }
        }
        Text(
            (if (sync.running) "Syncing…" else sync.status) + "  ·  last finished scan " + LibrarySync.ago(sync.lastSuccess),
            color = theme.muted, style = MaterialTheme.typography.bodySmall,
        )
    }
    Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Library scan", color = theme.ink, style = MaterialTheme.typography.titleMedium)
        val pc = library.all.count { it.sourceType == "PC" }
        val shares = library.all.filter { it.sourceType == "SMB" }
        Text(
            "${library.all.size} videos  ·  $pc on this PC  ·  ${shares.size} on ${shares.map { it.sourceId }.distinct().size} network share(s)",
            color = theme.ink, style = MaterialTheme.typography.bodyMedium,
        )
        if (sync.running) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = theme.accent)
            if (sync.current.isNotEmpty()) Text("Scanning: ${sync.current}", color = theme.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        Text(
            "Scans the folders added under This PC and every network share in your library. A share or drive that can't be reached keeps its list.",
            color = theme.muted, style = MaterialTheme.typography.bodySmall,
        )
        SettingAnchor("refresh-library") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SkyButton("Refresh library", { sync.refresh() }, enabled = !sync.running, icon = SkyIcon.Refresh)
                if (sync.running) SkyButton("Stop", { sync.stop() }, primary = false, icon = SkyIcon.Stop)
            }
        }
        if (sync.problems.isNotEmpty()) {
            SkyButton(if (showProblems) "Hide scan errors" else "View scan errors (${sync.problems.size})", { showProblems = !showProblems }, primary = false)
            if (showProblems) sync.problems.forEach { problem ->
                Column {
                    Text(problem.place, color = theme.ink, style = MaterialTheme.typography.labelMedium)
                    Text(problem.message, color = theme.accent, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
