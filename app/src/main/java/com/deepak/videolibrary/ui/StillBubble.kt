package com.deepak.videolibrary.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

/** The still above the seek bar's thumb while dragging (Phase 3B, D-108): 16:9, kept inside the bar's width. */
@Composable
fun StillBubble(still: Bitmap?, fraction: Float) {
    still ?: return
    val image = remember(still) { still.asImageBitmap() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = 160.dp
        val left = (maxWidth * fraction.coerceIn(0f, 1f) - width / 2).coerceIn(0.dp, (maxWidth - width).coerceAtLeast(0.dp))
        val theme = LocalLibraryTheme.current
        val shape = RoundedCornerShape(if (theme.studio == StudioStyle.REDLINE) 2.dp else 8.dp)
        // Enter once per scrub gesture. A new thumbnail must not restart the animation.
        Box(Modifier.offset(x = left).size(width = width, height = 90.dp).studioEnter(Unit).clip(shape)
            .then(if (theme.studio != null) Modifier.border(2.dp, theme.playbackAccent, shape) else Modifier)) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(width = width, height = 90.dp))
        }
    }
}
