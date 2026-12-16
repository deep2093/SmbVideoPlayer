package com.deepak.videolibrary.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/** The screens the small pictures stand for: a phone held upright, under its bars, and a tablet held upright. */
private val PHONE_SCREEN = DpSize(411.dp, 914.dp)
private val PHONE_BARS = 88.dp
private val TABLET_SCREEN = DpSize(1056.dp, 1691.dp)

/**
 * One of the banner's two sizes (owner, 2026-12-17: Standard, Bigger and XL "with visual thumbnail previews"): a small
 * picture of each to pick from, in which the banner is as tall as [bannerHeight] makes it. The pictures are of a
 * [phone] or else of a tablet, lying on its side with [landscape].
 */
@Composable
internal fun BannerSizeRow(
    title: String,
    note: String,
    phone: Boolean,
    landscape: Boolean,
    selected: BannerSize,
    enabled: Boolean,
    onSelect: (BannerSize) -> Unit,
) {
    val haptics = rememberHaptics()
    val ink = MaterialTheme.colorScheme.onSurface
    val corner = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 10.dp).alpha(if (enabled) 1f else ROW_DISABLED_ALPHA),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (choice in BannerSize.entries) {
                val active = choice == selected
                Column(
                    Modifier.weight(1f, fill = false).widthIn(max = 150.dp).fillMaxWidth()
                        .clip(corner).background(ink.copy(alpha = if (active) 0.14f else 0.04f))
                        .border(2.dp, if (active) ink else ink.copy(alpha = 0.14f), corner)
                        .selectable(selected = active, enabled = enabled, role = Role.RadioButton) {
                            if (!active) {
                                haptics.tick()
                                onSelect(choice)
                            }
                        }
                        .semantics { contentDescription = "$title, ${choice.label}" }
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Box(Modifier.height(100.dp), contentAlignment = Alignment.Center) { SmallScreen(choice, phone, landscape) }
                    Text(
                        choice.label, modifier = Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** What the banner is drawn in on the small screens. */
internal fun bannerTint(look: LibraryTheme): Color = look.accent

/** A small screen: the banner at its head, fading at its foot as the real one does, and films under it. */
@Composable
private fun SmallScreen(choice: BannerSize, phone: Boolean, landscape: Boolean) {
    val look = LocalLibraryTheme.current
    val upright = if (phone) PHONE_SCREEN else TABLET_SCREEN
    val screen = if (landscape) DpSize(upright.height, upright.width) else upright
    val share = bannerHeight(screen.width, screen.height, bleed = true, rise = if (phone) PHONE_BARS else 0.dp, size = choice) / screen.height
    val banner = bannerTint(look)
    val ink = MaterialTheme.colorScheme.onSurface
    val corner = RoundedCornerShape(8.dp)
    Canvas(
        Modifier.height(if (landscape) 53.dp else 100.dp).aspectRatio(screen.width / screen.height, matchHeightConstraintsFirst = true)
            .clip(corner).background(look.background).border(1.dp, ink.copy(alpha = 0.34f), corner),
    ) {
        val foot = size.height * share
        drawRect(Brush.verticalGradient(0f to banner, 0.78f to banner, 1f to banner.copy(alpha = 0f), endY = foot), size = Size(size.width, foot))
        val edge = 4.dp.toPx()
        val film = Size((size.width - edge * 2 - 3.dp.toPx()) / 2, 11.dp.toPx())
        for (row in 0..1) for (column in 0..1) {
            drawRoundRect(
                ink.copy(alpha = if (row == 0) 0.3f else 0.2f),
                Offset(edge + column * (film.width + 3.dp.toPx()), foot + edge + row * (film.height + edge)),
                film, CornerRadius(3.dp.toPx()),
            )
        }
    }
}
