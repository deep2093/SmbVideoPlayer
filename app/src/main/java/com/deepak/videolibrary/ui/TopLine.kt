package com.deepak.videolibrary.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The tab bar's line (owner, 2026-12-16: "search bar and three dot menu should be at top right corner"). Where the
 * tabs are at the top of a wide screen in Cinema Glass and Cinema Droplet, the page showing puts its own top bar on
 * the same line: its title at the start, its buttons at the end, the tabs between them. They stay there while the
 * page scrolls, so nothing of the page has to come back down for them.
 */

/**
 * What one page has on the line: [start] before the tabs, [end] after them. [hasStart] is false while the page has
 * nothing to put before them (Videos, which has no title): then nothing is drawn there, its glass neither.
 */
@Stable
internal class TopLineBar(
    val owner: Any, val start: @Composable () -> Unit, val end: @Composable () -> Unit, hasStart: State<Boolean>,
) {
    val hasStart: Boolean by hasStart
}

/** The glass behind what a page has at the start of the line. */
internal const val TOP_LINE_START_TAG = "top-line-start"

/** The line itself: one bar for each section that has put one there. */
@Stable
internal class TopLine {
    private val bars = mutableStateMapOf<Int, TopLineBar>()

    fun bar(tab: Int): TopLineBar? = bars[tab]

    fun put(tab: Int, bar: TopLineBar) {
        bars[tab] = bar
    }

    /** Takes [owner]'s bar away; a bar another part of the page has put there since stays. */
    fun drop(tab: Int, owner: Any) {
        if (bars[tab]?.owner === owner) bars.remove(tab)
    }
}

/** A section's place on the line. */
@Stable
internal class TopLineSeat(val line: TopLine, val tab: Int)

/** The page's place on the tab line; null where there is no such line (a phone, the tabs at the bottom, the other themes). */
internal val LocalTopLine = compositionLocalOf<TopLineSeat?> { null }

/** Whether the line is drawn low, with smaller buttons: on a phone, where two full-size buttons took a quarter of its width. */
internal val LocalTopLineLow = compositionLocalOf { false }

/** The height of what lies on the line, and of each button on it. */
internal fun topLineHeight(low: Boolean): Dp = if (low) 40.dp else 48.dp

/**
 * Puts [start] and [end] on the tab line, for as long as the caller is on the page, and says whether there was a line
 * to put them on. Where there is none the caller draws its bar in place, as it always did. The page's own ink goes
 * with them (the Videos banner's white, say).
 */
@Composable
internal fun onTopLine(hasStart: Boolean = true, start: @Composable () -> Unit, end: @Composable () -> Unit): Boolean {
    val seat = LocalTopLine.current ?: return false
    val owner = remember { Any() }
    // Read through state: what the page draws now is on the line in the same frame (a letter typed into search,
    // say), and the line is told of a new bar only when there is one.
    val startNow = rememberUpdatedState(start)
    val endNow = rememberUpdatedState(end)
    val hasStartNow = rememberUpdatedState(hasStart)
    val ink = rememberUpdatedState(LocalContentColor.current)
    val bar = remember(owner) {
        TopLineBar(
            owner,
            start = { CompositionLocalProvider(LocalContentColor provides ink.value) { HandedOver(startNow.value) } },
            end = { CompositionLocalProvider(LocalContentColor provides ink.value) { HandedOver(endNow.value) } },
            hasStart = hasStartNow,
        )
    }
    DisposableEffect(seat, bar) {
        seat.line.put(seat.tab, bar)
        onDispose { seat.line.drop(seat.tab, owner) }
    }
    return true
}

/** Whether something handed over has been drawn before. All of it is drawn again when this changes. */
private val LocalDrawnBefore = staticCompositionLocalOf { false }

/**
 * Draws [content], a page's title or buttons that the page hands over to be shown here. A page in a pager (Folders) is put
 * together apart from this: if it changes in the very pass in which this first shows its content, Compose does not know
 * this as a place to redraw yet, and never tells it again. So once it is there, all of it is drawn a second time.
 */
@Composable
internal fun HandedOver(content: @Composable () -> Unit) {
    var drawnBefore by remember(content) { mutableStateOf(false) }
    SideEffect { drawnBefore = true }
    CompositionLocalProvider(LocalDrawnBefore provides drawnBefore, content = content)
}

/**
 * How wide each end of the tab line is on a screen [width] wide with the tabs [tabs] wide between them, and the least
 * that is worth having: a title, or a search button and a menu with room to spare.
 */
internal fun topLineSide(width: Dp, tabs: Dp): Dp = (width - PAGE_MARGIN * 2 - tabs - TOP_LINE_GAP * 2) / 2
internal val TOP_LINE_GAP = 12.dp
internal val TOP_LINE_LEAST = 200.dp

/** Where the line with a page's title and buttons is. */
internal enum class TopLinePlace {
    /** There is none: the page draws its own bar (the six other themes). */
    NONE,

    /** On the tabs' own line, the title before them and the buttons after them. */
    BESIDE_TABS,

    /** The tabs are at the top with no room beside them: a line of its own under them. */
    UNDER_TABS,

    /** The tabs are at the bottom, or at the side: a line of its own at the top. */
    ALONE,
}

/** The room a line of its own takes at the top of a page: the line and a little air. */
internal val TOP_LINE_ROOM = 64.dp

/**
 * Where the line is, in Cinema Glass and Cinema Droplet ([fullTop]) on a screen [width] wide. Wherever the tabs are,
 * the title and the buttons float at the top and stay there, so nothing has to slide back in over a list (owner,
 * 2026-12-16: "when bottom toolbar selected scrolling up have same bug like top header comes out").
 */
internal fun topLinePlace(tabsAtTop: Boolean, fullTop: Boolean, width: Dp): TopLinePlace = when {
    !fullTop -> TopLinePlace.NONE
    !tabsAtTop -> TopLinePlace.ALONE
    tabNamesBeside(width - 32.dp) && topLineSide(width, dockWidth(namesBeside = true)) >= TOP_LINE_LEAST -> TopLinePlace.BESIDE_TABS
    else -> TopLinePlace.UNDER_TABS
}
