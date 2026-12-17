package com.deepak.videolibrary.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

val LocalStudioMotion = staticCompositionLocalOf { false }

@Composable
internal fun rememberSystemMotion(): Boolean {
    var allowed by remember { mutableStateOf(android.animation.ValueAnimator.areAnimatorsEnabled()) }
    LaunchedEffect(Unit) {
        val scale = coroutineContext[MotionDurationScale] ?: return@LaunchedEffect
        snapshotFlow { scale.scaleFactor > 0f }.collect { allowed = it }
    }
    return allowed
}

/** Run once for a semantic change. Layer properties keep animation out of measurement and composition. */
@Composable
fun Modifier.studioEnter(key: Any?, delayMillis: Int = 0): Modifier {
    val style = LocalLibraryTheme.current.studio ?: return this
    if (!LocalStudioMotion.current) return this
    val progress = remember(style, key) { Animatable(0f) }
    LaunchedEffect(progress) {
        if (delayMillis > 0) delay(delayMillis.coerceAtMost(180).toLong())
        when (style) {
            StudioStyle.FIESTA -> progress.animateTo(1f, spring(0.62f, 480f))
            StudioStyle.SUGAR_POP -> progress.animateTo(1f, spring(0.71f, 520f))
            StudioStyle.REDLINE -> progress.animateTo(1f, tween(160))
            else -> progress.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
        }
    }
    return graphicsLayer {
        val remaining = 1f - progress.value
        alpha = (1f - remaining * 0.70f).coerceIn(0f, 1f)
        translationY = remaining * if (style == StudioStyle.REDLINE) 4.dp.toPx() else 12.dp.toPx()
        val delta = when (style) {
            StudioStyle.FIESTA -> 0.075f
            StudioStyle.SUGAR_POP -> 0.06f
            StudioStyle.NIGHTWAVE -> 0.035f
            else -> 0f
        }
        scaleX = 1f - remaining * delta
        scaleY = scaleX
        rotationZ = when (style) {
            StudioStyle.FIESTA -> -2.4f * remaining
            StudioStyle.SUGAR_POP -> 1.5f * remaining
            else -> 0f
        }
    }
}

/** Observe the existing click target, preserving TalkBack, keyboard and scrolling semantics. */
@Composable
internal fun Modifier.studioPress(source: MutableInteractionSource): Modifier {
    if (!LocalStudioMotion.current) return this
    val held by source.collectIsPressedAsState()
    val fraction = androidx.compose.animation.core.animateFloatAsState(
        if (held) 1f else 0f, if (held) tween(80) else spring(0.58f, 600f), label = "touch depth",
    )
    return graphicsLayer {
        scaleX = 1f - 0.045f * fraction.value
        scaleY = scaleX
        translationY = 1.5.dp.toPx() * fraction.value
    }
}

internal fun AnimatedContentTransitionScope<Int>.studioTransition(
    style: StudioStyle?, motion: Boolean, rtl: Boolean,
): ContentTransform {
    if (style != null && !motion) {
        return (EnterTransition.None togetherWith ExitTransition.None).using(null)
    }
    val forward = targetState > initialState
    val direction = if (forward.xor(rtl && style != null)) 1 else -1
    val exit = fadeOut(tween(135))
    return when (style) {
        StudioStyle.FIESTA -> (slideInVertically(spring(dampingRatio = 0.76f, stiffness = 470f)) { it / 9 } +
            scaleIn(tween(245), initialScale = 0.94f) + fadeIn(tween(150))) togetherWith (exit + scaleOut(tween(160), targetScale = 0.975f))
        StudioStyle.SUGAR_POP -> (scaleIn(spring(0.68f, 560f), initialScale = 0.94f) + fadeIn(tween(180))) togetherWith exit
        StudioStyle.REDLINE -> (slideInHorizontally(tween(165)) { direction * it / 12 } + fadeIn(tween(110))) togetherWith fadeOut(tween(90))
        StudioStyle.NIGHTWAVE -> (scaleIn(tween(300), initialScale = 1.04f) + fadeIn(tween(200))) togetherWith exit
        StudioStyle.LAGOON_GLASS -> (slideInHorizontally(tween(280)) { direction * it / 9 } + fadeIn(tween(210))) togetherWith exit
        null -> (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { direction * it / 5 } +
            fadeIn(tween(260, delayMillis = 40))) togetherWith
            (slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { -direction * it / 5 } + fadeOut(tween(160)))
    }
}

/** A brief fan of coloured dashes when a different theme is picked. Never starts on first display. */
@Composable
internal fun Modifier.studioPickBurst(active: Boolean, palette: LibraryTheme): Modifier {
    val available = LocalStudioMotion.current
    if (palette.studio == null) return this
    var last by remember { mutableStateOf(active) }
    val burst = remember { Animatable(1f) }
    LaunchedEffect(active, available) {
        val run = available && active && !last
        last = active
        if (run) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(460, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
        } else burst.snapTo(1f)
    }
    return drawWithContent {
        drawContent()
        val progress = burst.value
        if (!active || !available || progress >= 1f) return@drawWithContent
        val radius = size.minDimension * (0.12f + progress * 0.54f)
        val dash = 7.dp.toPx() * (1f - progress) + 2.dp.toPx()
        repeat(12) { i ->
            val a = Math.PI * i / 6.0 + progress * 0.3
            val direction = androidx.compose.ui.geometry.Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
            drawLine(
                palette.studioColor(i), center + direction * radius, center + direction * (radius + dash),
                strokeWidth = 2.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, alpha = 1f - progress * progress,
            )
        }
    }
}
