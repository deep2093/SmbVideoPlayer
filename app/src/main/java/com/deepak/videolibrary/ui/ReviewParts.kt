package com.deepak.videolibrary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/*
 * The parts every review window is made of (owner, 2026-12-16: "rearrange all the buttons on review screen as
 * currently buttons are all over places ... make it modern without sacrificing functionality ... buttons layout
 * alignment isn't correct"). One window, one card for each thing to decide, and one kind of button at one height, in
 * the same places everywhere:
 *   - the window's title at the top with Close (and Refresh) at its end;
 *   - on each card the name with "Reject all" at its end;
 *   - under each suggestion "Use this" and, below it at the same width, "Not this one";
 *   - at the foot of a card the things to try instead (search, a photo, play a video), side by side.
 * The colours are the theme's own, so the windows follow every look, by day and by night.
 */

/** Every button in a review window is this tall: tall enough to touch, as tall as a field beside it, and they line up. */
internal val REVIEW_BUTTON_HEIGHT = 48.dp
private const val REVIEW_DISABLED_ALPHA = 0.45f

/** What a button is for: the one answer wanted, another thing to do, or throwing suggestions away. */
internal enum class ReviewKind { PRIMARY, QUIET, DECLINE, DANGER }

/**
 * A review window: [title] and [intro] at the top, with [actions] and Close at the end of the title's line, then
 * [content]. No wider than [maxWidth], no taller than nine tenths of the screen.
 */
@Composable
internal fun ReviewWindow(
    title: String,
    intro: String?,
    onClose: () -> Unit,
    maxWidth: Dp = 720.dp,
    category: ReviewCategory = ReviewCategory.ALL,
    /** One step back, at the start of the title's line; null on a window's first (or only) page. */
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    // A dialog has its own Android host. Carry the app’s feedback setting into it.
    val feedback = LocalHapticFeedback.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val theme = LocalLibraryTheme.current
        val studio = theme.studio != null
        val print = theme.studio == StudioStyle.REDLINE
        val shape = if (studio) MaterialTheme.shapes.extraLarge else RoundedCornerShape(28.dp)
        val edge = when {
            print -> theme.ink
            studio -> theme.studioColor(category.swatch).copy(alpha = 0.55f)
            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
        }
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(16.dp).widthIn(max = maxWidth).fillMaxWidth()
                .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.9f).dp)
                .studioEnter(category)
                .border(if (print) 2.dp else 1.dp, edge, shape),
        ) {
            CompositionLocalProvider(LocalReviewCategory provides category, LocalHapticFeedback provides feedback) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onBack != null) ReviewIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                        else if (studio && LocalConfiguration.current.screenWidthDp >= 420) ReviewMark(category)
                        Text(
                            title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        actions()
                        ReviewIconButton(Icons.Rounded.Close, "Close", onClose)
                    }
                    if (intro != null) Text(intro, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    content()
                }
            }
        }
    }
}

/** One thing to decide, on a panel of its own: a faint fill and rim in the theme's own ink, light or dark. */
@Composable
internal fun ReviewCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().reviewPanel(LocalReviewCategory.current.swatch).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/** The panel under a card or a row of these windows, in the theme's own ink ([swatch]: which of a studio look's colours). */
@Composable
internal fun Modifier.reviewPanel(swatch: Int): Modifier {
    if (LocalLibraryTheme.current.studio != null) return studioPanel(swatch)
    val shape = RoundedCornerShape(20.dp)
    val ink = MaterialTheme.colorScheme.onSurface
    return clip(shape).background(ink.copy(alpha = 0.05f)).border(1.dp, ink.copy(alpha = 0.08f), shape)
}

/** A card's first line: what is being decided ([title], with [detail] small under it) and "Reject all" at its end. */
@Composable
internal fun ReviewCardHeader(title: String, detail: String?, enabled: Boolean, onRejectAll: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) {
                Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        ReviewButton("Reject all", onRejectAll, kind = ReviewKind.DANGER, enabled = enabled)
    }
}

/** A review window's button: a pill [REVIEW_BUTTON_HEIGHT] tall, with a symbol before its words if it has one. */
@Composable
internal fun ReviewButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ReviewKind = ReviewKind.QUIET,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val theme = LocalLibraryTheme.current
    val studio = theme.studio != null
    val shape = if (studio) MaterialTheme.shapes.medium else CircleShape
    val fill = when (kind) {
        ReviewKind.PRIMARY -> colors.primary
        ReviewKind.QUIET, ReviewKind.DECLINE -> if (studio) colors.secondaryContainer else colors.onSurface.copy(alpha = 0.1f)
        ReviewKind.DANGER -> colors.error.copy(alpha = 0.14f)
    }
    val ink = when (kind) {
        ReviewKind.PRIMARY -> colors.onPrimary
        ReviewKind.QUIET, ReviewKind.DECLINE -> colors.onSurface
        ReviewKind.DANGER -> colors.error
    }
    val haptics = rememberHaptics()
    Row(
        modifier.height(REVIEW_BUTTON_HEIGHT).alpha(if (enabled) 1f else REVIEW_DISABLED_ALPHA)
            .liquidPress(enabled && (if (studio) LocalStudioMotion.current else theme.liquid))
            .clip(shape).background(fill)
            .then(if (theme.studio == StudioStyle.REDLINE) Modifier.border(2.dp, theme.ink, shape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button) {
                when {
                    !studio -> haptics.tap()
                    kind == ReviewKind.PRIMARY -> haptics.confirm()
                    kind == ReviewKind.DECLINE || kind == ReviewKind.DANGER -> haptics.reject()
                    else -> haptics.tap()
                }
                onClick()
            }
            .padding(horizontal = if (studio) 12.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
        Text(text, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A round button with only a symbol, as tall as the others; [description] is what a screen reader says. */
@Composable
internal fun ReviewIconButton(icon: ImageVector, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val theme = LocalLibraryTheme.current
    val studio = theme.studio != null
    Box(
        Modifier.size(REVIEW_BUTTON_HEIGHT).alpha(if (enabled) 1f else REVIEW_DISABLED_ALPHA)
            .liquidPress(enabled && (if (studio) LocalStudioMotion.current else theme.liquid))
            .clip(if (studio) MaterialTheme.shapes.medium else CircleShape)
            .background(if (studio) colors.primaryContainer else colors.onSurface.copy(alpha = 0.1f))
            .clickable(enabled = enabled, role = Role.Button) { haptics.tap(); onClick() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(20.dp))
    }
}

/** The two answers under a suggestion, one above the other at the card's width, so they line up along a row of cards. */
@Composable
internal fun ReviewAnswers(enabled: Boolean, onUse: () -> Unit, onNot: () -> Unit, useEnabled: Boolean = enabled) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ReviewButton("Use this", onUse, Modifier.fillMaxWidth(), ReviewKind.PRIMARY, enabled = useEnabled)
        ReviewButton("Not this one", onNot, Modifier.fillMaxWidth(), ReviewKind.DECLINE, enabled = enabled)
    }
}

/** Give the longer decline label a full row on compact screens and at large font sizes. */
@Composable
internal fun ReviewSceneAnswers(onUse: () -> Unit, onNot: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (LocalLibraryTheme.current.studio != null && maxWidth < 240.dp * LocalDensity.current.fontScale) {
            ReviewAnswers(true, onUse, onNot)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReviewButton("Use this", onUse, Modifier.weight(1f), ReviewKind.PRIMARY)
                ReviewButton("Not this one", onNot, Modifier.weight(1f), ReviewKind.DECLINE)
            }
        }
    }
}

/**
 * Looking for something else, at the foot of a card: a field and "Search" on one line, and "Photo from phone" beside
 * them where the card is [wide], under them where it is not. [onPhoto] null leaves the photo out.
 */
@Composable
internal fun ReviewSearch(
    text: String,
    onText: (String) -> Unit,
    wide: Boolean,
    enabled: Boolean,
    onSearch: () -> Unit,
    photoEnabled: Boolean = enabled,
    onPhoto: (() -> Unit)?,
) {
    val haptics = if (LocalLibraryTheme.current.studio != null) rememberHaptics() else null
    val field: @Composable RowScope.() -> Unit = {
        PillTextField(
            value = text, onValueChange = onText, label = "Search another title", modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                if (enabled && text.isNotBlank()) {
                    haptics?.tap()
                    onSearch()
                }
            }),
        )
        ReviewButton("Search", onSearch, icon = Icons.Rounded.Search, enabled = enabled && text.isNotBlank())
    }
    if (wide) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            field()
            if (onPhoto != null) ReviewButton("Photo from phone", onPhoto, icon = Icons.Rounded.Image, enabled = photoEnabled)
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { field() }
            if (onPhoto != null) ReviewButton("Photo from phone", onPhoto, Modifier.fillMaxWidth(), icon = Icons.Rounded.Image, enabled = photoEnabled)
        }
    }
}

/** What a card has to say about itself, always in the same place: saving, a problem, or a note. */
@Composable
internal fun ReviewStatus(busy: Boolean, error: String?, note: String? = null) {
    if (busy) Text("Saving…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** A small heading over a part of a card ("Your file", "Suggestions"). */
@Composable
internal fun ReviewLabel(text: String) {
    val theme = LocalLibraryTheme.current
    val color = if (theme.studio == null) MaterialTheme.colorScheme.onSurfaceVariant else theme.accent
    Text(text, style = MaterialTheme.typography.labelLarge, color = color)
}
