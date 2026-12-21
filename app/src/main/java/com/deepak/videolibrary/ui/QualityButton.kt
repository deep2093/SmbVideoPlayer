package com.deepak.videolibrary.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.server.QualityChip
import com.deepak.videolibrary.server.QualityPick

/**
 * Quality in the player (owner, 2026-12-21, D-151): what is picked, "Auto" without the size it uses; a tap opens
 * [QualityList]. [arrow]: there is room to show that it opens.
 */
@Composable
internal fun QualityButton(label: String, arrow: Boolean, onClick: () -> Unit) {
    ControlButton("Quality: $label", text = label, after = if (arrow) Icons.Filled.KeyboardArrowUp else null, onClick = onClick)
}

/** The list over the Quality button: a line for each choice, the chosen one ticked, and why there are no sizes ([note]). */
@Composable
internal fun QualityList(chips: List<QualityChip>, note: String?, onPick: (QualityPick) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(
            Modifier.align(Alignment.BottomEnd)
                // Clear of the button under it, and never higher than the screen.
                .padding(end = 16.dp, bottom = 62.dp)
                .heightIn(max = (maxHeight - 70.dp).coerceAtLeast(96.dp))
                .playerGlassPanel(RoundedCornerShape(12.dp), solid = Color(0xEE202020))
                .verticalScroll(rememberScrollState())
                .padding(6.dp)
                .widthIn(min = 168.dp, max = 240.dp).width(IntrinsicSize.Max),
        ) {
            chips.forEach { chip -> QualityLine(chip) { onPick(chip.pick) } }
            if (note != null) {
                Text(note, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun QualityLine(chip: QualityChip, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
            .selectable(selected = chip.selected, role = Role.RadioButton, onClick = hapticClick(onClick)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(chip.label, color = Color.White, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (chip.selected) Icon(Icons.Filled.Check, contentDescription = null, tint = LocalLibraryTheme.current.playbackAccent, modifier = Modifier.size(20.dp))
    }
}
