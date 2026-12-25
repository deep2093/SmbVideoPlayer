package com.deepak.videolibrary.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Where the player's note goes between the player's controls. Under the top bar, when it fits between that and the
 * buttons in the middle. Else just above the timeline, when it fits between the middle buttons and that. Else under
 * the top bar all the same, over what lies below it: the middle buttons, and with the largest letters on the
 * smallest screens the timeline too. It takes no taps, so what it covers stays in reach.
 */
internal object NotePlace {
    enum class Where { UNDER_THE_TOP, ABOVE_THE_TIMELINE, OVER_THE_MIDDLE }

    /**
     * All counted from the screen's top in one unit: [topEnd] is the top bar's lower edge, [middleFrom] and [middleTo]
     * the middle buttons' upper and lower edge, [bottomFrom] the upper edge of the timeline with its buttons. The note
     * is [height] high and keeps [room] free above and below itself.
     */
    fun where(topEnd: Int, middleFrom: Int, middleTo: Int, bottomFrom: Int, height: Int, room: Int): Where = when {
        topEnd + room + height + room <= middleFrom -> Where.UNDER_THE_TOP
        middleTo + room + height + room <= bottomFrom -> Where.ABOVE_THE_TIMELINE
        else -> Where.OVER_THE_MIDDLE
    }

    /** The note's upper edge in that place. */
    fun top(topEnd: Int, middleFrom: Int, middleTo: Int, bottomFrom: Int, height: Int, room: Int): Int =
        if (where(topEnd, middleFrom, middleTo, bottomFrom, height, room) == Where.ABOVE_THE_TIMELINE) bottomFrom - room - height else topEnd + room
}

/**
 * Where the player's controls lie, as they tell it each time they are laid out: the top bar's lower edge, the middle
 * buttons, and the upper edge of the timeline with its buttons, in points of the window's content from its top. Kept
 * when the controls fade, so that a note stays where it is. [size] is the size of the controls' own area they hold
 * for: after a turn of the screen they are not used until the controls have been laid out anew.
 */
internal class PlayerControlPlaces {
    var size by mutableStateOf(IntSize.Zero)
        private set
    var topEnd by mutableStateOf<Int?>(null)
        private set
    var middleFrom by mutableStateOf<Int?>(null)
        private set
    var middleTo by mutableStateOf<Int?>(null)
        private set
    var bottomFrom by mutableStateOf<Int?>(null)
        private set

    /** The top bar, with the title under it on a narrow screen, was laid out in an area of [area]. */
    fun top(at: LayoutCoordinates, area: IntSize) {
        size = area
        topEnd = at.boundsInRoot().bottom.roundToInt()
    }

    /** The row of buttons in the middle was. */
    fun middle(at: LayoutCoordinates, area: IntSize) {
        size = area
        val bounds = at.boundsInRoot()
        middleFrom = bounds.top.roundToInt()
        middleTo = bounds.bottom.roundToInt()
    }

    /** The timeline's row was; the buttons under it follow. */
    fun bottom(at: LayoutCoordinates, area: IntSize) {
        size = area
        bottomFrom = at.boundsInRoot().top.roundToInt()
    }

    companion object {
        /** The one the player's controls and its note share: there is one player on the screen. */
        val shared = PlayerControlPlaces()
    }
}

/**
 * Lays [note] out over the whole of the player's screen, in the place [NotePlace] names between the controls that
 * [places] knows of, inside what [insets] leave and with a little room at every edge. Where the controls have not
 * been laid out in this size yet, their usual places are taken.
 */
@Composable
internal fun NoteBetweenControls(insets: WindowInsets, places: PlayerControlPlaces, note: @Composable () -> Unit) {
    // The size of the whole area, as the controls have it: taken before what the insets leave out is taken off.
    val whole = remember { IntArray(2) }
    Layout(
        content = note,
        modifier = Modifier.fillMaxSize()
            .layout { measurable, constraints ->
                whole[0] = constraints.maxWidth
                whole[1] = constraints.maxHeight
                val inner = measurable.measure(constraints)
                layout(inner.width, inner.height) { inner.place(0, 0) }
            }
            .windowInsetsPadding(insets),
    ) { measurables, constraints ->
        val edge = 12.dp.roundToPx()
        val room = 8.dp.roundToPx()
        val placeable = measurables.single().measure(Constraints(maxWidth = (constraints.maxWidth - 2 * edge).coerceAtLeast(0)))
        // The controls' usual places, for a size they have not been laid out in yet.
        val usualTopEnd = (if (whole[0] < 560.dp.roundToPx()) 104.dp else 56.dp).roundToPx()
        val usualMiddle = 38.dp.roundToPx()
        val usualBottom = constraints.maxHeight - 124.dp.roundToPx()
        layout(constraints.maxWidth, constraints.maxHeight) {
            // The controls tell their places from the top of the window's content; this layer begins under what the insets leave out.
            val own = coordinates?.positionInRoot()?.y?.roundToInt() ?: 0
            val known = places.takeIf { it.size == IntSize(whole[0], whole[1]) }
            val top = NotePlace.top(
                topEnd = known?.topEnd?.minus(own) ?: usualTopEnd,
                middleFrom = known?.middleFrom?.minus(own) ?: (constraints.maxHeight / 2 - usualMiddle),
                middleTo = known?.middleTo?.minus(own) ?: (constraints.maxHeight / 2 + usualMiddle),
                bottomFrom = known?.bottomFrom?.minus(own) ?: usualBottom,
                height = placeable.height, room = room,
            )
            // Whatever the controls say, the whole note stays on the screen: it is never cut. On a screen so small
            // that it cannot lie under the top bar in full, it moves up over the bar.
            placeable.place((constraints.maxWidth - placeable.width) / 2, top.coerceAtMost(constraints.maxHeight - edge - placeable.height).coerceAtLeast(edge))
        }
    }
}
