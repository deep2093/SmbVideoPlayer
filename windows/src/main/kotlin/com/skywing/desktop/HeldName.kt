package com.skywing.desktop

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import com.skywing.desktop.ui.adaptive.LocalFingerPress
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long a finger holds an icon-only button before its name shows. */
internal const val FINGER_HOLD_MILLIS = 500L

/** How long the name stays after the finger lets go. */
internal const val HELD_NAME_STAYS_MILLIS = 1500L

/** The test tag of the name a finger's hold shows. */
internal const val HELD_NAME_TAG = "held-name"

/**
 * A finger that holds an icon-only button sees its name (small batch polish, owner 2026-12-01: the bars are "Icons
 * only", and a finger can't hover for the tooltip). After [FINGER_HOLD_MILLIS] [showing] turns on, and letting go then
 * doesn't press the button; the name goes [HELD_NAME_STAYS_MILLIS] later. A tap, and every mouse press, do what they
 * did. Windows gives SkyWing a finger as mouse input, so a press is a finger when [LocalFingerPress] says so.
 */
internal fun Modifier.fingerHoldName(showing: MutableState<Boolean>): Modifier = composed {
    val finger = LocalFingerPress.current
    val scope = rememberCoroutineScope()
    var hiding: Job? = null
    pointerInput(showing) {
        awaitEachGesture {
            // The first pass, so a hold's release is taken before the button's click sees it.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val isFinger = down.type == PointerType.Touch || (down.type == PointerType.Mouse && finger())
            if (!isFinger) return@awaitEachGesture
            val ended = withTimeoutOrNull(FINGER_HOLD_MILLIS) { waitForUpOrCancellation(PointerEventPass.Initial); true }
            if (ended == true) return@awaitEachGesture
            hiding?.cancel()
            showing.value = true
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
            hiding = scope.launch {
                delay(HELD_NAME_STAYS_MILLIS)
                showing.value = false
            }
        }
    }
}

/** The name a finger's hold shows ([fingerHoldName]), above the button (below it at the window's top). */
@Composable
internal fun HeldName(name: String, showing: Boolean) {
    if (!showing) return
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val above = object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
            val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
            val y = (anchorBounds.top - gap - popupContentSize.height).takeIf { it >= 0 } ?: (anchorBounds.bottom + gap)
            return IntOffset(x, y)
        }
    }
    Popup(popupPositionProvider = above) {
        Box(Modifier.testTag(HELD_NAME_TAG).semantics(mergeDescendants = true) {}) { SkyTooltip(name) }
    }
}
