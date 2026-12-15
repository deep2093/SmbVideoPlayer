package com.deepak.videolibrary.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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

/** The veil on round buttons and pills right now. */
@Composable
internal fun playerVeil(): Color = if (LocalLibraryTheme.current.clear) PLAYER_CLEAR_VEIL else PLAYER_GLASS_VEIL

/** The veil on menus and panels right now. */
@Composable
internal fun playerPanelVeil(): Color = if (LocalLibraryTheme.current.clear) PLAYER_CLEAR_PANEL_VEIL else PLAYER_PANEL_VEIL

/** The soft light across the glass, top to bottom (the mockup's 168 degree gradient). */
private val PLAYER_GLASS_LIGHT = Brush.verticalGradient(
    0f to Color(0x21FFFFFF), 0.5f to Color(0x08FFFFFF), 1f to Color(0x15FFFFFF),
)

/** The fine bright rim, from the top-left corner round to the bottom-right (the mockup's, at its 0.8 shine). */
private val PLAYER_GLASS_RIM = Brush.linearGradient(
    0f to Color(0xBEFFFFFF), 0.12f to Color(0x73FFFFFF), 0.33f to Color(0x2DFFFFFF),
    0.66f to Color(0x21FFFFFF), 0.9f to Color(0x81FFFFFF), 1f to Color(0xCCFFFFFF),
)

/** Whether the player's controls are glass in [theme]: only in Cinema Glass, and only while "Glass effect" is on. */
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
 * Glass for a round button or a pill over the video: veil, light, rim, and it lights up under the finger. Unchanged
 * unless [playerGlassOn]. [inset]: how far the glass lies inside the bounds (see [InsetShape]).
 *
 * Touches: the glass is clipped to its shape, and the light under the finger watches touches inside that shape (it
 * never takes one). So give it the same shape and size as the button's own clip, as every caller does: then the same
 * touches reach the button, and the video behind it, as without the glass. [lit] false (a button that is switched off)
 * leaves the light and its watching out.
 */
@Composable
fun Modifier.playerGlass(shape: Shape, inset: Dp = 0.dp, lit: Boolean = true): Modifier {
    if (!playerGlassOn()) return this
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

/**
 * A menu or panel over the video: filled with [solid] as it always was, or in Cinema Glass a thick dark veil with the
 * glass's light and rim. Nothing is clipped, so what is inside is laid out, scrolled and drawn as before.
 */
@Composable
fun Modifier.playerGlassPanel(shape: Shape, solid: Color): Modifier =
    if (!playerGlassOn()) {
        background(solid, shape)
    } else {
        background(playerPanelVeil(), shape).background(PLAYER_GLASS_LIGHT, shape).border(1.dp, PLAYER_GLASS_RIM, shape)
    }

/** The panel colour of a Material dialog opened from the player: its own, or the glass veil in Cinema Glass. */
@Composable
fun playerDialogColor(): Color = if (playerGlassOn()) playerPanelVeil() else AlertDialogDefaults.containerColor

/** The rim as a Material button's own border (the locked screen's Unlock button). */
internal fun playerGlassStroke(): BorderStroke = BorderStroke(1.dp, PLAYER_GLASS_RIM)

/** On such a dialog: the glass's rim round its panel. Nothing in the other themes. */
@Composable
fun Modifier.playerDialogRim(): Modifier =
    if (playerGlassOn()) border(1.dp, PLAYER_GLASS_RIM, AlertDialogDefaults.shape) else this
