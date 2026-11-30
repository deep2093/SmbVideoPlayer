package com.skywing.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.theme.SkyRadius
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * One setting search can find: its [title] as the page shows it, the [page] and [part] it is on, and other [words]
 * people may type for it. [id] marks it on its page ([SettingAnchor]).
 */
internal data class SettingEntry(val id: String, val title: String, val page: String, val part: String?, val words: String) {
    /** Where it is, as a result shows it: "Artwork › Online matching". */
    val place: String get() = listOfNotNull(page, part).joinToString(" › ")
}

private fun entry(id: String, title: String, page: String, words: String, part: String? = null) = SettingEntry(id, title, page, part, words)

/**
 * Every setting on every page (next build Part 3, board 4). Results with the word in their title come first, then the
 * rest, each in this order; so the Artwork settings start with the one that lets portraits be found at all.
 */
internal val SETTINGS_INDEX: List<SettingEntry> = listOf(
    entry("manage-folders", "Manage folders and shares", "Library and scanning", "add folder drive share network smb location source files"),
    entry("rescan-automatically", "Rescan automatically", "Library and scanning", "sync scan startup hours automatic changes"),
    entry("refresh-library", "Refresh library", "Library and scanning", "scan rescan now update errors"),
    entry("folder-tabs", "Folder tabs", "Folder options", "tabs order rename show hide custom virtual"),
    entry("file-name-folders", "Folders made from file names", "Folder options", "grouping auto hyphen comma first two words rules virtual custom"),
    entry("allow-internet-portraits", "Allow internet portraits", "Artwork", "stashdb consent adult performer online", "Online matching"),
    entry("portraits-on-folders", "Portraits on folders", "Artwork", "performer cover", "Automatic artwork"),
    entry("portraits-on-videos", "Portraits on videos", "Artwork", "performer cover", "Automatic artwork"),
    entry("how-portraits-are-chosen", "How portraits are chosen", "Artwork", "automatic manual custom selection", "Online matching"),
    entry("look-up-portraits", "Look up portraits now", "Artwork", "lookup fetch find stashdb", "Online matching"),
    entry("clear-looked-up", "Clear looked-up portraits", "Artwork", "remove delete found", "Advanced"),
    entry("review-matches", "Review matches", "Artwork", "portraits suggestions waiting review pick choose"),
    entry("use-artwork", "Use artwork", "Artwork", "covers on off", "Automatic artwork"),
    entry("default-cover", "Default cover", "Artwork", "cover video frame collage folder kind", "Automatic artwork"),
    entry("collage-tiles", "Video collage tiles", "Artwork", "collage pictures grid", "Automatic artwork"),
    entry("look-up-after-scans", "Look up after scans", "Artwork", "background automatic lookup", "Online matching"),
    entry("stashdb-key", "StashDB key", "Artwork", "api key token account address endpoint server", "Online matching"),
    entry("thumbnails", "Thumbnails", "Artwork", "generate retry failed cache pictures frames", "Thumbnails"),
    entry("videos-first-name", "Videos: first name only", "Artwork", "search words name matching", "Advanced"),
    entry("folders-whole-name", "Folders: whole name", "Artwork", "search words name matching", "Advanced"),
    entry("reset-artwork", "Reset artwork", "Artwork", "reset covers clear choices", "Advanced"),
    entry("reset-thumbnails", "Reset thumbnails", "Artwork", "reset pictures clear choices", "Advanced"),
    entry("theme", "Theme", "Appearance", "dark light colour color graphite dusk ember ink paper mist oled"),
    entry("window-at-start", "Window at start", "Appearance", "size remember last small medium large startup"),
    entry("reset-window-size", "Reset window size", "Appearance", "window size default"),
    entry("grid-columns", "Grid columns", "Pages and cards", "columns auto cards"),
    entry("picture-size", "Picture size", "Pages and cards", "small medium large cards new pages"),
    entry("show-as-list", "Show as list", "Pages and cards", "list grid view lines"),
    entry("actor-page-layout", "Actor page layout", "Pages and cards", "header studio actor performer"),
    entry("reset-view-settings", "Reset view settings", "Pages and cards", "reset standard view"),
    entry("motion-smoothing", "Motion smoothing", "Playback", "smooth interpolation frame rate quality fps report"),
    entry("lower-automatically", "Lower automatically when needed", "Playback", "smoothing lower drop"),
    entry("smooth-at-screen-size", "Smooth at screen size", "Playback", "smoothing shrink resolution 4k"),
    entry("let-vrr", "Let VRR control refresh (fullscreen)", "Playback", "g-sync freesync variable refresh"),
    entry("graphics-for-video", "Graphics for video", "Playback", "gpu graphics card dedicated integrated power"),
    entry("screen", "Screen", "Playback", "display monitor refresh hz hdr"),
    entry("keyboard-shortcuts", "Keyboard shortcuts", "Keyboard shortcuts", "keys play pause seek volume mute full screen"),
    entry("about", "Version and licences", "About", "about version licence license gpl legal libmpv"),
)

/**
 * The settings that match [query]: every typed word must be in the title, the other words or the place. Title matches
 * come first, then the rest, each in index order. A blank query finds nothing.
 */
internal fun searchSettings(query: String): List<SettingEntry> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val found = SETTINGS_INDEX.filter { e ->
        val text = "${e.title} ${e.words} ${e.place}".lowercase()
        words.all { it in text }
    }
    return found.sortedBy { e -> if (words.all { it in e.title.lowercase() }) 0 else 1 }
}

/** The Settings navigation, for a [SettingAnchor] to see whether search sent you to it. */
internal val LocalSettingsNavigation = staticCompositionLocalOf<SettingsNavigation?> { null }

/**
 * Marks the setting [id] on its page. When a search result opens it ([SettingsNavigation.target]), it comes into
 * view, its first control takes the focus, and it is ringed in the accent with a soft halo for 2 s.
 */
@Composable
internal fun SettingAnchor(id: String, content: @Composable ColumnScope.() -> Unit) {
    val nav = LocalSettingsNavigation.current
    val c = LocalSkyTheme.current.colors
    val focus = remember { FocusRequester() }
    val view = remember { BringIntoViewRequester() }
    var lit by remember { mutableStateOf(false) }
    val target = nav?.target
    LaunchedEffect(target) {
        if (nav == null || target != id) return@LaunchedEffect
        nav.arriveAt(id, takeFocus = { tookFocus(focus) }, bringIntoView = { view.bringIntoView() }, ring = { lit = true })
    }
    LaunchedEffect(lit) {
        if (!lit) return@LaunchedEffect
        delay(2_000)
        lit = false
    }
    Column(
        Modifier.bringIntoViewRequester(view)
            .drawBehind { if (lit) drawHalo(c.accentSubtle, null) }
            .drawWithContent {
                drawContent()
                if (lit) drawHalo(c.accent, 2.dp.toPx())
            }
            .focusRequester(focus).focusGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/**
 * What a [SettingAnchor] does when a search result sends you to [id]: the focus (tried for a few frames, as a page that
 * slides in is placed a frame or two later), the scroll into view, then the ring, and the target is done.
 */
internal suspend fun SettingsNavigation.arriveAt(id: String, takeFocus: () -> Boolean, bringIntoView: suspend () -> Unit, ring: () -> Unit) {
    for (attempt in 0 until FOCUS_TRIES) {
        withFrameNanos {}
        if (takeFocus()) break
    }
    try {
        bringIntoView()
    } catch (e: CancellationException) {
        // A newer result took over: it keeps its target, and this setting isn't ringed.
        throw e
    } catch (_: Exception) {
        // Not placed yet: the ring still shows where it is.
    }
    ring()
    if (target == id) target = null
}

/** The halo 6 dp round the setting: filled, or a ring of [line] px. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHalo(colour: Color, line: Float?) {
    val out = 6.dp.toPx()
    val inset = (line ?: 0f) / 2
    drawRoundRect(
        colour,
        topLeft = Offset(-out + inset, -out + inset),
        size = Size(size.width + 2 * (out - inset), size.height + 2 * (out - inset)),
        cornerRadius = CornerRadius(10.dp.toPx()),
        style = if (line != null) Stroke(line) else androidx.compose.ui.graphics.drawscope.Fill,
    )
}

/**
 * The search box at the top of the Settings list (board 4). ↑ and ↓ move between the results, Enter opens one and Esc
 * clears the box. Ctrl+F anywhere in Settings puts the cursor here ([SettingsNavigation.search]).
 */
@Composable
internal fun SettingsSearchField(nav: SettingsNavigation) {
    val c = LocalSkyTheme.current.colors
    val search = nav.search
    DisposableEffect(search) {
        // An Esc nothing else used clears the search first; with nothing typed it goes back.
        search.closeBox = {
            if (nav.query.isNotEmpty()) {
                nav.clearSearch()
                true
            } else false
        }
        onDispose { search.closeBox = { false } }
    }
    LaunchedEffect(search.focusBox) {
        if (!search.focusBox) return@LaunchedEffect
        for (attempt in 0 until FOCUS_TRIES) {
            if (tookFocus(search.box)) break
            withFrameNanos {}
        }
        search.focusBox = false
    }
    SkyField(
        nav.query,
        { nav.query = it; nav.picked = 0 },
        "Search settings",
        Modifier.fillMaxWidth().focusRequester(search.box).onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val results = searchSettings(nav.query)
            when (event.key) {
                Key.DirectionDown -> results.isNotEmpty().also { if (it) nav.picked = (nav.picked + 1).coerceAtMost(results.lastIndex) }
                Key.DirectionUp -> results.isNotEmpty().also { if (it) nav.picked = (nav.picked - 1).coerceAtLeast(0) }
                Key.Enter, Key.NumPadEnter -> results.getOrNull(nav.picked)?.let { nav.openSetting(it); true } ?: false
                Key.Escape -> nav.query.isNotEmpty().also { if (it) nav.clearSearch() }
                else -> false
            }
        },
        leading = SkyIcon.Search,
        trailing = {
            if (nav.query.isEmpty()) {
                val shape = RoundedCornerShape(4.dp)
                Text(
                    "Ctrl+F", color = c.textSecondary, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(end = 8.dp).border(1.dp, c.stroke, shape).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            } else {
                // The button goes once the box is empty, so the cursor goes back in the box.
                SkyIconButton(SkyIcon.Close, "Clear search", { nav.clearSearch(); search.focusBox = true })
            }
        },
    )
}

/** The results that replace the list while the box has text: a count with the keys, then each title over its place. */
@Composable
internal fun SettingsResults(nav: SettingsNavigation) {
    val c = LocalSkyTheme.current.colors
    val results = remember(nav.query) { searchSettings(nav.query) }
    Text(
        when (results.size) {
            0 -> "No settings match"
            1 -> "1 setting found · Enter to open, Esc to clear"
            else -> "${results.size} settings found · ↑ ↓ to move, Enter to open, Esc to clear"
        },
        color = c.textSecondary, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 2.dp),
    )
    results.forEachIndexed { index, result ->
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(SkyRadius.control))
                .background(if (index == nav.picked) c.accentSubtle else Color.Transparent)
                .skyClickable({ nav.picked = index; nav.openSetting(result) }, role = Role.Button)
                // Named with its place, so it isn't a second control named like the setting it opens beside it.
                .accessibleName("${result.title}, in ${listOfNotNull(result.page, result.part).joinToString(", ")}")
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(boldMatch(result.title, nav.query), color = c.text, style = MaterialTheme.typography.bodyMedium)
            Text(result.place, color = c.accent, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** [title] with the first typed word in bold where it appears. */
private fun boldMatch(title: String, query: String): AnnotatedString {
    val word = query.split(Regex("\\s+")).firstOrNull { it.isNotEmpty() } ?: return AnnotatedString(title)
    val at = title.indexOf(word, ignoreCase = true)
    if (at < 0) return AnnotatedString(title)
    return buildAnnotatedString {
        append(title)
        addStyle(SpanStyle(fontWeight = FontWeight.Bold), at, at + word.length)
    }
}
