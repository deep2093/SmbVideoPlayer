package com.deepak.videolibrary.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Cinema Glass's liquid bar (owner, 2026-12-15): one film of glass marks the chosen tab. It slides to a tab on a soft
 * spring, follows a finger dragged across the bar and settles on the nearest tab when the finger lifts; and the glass
 * lights up where it is touched. Everything that moves is read while drawing, so none of it composes the bar again.
 */

/**
 * Where the chosen tab's film sits while a finger is at [x] on the bar: a tab number with a fraction, the film's
 * centre under the finger, kept on the bar. [inset] is the bar's padding before the first tab.
 */
internal fun dockPositionAt(x: Float, inset: Float, tabWidth: Float, count: Int): Float =
    if (count <= 1 || tabWidth <= 0f) 0f else ((x - inset) / tabWidth - 0.5f).coerceIn(0f, (count - 1).toFloat())

/** The tab a film at [position] settles on when the finger lifts: the nearest one. */
internal fun dockTabAt(position: Float, count: Int): Int = position.roundToInt().coerceIn(0, (count - 1).coerceAtLeast(0))

/** What a finger is doing on the liquid bar. */
@Stable
internal class LiquidDockState {
    /** A finger is down on the bar. */
    var pressed by mutableStateOf(false)

    /** The finger has moved sideways far enough to carry the film with it. */
    var dragging by mutableStateOf(false)

    /** While dragging: where the film is, as a tab number with a fraction. */
    var dragPosition by mutableFloatStateOf(0f)
}

/**
 * The film: where it is (a tab number with a fraction) and how far it has swollen under the finger (0 to 1). While a
 * finger carries it, its place is read straight from the finger as it is drawn, so it can never fall behind a drag.
 */
@Stable
internal class LiquidFilm(
    private val rest: Animatable<Float, AnimationVector1D>,
    private val follow: Animatable<Float, AnimationVector1D>,
    private val state: LiquidDockState,
    val swell: State<Float>,
) {
    /** Read while drawing. */
    val position: Float get() = rest.value + (state.dragPosition - rest.value) * follow.value
}

/** The film for [selected]: at rest on that tab, carried by a drag, and swelling a little while the bar is held. */
@Composable
internal fun rememberLiquidFilm(selected: Int, state: LiquidDockState): LiquidFilm {
    // Where it rests, and how much of the way from there to the finger it is drawn (0 at rest, 1 carried).
    val rest = remember { Animatable(selected.toFloat()) }
    val follow = remember { Animatable(0f) }
    LaunchedEffect(selected, state.dragging) {
        if (state.dragging) {
            // Picked up: it flows to the finger in a moment (it may have been on another tab), then stays under it.
            follow.animateTo(1f, tween(110, easing = LinearOutSlowInEasing))
        } else {
            // Let go: from wherever the finger left it, to the chosen tab on a soft spring with a little overshoot.
            rest.snapTo(rest.value + (state.dragPosition - rest.value) * follow.value)
            follow.snapTo(0f)
            rest.animateTo(selected.toFloat(), spring(dampingRatio = 0.72f, stiffness = 300f))
        }
    }
    val swell = animateFloatAsState(
        when {
            state.dragging -> 1f
            state.pressed -> 0.45f
            else -> 0f
        },
        spring(dampingRatio = 0.6f, stiffness = 420f),
        label = "film swell",
    )
    return remember(rest, follow, state, swell) { LiquidFilm(rest, follow, state, swell) }
}

/**
 * Draws the film behind a row of [count] equal tabs: [fill] with a fine bright [edge], a little larger and brighter
 * while it is held or dragged.
 */
internal fun Modifier.liquidFilm(film: LiquidFilm, count: Int, fill: Color, edge: Color): Modifier = drawBehind {
    if (count <= 0) return@drawBehind
    val swell = film.swell.value.coerceIn(0f, 1.2f)
    val tab = size.width / count
    val width = tab * (1f + 0.09f * swell)
    val height = size.height * (1f + 0.13f * swell)
    // The tabs run from the right in right-to-left languages, and the film goes with them.
    val along = (film.position + 0.5f) * tab
    val centre = if (layoutDirection == LayoutDirection.Rtl) size.width - along else along
    val topLeft = Offset(centre - width / 2f, (size.height - height) / 2f)
    val corner = CornerRadius(height / 2f)
    drawRoundRect(fill.copy(alpha = (fill.alpha + 0.11f * swell).coerceAtMost(1f)), topLeft, Size(width, height), corner)
    drawRoundRect(
        Brush.verticalGradient(
            listOf(edge.copy(alpha = 0.55f), edge.copy(alpha = 0.12f), edge.copy(alpha = 0.3f)),
            startY = topLeft.y, endY = topLeft.y + height,
        ),
        topLeft, Size(width, height), corner, style = Stroke(1.dp.toPx()),
    )
}

/**
 * On the bar: a finger dragged sideways carries the film ([state]); lifting it chooses the tab under the film
 * ([onSelect]), unless that is the tab already chosen ([selected]): dragging away and back is a change of mind.
 * [onCross] runs each time the film passes onto another tab. A tap is left to the tabs themselves. [inset] is the
 * bar's padding before the first tab.
 */
@Composable
internal fun Modifier.liquidDockDrag(
    state: LiquidDockState,
    selected: Int,
    count: Int,
    inset: Dp,
    enabled: Boolean,
    onCross: () -> Unit,
    onSelect: (Int) -> Unit,
): Modifier {
    val select by rememberUpdatedState(onSelect)
    val cross by rememberUpdatedState(onCross)
    val chosen by rememberUpdatedState(selected)
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    if (!enabled) return this
    return pointerInput(state, count, inset, rightToLeft) {
        val insetPx = inset.toPx()
        // Counted from the side the first tab is on.
        fun along(x: Float) = if (rightToLeft) size.width - x else x
        awaitEachGesture {
            // Seen before the tabs see it, and left to them unless it turns into a sideways drag.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            state.pressed = true
            var over = -1
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val tabWidth = (size.width - insetPx * 2f) / count
                    if (!state.dragging && abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) {
                        over = dockTabAt(dockPositionAt(along(down.position.x), insetPx, tabWidth, count), count)
                        state.dragPosition = dockPositionAt(along(change.position.x), insetPx, tabWidth, count)
                        state.dragging = true
                    }
                    if (state.dragging) {
                        // The drag is the bar's now: the tab under the finger does not also take it as a tap.
                        change.consume()
                        state.dragPosition = dockPositionAt(along(change.position.x), insetPx, tabWidth, count)
                        val now = dockTabAt(state.dragPosition, count)
                        if (now != over) {
                            over = now
                            cross()
                        }
                    }
                }
                if (state.dragging) dockTabAt(state.dragPosition, count).let { tab -> if (tab != chosen) select(tab) }
            } finally {
                state.dragging = false
                state.pressed = false
            }
        }
    }
}

/**
 * Glass that lights up under the finger: a soft pool of light where it is touched, following the touch and fading when
 * it lifts. Drawn over the glass and under what is on it; it never takes the touch from anything.
 */
@Composable
internal fun Modifier.touchLight(): Modifier {
    val strength = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var at by remember { mutableStateOf(Offset.Zero) }
    return this
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                at = down.position
                scope.launch { strength.animateTo(0.95f, tween(70)) }
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        at = change.position
                    }
                } finally {
                    scope.launch { strength.animateTo(0f, tween(380)) }
                }
            }
        }
        .drawWithContent {
            val lit = strength.value
            if (lit > 0.005f) {
                val wide = 108.dp.toPx()
                val tall = 70.dp.toPx()
                scale(1f, tall / wide, pivot = at) {
                    drawCircle(
                        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.38f * lit), Color.Transparent), center = at, radius = wide),
                        radius = wide, center = at,
                    )
                }
            }
            drawContent()
        }
}
