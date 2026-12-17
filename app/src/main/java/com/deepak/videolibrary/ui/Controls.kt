package com.deepak.videolibrary.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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
    if (theme.studio != null && !onDark) {
        ChoicePalette(
            track = theme.ink.copy(alpha = 0.075f), pill = theme.accent,
            onPill = studioInk(theme.accent), label = theme.ink,
        )
    } else if (onDark || !theme.light) {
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
internal const val DISABLED_ALPHA = 0.45f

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
    val style = LocalLibraryTheme.current.studio
    val animated = style == null || LocalStudioMotion.current
    val corner = if (style == StudioStyle.REDLINE) 2.dp else 24.dp
    val known = selected in options.indices
    // The pill slides from part to part, but appears in place when a value first arrives, and fades where it was.
    var last by remember { mutableIntStateOf(if (known) selected else -1) }
    SideEffect { if (known) last = selected }
    val position by animateFloatAsState(
        (if (known) selected else maxOf(last, 0)).toFloat(),
        if (animated && last >= 0) spring(dampingRatio = if (style == StudioStyle.FIESTA) 0.65f else 0.8f, stiffness = 520f) else snap(),
        label = "choice pill",
    )
    val pillAlpha by animateFloatAsState(if (known) 1f else 0f, if (animated) spring() else snap(), label = "choice pill shown")
    Row(
        modifier.fillMaxWidth().alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(RoundedCornerShape(corner)).background(palette.track)
            // Drawn, not composed: the slide costs no recomposition. The pill sits 3dp inside its part.
            .drawBehind {
                if (options.isEmpty() || pillAlpha == 0f) return@drawBehind
                val inset = 3.dp.toPx()
                val part = size.width / options.size
                val width = part - 2 * inset
                val start = part * position + inset
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - start - width else start
                val height = size.height - 2 * inset
                drawRoundRect(palette.pill, Offset(left, inset), Size(width, height), CornerRadius(minOf(if (style == StudioStyle.REDLINE) 1.dp.toPx() else 21.dp.toPx(), height / 2)), alpha = pillAlpha)
            }
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selected
            val color by animateColorAsState(if (active) palette.onPill else palette.label, if (animated) spring() else snap(), label = "choice words")
            Box(
                // The whole 48dp part takes the tap, not just the pill inside it.
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(corner))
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
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    FilterChip(
        interactionSource = interaction,
        selected = selected,
        onClick = { if (!selected) haptics.tick(); onClick() },
        label = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium) },
        modifier = modifier.studioPress(interaction),
        shape = if (LocalLibraryTheme.current.studio == StudioStyle.REDLINE) MaterialTheme.shapes.small else CircleShape,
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
 * Where an arrow key takes a slider from [value]: to the next stop ([forward]) or the one before where it has [steps],
 * else a twentieth of the way along. Never past either end.
 */
internal fun sliderKeyStep(value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, forward: Boolean): Float {
    val span = range.endInclusive - range.start
    if (!(span > 0f) || value.isNaN()) return range.start
    val along = ((value - range.start) / span).coerceIn(0f, 1f)
    val parts = if (steps > 0) steps + 1 else 20
    // With steps: from the stop the knob is on. Without: from where it is, which need not be a twentieth.
    val at = if (steps > 0) (along * parts).roundToInt().toFloat() else along * parts
    val to = (at + if (forward) 1f else -1f).coerceIn(0f, parts.toFloat())
    return when (to) {
        0f -> range.start
        parts.toFloat() -> range.endInclusive
        else -> range.start + span * to / parts
    }
}

/**
 * The app's slider. [label] says what it sets, for a screen reader. A light tick is felt at each step, or at each
 * tenth of the way where it has no steps. Cinema Glass draws its own, with the glass knob; the other themes show
 * Material's as it is. Left and Right move it a step with a keyboard or a D-pad, and Home and End take it to its ends.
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
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Material's slider here does nothing on a key. Not Up and Down: a D-pad needs those to leave the slider.
    val keys = Modifier.onKeyEvent { event ->
        if (!enabled || event.type != KeyEventType.KeyDown) return@onKeyEvent false
        val to = when (event.key) {
            // Left is onwards in right-to-left languages.
            Key.DirectionLeft -> sliderKeyStep(value, valueRange, steps, forward = rightToLeft)
            Key.DirectionRight -> sliderKeyStep(value, valueRange, steps, forward = !rightToLeft)
            Key.MoveHome -> valueRange.start
            Key.MoveEnd -> valueRange.endInclusive
            else -> return@onKeyEvent false
        }
        change(to)
        onValueChangeFinished?.invoke()
        true
    }
    val named = modifier.semantics { contentDescription = label }.then(keys)
    if (LocalLibraryTheme.current.liquid) {
        LiquidSlider(value, change, named, valueRange, steps, enabled, onValueChangeFinished)
    } else {
        Slider(
            value = value, onValueChange = change, modifier = named, enabled = enabled,
            valueRange = valueRange, steps = steps, onValueChangeFinished = onValueChangeFinished,
        )
    }
}
