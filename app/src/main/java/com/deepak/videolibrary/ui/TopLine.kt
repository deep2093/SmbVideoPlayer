package com.deepak.videolibrary.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The tab bar's line (owner, 2026-12-16: "search bar and three dot menu should be at top right corner"). Where the
 * tabs are at the top of a wide screen in Cinema Glass and Cinema Droplet, the page showing puts its own top bar on
 * the same line: its title at the start, its buttons at the end, the tabs between them. They stay there while the
 * page scrolls, so nothing of the page has to come back down for them.
 */

/** What one page has on the line: [start] before the tabs, [end] after them. */
@Stable
internal class TopLineBar(val owner: Any, val start: @Composable () -> Unit, val end: @Composable () -> Unit)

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

/**
 * Puts [start] and [end] on the tab line, for as long as the caller is on the page, and says whether there was a line
 * to put them on. Where there is none the caller draws its bar in place, as it always did. The page's own ink goes
 * with them (the Videos banner's white, say).
 */
@Composable
internal fun onTopLine(start: @Composable () -> Unit, end: @Composable () -> Unit): Boolean {
    val seat = LocalTopLine.current ?: return false
    val owner = remember { Any() }
    // Read through state: what the page draws now is on the line in the same frame (a letter typed into search,
    // say), and the line is told of a new bar only when there is one.
    val startNow = rememberUpdatedState(start)
    val endNow = rememberUpdatedState(end)
    val ink = rememberUpdatedState(LocalContentColor.current)
    val bar = remember(owner) {
        TopLineBar(
            owner,
            start = { CompositionLocalProvider(LocalContentColor provides ink.value) { startNow.value() } },
            end = { CompositionLocalProvider(LocalContentColor provides ink.value) { endNow.value() } },
        )
    }
    DisposableEffect(seat, bar) {
        seat.line.put(seat.tab, bar)
        onDispose { seat.line.drop(seat.tab, owner) }
    }
    return true
}

/**
 * How wide each end of the tab line is on a screen [width] wide with the tabs [tabs] wide between them, and the least
 * that is worth having: a title, or a search button and a menu with room to spare.
 */
internal fun topLineSide(width: Dp, tabs: Dp): Dp = (width - PAGE_MARGIN * 2 - tabs - TOP_LINE_GAP * 2) / 2
internal val TOP_LINE_GAP = 12.dp
internal val TOP_LINE_LEAST = 200.dp

/** Whether pages put their top bars on the tab line: the tabs are at the top, names beside symbols, with room at both ends. */
internal fun topLineOn(tabsAtTop: Boolean, fullTop: Boolean, width: Dp): Boolean =
    tabsAtTop && fullTop && tabNamesBeside(width - 32.dp) && topLineSide(width, dockWidth(namesBeside = true)) >= TOP_LINE_LEAST
