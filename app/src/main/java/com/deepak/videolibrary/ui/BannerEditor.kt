package com.deepak.videolibrary.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.data.VideoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** One page. Measure the real picture bounds, including any inset used by a Studio theme. */
@Composable
internal fun BannerArtwork(
    vm: LibraryViewModel,
    video: VideoEntity,
    poster: Boolean,
    editable: Boolean,
    editing: Boolean,
    showText: Boolean,
    dismiss: () -> Unit,
) {
    val regular = rememberVideoCover(vm, video, tall = poster)
    val theme = LocalLibraryTheme.current
    if (regular == null) {
        if (theme.studio != null) {
            val hue = theme.studioColor(video.id.hashCode())
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(hue, theme.background))))
            Icon(Icons.Filled.Movie, null, modifier = Modifier.size(54.dp), tint = theme.ink.copy(alpha = 0.76f))
        }
        if (editing) {
            AlertDialog(
                onDismissRequest = dismiss, title = { Text("Adjust banner") },
                text = { Text("This video has no available cover. Choose a cover or wait for its thumbnail to load.") },
                confirmButton = { TextButton(onClick = dismiss) { Text("Close") } },
            )
        }
        return
    }
    if (!editable) {
        BannerPicture(vm, regular, Modifier.fillMaxSize())
        return
    }

    val context = LocalContext.current
    val prefs = remember(context) { BannerFramingPrefs(context) }
    val namespace by vm.namespace.collectAsStateWithLifecycle()
    val library = vm.currentLibraryId
    val art by vm.artworkRevision.collectAsStateWithLifecycle()
    val custom by com.deepak.videolibrary.thumbs.CustomThumbs.revision.collectAsStateWithLifecycle()
    val posters by vm.metadataPosterRevision.collectAsStateWithLifecycle()
    val mainId = remember(library, namespace, video.relativePath, regular, art, custom, posters) {
        bannerPictureId(library, namespace, video.relativePath, regular)
    }
    var revision by remember(mainId) { mutableIntStateOf(0) }
    val savedAlternative = remember(mainId, revision) { prefs.alternativeFor(mainId) }
    // Only offer an already available, distinct thumbnail. An explicit manual cover or None
    // never gets bypassed. The normal artwork path remains the fallback when the cache changes.
    val thumbnail = if (editing || savedAlternative != null) {
        rememberVideoCover(vm, video, tall = false, thumbnailOnly = true)
    } else null
    val other = remember(mainId, thumbnail, art, custom, posters) {
        thumbnail?.takeIf { it != regular && it.isFile && it.length() > 0 }
    }
    val otherId = remember(mainId, other, art, custom, posters) {
        other?.let { bannerPictureId(library, namespace, video.relativePath, it) }
    }
    val selected = otherId != null && savedAlternative == otherId
    val currentId = if (selected) checkNotNull(otherId) else mainId
    val position = remember(currentId, revision) { prefs.position(currentId) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    BannerPicture(
        vm, if (selected) checkNotNull(other) else regular,
        Modifier.fillMaxSize().onSizeChanged { bounds = it }, alignment = position.alignment,
    )

    if (editing && bounds.width > 0 && bounds.height > 0) {
        key(mainId, otherId) {
            val info by produceState(BannerInfo(bannerTitleOf(video.name)), video.relativePath) { value = vm.bannerInfo(video) }
            BannerEditor(
                regular, other, bounds, info.title, showText, selected,
                remember(mainId) { prefs.position(mainId) },
                remember(otherId) { otherId?.let(prefs::position) ?: BannerPosition() },
                dismiss,
            ) { useOther, crop, text ->
                prefs.save(mainId, if (useOther) checkNotNull(otherId) else mainId, crop)
                if (text != showText) BannerPrefs(context).setText(text)
                revision++
                dismiss()
            }
        }
    }
}

/** No high-resolution request or drive read from the editor. Only the two cached files are previewed. */
@Composable
internal fun BannerEditor(
    regular: File,
    other: File?,
    bounds: IntSize,
    title: String,
    showText: Boolean,
    selectedOther: Boolean,
    originalPosition: BannerPosition,
    otherPosition: BannerPosition,
    dismiss: () -> Unit,
    save: (Boolean, BannerPosition, Boolean) -> Unit,
) {
    var useOther by remember { mutableStateOf(selectedOther && other != null) }
    var text by remember { mutableStateOf(showText) }
    var first by remember { mutableStateOf(originalPosition) }
    var second by remember { mutableStateOf(otherPosition) }
    val file = if (useOther) checkNotNull(other) else regular
    val position = if (useOther) second else first
    fun change(next: BannerPosition) { if (useOther) second = next else first = next }
    val axis by key(file, bounds) {
        produceState<BannerAxis?>(null, file, bounds) {
            value = withContext(Dispatchers.IO) {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, options)
                bannerAxis(options.outWidth, bannerFrameHeight(file.name, options.outHeight), bounds.width, bounds.height)
            }
        }
    }
    val aspect = bounds.width.toFloat() / bounds.height
    val light = LocalLibraryTheme.current.light
    val fade = if (light) Color.White else Color.Black
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Adjust banner") },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier.widthIn(max = 250.dp * aspect).fillMaxWidth().aspectRatio(aspect)
                        .clip(MaterialTheme.shapes.medium).testTag("banner framing preview"),
                ) {
                    key(file) { FileImage(file, Modifier.fillMaxSize(), alignment = position.alignment) }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        0f to fade.copy(alpha = 0.4f), 0.25f to Color.Transparent,
                        0.55f to Color.Transparent, 1f to fade.copy(alpha = 0.92f),
                    )))
                    if (text) Text(
                        title.uppercase(), Modifier.align(Alignment.BottomStart).padding(12.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, fontFamily = BannerLettering,
                        fontSize = 17.sp, color = if (light) Color.Black else Color.White,
                    )
                }
                when (axis) {
                    BannerAxis.VERTICAL, BannerAxis.HORIZONTAL -> {
                        val vertical = axis == BannerAxis.VERTICAL
                        val value = if (vertical) position.y else position.x
                        val label = if (vertical) "Vertical position" else "Horizontal position"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(if (vertical) "Higher" else "Left")
                            Text(if (value == 0) "Centered" else (if (value > 0) "+" else "") + "$value%")
                            Text(if (vertical) "Lower" else "Right")
                        }
                        SkySlider(
                            value.toFloat(), { v ->
                                change(if (vertical) position.copy(y = v.roundToInt()) else position.copy(x = v.roundToInt()))
                            }, label, Modifier.fillMaxWidth().testTag("banner position"), valueRange = -100f..100f,
                        )
                    }
                    BannerAxis.NONE -> Text("This picture already fills the banner exactly.")
                    BannerAxis.UNAVAILABLE -> Text("Picture unavailable. Choose another image or try again later.")
                    null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                TextButton(onClick = { change(BannerPosition()) }, enabled = position != BannerPosition()) {
                    Text("Reset position")
                }
                if (other != null) BannerChoice("Use thumbnail", "Only for this banner", useOther) { useOther = it }
                BannerChoice("Title and details", "Applies to all banners", text) { text = it }
                Text(
                    "Words printed on a picture stay in the image. Use a clean cover for a single title.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = axis != null && axis != BannerAxis.UNAVAILABLE,
                onClick = { save(useOther, position, text) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun BannerChoice(title: String, note: String, checked: Boolean, change: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch) {
            haptics.toggle(it)
            change(it)
        }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(note, style = MaterialTheme.typography.bodySmall)
        }
        SkySwitch(checked, onCheckedChange = null)
    }
}
