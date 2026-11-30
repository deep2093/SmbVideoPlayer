package com.skywing.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.theme.SkyColors
import com.skywing.desktop.ui.theme.SkyPalettes
import com.skywing.desktop.ui.theme.SkyRadius
import java.util.prefs.Preferences

/**
 * The SkyWing themes (next build Part 3, board 1): six flat themes, four dark and two light, each made from its own
 * grey and accent ladders. No cover tint.
 */
internal data class SkyTheme(
    val id: String,
    val label: String,
    /** One line on how the theme feels, under its name in Settings › Appearance. */
    val mood: String,
    val colors: SkyColors,
) {
    val light: Boolean get() = colors.light
    val accent: Color get() = colors.accent
    val onAccent: Color get() = colors.onAccent

    // The names the screens used before the tokens.
    val background: Color get() = colors.base
    val surface: Color get() = colors.layer1
    val card: Color get() = colors.layer2
    val menu: Color get() = colors.layer3
    val ink: Color get() = colors.text
    val muted: Color get() = colors.textSecondary
}

/** The six themes, Graphite first: it is the default and where an unknown saved theme lands. */
internal val skyThemes: List<SkyTheme> = listOf(
    SkyTheme("GRAPHITE", "Graphite", "Quiet grey. The everyday dark.", SkyPalettes.Graphite),
    SkyTheme("DUSK", "Dusk", "Deep evening blue with a soft periwinkle.", SkyPalettes.Dusk),
    SkyTheme("EMBER", "Ember", "Warm and dim, like a cinema. Kind to the eyes at night.", SkyPalettes.Ember),
    SkyTheme("INK", "Ink", "True black for OLED screens. Lights off.", SkyPalettes.Ink),
    SkyTheme("PAPER", "Paper", "Warm off-white for daylight, without the glare.", SkyPalettes.Paper),
    SkyTheme("MIST", "Mist", "Soft grey-blue light, dimmer than Paper.", SkyPalettes.Mist),
)

internal val LocalSkyTheme = staticCompositionLocalOf { skyThemes.first() }

internal object SkyThemeStore {
    private val preferences = Preferences.userNodeForPackage(SkyThemeStore::class.java).node("appearance")

    /**
     * The themes of earlier builds (M3's five, and the nine before M3), by the nearest new one. The saved value is not
     * rewritten: it changes only when a theme is picked, so an earlier build still finds its own.
     */
    private val earlier = mapOf(
        "DARK" to "GRAPHITE", "ADAPTIVE" to "GRAPHITE", "MIDNIGHT" to "DUSK", "OLED" to "INK", "LIGHT" to "PAPER",
        "LIQUID" to "GRAPHITE", "SKYWING_CRYSTAL_DARK" to "GRAPHITE",
        "SKYWING_AURORA_LIGHT" to "PAPER", "LIQUID_GLASS" to "PAPER",
        "AMOLED" to "INK", "SLATE" to "DUSK",
        "ADAPTIVE_GLOW" to "GRAPHITE", "ADAPTIVE_MIDNIGHT" to "GRAPHITE", "ADAPTIVE_VIVID" to "GRAPHITE",
    )

    /** The theme a saved id stands for; Graphite for none or an unknown one. */
    fun themeFor(id: String?): SkyTheme {
        val current = earlier[id] ?: id
        return skyThemes.firstOrNull { it.id == current } ?: skyThemes.first()
    }

    fun load(): SkyTheme = themeFor(runCatching { preferences.get("theme", null) }.getOrNull())

    fun save(theme: SkyTheme) {
        runCatching {
            preferences.put("theme", theme.id)
            preferences.flush()
        }
    }
}

/** Material's colour roles from the tokens, so Material parts (menus, dialogs, fields, switches) use the same layers. */
internal fun SkyTheme.colorScheme(): ColorScheme {
    val c = colors
    return (if (c.light) lightColorScheme() else darkColorScheme()).copy(
        primary = c.accent,
        onPrimary = c.onAccent,
        primaryContainer = c.accentSubtle,
        onPrimaryContainer = c.text,
        secondary = c.accent,
        onSecondary = c.onAccent,
        secondaryContainer = c.accentSubtle,
        onSecondaryContainer = c.text,
        tertiary = c.accent,
        onTertiary = c.onAccent,
        background = c.base,
        onBackground = c.text,
        surface = c.layer1,
        onSurface = c.text,
        surfaceVariant = c.layer2,
        onSurfaceVariant = c.textSecondary,
        // Flat layers: no tint for raised surfaces.
        surfaceTint = Color.Transparent,
        surfaceDim = c.base,
        surfaceBright = c.layer3,
        surfaceContainerLowest = c.base,
        surfaceContainerLow = c.layer1,
        surfaceContainer = c.layer3,
        surfaceContainerHigh = c.layer3,
        surfaceContainerHighest = c.control,
        error = c.danger,
        onError = c.onAccent,
        outline = c.text.copy(alpha = 0.35f),
        outlineVariant = c.stroke,
        scrim = c.scrim,
    )
}

/** A flat panel (plan 6.2): layer 2, or [color], with the theme's 1 px edge. No glass, no blur. */
@Composable
internal fun Modifier.skyPanel(shape: Shape = RoundedCornerShape(SkyRadius.panel), color: Color? = null): Modifier {
    val c = LocalSkyTheme.current.colors
    return this.clip(shape).background(color ?: c.layer2).border(1.dp, c.stroke, shape)
}
