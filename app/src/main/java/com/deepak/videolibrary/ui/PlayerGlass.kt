package com.deepak.videolibrary.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.translate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/*
 * Cinema Glass in the player (owner, 2026-12-15): the buttons, pills and menus over the video are glass. The video
 * picture is never blurred, tinted or recorded, so this glass is only painted on top of it: a dark see-through veil, a
 * soft light from the top, a fine bright rim, and a pool of light under the finger. The six earlier themes, and Cinema
 * Glass with "Glass effect" off, keep the player they had: everything here then leaves the player as it was.
 */

/**
 * Round buttons and pills: the mockup's player veil (rgb 8 10 14). The mockup also blurs and darkens the picture behind
 * it a little; that is not allowed here, so the veil itself is that much thicker.
 */
internal val PLAYER_GLASS_VEIL = Color(0x80080A0E)

/** Menus and panels with words on them: thicker, so the words read over a bright, busy picture with no blur behind them. */
internal val PLAYER_PANEL_VEIL = Color(0xCC121318)

/** With the experiment "Clear glass": the veils thinned, so a button is its rim and its light. Panels keep enough for their words. */
internal val PLAYER_CLEAR_VEIL = Color(0x1F080A0E)
internal val PLAYER_CLEAR_PANEL_VEIL = Color(0x80121318)

/** A dark, high contrast palette for both day and night on a moving picture. */
internal val LibraryTheme.playbackAccent: Color get() = when (studio) {
    StudioStyle.LAGOON_GLASS -> Color(0xFF79F0FF)
    StudioStyle.REDLINE -> Color(0xFFFF8C81)
    StudioStyle.SUGAR_POP -> Color(0xFFFFDE52)
    StudioStyle.NIGHTWAVE -> Color(0xFFD4FF46)
    StudioStyle.FIESTA -> Color(0xFF59F1D6)
    null -> Color.White
}

internal val LibraryTheme.playbackPanel: Color get() = when (studio) {
    StudioStyle.LAGOON_GLASS -> Color(0xFF061A2B)
    StudioStyle.REDLINE -> Color(0xFF271E1B)
    StudioStyle.SUGAR_POP -> Color(0xFF311C43)
    StudioStyle.NIGHTWAVE -> Color(0xFF191522)
    StudioStyle.FIESTA -> Color(0xFF0C2347)
    null -> Color(0xFF1A1A1E)
}

/** The veil on round buttons and pills right now. */
@Composable
internal fun playerVeil(): Color {
    val theme = LocalLibraryTheme.current
    return when {
        theme.studio == StudioStyle.LAGOON_GLASS -> theme.playbackPanel.copy(alpha = 0.70f)
        theme.clear -> PLAYER_CLEAR_VEIL
        else -> PLAYER_GLASS_VEIL
    }
}

/** The veil on menus and panels right now. */
@Composable
internal fun playerPanelVeil(): Color {
    val theme = LocalLibraryTheme.current
    return when {
        theme.studio == StudioStyle.LAGOON_GLASS -> theme.playbackPanel.copy(alpha = 0.85f)
        theme.clear -> PLAYER_CLEAR_PANEL_VEIL
        else -> PLAYER_PANEL_VEIL
    }
}

/** The soft light across the glass, top to bottom (the mockup's 168 degree gradient). */
private val PLAYER_GLASS_LIGHT = Brush.verticalGradient(
    0f to Color(0x21FFFFFF), 0.5f to Color(0x08FFFFFF), 1f to Color(0x15FFFFFF),
)

/** The fine bright rim, from the top-left corner round to the bottom-right (the mockup's, at its 0.8 shine). */
private val PLAYER_GLASS_RIM = Brush.linearGradient(
    0f to Color(0xBEFFFFFF), 0.12f to Color(0x73FFFFFF), 0.33f to Color(0x2DFFFFFF),
    0.66f to Color(0x21FFFFFF), 0.9f to Color(0x81FFFFFF), 1f to Color(0xCCFFFFFF),
)

/** Whether the player's controls are glass in [theme]: in a liquid theme while "Glass effect" is on. */
internal fun playerGlassOn(theme: LibraryTheme, settings: GlassSettings): Boolean =
    theme.liquid && settings.glassOn && !theme.reduceTransparency

/** Whether the player's controls are glass right now. */
@Composable
fun playerGlassOn(): Boolean = playerGlassOn(LocalLibraryTheme.current, LocalGlassSettings.current)

/**
 * [shape], [inset] inside the bounds on every side. An icon button's round face (40dp) is smaller than its touch area
 * (48dp): the glass is the size of the face, where the button's own clip and ripple already are.
 */
private data class InsetShape(val shape: Shape, val inset: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val px = with(density) { inset.toPx() }
        val inner = Size((size.width - 2 * px).coerceAtLeast(0f), (size.height - 2 * px).coerceAtLeast(0f))
        val offset = Offset(px, px)
        return when (val outline = shape.createOutline(inner, layoutDirection, density)) {
            is Outline.Rectangle -> Outline.Rectangle(outline.rect.translate(offset))
            is Outline.Rounded -> Outline.Rounded(outline.roundRect.translate(offset))
            is Outline.Generic -> Outline.Generic(Path().apply { addPath(outline.path, offset) })
        }
    }
}

/** The rim, drawn over what is on the glass, as a 1dp line just inside the edge of [shape]. */
private fun Modifier.playerGlassRim(shape: Shape, inset: Dp): Modifier = drawWithCache {
    val line = Stroke(1.dp.toPx())
    // Half a line further in, so the whole line lies inside the edge.
    val outline = InsetShape(shape, inset + 0.5.dp).createOutline(size, layoutDirection, this)
    onDrawWithContent {
        drawContent()
        drawOutline(outline, PLAYER_GLASS_RIM, style = line)
    }
}

/**
 * A round control over the video. Studio themes use a dark button with a themed fill when glass is off. [inset]: how far the glass lies inside the bounds (see [InsetShape]).
 *
 * Touches: the glass is clipped to its shape, and the light under the finger watches touches inside that shape (it
 * never takes one). So give it the same shape and size as the button's own clip, as every caller does: then the same
 * touches reach the button, and the video behind it, as without the glass. [lit] false (a button that is switched off)
 * leaves the light and its watching out.
 */
@Composable
fun Modifier.playerGlass(shape: Shape, inset: Dp = 0.dp, lit: Boolean = true): Modifier {
    if (!playerGlassOn()) {
        val theme = LocalLibraryTheme.current
        if (theme.studio == null) return this
        val face = if (inset > 0.dp) InsetShape(shape, inset) else shape
        return background(theme.playbackPanel, face)
    }
    return this
        // The light under the finger is a wide pool: this keeps it inside the button. It is a real clip and not only
        // a drawn one on purpose: the light then watches touches only on the button's face, so a touch beside the face
        // goes where it goes without the glass (PlayerGlassTest.glassDoesNotChangeWhoGetsATap).
        .clip(if (inset > 0.dp) InsetShape(shape, inset) else shape)
        .background(playerVeil())
        .background(PLAYER_GLASS_LIGHT)
        .then(if (lit) Modifier.touchLight() else Modifier)
        .playerGlassRim(shape, inset)
}

/** Paint only the overlay, leaving the video surface and its colours untouched. */
@Composable
fun Modifier.playerGlassPanel(shape: Shape, solid: Color): Modifier {
    val theme = LocalLibraryTheme.current
    val panel = theme.studio?.let { RoundedCornerShape(it.corners().dp) } ?: shape
    return when {
        playerGlassOn() -> studioEnter(Unit).background(playerPanelVeil(), panel)
            .background(PLAYER_GLASS_LIGHT, panel).border(1.dp, PLAYER_GLASS_RIM, panel)
        theme.studio != null -> studioEnter(Unit).background(theme.playbackPanel, panel).playerEdge(theme, panel)
        else -> background(solid, shape)
    }
}

private fun Modifier.playerEdge(theme: LibraryTheme, shape: Shape): Modifier {
    val print = theme.studio == StudioStyle.REDLINE
    return border(if (print) 2.dp else 1.dp, theme.playbackAccent.copy(alpha = if (print) 1f else 0.50f), shape)
}

/** Small, temporary readouts for speed, zoom and frame rate. */
@Composable
internal fun Modifier.playerReadout(fallback: Color, corners: Dp): Modifier {
    val theme = LocalLibraryTheme.current
    val style = theme.studio ?: return background(fallback, RoundedCornerShape(corners))
    val shape = RoundedCornerShape(minOf(style.corners().dp, corners))
    return background(theme.playbackPanel, shape).playerEdge(theme, shape)
}

@Composable
fun playerDialogColor(): Color = when {
    playerGlassOn() -> playerPanelVeil()
    LocalLibraryTheme.current.studio != null -> LocalLibraryTheme.current.playbackPanel
    else -> AlertDialogDefaults.containerColor
}

/** The rim as a Material button's own border (the locked screen's Unlock button). */
internal fun playerGlassStroke(): BorderStroke = BorderStroke(1.dp, PLAYER_GLASS_RIM)

@Composable
fun Modifier.playerDialogRim(): Modifier {
    val theme = LocalLibraryTheme.current
    return when {
        playerGlassOn() -> studioEnter(Unit).border(1.dp, PLAYER_GLASS_RIM, AlertDialogDefaults.shape)
        theme.studio != null -> studioEnter(Unit).playerEdge(theme, AlertDialogDefaults.shape)
        else -> this
    }
}
