package com.deepak.videolibrary.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

/** Colours of the launcher icon, so the system splash, this intro and the icon read as one piece. */
internal val LaunchBackground = Color(0xFF11192A)
private val IconSkyLight = Color(0xFF93A0FF)
private val IconSky = Color(0xFF474BF6)
private val IconSkyDeep = Color(0xFF2320C4)

/** The intro plays once per app start, not when the screen rotates or the theme changes. */
internal object LaunchIntroState {
    var played = false

    /** Set when the system splash has finished shrinking away; the intro waits for it so nothing plays unseen. */
    var splashGone by mutableStateOf(false)

    /** The library under the intro grows from 96% and fades in as the intro lifts. */
    fun Modifier.introReveal(reveal: () -> Float): Modifier = graphicsLayer {
        val r = reveal()
        if (r < 1f) {
            alpha = 0.35f + 0.65f * r
            val s = 0.96f + 0.04f * r
            scaleX = s
            scaleY = s
        }
    }
}

/**
 * The opening animation, after the system splash (the icon) has shrunk away: a play button eases in, a thin
 * bar fills from left to right underneath it, then the whole layer fades while the library settles into place
 * behind it. Everything animates on the graphics layer only, so it stays smooth while the library loads.
 *
 * [content] receives the reveal fraction (0 hidden, 1 fully shown) so it can scale/fade in under the intro.
 */
@Composable
internal fun LaunchIntro(content: @Composable (reveal: () -> Float) -> Unit) {
    val look = LocalLibraryTheme.current
    val design = look.studio
    val start = if (design == null) IconSky else look.accent
    val end = if (design == null) IconSkyLight else look.studioColor(1)
    val reduced = design != null && !LocalStudioMotion.current
    var showing by remember { mutableStateOf(!LaunchIntroState.played) }
    val play = remember { Animatable(if (showing) 0f else 1f) }
    val bar = remember { Animatable(if (showing) 0f else 1f) }
    val reveal = remember { Animatable(if (showing) 0f else 1f) }
    LaunchedEffect(reduced) {
        if (reduced) {
            LaunchIntroState.played = true
            reveal.snapTo(1f)
            showing = false
            return@LaunchedEffect
        }
        if (!showing) return@LaunchedEffect
        LaunchIntroState.played = true
        // Start once the splash icon has gone (or after a moment if Android skipped its exit animation).
        kotlinx.coroutines.withTimeoutOrNull(3_000) {
            androidx.compose.runtime.snapshotFlow { LaunchIntroState.splashGone }.first { it }
        }
        play.animateTo(1f, tween(260, easing = LinearOutSlowInEasing))
        bar.animateTo(1f, tween(520, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)))
        reveal.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
        showing = false
    }
    Box(Modifier.fillMaxSize()) {
        content { reveal.value }
        if (showing) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { alpha = 1f - reveal.value }
                    .background(if (design == null) LaunchBackground else look.background),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AppIconMark(80.dp, Modifier.graphicsLayer {
                        if (design == StudioStyle.FIESTA) rotationZ = -22f * (1f - play.value)
                        alpha = play.value
                        scaleX = 0.7f + 0.3f * play.value
                        scaleY = scaleX
                    })
                    Spacer(Modifier.height(22.dp))
                    Canvas(Modifier.width(132.dp).height(4.dp).graphicsLayer { alpha = play.value }) {
                        val r = CornerRadius(size.height / 2, size.height / 2)
                        drawRoundRect((if (design == null) Color.White else look.ink).copy(alpha = 0.18f), cornerRadius = r)
                        val filled = size.width * bar.value
                        if (filled > 0f) {
                            drawRoundRect(
                                Brush.horizontalGradient(listOf(start, end), 0f, size.width),
                                size = Size(filled, size.height),
                                cornerRadius = r,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The app name shown in the app's own headers. */
internal const val APP_NAME = "SkyWing"

/** The launcher icon, drawn small inside the app (headers, sidebar): its background and foreground layers, round. */
@Composable
internal fun AppIconMark(
    size: androidx.compose.ui.unit.Dp = 30.dp,
    modifier: Modifier = Modifier,
    /** In the theme's own accent in the eight earlier themes too, where the mark is otherwise the launcher's blue. */
    themed: Boolean = false,
) {
    val look = LocalLibraryTheme.current
    val style = look.studio
    val own = style == null && themed
    // On a light accent (white at night in most of them) the wing is drawn dark, or it would not show.
    val wing = if (own && look.accent.luminance() > 0.55f) androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFF14161B)) else null
    val mark = if (style == StudioStyle.REDLINE) androidx.compose.foundation.shape.RoundedCornerShape(2.dp)
        else androidx.compose.foundation.shape.CircleShape
    Box(modifier.size(size).clip(mark)) {
        // The icon's blue, lit from the upper right: the part of the background layer a launcher shows.
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.radialGradient(
                0f to if (own) androidx.compose.ui.graphics.lerp(look.accent, Color.White, 0.30f) else if (style == null) IconSkyLight else look.studioColor(0),
                0.4f to if (style == null && !own) IconSky else look.accent,
                1f to if (style == null && !own) IconSkyDeep else androidx.compose.ui.graphics.lerp(look.accent, Color.Black, 0.34f),
                center = Offset(this.size.width * 0.83f, 0f), radius = this.size.width * 1.67f,
            ))
        }
        // The foreground layer keeps its art inside the middle two-thirds; enlarge it to fill the round mark.
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(com.deepak.videolibrary.R.drawable.ic_launcher_foreground),
            contentDescription = "$APP_NAME icon",
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            colorFilter = wing,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = 1.45f
                scaleY = 1.45f
            },
        )
    }
}
