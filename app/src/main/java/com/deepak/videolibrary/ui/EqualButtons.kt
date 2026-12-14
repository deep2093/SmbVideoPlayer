package com.deepak.videolibrary.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * A card's actions as buttons of one width, [perRow] to a row, so they line up (owner, 2026-12-14: the SkyWing Server
 * page's buttons were "all over the place"). A short last row keeps the same width.
 */
@Composable
internal fun EqualButtons(
    actions: List<Pair<String, () -> Unit>>,
    enabled: Boolean,
    modifier: Modifier = Modifier.fillMaxWidth(),
    perRow: Int = 2,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, onClick) ->
                    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.weight(1f)) {
                        Text(label, textAlign = TextAlign.Center, maxLines = 2)
                    }
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
