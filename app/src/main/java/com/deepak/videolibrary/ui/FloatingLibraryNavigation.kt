package com.deepak.videolibrary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.snap
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The floating navigation bar: glass, paper, or a solid pill. The glass styles use a rim and a rounded "lens"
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
    resume: (@Composable () -> Unit)? = null,
    onSelect: (Int) -> Unit,
) {
    val theme = LocalLibraryTheme.current
    val glass = theme.glass
    val shape = dockShape(theme.studio)
    val motion = theme.studio == null || LocalStudioMotion.current
    val shadowAlpha = if (theme.light) 0.35f else 1f
    // At the top the bar never shrinks, whatever it is told.
    val small = shrunk && !atTop
    val shrink by animateFloatAsState(if (small) 1f else 0f, if (motion) spring(dampingRatio = 0.78f, stiffness = 380f) else snap(), label = "bar shrink")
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
        val surface = droplet ?: if (theme.studio != null && !liquid) Modifier.studioDock(theme, shape)
        else if (glass) Modifier.glassChrome(shape, hazeState, elevation = 20.dp)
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
        // Keep the compact tab at the start edge, including in RTL. Leave narrow windows unobstructed.
        val leading = itemWidth + inset * 2 + 10.dp
        if (small && resume != null && theme.studio == StudioStyle.LAGOON_GLASS && full - leading >= 208.dp && shrink >= 0.97f) {
            Box(Modifier.align(Alignment.BottomStart).padding(start = leading).width(full - leading)) { resume() }
        }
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
                    NavTab(icons[index], label, selected == index, glass, theme, Modifier.weight(1f), index = index, ownLens = film == null, beside = beside) { haptics.tick(); onSelect(index) }
                }
            }
            if (shrink > 0.01f) {
                NavTab(
                    icons[selected], labels[selected], true, glass, theme,
                    Modifier.width(itemWidth).graphicsLayer { alpha = shrink },
                    // The pill is the chosen page itself: in the liquid looks it is clear glass, with no white film on it.
                    index = selected, ownLens = film == null,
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
    index: Int,
    ownLens: Boolean = true,
    /** At the top of a tablet: the name beside the symbol, in a lower tab. */
    beside: Boolean = false,
    onClick: () -> Unit,
) {
    if (theme.studio != null) {
        StudioNavTab(icon, label, isSelected, theme, modifier, index, ownLens, beside, onClick)
        return
    }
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
    val style = theme.studio
    val railShape = if (style == StudioStyle.REDLINE) RectangleShape else RoundedCornerShape(28.dp)
    val container = when {
        style != null && style != StudioStyle.LAGOON_GLASS -> Modifier.studioDock(theme, railShape)
        theme.glass -> Modifier.glassPanel(RoundedCornerShape(28.dp))
        else -> Modifier.background(MaterialTheme.colorScheme.background)
    }
    val railInk = if (style == StudioStyle.SUGAR_POP || style == StudioStyle.FIESTA) Color.White else MaterialTheme.colorScheme.onSurface
    val railMuted = if (style != null) railInk.copy(alpha = 0.84f) else MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.then(container).padding(16.dp)) {
        AppIconMark(40.dp, Modifier.padding(top = 12.dp, bottom = 12.dp))
        Text(APP_NAME, color = railInk, style = MaterialTheme.typography.titleMedium)
        Text("SMB media", style = MaterialTheme.typography.bodySmall, color = railMuted)
        Spacer(Modifier.height(32.dp))
        labels.forEachIndexed { index, label ->
            if (index == labels.lastIndex) Spacer(Modifier.weight(1f))
            val stripe = when {
                selected != index -> Color.Transparent
                style != null -> dockSelection(theme, index)
                theme.glass -> theme.accentSurface
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            val ink = when {
                selected != index -> railMuted
                style != null -> studioInk(stripe)
                else -> railInk
            }
            val tabShape = dockShape(style)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(tabShape)
                    .background(stripe)
                    .then(if (selected == index && theme.glass && style == null) Modifier.frostedEdge(tabShape) else Modifier)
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

private fun dockShape(style: StudioStyle?): Shape = when (style) {
    StudioStyle.REDLINE -> RectangleShape
    StudioStyle.NIGHTWAVE -> RoundedCornerShape(20.dp)
    StudioStyle.FIESTA -> RoundedCornerShape(26.dp)
    else -> RoundedCornerShape(50)
}

private fun dockSelection(theme: LibraryTheme, index: Int): Color = when (theme.studio) {
    StudioStyle.REDLINE -> Color(0xFFDB1B2B)
    StudioStyle.SUGAR_POP -> Color(0xFFFFDE52)
    StudioStyle.NIGHTWAVE -> if (theme.light) theme.accent else Color(0xFFD4FF46)
    StudioStyle.FIESTA -> theme.studioColor(index)
    else -> theme.accent
}

/** Opaque docks use the same colours on tablet rails. Keep selected labels readable in both modes. */
private fun Modifier.studioDock(theme: LibraryTheme, shape: Shape): Modifier = when (theme.studio) {
    StudioStyle.REDLINE -> drawBehind {
        val drop = 3.dp.toPx()
        drawRect(theme.ink, topLeft = Offset(drop, drop), size = size)
    }.background(theme.menu).border(2.dp, theme.ink, shape).clip(shape)
    StudioStyle.SUGAR_POP -> shadow(10.dp, shape).clip(shape).background(Color(0xFF311C43))
    StudioStyle.NIGHTWAVE -> clip(shape).background(theme.menu).border(1.dp, theme.ink.copy(alpha = 0.16f), shape)
    StudioStyle.FIESTA -> shadow(9.dp, shape).clip(shape)
        .background(Brush.linearGradient(listOf(Color(0xFF1635A1), Color(0xFF15104B))))
        .border(1.dp, Color.White.copy(alpha = 0.34f), shape)
    else -> this
}

@Composable
private fun StudioNavTab(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    theme: LibraryTheme,
    modifier: Modifier,
    index: Int,
    ownLens: Boolean,
    beside: Boolean,
    onClick: () -> Unit,
) {
    val style = theme.studio
    val marker = dockSelection(theme, index)
    val pop = style == StudioStyle.SUGAR_POP
    val paper = style == StudioStyle.REDLINE
    val glass = style == StudioStyle.LAGOON_GLASS
    val fiesta = style == StudioStyle.FIESTA
    val shape = if (paper) RectangleShape else RoundedCornerShape(50)
    val motion = LocalStudioMotion.current
    val focus by animateFloatAsState(
        if (selected) 1f else 0f, if (motion) tween(if (paper) 160 else 280) else snap(), label = "dock focus",
    )
    val base = if (pop || fiesta) Color.White else theme.ink
    val labelInk = when {
        pop && selected -> studioInk(marker)
        glass && selected -> if (theme.light) Color(0xFF003D56) else Color(0xFFBDFBFF)
        style == StudioStyle.NIGHTWAVE && selected -> marker
        selected || paper -> base
        else -> base.copy(alpha = 0.87f)
    }
    val plate = when {
        !selected -> Modifier
        pop -> Modifier.background(marker, shape)
        glass && ownLens -> Modifier.background(theme.accentSurface, shape).frostedEdge(shape)
        else -> Modifier
    }
    if (beside) {
        val ink = if (selected && !glass) studioInk(marker) else labelInk
        Row(
            modifier.heightIn(min = 44.dp).clip(shape)
                .then(if (selected && !glass) Modifier.background(marker, shape) else plate)
                .selectable(selected, role = Role.Tab, onClick = onClick).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DepthIcon(icon, null, tint = ink, modifier = Modifier.size(20.dp).graphicsLayer {
                val lift = if (selected) 4f * focus * (1f - focus) else 0f
                scaleX = 1f + 0.13f * lift
                scaleY = scaleX
            })
            DepthText(label, color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    Column(
        modifier.heightIn(min = 56.dp).clip(shape).then(plate)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        val badge = when {
            !selected || glass || pop -> Modifier
            paper -> Modifier.drawBehind {
                val drop = 2.dp.toPx()
                drawRect(theme.ink, topLeft = Offset(drop, drop), size = size)
            }.background(marker).border(2.dp, theme.ink)
            else -> Modifier.background(marker, shape)
        }
        val iconInk = if (selected && !glass && !pop) studioInk(marker) else labelInk
        Box(
            Modifier.widthIn(max = 52.dp).fillMaxWidth().height(if (glass || pop) 25.dp else 30.dp)
                .graphicsLayer {
                    // A one-shot stamp, bounce or tilt. No idle work or changes to hit targets.
                    val lift = if (selected) 4f * focus * (1f - focus) else 0f
                    rotationZ = lift * when {
                        pop -> 12f
                        fiesta -> -14f
                        paper -> -5f
                        else -> 0f
                    }
                    scaleX = 1f + lift * if (paper) -0.10f else 0.075f
                    scaleY = 1f + lift * if (fiesta || paper) -0.18f else 0.075f
                    translationY = -lift * (if (fiesta || pop) 4.dp else 1.dp).toPx()
                }
                .then(badge),
            contentAlignment = Alignment.Center,
        ) {
            if (glass) DepthIcon(icon, null, iconInk, Modifier.size(22.dp))
            else Icon(icon, null, Modifier.size(22.dp), tint = iconInk)
        }
        val textStyle = MaterialTheme.typography.labelSmall.copy(
            fontSize = if (paper) 10.sp else 11.sp,
            letterSpacing = if (paper) 0.1.sp else 0.sp,
            fontWeight = if (selected || paper) FontWeight.Bold else FontWeight.Medium,
        )
        if (glass) DepthText(label, labelInk, textStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Text(label, color = labelInk, style = textStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
