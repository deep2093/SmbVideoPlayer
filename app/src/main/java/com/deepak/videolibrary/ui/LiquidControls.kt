package com.deepak.videolibrary.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

// ---- Cinema Glass's switch and slider (owner, 2026-12-15: "Switches and sliders with a glass thumb") ----

/** The switch: a little wider than Material's, for a thumb that is wider than it is tall. */
private val LIQUID_SWITCH_WIDTH = 58.dp
private val LIQUID_SWITCH_HEIGHT = 32.dp
private val LIQUID_THUMB_WIDTH = 28.dp
private val LIQUID_THUMB_HEIGHT = 24.dp
private val LIQUID_THUMB_INSET = 4.dp

/** The slider: its knob, and the rail the knob runs along. */
private val LIQUID_KNOB_WIDTH = 32.dp
private val LIQUID_KNOB_HEIGHT = 22.dp
private val LIQUID_RAIL_HEIGHT = 6.dp

/** How tall the slider is to take a touch: the knob alone left it 22dp. */
private val LIQUID_SLIDER_TOUCH = 44.dp

/** The dot on the rail at each stop of a slider with steps. */
private val LIQUID_TICK = 3.dp

/** The ring round a control a keyboard or a D-pad has reached: this thick, and this far from the control. */
private val LIQUID_FOCUS_RING = 2.dp

/** How a thumb grows, shrinks and slides: quick, with a little overshoot. */
private val LIQUID_SPRING = spring<Float>(dampingRatio = 0.6f, stiffness = 420f)

/**
 * Raises [held] to 1 on a spring while a finger is on the control and lets it fall to 0 when the finger lifts. Seen
 * before the control itself sees the touch and never taken from it. Nothing is composed again: [held] is read while
 * drawing.
 */
@Composable
private fun Modifier.liquidHold(enabled: Boolean, held: Animatable<Float, AnimationVector1D>): Modifier {
    val scope = rememberCoroutineScope()
    if (!enabled) return this
    return pointerInput(held) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            scope.launch { held.animateTo(1f, LIQUID_SPRING) }
            try {
                var sideways = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val moved = change.position - down.position
                    if (abs(moved.x) > viewConfiguration.touchSlop) sideways = true
                    // A finger that goes up or down first is scrolling the page, not holding the thumb.
                    if (!sideways && abs(moved.y) > viewConfiguration.touchSlop) break
                }
            } finally {
                scope.launch { held.animateTo(0f, LIQUID_SPRING) }
            }
        }
    }
}

/**
 * A liquid thumb centred on [centre]: [rest] in size and [solid] when left alone; while [held] (0 to 1) it grows by
 * [growX] and [growY] and, where the glass effect is on ([glass]), turns to clear glass with a fine bright rim.
 */
private fun DrawScope.drawLiquidThumb(centre: Offset, rest: Size, held: Float, growX: Float, growY: Float, solid: Color, glass: Boolean) {
    // The spring carries it a little past full size; it is never clearer than clear.
    val swell = held.coerceIn(0f, 1.2f)
    val clear = if (glass) swell.coerceAtMost(1f) else 0f
    val width = rest.width * (1f + (growX - 1f) * swell)
    val height = rest.height * (1f + (growY - 1f) * swell)
    val topLeft = Offset(centre.x - width / 2f, centre.y - height / 2f)
    val box = Size(width, height)
    val corner = CornerRadius(height / 2f)
    // A soft shadow, drawn as rings around the thumb and not under it, so nothing dark shows through the glass.
    val line = 1.dp.toPx()
    for (ring in 1..3) {
        val out = line * (ring - 0.5f)
        drawRoundRect(
            Color.Black.copy(alpha = 0.14f / ring),
            Offset(topLeft.x - out, topLeft.y - out + line),
            Size(width + 2f * out, height + 2f * out),
            CornerRadius(height / 2f + out),
            style = Stroke(line),
        )
    }
    drawRoundRect(solid.copy(alpha = solid.alpha * (1f - 0.79f * clear)), topLeft, box, corner)
    if (clear > 0.01f) {
        // Glass: light caught along the top, and a bright rim just inside the edge.
        drawRoundRect(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.44f * clear), Color.White.copy(alpha = 0f)),
                startY = topLeft.y, endY = topLeft.y + height * 0.6f,
            ),
            topLeft, box, corner,
        )
        val rim = 1.2.dp.toPx()
        drawRoundRect(
            Color.White.copy(alpha = 0.82f * clear),
            Offset(topLeft.x + rim / 2f, topLeft.y + rim / 2f),
            Size(width - rim, height - rim),
            CornerRadius((height - rim) / 2f),
            style = Stroke(rim),
        )
    }
}

/**
 * The ring that shows where a keyboard or a D-pad is: round a pill [box] in size centred on [centre], a little way out
 * from it. A touch shows none.
 */
private fun DrawScope.drawFocusRing(centre: Offset, box: Size, color: Color) {
    val line = LIQUID_FOCUS_RING.toPx()
    // To the middle of the line: the gap, then half the line.
    val out = line * 1.5f
    drawRoundRect(
        color,
        Offset(centre.x - box.width / 2f - out, centre.y - box.height / 2f - out),
        Size(box.width + 2f * out, box.height + 2f * out),
        CornerRadius(box.height / 2f + out),
        style = Stroke(line),
    )
}

/**
 * Cinema Glass's switch, in [palette]'s colours: green when on, grey when off, a white thumb. A tap turns it over; the
 * thumb can also be dragged across and is left on the side it was nearest. While a finger holds it the thumb grows and
 * turns to clear glass. Where the thumb is, how far it has grown and the track's colour are all read while drawing.
 * Reached with a keyboard or a D-pad, it has a ring round it in [ring], a colour that shows on the panel it sits on.
 */
@Composable
internal fun LiquidSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier,
    enabled: Boolean,
    palette: SwitchPalette,
    ring: Color,
) {
    val haptics = rememberHaptics()
    val theme = LocalLibraryTheme.current
    val glass = LocalGlassSettings.current.glassOn && !theme.reduceTransparency
    val change by rememberUpdatedState(onCheckedChange)
    val isOn by rememberUpdatedState(checked)
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val travel = with(LocalDensity.current) { (LIQUID_SWITCH_WIDTH - LIQUID_THUMB_WIDTH - LIQUID_THUMB_INSET * 2).toPx() }
    // Where the thumb is: 0 off, 1 on. A drag carries it in between (dragAt), read straight from the finger.
    val position = remember { Animatable(if (checked) 1f else 0f) }
    val motion = theme.studio == null || LocalStudioMotion.current
    val held = remember(motion) { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragAt by remember { mutableFloatStateOf(0f) }
    // Counts drags let go, so the thumb springs to its side even when the drag did not change the switch.
    var settled by remember { mutableIntStateOf(0) }
    LaunchedEffect(checked, settled, motion) {
        val target = if (checked) 1f else 0f
        if (motion) position.animateTo(target, LIQUID_SPRING) else position.snapTo(target)
    }
    val drag = rememberDraggableState { delta -> dragAt = (dragAt + delta / travel).coerceIn(0f, 1f) }
    val interaction = remember { MutableInteractionSource() }
    // The ring is for a keyboard or a D-pad: the focus can be left here after a finger is used again. Read while drawing.
    val focused by interaction.collectIsFocusedAsState()
    val inputs = LocalInputModeManager.current
    // Shown only, as Material's is, where nothing is to be done on a change.
    val touch = if (onCheckedChange == null) Modifier else Modifier
        .liquidHold(enabled && motion, held)
        .toggleable(value = checked, interactionSource = interaction, indication = null, enabled = enabled, role = Role.Switch) { on ->
            haptics.toggle(on)
            change?.invoke(on)
        }
        .draggable(
            state = drag,
            orientation = Orientation.Horizontal,
            enabled = enabled,
            // On is on the left in right-to-left languages.
            reverseDirection = rightToLeft,
            onDragStarted = {
                dragAt = position.value.coerceIn(0f, 1f)
                dragging = true
            },
            onDragStopped = {
                val on = dragAt > 0.5f
                position.snapTo(dragAt)
                dragging = false
                if (on != isOn) {
                    haptics.toggle(on)
                    change?.invoke(on)
                }
                settled++
            },
        )
    Spacer(
        modifier.alpha(if (enabled) 1f else DISABLED_ALPHA).then(touch)
            // 48dp tall to take a touch, as Material's is; the track is drawn in the middle of it.
            .size(LIQUID_SWITCH_WIDTH, if (onCheckedChange != null) 48.dp else LIQUID_SWITCH_HEIGHT)
            .drawBehind {
                val trackWidth = LIQUID_SWITCH_WIDTH.toPx()
                val trackHeight = LIQUID_SWITCH_HEIGHT.toPx()
                val left = (size.width - trackWidth) / 2f
                val at = if (dragging) dragAt else position.value
                val track = when {
                    at <= 0f -> palette.offTrack
                    at >= 1f -> palette.onTrack
                    else -> lerp(palette.offTrack, palette.onTrack, at)
                }
                drawRoundRect(track, Offset(left, (size.height - trackHeight) / 2f), Size(trackWidth, trackHeight), CornerRadius(trackHeight / 2f))
                val thumb = Size(LIQUID_THUMB_WIDTH.toPx(), LIQUID_THUMB_HEIGHT.toPx())
                val inset = LIQUID_THUMB_INSET.toPx()
                val along = inset + thumb.width / 2f + (trackWidth - 2f * inset - thumb.width) * at
                val x = if (layoutDirection == LayoutDirection.Rtl) left + trackWidth - along else left + along
                drawLiquidThumb(Offset(x, size.height / 2f), thumb, held.value, growX = 1.25f, growY = 1.25f, solid = palette.thumb, glass = glass)
                // Round the whole switch, where it lies on the panel: round the thumb alone it would lie on the track.
                if (enabled && focused && inputs.inputMode != InputMode.Touch) {
                    drawFocusRing(Offset(left + trackWidth / 2f, size.height / 2f), Size(trackWidth, trackHeight), ring)
                }
            },
    )
}

/**
 * Cinema Glass's slider: Material's own for touch, steps and screen readers, with the rail and the knob drawn here.
 * The knob grows and turns to clear glass while a finger is on the slider. One with steps has a dot on the rail at
 * each stop. Reached with a keyboard or a D-pad, the knob has a ring round it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    onValueChangeFinished: (() -> Unit)?,
) {
    val theme = LocalLibraryTheme.current
    val glass = LocalGlassSettings.current.glassOn && !theme.reduceTransparency
    val motion = theme.studio == null || LocalStudioMotion.current
    val held = remember(motion) { Animatable(0f) }
    // Up to the knob in the theme's blue; the rest a faint shade of the page's words.
    val filled = theme.accent
    val rail = theme.ink.copy(alpha = 0.24f)
    // A stop's dot: the page's own shade on the blue, the words' shade on the rest. Each shows by day and by night.
    val tickOnFilled = theme.background
    val tickOnRail = theme.ink.copy(alpha = 0.7f)
    // Given to Material's slider, so it tells of the focus here. The ring is for a keyboard or a D-pad: a slider can
    // hold the focus while a finger is in use too. Read while drawing.
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val inputs = LocalInputModeManager.current
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.alpha(if (enabled) 1f else DISABLED_ALPHA).liquidHold(enabled && motion, held),
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interaction,
        steps = steps,
        thumb = {
            // The slider is as tall as this: tall enough to take a touch, with the knob drawn in the middle of it.
            Box(Modifier.size(LIQUID_KNOB_WIDTH, LIQUID_SLIDER_TOUCH), contentAlignment = Alignment.Center) {
                Spacer(
                    Modifier.size(LIQUID_KNOB_WIDTH, LIQUID_KNOB_HEIGHT).drawBehind {
                        drawLiquidThumb(center, size, held.value, growX = 1.35f, growY = 1.4f, solid = Color.White, glass = glass)
                        if (enabled && focused && inputs.inputMode != InputMode.Touch) drawFocusRing(center, size, theme.ink)
                    },
                )
            }
        },
        track = { state ->
            Spacer(
                Modifier.fillMaxWidth().height(LIQUID_RAIL_HEIGHT).drawWithCache {
                    // Worked out again only when the rail's length or the steps change.
                    val ticks = sliderTicks(size.width, steps)
                    onDrawBehind {
                        val span = state.valueRange.endInclusive - state.valueRange.start
                        val fraction = if (span > 0f) ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f) else 0f
                        // Material lays the track out between the knob's two end places; the rail runs on under the knob.
                        val over = LIQUID_KNOB_WIDTH.toPx() / 2f
                        val corner = CornerRadius(size.height / 2f)
                        val rightToLeft = layoutDirection == LayoutDirection.Rtl
                        drawRoundRect(rail, Offset(-over, 0f), Size(size.width + 2f * over, size.height), corner)
                        val reach = over + size.width * fraction
                        val start = if (rightToLeft) size.width + over - reach else -over
                        drawRoundRect(filled, Offset(start, 0f), Size(reach, size.height), corner)
                        // The stops, counted from the end the slider starts at: the right in right-to-left languages.
                        // Half a pixel's leave, so the stop the knob is on counts as filled.
                        for (tick in ticks) {
                            drawCircle(
                                if (tick <= size.width * fraction + 0.5f) tickOnFilled else tickOnRail,
                                LIQUID_TICK.toPx() / 2f,
                                Offset(if (rightToLeft) size.width - tick else tick, size.height / 2f),
                            )
                        }
                    }
                },
            )
        },
        valueRange = valueRange,
    )
}
