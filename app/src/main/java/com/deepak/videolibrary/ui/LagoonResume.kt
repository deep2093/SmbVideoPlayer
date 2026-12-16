package com.deepak.videolibrary.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.data.VideoEntity

/**
 * A separate accessory for the compact Lagoon dock. It follows the library's own continue list,
 * including hidden entries and connection changes. Closing it only dismisses this appearance.
 */
@Composable
internal fun lagoonResume(vm: LibraryViewModel, onResume: (VideoEntity) -> Unit): (@Composable () -> Unit)? {
    val query by vm.query.collectAsStateWithLifecycle()
    if (query.isNotEmpty()) return null
    val continuing by vm.continuing.collectAsStateWithLifecycle()
    val video = continuing.firstOrNull() ?: return null
    val namespace by vm.namespace.collectAsStateWithLifecycle()
    val state = remember(namespace, video.relativePath) { vm.progressFlow(video.relativePath) }
    val progress by state.collectAsStateWithLifecycle(initialValue = null)
    val row = progress ?: return null
    var dismissed by remember(namespace, video.relativePath) { mutableStateOf(false) }
    if (dismissed || row.path != video.relativePath || row.connectionKey != namespace ||
        !canContinue(row.positionMs, row.durationMs, row.hidden)
    ) return null
    return {
        val theme = LocalLibraryTheme.current
        val feedback = rememberHaptics()
        val revision by vm.artworkRevision.collectAsStateWithLifecycle()
        val cover = remember(namespace, video, revision) { vm.videoArtwork(video) }
        val time = if (row.durationMs > row.positionMs) {
            DateUtils.formatElapsedTime((row.durationMs - row.positionMs) / 1000) + " left"
        } else "Continue watching"
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).studioEnter(video.relativePath)
                .clip(CircleShape).background(theme.menu).glassRim(CircleShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Resume") {
                    feedback.tap()
                    onResume(video)
                }.heightIn(min = 60.dp).padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FileImage(cover, Modifier.size(40.dp).clip(CircleShape))
                Column(Modifier.weight(1f)) {
                    Text(video.name, color = theme.ink, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(time, color = theme.inkSecondary, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Filled.PlayArrow, null, tint = theme.ink)
            }
            IconButton(onClick = { feedback.tap(); dismissed = true }) {
                Icon(Icons.Filled.Close, "Dismiss resume control", tint = theme.ink, modifier = Modifier.size(18.dp))
            }
        }
    }
}
