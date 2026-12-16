package com.deepak.videolibrary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deepak.videolibrary.R

/** A copied, tinted or solid look keeps its design. */
enum class StudioStyle { LAGOON_GLASS, REDLINE, SUGAR_POP, NIGHTWAVE, FIESTA }

private fun colours(vararg rgb: Long) = rgb.map { Color(it or 0xFF000000L) }

// Saturated fills for art, highlights, folder tabs and badges. Pair each with studioInk().
private val lagoon = colours(0x71EFFD, 0x719EFF, 0x9CF5D8, 0xD4B9FF)
private val print = colours(0xD71B2B, 0xFFCF36, 0xFFFAEC, 0x27739A)
private val sugar = colours(0xFF9CC5, 0xAD9BFF, 0x8AE2CC, 0xFFC360, 0xFFDE52)
private val wave = colours(0xD4FF46, 0xB194FF, 0xFF88C7, 0x77E4FF)
private val fiesta = colours(0x19E4CD, 0xFF644D, 0xFFB43F, 0x294CE5, 0xFF83C1)

fun LibraryTheme.studioColor(index: Int): Color {
    val palette = when (studio) {
        StudioStyle.LAGOON_GLASS -> lagoon
        StudioStyle.REDLINE -> print
        StudioStyle.SUGAR_POP -> sugar
        StudioStyle.NIGHTWAVE -> wave
        StudioStyle.FIESTA -> fiesta
        null -> return accent
    }
    return palette[Math.floorMod(index, palette.size)]
}

fun studioInk(fill: Color): Color = onAccentFor(fill)

private data class Paints(
    val page: Long, val end: Long, val sheet: Long, val tile: Long,
    val text: Long, val muted: Long, val primary: Long,
)

private fun studioFamily(
    style: StudioStyle, key: String, title: String, description: String, day: Paints, night: Paints,
): ThemeFamily {
    fun look(light: Boolean, paint: Paints): LibraryTheme {
        val (base, end, sheet, tile, ink, secondary, accent) = paint
        fun rgb(v: Long) = Color(v or 0xFF000000L)
        val liquid = style == StudioStyle.LAGOON_GLASS
        val rim = when (style) {
            StudioStyle.REDLINE -> rgb(ink)
            StudioStyle.FIESTA -> rgb(accent)
            StudioStyle.NIGHTWAVE -> Color(0xFFAB93FF)
            else -> Color.White
        }
        val start = rgb(base)
        val stop = rgb(end)
        val look = LibraryTheme(
            id = key + if (light) "_DAY" else "_NIGHT", label = title + if (light) " Day" else " Night",
            studio = style, light = light, glass = true, liquid = liquid, lens = liquid, droplet = liquid,
            wallpaper = listOf(start, stop, start), background = start, surface = rgb(sheet),
            card = rgb(tile), menu = rgb(sheet), glassFallback = rgb(sheet),
            glassTint = rgb(sheet).copy(alpha = if (liquid) 0.64f else 0.90f),
            panelFill = rgb(tile).copy(alpha = if (liquid) 0.76f else 1f),
            rim = rim, rimStrength = if (liquid) 1.14f else 0.68f,
            ink = rgb(ink), inkSecondary = rgb(secondary), accent = rgb(accent),
            accentFill = if (liquid) rgb(accent).copy(alpha = if (light) 0.16f else 0.21f) else null,
            lensTintAlpha = if (liquid) (if (light) 0.68f else 0.50f) else LENS_TINT_ALPHA,
            lensBlur = if (liquid) 2.75.dp else androidx.compose.ui.unit.Dp.Unspecified,
            lensSaturation = if (liquid) 1.45f else 1f, blurRadius = if (liquid) 14.dp else 10.dp,
        )
        val alpha = if (light) 0.19f else 0.16f
        fun glow(x: Float, y: Float, i: Int, opacity: Float = alpha) =
            WallpaperGlow(x, y, 0.59f, look.studioColor(i).copy(alpha = opacity))
        return look.copy(glows = when (style) {
            StudioStyle.LAGOON_GLASS -> listOf(glow(0.85f, 0.02f, 0), glow(0f, 0.9f, 1, 0.1f))
            StudioStyle.REDLINE -> emptyList()
            StudioStyle.SUGAR_POP -> listOf(glow(0.93f, 0f, 0, alpha * 1.5f), glow(0f, 0.14f, 4), glow(0.7f, 1f, 1))
            StudioStyle.NIGHTWAVE -> listOf(glow(0.94f, 0.1f, 1, alpha * 1.25f), glow(0f, 0.28f, 2, 0.12f))
            StudioStyle.FIESTA -> listOf(glow(1f, 0f, 0), glow(0f, 0.65f, 2), glow(0.9f, 0.93f, 1, 0.11f))
        })
    }
    return ThemeFamily(key, title, description, look(true, day), look(false, night))
}

// Keep the original eight keys and all saved IDs intact. The new themes never use the existing PRISM key.
internal fun studioFamilies() = listOf(
    studioFamily(StudioStyle.LAGOON_GLASS, "LAGOON_GLASS", "Lagoon Glass",
        "A floating water lens, cool cyan highlights and a compact resume control",
        Paints(0xE8F7FF, 0xD8F3F6, 0xF5FCFF, 0xF7FFFF, 0x082338, 0x314F62, 0x005F73),
        Paints(0x031321, 0x082137, 0x0A2133, 0x112D42, 0xF3FDFF, 0xB4CFDD, 0x79F0FF)),
    studioFamily(StudioStyle.REDLINE, "REDLINE", "Redline",
        "Condensed type, ink outlines, punchy red labels and a paper grid",
        Paints(0xF2EBDD, 0xF8F2E7, 0xFFF9EE, 0xFFFAF0, 0x1D1711, 0x605348, 0xBC1423),
        Paints(0x1B1615, 0x241916, 0x271E1B, 0x362520, 0xFFF5DC, 0xE0C9B1, 0xFF8C81)),
    studioFamily(StudioStyle.SUGAR_POP, "SUGAR_POP", "Sugar Pop",
        "A soft peach backdrop, rounded lettering and colourful folder pockets",
        Paints(0xFFF0DF, 0xFFF6EF, 0xFFFBF9, 0xFFF8FE, 0x301842, 0x65455F, 0x92216A),
        Paints(0x20142E, 0x2A1939, 0x322041, 0x422953, 0xFFF4FF, 0xE5CFE9, 0xFFACD6)),
    studioFamily(StudioStyle.NIGHTWAVE, "NIGHTWAVE", "Nightwave",
        "A poster stage with violet light and electric lime highlights",
        Paints(0xF0EBFF, 0xE9E8FE, 0xFAF9FF, 0xF8F7FF, 0x211235, 0x51446B, 0x5522AD),
        Paints(0x100E18, 0x211436, 0x191522, 0x282039, 0xFFFFFF, 0xD9CEED, 0xD4FF46)),
    studioFamily(StudioStyle.FIESTA, "FIESTA", "Fiesta",
        "Tropical ticket stubs, bright colour blocks and a playful spring",
        Paints(0xE2FFF9, 0xFFF4D8, 0xFFFFFA, 0xFFFAEF, 0x101E43, 0x364562, 0x1B37B5),
        Paints(0x071633, 0x102452, 0x0C2347, 0x172E58, 0xF7FAFF, 0xBDDAFB, 0x59F1D6)),
)

internal fun StudioStyle.corners() = when (this) {
    StudioStyle.LAGOON_GLASS -> 22
    StudioStyle.REDLINE -> 2
    StudioStyle.SUGAR_POP -> 25
    StudioStyle.NIGHTWAVE -> 15
    StudioStyle.FIESTA -> 19
}

internal fun StudioStyle.shapes(): Shapes {
    val r = corners()
    return Shapes(
        extraSmall = RoundedCornerShape((r / 3).dp), small = RoundedCornerShape((r / 2).dp),
        medium = RoundedCornerShape(r.dp), large = RoundedCornerShape((r * 1.25f).dp),
        extraLarge = RoundedCornerShape((r * 1.5f).dp),
    )
}

internal fun LibraryTheme.studioScheme(base: ColorScheme): ColorScheme {
    if (studio == null) return base
    val pick = lerp(surface, accent, if (light) 0.12f else 0.20f)
    return base.copy(
        primary = accent, onPrimary = studioInk(accent), primaryContainer = pick, onPrimaryContainer = ink,
        secondary = ink, onSecondary = studioInk(ink),
        secondaryContainer = lerp(card, studioColor(1), 0.12f), onSecondaryContainer = ink,
        tertiary = accent, onTertiary = studioInk(accent),
        tertiaryContainer = lerp(card, studioColor(2), 0.12f), onTertiaryContainer = ink,
        surfaceDim = lerp(surface, Color.Black, 0.05f), surfaceBright = lerp(surface, Color.White, 0.06f),
        surfaceContainerLowest = menu, surfaceContainerLow = menu,
        surfaceContainer = lerp(menu, accent, 0.04f), surfaceContainerHigh = lerp(menu, accent, 0.07f),
        surfaceContainerHighest = lerp(menu, accent, 0.11f),
        outline = ink.copy(alpha = 0.60f), outlineVariant = ink.copy(alpha = if (studio == StudioStyle.REDLINE) 0.75f else 0.21f),
        inversePrimary = if (light) Color.White else Color.Black,
    )
}

/** Keep a legible body face for long file names. Only large titles use condensed and wide faces. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal fun StudioStyle.typography(): Typography {
    fun variable(id: Int) = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
            Font(id, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
        },
    )
    val body = when (this) {
        StudioStyle.LAGOON_GLASS -> variable(R.font.sky_inter)
        StudioStyle.NIGHTWAVE -> variable(R.font.sky_spacegrotesk)
        else -> variable(R.font.sky_dmsans)
    }
    val display = when (this) {
        StudioStyle.LAGOON_GLASS -> body
        StudioStyle.REDLINE -> FontFamily(Font(R.font.sky_anton))
        StudioStyle.SUGAR_POP -> variable(R.font.sky_fredoka)
        StudioStyle.NIGHTWAVE -> variable(R.font.sky_unbounded)
        StudioStyle.FIESTA -> variable(R.font.sky_bricolagegrotesque)
    }
    fun title(size: Int, line: Int) = TextStyle(
        fontFamily = display, fontWeight = if (this == StudioStyle.REDLINE) FontWeight.Normal else FontWeight.Bold,
        fontSize = (if (this == StudioStyle.NIGHTWAVE) size - 2 else size).sp,
        lineHeight = line.sp, letterSpacing = (-0.45).sp,
    )
    fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = body, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)
    return Typography(
        displayLarge = title(50, 62), displayMedium = title(44, 54), displaySmall = title(36, 46),
        headlineLarge = title(32, 40), headlineMedium = title(28, 36), headlineSmall = title(25, 32),
        titleLarge = title(22, 29), titleMedium = type(16, 23, FontWeight.Bold), titleSmall = type(14, 20, FontWeight.SemiBold),
        bodyLarge = type(16, 24), bodyMedium = type(14, 21), bodySmall = type(12, 18),
        labelLarge = type(14, 20, FontWeight.SemiBold), labelMedium = type(12, 16, FontWeight.SemiBold),
        labelSmall = type(11, 15, FontWeight.SemiBold),
    )
}

@Composable
fun Modifier.studioPanel(index: Int = 0): Modifier {
    val theme = LocalLibraryTheme.current
    val style = theme.studio ?: return this
    val shape = RoundedCornerShape(style.corners().dp)
    val print = style == StudioStyle.REDLINE
    val fill = when {
        theme.reduceTransparency -> theme.menu
        print -> theme.card
        style == StudioStyle.LAGOON_GLASS -> theme.panelFill ?: theme.card
        else -> lerp(theme.card, theme.studioColor(index), if (style == StudioStyle.NIGHTWAVE) 0.06f else 0.13f)
    }
    val edge = if (print) theme.ink else theme.rim.copy(alpha = if (theme.light) 0.40f else 0.23f)
    val base = if (print) drawBehind {
        drawRect(theme.ink, topLeft = Offset(3.dp.toPx(), 3.dp.toPx()), size = size)
    } else this
    return base.clip(shape).background(fill).border(if (print) 2.dp else 1.dp, edge, shape)
}

internal fun DrawScope.studioMotif(theme: LibraryTheme) {
    if (size.minDimension <= 0f) return
    when (theme.studio) {
        StudioStyle.REDLINE -> {
            val step = 26.dp.toPx()
            val line = theme.ink.copy(alpha = 0.048f)
            for (n in 0..(size.width / step).toInt()) drawLine(line, Offset(n * step, 0f), Offset(n * step, size.height))
            for (n in 0..(size.height / step).toInt()) drawLine(line, Offset(0f, n * step), Offset(size.width, n * step))
        }
        StudioStyle.FIESTA -> {
            val r = size.minDimension * 0.42f
            val at = Offset(size.width, 0f)
            for (i in 0..2) drawCircle(theme.studioColor(i).copy(alpha = 0.11f), r * (1f - i * 0.24f), at, style = Stroke(r * 0.18f))
        }
        StudioStyle.NIGHTWAVE -> drawCircle(theme.studioColor(1).copy(alpha = 0.12f), size.width * 0.73f, Offset(0f, size.height * 0.1f), style = Stroke(1.dp.toPx()))
        else -> Unit
    }
}
