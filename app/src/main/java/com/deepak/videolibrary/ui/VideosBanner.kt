package com.deepak.videolibrary.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.data.VideoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/*
 * The Videos banner (owner, 2026-12-15): up to five videos from the folders ticked in Settings > Videos banner, shown
 * large at the top of Videos. Swipe it or tap a dot to turn; the white button plays what is showing. Its words are set
 * as cinema lettering from the matched title, or from the file's name when there is no match.
 */

/** The page behind the picture's lower edge, the same near-black in every theme so white lettering always reads. */
private val BannerBase = Color(0xFF0A0A0E)

/** The play button's words and symbol, as in the mockup. */
private val PlayInk = Color(0xFF111216)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideosBanner(
    vm: LibraryViewModel,
    videos: List<VideoEntity>,
    showText: Boolean,
    modifier: Modifier = Modifier,
    onPlay: (VideoEntity) -> Unit,
) {
    if (videos.isEmpty()) return
    val pager = rememberPagerState { videos.size }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // A tall card on a phone, where the picture is the page; a wide one on a tablet, so the rows below stay in view.
        val wide = maxWidth >= 600.dp
        val height = if (wide) (maxWidth * 0.42f).coerceIn(280.dp, 440.dp) else (maxWidth * 1.08f).coerceIn(300.dp, 470.dp)
        Box(Modifier.fillMaxWidth().height(height).clip(MaterialTheme.shapes.large).background(BannerBase)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { videos[it].relativePath }) { page -> BannerPicture(vm, videos[page]) }
            // No glass on the picture itself: only a shade at the top and a deeper one under the words.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color(0x5509060F), 0.25f to Color.Transparent, 0.45f to Color.Transparent,
                        0.62f to BannerBase.copy(alpha = 0.22f), 0.80f to BannerBase.copy(alpha = 0.62f), 1f to BannerBase.copy(alpha = 0.94f),
                    ),
                ),
            )
            val current = videos[pager.currentPage.coerceIn(videos.indices)]
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp),
                horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
            ) {
                // The words of one video give way to the next: a short fade with a small rise.
                AnimatedContent(
                    current,
                    transitionSpec = { (fadeIn(tween(280)) + slideInVertically(tween(280)) { it / 12 }) togetherWith fadeOut(tween(180)) },
                    contentKey = { it.relativePath },
                    label = "banner words",
                ) { video -> BannerCopy(vm, video, showText, wide, onPlay) }
                if (videos.size > 1) {
                    BannerDots(
                        count = videos.size,
                        page = { pager.currentPage + pager.currentPageOffsetFraction },
                        chosen = pager.currentPage,
                        titleOf = { bannerTitleOf(videos[it].name) },
                        onPick = { scope.launch { pager.animateScrollToPage(it) } },
                    )
                } else {
                    Box(Modifier.height(18.dp))
                }
            }
        }
    }
}

/** The video's picture, as its card shows it: a cover you chose, its scene poster, else its own frame. */
@Composable
private fun BannerPicture(vm: LibraryViewModel, video: VideoEntity) {
    val customRevision by com.deepak.videolibrary.thumbs.CustomThumbs.revision.collectAsStateWithLifecycle()
    val artRevision by vm.artworkRevision.collectAsStateWithLifecycle()
    val posterRevision by vm.metadataPosterRevision.collectAsStateWithLifecycle()
    val picture: File? = remember(video.id, video.thumbStatus, customRevision, artRevision, posterRevision) {
        com.deepak.videolibrary.artwork.ArtworkRepository.forShape(vm.videoArtwork(video), false)
    }
    if (picture != null) FileImage(picture, Modifier.fillMaxSize())
}

/** Title, details and the buttons for the video that is showing. */
@Composable
private fun BannerCopy(vm: LibraryViewModel, video: VideoEntity, showText: Boolean, wide: Boolean, onPlay: (VideoEntity) -> Unit) {
    val context = LocalContext.current
    val liquid = LocalLibraryTheme.current.liquid && LocalGlassSettings.current.glassOn
    val haptics = rememberHaptics()
    // The file's name at once; the matched title as soon as it is read.
    val info by produceState(BannerInfo(bannerTitleOf(video.name)), video.relativePath) { value = vm.bannerInfo(video) }
    val progress by remember(video.relativePath) { vm.progressFlow(video.relativePath) }.collectAsStateWithLifecycle(initialValue = null)
    // The length from watch history, else from what thumbnail making saved: the drive is never opened for it.
    val length by produceState(0L, video.relativePath, progress?.durationMs) {
        value = progress?.durationMs?.takeIf { it > 0L }
            ?: withContext(Dispatchers.IO) { com.deepak.videolibrary.thumbs.VideoDurations.get(context, video) } ?: 0L
    }
    val resume = (progress?.positionMs ?: 0L) > 15_000L
    val verb = if (resume) "Resume" else "Play"
    var menuOpen by remember(video.relativePath) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showText) {
            BannerTitle(info.title.uppercase(), wide, Modifier.fillMaxWidth(if (wide) 0.6f else 1f))
            val details = bannerDetails(info.year, info.studio, length)
            if (details.isNotEmpty()) {
                Text(details.joinToString("  ·  "), color = Color.White.copy(alpha = 0.86f), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // The one filled button: white with dark words on any picture, in every theme.
            Row(
                Modifier.height(52.dp).liquidPress(liquid).clip(CircleShape).background(Color.White)
                    .clickable(role = Role.Button) { haptics.tap(); onPlay(video) }
                    .semantics { contentDescription = "$verb ${info.title}" }
                    .padding(start = 22.dp, end = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = PlayInk, modifier = Modifier.size(24.dp))
                Text(verb, color = PlayInk, style = MaterialTheme.typography.titleMedium)
            }
            // Everything else you can do with the video, in its usual menu.
            Box {
                Box(
                    Modifier.size(52.dp).liquidPress(liquid).clip(CircleShape).background(Color(0x5966646F))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                        .then(if (liquid) Modifier.touchLight() else Modifier)
                        .clickable(role = Role.Button) { haptics.tap(); menuOpen = true }
                        .semantics { contentDescription = "More options for ${info.title}" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.MoreVert, contentDescription = null, tint = Color.White) }
                FileActionsMenu(
                    menuOpen,
                    { menuOpen = false },
                    vm,
                    video.relativePath,
                    onPlayFromStart = { vm.playFromStart(video.relativePath) { onPlay(video) } },
                    details = "${video.name}\n${android.text.format.Formatter.formatFileSize(context, video.size)}\n${vm.originalVideoLocation(video.relativePath)}",
                )
            }
        }
    }
}

/**
 * Cinema lettering: the phone's own serif, capitals set wide apart, at the largest size that keeps the title to two
 * lines. Sized by measuring, once for a title and a width, so a long file name gets smaller letters and not a cut end.
 */
@Composable
private fun BannerTitle(title: String, wide: Boolean, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(
        color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, letterSpacing = 0.14.em,
        lineHeight = 1.12.em, textAlign = if (wide) TextAlign.Start else TextAlign.Center,
        shadow = Shadow(Color(0x73000000), Offset(0f, 2f), blurRadius = 16f),
    )
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val density = LocalDensity.current
        val size = remember(title, width, wide, density) {
            val largest = if (wide) 44 else 34
            (largest downTo BANNER_TITLE_SMALLEST + 1).firstOrNull { sp ->
                measurer.measure(title, style.copy(fontSize = sp.sp), constraints = Constraints(maxWidth = width), density = density).lineCount <= 2
            } ?: BANNER_TITLE_SMALLEST
        }
        BasicText(
            title, modifier = Modifier.fillMaxWidth().semantics { heading() }, style = style.copy(fontSize = size.sp),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The smallest the banner's title is set; a title too long even for this ends in an ellipsis. */
private const val BANNER_TITLE_SMALLEST = 17

/**
 * One dot for each video and a white marker on the one showing. "Banner dots that stretch": while the banner turns,
 * the marker reaches for the next dot before it lets go of the last ([dotPillSpan]); read while drawing.
 */
@Composable
private fun BannerDots(count: Int, page: () -> Float, chosen: Int, titleOf: (Int) -> String, onPick: (Int) -> Unit) {
    Row(
        Modifier.drawBehind {
            val cell = size.width / count
            val middle = size.height / 2f
            val dot = 3.dp.toPx()
            val reach = 9.dp.toPx()
            // Dots run from the right in right-to-left languages, as the banner itself turns.
            fun x(at: Float) = (at + 0.5f) * cell
            fun placed(x: Float) = if (layoutDirection == LayoutDirection.Rtl) size.width - x else x
            for (i in 0 until count) drawCircle(Color.White.copy(alpha = 0.45f), dot, Offset(placed(x(i.toFloat())), middle))
            val (back, front) = dotPillSpan(page().coerceIn(0f, (count - 1).toFloat()))
            val from = placed(x(back))
            val to = placed(x(front))
            drawRoundRect(
                Color.White,
                topLeft = Offset(minOf(from, to) - reach, middle - dot),
                size = Size(kotlin.math.abs(to - from) + reach * 2f, dot * 2f),
                cornerRadius = CornerRadius(dot),
            )
        },
    ) {
        repeat(count) { index ->
            Box(
                Modifier.size(width = 28.dp, height = 44.dp).clip(CircleShape)
                    .clickable(role = Role.Button) { onPick(index) }
                    .semantics {
                        contentDescription = "Show ${titleOf(index)}"
                        selected = index == chosen
                    },
            )
        }
    }
}
