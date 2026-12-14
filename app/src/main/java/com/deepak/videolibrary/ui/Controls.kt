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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/*
 * The app's choices, chips, switches and tick boxes, in one place (owner, 2026-12-15: "both looks same when one of them
 * selected ... do to all the toggles and options for all themes"). Their colours do not come from a theme's accent, so
 * what is chosen shows the same way in every look: a choice's chosen part is a solid pill in the opposite shade of the
 * page, and a switch is green when on and grey when off. ControlPaletteTest checks every look; OneSharedControlTest
 * keeps other files from drawing Material's own.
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
    val palette = switchPalette(LocalLibraryTheme.current, onDark)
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
