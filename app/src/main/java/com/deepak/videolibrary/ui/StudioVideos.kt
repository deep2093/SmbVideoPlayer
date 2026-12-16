package com.deepak.videolibrary.ui

import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deepak.videolibrary.data.VideoEntity

@Composable
private fun fileInfo(video: VideoEntity): String {
    val format = video.name.substringAfterLast('.', "").takeIf { it.length in 2..6 }?.uppercase()
    val size = Formatter.formatShortFileSize(LocalContext.current, video.size)
    return listOfNotNull(format, size).joinToString("  ·  ")
}

private val StubShape = GenericShape { size, _ ->
    val r = minOf(size.width * 0.035f, size.height * 0.17f)
    val half = size.height / 2f
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, half - r)
    cubicTo(size.width - r * 1.35f, half - r, size.width - r * 1.35f, half + r, size.width, half + r)
    lineTo(size.width, size.height)
    lineTo(0f, size.height)
    lineTo(0f, half + r)
    cubicTo(r * 1.35f, half + r, r * 1.35f, half - r, 0f, half - r)
    close()
}

/** Reserve the overlaid bars and captions before committing to the portrait poster carousel.
 * Landscape, short windows and large text fall back to the full-bleed crop. */
internal fun studioPosterInset(
    style: StudioStyle?, width: Dp, height: Dp, rise: Dp, showText: Boolean, fontScale: Float,
): Dp {
    if (style != StudioStyle.NIGHTWAVE || width >= 600.dp) return 0.dp
    val posterHeight = height - rise - 68.dp - 102.dp - if (showText) 62.dp * fontScale.coerceAtLeast(1f) else 0.dp
    val posterWidth = minOf(width * 0.56f, posterHeight * 0.78f)
    return if (posterWidth >= 126.dp) (width - posterWidth) / 2f else 0.dp
}

/** One item of the existing pager. The offset is sampled in the draw layer, never while fetching artwork. */
@Composable
internal fun StudioBannerArt(
    vm: LibraryViewModel, video: VideoEntity, style: StudioStyle, poster: Boolean, rise: Dp,
    showText: Boolean, offset: () -> Float,
) {
    val theme = LocalLibraryTheme.current
    val motion = LocalStudioMotion.current
    val image = rememberVideoCover(vm, video, tall = poster)
    val sugar = style == StudioStyle.SUGAR_POP
    val shape = RoundedCornerShape(if (sugar) 24.dp else 16.dp)
    val layout = when {
        poster -> Modifier.padding(top = rise + 68.dp, bottom = if (showText) 164.dp else 102.dp)
        sugar -> Modifier.padding(top = rise + 66.dp, start = 18.dp, end = 18.dp, bottom = 42.dp)
        else -> Modifier
    }
    Box(
        layout.fillMaxSize().graphicsLayer {
            val distance = if (motion) offset().coerceIn(-1f, 1f) else 0f
            if (poster) {
                val side = kotlin.math.abs(distance)
                scaleX = 1f - 0.18f * side
                scaleY = scaleX
                alpha = 1f - 0.45f * side
                rotationZ = 6f * distance
            } else if (sugar) {
                rotationZ = -1.6f + 4f * distance
            }
        }.then(
            when {
                poster -> Modifier.clip(shape).border(1.dp, theme.studioColor(1), shape)
                sugar -> Modifier.clip(shape).border(5.dp, Color.White, shape)
                else -> Modifier
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            BannerPicture(vm, image, Modifier.fillMaxSize())
        } else {
            // Keep the user's file in place when artwork generation is disabled.
            val hue = theme.studioColor(video.id.hashCode())
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(hue, theme.background))))
            Icon(Icons.Filled.Movie, null, modifier = Modifier.size(54.dp), tint = theme.ink.copy(alpha = 0.76f))
        }
    }
}

@Composable
internal fun Modifier.ticketStub(wide: Boolean): Modifier {
    val theme = LocalLibraryTheme.current
    if (theme.studio != StudioStyle.FIESTA) return this
    return widthIn(max = if (wide) 440.dp else 520.dp)
        .background(theme.card, StubShape).border(2.dp, theme.studioColor(1), StubShape)
        .padding(horizontal = 18.dp, vertical = 12.dp)
}

@Composable
internal fun TicketPerforation() {
    val theme = LocalLibraryTheme.current
    Spacer(Modifier.fillMaxWidth().height(2.dp).drawBehind {
        val dash = 5.dp.toPx()
        var start = 0f
        while (start < size.width) {
            drawLine(theme.studioColor(1), Offset(start, center.y), Offset(start + dash, center.y), size.height)
            start += dash * 2f
        }
    })
}

@Composable
internal fun FeatureStar(page: Int, color: Color) {
    val angle by animateFloatAsState(
        page * 55f, if (LocalStudioMotion.current) spring(dampingRatio = 0.54f) else snap(), label = "Ticket star",
    )
    Canvas(Modifier.size(24.dp).graphicsLayer { rotationZ = angle }) {
        repeat(6) { n ->
            rotate(n * 30f) {
                drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), strokeWidth = 2.3.dp.toPx())
            }
        }
    }
}

@Composable
internal fun FlowerSticker() {
    Canvas(Modifier.size(48.dp).rotate(13f)) {
        val yellow = Color(0xFFFFDC49)
        val dark = Color(0xFF351839)
        val r = size.minDimension * 0.13f
        repeat(8) { n ->
            rotate(n * 45f) { drawCircle(Color.White, r * 1.38f, Offset(center.x, r * 1.55f)) }
        }
        repeat(8) { n ->
            rotate(n * 45f) { drawCircle(yellow, r, Offset(center.x, r * 1.55f)) }
        }
        drawCircle(yellow, r * 2.1f)
        for (x in listOf(-0.7f, 0.7f)) {
            drawCircle(dark, r * 0.26f, center + Offset(r * x, -r * 0.3f))
        }
        drawArc(
            dark, startAngle = 15f, sweepAngle = 150f, useCenter = false,
            topLeft = center - Offset(r, r * 0.45f), size = Size(r * 2, r * 1.5f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.3f),
        )
    }
}

@Composable
private fun VideoLayoutToggle(vm: LibraryViewModel) {
    val feedback = rememberHaptics()
    IconButton(onClick = { feedback.tick(); vm.toggleVideoLayout() }) {
        Icon(
            if (vm.videoListMode) Icons.Filled.GridView else Icons.Filled.ViewList,
            if (vm.videoListMode) "Show video grid" else "Show video list",
        )
    }
}

@Composable
internal fun StudioVideoGridTitle(vm: LibraryViewModel) {
    val theme = LocalLibraryTheme.current
    Row(Modifier.fillMaxWidth().studioEnter(theme.studio), verticalAlignment = Alignment.CenterVertically) {
        when (theme.studio) {
            StudioStyle.SUGAR_POP -> FlowerSticker()
            StudioStyle.FIESTA, StudioStyle.NIGHTWAVE -> {
                FeatureStar(vm.videoSort.ordinal, if (theme.light) theme.accent else theme.studioColor(0))
                Spacer(Modifier.width(8.dp))
            }
            else -> Unit
        }
        val recent = vm.videoSort == VideoSort.NEWEST && vm.sortDescending
        Text(
            if (recent) "Recently added" else "All videos",
            Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        VideoLayoutToggle(vm)
    }
}

private val PrintTab = GenericShape { size, _ ->
    val shift = minOf(size.width * 0.12f, size.height * 0.13f)
    moveTo(shift, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width - shift, size.height)
    lineTo(0f, size.height)
    close()
}

/** Sort the underlying paged query. These tabs never filter only the currently loaded records. */
@Composable
internal fun RedlineBrowser(vm: LibraryViewModel) {
    val theme = LocalLibraryTheme.current
    val ink = theme.ink
    val red = theme.studioColor(0)
    val feedback = rememberHaptics()
    Column(Modifier.fillMaxWidth().studioEnter(StudioStyle.REDLINE)) {
        HorizontalDivider(thickness = 2.dp, color = ink)
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("BROWSING", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(
                "VIDEOS",
                Modifier.padding(start = 12.dp).background(red).border(2.dp, ink).padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.titleMedium, color = studioInk(red),
            )
            Spacer(Modifier.weight(0.25f))
            VideoLayoutToggle(vm)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VideoSort.entries.forEach { sort ->
                val chosen = vm.videoSort == sort
                val title = when (sort) {
                    VideoSort.NAME -> "NAME"
                    VideoSort.NEWEST -> "ADDED"
                    VideoSort.MODIFIED -> "MODIFIED"
                    VideoSort.SIZE -> "SIZE"
                }
                Box(
                    Modifier.semantics { selected = chosen }
                        .clickable(role = Role.Button, onClickLabel = "Sort by ${sort.label}") {
                            feedback.tick()
                            vm.selectVideoSort(sort)
                        }.heightIn(min = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        title + if (!chosen) "" else if (vm.sortDescending) " ↓" else " ↑",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 16.sp),
                        color = if (chosen) studioInk(red) else ink,
                        modifier = Modifier.background(if (chosen) red else theme.card, PrintTab)
                            .border(2.dp, ink, PrintTab).padding(vertical = 3.dp, horizontal = 13.dp),
                    )
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 6.dp), thickness = 2.dp, color = ink)
    }
}

/** The list uses the library's real file type, size and playback history instead of sample metadata. */
@Composable
internal fun RedlineListing(video: VideoEntity, totalMs: Long, watchedMs: Long, image: @Composable () -> Unit) {
    val theme = LocalLibraryTheme.current
    val resume = canContinue(watchedMs, totalMs, hidden = false)
    val fill = theme.studioColor(if (resume) 0 else 1)
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.border(2.dp, theme.ink, RectangleShape)) { image() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (resume) "RESUME" else "VIDEO",
                    Modifier.rotate(if (resume) 2f else -2f).background(fill).border(2.dp, theme.ink).padding(horizontal = 8.dp, vertical = 3.dp),
                    color = studioInk(fill), style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    video.name.uppercase(), style = MaterialTheme.typography.headlineSmall, color = theme.ink,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(color = theme.ink.copy(alpha = 0.40f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                fileInfo(video), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(if (resume) "RESUME" else "PLAY", style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
        }
    }
}
