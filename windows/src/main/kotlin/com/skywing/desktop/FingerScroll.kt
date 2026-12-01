package com.skywing.desktop

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.skywing.desktop.ui.adaptive.LocalFingerPress
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch

/**
 * Finger scroll (small batch, owner 2026-12-01: "I can't scroll any page with touch"). Windows gives SkyWing a finger
 * as mouse input, and Compose never scrolls on a mouse drag, so nothing scrolled by finger. On a press that is a finger
 * ([LocalFingerPress]), a drag past the touch slop along [orientation] scrolls [state] and its moves are taken, so the
 * card under the finger doesn't open; letting go with speed glides on with Compose's own fling, and a finger on a
 * gliding list stops it. A drag that goes the other way, or that a child already took (a row inside the page, a
 * slider), is left alone. A mouse drag does what it did. Goes before `verticalScroll`/`horizontalScroll`, so the moves
 * are measured where the content doesn't move.
 */
internal fun Modifier.fingerScroll(state: ScrollableState, orientation: Orientation = Orientation.Vertical): Modifier = composed {
    val finger = LocalFingerPress.current
    val fling = ScrollableDefaults.flingBehavior()
    val scope = rememberCoroutineScope()
    val vertical = orientation == Orientation.Vertical
    pointerInput(state, vertical) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.type != PointerType.Mouse || !finger()) return@awaitEachGesture
            if (state.isScrollInProgress) scope.launch { state.stopScroll(MutatePriority.UserInput) }
            val slop = viewConfiguration.touchSlop
            val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
            var moved = Offset.Zero
            var dragging = false
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    if (dragging) change.consume()
                    break
                }
                if (!dragging && change.isConsumed) return@awaitEachGesture
                tracker.addPosition(change.uptimeMillis, change.position)
                val step = change.positionChange()
                var delta = if (vertical) step.y else step.x
                if (!dragging) {
                    moved += step
                    if (moved.getDistance() <= slop) continue
                    val along = if (vertical) moved.y else moved.x
                    val across = if (vertical) moved.x else moved.y
                    if (abs(along) < abs(across)) return@awaitEachGesture
                    dragging = true
                    // Only what went past the slop moves the page, so it doesn't jump.
                    delta = along - sign(along) * slop
                }
                state.dispatchRawDelta(-delta)
                change.consume()
            }
            if (dragging) {
                val velocity = tracker.calculateVelocity()
                val speed = -(if (vertical) velocity.y else velocity.x)
                scope.launch { state.scroll { with(fling) { performFling(speed) } } }
            }
        }
    }
}
