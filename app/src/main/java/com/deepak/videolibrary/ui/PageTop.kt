package com.deepak.videolibrary.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset

/*
 * Scrolling the whole screen (owner, 2026-12-16: "it should take full screen to scroll currently there is a border
 * at the top"). In Cinema Glass and Cinema Droplet a page reaches the very top of the window, behind the status bar
 * and the tab bar when that is at the top. The room those need ([PageTop.inset]) is kept by the page's own
 * [CollapsingHeader], above its words: it slides away with the header as the list scrolls down, so the list then has
 * the whole screen, and comes back with it. A page with no such header asks to start below that room
 * ([belowPageTop]).
 *
 * Nothing here is worked out from who is on the page after the page has been laid out: parts of a page are often
 * composed while it is being laid out (a pager's pages, a pane that measures its room first), and a page cannot be
 * laid out again from inside its own laying out. So a header takes the room when it is its turn, and a page without
 * one says so where it is called.
 */

/** The room at the top of one page (or one pane of a page), and who is keeping it. */
@Stable
internal class PageTop(inset: Int) {
    /** How much of the top of the window the bars over it take, in pixels. */
    var inset by mutableIntStateOf(inset)

    /** Counts each time the section's button is tapped again: the page scrolls to its top, and its header opens with it. */
    var opens by mutableIntStateOf(0)

    /** How strong the shade under the status bar is, 0 to 1, read while drawing. The Videos banner takes it away. */
    var shade: () -> Float by mutableStateOf({ 1f })

    private val outer = mutableStateListOf<Any>()
    private val inner = mutableStateListOf<Any>()

    /**
     * Whether [keeper] is the one that keeps the room: the page's own header, or, while that is not shown, the header
     * of a page inside it (a folder opened in the Folders hub, which then has the top to itself).
     */
    fun leads(keeper: Any): Boolean = if (outer.isNotEmpty()) outer.first() === keeper else inner.firstOrNull() === keeper

    fun join(keeper: Any, inside: Boolean) {
        val list = if (inside) inner else outer
        if (keeper !in list) list += keeper
    }

    fun leave(keeper: Any) {
        outer -= keeper
        inner -= keeper
    }
}

/** The page's top, where pages reach the top of the window; null where they start below the bars, as they always did. */
internal val LocalPageTop = compositionLocalOf<PageTop?> { null }

/**
 * One page, or one pane of a page that has panes side by side or one sliding in over another (Settings): each gets
 * the room at the top for itself, and its [CollapsingHeader] keeps it. [shade] pixels at the very top are shaded a
 * little, so what scrolls under the status bar's clock and symbols does not fight them. [inset] 0 changes nothing.
 */
@Composable
internal fun PageTopSlot(inset: Int, modifier: Modifier = Modifier, shade: Int = 0, content: @Composable () -> Unit) {
    val top = remember { PageTop(inset) }
    SideEffect { top.inset = inset }
    // The page's own colour (glass themes paint the page as a wallpaper, and leave the scheme's background clear).
    val shadeColor = LocalLibraryTheme.current.background
    // With no room to keep (the other themes, or a notice above the page) headers behave as they always did.
    CompositionLocalProvider(LocalPageTop provides if (inset > 0) top else null) {
        Box(
            modifier
                .then(
                    if (shade <= 0 || inset <= 0) Modifier else Modifier.drawWithContent {
                        drawContent()
                        val strength = top.shade().coerceIn(0f, 1f)
                        if (strength > 0f) drawRect(
                            Brush.verticalGradient(listOf(shadeColor.copy(alpha = 0.72f), shadeColor.copy(alpha = 0f)), endY = shade.toFloat()),
                            topLeft = Offset.Zero, size = Size(size.width, shade.toFloat()), alpha = strength,
                        )
                    },
                ),
        ) { content() }
    }
}

/** For a page with no sliding header of its own: starts it below the bars at the top, where pages reach the top of the window. */
@Composable
internal fun Modifier.belowPageTop(): Modifier {
    val top = LocalPageTop.current ?: return this
    return layout { measurable, constraints ->
        val pad = top.inset.coerceAtLeast(0)
        val placeable = measurable.measure(constraints.offset(vertical = -pad))
        layout(placeable.width, placeable.height + pad) { placeable.place(0, pad) }
    }
}
