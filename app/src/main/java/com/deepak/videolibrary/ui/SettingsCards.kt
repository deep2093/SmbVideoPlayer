package com.deepak.videolibrary.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/** Settings-only styling: always resolve colours from the active app theme. */
@Composable
internal fun settingsCardBorder(emphasised: Boolean = false): BorderStroke {
    val colors = MaterialTheme.colorScheme
    return BorderStroke(if (emphasised) 2.dp else 1.dp, lerp(colors.tertiary, colors.onSurface, 0.50f).copy(alpha = 1f))
}

@Composable
private fun settingsPanelColor(): Color {
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    return if (LocalLibraryTheme.current.light) lerp(surface, Color.White, 0.42f)
        else lerp(surface, Color.Black, 0.22f)
}

@Composable
internal fun SettingsPanel(modifier: Modifier = Modifier, emphasised: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val theme = LocalLibraryTheme.current
    if (theme.grouped) {
        // One UI style: a raised rounded group (a slightly stronger fill when expanded/emphasised). Since 14 Nov 2026
        // the group catches a little light: a touch brighter at the top than the bottom, and a faint rim, so it
        // reads as a raised surface instead of a flat dark block.
        val shape = RoundedCornerShape(26.dp)
        val base = theme.panelFill ?: theme.surface
        val fill = if (emphasised) lerp(base, Color.White, 0.04f) else base
        val top = lerp(fill, Color.White, 0.045f).copy(alpha = fill.alpha)
        val rim = Color.White.copy(alpha = 0.07f)
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
            Column(
                modifier.fillMaxWidth().clip(shape)
                    .background(Brush.verticalGradient(listOf(top, fill)))
                    .border(BorderStroke(1.dp, rim), shape)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), content = content,
            )
        }
        return
    }
    if (theme.flat) {
        // Calm: a flat group on the page, set apart only by a hairline below it.
        val line = colors.outlineVariant
        Column(
            modifier.fillMaxWidth()
                .drawBehind { drawLine(line, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), 1.dp.toPx()) }
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), content = content,
        )
        return
    }
    if (theme.studio != null || theme.glass) {
        val panel = if (theme.studio != null) {
            modifier.fillMaxWidth().studioPanel(if (emphasised) 1 else 0)
        } else {
            val shape = RoundedCornerShape(15.dp)
            modifier.fillMaxWidth().glassPanel(shape)
                .then(if (emphasised) Modifier.glassRim(shape, strength = 1.6f) else Modifier)
        }
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
            Column(
                panel.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), content = content,
            )
        }
        return
    }
    val base = settingsPanelColor()
    // Glass gets a subtle specular wash. Reduced transparency and solid themes stay opaque.
    val top = if (theme.glass && !theme.reduceTransparency) lerp(base, colors.onSurface, 0.025f) else base
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(15.dp),
        color = Color.Transparent, contentColor = colors.onSurface, border = settingsCardBorder(emphasised)) {
        Column(Modifier.background(Brush.verticalGradient(listOf(top, base))).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/** One UI style icon colours, by the same kinds as [settingsIcon]. */
internal fun settingsIconColor(title: String): Color = when {
    title.contains("drive", true) -> Color(0xFF2F7CF6)
    title.contains("banner", true) -> Color(0xFF6366F1)
    title.contains("layout", true) -> Color(0xFF0EA5E9)
    title.contains("key", true) || title.contains("Server", true) -> Color(0xFF3E8BFF)
    title.contains("remote", true) || title.contains("VPN", true) -> Color(0xFF14B8A6)
    title.contains("Connection", true) || title.contains("online", true) -> Color(0xFF2F7CF6)
    title.contains("review", true) -> Color(0xFFFF8A00)
    title.contains("provider", true) || title.contains("advanced", true) -> Color(0xFF8B5CF6)
    title.contains("theme", true) || title.contains("Look", true) || title.contains("Appearance", true) -> Color(0xFFEC4899)
    title.contains("portrait", true) -> Color(0xFFF43F5E)
    title.contains("artwork", true) || title.contains("poster", true) || title.contains("cover", true) -> Color(0xFFF97316)
    title.contains("thumbnail", true) -> Color(0xFFEAB308)
    title.contains("refresh", true) || title.contains("Sync", true) -> Color(0xFF22C55E)
    title.contains("scan", true) || title.contains("Library", true) -> Color(0xFF10B981)
    title.contains("hidden", true) -> Color(0xFF64748B)
    title.contains("grid", true) || title.contains("tabs", true) || title.contains("folder", true) -> Color(0xFF0EA5E9)
    title.contains("backup", true) || title.contains("restore", true) -> Color(0xFF6366F1)
    title.contains("diagnostic", true) || title.contains("Performance", true) -> Color(0xFF94A3B8)
    title.contains("new", true) -> Color(0xFFF59E0B)
    else -> Color(0xFF3E8BFF)
}

internal fun settingsIcon(title: String): ImageVector = when {
    title.contains("drive", true) -> Icons.Outlined.Storage
    title.contains("banner", true) -> Icons.Outlined.VideoLibrary
    title.contains("layout", true) -> Icons.Outlined.GridView
    title.contains("Server", true) -> Icons.Outlined.Dns
    title.contains("key", true) -> Icons.Outlined.Key
    title.contains("remote", true) || title.contains("VPN", true) -> Icons.Outlined.VpnKey
    title.contains("review", true) -> Icons.Outlined.RateReview
    title.contains("Automatic artwork", true) -> Icons.Outlined.AutoAwesome
    title.contains("provider", true) -> Icons.Outlined.Layers
    title.contains("online", true) || title.contains("Connection", true) -> Icons.Outlined.Language
    title.contains("theme", true) || title.contains("Look", true) || title.contains("Appearance", true) -> Icons.Outlined.Palette
    title.contains("portrait", true) -> Icons.Outlined.Person
    title.contains("thumbnail", true) -> Icons.Outlined.PhotoLibrary
    title.contains("artwork", true) || title.contains("poster", true) || title.contains("cover", true) -> Icons.Outlined.Image
    title.contains("refresh", true) || title.contains("Sync", true) -> Icons.Outlined.Sync
    title.contains("scan", true) -> Icons.Outlined.Search
    title.contains("hidden", true) -> Icons.Outlined.VisibilityOff
    title.contains("grid", true) -> Icons.Outlined.GridView
    title.contains("tabs", true) -> Icons.Outlined.Tab
    title.contains("Library", true) -> Icons.Outlined.VideoLibrary
    title.contains("backup", true) || title.contains("restore", true) -> Icons.Outlined.Backup
    title.contains("Performance", true) -> Icons.Outlined.Speed
    title.contains("diagnostic", true) || title.contains("advanced", true) -> Icons.Outlined.Tune
    title.contains("folder", true) || title.contains("files", true) -> Icons.Outlined.Folder
    title.contains("Video", true) || title == "Player" -> Icons.Outlined.PlayCircleOutline
    title.contains("new", true) -> Icons.Outlined.NewReleases
    else -> Icons.Outlined.Settings
}

/**
 * The colour of a setting's icon in the current theme: the full colour on Onyx's round tiles; softened towards the
 * text colour on Calm; a little deeper on light glass and a little lighter on dark glass, so it reads on either.
 */
@Composable
internal fun settingsIconTint(title: String): Color {
    val theme = LocalLibraryTheme.current
    val color = settingsIconColor(title)
    return when {
        theme.grouped -> color
        theme.flat -> lerp(color, theme.inkSecondary, 0.35f)
        theme.light -> lerp(color, Color.Black, 0.22f)
        else -> lerp(color, Color.White, 0.18f)
    }
}

/** A setting's symbol and colour on the vivid tiles of Cinema Glass and Cinema Droplet. */
internal class SettingsGlyph(val icon: ImageVector, val color: Color)

/**
 * Cinema Glass and Cinema Droplet (owner, 2026-12-16: "more colorfull modern looking icons"): each page has a rounded
 * symbol and a strong colour of its own, no two alike within a group. A title not listed here keeps the symbol and the
 * colour the other themes give it.
 */
internal fun settingsGlyph(title: String): SettingsGlyph = when (title) {
    "Network drive" -> SettingsGlyph(Icons.Rounded.Storage, Color(0xFF0A84FF))
    "SkyWing Server" -> SettingsGlyph(Icons.Rounded.Dns, Color(0xFF5E5CE6))
    "Remote access" -> SettingsGlyph(Icons.Rounded.VpnLock, Color(0xFF14B8A6))
    "Scan" -> SettingsGlyph(Icons.Rounded.Radar, Color(0xFF2FB24C))
    "Hidden items" -> SettingsGlyph(Icons.Rounded.VisibilityOff, Color(0xFF6E6E73))
    "Artwork" -> SettingsGlyph(Icons.Rounded.Image, Color(0xFFFF9500))
    "Online matching" -> SettingsGlyph(Icons.Rounded.TravelExplore, Color(0xFF32ADE6))
    "Player" -> SettingsGlyph(Icons.Rounded.PlayCircle, Color(0xFFFF375F))
    "Theme" -> SettingsGlyph(Icons.Rounded.Palette, Color(0xFFFF2D55))
    "Videos banner" -> SettingsGlyph(Icons.Rounded.ViewCarousel, Color(0xFFBF5AF2))
    "Layout" -> SettingsGlyph(Icons.Rounded.GridView, Color(0xFFFF6B4A))
    "Backup" -> SettingsGlyph(Icons.Rounded.SettingsBackupRestore, Color(0xFF5856D6))
    "Diagnostics" -> SettingsGlyph(Icons.Rounded.MonitorHeart, Color(0xFFFF453A))
    "What's new" -> SettingsGlyph(Icons.Rounded.AutoAwesome, Color(0xFFFFB000))
    "Review matches" -> SettingsGlyph(Icons.Rounded.FactCheck, Color(0xFFFF9500))
    "Movie posters" -> SettingsGlyph(Icons.Rounded.Movie, Color(0xFFFF375F))
    "Performer portraits" -> SettingsGlyph(Icons.Rounded.Face, Color(0xFFBF5AF2))
    else -> SettingsGlyph(settingsIcon(title), settingsIconColor(title))
}

/**
 * The vivid tile: a rounded square filled with the setting's colour, lighter at its head than at its foot, a soft
 * gloss over its upper half and a bright rim along its top like the glass around it, and the symbol in white.
 */
@Composable
private fun VividIconTile(glyph: SettingsGlyph, size: androidx.compose.ui.unit.Dp) {
    val shape = RoundedCornerShape(size * 0.3f)
    Box(
        Modifier.size(size).clip(shape)
            .background(Brush.verticalGradient(listOf(lerp(glyph.color, Color.White, 0.26f), glyph.color, lerp(glyph.color, Color.Black, 0.16f))))
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.24f), Color.Transparent), endY = this.size.height * 0.55f),
                    size = androidx.compose.ui.geometry.Size(this.size.width, this.size.height * 0.55f),
                )
            }
            .border(BorderStroke(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.5f), Color.White.copy(alpha = 0.06f)))), shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(glyph.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.6f))
    }
}

@Composable
internal fun SettingsIconTile(title: String, size: androidx.compose.ui.unit.Dp = 32.dp) {
    val theme = LocalLibraryTheme.current
    if (theme.studio != null) {
        val index = SETTINGS_PAGES.indexOfFirst { it.title == title }.coerceAtLeast(0)
        val colour = theme.studioColor(index)
        val shape = when (theme.studio) {
            StudioStyle.LAGOON_GLASS, StudioStyle.SUGAR_POP -> CircleShape
            else -> MaterialTheme.shapes.small
        }
        val fill = when (theme.studio) {
            StudioStyle.LAGOON_GLASS -> lerp(theme.menu, colour, 0.32f)
            StudioStyle.NIGHTWAVE -> lerp(theme.menu, colour, 0.23f)
            else -> colour
        }
        Box(
            Modifier.size(size).background(fill, shape)
                .then(if (theme.studio == StudioStyle.REDLINE) Modifier.border(2.dp, theme.ink, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(settingsGlyph(title).icon, contentDescription = null, tint = studioInk(fill), modifier = Modifier.size(size * 0.6f))
        }
        return
    }
    if (theme.liquid) {
        VividIconTile(settingsGlyph(title), size)
        return
    }
    if (LocalLibraryTheme.current.grouped) {
        // One UI style: a colourful circle with a white symbol, a colour per kind of setting.
        Box(Modifier.size(36.dp).clip(CircleShape).background(settingsIconColor(title)), contentAlignment = Alignment.Center) {
            Icon(settingsIcon(title), contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        return
    }
    if (LocalLibraryTheme.current.flat) {
        // Calm: a plain line icon, no tile, in a soft version of the setting's colour.
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Icon(settingsIcon(title), contentDescription = null, tint = settingsIconTint(title), modifier = Modifier.size(20.dp))
        }
        return
    }
    // Glass themes: a see-through tile tinted with the setting's colour, the symbol in that colour.
    val light = LocalLibraryTheme.current.light
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
            .background(settingsIconColor(title).copy(alpha = if (light) 0.16f else 0.26f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(settingsIcon(title), contentDescription = null, tint = settingsIconTint(title), modifier = Modifier.size(19.dp))
    }
}

@Composable
internal fun SettingsHeader(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { content() }
}

@Composable
internal fun SettingsGroupHeading(title: String) {
    SettingsHeader {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(settingsIcon(title), contentDescription = null, tint = settingsIconTint(title), modifier = Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun SettingsStaticCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    SettingsPanel(Modifier.padding(vertical = 1.dp)) {
        SettingsGroupHeading(title)
        content()
    }
}

/** Keep the existing single-open-group navigation and persistence. */
@Composable
internal fun SettingsAccordion(
    vm: LibraryViewModel, page: String, id: String, title: String, summary: String,
    initialOpen: Boolean = false, enabled: Boolean = true, splitContent: Boolean = false, content: @Composable ColumnScope.() -> Unit,
) {
    val expanded = vm.ui.accordionOpen(page, id, initialOpen)
    val toggle = settingsClick { vm.ui.setAccordionOpen(page, id, !expanded) }
    Column(Modifier.fillMaxWidth()) {
        SettingsPanel(Modifier.padding(vertical = 1.dp), emphasised = expanded) {
            SettingsHeader {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                    .clickable(enabled = enabled, role = Role.Button, onClick = toggle),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(settingsIcon(title), contentDescription = null, tint = settingsIconTint(title), modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(title, style = MaterialTheme.typography.titleMedium,
                            color = LocalContentColor.current)
                        Text(summary, style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current)
                    }
                    Icon(if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                        contentDescription = null, tint = LocalContentColor.current)
                }
            }
            if (expanded && enabled && !splitContent) content()
        }
        if (expanded && enabled && splitContent) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
        }
    }
}

