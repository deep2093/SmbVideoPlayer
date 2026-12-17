package com.deepak.videolibrary.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

/*
 * Cinema Glass's menus (owner, 2026-12-15): a menu grows out of its button. It starts as a round drop of glass the
 * size of a button, at the corner nearest what opened it, and springs open to the full menu, its lines fading in just
 * behind it; it folds back the same way when a line is chosen or the menu is dismissed. The menu is laid out once at
 * its full size, and everything that moves is read while drawing, so growing never composes the menu again.
 */

/** The drop the menu grows from: about a round toolbar button. */
internal val LiquidMenuButton = 44.dp

/** The open menu's corners. */
internal val LiquidMenuRadius = 24.dp

/** Clear room kept around the menu inside its popup, so the spring can overshoot and the shadow is not cut off. */
private val LiquidMenuRing = 16.dp

/** The most the opening spring may carry the panel past the menu's size. */
private val LiquidMenuGive = 8.dp

/** Menus keep this far from the top and bottom of the window, as Material's do. */
private val LiquidMenuMargin = 48.dp

/**
 * How wide (or tall) the panel is at [progress]: the [button] at 0, the menu's [full] size at 1, and while the
 * opening spring overshoots, a little more, never more than [give].
 */
internal fun liquidMenuExtent(progress: Float, button: Float, full: Float, give: Float): Float {
    val start = minOf(button, full)
    val p = progress.coerceAtLeast(0f)
    return if (p <= 1f) start + (full - start) * p else full + ((full - start) * (p - 1f)).coerceAtMost(give)
}

/** The panel's corner radius at [progress]: a full circle on the [button] at 0, the menu's [corner] at 1. */
internal fun liquidMenuCorner(progress: Float, button: Float, corner: Float): Float =
    button / 2f + (corner - button / 2f) * progress.coerceIn(0f, 1f)

/** How solid the panel is at [progress]: the drop fades in as it starts to grow and out as it finishes folding. */
internal fun liquidMenuAlpha(progress: Float): Float = (progress / 0.2f).coerceIn(0f, 1f)

/**
 * How far line [index] has come in at [progress] (0 hidden, 1 in place): each line a little behind the one above.
 * The wait stops growing after the fifth line, so a long menu is all there once it is open.
 */
internal fun liquidMenuRowShow(progress: Float, index: Int): Float =
    ((progress - 0.25f - 0.07f * index.coerceIn(0, 4)) / 0.4f).coerceIn(0f, 1f)

/**
 * Where a menu goes. [box] is where its popup goes in the window: the menu with its ring of clear room. [shift]
 * moves the menu inside that ring when the ring would otherwise leave the window. The menu grows from its right
 * edge when [fromRight], from its bottom edge when [fromBottom].
 */
internal data class LiquidMenuSpot(
    val box: IntOffset = IntOffset.Zero,
    val shift: IntOffset = IntOffset.Zero,
    val fromRight: Boolean = false,
    val fromBottom: Boolean = false,
)

/**
 * Places a menu of size [menu] by [anchor] in a [window], by the rules Material's DropdownMenu uses (so the menu is
 * where it would be in the other themes). Across: its start on the anchor's start, else its end on the anchor's end,
 * else against the window's nearer side. Down: under the anchor, else above it, else centred on the anchor's top,
 * else against the window's nearer end, keeping [margin] clear at the top and bottom. [ring] is the clear room
 * around the menu inside its popup.
 */
internal fun liquidMenuSpot(anchor: IntRect, window: IntSize, menu: IntSize, ring: Int, margin: Int, rightToLeft: Boolean): LiquidMenuSpot {
    fun fitsAcross(x: Int) = x >= 0 && x + menu.width <= window.width
    fun fitsDown(y: Int) = y >= margin && y + menu.height <= window.height - margin
    val onLeft = anchor.left
    val onRight = anchor.right - menu.width
    val (x, fromRight) = when {
        fitsAcross(if (rightToLeft) onRight else onLeft) -> (if (rightToLeft) onRight else onLeft) to rightToLeft
        fitsAcross(if (rightToLeft) onLeft else onRight) -> (if (rightToLeft) onLeft else onRight) to !rightToLeft
        menu.width >= window.width -> ((window.width - menu.width) / 2f).roundToInt() to false
        anchor.center.x < window.width / 2 -> 0 to false
        else -> window.width - menu.width to true
    }
    val under = anchor.bottom
    val above = anchor.top - menu.height
    val across = anchor.top - (menu.height / 2f).roundToInt()
    val (y, fromBottom) = when {
        fitsDown(under) -> under to false
        fitsDown(above) -> above to true
        fitsDown(across) -> across to false
        menu.height >= window.height - 2 * margin -> ((window.height - menu.height) / 2f).roundToInt() to false
        anchor.center.y < window.height / 2 -> margin to false
        else -> window.height - margin - menu.height to true
    }
    // The popup is the menu and its ring. It stays inside the window (the system would move it otherwise), and the
    // menu makes up the difference inside the ring.
    val boxX = (x - ring).coerceIn(0, (window.width - menu.width - 2 * ring).coerceAtLeast(0))
    val boxY = (y - ring).coerceIn(0, (window.height - menu.height - 2 * ring).coerceAtLeast(0))
    return LiquidMenuSpot(IntOffset(boxX, boxY), IntOffset(x - ring - boxX, y - ring - boxY), fromRight, fromBottom)
}

/** Tells the popup where to go, and the panel which corner it grows from. */
private class LiquidMenuPosition(
    private val ring: Int,
    private val margin: Int,
    private val onSpot: (LiquidMenuSpot) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val menu = IntSize(popupContentSize.width - 2 * ring, popupContentSize.height - 2 * ring)
        val spot = liquidMenuSpot(anchorBounds, windowSize, menu, ring, margin, layoutDirection == LayoutDirection.Rtl)
        onSpot(spot)
        return spot.box
    }
}

/** The panel's outline at one moment: [rect] inside the menu's full size, with round corners. */
private data class LiquidMenuShape(val rect: Rect, val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(corner)))
}

/**
 * A menu that grows out of its button (liquid themes only; the other themes keep Material's menu). Shown by its
 * anchor like a DropdownMenu: [content] is its lines, one below the other. While [expanded] it takes the focus, and a
 * tap outside or the back button calls [onDismiss]. When [expanded] turns false it folds away first, then leaves; by
 * then it has already let go of the focus and its lines no longer take a tap.
 */
@Composable
internal fun LiquidMenuPanel(expanded: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // 0 is the drop, 1 the open menu. Opening overshoots a little, like the rest of the liquid glass; closing does not.
    val grow = remember { Animatable(0f) }
    val motion = LocalLibraryTheme.current.studio == null || LocalStudioMotion.current
    LaunchedEffect(expanded, motion) {
        if (!motion) grow.snapTo(if (expanded) 1f else 0f)
        else if (expanded) grow.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 300f, visibilityThreshold = 0.001f))
        // A menu that was never opened has nothing to fold: every card on a page carries a closed one.
        else if (grow.value != 0f) grow.animateTo(0f, spring(dampingRatio = 1f, stiffness = 400f, visibilityThreshold = 0.005f))
    }
    // Closed, it stays on screen only until it has folded away.
    val folding by remember { derivedStateOf { grow.isRunning || grow.value != 0f } }
    if (!expanded && !folding) return

    val theme = LocalLibraryTheme.current
    // With "Glass effect" off the panel is solid: it keeps the motion and the fine edge only.
    val glassOn = LocalGlassSettings.current.glassOn && !theme.reduceTransparency
    val menu = if (theme.menu == Color.Unspecified) MaterialTheme.colorScheme.surfaceContainer else theme.menu
    // Menus float above the content, so even as glass they stay nearly opaque for legibility. "Clear glass" lets
    // them go half see-through: nothing behind a menu is blurred, so clearer than that its words would not read.
    val clear = glassOn && theme.clear
    val fill = menu.copy(alpha = if (clear) 0.5f else if (glassOn) 0.92f else 1f)
    val shadow = Color.Black.copy(alpha = if (theme.light) 0.18f else 0.6f)
    // The same fine edge as glassRim, drawn here because it has to follow the growing panel.
    val rim = remember(theme.rim, theme.rimStrength) {
        listOf(0.7f, 0.12f, 0.4f).map { theme.rim.copy(alpha = (it * theme.rimStrength).coerceAtMost(1f)) }
    }

    var spot by remember { mutableStateOf(LiquidMenuSpot()) }
    val density = LocalDensity.current
    val position = remember(density) {
        with(density) { LiquidMenuPosition(LiquidMenuRing.roundToPx(), LiquidMenuMargin.roundToPx()) { spot = it } }
    }
    // Once it is folding away there is nothing left to dismiss.
    val dismiss by rememberUpdatedState<() -> Unit>({ if (expanded) onDismiss() })

    // The panel right now, inside the menu's full [size]: it grows from the corner nearest what opened it.
    fun Density.shapeNow(size: Size): LiquidMenuShape {
        val progress = grow.value
        val button = LiquidMenuButton.toPx()
        val give = LiquidMenuGive.toPx()
        val width = liquidMenuExtent(progress, button, size.width, give)
        val height = liquidMenuExtent(progress, button, size.height, give)
        val left = if (spot.fromRight) size.width - width else 0f
        val top = if (spot.fromBottom) size.height - height else 0f
        val corner = minOf(liquidMenuCorner(progress, button, LiquidMenuRadius.toPx()), width / 2f, height / 2f)
        return LiquidMenuShape(Rect(left, top, left + width, top + height), corner)
    }

    Popup(popupPositionProvider = position, onDismissRequest = { dismiss() }, properties = PopupProperties(focusable = expanded)) {
        Box(
            Modifier
                // The ring is part of the popup, so a tap on it is a tap outside the menu.
                .pointerInput(Unit) { detectTapGestures { dismiss() } }
                .padding(LiquidMenuRing),
        ) {
            Box(
                Modifier
                    .offset { spot.shift }
                    // A screen reader says "Menu" when it opens. Material's menu has no name of its own to borrow.
                    .semantics { paneTitle = "Menu" }
                    .graphicsLayer {
                        shape = shapeNow(size)
                        clip = true
                        alpha = liquidMenuAlpha(grow.value)
                        // A shadow lies under its panel too, and shows through one that is half see-through as a dark
                        // smudge (owner, 2026-12-16: "weird shadow behind it"): "Clear glass" has its rim and no shadow.
                        shadowElevation = if (clear) 0f else 8.dp.toPx()
                        ambientShadowColor = shadow
                        spotShadowColor = shadow
                    }
                    .drawBehind {
                        val now = shapeNow(size).rect
                        drawRect(fill, now.topLeft, now.size)
                        // The same light along the top and shade along the bottom as glassDepth, fitted to the panel.
                        if (glassOn) {
                            drawRect(
                                Brush.verticalGradient(
                                    // "Clear glass": a brighter light kept to the top edge, like the gloss on the bars.
                                    0f to Color.White.copy(alpha = if (clear) 0.26f else 0.16f),
                                    (if (clear) 0.16f else 0.4f) to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.14f),
                                    startY = now.top, endY = now.bottom,
                                ),
                                now.topLeft, now.size,
                            )
                        }
                    }
                    // While it folds away its lines no longer take a tap: a second tap must not choose again.
                    .pointerInput(expanded) {
                        if (!expanded) awaitPointerEventScope {
                            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        }
                    }
                    // The glass lights up under the finger (over its fill, under its words).
                    .then(if (glassOn) Modifier.touchLight() else Modifier)
                    .drawWithContent {
                        drawContent()
                        val now = shapeNow(size)
                        val stroke = 1.dp.toPx()
                        if (now.rect.width > stroke && now.rect.height > stroke) {
                            drawRoundRect(
                                Brush.linearGradient(rim, start = now.rect.topLeft, end = now.rect.bottomRight),
                                topLeft = now.rect.topLeft + Offset(stroke / 2f, stroke / 2f),
                                size = Size(now.rect.width - stroke, now.rect.height - stroke),
                                cornerRadius = CornerRadius((now.corner - stroke / 2f).coerceAtLeast(0f)),
                                style = Stroke(stroke),
                            )
                        }
                    }
                    // A tap on the menu's own edge (not on a line) is not a tap outside it.
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                LiquidMenuRows(
                    progress = { grow.value },
                    // Material's menu: 8dp above and below the lines, as wide as its widest line, scrolls when too tall.
                    modifier = Modifier.padding(vertical = 8.dp).width(IntrinsicSize.Max).verticalScroll(rememberScrollState()),
                    content = content,
                )
            }
        }
    }
}

/**
 * The menu's lines, one below the other like a Column. Each line fades in and settles a moment behind the one above
 * as the panel opens ([progress]), read where the lines are placed, so it never composes them again.
 */
@Composable
private fun LiquidMenuRows(progress: () -> Float, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val rows = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val width = constraints.constrainWidth(rows.maxOfOrNull { it.width } ?: 0)
        val height = constraints.constrainHeight(rows.sumOf { it.height })
        val slide = 7.dp.toPx()
        layout(width, height) {
            var y = 0
            rows.forEachIndexed { index, row ->
                row.placeRelativeWithLayer(0, y) {
                    val show = liquidMenuRowShow(progress(), index)
                    alpha = show
                    translationY = (show - 1f) * slide
                }
                y += row.height
            }
        }
    }
}
