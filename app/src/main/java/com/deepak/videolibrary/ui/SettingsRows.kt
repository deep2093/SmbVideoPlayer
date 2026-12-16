package com.deepak.videolibrary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/*
 * The rows Settings is made of (owner, 2026-12-15: "too manu buttons inside setting make it modern ... need a linear
 * design with ease of understanding"). A page is a few groups; a group is a list of rows with a hairline between them.
 * Each row does one thing: opens something (RowGo), turns something on or off (SwitchRow), picks one of a few
 * (RowPick), sets how much (RowSlide), does something (RowDo), does something after asking (RowAsk), or shows a state
 * (RowInfo, RowState).
 * Longer jobs open in a sheet (SettingsSheet), so a page stays a plain list.
 */

private val ROW_MIN_HEIGHT = 52.dp
internal const val ROW_DISABLED_ALPHA = 0.45f

/**
 * A group of rows in one panel, with an optional small heading over it and a line of help under it. [divided] false
 * leaves out the hairlines, for a group of text fields.
 */
@Composable
internal fun SettingsGroup(
    title: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    divided: Boolean = true,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            if (LocalLibraryTheme.current.studio == null) {
                Text(
                    title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 6.dp).semantics { heading() },
                )
            } else {
                StudioSettingsGroupLabel(title, Modifier.padding(start = 5.dp, top = 10.dp, bottom = 8.dp))
            }
        }
        SettingsPanel { if (divided) SettingsRows(content = content) else content() }
        if (footer != null) {
            Text(
                footer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

/** Rows one under another with a hairline between each two. For a group, and for the rows of a sheet. */
@Composable
internal fun SettingsRows(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val line = MaterialTheme.colorScheme.outlineVariant
    // Set while placing, read while drawing: a change redraws the lines and recomposes nothing.
    var edges by remember { mutableStateOf(IntArray(0), neverEqualPolicy()) }
    Layout(
        content,
        modifier.fillMaxWidth().drawWithContent {
            drawContent()
            edges.forEach { y -> drawLine(line, Offset(0f, y.toFloat()), Offset(size.width, y.toFloat()), 1.dp.toPx()) }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val tops = IntArray(maxOf(placeables.size - 1, 0))
        layout(constraints.maxWidth, placeables.sumOf { it.height }) {
            var y = 0
            placeables.forEachIndexed { index, placeable ->
                if (index > 0) tops[index - 1] = y
                placeable.place(0, y)
                y += placeable.height
            }
            if (!tops.contentEquals(edges)) edges = tops
        }
    }
}

@Composable
private fun SettingsRow(
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val haptics = rememberHaptics()
    val highlight = when {
        !selected -> Modifier
        LocalLibraryTheme.current.studio != null -> Modifier
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), MaterialTheme.shapes.small)
            .semantics { this.selected = true }
        else -> Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f))
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = ROW_MIN_HEIGHT)
            .then(highlight)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button) { haptics.tap(); onClick() } else Modifier)
            .alpha(if (enabled) 1f else ROW_DISABLED_ALPHA).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun RowScope.RowWords(title: String, note: String?, color: Color = Color.Unspecified, weight: FontWeight? = null) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = color, fontWeight = weight)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Opens a page or a sheet. [value] is what is set now, shown small at the right so the row need not be opened to check.
 * [selected] marks the row whose page is open beside the list on a wide screen.
 */
@Composable
internal fun RowGo(
    title: String,
    value: String? = null,
    note: String? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    SettingsRow(onClick, enabled, selected) {
        leading?.invoke()
        // Let the current value use the full text column on a phone or in the narrow master pane.
        val stacked = LocalLibraryTheme.current.studio != null && note == null && !value.isNullOrEmpty()
        if (stacked) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    value.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        } else RowWords(title, note)
        if (!stacked && !value.isNullOrEmpty()) {
            Text(
                value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp),
            )
        }
        Icon(
            Icons.Filled.ChevronRight, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(20.dp),
        )
    }
}

/** One of a few options: the name, then the choice under it across the row. */
@Composable
internal fun RowPick(title: String, options: List<String>, selected: Int, note: String? = null, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.alpha(if (enabled) 1f else ROW_DISABLED_ALPHA), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SkyChoice(options, selected, enabled = enabled, onSelect = onSelect)
    }
}

/** How much of something, along a scale: the name, then the slider under it across the row. */
@Composable
internal fun RowSlide(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    note: String? = null,
    enabled: Boolean = true,
    onChangeFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp)) {
        Column(Modifier.alpha(if (enabled) 1f else ROW_DISABLED_ALPHA), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // The slider is 48dp tall to take a touch, so it needs no gap above it or much under it.
        SkySlider(value, onChange, label = title, valueRange = range, enabled = enabled, onValueChangeFinished = onChangeFinished)
    }
}

/** Does something when tapped. Its words are in the accent colour, or red for something that removes or stops ([danger]). */
@Composable
internal fun RowDo(title: String, note: String? = null, enabled: Boolean = true, danger: Boolean = false, busy: Boolean = false, onClick: () -> Unit) {
    SettingsRow(onClick, enabled && !busy) {
        RowWords(title, note, if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary, FontWeight.Medium)
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    }
}

/** Does something after asking: tapping it asks [question], and [onConfirm] runs on [confirm]. Red unless [danger] is false. */
@Composable
internal fun RowAsk(
    title: String,
    question: String,
    note: String? = null,
    confirm: String = title,
    danger: Boolean = true,
    enabled: Boolean = true,
    onConfirm: () -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    RowDo(title, note, enabled, danger) { asking = true }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { SettingsDialogTitle("$title?") },
            text = { Text(question) },
            confirmButton = {
                TextButton(
                    onClick = settingsClick { asking = false; onConfirm() },
                    colors = if (danger) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors(),
                ) { Text(confirm) }
            },
            dismissButton = { TextButton(onClick = settingsClick { asking = false }) { Text("Cancel") } },
        )
    }
}

/** A fact: its name and what it is now. Nothing to tap. */
@Composable
internal fun RowInfo(title: String, value: String, note: String? = null) {
    SettingsRow {
        RowWords(title, note)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * How something is doing, at the top of its page: a dot (green [ok] true, red false, grey unknown), a line or two of
 * words, and at most one button for the thing most often done there.
 */
@Composable
internal fun RowState(
    title: String,
    detail: String? = null,
    ok: Boolean? = null,
    action: String? = null,
    actionEnabled: Boolean = true,
    busy: Boolean = false,
    onAction: () -> Unit = {},
) {
    val haptics = rememberHaptics()
    SettingsRow {
        val dot = when (ok) {
            true -> Color(0xFF2EA44F)
            false -> MaterialTheme.colorScheme.error
            null -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        }
        if (ok != null && LocalLibraryTheme.current.studio != null) {
            // The icon shape conveys success or failure even when colours are indistinguishable.
            Icon(
                if (ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                contentDescription = null, modifier = Modifier.size(19.dp),
                tint = if (ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
            )
        } else Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        RowWords(title, detail, weight = FontWeight.Medium)
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        if (action != null) {
            Button(
                onClick = { haptics.tap(); onAction() }, enabled = actionEnabled && !busy, shape = settingsActionShape(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 40.dp),
            ) { Text(action, maxLines = 1) }
        }
    }
}

/** A sheet from the bottom for one job: a heading, then whatever the job needs (a field, a few rows). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSheet(title: String, onDismiss: () -> Unit, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        // Scrolls, and stays above the keyboard, so a sheet with fields never hides its own button.
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (LocalLibraryTheme.current.studio != null) SettingsDialogTitle(title)
            else Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}
