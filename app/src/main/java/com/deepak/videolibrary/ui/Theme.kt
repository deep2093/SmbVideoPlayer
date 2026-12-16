package com.deepak.videolibrary.ui

import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.R

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/** A soft radial light painted on a glass theme's wallpaper (positions and radius are fractions of the screen). */
data class WallpaperGlow(val x: Float, val y: Float, val radius: Float, val color: Color)

data class LibraryTheme(
    val id: String,
    val label: String,
    val background: Color,
    val surface: Color,
    val card: Color,
    val accent: Color,
    val glass: Boolean = false,
    /** Glass themes: wallpaper gradient (top-left to bottom-right) and its glows. */
    val wallpaper: List<Color> = emptyList(),
    val glows: List<WallpaperGlow> = emptyList(),
    /** Glass themes: tint laid over the blurred content behind floating bars, and the opaque menu colour. */
    val glassTint: Color = Color.Transparent,
    val menu: Color = Color.Unspecified,
    /** Light themes use dark text and a light colour scheme. */
    val light: Boolean = false,
    /** Adaptive themes: the wallpaper takes its colours from the covers on screen. */
    val adaptive: AdaptiveStyle? = null,
    /** The phone's own wallpaper shows through the app (with a veil for readable text). */
    val showsWallpaper: Boolean = false,
    val reduceTransparency: Boolean = false,
    // ---- Pixallery glass (ported 4 Nov 2026) ----
    /** One line under the theme's name in Settings. */
    val description: String = "",
    /** Fine specular edge on glass, and how strong it is (1 = usual). */
    val rim: Color = Color.White,
    val rimStrength: Float = 1f,
    /** Bars when there is nothing to blur or the glass effect is off. */
    val glassFallback: Color = Color.Unspecified,
    /** How strongly floating bars blur what scrolls under them (times the Blur slider). */
    val blurRadius: Dp = 12.dp,
    /** Frosted selection: a see-through white film instead of a solid accent fill on selected pills and buttons. */
    val accentFill: Color? = null,
    /** Frosted panels and cards: a see-through film instead of a solid card colour. */
    val panelFill: Color? = null,
    /** Text and icons on glass, and the softer secondary ink. */
    val ink: Color = Color.White,
    val inkSecondary: Color = Color(0xD9FFFFFF),
    /** Minimal layout (Calm): no card fills or shadows; settings and lists are flat rows with hairline dividers. */
    val flat: Boolean = false,
    /** One UI style (Onyx): black page, raised rounded groups without outlines, colourful round icons in Settings. */
    val grouped: Boolean = false,
    // ---- Pixallery's themes (ported 2026-12-15) ----
    /** Main buttons' fill where the theme has its own (Clear Glass: iOS blue); null: the usual rule. */
    val prominent: Color? = null,
    /** A faint band of colour across the page, like the sheen on a pearl (Pearl), three colours side to side. */
    val lustre: List<Color>? = null,
    /** Liquid Glass and Clear Glass: bars bend what's behind them at their edges (Android 13+), as well as blurring it. */
    val lens: Boolean = false,
    /** Glass set to Tinted: the bars carry a thick frost (see [glassLook]). */
    val tinted: Boolean = false,
    // ---- Cinema Glass (owner, 2026-12-15) ----
    /**
     * Liquid glass: the bottom bar's chosen-tab film slides on a spring and follows a finger dragged across the bar,
     * and floating glass lights up where it is touched.
     */
    val liquid: Boolean = false,
    /** How much of the theme's tint lies over a lens bar in Clear (see [lensTint]). */
    val lensTintAlpha: Float = LENS_TINT_ALPHA,
    /** How much richer colours look through a lens bar (1 = as they are; Android 13+). */
    val lensSaturation: Float = 1f,
    /**
     * How much a lens bar softens what is behind it where the Blur slider starts, when that is less than the theme's
     * own blur (see [lensBlurAt]). Cinema Glass: a little, so covers stay recognisable through the glass (owner,
     * 2026-12-16: "like water droplet glossy but still viewable", not "white matte").
     */
    val lensBlur: Dp = Dp.Unspecified,
    /**
     * Cinema Droplet (owner, 2026-12-16: "make this seperate theme"): the bottom bar and its chosen tab are drawn as
     * one drop of water by a shader (Android 13+; see CinemaDroplet.kt). Only ever with [liquid].
     */
    val droplet: Boolean = false,
    /**
     * The experiment "Clear glass" (owner, 2026-12-16: "full trasnparent glass like water drop gloss not matt
     * everywherre"): every film of glass thinned to a trace and its blur all but gone, with the light a drop of water
     * carries on its rim in place of them (see [clearGlass] and glassGloss). Only ever with [liquid].
     */
    val clear: Boolean = false,
    val studio: StudioStyle? = null,
)

/** What a selected pill, button or tick is filled with: the frosted film where the theme has one, else the accent. */
val LibraryTheme.accentSurface: Color get() = accentFill ?: accent

/** One theme in its day and night looks (Pixallery, 18 Nov: "one theme can be switched to night and day"). */
data class ThemeFamily(val key: String, val label: String, val description: String, val day: LibraryTheme, val night: LibraryTheme)

/** Day or night: as the phone is set, or always one (Pixallery's three-way choice under the themes). */
enum class ThemeMode(val label: String) { SYSTEM("As the phone"), DAY("Day"), NIGHT("Night") }

private fun c(v: Long) = Color(v)

/**
 * A night look (Pixallery's `glass`): deep page, white words, clear see-through bars with a little frost tinted by the
 * theme's own [smoke], frosted panels and selection (a white film, not a colour).
 */
private fun night(
    id: String,
    label: String,
    wallpaper: List<Long>,
    glows: List<WallpaperGlow>,
    rim: Long,
    smoke: Long = 0x0C0D10,
    solid: Long = 0x1A1C22,
    adaptive: AdaptiveStyle? = null,
): LibraryTheme {
    val base = c(wallpaper.first())
    val fallback = c(0xE6000000 or solid)
    val opaque = fallback.compositeOver(base)
    return LibraryTheme(
        id = id, label = label, background = base, surface = opaque, card = c(0x1AFFFFFF), accent = Color.White,
        glass = true, wallpaper = wallpaper.map(::c), glows = glows, glassTint = c(0x73000000L or smoke), menu = opaque,
        light = false, adaptive = adaptive, rim = c(rim), rimStrength = 1.1f, glassFallback = fallback, blurRadius = 12.dp,
        accentFill = c(0x33FFFFFF), panelFill = c(0x1AFFFFFF), ink = Color.White, inkSecondary = Color.White,
    )
}

/**
 * A day look (Pixallery's `pale`): pale page and dark words; the bars' calm frost carries a hint of the theme's own
 * [frost] colour and is white enough for dark words over any cover; the chosen item is a soft shade of the words.
 */
private fun day(
    id: String,
    label: String,
    wallpaper: List<Long>,
    glows: List<WallpaperGlow>,
    rim: Long,
    ink: Long = 0xFF14171C,
    frost: Long = 0xF7F8FA,
    adaptive: AdaptiveStyle? = null,
): LibraryTheme {
    val base = c(wallpaper.first())
    val fallback = c(0xDB000000 or frost)
    val opaque = fallback.compositeOver(base)
    return LibraryTheme(
        id = id, label = label, background = base, surface = opaque, card = c(0x61FFFFFF), accent = c(ink),
        glass = true, wallpaper = wallpaper.map(::c), glows = glows, glassTint = c(0xB8000000 or frost), menu = opaque,
        light = true, adaptive = adaptive, rim = c(rim), rimStrength = 1.1f, glassFallback = fallback, blurRadius = 12.dp,
        accentFill = c(ink).copy(alpha = 0.10f), panelFill = c(0x61FFFFFF), ink = c(ink), inkSecondary = c(ink),
    )
}

private fun g(x: Float, y: Float, r: Float, color: Long) = WallpaperGlow(x, y, r, c(color))

/** Liquid Glass by day: clear droplets over a neutral light page (Pixallery's own iOS-style theme). */
private val LIQUID_GLASS_DAY = LibraryTheme(
    id = "LIQUID_GLASS_DAY", label = "Liquid Glass Day", background = c(0xFFF8F9FB), surface = c(0xFFEFF2F7), card = c(0x54FFFFFF),
    accent = c(0xFF171C24), glass = true, wallpaper = listOf(c(0xFFF8F9FB), c(0xFFEEF1F5), c(0xFFE6EAF0)),
    glassTint = c(0xA4F8FAFD), menu = c(0xFFEFF2F7), light = true, rim = Color.White, rimStrength = 0.75f,
    glassFallback = c(0xFFEFF2F7), blurRadius = 12.dp, accentFill = c(0x76FFFFFF), panelFill = c(0x54FFFFFF),
    ink = c(0xFF171C24), inkSecondary = c(0xFF20262F), lens = true,
)

/** Clear Glass by day: a copy of iOS 26's clear glass on white, iOS blue for what's chosen. */
private val CLEAR_GLASS_DAY = LIQUID_GLASS_DAY.copy(
    id = "CLEAR_GLASS_DAY", label = "Clear Glass Day", background = Color.White, surface = c(0xFFF2F2F7), card = c(0xB3FFFFFF),
    accent = c(0xFF007AFF), wallpaper = listOf(Color.White, c(0xFFF9F9FB), c(0xFFF2F2F7)), glassTint = c(0xA6FFFFFF),
    menu = c(0xFFF2F2F7), glassFallback = c(0xFFF2F2F7), accentFill = c(0xEBFFFFFF), panelFill = c(0xB3FFFFFF),
    ink = Color.Black, inkSecondary = c(0xFF242428), prominent = c(0xFF0068D6),
)

/**
 * Cinema Glass by night (owner, 2026-12-15: "go ahead with the new theme, name it Cinema Glass"), the approved mockup's
 * colours: a cinema's near-black with two faint lights at the top of the page, soft white words, blue for actions.
 * Liquid glass: the bar bends and enriches the covers behind it, lights up where touched, and its chosen tab's film
 * slides and follows a drag.
 */
private val CINEMA_GLASS_NIGHT = LibraryTheme(
    id = "CINEMA_GLASS_NIGHT", label = "Cinema Glass Night", background = c(0xFF0A0A0E), surface = c(0xFF1C1C22), card = c(0x19FFFFFF),
    accent = c(0xFF68B9FF), glass = true, wallpaper = listOf(c(0xFF0A0A0E), c(0xFF0A0A0E), c(0xFF0C0C11)),
    glows = listOf(g(0.68f, -0.02f, 0.42f, 0x77324560), g(0.15f, 0f, 0.38f, 0x5E532640)),
    glassTint = c(0x821D1D23), menu = c(0xFF1C1C22), light = false, rim = Color.White, rimStrength = 1.25f,
    glassFallback = c(0xFF2A2A30), blurRadius = 14.dp, accentFill = c(0x33FFFFFF), panelFill = c(0x19FFFFFF),
    ink = c(0xFFFAFAFC), inkSecondary = c(0xFFAEACB6), lens = true, liquid = true, lensTintAlpha = 0.22f, lensSaturation = 1.25f,
    lensBlur = 3.dp,
)

/** Cinema Glass by day: cool white with one pale blue light, dark words, a deeper blue for actions. */
private val CINEMA_GLASS_DAY = CINEMA_GLASS_NIGHT.copy(
    id = "CINEMA_GLASS_DAY", label = "Cinema Glass Day", light = true, background = c(0xFFF0F3FA), surface = c(0xFFF6F8FF), card = c(0xCBFFFFFF),
    accent = c(0xFF0063C6), wallpaper = listOf(c(0xFFF0F3FA), c(0xFFF0F3FA), c(0xFFEBEFF8)), glows = listOf(g(0.62f, -0.01f, 0.5f, 0xFFC6DCFF)),
    glassTint = c(0xAEF5F7FA), menu = c(0xFFF6F8FF), rimStrength = 1f, glassFallback = c(0xFFF6F8FF),
    accentFill = c(0xBAFFFFFF), panelFill = c(0xCBFFFFFF), ink = c(0xFF12151D), inkSecondary = c(0xFF525965), lensTintAlpha = 0.68f,
)

/**
 * Cinema Droplet (owner, 2026-12-16): Cinema Glass's colours and behaviour, with the bottom bar drawn as a drop of
 * water. A theme of its own, so the two can be compared side by side.
 */
private val CINEMA_DROPLET_NIGHT = CINEMA_GLASS_NIGHT.copy(id = "CINEMA_DROPLET_NIGHT", label = "Cinema Droplet Night", droplet = true, lensSaturation = 1.45f, lensTintAlpha = 0.5f)
private val CINEMA_DROPLET_DAY = CINEMA_GLASS_DAY.copy(id = "CINEMA_DROPLET_DAY", label = "Cinema Droplet Day", droplet = true, lensSaturation = 1.45f)

/**
 * Pixallery's themes (owner, 2026-12-15: "take all themes from pixallery", "remove aurora theme"): six families, each
 * a day and a night look, every one of them glass. Liquid Glass first, and for everyone who hasn't picked one.
 * Cinema Glass is the seventh and Cinema Droplet the eighth, added beside them: nothing about the six changed.
 */
val themeFamilies: List<ThemeFamily> = (listOf(
    ThemeFamily(
        "OCEAN", "Ocean", "Sky blue by day, a deep sea at night",
        day("OCEAN_DAY", "Ocean Day", listOf(0xFFD9ECFA, 0xFFE9F4FD, 0xFFCFE4F6),
            listOf(g(0.85f, 0.08f, 0.8f, 0x66FFD9A0), g(0.1f, 0.75f, 0.8f, 0x4D59C8FF)), rim = 0xFFFFFFFF, frost = 0xF1F7FD),
        night("OCEAN_NIGHT", "Ocean Night", listOf(0xFF03192B, 0xFF062A42, 0xFF0A3A57),
            listOf(g(0.85f, 0.06f, 0.55f, 0x29FFFFFF), g(0.1f, 0.65f, 0.8f, 0x4D2EC4D9), g(0.75f, 0.98f, 0.7f, 0x332E8BD9)),
            rim = 0xFFFFFFFF, smoke = 0x05161F, solid = 0x0F2433),
    ),
    ThemeFamily(
        "PEARL", "Pearl", "Pearl white by day, a black pearl's soft sheen at night",
        day("PEARL_DAY", "Pearl Day", listOf(0xFFF6F7FB, 0xFFE9EBF3, 0xFFD9DEEA),
            listOf(
                g(0.85f, 0.06f, 0.75f, 0x4DFFD9A0), g(0.05f, 0.55f, 0.75f, 0x3359C8FF), g(0.85f, 1.0f, 0.7f, 0x40D9A6E0),
                g(0.3f, 0.12f, 0.5f, 0xB3FFFFFF), g(1.0f, 1.05f, 0.75f, 0x1F4A5878), g(0.0f, 1.05f, 0.6f, 0x144A5878),
            ),
            rim = 0xFFD5DEE8, frost = 0xF8F9FB,
        ).copy(lustre = listOf(c(0x26FFD6E8), c(0x40FFFFFF), c(0x26D6F2FF))),
        night("PEARL_NIGHT", "Pearl Night", listOf(0xFF1C1F27, 0xFF13151B, 0xFF0B0C10),
            listOf(g(0.85f, 0.05f, 0.5f, 0x1FFFFFFF), g(0.05f, 0.6f, 0.6f, 0x1F3CC8C0), g(0.85f, 0.98f, 0.6f, 0x24D985C0)),
            rim = 0xFFD5DEE8, smoke = 0x0B0C10, solid = 0x1B1D24,
        ).copy(lustre = listOf(c(0x0CE38AC4), c(0x10FFFFFF), c(0x0C6FD6CF))),
    ),
    ThemeFamily(
        "GALLERY", "Gallery", "Warm paper by day, graphite at night, one soft light from your covers",
        day("GALLERY_DAY", "Gallery Day", listOf(0xFFFAF7F2, 0xFFF5F0E8, 0xFFEFE8DD), emptyList(), rim = 0xFF6E8AA0, frost = 0xFBF8F3,
            adaptive = AdaptiveStyle(
                listOf(0.93f, 0.95f, 0.97f), 0.10f, 0.32f, glow = 0.75f, scrim = 0.25f,
                fallback = listOf(c(0xFFF1E6D6), c(0xFFF5F0E8), c(0xFFFAF7F2)),
                layout = AdaptiveLayout.NIGHT, opacity = 1f, light = true,
            )),
        night("GALLERY_NIGHT", "Gallery Night", listOf(0xFF2E2A26, 0xFF171512, 0xFF0A0A09), emptyList(), rim = 0xFF6E8AA0,
            smoke = 0x0E0D0B, solid = 0x1E1C19,
            adaptive = AdaptiveStyle(
                listOf(0.30f, 0.12f, 0.04f), 0.25f, 0.55f, glow = 0.7f, scrim = 0.30f,
                fallback = listOf(c(0xFF2E2A26), c(0xFF171512), c(0xFF0A0A09)),
                layout = AdaptiveLayout.NIGHT, opacity = 1f,
            )),
    ),
    ThemeFamily(
        "PRISM", "Prism", "Colours from your covers: pastels by day, deep jewels at night",
        day("PRISM_DAY", "Prism Day", listOf(0xFFF7DCEA, 0xFFE6DDF8, 0xFFD8F2EC), emptyList(), rim = 0xFF8AB6C8, frost = 0xFFFFFF,
            adaptive = AdaptiveStyle(
                listOf(0.91f, 0.88f, 0.93f), 0.36f, 0.55f, glow = 0.5f, scrim = 0.22f,
                fallback = listOf(c(0xFFF7DCEA), c(0xFFE6DDF8), c(0xFFD8F2EC)),
                layout = AdaptiveLayout.DIAGONAL, opacity = 1f, light = true,
            )),
        night("PRISM_NIGHT", "Prism Night", listOf(0xFF5E1250, 0xFF3A1F78, 0xFF0E4A63), emptyList(), rim = 0xFF8AB6C8,
            smoke = 0x140A1C, solid = 0x22172B,
            adaptive = AdaptiveStyle(
                listOf(0.46f, 0.38f, 0.30f), 0.85f, 1.0f, glow = 0.5f, scrim = 0.48f,
                fallback = listOf(c(0xFF5E1250), c(0xFF3A1F78), c(0xFF0E4A63)),
                layout = AdaptiveLayout.DIAGONAL, opacity = 1f,
            )),
    ),
    ThemeFamily(
        "LIQUID_GLASS", "Liquid Glass", "Clear glass whose edges bend your covers like water droplets. Light by day, smoked at night",
        LIQUID_GLASS_DAY,
        LIQUID_GLASS_DAY.copy(
            id = "LIQUID_GLASS_NIGHT", label = "Liquid Glass Night", light = false, background = c(0xFF101217),
            surface = c(0xFF212730), card = c(0x15FFFFFF), accent = Color.White,
            wallpaper = listOf(c(0xFF101217), c(0xFF171B22), c(0xFF1D232C)), glassTint = c(0xAB131720), menu = c(0xFF212730),
            glassFallback = c(0xFF212730), accentFill = c(0x1FFFFFFF), panelFill = c(0x15FFFFFF),
            ink = Color.White, inkSecondary = c(0xFFEFF2F7),
        ),
    ),
    ThemeFamily(
        "CLEAR_GLASS", "Clear Glass", "iOS 26's clear glass: white pages by day, black at night, iOS blue for what's chosen",
        CLEAR_GLASS_DAY,
        CLEAR_GLASS_DAY.copy(
            id = "CLEAR_GLASS_NIGHT", label = "Clear Glass Night", light = false, background = Color.Black,
            surface = c(0xFF1C1C1E), card = c(0xF217171A), accent = Color.White,
            wallpaper = listOf(Color.Black, c(0xFF0A0A0C), c(0xFF1C1C1E)), glassTint = c(0xB31C1C1E), menu = c(0xFF1C1C1E),
            glassFallback = c(0xFF1C1C1E), accentFill = c(0xF72C2C2E), panelFill = c(0xF217171A),
            ink = Color.White, inkSecondary = c(0xFFEBEBF5),
        ),
    ),
    ThemeFamily(
        "CINEMA_GLASS", "Cinema Glass", "A cinema's dark at night, cool white by day. Glass that bends your covers and lights up under your finger, and a bar you can slide across",
        CINEMA_GLASS_DAY,
        CINEMA_GLASS_NIGHT,
    ),
    ThemeFamily(
        "CINEMA_DROPLET", "Cinema Droplet", "Cinema Glass with a bar like a drop of water: clear in the middle, bending and catching the light at its rim",
        CINEMA_DROPLET_DAY,
        CINEMA_DROPLET_NIGHT,
    ),
) + studioFamilies()).map { family -> family.copy(day = family.day.copy(description = family.description), night = family.night.copy(description = family.description)) }

/** Every look, day ones first. */
val libraryThemes: List<LibraryTheme> = themeFamilies.map { it.day } + themeFamilies.map { it.night }

/** Liquid Glass for everyone who hasn't picked a theme. */
const val DEFAULT_FAMILY = "LIQUID_GLASS"

/** Earlier themes and the family a saved choice of them moves to. */
private val RETIRED_THEMES = mapOf(
    "MIDNIGHT" to "PEARL", "ONYX" to "PEARL", "ONYX_SLATE" to "PEARL", "ONYX_VIVID" to "PRISM",
    "GRAPHITE" to "GALLERY", "CALM_DARK" to "GALLERY", "DAYLIGHT" to "PEARL", "LIQUID_DAY" to "PEARL", "PEARL_MIST" to "PEARL",
    "CALM_LIGHT" to "PEARL", "AURORA_GLASS_LIGHT" to "PEARL", "EMBER" to "PRISM", "ADAPTIVE_VIVID" to "PRISM",
    "ADAPTIVE_MIDNIGHT" to "GALLERY", "CRYSTAL_GLASS_LIGHT" to "GALLERY",
)

/** The family a saved choice shows: a family key, a look's id, an earlier theme's nearest family, else [DEFAULT_FAMILY]. */
fun familyKeyFor(saved: String?): String {
    saved ?: return DEFAULT_FAMILY
    RETIRED_THEMES[saved]?.let { return it }
    return themeFamilies.firstOrNull { it.key == saved || it.day.id == saved || it.night.id == saved }?.key ?: DEFAULT_FAMILY
}

/** The look of [familyKey] for the day-or-night [mode], following the phone when it's [ThemeMode.SYSTEM]. */
fun lookFor(familyKey: String, mode: ThemeMode, systemDark: Boolean): LibraryTheme {
    val family = themeFamilies.firstOrNull { it.key == familyKey } ?: themeFamilies.first { it.key == DEFAULT_FAMILY }
    val dark = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DAY -> false
        ThemeMode.NIGHT -> true
    }
    return if (dark) family.night else family.day
}

/** Text and icons on a button filled with [accent]: black on light accents, white on dark ones (the higher contrast). */
fun onAccentFor(accent: Color): Color = if (accent.luminance() > 0.179f) Color.Black else Color.White

/** The active theme, for components that draw glass effects. */
val LocalLibraryTheme = staticCompositionLocalOf { lookFor(DEFAULT_FAMILY, ThemeMode.NIGHT, systemDark = true) }

/** Paints a glass theme's wallpaper: the base gradient, its glows and a faint diagonal sheen. */
internal fun DrawScope.drawGlassWallpaper(theme: LibraryTheme) {
    drawRect(Brush.linearGradient(theme.wallpaper, start = Offset.Zero, end = Offset(size.width, size.height)))
    theme.glows.forEach { glow ->
        drawRect(
            Brush.radialGradient(
                listOf(glow.color, Color.Transparent),
                center = Offset(size.width * glow.x, size.height * glow.y),
                radius = size.maxDimension * glow.radius,
            ),
        )
    }
    if (theme.studio != null) studioMotif(theme)
    // Pixallery's calm finish: no sheen, except Pearl's lustre, a faint band of colour across the page.
    theme.lustre?.let { band ->
        drawRect(
            Brush.linearGradient(
                0f to Color.Transparent,
                0.35f to band[0],
                0.5f to band[1],
                0.65f to band[2],
                1f to Color.Transparent,
                start = Offset(0f, size.height * 0.15f),
                end = Offset(size.width, size.height * 0.65f),
            ),
        )
    }
}

/**
 * Outline for pills and cards. Glass themes: Pixallery's fine specular rim in the theme's rim colour, bright at the
 * top-left, fading, with a softer glint at the bottom-right. Other themes: the usual thin line.
 */
@Composable
fun Modifier.themedOutline(shape: Shape, emphasised: Boolean = false): Modifier {
    val theme = LocalLibraryTheme.current
    if (theme.studio != null && !theme.liquid) {
        val print = theme.studio == StudioStyle.REDLINE
        return border(if (print || emphasised) 2.dp else 1.dp, when {
            emphasised -> theme.accent
            print -> theme.ink
            else -> theme.ink.copy(alpha = 0.20f)
        }, shape)
    }
    return if (theme.glass) {
        this.glassRim(shape, strength = if (emphasised) 1.3f else 1f)
    } else {
        this.border(
            1.dp,
            if (emphasised) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outlineVariant,
            shape,
        )
    }
}

/** A saved appearance text, kept current while it changes. */
@Composable
private fun <T> rememberAppearanceValue(key: String, read: (String?) -> T): State<T> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    val value = remember(prefs, key) { mutableStateOf(read(prefs.getString(key, null))) }
    DisposableEffect(prefs, key) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed -> if (changed == key) value.value = read(prefs.getString(key, null)) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}

/** "Shrink the bottom bar while scrolling" (on unless turned off). */
@Composable
internal fun rememberBarShrinkSetting(): State<Boolean> = rememberAppearanceFlag("bar_shrink", default = true)

/** "Bar position" in Settings: [BAR_TOP] or [BAR_BOTTOM] once one is chosen, nothing until then (see [tabsAtTop]). */
@Composable
internal fun rememberBarPositionSetting(): State<String?> = rememberAppearanceValue(BAR_POSITION_KEY) { it }

internal const val BAR_POSITION_KEY = "bar_position"
internal const val BAR_TOP = "TOP"
internal const val BAR_BOTTOM = "BOTTOM"

/**
 * Whether the tab bar floats at the top of the window instead of the bottom (owner, 2026-12-16: "make a option to
 * bottom bar to be at the top or bottom. so i can choose"). What was [chosen] in Settings decides, in every theme.
 * Until something is chosen: at the top only in a liquid look in a window at least 840dp wide and 600dp tall (a
 * tablet, as the owner's design has it), and at the bottom everywhere else, as it always was.
 */
internal fun tabsAtTop(chosen: String?, liquid: Boolean, width: Dp, height: Dp): Boolean = when (chosen) {
    BAR_TOP -> true
    BAR_BOTTOM -> false
    else -> liquid && width >= 840.dp && height >= 600.dp
}

/**
 * At the top: whether each tab's name fits beside its symbol, in a place for the bar [width] wide. Where it does not
 * (a phone), the name stays under the symbol, as at the bottom.
 */
internal fun tabNamesBeside(width: Dp): Boolean = width >= 520.dp

/**
 * How much a lens bar softens what is behind it with the Blur slider at [scale] (0 to 2, 1 where it starts). A look
 * with no softer blur of its own ([own] unspecified) has [frost] times the scale, as it always had. One that has
 * (Cinema Glass) starts at [own], and the slider's upper half takes it the rest of the way to [frost].
 */
internal fun lensBlurAt(own: Dp, frost: Dp, scale: Float): Dp = when {
    own == Dp.Unspecified -> frost * scale
    scale <= 1f -> own * scale.coerceAtLeast(0f)
    else -> own + (frost - own) * (scale - 1f).coerceAtMost(1f)
}

/** The chosen family; earlier themes move to their nearest family. */
@Composable
private fun rememberThemeChoice(): State<String> = rememberAppearanceValue("theme", ::familyKeyFor)

/** Day, night or as the phone (default). */
@Composable
private fun rememberThemeMode(): State<ThemeMode> =
    rememberAppearanceValue("theme_mode") { saved -> ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.SYSTEM }

/**
 * A look with the glass effect off (solid bars and panels) or Tinted (Pixallery: a thick frost of the theme's own colour
 * under the bars' words, readable over any cover); Clear is the look itself, its see-through glass as designed.
 */
internal fun glassLook(
    look: LibraryTheme,
    glassOn: Boolean,
    tinted: Boolean,
    liquidTint: Float = LIQUID_TINT_DEFAULT,
    /** Cinema Glass's experiment "Clear glass". No other theme follows it. */
    clear: Boolean = false,
    /** The other themes' Tint slider, for their Tinted style. Cinema Glass and Cinema Droplet have [liquidTint]. */
    otherTint: Float = GLASS_LEVEL_DEFAULT,
    /** The Clear slider, for the Clear style of whichever theme it is. */
    clearLevel: Float = GLASS_LEVEL_DEFAULT,
): LibraryTheme = when {
    !glassOn -> look.copy(card = look.menu, surface = look.menu, glassTint = look.menu, reduceTransparency = true, panelFill = null)
    look.liquid && clear -> clearGlass(look, clearLevel)
    // Cinema Glass's Tinted style is its own film, as thick as its own Tint slider says.
    look.liquid -> liquidLook(look, liquidTint)
    tinted -> tintedGlass(look, otherTint)
    else -> clearerGlass(look, clearLevel)
}

/*
 * Glass style and its two sliders, in every theme (owner, 2026-12-16: "Add this glass styles for both cinemas themes
 * ... dont change there default look. Also add 2 new slider for all the themes one for tint and one for clear ...
 * Tint slider only show when tint is slected and clear glass slider when clear glass selected").
 *   Clear: the theme's see-through glass, with a Clear slider. At its middle the glass is as the theme was made;
 *     further on it is clearer and blurs less, further back it blurs more.
 *   Tinted: a film of the theme's own colour, with a Tint slider for how thick it is.
 * Cinema Glass and Cinema Droplet as they were made are a tinted film, so with nothing chosen their style is Tinted
 * and they look as they always did; their Clear is the clear glass that used to be the "Clear glass" switch.
 */

/** Where the Clear slider starts, and the other themes' Tint slider: the middle, with room both ways. */
internal const val GLASS_LEVEL_DEFAULT = 0.5f

/** The sliders' names in the "appearance" preferences: the other themes' Tint, and each kind's Clear. */
internal const val GLASS_TINT_KEY = "glass_tint"
internal const val GLASS_CLEAR_KEY = "glass_clear_level"
internal const val CINEMA_CLEAR_LEVEL_KEY = "cinema_clear_level"

/** How far a slider at [level] is from its middle towards its far end (0 at the middle or before it, 1 at the end). */
private fun pastMiddle(level: Float): Float = ((level.coerceIn(0f, 1f) - GLASS_LEVEL_DEFAULT) / (1f - GLASS_LEVEL_DEFAULT)).coerceIn(0f, 1f)

/** How far a slider at [level] has come from its near end towards its middle (0 at the end, 1 at the middle or past it). */
private fun towardsMiddle(level: Float): Float = (level.coerceIn(0f, 1f) / GLASS_LEVEL_DEFAULT).coerceIn(0f, 1f)

private fun between(from: Float, to: Float, part: Float): Float = from + (to - from) * part

/**
 * One of the other themes in its Tinted style: a thick frost of the theme's own colour at the Tint slider's middle (as
 * Tinted always was), thinning to the theme's own clear glass at its start and solid at its end. A look with no glass
 * has no film to thin or thicken, and keeps the frost it always had.
 */
private fun tintedGlass(look: LibraryTheme, tint: Float): LibraryTheme {
    val frost = maxOf(0.9f, look.glassTint.alpha)
    val level = if (tint.isNaN()) GLASS_LEVEL_DEFAULT else tint
    val alpha = when {
        !look.glass || level == GLASS_LEVEL_DEFAULT -> frost
        level < GLASS_LEVEL_DEFAULT -> between(look.glassTint.alpha, frost, towardsMiddle(level))
        else -> between(frost, 1f, pastMiddle(level))
    }
    return look.copy(glassTint = look.glassFallback.copy(alpha = alpha), tinted = true)
}

/**
 * One of the other themes in its Clear style: itself at the Clear slider's middle; past it the films thin out, to a
 * quarter of what they were at its end. (How much the glass blurs follows the same slider: see [clearBlurScale].)
 */
private fun clearerGlass(look: LibraryTheme, clearLevel: Float): LibraryTheme {
    val thin = if (clearLevel.isNaN()) 0f else pastMiddle(clearLevel)
    if (!look.glass || thin <= 0f) return look
    val keep = between(1f, 0.25f, thin)
    return look.copy(glassTint = look.glassTint.copy(alpha = look.glassTint.alpha * keep), lensTintAlpha = look.lensTintAlpha * keep)
}

/**
 * How many times its own blur one of the other themes' glass has in its Clear style: twice at the Clear slider's
 * start, its own at the middle, a trace at the end. (A trace, not none: with no blur at all a bar swaps its glass for
 * a thicker film so words stay readable, and the clearest end would then look less clear than the step before it.)
 */
internal fun clearBlurScale(clearLevel: Float): Float {
    val level = if (clearLevel.isNaN()) GLASS_LEVEL_DEFAULT else clearLevel.coerceIn(0f, 1f)
    return if (level <= GLASS_LEVEL_DEFAULT) between(LIQUID_BLUR_MAX, 1f, towardsMiddle(level)) else between(1f, CLEAREST_BLUR, pastMiddle(level))
}

/** The share of a theme's blur left at the Clear slider's far end. */
internal const val CLEAREST_BLUR = 0.05f

// ---- Cinema Glass's Tint and Blur sliders (owner, 2026-12-15: "adjustable tint/blur/reduced transparency") ----

/** Where the Tint slider starts: the approved mockup's tint. At this the look is exactly as it was designed. */
internal const val LIQUID_TINT_DEFAULT = 0.30f

/** Where the Blur slider starts (the theme's own blur) and where it ends (twice that). */
internal const val LIQUID_BLUR_DEFAULT = 1f
internal const val LIQUID_BLUR_MAX = 2f

/** The experiment's name in the "appearance" preferences. Only Cinema Glass reads or writes it. */
internal const val CINEMA_CLEAR_KEY = "cinema_clear"

/** How solid the films on bars are with "Clear glass" on (a trace, so the glass still has a body), and how much it blurs. */
internal const val CLEAR_FILM = 0.06f
internal val CLEAR_BLUR = 1.5.dp

/**
 * A liquid look in its Clear style (once the "Clear glass" switch). At the Clear slider's middle: the bars' film a
 * trace and their blur all but gone, cards and panels two fifths as solid, and a brighter rim; what glass looks like
 * then is its rim and gloss, and what shows through it. Past the middle it is clearer still; back from it the film
 * and the blur come back, to the theme as it was made at the slider's start. The Tint and Blur sliders are for the
 * Tinted style and do not reach it.
 */
internal fun clearGlass(look: LibraryTheme, level: Float = GLASS_LEVEL_DEFAULT): LibraryTheme {
    val at = if (level.isNaN()) GLASS_LEVEL_DEFAULT else level.coerceIn(0f, 1f)
    // At the middle, exactly what "Clear glass" always was.
    val middle = look.copy(
        clear = true,
        glassTint = look.glassTint.copy(alpha = CLEAR_FILM),
        lensTintAlpha = CLEAR_FILM / 2f,
        lensBlur = 0.dp,
        blurRadius = CLEAR_BLUR,
        card = look.card.copy(alpha = look.card.alpha * 0.4f),
        panelFill = look.panelFill?.let { it.copy(alpha = it.alpha * 0.4f) },
        rimStrength = look.rimStrength * 1.5f,
    )
    if (at == GLASS_LEVEL_DEFAULT) return middle
    if (at > GLASS_LEVEL_DEFAULT) {
        val more = pastMiddle(at)
        val solid = between(0.4f, 0.22f, more)
        return middle.copy(
            glassTint = look.glassTint.copy(alpha = between(CLEAR_FILM, 0.015f, more)),
            lensTintAlpha = between(CLEAR_FILM / 2f, 0f, more),
            blurRadius = CLEAR_BLUR * between(1f, 0.2f, more),
            card = look.card.copy(alpha = look.card.alpha * solid),
            panelFill = look.panelFill?.let { it.copy(alpha = it.alpha * solid) },
            rimStrength = look.rimStrength * between(1.5f, 1.8f, more),
        )
    }
    val part = towardsMiddle(at)
    val solid = between(1f, 0.4f, part)
    return middle.copy(
        glassTint = look.glassTint.copy(alpha = between(look.glassTint.alpha, CLEAR_FILM, part)),
        lensTintAlpha = between(look.lensTintAlpha, CLEAR_FILM / 2f, part),
        lensBlur = look.lensBlur * (1f - part),
        blurRadius = look.blurRadius + (CLEAR_BLUR - look.blurRadius) * part,
        card = look.card.copy(alpha = look.card.alpha * solid),
        panelFill = look.panelFill?.let { it.copy(alpha = it.alpha * solid) },
        rimStrength = look.rimStrength * between(1f, 1.5f, part),
    )
}

/** The sliders' names in the "appearance" preferences. Only Cinema Glass reads or writes them. */
internal const val CINEMA_TINT_KEY = "cinema_tint"
internal const val CINEMA_BLUR_KEY = "cinema_blur"

/**
 * How solid a film of glass is at the Tint slider's [tint] (0 to 1), given how solid it is at the slider's start
 * ([base]). The slider moves how see-through the film is, as the mockup's veils do: about a third more see-through at
 * 0 (the clearest that still keeps words readable), about a fifth as see-through at 1 (nearly solid). At the start the
 * answer is [base] itself, to the last bit. A tint outside 0 to 1 counts as the nearest end.
 */
internal fun liquidTintAlpha(base: Float, tint: Float): Float {
    val level = if (tint.isNaN()) LIQUID_TINT_DEFAULT else tint.coerceIn(0f, 1f)
    return (base + (1f - base) * (level - LIQUID_TINT_DEFAULT) * (7f / 6f)).coerceIn(0f, 1f)
}

/** How many times the theme's own blur the Blur slider's [blur] gives: 0 (none) to [LIQUID_BLUR_MAX]. */
internal fun liquidBlurScale(blur: Float): Float = if (blur.isNaN()) LIQUID_BLUR_DEFAULT else blur.coerceIn(0f, LIQUID_BLUR_MAX)

/** A liquid look with its bars' film (blurred bars and lens bars alike) as thick as the Tint slider says. */
private fun liquidLook(look: LibraryTheme, tint: Float): LibraryTheme =
    if (tint == LIQUID_TINT_DEFAULT) look
    else look.copy(
        glassTint = look.glassTint.copy(alpha = liquidTintAlpha(look.glassTint.alpha, tint)),
        lensTintAlpha = liquidTintAlpha(look.lensTintAlpha, tint),
    )

/** A slider's place in hundredths: tidy to save, and a drag then changes the look a step at a time, not every frame. */
internal fun sliderHundredths(level: Float): Float = if (level.isNaN()) 0f else (level * 100f).roundToInt() / 100f

/**
 * While the Tint or Blur slider is held, its place: shown at once in a few coarse steps, and saved once when it is let
 * go. Saving every step would write the file and re-theme the whole app a hundred times in one drag.
 */
private val heldLiquidTint = mutableStateOf<Float?>(null)
private val heldLiquidBlur = mutableStateOf<Float?>(null)
private val heldClear = mutableStateOf<Float?>(null)

/**
 * A slider's place with a catch at its middle: within [within] of [at] it is [at] itself, so the theme as it was made
 * can always be found again by hand.
 */
internal fun sliderCatch(level: Float, at: Float = GLASS_LEVEL_DEFAULT, within: Float = 0.03f): Float =
    if (!level.isNaN() && kotlin.math.abs(level - at) <= within) at else level

/** A held slider's place, rounded to the [step] the app is re-themed at while it moves. */
internal fun sliderCoarse(level: Float, step: Float): Float = if (level.isNaN()) 0f else (level / step).roundToInt() * step

/** A saved appearance number (a slider's place), kept current while it changes. */
@Composable
private fun rememberAppearanceFloat(key: String, default: Float): State<Float> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    val value = remember(prefs, key) { mutableFloatStateOf(prefs.getFloat(key, default)) }
    DisposableEffect(prefs, key) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key) value.floatValue = prefs.getFloat(key, default)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}

@Composable
private fun rememberAppearanceFlag(key: String, default: Boolean = false): State<Boolean> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    val value = remember(prefs, key) { mutableStateOf(prefs.getBoolean(key, default)) }
    DisposableEffect(prefs, key) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key) value.value = prefs.getBoolean(key, default)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}

@Composable
fun VideoLibraryTheme(content: @Composable () -> Unit) {
    val choice by rememberThemeChoice()
    val mode by rememberThemeMode()
    // "Glass effect" off (stored under its old name, Reduce transparency): solid bars and panels, no blur.
    val reduceTransparency by rememberAppearanceFlag("reduce_transparency")
    val tinted by rememberAppearanceFlag("glass_tinted")
    // Cinema Glass's own Tint and Blur sliders. No other theme uses them.
    val savedTint by rememberAppearanceFloat(CINEMA_TINT_KEY, LIQUID_TINT_DEFAULT)
    val savedBlur by rememberAppearanceFloat(CINEMA_BLUR_KEY, LIQUID_BLUR_DEFAULT)
    // The other themes' Tint slider and each kind's Clear slider, kept apart from Cinema Glass's own Tint and Blur.
    val savedOtherTint by rememberAppearanceFloat(GLASS_TINT_KEY, GLASS_LEVEL_DEFAULT)
    val savedOtherClear by rememberAppearanceFloat(GLASS_CLEAR_KEY, GLASS_LEVEL_DEFAULT)
    val savedCinemaClear by rememberAppearanceFloat(CINEMA_CLEAR_LEVEL_KEY, GLASS_LEVEL_DEFAULT)
    val clearGlass by rememberAppearanceFlag(CINEMA_CLEAR_KEY)
    val selected = lookFor(choice, mode, androidx.compose.foundation.isSystemInDarkTheme())
    // A slider being held moves the look that is showing, and only that one.
    val liquidTint = if (selected.liquid) heldLiquidTint.value ?: savedTint else savedTint
    val liquidBlur = heldLiquidBlur.value ?: savedBlur
    val otherTint = if (selected.liquid) savedOtherTint else heldLiquidTint.value ?: savedOtherTint
    val clearLevel = heldClear.value ?: if (selected.liquid) savedCinemaClear else savedOtherClear
    val glassSettings = GlassSettings(
        glassOn = !reduceTransparency,
        // "Clear glass" has its own trace of blur; the Blur slider is for the usual look.
        blurScale = when {
            // Cinema Glass: its Clear style has its blur in the look itself; its Blur slider is for the Tinted style.
            selected.liquid -> if (clearGlass) 1f else liquidBlurScale(liquidBlur)
            // The other themes' Clear style: more or less blur, by the Clear slider.
            selected.glass && !tinted -> clearBlurScale(clearLevel)
            else -> 1f
        },
        // Liquid Glass and Clear Glass: bars bend what's behind them at their edges (Android 13+), and blur it too.
        lensOn = !reduceTransparency && selected.lens && android.os.Build.VERSION.SDK_INT >= 33,
    )
    val chosen = glassLook(selected, glassOn = !reduceTransparency, tinted = tinted, liquidTint = liquidTint, clear = clearGlass, otherTint = otherTint, clearLevel = clearLevel)
    // Adaptive themes: colours follow the covers on screen, and so does the accent.
    val adaptiveStyle = chosen.adaptive
    val adaptiveColors = if (adaptiveStyle != null) rememberAdaptiveColors(adaptiveStyle) else null
    // Frosted (Pixallery) themes keep their white or ink accent; selection is a film, not a colour.
    val theme = if (adaptiveStyle != null && chosen.accentFill == null) chosen.copy(accent = rememberAdaptiveAccent(adaptiveStyle)) else chosen
    val ink = theme.ink
    // Solid themes fill buttons, switches and progress with their accent; frosted glass keeps white (or ink).
    val primary = theme.prominent ?: if (theme.accentFill == null) theme.accent else if (theme.light) ink else Color(0xFFF5F5F5)
    val colors = if (theme.light) lightColorScheme(
        primary = primary,
        onPrimary = onAccentFor(primary),
        primaryContainer = theme.card,
        onPrimaryContainer = ink,
        secondary = ink,
        onSecondary = Color.White,
        secondaryContainer = theme.card,
        onSecondaryContainer = ink,
        tertiary = theme.accent,
        onTertiary = if (theme.accent.luminance() > 0.5f) Color.Black else Color.White,
        tertiaryContainer = theme.card,
        onTertiaryContainer = ink,
        background = if (theme.glass) Color.Transparent else theme.background,
        onBackground = ink,
        surface = theme.surface,
        onSurface = ink,
        surfaceVariant = theme.card,
        onSurfaceVariant = theme.inkSecondary,
        surfaceTint = Color.Transparent,
        outline = ink.copy(alpha = 0.55f),
        outlineVariant = ink.copy(alpha = 0.16f),
        error = Color(0xFFC62828),
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        inverseSurface = ink,
        inverseOnSurface = Color.White,
        inversePrimary = theme.accent,
        // Menus and dialogs float above the content, so they stay opaque for legibility.
        // Distinct tint per theme: highlighted Settings surfaces track its own accent.
        surfaceContainer = androidx.compose.ui.graphics.lerp(theme.surface, theme.accent, 0.07f),
        surfaceContainerLow = theme.menu,
        surfaceContainerHigh = androidx.compose.ui.graphics.lerp(theme.surface, theme.accent, 0.11f),
        surfaceContainerHighest = androidx.compose.ui.graphics.lerp(theme.surface, theme.accent, 0.14f),
        surfaceContainerLowest = theme.menu,
    ) else darkColorScheme(
        primary = primary,
        onPrimary = onAccentFor(primary),
        primaryContainer = theme.card,
        onPrimaryContainer = Color.White,
        secondary = Color(0xFFF5F5F5),
        onSecondary = Color(0xFF101010),
        secondaryContainer = theme.card,
        onSecondaryContainer = Color.White,
        tertiary = theme.accent,
        onTertiary = Color.Black,
        tertiaryContainer = theme.card,
        onTertiaryContainer = Color.White,
        background = if (theme.glass) Color.Transparent else theme.background,
        onBackground = theme.ink,
        surface = theme.surface,
        onSurface = theme.ink,
        surfaceVariant = theme.card,
        onSurfaceVariant = theme.inkSecondary,
        surfaceTint = Color.Transparent,
        outline = if (theme.glass) theme.rim.copy(alpha = 0.6f) else Color(0xFF777777),
        outlineVariant = if (theme.glass) Color(0x4DFFFFFF) else Color(0xFF333333),
        error = Color(0xFFFF6B6B),
        onError = Color.Black,
        errorContainer = Color(0xFF452323),
        onErrorContainer = Color.White,
        inverseSurface = Color.White,
        inverseOnSurface = theme.background,
        inversePrimary = theme.accent,
        // Menus and dialogs float above the content, so they stay opaque for legibility.
        // Preserve each theme's identity instead of a universal blue Settings card.
        surfaceContainer = androidx.compose.ui.graphics.lerp(if (theme.glass) theme.menu else theme.surface, theme.accent, 0.13f),
        surfaceContainerLow = theme.background,
        surfaceContainerHigh = androidx.compose.ui.graphics.lerp(if (theme.glass) theme.menu else theme.surface, theme.accent, 0.19f),
        surfaceContainerHighest = androidx.compose.ui.graphics.lerp(if (theme.glass) theme.menu else theme.surface, theme.accent, 0.24f),
        surfaceContainerLowest = theme.background,
    )
    // Dark status-bar icons on a light theme (the player sets its own bars while playing).
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window
            if (window != null) {
                androidx.core.view.WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = theme.light
                darkStatusBarIcons = theme.light
                // See-through themes show the phone wallpaper behind the app; the others keep a solid window. The
                // window must also switch to a translucent surface: an opaque one with a clear background is never
                // wiped between frames, which left trails of earlier screens and hid the wallpaper.
                val showing = (window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) != 0
                if (showing != theme.showsWallpaper) {
                    if (theme.showsWallpaper) {
                        window.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
                        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                    } else {
                        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
                        window.setFormat(android.graphics.PixelFormat.OPAQUE)
                    }
                }
            }
        }
    }
    val animate by rememberAppearanceFlag("studio_motion", default = true)
    val feedback by rememberAppearanceFlag("haptic_feedback", default = true)
    val systemMotion = rememberSystemMotion()
    val design = theme.studio
    val touch = androidx.compose.ui.platform.LocalHapticFeedback.current
    MaterialTheme(
        colorScheme = theme.studioScheme(colors),
        typography = remember(design) { design?.typography() } ?: Typography(
            headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.5).sp),
            titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.4).sp),
            titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
            bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 21.sp),
            bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 18.sp),
            labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
            labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
            labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
        ),
        shapes = design?.shapes() ?: Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(32.dp),
        ),
        content = {
            CompositionLocalProvider(
                LocalLibraryTheme provides theme,
                LocalGlassSettings provides glassSettings,
                LocalStudioMotion provides (design != null && animate && systemMotion),
                LocalAppHapticsEnabled provides feedback,
                androidx.compose.ui.platform.LocalHapticFeedback provides (if (feedback) touch else SilentFeedback),
            ) {
                // One wrapper for every theme, only its painting changes. Separate wrappers per kind of theme made a
                // switch between kinds (glass, cover colours, solid) rebuild the whole app and lose your place.
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        when {
                            adaptiveStyle != null && adaptiveColors != null -> drawAdaptiveWallpaper(adaptiveColors.map { it.value }, adaptiveStyle)
                            theme.showsWallpaper -> drawTransparentVeil()
                            theme.glass -> drawGlassWallpaper(theme)
                            else -> Unit
                        }
                    },
                ) { content() }
            }
        },
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ThemeSettings() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    val choice by rememberThemeChoice()
    val mode by rememberThemeMode()
    val reduceTransparency by rememberAppearanceFlag("reduce_transparency")
    val tinted by rememberAppearanceFlag("glass_tinted")
    val clearGlass by rememberAppearanceFlag(CINEMA_CLEAR_KEY)
    val liquid = LocalLibraryTheme.current.liquid
    // Glass style and its sliders. Cinema Glass keeps its own Tint and Blur; the other themes' Tint and both kinds'
    // Clear are saved under names of their own, so no theme changes another's look.
    val styleTinted = if (liquid) !clearGlass else tinted
    val tintKey = if (liquid) CINEMA_TINT_KEY else GLASS_TINT_KEY
    val clearKey = if (liquid) CINEMA_CLEAR_LEVEL_KEY else GLASS_CLEAR_KEY
    val liquidTint by rememberAppearanceFloat(tintKey, if (liquid) LIQUID_TINT_DEFAULT else GLASS_LEVEL_DEFAULT)
    val liquidBlur by rememberAppearanceFloat(CINEMA_BLUR_KEY, LIQUID_BLUR_DEFAULT)
    val clearLevel by rememberAppearanceFloat(clearKey, GLASS_LEVEL_DEFAULT)
    val slidersShown = !reduceTransparency && LocalLibraryTheme.current.glass
    var clearAt by remember { mutableStateOf<Float?>(null) }
    // Where each slider's thumb is while it is held (null when it is not).
    var tintAt by remember { mutableStateOf<Float?>(null) }
    var blurAt by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            heldLiquidTint.value = null
            heldLiquidBlur.value = null
            heldClear.value = null
        }
    }
    val current = themeFamilies.first { it.key == choice }
    val haptics = rememberHaptics()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroup(footer = current.description, divided = false) {
            Text(current.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            ThemeSwatchRow(themeFamilies, choice) { key -> haptics.tick(); prefs.edit().putString("theme", key).apply() }
        }
        SettingsGroup {
            // Day or night (Pixallery): as the phone, or always one.
            RowPick("Appearance", ThemeMode.entries.map { it.label }, ThemeMode.entries.indexOf(mode)) { i ->
                prefs.edit().putString("theme_mode", ThemeMode.entries[i].name).apply()
            }
        }
        SettingsGroup("Glass") {
            SwitchRow("Glass effect", null, !reduceTransparency) { on -> prefs.edit().putBoolean("reduce_transparency", !on).apply() }
            // Clear or Tinted, in every theme: the theme's see-through glass, or a film of its own colour. (In Cinema
            // Glass's two, Clear is what the "Clear glass" switch was, and Tinted is the film they were made with.)
            if (!reduceTransparency) {
                RowPick("Glass style", listOf("Clear", "Tinted"), if (styleTinted) 1 else 0) { i ->
                    if (liquid) prefs.edit().putBoolean(CINEMA_CLEAR_KEY, i == 0).apply()
                    else prefs.edit().putBoolean("glass_tinted", i == 1).apply()
                }
            }
            // One slider for the style chosen. The thumb follows the finger; the glass follows in twenty steps; the
            // file is written once, on letting go.
            if (slidersShown && styleTinted) {
                RowSlide(
                    "Tint", tintAt ?: liquidTint.coerceIn(0f, 1f), 0f..1f,
                    onChangeFinished = {
                        tintAt?.let { prefs.edit().putFloat(tintKey, sliderHundredths(it)).apply() }
                        tintAt = null
                        heldLiquidTint.value = null
                    },
                ) { moved ->
                    // The other themes' Tint catches at its middle; Cinema Glass's own is left as it was.
                    val level = if (liquid) moved else sliderCatch(moved)
                    tintAt = level
                    heldLiquidTint.value = sliderCoarse(level, 0.05f)
                }
                // Cinema Glass's own Blur, as it always had beside its Tint.
                if (liquid) RowSlide(
                    "Blur", blurAt ?: liquidBlurScale(liquidBlur), 0f..LIQUID_BLUR_MAX,
                    onChangeFinished = {
                        blurAt?.let { prefs.edit().putFloat(CINEMA_BLUR_KEY, sliderHundredths(it)).apply() }
                        blurAt = null
                        heldLiquidBlur.value = null
                    },
                ) { level ->
                    blurAt = level
                    heldLiquidBlur.value = sliderCoarse(level, 0.1f)
                }
            }
            if (slidersShown && !styleTinted) {
                // How clear the glass is: further on it is clearer and blurs less, further back it blurs more.
                RowSlide(
                    "Clear", clearAt ?: clearLevel.coerceIn(0f, 1f), 0f..1f,
                    onChangeFinished = {
                        clearAt?.let { prefs.edit().putFloat(clearKey, sliderHundredths(it)).apply() }
                        clearAt = null
                        heldClear.value = null
                    },
                ) { moved ->
                    val level = sliderCatch(moved)
                    clearAt = level
                    heldClear.value = sliderCoarse(level, 0.05f)
                }
            }
        }
        val animate by rememberAppearanceFlag("studio_motion", default = true)
        val feedback by rememberAppearanceFlag("haptic_feedback", default = true)
        SettingsGroup("Motion and touch") {
            if (current.day.studio != null) {
                SwitchRow("Theme animations", "Page transitions and accent motion", animate) { enabled ->
                    prefs.edit().putBoolean("studio_motion", enabled).apply()
                }
            }
            SwitchRow("Haptic feedback", "Uses your phone’s touch feedback setting", feedback) { enabled ->
                prefs.edit().putBoolean("haptic_feedback", enabled).apply()
            }
        }
        val barShrinks by rememberBarShrinkSetting()
        val barPosition by rememberBarPositionSetting()
        val window = androidx.compose.ui.platform.LocalConfiguration.current
        val barAtTop = tabsAtTop(barPosition, liquid, window.screenWidthDp.dp, window.screenHeightDp.dp)
        SettingsGroup("Tab bar") {
            RowPick("Bar position", listOf("Bottom", "Top"), if (barAtTop) 1 else 0) { i ->
                prefs.edit().putString(BAR_POSITION_KEY, if (i == 1) BAR_TOP else BAR_BOTTOM).apply()
            }
            // At the top the bar never shrinks, so that choice is only offered at the bottom.
            if (!barAtTop) {
                SwitchRow("Shrink bar while scrolling", null, barShrinks) { on -> prefs.edit().putBoolean("bar_shrink", on).apply() }
            }
        }
    }
}

/** The theme and its look in a few words, for the Theme row on the Settings list: "Liquid Glass · Night". */
@Composable
internal fun themeSummary(): String {
    val choice by rememberThemeChoice()
    val mode by rememberThemeMode()
    val family = themeFamilies.firstOrNull { it.key == choice }?.label ?: return ""
    val night = when (mode) {
        ThemeMode.DAY -> false
        ThemeMode.NIGHT -> true
        ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    return "$family · ${if (night) "Night" else "Day"}"
}

/** One half of a theme tile: the look's page with a small card of its words and its chosen-item film. */
@Composable
private fun LookPreview(look: LibraryTheme, modifier: Modifier) {
    Box(modifier.background(Brush.linearGradient(look.wallpaper.ifEmpty { listOf(look.background, look.background) })).padding(6.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).background(look.panelFill ?: look.card)
                .border(1.dp, look.rim.copy(alpha = 0.35f), androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(Modifier.fillMaxWidth(0.85f).height(4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(look.ink))
            Box(Modifier.fillMaxWidth(0.55f).height(4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(look.inkSecondary))
        }
        if (look.studio != null) {
            Row(Modifier.align(androidx.compose.ui.Alignment.Center), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(3) { i ->
                    Box(Modifier.size(8.dp).background(look.studioColor(i), RoundedCornerShape(if (look.studio == StudioStyle.REDLINE) 0.dp else 4.dp)))
                }
            }
        }
        Box(
            Modifier.align(androidx.compose.ui.Alignment.BottomStart).size(width = 18.dp, height = 10.dp)
                .clip(androidx.compose.foundation.shape.CircleShape).background(look.prominent ?: look.accentFill ?: look.accent),
        )
    }
}

/** The theme tiles: each split into its day (left) and night (right) look, a ring and a tick on the chosen one. */
@Composable
private fun ThemeSwatchRow(families: List<ThemeFamily>, selected: String, onSelect: (String) -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    val tile = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    // Scrolls sideways on narrow phones instead of squeezing the tiles, and opens with the chosen tile in view (the
    // tile before it peeks in, so it is plain there are more to the left).
    val scroll = androidx.compose.foundation.rememberScrollState()
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 94.dp.roundToPx() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val chosen = families.indexOfFirst { it.key == selected }
        if (chosen > 0) scroll.scrollTo((chosen * step - step / 2).coerceAtLeast(0))
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scroll).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        families.forEach { family ->
            val active = family.key == selected
            val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, modifier = Modifier.width(84.dp)) {
                Box(
                    Modifier.size(width = 84.dp, height = 100.dp).studioPress(interaction).studioPickBurst(active, family.day).clip(tile)
                        .selectable(
                            selected = active, role = androidx.compose.ui.semantics.Role.RadioButton,
                            interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current,
                            onClick = { if (!active) onSelect(family.key) },
                        )
                        .semantics { contentDescription = family.label }
                        .border(if (active) 3.dp else 1.dp, if (active) ring else ring.copy(alpha = 0.2f), tile),
                ) {
                    Row(Modifier.fillMaxSize()) {
                        LookPreview(family.day, Modifier.weight(1f).fillMaxHeight())
                        LookPreview(family.night, Modifier.weight(1f).fillMaxHeight())
                    }
                    if (active) Icon(
                        androidx.compose.material.icons.Icons.Filled.Check, contentDescription = null, tint = family.night.ink,
                        modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(4.dp).size(18.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(family.label, style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/**
 * Whether the look showing wants dark status-bar icons (a light look); null before the first look is drawn. The
 * activity sets it again when the opening screen goes: that screen puts back the bars it found when it leaves, which
 * left white icons on a light page after every fresh start.
 */
@Volatile
internal var darkStatusBarIcons: Boolean? = null
