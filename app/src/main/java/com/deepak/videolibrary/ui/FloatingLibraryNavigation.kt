package com.deepak.videolibrary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The floating navigation bar: a rounded capsule in every theme, with a soft shadow, a rim and a rounded "lens"
 * behind the selected tab. Glass themes also blur the content scrolling underneath ([hazeState]), tinted dark
 * enough that labels stay readable; other themes use their own opaque surface.
 */
@Composable
internal fun FloatingLibraryNavigation(
    selected: Int,
    labels: List<String>,
    icons: List<ImageVector>,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    /** Scrolled down (Pixallery's shrinking bar): only the page you're on, in a pill; tapping it calls [onExpand]. */
    shrunk: Boolean = false,
    onExpand: () -> Unit = {},
    /**
     * Floating at the top of the window ("Bar position" in Settings): it never shrinks, and where there is room (a
     * tablet) it is a lower, slightly wider bar with each tab's name beside its symbol.
     */
    atTop: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val theme = LocalLibraryTheme.current
    val glass = theme.glass
    val shape = RoundedCornerShape(percent = 50)
    val shadowAlpha = if (theme.light) 0.35f else 1f
    // At the top the bar never shrinks, whatever it is told.
    val small = shrunk && !atTop
    val shrink by animateFloatAsState(if (small) 1f else 0f, spring(dampingRatio = 0.78f, stiffness = 380f), label = "bar shrink")
    val haptics = rememberHaptics()
    // Cinema Glass: one film of glass marks the chosen tab; it slides between tabs and follows a dragging finger.
    val liquid = theme.liquid && glass
    val dock = remember { LiquidDockState() }
    val film = if (liquid) rememberLiquidFilm(selected, dock) else null
    val inset = 6.dp
    // The bar's place takes the window's whole width: the bar lies in its middle, and as it shrinks the pill goes to
    // the corner the page starts at (owner, 2026-12-16: "shrinking bottom bar stay in the middle on tab"). On a phone
    // the bar is as wide as its place, so nothing there has moved.
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val beside = atTop && tabNamesBeside(maxWidth)
        val full = minOf(maxWidth, dockWidth(beside))
        val slackPx = with(LocalDensity.current) { (maxWidth - full).toPx() }
        val itemWidth = (full - inset * 2) / labels.size
        val droplet = if (film != null) cinemaDropletSurface(shape, film, labels.size, inset, itemWidth) else null
        // The droplet renders the bar and selection together. Keep the existing fallback and all other themes.
        val surface = droplet ?: if (glass) Modifier.glassChrome(shape, hazeState, elevation = 20.dp)
        // Calm: a solid toolbar with a hairline edge and no shadow.
        else if (theme.flat) Modifier.clip(shape).background(theme.surface).themedOutline(shape)
        else Modifier
            .shadow(12.dp, shape, ambientColor = Color.Black.copy(alpha = shadowAlpha), spotColor = Color.Black.copy(alpha = shadowAlpha))
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .themedOutline(shape)
        val density = LocalDensity.current
        val fullPx = with(density) { full.toPx() }
        val compactPx = with(density) { (itemWidth + inset * 2).toPx() }
        Box(
            Modifier
                // The bar narrows from its full width to one page's pill (read while laying out, so shrinking never
                // composes it again).
                .layout { measurable, constraints ->
                    val width = (fullPx + (compactPx - fullPx) * shrink).roundToInt().coerceIn(0, constraints.maxWidth)
                    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                    layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(dockStart(slackPx, shrink), 0) }
                }
                .then(surface)
                // A tick each time the film passes onto another tab; lifting the finger chooses that tab.
                .liquidDockDrag(dock, selected, labels.size, inset = inset, enabled = liquid && !small, onCross = { haptics.tick() }, onSelect = onSelect)
                .padding(inset),
        ) {
            // The whole bar, kept at full width and clipped by the glass as it narrows, fading out; hidden from
            // screen readers while shrunk.
            Row(
                Modifier
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    .requiredWidth(full - inset * 2)
                    .graphicsLayer { alpha = 1f - shrink }
                    .then(
                        // Inside the row's own layer, so it fades with the row as the bar shrinks.
                        if (film != null && droplet == null) Modifier.liquidFilm(film, labels.size, theme.accentSurface, theme.rim) else Modifier,
                    )
                    .then(if (small) Modifier.clearAndSetSemantics { } else Modifier),
            ) {
                labels.forEachIndexed { index, label ->
                    NavTab(icons[index], label, selected == index, glass, theme, Modifier.weight(1f), ownLens = film == null, beside = beside) { haptics.tick(); onSelect(index) }
                }
            }
            if (shrink > 0.01f) {
                NavTab(
                    icons[selected], labels[selected], true, glass, theme,
                    Modifier.width(itemWidth).graphicsLayer { alpha = shrink },
                    // The pill is the chosen page itself: in the liquid looks it is clear glass, with no white film on it.
                    ownLens = film == null,
                    onClick = { haptics.tick(); onExpand() },
                )
            }
        }
    }
}

/** The widest the bar is: as it always was; a little wider where names sit beside symbols (at the top of a tablet). */
internal fun dockWidth(namesBeside: Boolean) = if (namesBeside) 560.dp else 428.dp

/**
 * How far from its place's start edge the bar begins, in pixels: in the middle of the room beside it ([slack]) while
 * whole ([shrink] 0), at the start edge when shrunk to a pill ([shrink] 1).
 */
internal fun dockStart(slack: Float, shrink: Float): Int = (slack.coerceAtLeast(0f) / 2f * (1f - shrink.coerceIn(0f, 1f))).roundToInt()

/**
 * One tab of the bar: icon and name; the chosen one sits in the frosted lens. [ownLens] false: the bar draws one
 * sliding film for the chosen tab instead (Cinema Glass), so the tab paints none of its own.
 */
@Composable
private fun NavTab(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    glass: Boolean,
    theme: LibraryTheme,
    modifier: Modifier,
    ownLens: Boolean = true,
    /** At the top of a tablet: the name beside the symbol, in a lower tab. */
    beside: Boolean = false,
    onClick: () -> Unit,
) {
    // Frosted selection (Pixallery): a see-through white film with a fine bright edge, not a colour.
    val lensColor = when {
        !isSelected || !ownLens -> Color.Transparent
        glass -> theme.accentFill ?: theme.accent.copy(alpha = 0.3f)
        else -> theme.accent.copy(alpha = 0.22f)
    }
    val lens by animateColorAsState(
        lensColor,
        animationSpec = tween(220),
        label = "nav_lens",
    )
    val ink = when {
        // Cinema Glass and Cinema Droplet: the chosen tab in the theme's blue, as on an iPhone (owner, 2026-12-16).
        theme.liquid && isSelected -> theme.accent
        glass && isSelected -> theme.ink
        isSelected -> theme.accent
        glass -> theme.ink.copy(alpha = 0.82f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val tab = modifier.heightIn(min = if (beside) 44.dp else 56.dp)
        .clip(RoundedCornerShape(percent = 50)).background(lens)
        .then(if (isSelected && glass && ownLens) Modifier.frostedEdge(RoundedCornerShape(percent = 50)) else Modifier)
        .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
    if (beside) {
        Row(
            tab.padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DepthIcon(icon, null, tint = ink, modifier = Modifier.size(20.dp))
            DepthText(label, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Column(
            tab.padding(horizontal = 2.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            DepthIcon(icon, null, tint = ink, modifier = Modifier.size(22.dp))
            DepthText(label, color = ink, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun LibrarySidebar(
    selected: Int,
    labels: List<String>,
    icons: List<ImageVector>,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val theme = LocalLibraryTheme.current
    val haptics = rememberHaptics()
    Column(modifier.then(if (theme.glass) Modifier.glassPanel(RoundedCornerShape(28.dp))
    else Modifier.background(MaterialTheme.colorScheme.background)).padding(16.dp)) {
        AppIconMark(40.dp, Modifier.padding(top = 12.dp, bottom = 12.dp))
        Text(APP_NAME, style = MaterialTheme.typography.titleMedium)
        Text("SMB media", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(32.dp))
        labels.forEachIndexed { index, label ->
            if (index == labels.lastIndex) Spacer(Modifier.weight(1f))
            val ink = if (selected == index) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(percent = 50))
                    .background(if (selected == index) (if (theme.glass) theme.accentSurface else MaterialTheme.colorScheme.surfaceVariant) else Color.Transparent)
                    .then(if (selected == index && theme.glass) Modifier.frostedEdge(RoundedCornerShape(percent = 50)) else Modifier)
                    .selectable(selected = selected == index, role = Role.Tab, onClick = { haptics.tick(); onSelect(index) })
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(icons[index], null, tint = ink, modifier = Modifier.size(22.dp))
                Text(label, color = ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
