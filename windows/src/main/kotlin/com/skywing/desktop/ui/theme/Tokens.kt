package com.skywing.desktop.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.SystemFont
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sun.jna.Native
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary

/**
 * The colours of one theme (plan 6.2, Tokens board): flat layers stacked by tone with one 1 px edge, one accent for
 * selection, focus and progress, and status colours for status chips only.
 */
@Immutable
internal data class SkyColors(
    /** The window background. */
    val base: Color,
    /** The rail and the top bar. */
    val layer1: Color,
    /** Cards and panels. */
    val layer2: Color,
    /** Menus, dialogs, and hover on layer 2. */
    val layer3: Color,
    /** Standard buttons and the unselected track of a switch. */
    val control: Color,
    /** The 1 px edge: white 8 % on dark themes, black 8 % on light ones. */
    val stroke: Color,
    val text: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    val accent: Color,
    val onAccent: Color,
    /** The accent at 16 %, for selected rows. */
    val accentSubtle: Color,
    /** The 2 dp focus ring: the accent, as on the Tokens board (M3 design brief, A6). */
    val focus: Color,
    val danger: Color,
    val success: Color,
    val warning: Color,
    /** Over video: black 55 %. */
    val scrim: Color,
    val light: Boolean,
)

/**
 * One theme from its ladders (next build Part 3, boards 1 and 2): every layer and text colour is a step of the theme's
 * grey ladder, the accent a step of its accent ladder. Dark and light themes share their status colours; the stroke
 * is white 8 % on dark themes and black 8 % on light ones.
 */
private fun palette(
    light: Boolean,
    base: Long, layer1: Long, layer2: Long, layer3: Long, control: Long,
    text: Long, textSecondary: Long, textDisabled: Long,
    accent: Long, onAccent: Long,
): SkyColors {
    val accentColor = Color(accent)
    return SkyColors(
        base = Color(base), layer1 = Color(layer1), layer2 = Color(layer2), layer3 = Color(layer3), control = Color(control),
        stroke = if (light) Color(0x14000000) else Color(0x14FFFFFF),
        text = Color(text), textSecondary = Color(textSecondary), textDisabled = Color(textDisabled),
        accent = accentColor, onAccent = Color(onAccent), accentSubtle = accentColor.copy(alpha = 0.16f), focus = accentColor,
        danger = if (light) Color(0xFFC32A28) else Color(0xFFF7726B),
        success = if (light) Color(0xFF167645) else Color(0xFF65C98C),
        warning = if (light) Color(0xFFA25C01) else Color(0xFFF4B352),
        scrim = Color(0x8C000000),
        light = light,
    )
}

/** The six themes. Their colours pass the readability test (ThemeContrastTest); keep it passing when changing one. */
internal object SkyPalettes {
    /** Quiet grey, the everyday dark. */
    val Graphite = palette(
        false, 0xFF0E1114, 0xFF13161A, 0xFF191C21, 0xFF212529, 0xFF292D32,
        0xFFEFF0F2, 0xFFB2B6BC, 0xFF6E7277, accent = 0xFF6EADFE, onAccent = 0xFF0D1014,
    )

    /** Deep evening blue with a soft periwinkle. */
    val Dusk = palette(
        false, 0xFF0D1220, 0xFF111727, 0xFF181E2E, 0xFF202637, 0xFF282F3F,
        0xFFEDF0F7, 0xFFB0B9CE, 0xFF6C7488, accent = 0xFFA5A8F8, onAccent = 0xFF0B1120,
    )

    /** Warm and dim, like a cinema. */
    val Ember = palette(
        false, 0xFF16100C, 0xFF1C1511, 0xFF231C17, 0xFF2B241F, 0xFF342C27,
        0xFFEDEAE8, 0xFFBCB2AC, 0xFF78706A, accent = 0xFFEFB05C, onAccent = 0xFF19120E,
    )

    /** Pure black for OLED screens, with a near-black rail. */
    val Ink = palette(
        false, 0xFF000000, 0xFF07080A, 0xFF0F1113, 0xFF171A1C, 0xFF212326,
        0xFFEAEBEC, 0xFFAEB1B5, 0xFF66696C, accent = 0xFF48CFC8, onAccent = 0xFF0B0D10,
    )

    /** Warm off-white for daylight. */
    val Paper = palette(
        true, 0xFFF3F2F1, 0xFFF8F8F6, 0xFFFEFDFC, 0xFFFFFFFF, 0xFFE7E6E4,
        0xFF201E1A, 0xFF5D5A56, 0xFF979590, accent = 0xFF2466C3, onAccent = 0xFFFFFFFF,
    )

    /** Soft grey-blue light, dimmer than Paper. */
    val Mist = palette(
        true, 0xFFE0E3E7, 0xFFE7EAEC, 0xFFEFF1F4, 0xFFF4F7F9, 0xFFD5DADE,
        0xFF1B2127, 0xFF50585E, 0xFF858D94, accent = 0xFF6250B2, onAccent = 0xFFFFFFFF,
    )
}

/** The 4 dp grid (plan 6.2, Tokens board). */
internal object SkySpace {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val x3 = 40.dp
    val x4 = 48.dp
}

/** Radius 8 for controls, 12 for cards, 16 for panels and dialogs. */
internal object SkyRadius {
    val control = 8.dp
    val card = 12.dp
    val panel = 16.dp

    /**
     * The corner of something that sits inside a box with [gap] around it (a highlight, a chip, a picture), so the two
     * curves run side by side; never under 4 dp (small batch polish, owner 2026-12-01: "match the radius everywhere …
     * it should be one radius shape everywhere"). With a gap wider than 8 dp the inner thing takes its own size.
     */
    fun inner(outer: Dp, gap: Dp): Dp = maxOf(outer - gap, 4.dp)
}

/** Thin lines (progress, scroll bars) and the small lines of a picture: round ends, half their thickness. */
internal val LineShape: Shape = RoundedCornerShape(percent = 50)

/**
 * Motion (plan 6.1): 120 ms for small state changes, 200 ms standard, 250 ms for pages, never over 300 ms. With
 * Windows' "Animation effects" off, every motion becomes instant.
 */
internal object SkyMotion {
    const val FAST_MS = 120
    const val NORMAL_MS = 200
    const val PAGE_MS = 250

    /** False when Windows' "Animation effects" is off; read once, at first use. */
    val animations: Boolean by lazy { WindowsAnimation.enabled() ?: true }

    fun <T> fast(): FiniteAnimationSpec<T> = spec(FAST_MS)
    fun <T> normal(): FiniteAnimationSpec<T> = spec(NORMAL_MS)
    fun <T> page(): FiniteAnimationSpec<T> = spec(PAGE_MS)

    private fun <T> spec(ms: Int): FiniteAnimationSpec<T> = if (animations) tween(ms, easing = FastOutSlowInEasing) else snap()
}

/** Windows' "Animation effects" setting (SPI_GETCLIENTAREAANIMATION); only read, never changed. */
private object WindowsAnimation {
    private interface User32 : StdCallLibrary {
        fun SystemParametersInfoW(action: Int, param: Int, value: IntByReference, winIni: Int): Boolean
    }

    private const val SPI_GETCLIENTAREAANIMATION = 0x1042

    fun enabled(): Boolean? = runCatching {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
        val user32 = Native.load("user32", User32::class.java)
        val value = IntByReference()
        if (user32.SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, value, 0)) value.value != 0 else null
    }.getOrNull()
}

/** Segoe UI Variable, Windows 11's interface font; Windows 10 falls back to the default font. */
@OptIn(ExperimentalTextApi::class)
internal val SegoeVariable: FontFamily = FontFamily(
    SystemFont("Segoe UI Variable Text", FontWeight.Normal),
    SystemFont("Segoe UI Variable Text", FontWeight.Medium),
    SystemFont("Segoe UI Variable Text", FontWeight.SemiBold),
    SystemFont("Segoe UI Variable Text", FontWeight.Bold),
)

/** The names on actor cards: Cambria, a Windows font with no file of our own; Compose uses its default font when it is missing. */
@OptIn(ExperimentalTextApi::class)
internal val SerifNames: FontFamily = FontFamily(SystemFont("Cambria"))

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = SegoeVariable, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

/**
 * The type ramp of the Tokens board (Display 28/600, Title 20/600, Subtitle 16/600, Body 14/400, Caption 12/400, Touch
 * body 16/400), put under Material's names so every Text picks it up.
 */
internal val SkyTypography = Typography(
    displaySmall = style(28, 36, FontWeight.SemiBold),
    headlineSmall = style(28, 36, FontWeight.SemiBold),
    titleLarge = style(20, 28, FontWeight.SemiBold),
    titleMedium = style(16, 22, FontWeight.SemiBold),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 22),
    bodyMedium = style(14, 20),
    bodySmall = style(12, 16),
    labelLarge = style(14, 20, FontWeight.Medium),
    labelMedium = style(12, 16, FontWeight.Medium),
    labelSmall = style(11, 14, FontWeight.Medium),
)
