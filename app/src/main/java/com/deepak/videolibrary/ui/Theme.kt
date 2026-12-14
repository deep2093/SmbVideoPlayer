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
)

/** What a selected pill, button or tick is filled with: the frosted film where the theme has one, else the accent. */
val LibraryTheme.accentSurface: Color get() = accentFill ?: accent

/**
 * The Pixallery glass look, shared by every theme: clear see-through bars with a little frost and depth, frosted panels,
 * frosted selection (a white film, not a colour) and white text. Only the wallpaper differs. "Milky" is the
 * almost-untinted iOS-style glass of the deep light theme.
 */
private fun glassTheme(
    id: String,
    label: String,
    description: String,
    wallpaper: List<Long>,
    glows: List<WallpaperGlow>,
    rim: Long,
    milky: Boolean,
    blur: Dp = 12.dp,
    adaptive: AdaptiveStyle? = null,
): LibraryTheme {
    val fallback = Color(if (milky) 0xE6505660 else 0xE61A1C22)
    val base = Color(wallpaper.first())
    val solid = fallback.compositeOver(base)
    val panel = Color(if (milky) 0x1FFFFFFF else 0x1AFFFFFF)
    return LibraryTheme(
        id = id,
        label = label,
        background = base,
        surface = solid,
        card = panel,
        accent = Color.White,
        glass = true,
        wallpaper = wallpaper.map { Color(it) },
        glows = glows,
        glassTint = Color(if (milky) 0x1F8A9098 else 0x730C0D10),
        menu = solid,
        light = false,
        adaptive = adaptive,
        description = description,
        rim = Color(rim),
        rimStrength = 1.1f,
        glassFallback = fallback,
        blurRadius = blur,
        accentFill = Color(if (milky) 0x38FFFFFF else 0x33FFFFFF),
        panelFill = panel,
        ink = Color.White,
        inkSecondary = Color(0xD9FFFFFF),
    )
}

/**
 * The five themes of the design phase (owner, 2026-12-14). Liquid Glass is frosted glass over colours taken from the
 * covers on screen, like liquidglass.onemorethink.dev (bars and the dock bend what's behind them on Android 13 and
 * newer); the others are solid: Midnight (pure black), Graphite (soft dark grey), Daylight (light), Ember (warm dark).
 */
val libraryThemes: List<LibraryTheme> = listOf(
    glassTheme(
        "LIQUID_GLASS", "Liquid Glass", "Frosted glass over colours from your covers",
        wallpaper = listOf(0xFF12141A, 0xFF0A0B0F, 0xFF050507),
        glows = emptyList(), rim = 0xFFFFFFFF, milky = false, blur = 18.dp,
        adaptive = AdaptiveStyle(
            listOf(0.36f, 0.18f, 0.05f), 0.55f, 0.9f, glow = 0.8f, scrim = 0.34f,
            fallback = listOf(Color(0xFF1C2346), Color(0xFF0E1018), Color(0xFF050507)),
            layout = AdaptiveLayout.NIGHT, opacity = 1f,
        ),
    ).copy(
        glassTint = Color(0x4D0B0C10), rimStrength = 1.35f,
        card = Color(0x24FFFFFF), panelFill = Color(0x24FFFFFF), accentFill = Color(0x3DFFFFFF),
    ),
    LibraryTheme(
        id = "MIDNIGHT", label = "Midnight", description = "Pure black with electric blue",
        background = Color(0xFF000000), surface = Color(0xFF111114), card = Color(0xFF17181C), accent = Color(0xFF4C8DFF),
        menu = Color(0xFF141519), rim = Color(0xFF26282E), ink = Color(0xFFF4F5F7), inkSecondary = Color(0xFFA3A8B3),
        grouped = true,
    ),
    LibraryTheme(
        id = "GRAPHITE", label = "Graphite", description = "Soft dark grey with calm teal",
        background = Color(0xFF16181B), surface = Color(0xFF1E2024), card = Color(0xFF25282D), accent = Color(0xFF3DD6C6),
        menu = Color(0xFF1E2024), rim = Color(0xFF34383E), ink = Color(0xFFE9EBEE), inkSecondary = Color(0xFFA2A8B0),
    ),
    LibraryTheme(
        id = "DAYLIGHT", label = "Daylight", description = "Light and clean with indigo",
        background = Color(0xFFF4F5F9), surface = Color(0xFFFFFFFF), card = Color(0xFFFFFFFF), accent = Color(0xFF4F5BD5),
        menu = Color(0xFFFFFFFF), light = true, rim = Color(0xFFE2E4EA), ink = Color(0xFF15171C), inkSecondary = Color(0xFF5A5F6B),
    ),
    LibraryTheme(
        id = "EMBER", label = "Ember", description = "Warm and cinematic, amber light",
        background = Color(0xFF110C0A), surface = Color(0xFF1B1411), card = Color(0xFF241A16), accent = Color(0xFFFF8A4C),
        glass = true,
        wallpaper = listOf(Color(0xFF1F120C), Color(0xFF120C0A), Color(0xFF0A0706)),
        glows = listOf(WallpaperGlow(0.85f, 0.05f, 0.75f, Color(0x59FF7A3D)), WallpaperGlow(0.1f, 0.75f, 0.8f, Color(0x40FF4F6D))),
        glassTint = Color(0x8C140D0A), menu = Color(0xFF1B1411), rim = Color(0xFF4A3329), glassFallback = Color(0xE61B1411),
        blurRadius = 16.dp, panelFill = Color(0xD9241A16), ink = Color(0xFFF7EFEA), inkSecondary = Color(0xFFC2B2A8),
    ),
)

/** Removed themes (all of them on 2026-12-14) and the new one a saved choice of them moves to. */
private val RETIRED_THEMES = mapOf(
    "AURORA_GLASS_LIGHT" to "DAYLIGHT", "LIQUID_DAY" to "DAYLIGHT", "PEARL_MIST" to "DAYLIGHT", "CALM_LIGHT" to "DAYLIGHT",
    "CRYSTAL_GLASS_LIGHT" to "LIQUID_GLASS", "ADAPTIVE_MIDNIGHT" to "LIQUID_GLASS", "ADAPTIVE_VIVID" to "LIQUID_GLASS",
    "ONYX_VIVID" to "LIQUID_GLASS", "CALM_DARK" to "GRAPHITE", "ONYX" to "MIDNIGHT", "ONYX_SLATE" to "MIDNIGHT",
)

/** The theme a saved choice shows: itself, the new one a removed theme moved to, else [DEFAULT_THEME]. */
fun themeIdFor(saved: String?): String =
    saved?.let { RETIRED_THEMES[it] ?: it }?.takeIf { id -> libraryThemes.any { it.id == id } } ?: DEFAULT_THEME

/** Text and icons on a button filled with [accent]: black on light accents, white on dark ones (the higher contrast). */
fun onAccentFor(accent: Color): Color = if (accent.luminance() > 0.179f) Color.Black else Color.White

/** Liquid Glass for everyone who hasn't picked a theme. */
const val DEFAULT_THEME = "LIQUID_GLASS"

/** The active theme, for components that draw glass effects. */
val LocalLibraryTheme = staticCompositionLocalOf { libraryThemes.first { it.id == DEFAULT_THEME } }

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
    drawRect(
        Brush.linearGradient(
            0f to Color.Transparent,
            0.45f to Color(0x0FFFFFFF),
            0.55f to Color(0x14FFFFFF),
            0.65f to Color.Transparent,
            start = Offset(0f, size.height * 0.2f),
            end = Offset(size.width, size.height * 0.6f),
        ),
    )
}

/**
 * Outline for pills and cards. Glass themes: Pixallery's fine specular rim in the theme's rim colour, bright at the
 * top-left, fading, with a softer glint at the bottom-right. Other themes: the usual thin line.
 */
@Composable
fun Modifier.themedOutline(shape: Shape, emphasised: Boolean = false): Modifier {
    val theme = LocalLibraryTheme.current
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

@Composable
private fun rememberThemeChoice(): State<String> {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    // Removed themes move to their nearest new one.
    fun read() = themeIdFor(prefs.getString("theme", null))
    val selected = remember { mutableStateOf(read()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "theme")selected.value = read() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return selected
}

@Composable
private fun rememberAppearanceFlag(key: String): State<Boolean> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    val value = remember(prefs, key) { mutableStateOf(prefs.getBoolean(key, false)) }
    DisposableEffect(prefs, key) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key) value.value = prefs.getBoolean(key, false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}

@Composable
fun VideoLibraryTheme(content: @Composable () -> Unit) {
    val choice by rememberThemeChoice()
    // "Turn off glass effect" (stored under its old name, Reduce transparency): solid panels, no blur.
    val reduceTransparency by rememberAppearanceFlag("reduce_transparency")
    val glassSettings = GlassSettings(
        glassOn = !reduceTransparency,
        blurScale = 1f,
        // Liquid Glass: bars and the dock bend what's behind them (Android 13+); elsewhere a frosted blur.
        lensOn = !reduceTransparency && choice == "LIQUID_GLASS" && android.os.Build.VERSION.SDK_INT >= 33,
    )
    val selected = libraryThemes.first { it.id == choice }
    val chosen = if (reduceTransparency && selected.glass) selected.copy(
        card = selected.menu, surface = selected.menu, glassTint = selected.menu, reduceTransparency = true, panelFill = null,
    ) else selected
    // Adaptive themes: colours follow the covers on screen, and so does the accent.
    val adaptiveStyle = chosen.adaptive
    val adaptiveColors = if (adaptiveStyle != null) rememberAdaptiveColors(adaptiveStyle) else null
    // Frosted (Pixallery) themes keep their white or ink accent; selection is a film, not a colour.
    val theme = if (adaptiveStyle != null && chosen.accentFill == null) chosen.copy(accent = rememberAdaptiveAccent(adaptiveStyle)) else chosen
    val ink = theme.ink
    // Solid themes fill buttons, switches and progress with their accent; frosted glass keeps white (or ink).
    val primary = if (theme.accentFill == null) theme.accent else if (theme.light) ink else Color(0xFFF5F5F5)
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
    MaterialTheme(
        colorScheme = colors,
        typography = Typography(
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
        // Every theme uses the same soft, concentric corners as Liquid Glass, so cards, menus and fields match.
        shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(32.dp),
        ),
        content = {
            CompositionLocalProvider(LocalLibraryTheme provides theme, LocalGlassSettings provides glassSettings) {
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

@Composable
internal fun ThemeSettings() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    val choice by rememberThemeChoice()
    val reduceTransparency by rememberAppearanceFlag("reduce_transparency")
    val current = libraryThemes.first { it.id == choice }
    fun select(id: String) = prefs.edit().putString("theme", id).apply()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsStaticCard("Theme") {
            Text(current.label, style = MaterialTheme.typography.titleMedium)
            Text(current.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            ThemeSwatchRow(libraryThemes, choice, ::select)
        }
        if (current.glass) SettingsStaticCard("Glass") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Glass effect", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = !reduceTransparency, onCheckedChange = { on ->
                    prefs.edit().putBoolean("reduce_transparency", !on).apply()
                }, modifier = Modifier.semantics { contentDescription = "Glass effect" })
            }
        }
    }
}

/** The theme tiles: each a small preview (page, a card with text, the accent), a ring and a tick on the chosen one. */
@Composable
private fun ThemeSwatchRow(themes: List<LibraryTheme>, selected: String, onSelect: (String) -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    val tile = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    // Scrolls sideways on narrow phones instead of squeezing the tiles.
    Row(
        Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        themes.forEach { option ->
            val active = option.id == selected
            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, modifier = Modifier.width(72.dp)) {
                Box(
                    Modifier.size(width = 72.dp, height = 100.dp).clip(tile)
                        .selectable(selected = active, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = { onSelect(option.id) })
                        .semantics { contentDescription = option.label }
                        .background(Brush.linearGradient(option.wallpaper.ifEmpty { listOf(option.background, option.background) }))
                        .border(if (active) 3.dp else 1.dp, if (active) ring else ring.copy(alpha = 0.2f), tile)
                        .padding(8.dp),
                ) {
                    val panel = (option.panelFill ?: option.card)
                    Column(
                        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).background(panel)
                            .border(1.dp, option.rim.copy(alpha = if (option.glass) 0.35f else 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.fillMaxWidth(0.8f).height(5.dp).clip(androidx.compose.foundation.shape.CircleShape).background(option.ink))
                        Box(Modifier.fillMaxWidth(0.55f).height(5.dp).clip(androidx.compose.foundation.shape.CircleShape).background(option.inkSecondary))
                    }
                    Box(
                        Modifier.align(androidx.compose.ui.Alignment.BottomStart).size(width = 30.dp, height = 12.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape).background(option.accentFill ?: option.accent),
                    )
                    if (active) Icon(
                        androidx.compose.material.icons.Icons.Filled.Check, contentDescription = null, tint = option.ink,
                        modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).size(18.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(option.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}
