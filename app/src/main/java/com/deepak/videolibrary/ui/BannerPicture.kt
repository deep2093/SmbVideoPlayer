package com.deepak.videolibrary.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.withContext
import java.io.File

/** A video's picture on the Videos banner: [small], the one its card shows, and the server's large version of it. */
@Composable
internal fun BannerPicture(
    vm: LibraryViewModel,
    small: File,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
) {
    val connection by vm.serverConnection.collectAsStateWithLifecycle()
    BannerPicture(small, vm::largePicture, modifier, askAgain = connection, alignment = alignment)
}

/**
 * A picture of the Videos banner (owner, 2026-12-16: "high quality banner"): [small] at once, and over it the same
 * picture at full size as soon as [largeOf] has it. Without one the small picture stays as it is. [largeOf] is asked
 * again when [askAgain] changes: the app opens on the banner before it has reached the server.
 */
@Composable
internal fun BannerPicture(
    small: File,
    largeOf: suspend (File) -> File?,
    modifier: Modifier = Modifier,
    askAgain: Any? = null,
    alignment: Alignment = Alignment.Center,
) {
    // Held here and not in the memory the cards share: at 2560 px it takes the room of 28 of theirs.
    var large by remember(small) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(small, askAgain) {
        if (large != null) return@LaunchedEffect
        val file = largeOf(small) ?: return@LaunchedEffect
        large = withContext(CoverDecoder.dispatcher) { CoverDecoder.decode(file.path)?.asImageBitmap()?.apply { prepareToDraw() } }
    }
    val motion = LocalLibraryTheme.current.studio == null || LocalStudioMotion.current
    val sharpness by animateFloatAsState(if (large != null) 1f else 0f, tween(if (motion) 260 else 0), label = "sharp picture")
    Box(modifier) {
        // A newly selected cover must not inherit the previous cover's decoded thumbnail.
        key(small) { FileImage(small, Modifier.fillMaxSize(), alignment = alignment) }
        large?.let { picture ->
            Image(
                bitmap = picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = alignment,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = sharpness },
            )
        }
    }
}
