package com.skywing.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.theme.SkyRadius

/**
 * "Reads from" on a Virtual folder's page (M3 review): one chip per folder it reads, named by the folder's own name, with
 * the whole path in a tooltip and for screen readers, and a ✕ that stops reading it ([onRemove]; nothing on the disk
 * changes). Change… opens the folder picker ([onChange]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReadsFromRow(folders: List<String>, onRemove: (String) -> Unit, onChange: () -> Unit, modifier: Modifier = Modifier) {
    val theme = LocalSkyTheme.current
    val c = theme.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Row(
        modifier.fillMaxWidth().then(rememberScrollState().let { s -> Modifier.fingerScroll(s, Orientation.Horizontal).horizontalScroll(s) }),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Reads from", color = theme.muted, style = MaterialTheme.typography.bodySmall)
        folders.forEach { path ->
            val leaf = folderLeaf(path)
            Row(
                Modifier.clip(shape).background(c.layer2).border(1.dp, c.stroke, shape).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TooltipArea(tooltip = { SkyTooltip(path) }, delayMillis = 600) {
                    Text(
                        leaf, color = theme.ink, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                        modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(path) },
                    )
                }
                SkyIconButton(SkyIcon.Close, "Stop reading $leaf", { onRemove(path) }, box = 32.dp, glyph = 16.dp)
            }
        }
        SkyButton("Change…", onChange, subtle = true)
    }
}
