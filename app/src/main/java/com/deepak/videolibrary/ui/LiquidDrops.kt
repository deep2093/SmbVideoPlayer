package com.deepak.videolibrary.ui

import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/*
 * "Buttons that split and merge like liquid" (Cinema Glass, owner 2026-12-15): tap the round button and its actions
 * pull away from it to one side, joined to it for a moment like drops of one liquid, then separate. Tap it again, or
 * one of them, and they flow back in. One number runs it all (0 closed to 1 open) and is read only while drawing, so
 * nothing is composed again while it moves.
 */

/** One of the buttons the round button splits into. */
internal class DropAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** The glass the drops are made of: the banner's own round-button grey, and its fine light rim. */
private val DropBody = Color(0x5966646F)
private val DropRim = Color.White.copy(alpha = 0.28f)
internal val DropBodyOnLight = Color(0xB32C2C34)

/** How far from the main button's middle drop [index] (0 is the nearest) has got: each a [step] further when open. */
internal fun dropDistance(index: Int, step: Float, progress: Float): Float = (index + 1) * step * progress

/** A drop grows as it leaves: small while still inside the main button, full size once it has arrived. */
internal fun dropRadius(full: Float, progress: Float): Float = full * (0.55f + 0.45f * progress.coerceIn(0f, 1f))

/**
 * The rims are drawn only where the drops stand still: full when closed or open, gone half way, when the drops are
 * one joined shape that a ring round each would cut through.
 */
/**
 * Whether the drops are still one shape being pulled apart (or pushed together), which is when their glass is joined.
 * Near the end they stand clear of each other with nothing left to join, so the join stops a little before the end:
 * the bounce past the end and back then never switches it on and off (owner, 2026-12-16: "its flash for half seconds").
 */
internal fun dropsJoined(progress: Float): Boolean = progress > 0.001f && progress < DROPS_APART

/** How far out the drops are when they stand clear of each other. */
internal const val DROPS_APART = 0.97f

internal fun dropRimAlpha(progress: Float): Float = 1f - (4f * progress * (1f - progress)).coerceIn(0f, 1f)

/**
 * The round button ([label]) and the [actions] it splits into, toward the end of the row or toward its start
 * ([towardEnd]). It takes the room of the one button; the drops are drawn, and take taps, beside it.
 */
@Composable
internal fun LiquidDrops(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    actions: List<DropAction>,
    label: String,
    towardEnd: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    gap: Dp = 12.dp,
    /** On a light banner: a darker glass, so the white symbols read on it. */
    onLight: Boolean = false,
) {
    val progress = remember { Animatable(0f) }
    val motion = LocalLibraryTheme.current.studio == null || LocalStudioMotion.current
    LaunchedEffect(open, motion) {
        if (!motion) {
            progress.snapTo(if (open) 1f else 0f)
            return@LaunchedEffect
        }
        // Out with a little bounce; back in without one, so nothing pokes out of the button at the end.
        progress.animateTo(if (open) 1f else 0f, if (open) spring(dampingRatio = 0.62f, stiffness = 260f) else spring(dampingRatio = 1f, stiffness = 380f))
    }
    // The drops are there to tap, and to be read out, only while they are out or on their way.
    val out by remember(open) { derivedStateOf { open || progress.value > 0.02f } }
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Which way along the screen the drops go: mirrored in right-to-left languages.
    val direction = if (towardEnd != rtl) 1f else -1f
    val sizePx = with(density) { size.toPx() }
    val stepPx = with(density) { (size + gap).toPx() }
    val blurPx = with(density) { 9.dp.toPx() }
    // Room round the drops for the blur that joins them.
    val marginPx = (blurPx * 2.5f).roundToInt()
    val reachPx = (actions.size * stepPx * 1.12f).roundToInt()
    // "Clear glass": the drops are their rims, with a trace of a body.
    val body = when {
        onLight -> DropBodyOnLight
        LocalLibraryTheme.current.clear -> DropBody.copy(alpha = 0.14f)
        else -> DropBody
    }
    // Made once: the same join serves every frame of the movement.
    val join = remember(blurPx, body) { if (Build.VERSION.SDK_INT >= 31) dropJoin(blurPx, body) else null }

    Box(modifier.size(size)) {
        // The glass of all the drops, drawn as one shape. While they move (Android 12 and later) it is blurred and
        // then cut back to a hard edge, which is what joins two drops that are close into one.
        Box(
            Modifier
                .layout { measurable, _ ->
                    val placeable = measurable.measure(Constraints.fixed(sizePx.roundToInt() + reachPx + 2 * marginPx, sizePx.roundToInt() + 2 * marginPx))
                    // Nothing of this is laid out: it lies behind the buttons, reaching out to the drops' side.
                    layout(0, 0) { placeable.place(if (direction > 0f) -marginPx else -(reachPx + marginPx), -marginPx) }
                }
                .graphicsLayer {
                    val p = progress.value
                    renderEffect = if (dropsJoined(p)) join else null
                }
                .drawBehind {
                    val p = progress.value
                    val moving = Build.VERSION.SDK_INT >= 31 && dropsJoined(p)
                    val mainX = if (direction > 0f) marginPx + sizePx / 2f else this.size.width - marginPx - sizePx / 2f
                    val y = this.size.height / 2f
                    val full = sizePx / 2f
                    val shape = Path()
                    shape.addOval(Rect(Offset(mainX, y), full))
                    if (p > 0.001f) {
                        actions.indices.forEach { index ->
                            shape.addOval(Rect(Offset(mainX + direction * dropDistance(index, stepPx, p), y), dropRadius(full, p)))
                        }
                    }
                    // Solid while it is being joined (the join gives it the glass's colour); the glass itself at rest.
                    drawPath(shape, if (moving) Color.White else body)
                },
        )
        // The rims, in a layer of their own above the glass: the join would blur them away, so they used to be drawn
        // only at rest and came and went in one frame each time the bouncing drops crossed "arrived" (owner,
        // 2026-12-16: "its flash for half seconds"). Here they fade with the movement (see dropRimAlpha).
        Box(
            Modifier
                .layout { measurable, _ ->
                    val placeable = measurable.measure(Constraints.fixed(sizePx.roundToInt() + reachPx + 2 * marginPx, sizePx.roundToInt() + 2 * marginPx))
                    layout(0, 0) { placeable.place(if (direction > 0f) -marginPx else -(reachPx + marginPx), -marginPx) }
                }
                .drawBehind {
                    val p = progress.value
                    val rim = dropRimAlpha(p)
                    if (rim <= 0f) return@drawBehind
                    val mainX = if (direction > 0f) marginPx + sizePx / 2f else this.size.width - marginPx - sizePx / 2f
                    val y = this.size.height / 2f
                    val full = sizePx / 2f
                    val line = 1.dp.toPx()
                    drawCircle(DropRim, full - line / 2f, Offset(mainX, y), alpha = rim, style = Stroke(line))
                    // The drops get theirs once they are drops: past half way, at the size they have by then.
                    if (p > 0.5f) {
                        actions.indices.forEach { index ->
                            drawCircle(DropRim, dropRadius(full, p) - line / 2f, Offset(mainX + direction * dropDistance(index, stepPx, p), y), alpha = rim, style = Stroke(line))
                        }
                    }
                },
        )
        if (out) {
            actions.forEachIndexed { index, action ->
                Box(
                    Modifier.size(size)
                        .graphicsLayer {
                            val p = progress.value
                            translationX = direction * dropDistance(index, stepPx, p)
                            alpha = ((p - 0.35f) / 0.5f).coerceIn(0f, 1f)
                            val grown = dropRadius(1f, p)
                            scaleX = grown
                            scaleY = grown
                        }
                        .liquidPress()
                        .clip(CircleShape)
                        .touchLight()
                        .clickable(enabled = open, role = Role.Button) {
                            haptics.tap()
                            onOpenChange(false)
                            action.onClick()
                        }
                        .semantics { contentDescription = action.label },
                    contentAlignment = Alignment.Center,
                ) { Icon(action.icon, contentDescription = null, tint = Color.White) }
            }
        }
        // The button itself: three dots that turn into a cross while its actions are out.
        Box(
            Modifier.size(size).liquidPress().clip(CircleShape).touchLight()
                .clickable(role = Role.Button) {
                    haptics.tap()
                    onOpenChange(!open)
                }
                .semantics {
                    contentDescription = label
                    stateDescription = if (open) "Open" else "Closed"
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.MoreVert, contentDescription = null, tint = Color.White,
                modifier = Modifier.graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    alpha = 1f - p
                    rotationZ = 90f * p
                },
            )
            Icon(
                Icons.Filled.Close, contentDescription = null, tint = Color.White,
                modifier = Modifier.graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    alpha = p
                    rotationZ = -90f * (1f - p)
                },
            )
        }
    }
}

/**
 * Joins drops that are close: a blur, then every part more than half covered made the glass's colour and the rest
 * made clear again. Two blurred drops overlap between them, so that part passes too, and they read as one shape.
 */
@androidx.annotation.RequiresApi(31)
private fun dropJoin(blurPx: Float, body: Color): androidx.compose.ui.graphics.RenderEffect {
    val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.DECAL)
    // Alpha above the line goes to full and below it to none (a steep line); the colour is the glass's. The line is a
    // little under one half: a blurred round drop is half covered slightly inside its own edge, and cut at one half
    // the glass stood back from its rim while it was joined, then stepped out to it when the join stopped.
    val edge = ColorMatrixColorFilter(
        floatArrayOf(
            0f, 0f, 0f, 0f, body.red * 255f,
            0f, 0f, 0f, 0f, body.green * 255f,
            0f, 0f, 0f, 0f, body.blue * 255f,
            0f, 0f, 0f, 18f, -18f * 114.75f,
        ),
    )
    // Then as see-through as the glass is.
    val thin = ColorMatrixColorFilter(
        floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, body.alpha, 0f,
        ),
    )
    return RenderEffect.createColorFilterEffect(thin, RenderEffect.createColorFilterEffect(edge, blur)).asComposeRenderEffect()
}
