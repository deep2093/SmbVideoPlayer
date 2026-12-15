package com.deepak.videolibrary.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * The app's choices, chips, switches, sliders and tick boxes, in one place (owner, 2026-12-15: "both looks same when one
 * of them selected ... do to all the toggles and options for all themes"). Their colours do not come from a theme's
 * accent, so what is chosen shows the same way in every look: a choice's chosen part is a solid pill in the opposite
 * shade of the page, and a switch is green when on and grey when off. ControlPaletteTest checks every look;
 * OneSharedControlTest keeps other files from drawing Material's own.
 *
 * Cinema Glass alone (a liquid theme) draws its own switch and slider: the thumb grows and turns to clear glass while a
 * finger holds it, then becomes solid again. A ring shows round the one a keyboard or a D-pad has reached. The other
 * themes keep Material's.
 */

/** The colours of a choice: the bar the parts sit in, the chosen part's pill and its words, and the other parts' words. */
internal data class ChoicePalette(val track: Color, val pill: Color, val onPill: Color, val label: Color)

/** The colours of a switch: its track when on and when off, and the knob. */
internal data class SwitchPalette(val onTrack: Color, val offTrack: Color, val thumb: Color)

/** [onDark]: the control sits on a panel that is dark in every look (the player's), whatever the theme. */
internal fun choicePalette(theme: LibraryTheme, onDark: Boolean = false): ChoicePalette =
    if (onDark || !theme.light) {
        ChoicePalette(track = Color(0x1AFFFFFF), pill = Color(0xFFF4F5F8), onPill = Color(0xFF111216), label = if (onDark) Color.White else theme.ink)
    } else {
        ChoicePalette(track = Color(0x12000000), pill = Color(0xFF17181C), onPill = Color.White, label = theme.ink)
    }

/** [onDark]: as for [choicePalette]. The green is deep enough for the white knob to show on it. */
internal fun switchPalette(theme: LibraryTheme, onDark: Boolean = false): SwitchPalette = SwitchPalette(
    onTrack = Color(0xFF2EA44F),
    // Solid greys: a see-through track would take on a vivid page's colour (Prism).
    offTrack = if (onDark || !theme.light) Color(0xFF55565E) else Color(0xFF7C7C85),
    thumb = Color.White,
)

/** Dimmed, not recoloured, when it can't be used: what is chosen still shows. */
private const val DISABLED_ALPHA = 0.45f

/**
 * A choice of a few options in one row of equal parts. The pill slides to the chosen part. [selected] outside the
 * options (a value not loaded yet) shows no pill. A tap on the part already chosen calls [onSelect] too, so a caller
 * can close itself on it; one that must not repeat its work checks for that.
 */
@Composable
internal fun SkyChoice(
    options: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDark: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val palette = choicePalette(LocalLibraryTheme.current, onDark)
    val haptics = rememberHaptics()
    val known = selected in options.indices
    // The pill slides from part to part, but appears in place when a value first arrives, and fades where it was.
    var last by remember { mutableIntStateOf(if (known) selected else -1) }
    SideEffect { if (known) last = selected }
    val position by animateFloatAsState(
        (if (known) selected else maxOf(last, 0)).toFloat(),
        if (last >= 0) spring(dampingRatio = 0.8f, stiffness = 520f) else snap(),
        label = "choice pill",
    )
    val pillAlpha by animateFloatAsState(if (known) 1f else 0f, label = "choice pill shown")
    Row(
        modifier.fillMaxWidth().alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(RoundedCornerShape(24.dp)).background(palette.track)
            // Drawn, not composed: the slide costs no recomposition. The pill sits 3dp inside its part.
            .drawBehind {
                if (options.isEmpty() || pillAlpha == 0f) return@drawBehind
                val inset = 3.dp.toPx()
                val part = size.width / options.size
                val width = part - 2 * inset
                val start = part * position + inset
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - start - width else start
                val height = size.height - 2 * inset
                drawRoundRect(palette.pill, Offset(left, inset), Size(width, height), CornerRadius(minOf(21.dp.toPx(), height / 2)), alpha = pillAlpha)
            }
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selected
            val color by animateColorAsState(if (active) palette.onPill else palette.label, label = "choice words")
            Box(
                // The whole 48dp part takes the tap, not just the pill inside it.
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
                    .selectable(selected = active, enabled = enabled, role = Role.RadioButton) {
                        if (!active) haptics.tick()
                        onSelect(index)
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, color = color, style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2,
                )
            }
        }
    }
}

/** One of a few short options side by side (speeds, column counts, tabs in a dialog); the chosen one is the solid pill. */
@Composable
internal fun SkyChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onDark: Boolean = false, onClick: () -> Unit) {
    val palette = choicePalette(LocalLibraryTheme.current, onDark)
    val haptics = rememberHaptics()
    FilterChip(
        selected = selected,
        onClick = { if (!selected) haptics.tick(); onClick() },
        label = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium) },
        modifier = modifier,
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = palette.track, labelColor = palette.label,
            selectedContainerColor = palette.pill, selectedLabelColor = palette.onPill,
        ),
        border = null,
    )
}

/** The app's switch: green when on, grey when off, the same white knob both ways, with the on and off touch feedback. */
@Composable
internal fun SkySwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDark: Boolean = false,
) {
    val theme = LocalLibraryTheme.current
    val palette = switchPalette(theme, onDark)
    if (theme.liquid) {
        // Cinema Glass: the same colours, drawn here so the thumb can grow and turn to glass while it is held.
        LiquidSwitch(checked, onCheckedChange, modifier, enabled, palette, ring = if (onDark) Color.White else theme.ink)
        return
    }
    val haptics = rememberHaptics()
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange?.let { change -> { on -> haptics.toggle(on); change(on) } },
        modifier = modifier.alpha(if (enabled) 1f else DISABLED_ALPHA),
        // An (empty) knob picture keeps the knob one size on and off.
        thumbContent = {},
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = palette.thumb, checkedTrackColor = palette.onTrack, checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = palette.thumb, uncheckedTrackColor = palette.offTrack, uncheckedBorderColor = Color.Transparent,
            disabledCheckedThumbColor = palette.thumb, disabledCheckedTrackColor = palette.onTrack, disabledCheckedBorderColor = Color.Transparent,
            disabledUncheckedThumbColor = palette.thumb, disabledUncheckedTrackColor = palette.offTrack, disabledUncheckedBorderColor = Color.Transparent,
        ),
    )
}

/** The app's tick box: filled like a choice's pill when ticked, an outline when not. */
@Composable
internal fun SkyCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDark: Boolean = false,
) {
    val palette = choicePalette(LocalLibraryTheme.current, onDark)
    val haptics = rememberHaptics()
    Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange?.let { change -> { on -> haptics.toggle(on); change(on) } },
        modifier = modifier.alpha(if (enabled) 1f else DISABLED_ALPHA),
        enabled = enabled,
        colors = CheckboxDefaults.colors(
            checkedColor = palette.pill, checkmarkColor = palette.onPill, uncheckedColor = palette.label.copy(alpha = 0.7f),
            disabledCheckedColor = palette.pill, disabledUncheckedColor = palette.label.copy(alpha = 0.7f),
        ),
    )
}

/** The notch a slider's [value] is on: one for each step where it has [steps], else one for each tenth of the way. */
internal fun sliderNotch(value: Float, range: ClosedFloatingPointRange<Float>, steps: Int): Int {
    val span = range.endInclusive - range.start
    if (!(span > 0f) || value.isNaN()) return 0
    val parts = if (steps > 0) steps + 1 else 10
    return (((value - range.start) / span).coerceIn(0f, 1f) * parts).roundToInt()
}

/**
 * Where the stops of a slider with [steps] are along a rail [width] long, measured from the end it starts at: both
 * ends and each step between, as Material marks them. None where it has no steps.
 */
internal fun sliderTicks(width: Float, steps: Int): FloatArray =
    if (steps <= 0) FloatArray(0) else FloatArray(steps + 2) { width * it / (steps + 1) }

/**
 * The app's slider. [label] says what it sets, for a screen reader. A light tick is felt at each step, or at each
 * tenth of the way where it has no steps. Cinema Glass draws its own, with the glass knob; the other themes show
 * Material's as it is.
 */
@Composable
internal fun SkySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    // The notch the finger was last on. Not read while composing, so a tick composes nothing again.
    val notch = remember { mutableIntStateOf(sliderNotch(value, valueRange, steps)) }
    val change: (Float) -> Unit = { next ->
        val now = sliderNotch(next, valueRange, steps)
        if (now != notch.intValue) {
            notch.intValue = now
            haptics.tick()
        }
        onValueChange(next)
    }
    val named = modifier.semantics { contentDescription = label }
    if (LocalLibraryTheme.current.liquid) {
        LiquidSlider(value, change, named, valueRange, steps, enabled, onValueChangeFinished)
    } else {
        Slider(
            value = value, onValueChange = change, modifier = named, enabled = enabled,
            valueRange = valueRange, steps = steps, onValueChangeFinished = onValueChangeFinished,
        )
    }
}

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
private fun LiquidSwitch(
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
    val held = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragAt by remember { mutableFloatStateOf(0f) }
    // Counts drags let go, so the thumb springs to its side even when the drag did not change the switch.
    var settled by remember { mutableIntStateOf(0) }
    LaunchedEffect(checked, settled) { position.animateTo(if (checked) 1f else 0f, LIQUID_SPRING) }
    val drag = rememberDraggableState { delta -> dragAt = (dragAt + delta / travel).coerceIn(0f, 1f) }
    val interaction = remember { MutableInteractionSource() }
    // The ring is for a keyboard or a D-pad: the focus can be left here after a finger is used again. Read while drawing.
    val focused by interaction.collectIsFocusedAsState()
    val inputs = LocalInputModeManager.current
    // Shown only, as Material's is, where nothing is to be done on a change.
    val touch = if (onCheckedChange == null) Modifier else Modifier
        .liquidHold(enabled, held)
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
private fun LiquidSlider(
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
    val held = remember { Animatable(0f) }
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
        modifier = modifier.alpha(if (enabled) 1f else DISABLED_ALPHA).liquidHold(enabled, held),
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interaction,
        steps = steps,
        thumb = {
            Spacer(
                Modifier.size(LIQUID_KNOB_WIDTH, LIQUID_KNOB_HEIGHT).drawBehind {
                    drawLiquidThumb(center, size, held.value, growX = 1.35f, growY = 1.4f, solid = Color.White, glass = glass)
                    if (enabled && focused && inputs.inputMode != InputMode.Touch) drawFocusRing(center, size, theme.ink)
                },
            )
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
