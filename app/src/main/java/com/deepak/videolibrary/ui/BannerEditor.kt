package com.deepak.videolibrary.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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

/** The banner's picture of one video: its cover, or the thumbnail chosen for it in "Adjust banner". */
private class BannerPictures(val regular: File, val mainId: String, val other: File?, val otherId: String?, val selected: Boolean) {
    val file get() = if (selected) checkNotNull(other) else regular
    val id get() = if (selected) checkNotNull(otherId) else mainId
}

/** [revision]: counted up when something is saved. */
@Composable
private fun rememberBannerPictures(vm: LibraryViewModel, video: VideoEntity, regular: File, editing: Boolean = false, revision: Int = 0): BannerPictures {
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
    return BannerPictures(regular, mainId, other, otherId, selected = otherId != null && savedAlternative == otherId)
}

/**
 * Finds the faces in all of this round's pictures while the first is showing, and then in the first of the next round,
 * one after the other, so each is in its place before it comes. Draws nothing.
 */
@Composable
internal fun BannerFacesAhead(vm: LibraryViewModel, videos: List<VideoEntity>) {
    for (video in videos) key(video.relativePath) {
        rememberVideoCover(vm, video, tall = false)?.let { cover ->
            val pictures = rememberBannerPictures(vm, video, cover)
            rememberBannerFound(pictures.id, pictures.file)
        }
    }
}

/** One page, in its real bounds, with any inset a Studio theme gives it. */
@Composable
internal fun BannerArtwork(
    vm: LibraryViewModel,
    video: VideoEntity,
    poster: Boolean,
    editable: Boolean,
    editing: Boolean,
    showText: Boolean,
    guides: BannerGuides?,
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
    var revision by remember(video.relativePath) { mutableIntStateOf(0) }
    val pictures = rememberBannerPictures(vm, video, regular, editing, revision)
    val found = if (guides != null) rememberBannerFound(pictures.id, pictures.file) else null
    val placement = remember(pictures.id, revision) { prefs.placement(pictures.id) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val bounds = IntSize(constraints.maxWidth, constraints.maxHeight)
        val motion = theme.studio == null || LocalStudioMotion.current
        val place = key(pictures.id, revision) { rememberBannerPlace(placement, found, bounds, guides, showText, motion) }
        if (found == null || found.asked) BannerPicture(vm, pictures.file, Modifier.fillMaxSize(), alignment = place)

        if (editing && bounds.width > 0 && bounds.height > 0) {
            key(pictures.mainId, pictures.otherId) {
                val info by produceState(BannerInfo(bannerTitleOf(video.name)), video.relativePath) { value = vm.bannerInfo(video) }
                val other = pictures.other
                val otherId = pictures.otherId
                BannerEditor(
                    pictures.regular, other, bounds, info.title, showText, pictures.selected,
                    remember { prefs.placement(pictures.mainId) },
                    remember { otherId?.let(prefs::placement) ?: BannerPlacement() },
                    dismiss, guides,
                    if (guides != null) rememberBannerFound(pictures.mainId, pictures.regular).focus else null,
                    if (guides != null && other != null && otherId != null) rememberBannerFound(otherId, other).focus else null,
                ) { useOther, crop, text ->
                    prefs.save(pictures.mainId, if (useOther) checkNotNull(otherId) else pictures.mainId, crop)
                    if (text != showText) BannerPrefs(context).setText(text)
                    revision++
                    dismiss()
                }
            }
        }
    }
}

/**
 * Where one picture lies in the banner. Its faces are mostly known before it is shown, and then it is in its place
 * from the first frame. Only when they are found while it is showing does it move there, once and softly. When the
 * screen is turned or the banner changes it has its new place at once.
 */
@Composable
internal fun rememberBannerPlace(
    placement: BannerPlacement, found: BannerFound?, bounds: IntSize, guides: BannerGuides?, text: Boolean, motion: Boolean,
): Alignment {
    val position = framedPosition(placement, found?.focus, bounds, guides, text)
    // It moves softly when faces are found while it shows, or a notice above the page changes the banner's height.
    // Before it is drawn, and in another layout, it is in its place at once.
    return key(found?.asked, bounds.width, guides?.copy(height = 0f, rise = 0f), text) {
        val move = if (motion) tween<Float>(260) else snap()
        val x by animateFloatAsState(position.x.toFloat(), move, label = "banner place across")
        val y by animateFloatAsState(position.y.toFloat(), move, label = "banner place down")
        bannerAlignment(x, y)
    }
}

/** Where the picture goes: where it was put by hand, else where its faces are best seen, else the middle. */
@Composable
private fun framedPosition(placement: BannerPlacement, focus: BannerFocus?, bounds: IntSize, guides: BannerGuides?, text: Boolean): BannerPosition {
    val automatic = remember(focus, bounds, guides, text) {
        if (focus == null || guides == null) BannerPosition()
        else smartBannerPosition(focus.width, focus.height, bounds.width, bounds.height, focus.faces, guides.regions(text))
    }
    return placement.resolve(automatic)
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
    originalPosition: BannerPlacement,
    otherPosition: BannerPlacement,
    dismiss: () -> Unit,
    guides: BannerGuides? = null,
    mainFocus: BannerFocus? = null,
    otherFocus: BannerFocus? = null,
    save: (Boolean, BannerPlacement, Boolean) -> Unit,
) {
    var useOther by remember { mutableStateOf(selectedOther && other != null) }
    var text by remember { mutableStateOf(showText) }
    var first by remember { mutableStateOf(originalPosition) }
    var second by remember { mutableStateOf(otherPosition) }
    val file = if (useOther) checkNotNull(other) else regular
    val draft = if (useOther) second else first
    val focus = if (useOther) otherFocus else mainFocus
    val position = framedPosition(draft, focus, bounds, guides, text)
    fun change(next: BannerPlacement) { if (useOther) second = next else first = next }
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
                        title, Modifier.align(Alignment.BottomStart).padding(12.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, fontFamily = BannerLettering,
                        fontSize = 17.sp, color = if (light) Color.Black else Color.White,
                    )
                }
                when (axis) {
                    BannerAxis.VERTICAL, BannerAxis.HORIZONTAL -> {
                        val vertical = axis == BannerAxis.VERTICAL
                        val value = if (vertical) position.y else position.x
                        val label = if (vertical) "Vertical position" else "Horizontal position"
                        if (guides != null) {
                            val mode = when {
                                !draft.follows(axis) -> "Manual position"
                                focus == null -> "Automatic"
                                focus.faces.isEmpty() -> "Automatic · Centered"
                                else -> "Automatic · Faces"
                            }
                            Text(mode, style = MaterialTheme.typography.labelLarge)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(if (vertical) "Higher" else "Left")
                            Text(if (value == 0) "Centered" else (if (value > 0) "+" else "") + "$value%")
                            Text(if (vertical) "Lower" else "Right")
                        }
                        SkySlider(
                            value.toFloat(), { v ->
                                change(draft.move(axis, v.roundToInt()))
                            }, label, Modifier.fillMaxWidth().testTag("banner position"), valueRange = -100f..100f,
                        )
                    }
                    BannerAxis.NONE -> Text("This picture already fills the banner exactly.")
                    BannerAxis.UNAVAILABLE -> Text("Picture unavailable. Choose another image or try again later.")
                    null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (guides != null && (axis == BannerAxis.HORIZONTAL || axis == BannerAxis.VERTICAL)) {
                    TextButton(onClick = { change(draft.move(axis, 0)) }) { Text("Center picture") }
                }
                TextButton(onClick = { change(BannerPlacement()) }, enabled = draft != BannerPlacement()) {
                    Text(if (guides == null) "Reset position" else "Reset to automatic")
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
                onClick = { save(useOther, draft, text) },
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
