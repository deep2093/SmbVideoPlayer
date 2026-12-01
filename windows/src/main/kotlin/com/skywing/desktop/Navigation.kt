package com.skywing.desktop

import com.skywing.desktop.ui.theme.LineShape
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.withFrameNanos
import com.skywing.desktop.ui.theme.SkyMotion
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.theme.SkyRadius

/** A section of the main navigation (M3 design brief 5.2). [short] is the label under the icon on the narrow rail. */
internal class Section(val id: String, val label: String, val short: String, val icon: SkyIcon)

internal const val NOW_PLAYING = "Now Playing"
internal const val SETTINGS = "Settings"

/**
 * One back for the mouse back button, Esc and Alt+← (spec 5.10, M3 review): the page's own back first (a folder in
 * Folders, a share in Files, a Settings page; on Videos a selection ends, as it does in Folders), else the page before.
 * True when something moved.
 */
internal fun shellBack(
    selected: String,
    previous: String,
    folders: () -> Boolean,
    files: (() -> Boolean)?,
    settings: (() -> Boolean)?,
    videosSelection: SelectionState,
    /** Continue watching's own selection, on Home and Videos (canvas board 5). */
    continuePicks: SelectionState,
    goPrevious: () -> Unit,
): Boolean = when {
    selected == "Folders" && folders() -> true
    selected == "Files" && files?.invoke() == true -> true
    selected == SETTINGS && settings?.invoke() == true -> true
    selected == "Videos" && videosSelection.active -> { videosSelection.clear(); true }
    (selected == "Home" || selected == "Videos") && continuePicks.active -> { continuePicks.clear(); true }
    selected == NOW_PLAYING || selected != previous -> { goPrevious(); true }
    else -> false
}

/**
 * Whether [shellBack] has somewhere to go, so the on-screen Back arrow is greyed otherwise (small batch, owner
 * 2026-12-01): something picked, the player, a page before, or a folder opened inside Folders. Files and Settings may
 * have a level of their own open, so there the arrow stays on, and at their top it may do nothing, as Esc does.
 */
internal fun shellCanGoBack(selected: String, previous: String, folderDepth: Boolean, picking: Boolean): Boolean =
    picking || selected == NOW_PLAYING || selected != previous || (selected == "Folders" && folderDepth) ||
        selected == "Files" || selected == SETTINGS

/**
 * The Back arrow of the menu and the top tabs: what Esc, Alt+← and the mouse's back button do ([shellBack]). Named "Go
 * back", not "Back": a folder or actor page has its own "Back" arrow, and two controls with one name confuse a screen
 * reader (and stop the test robot, which never guesses between them).
 */
@Composable
private fun BackArrow(enabled: Boolean, onBack: () -> Unit) {
    SkyIconButton(SkyIcon.Back, GO_BACK, onBack, enabled = enabled, box = LocalAdaptive.current.minTarget)
}

internal const val GO_BACK = "Go back"

/** Alt+← as AWT reports it, taken before the page sees it: back on every page, the player included. */
internal fun isAltBack(keyCode: Int, alt: Boolean, ctrl: Boolean, shift: Boolean, meta: Boolean): Boolean =
    keyCode == java.awt.event.KeyEvent.VK_LEFT && alt && !ctrl && !shift && !meta

/**
 * A plain Esc that nothing on the page used ([consumed] false: no search was cleared, no menu or folder closed), so it
 * goes back. Not on the player, where Esc only leaves full screen: a second Esc never leaves the video.
 */
internal fun isLeftoverEscBack(
    keyCode: Int, alt: Boolean, ctrl: Boolean, shift: Boolean, meta: Boolean, consumed: Boolean, section: String,
): Boolean = keyCode == java.awt.event.KeyEvent.VK_ESCAPE && !alt && !ctrl && !shift && !meta && !consumed && section != NOW_PLAYING

/**
 * A Ctrl+F that nothing on the page used goes to the page's search box ([SearchTargets]): this is how Ctrl+F reaches a
 * page where no control has the focus yet, as after a mouse click on the navigation. Not on the player, which has none.
 */
internal fun isLeftoverSearchKey(
    keyCode: Int, alt: Boolean, ctrl: Boolean, shift: Boolean, meta: Boolean, consumed: Boolean, section: String,
): Boolean = keyCode == java.awt.event.KeyEvent.VK_F && ctrl && !alt && !shift && !meta && !consumed && section != NOW_PLAYING

/**
 * Which key presses are Windows repeating a held key. Back acts once per press: back swaps two pages, so a held Esc or
 * Alt+← would flip between them. [track] every key event before anything acts on it; [repeat] then says whether the
 * press just tracked is a repeat. [reset] when the window loses the focus, as the release may never come.
 */
internal class HeldKeys {
    private val down = HashSet<Int>()

    var repeat = false
        private set

    fun track(id: Int, keyCode: Int) {
        when (id) {
            java.awt.event.KeyEvent.KEY_PRESSED -> repeat = !down.add(keyCode)
            java.awt.event.KeyEvent.KEY_RELEASED -> down.remove(keyCode)
        }
    }

    fun reset() {
        down.clear()
        repeat = false
    }
}

/** What screen readers hear for the Now playing entry; the title is on screen beside it. */
private const val NOW_PLAYING_NAME = "Now playing"

internal val SECTIONS = listOf(
    Section("Home", "Home", "Home", SkyIcon.Home),
    Section("Folders", "Folders", "Folders", SkyIcon.Folder),
    Section("Videos", "Videos", "Videos", SkyIcon.VideoLibrary),
    // The narrow rail and the top tabs say "Drives"; screen readers still hear the full name.
    Section("Files", "Files and drives", "Drives", SkyIcon.Cloud),
)

/** What the navigation shows of the loaded video. */
internal class NowPlaying(val title: String, val paused: Boolean, val progress: Float)

/**
 * One entry of the navigation: a tab with its selected state. Wide: a 20 dp icon beside a Body label, radius 8;
 * narrow: the icon above a Caption label. Selected: the accent at 16 %, accent icon. Hover: layer 3. A [name] other
 * than the label is what screen readers hear.
 */
@Composable
internal fun NavRow(
    label: String,
    icon: SkyIcon,
    selected: Boolean,
    name: String = label,
    narrow: Boolean = false,
    /** How much of the label shows: it fades while the menu glides between wide and folded. */
    labelAlpha: Float = 1f,
    onClick: () -> Unit,
) {
    val c = LocalSkyTheme.current.colors
    val adaptive = LocalAdaptive.current
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val fill = when {
        selected -> c.accentSubtle
        hovered -> c.layer3
        else -> Color.Transparent
    }
    val labelSemantics = (if (name != label) Modifier.clearAndSetSemantics {} else Modifier).alpha(labelAlpha)
    val row = Modifier.fillMaxWidth().clip(RoundedCornerShape(SkyRadius.control)).background(fill)
        .hoverable(hover)
        .skyClickable(onClick, role = Role.Tab)
        .then(if (name != label) Modifier.accessibleName(name) else Modifier)
        .semantics { this.selected = selected }
    if (narrow) {
        Column(
            row.heightIn(min = 56.dp).padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            SkyIconView(icon, if (selected) c.accent else c.textSecondary, size = 20.dp)
            Text(label, color = if (selected) c.text else c.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = labelSemantics)
        }
    } else {
        Row(
            row.heightIn(min = adaptive.rowHeight).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SkyIconView(icon, if (selected) c.accent else c.textSecondary, size = 20.dp)
            Text(label, color = if (selected) c.text else c.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = labelSemantics)
        }
    }
}

/** The menu's two widths, and how long it takes to glide between them (small batch, owner 2026-12-01). */
private val WIDE_RAIL = 240.dp
private val FOLDED_RAIL = 72.dp
private const val RAIL_GLIDE_MILLIS = 200

/**
 * The rail (M3 design brief 5.2) on layer 1 with a 1 px edge on its right: 240 dp with full labels and a Now playing
 * card, or 72 dp with icons over short labels and Now playing as an entry with a progress ring. Every entry is a tab
 * in one group, so one of them is always the selected one. Between the two it glides in 0.2 s (at once with Windows'
 * animation effects off): the wide labels fade out, the layout changes halfway, then the short labels fade in.
 * [footer] goes at the very bottom (the Fold menu switch), told the layout shown and its labels' alpha.
 */
@Composable
internal fun NavRail(
    wide: Boolean,
    selected: String,
    nowPlaying: NowPlaying?,
    onSelect: (String) -> Unit,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier,
    /** A portrait lookup's (done, total) while it runs: shown above Settings, a click opens Settings › Artwork. */
    artwork: Pair<Int, Int>? = null,
    onArtwork: () -> Unit = {},
    footer: (@Composable (wide: Boolean, labelAlpha: Float) -> Unit)? = null,
    /** The Back arrow at the top ([shellBack]); none when null. */
    canGoBack: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    val c = LocalSkyTheme.current.colors
    val animate = LocalAnimationEffects.current
    val width by animateDpAsState(
        if (wide) WIDE_RAIL else FOLDED_RAIL,
        if (animate) tween(RAIL_GLIDE_MILLIS) else snap(),
        label = "menu width",
    )
    val half = (WIDE_RAIL + FOLDED_RAIL) / 2
    val shownWide = width > half
    val labelAlpha = if (shownWide) ((width - half) / (WIDE_RAIL - half)).coerceIn(0f, 1f) else ((half - width) / (half - FOLDED_RAIL)).coerceIn(0f, 1f)
    Column(
        modifier.width(width).fillMaxHeight().background(c.layer1)
            .drawBehind { drawLine(c.stroke, Offset(size.width - 0.5f, 0f), Offset(size.width - 0.5f, size.height), 1f) }
            .padding(horizontal = if (shownWide) 12.dp else 8.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // Folded, the Back arrow sits above the mark; wide, before it (like the Windows Settings app).
        if (onBack != null && !shownWide) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { BackArrow(canGoBack, onBack) }
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = if (shownWide) 8.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (shownWide) Arrangement.spacedBy(10.dp) else Arrangement.Center,
        ) {
            if (onBack != null && shownWide) BackArrow(canGoBack, onBack)
            SkyMark(28.dp)
            if (shownWide) Text("SkyWing", color = c.text, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.alpha(labelAlpha))
        }
        Spacer(Modifier.height(8.dp))
        SECTIONS.forEach { section ->
            NavRow(if (shownWide) section.label else section.short, section.icon, selected == section.id, name = section.label, narrow = !shownWide,
                labelAlpha = labelAlpha) {
                onSelect(section.id)
            }
        }
        Spacer(Modifier.weight(1f))
        if (artwork != null) ArtworkLoading(artwork, shownWide, labelAlpha, onArtwork)
        if (nowPlaying != null) {
            Box(Modifier.alpha(labelAlpha)) {
                if (shownWide) NowPlayingCard(nowPlaying, selected == NOW_PLAYING, { onSelect(NOW_PLAYING) }, onTogglePause)
                else NowPlayingEntry(nowPlaying, selected == NOW_PLAYING) { onSelect(NOW_PLAYING) }
            }
        }
        NavRow(SETTINGS, SkyIcon.Settings, selected == SETTINGS, narrow = !shownWide, labelAlpha = labelAlpha) { onSelect(SETTINGS) }
        footer?.invoke(shownWide, labelAlpha)
    }
}

/** How far a new section's page rises while it fades in. */
private val SECTION_RISE = 16.dp

/**
 * A section's page (owner, 2026-12-01: "moving between differnet section make it smooth with animation"). A new section
 * fades in while it rises 16 dp, in the app's page time (0.25 s, [SkyMotion.PAGE_MS]); the page before goes at once, so
 * only one page is drawn and only one has the keyboard focus and Ctrl+F. The first page shown, and every page with
 * Windows' animation effects off, shows at once. Only the drawing changes: the page is there, and can take the focus,
 * from its first frame. The fade starts once that first frame is drawn, so a page that is slow to build (Settings the
 * first time) doesn't use its time up (small batch polish, owner: "when i open setting it just opens without any kind
 * of animation"; measured: the 0.2 s, 8 dp fade was drawn but read as a cut).
 */
@Composable
internal fun SectionEnter(section: String, content: @Composable () -> Unit) {
    val animate = LocalAnimationEffects.current
    val shown = remember { BooleanArray(1) }
    val enter = remember(section) { Animatable(if (shown[0] && animate) 0f else 1f) }
    SideEffect { shown[0] = true }
    LaunchedEffect(enter) {
        if (enter.value < 1f) {
            withFrameNanos { }
            // LocalAnimationEffects already said yes (a test can choose it), so the page time, eased.
            enter.animateTo(1f, tween(SkyMotion.PAGE_MS, easing = FastOutSlowInEasing))
        }
    }
    val rise = with(LocalDensity.current) { SECTION_RISE.toPx() }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = enter.value; translationY = (1f - enter.value) * rise }) { content() }
}

/** What the menu says while a portrait lookup runs (owner, 2026-12-01: artwork loading on every screen). */
internal fun artworkLoadingText(progress: Pair<Int, Int>): String = "Loading artwork ${progress.first} of ${progress.second}"

/**
 * Artwork loading, in the menu: wide, "Loading artwork 12 of 40" over a thin bar; folded, a ring that fills, named the
 * same. A click opens Settings › Artwork, where its Stop is.
 */
@Composable
internal fun ArtworkLoading(progress: Pair<Int, Int>, wide: Boolean, labelAlpha: Float = 1f, onOpen: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val text = artworkLoadingText(progress)
    val done = if (progress.second > 0) (progress.first.toFloat() / progress.second).coerceIn(0f, 1f) else 0f
    if (wide) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(SkyRadius.control)).skyClickable(onOpen, role = Role.Button)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text, color = c.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(labelAlpha))
            Box(Modifier.fillMaxWidth().height(2.dp).alpha(labelAlpha).clip(LineShape).background(c.control)) {
                Box(Modifier.fillMaxWidth(done).fillMaxHeight().background(c.accent))
            }
        }
    } else {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ArtworkRing(text, done, onOpen) }
    }
}

/** The folded menu's and the top tabs' artwork loading: a ring that fills, with its words in a tooltip. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtworkRing(text: String, done: Float, onOpen: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    TooltipArea(tooltip = { SkyTooltip(text) }, delayMillis = 600) {
        Box(
            Modifier.size(LocalAdaptive.current.minTarget).clip(RoundedCornerShape(SkyRadius.control))
                .skyClickable(onOpen, role = Role.Button).accessibleName(text),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(24.dp).drawBehind {
                    val ring = Stroke(2.dp.toPx())
                    drawCircle(c.control, style = ring)
                    drawArc(c.accent, -90f, 360f * done, false, style = ring)
                },
                contentAlignment = Alignment.Center,
            ) {
                SkyIconView(SkyIcon.Image, c.accent, size = 12.dp)
            }
        }
    }
}

/** The rail's width ([wide], else folded to its icons) and whether it shows the Fold menu [switch]. */
internal data class RailShape(val wide: Boolean, val switch: Boolean)

/**
 * The Fold menu switch decides for every page (owner, 2026-12-01, "One switch everywhere"; it replaced the actor page's
 * own folding and its Keep menu open pin). Only the wide menu (1200 dp and up) has it: narrower, the menu is already
 * its icons, or top tabs.
 */
internal fun railShape(wideRail: Boolean, views: ViewsData): RailShape =
    RailShape(wide = wideRail && !views.foldMenu, switch = wideRail)

/**
 * The Fold menu switch at the bottom of the menu: on, the menu shows only its icons on every page; off, its full
 * names. [wide] is the layout shown now; folded it is an icon with its name in a tooltip. Kept with the views.
 */
@Composable
internal fun FoldMenuSwitch(wide: Boolean, on: Boolean, labelAlpha: Float = 1f, onToggle: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val tint = if (on) c.accent else c.textSecondary
    val state = Modifier.semantics { toggleableState = ToggleableState(on) }
    if (wide) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = LocalAdaptive.current.rowHeight).clip(RoundedCornerShape(SkyRadius.control))
                .background(if (on) c.accentSubtle else Color.Transparent)
                .skyClickable(onToggle, role = Role.Switch).then(state)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SkyIconView(SkyIcon.MenuOpen, tint, size = 20.dp)
            Text(FOLD_MENU, color = if (on) c.text else c.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.alpha(labelAlpha))
        }
    } else {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SkyIconButton(SkyIcon.MenuOpen, FOLD_MENU, onToggle, modifier = state, tint = tint)
        }
    }
}

private const val FOLD_MENU = "Fold menu"

/** The wide rail's Now playing card: the title on one line, a 2 dp accent progress line, and play or pause. */
@Composable
private fun NowPlayingCard(playing: NowPlaying, selected: Boolean, onOpen: () -> Unit, onTogglePause: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Text("Now playing", color = c.textSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 12.dp, top = 8.dp))
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) c.accentSubtle else c.layer2)
            .skyClickable(onOpen, role = Role.Tab).accessibleName(NOW_PLAYING_NAME)
            .semantics { this.selected = selected }
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(playing.title, color = c.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {})
            Box(Modifier.fillMaxWidth().height(2.dp).clip(LineShape).background(c.control)) {
                Box(Modifier.fillMaxWidth(playing.progress.coerceIn(0f, 1f)).fillMaxHeight().background(c.accent))
            }
        }
        SkyIconButton(if (playing.paused) SkyIcon.Play else SkyIcon.Pause, if (playing.paused) "Play" else "Pause", onTogglePause, box = 36.dp, glyph = 20.dp)
    }
}

/** The narrow rail's Now playing entry: the play icon inside a ring that fills with the progress (assumption A1). */
@Composable
private fun NowPlayingEntry(playing: NowPlaying, selected: Boolean, onOpen: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(SkyRadius.control))
            .background(if (selected) c.accentSubtle else Color.Transparent)
            .skyClickable(onOpen, role = Role.Tab).accessibleName(NOW_PLAYING_NAME)
            .semantics { this.selected = selected }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.size(28.dp).drawBehind {
                val ring = Stroke(2.dp.toPx())
                drawCircle(c.control, style = ring)
                drawArc(c.accent, -90f, 360f * playing.progress.coerceIn(0f, 1f), false, style = ring)
            },
            contentAlignment = Alignment.Center,
        ) {
            SkyIconView(if (playing.paused) SkyIcon.Pause else SkyIcon.Play, c.accent, size = 16.dp)
        }
        Text("Playing", color = if (selected) c.text else c.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {})
    }
}

/**
 * The Compact navigation (M3 design brief 5.2): a 48 dp row of tabs at the top of the content, Now playing as a fifth
 * while a video is loaded, and Settings at the right as an icon tab of the same group.
 */
@Composable
internal fun TopTabs(
    selected: String,
    nowPlaying: NowPlaying?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** A portrait lookup's (done, total) while it runs: a ring before Settings that opens Settings › Artwork. */
    artwork: Pair<Int, Int>? = null,
    onArtwork: () -> Unit = {},
    /** The Back arrow before the tabs ([shellBack]); none when null. */
    canGoBack: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    val c = LocalSkyTheme.current.colors
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (onBack != null) BackArrow(canGoBack, onBack)
        SECTIONS.forEach { section ->
            SkyChip(section.short, selected == section.id, { onSelect(section.id) }, name = section.label)
        }
        if (nowPlaying != null) SkyChip("Playing", selected == NOW_PLAYING, { onSelect(NOW_PLAYING) }, name = NOW_PLAYING_NAME)
        Spacer(Modifier.weight(1f))
        if (artwork != null) {
            val done = if (artwork.second > 0) (artwork.first.toFloat() / artwork.second).coerceIn(0f, 1f) else 0f
            ArtworkRing(artworkLoadingText(artwork), done, onArtwork)
        }
        Box(
            Modifier.size(LocalAdaptive.current.minTarget).clip(RoundedCornerShape(SkyRadius.control))
                .background(if (selected == SETTINGS) c.accentSubtle else Color.Transparent)
                .skyClickable({ onSelect(SETTINGS) }, role = Role.Tab).accessibleName(SETTINGS)
                .semantics { this.selected = selected == SETTINGS },
            contentAlignment = Alignment.Center,
        ) {
            SkyIconView(SkyIcon.Settings, if (selected == SETTINGS) c.accent else c.textSecondary, size = 20.dp)
        }
    }
}
