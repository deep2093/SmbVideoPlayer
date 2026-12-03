package com.skywing.desktop

import com.skywing.desktop.ui.theme.LineShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import com.skywing.desktop.ui.theme.SerifNames
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.selected
import com.skywing.desktop.ui.adaptive.LocalFocusVisible
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.areAnyPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.layout.heightIn
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.theme.SkyMotion
import com.skywing.desktop.ui.theme.SkyRadius
import java.io.File
import java.util.Locale

/**
 * Names a control for screen readers. Compose Desktop 1.8 gives Java Access Bridge its accessible name from text
 * semantics (contentDescription becomes only the description), so icon-only and unlabelled controls need text.
 */
internal fun Modifier.accessibleName(name: String): Modifier = semantics { text = AnnotatedString(name) }

/**
 * Labels a switch or check box for screen readers through its description. On these controls text semantics give
 * Java Access Bridge a text interface, which NVDA announces as "read only"; NVDA reads the description right after
 * the role instead ("check box, checked, Motion smoothing"). The JAB name stays empty, so automation must match the
 * name or, when it is empty, the description. Buttons, tabs and sliders keep [accessibleName].
 */
internal fun Modifier.accessibleDescription(label: String): Modifier = semantics { contentDescription = label }

/**
 * A Material switch that assistive technology sees as a labelled check box. Compose Desktop 1.8 maps no Java Access Bridge
 * role for Role.Switch (it arrives as a plain label), while Role.Checkbox arrives as a check box with its checked state.
 * Material's own toggle handling is switched off and the same toggleable, minimum size and interaction source are
 * applied here, so the look, size, press feedback, mouse and keyboard behaviour stay exactly Material's.
 */
@Composable
internal fun SkySwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    name: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
) {
    val interactions = remember { MutableInteractionSource() }
    Switch(
        checked = checked,
        onCheckedChange = null,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .toggleable(checked, interactions, indication = null, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
            .accessibleDescription(name),
        enabled = enabled,
        colors = colors,
        interactionSource = interactions,
    )
}

/**
 * Click and hold (long press) with a hand cursor, as on every card and button. A right click does [onRightClick], which
 * is what holding does unless a card says otherwise (a card's hold selects, its right click opens the menu).
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.skyClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    role: Role? = null,
    ringShape: Shape = RoundedCornerShape(SkyRadius.control),
    onRightClick: (() -> Unit)? = onLongClick,
): Modifier =
    this.pointerHoverIcon(PointerIcon.Hand)
        .then(
            if (onRightClick == null || !enabled) Modifier
            else Modifier.pointerInput(onRightClick) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Press || !event.buttons.isSecondaryPressed) continue
                        // Opens on release, so a right-button drag can draw a selection box instead.
                        var taken = false
                        while (true) {
                            val next = awaitPointerEvent()
                            if (next.changes.any { it.isConsumed }) taken = true
                            if (next.type == PointerEventType.Release || !next.buttons.areAnyPressed) break
                        }
                        if (!taken) onRightClick()
                    }
                }
            },
        )
        .focusRing(ringShape)
        .combinedClickable(enabled = enabled, role = role, onLongClick = onLongClick, onClick = onClick)

/**
 * The keyboard focus ring (M3 design brief 5.7, A6): 2 dp in the theme's focus colour while the control below it has
 * focus and the keyboard is in use ([LocalFocusVisible]). It is drawn just inside the edge, over the content, so a
 * control that clips its corners (cards, icon buttons) keeps it.
 */
internal fun Modifier.focusRing(shape: Shape = RoundedCornerShape(SkyRadius.control)): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val visible = LocalFocusVisible.current
    val colour = LocalSkyTheme.current.colors.focus
    onFocusChanged { focused = it.isFocused }.drawWithContent {
        drawContent()
        if (focused && visible) {
            val inset = 1.dp.toPx()
            translate(inset, inset) {
                val outline = shape.createOutline(Size(size.width - 2 * inset, size.height - 2 * inset), layoutDirection, this)
                drawOutline(outline, colour, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

internal fun formatSize(bytes: Long): String {
    if (bytes <= 0) return ""
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (unit == 0) "$bytes B" else String.format(Locale.US, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[unit])
}

internal fun formatClock(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total / 60) % 60
    val secs = total % 60
    return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs) else String.format(Locale.US, "%d:%02d", minutes, secs)
}

internal fun WindowsMediaEntry.title(): String = file.nameWithoutExtension

/**
 * A button (plan 6.3): Accent (the page's main action), Standard (a control-coloured fill with the 1 px edge) or
 * Subtle (no fill). Radius 8; at least as tall as the input mode's smallest target.
 */
@Composable
internal fun SkyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
    icon: SkyIcon? = null,
    subtle: Boolean = false,
) {
    val theme = LocalSkyTheme.current
    val c = theme.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    val accent = primary && !subtle
    val container = when {
        subtle -> Color.Transparent
        !enabled -> c.control.copy(alpha = 0.5f)
        accent -> c.accent
        else -> c.control
    }
    val content = when {
        !enabled -> c.textDisabled
        accent -> c.onAccent
        else -> c.text
    }
    Row(
        modifier
            .heightIn(min = LocalAdaptive.current.minTarget)
            .clip(shape)
            .background(container)
            .then(if (accent || subtle) Modifier else Modifier.border(1.dp, c.stroke, shape))
            .skyClickable(onClick, enabled = enabled, role = Role.Button)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) SkyIconView(icon, content, size = 18.dp)
        Text(text, color = content, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** One choice of a segmented control (plan 6.3, SkySegmented): the selected one has the accent at 16 % and accent text. */
@Composable
internal fun SkyChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: SkyIcon? = null,
    onLongClick: (() -> Unit)? = null,
    /** What screen readers hear, when it says more than [text] (a short tab label). */
    name: String? = null,
) {
    val theme = LocalSkyTheme.current
    val lens by animateColorAsState(if (selected) theme.colors.accentSubtle else Color.Transparent, animationSpec = SkyMotion.fast())
    val ink = if (selected) theme.accent else theme.ink
    Row(
        modifier.heightIn(min = LocalAdaptive.current.minTarget - 8.dp).clip(RoundedCornerShape(SkyRadius.inner(SkyRadius.card, 4.dp))).background(lens)
            .skyClickable(onClick, onLongClick, role = Role.Tab).semantics { this.selected = selected }
            .then(if (name != null && name != text) Modifier.accessibleName(name) else Modifier)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) SkyIconView(icon, ink, size = 18.dp)
        Text(
            text, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1,
            modifier = if (name != null && name != text) Modifier.clearAndSetSemantics {} else Modifier,
        )
    }
}

/** A segmented control (plan 6.3): choices side by side in one control-coloured frame, one of them selected. */
@Composable
internal fun SkySegmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) =
    SkyChipBar(labels, selected, onSelect, modifier)

/** The row of choices of [SkySegmented]. */
@Composable
internal fun SkyChipBar(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.card)
    Row(
        modifier.clip(shape).background(c.control.copy(alpha = 0.6f)).border(1.dp, c.stroke, shape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label -> SkyChip(label, index == selected, { onSelect(index) }) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SkyIconButton(
    icon: SkyIcon,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
    box: androidx.compose.ui.unit.Dp = 40.dp,
    glyph: androidx.compose.ui.unit.Dp = 22.dp,
    outlined: Boolean = false,
) {
    val theme = LocalSkyTheme.current
    val color = (tint ?: theme.ink).let { if (enabled) it else it.copy(alpha = 0.35f) }
    val shape = if (outlined) CircleShape else RoundedCornerShape(SkyRadius.control)
    val held = remember { mutableStateOf(false) }
    // The tooltip says what an icon-only button does (plan 6.3); the accessible name stays on the button. A finger's
    // hold shows it too (small batch polish).
    TooltipArea(tooltip = { SkyTooltip(description) }, delayMillis = 600) {
        Box(
            modifier
                .size(box)
                .clip(shape)
                .then(if (outlined) Modifier.border(2.dp, color, CircleShape) else Modifier)
                .fingerHoldName(held)
                .skyClickable(onClick, enabled = enabled, role = Role.Button, ringShape = shape)
                .accessibleName(description),
            contentAlignment = Alignment.Center,
        ) {
            SkyIconView(icon, color, size = glyph)
            HeldName(description, held.value)
        }
    }
}

/**
 * Play as a round accent icon (small batch, owner 2026-12-01: "Make play button just icon"). [name] ("Play all", "Play
 * newest", "Resume (12:34)") is its tooltip and what screen readers hear. As big as a touch target with a finger.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlayIconButton(name: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val c = LocalSkyTheme.current.colors
    val held = remember { mutableStateOf(false) }
    TooltipArea(tooltip = { SkyTooltip(name) }, delayMillis = 600) {
        Box(
            modifier.size(LocalAdaptive.current.minTarget).clip(CircleShape)
                .background(if (enabled) c.accent else c.control.copy(alpha = 0.5f))
                .fingerHoldName(held)
                .skyClickable(onClick, enabled = enabled, role = Role.Button, ringShape = CircleShape)
                .accessibleName(name),
            contentAlignment = Alignment.Center,
        ) {
            SkyIconView(SkyIcon.Play, if (enabled) c.onAccent else c.textDisabled, size = 22.dp)
            HeldName(name, held.value)
        }
    }
}

/**
 * A round icon button with a thin ring, as big as a touch target (small batch polish, owner 2026-12-01: the selection
 * bars are "Icons only", and Shuffle is an icon everywhere). [name] is its tooltip, what a finger's hold shows, and what
 * screen readers hear. [danger] draws it in the danger colour (Delete).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RoundIconButton(
    icon: SkyIcon,
    name: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val c = LocalSkyTheme.current.colors
    val held = remember { mutableStateOf(false) }
    val tint = when {
        !enabled -> c.textDisabled
        danger -> c.danger
        else -> c.text
    }
    TooltipArea(tooltip = { SkyTooltip(name) }, delayMillis = 600) {
        Box(
            modifier.size(LocalAdaptive.current.minTarget).clip(CircleShape)
                .border(1.dp, if (danger && enabled) c.danger.copy(alpha = 0.6f) else c.stroke, CircleShape)
                .fingerHoldName(held)
                .skyClickable(onClick, enabled = enabled, role = Role.Button, ringShape = CircleShape)
                .accessibleName(name),
            contentAlignment = Alignment.Center,
        ) {
            SkyIconView(icon, tint, size = 20.dp)
            HeldName(name, held.value)
        }
    }
}

/** Windows' "Animation effects" ([SkyMotion.animations]), as a composition local so a test can choose it. */
internal val LocalAnimationEffects = staticCompositionLocalOf { SkyMotion.animations }

/**
 * A card's title on one line, cut with "…" when it doesn't fit. Once the card has been [active] for 600 ms (the pointer
 * rests on it, or it has the focus with the keyboard in use) a cut title slides sideways so the whole name passes by,
 * three times at most (owner, 2026-11-29). It goes back, with its "…", when the card stops being active. With Windows'
 * Animation effects off nothing moves: a cut title gets a tooltip with the whole name instead (M3 review), wrapping the
 * title, not the card, so the card keeps its own name and focus. A title that fits never moves and gets no tooltip.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CardTitle(text: String, color: Color, style: TextStyle, active: Boolean, modifier: Modifier = Modifier) {
    val animate = LocalAnimationEffects.current
    var cut by remember(text) { mutableStateOf(false) }
    val slide = cut && active && animate
    // The slide is attached only after 600 ms: a sliding title is laid out in full and loses its "…", so a pointer passing
    // over a row of cards would make the "…" blink.
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(slide) {
        waited = false
        if (slide) {
            delay(600)
            waited = true
        }
    }
    val moving = slide && waited
    val title: @Composable () -> Unit = {
        Text(
            text, color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = if (moving) modifier.basicMarquee(initialDelayMillis = 0) else modifier,
            // A sliding title is laid out in full, so only a still one says whether it is cut.
            onTextLayout = { if (!moving) cut = it.hasVisualOverflow },
        )
    }
    if (cut && !animate) TooltipArea(tooltip = { SkyTooltip(text) }, delayMillis = 600) { title() } else title()
}

/** A tooltip: layer 3, radius 8, Caption text. */
@Composable
internal fun SkyTooltip(text: String) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Text(
        text,
        color = c.text,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.clip(shape).background(c.layer3).border(1.dp, c.stroke, shape).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
internal fun SkyField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leading: SkyIcon? = null,
    /** Hides what is typed (keys). */
    secret: Boolean = false,
    /** Shown at the end of the box (a key hint, a Clear button). */
    trailing: (@Composable () -> Unit)? = null,
    /** What Enter does (M5 spec 6.4); null leaves Enter to the caller as before. */
    enter: EnterAction? = null,
) {
    val theme = LocalSkyTheme.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        // The bridge names a text field by what is typed in it, so the placeholder becomes its description.
        // The touch keyboard's part goes first, so a caller's own Enter handling still sees a search.
        modifier = Modifier.touchKeyboardBox(secret, enter).then(modifier).semantics { contentDescription = placeholder },
        singleLine = true,
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(SkyRadius.control),
        placeholder = { Text(placeholder, color = theme.muted, maxLines = 1) },
        leadingIcon = if (leading != null) ({ SkyIconView(leading, theme.muted) }) else null,
        trailingIcon = trailing,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = theme.ink,
            unfocusedTextColor = theme.ink,
            cursorColor = theme.accent,
            focusedContainerColor = theme.card,
            unfocusedContainerColor = theme.card,
            focusedBorderColor = theme.accent,
            unfocusedBorderColor = theme.ink.copy(alpha = 0.30f),
            focusedLabelColor = theme.accent,
            unfocusedLabelColor = theme.muted,
        ),
    )
}

/** Page title with an optional count under it. */
@Composable
internal fun PageTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    val theme = LocalSkyTheme.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = theme.ink, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) Text(subtitle, color = theme.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A button of a [ToolbarLine] that moves into its ⋮ when the line is short of room: an icon button when [iconOnly]
 * (its label is its name), a button with its label otherwise. When the action has children it opens a menu of them
 * (in the ⋮ they open beside it).
 */
internal data class BarButton(val action: MenuAction, val iconOnly: Boolean = false)

/**
 * A page's bar on one line (owner, 2026-11-30, canvas board 3): [lead] (the title, or the chips) on the left, then
 * the [optional] buttons, the [pinned] ones (Search, View), the ⋮ and [primary] (Play all) at the end. [pinned], the
 * ⋮ and [primary] always show; the optional buttons show while the line still has [leadMin] (or [lead]'s own width)
 * for [lead], and the rest go, from the first one on, to the top of the ⋮, before [more]. Nothing wraps or squeezes:
 * when even the pinned buttons need the room, [lead] is cut instead.
 */
@Composable
internal fun ToolbarLine(
    modifier: Modifier = Modifier,
    leadMin: Dp? = null,
    gap: Dp = 8.dp,
    lead: @Composable RowScope.() -> Unit,
    optional: List<BarButton> = emptyList(),
    more: List<MenuAction> = emptyList(),
    moreLabel: String = MORE_ACTIONS,
    primary: (@Composable () -> Unit)? = null,
    pinned: @Composable () -> Unit = {},
) {
    @Composable
    fun button(b: BarButton, enabled: Boolean, onClick: () -> Unit) {
        val icon = b.action.icon
        when {
            b.action.children.isNotEmpty() -> Box {
                var open by remember { mutableStateOf(false) }
                if (b.iconOnly && icon != null) SkyIconButton(icon, b.action.label, { if (enabled) open = true }, enabled = enabled)
                else SkyButton(b.action.label, { if (enabled) open = true }, primary = false, icon = icon, enabled = enabled)
                SkyMenu(open, { open = false }, b.action.children)
            }
            b.iconOnly && icon != null -> SkyIconButton(icon, b.action.label, onClick, enabled = enabled)
            else -> SkyButton(b.action.label, onClick, primary = false, icon = icon, enabled = enabled)
        }
    }
    SubcomposeLayout(modifier.fillMaxWidth()) { constraints ->
        val gapPx = gap.roundToPx()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE / 2
        val loose = Constraints(maxWidth = width)
        // A part with no width (a closed menu's anchor) takes no room and no gap.
        fun span(parts: List<Placeable>): Int = parts.filter { it.width > 0 }.let { seen -> seen.sumOf { it.width } + gapPx * seen.size }
        val pinnedParts = subcompose("pinned", pinned).map { it.measure(loose) }
        val primaryParts = if (primary != null) subcompose("primary", primary).map { it.measure(loose) } else emptyList()
        // Copies that are only measured: never placed, disabled (so never focused) and without semantics.
        val widths = subcompose("measure") {
            optional.forEach { b -> Box(Modifier.clearAndSetSemantics {}) { button(b, enabled = false) {} } }
        }.map { it.measure(Constraints()).width }
        val leadPart = subcompose("lead") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) { lead() }
        }.single()
        val leadNeed = leadMin?.roundToPx() ?: leadPart.maxIntrinsicWidth(constraints.maxHeight)
        val room = width - leadNeed - span(pinnedParts) - span(primaryParts)
        val moreWidth = 40.dp.roundToPx() + gapPx // SkyIconButton's box
        fun need(shown: Int): Int =
            widths.takeLast(shown).sumOf { it + gapPx } + if (shown < optional.size || more.isNotEmpty()) moreWidth else 0
        val shown = (optional.size downTo 0).firstOrNull { need(it) <= room } ?: 0
        val dropped = optional.take(optional.size - shown).map { it.action }
        val menu = dropped + more.mapIndexed { index, action -> if (index == 0 && dropped.isNotEmpty()) action.copy(dividerBefore = true) else action }
        val shownParts = subcompose("shown") {
            optional.takeLast(shown).forEach { b -> button(b, b.action.enabled, b.action.action) }
        }.map { it.measure(loose) }
        val moreParts = if (menu.isEmpty()) emptyList() else subcompose("more") {
            Box {
                var open by remember { mutableStateOf(false) }
                SkyIconButton(SkyIcon.MoreVert, moreLabel, { open = true })
                SkyMenu(open, { open = false }, menu)
            }
        }.map { it.measure(loose) }
        val bar = shownParts + pinnedParts + moreParts + primaryParts
        val barWidth = (span(bar) - gapPx).coerceAtLeast(0)
        val leadPlaced = leadPart.measure(Constraints(maxWidth = (width - barWidth - if (barWidth > 0) gapPx else 0).coerceAtLeast(0)))
        val height = maxOf(constraints.minHeight, leadPlaced.height, bar.maxOfOrNull { it.height } ?: 0)
        val lineWidth = if (constraints.hasBoundedWidth) width else leadPlaced.width + gapPx + barWidth
        layout(lineWidth, height) {
            leadPlaced.placeRelative(0, (height - leadPlaced.height) / 2)
            var x = lineWidth - barWidth
            bar.forEach { p ->
                p.placeRelative(x, (height - p.height) / 2)
                if (p.width > 0) x += p.width + gapPx
            }
        }
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    val theme = LocalSkyTheme.current
    Text(text, color = theme.ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = modifier)
}

@Composable
internal fun EmptyNote(text: String, modifier: Modifier = Modifier, action: MenuAction? = null) {
    val theme = LocalSkyTheme.current
    Box(modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text, color = theme.muted, style = MaterialTheme.typography.bodyMedium)
            if (action != null) SkyButton(action.label, action.action, enabled = action.enabled, icon = action.icon)
        }
    }
}

/** A picture taken from the video (or a plain placeholder while it is being made). */
@Composable
internal fun Thumb(file: File?, stamp: Long, modifier: Modifier = Modifier, glyph: SkyIcon = SkyIcon.Play) {
    val theme = LocalSkyTheme.current
    var box by remember { mutableStateOf(IntSize.Zero) }
    val picture by produceState<ImageBitmap?>(initialValue = null, file?.path, stamp, box) {
        value = if (file == null) null else ThumbnailStore.load(file, stamp, box)
    }
    Box(
        modifier.background(Brush.linearGradient(listOf(theme.card, theme.surface))).onSizeChanged { box = it },
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = picture
        if (bitmap != null) {
            Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            SkyIconView(glyph, theme.muted.copy(alpha = 0.5f), size = 30.dp)
        }
    }
}

/** A round tick shown on cards while videos are being selected. */
@Composable
internal fun SelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    val theme = LocalSkyTheme.current
    Box(
        modifier.size(24.dp).clip(CircleShape)
            .background(if (selected) theme.accent else Color(0x66000000))
            .border(2.dp, if (selected) theme.accent else Color.White.copy(alpha = 0.85f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) SkyIconView(SkyIcon.Check, theme.onAccent, size = 16.dp)
    }
}

/** A video picture's marks: "New" and a tick when watched at the top left, the length at the bottom right. */
@Composable
private fun BoxScope.VideoBadgeMarks(badges: VideoBadges, small: Boolean) {
    val theme = LocalSkyTheme.current
    val edge = if (small) 4.dp else 8.dp
    Row(
        Modifier.align(Alignment.TopStart).padding(edge).clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (badges.new) {
            Text(
                "New", color = theme.onAccent, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(SkyRadius.inner(SkyRadius.card, edge))).background(theme.accent).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
        if (badges.watched) {
            Box(Modifier.size(if (small) 18.dp else 22.dp).clip(CircleShape).background(theme.accent), contentAlignment = Alignment.Center) {
                SkyIconView(SkyIcon.Check, theme.onAccent, size = if (small) 12.dp else 15.dp)
            }
        }
    }
    badges.length?.takeIf { it > 0 }?.let { length ->
        Text(
            formatClock(length), color = Color.White, fontSize = 11.sp, lineHeight = 14.sp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = edge, bottom = edge).clearAndSetSemantics {}
                .clip(RoundedCornerShape(SkyRadius.inner(SkyRadius.card, edge))).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

/**
 * One folder card, the same for Custom, Virtual and drive folders: the cover (chosen in Change cover, a portrait, or
 * made from its videos), the name and a short detail line. Clicking opens it; holding (or a right click) opens its options.
 * [listMode] shows it as a row; [selected] is null when folders are not being selected.
 */
@Composable
internal fun FolderCard(
    title: String,
    detail: String,
    coverKey: String?,
    coverVideos: List<WindowsMediaEntry>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    listMode: Boolean = false,
    selected: Boolean? = null,
    aspect: Float = CardAspect.SCENE,
    /** An actor: a photo or [initials] on a tinted tile (never a video collage), and the name in a serif font. */
    actor: Boolean = false,
    /** An accent dot at the top left: the actor has new videos. */
    dot: Boolean = false,
    initials: String? = null,
    /** Goes on the picture, before its size: the actor card's photo move into the actor page ([movingPhoto]). */
    pictureModifier: Modifier = Modifier,
    /** A right click; a card that selects on hold opens its menu here ([cardPress]). */
    onRightClick: (() -> Unit)? = onLongClick,
) {
    val theme = LocalSkyTheme.current
    val picture: @Composable (Modifier) -> Unit = { frame ->
        Box(pictureModifier.then(frame)) {
            if (actor) {
                ActorPicture(coverKey, initials ?: "#", aspect < 1f, listMode, Modifier.fillMaxSize())
            } else if (coverVideos.isNotEmpty() || coverKey != null) {
                FolderPicture(coverKey, coverVideos, aspect < 1f, listMode, Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(theme.card, theme.surface))), contentAlignment = Alignment.Center) {
                    SkyIconView(SkyIcon.Folder, theme.muted.copy(alpha = 0.6f), size = if (listMode) 26.dp else 40.dp)
                }
            }
            if (dot) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(if (listMode) 4.dp else 8.dp).size(10.dp).clip(CircleShape)
                        .background(theme.accent).border(1.5.dp, Color.White.copy(alpha = 0.9f), CircleShape),
                )
            }
            if (selected != null) SelectionMark(selected, Modifier.align(Alignment.TopEnd).padding(if (listMode) 4.dp else 8.dp))
        }
    }
    // Screen readers hear the name, then ", new videos" (the title's own text is replaced, as on a tab).
    val named = if (dot) modifier.accessibleName("$title, new videos") else modifier
    CardFrame(named, selected, null, listMode, aspect, onClick, onLongClick, onRightClick, picture) { active ->
        CardTitle(
            title, theme.ink, TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, fontFamily = if (actor) SerifNames else null),
            active, modifier = if (dot) Modifier.clearAndSetSemantics {} else Modifier,
        )
        Text(detail, color = theme.muted, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** How long an [UndoNotice] stays. */
internal const val UNDO_NOTICE_MS = 6000L

/**
 * A short notice with an Undo button ("Hidden." then Undo), shown over the bottom of a page for 6 s, then [onGone] is
 * called. The count waits while Undo has the focus or the pointer is over the notice, and starts again once they leave.
 * It never takes focus: the grid keeps it, and Undo is reached with Tab. With Windows animations off it appears at
 * once and is simply removed; otherwise it fades in. Screen readers are told the text when it appears.
 */
@Composable
internal fun UndoNotice(text: String, onUndo: () -> Unit, onGone: () -> Unit, modifier: Modifier = Modifier) {
    val theme = LocalSkyTheme.current
    val gone by rememberUpdatedState(onGone)
    val pointer = remember { MutableInteractionSource() }
    val hovered by pointer.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    val held = hovered || focused
    LaunchedEffect(text, held) {
        if (held) return@LaunchedEffect
        delay(UNDO_NOTICE_MS)
        gone()
    }
    var shown by remember { mutableStateOf(!SkyMotion.animations) }
    LaunchedEffect(Unit) { shown = true }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, SkyMotion.fast())
    Row(
        modifier.graphicsLayer { this.alpha = alpha }.hoverable(pointer).onFocusChanged { focused = it.hasFocus }
            .skyPanel(RoundedCornerShape(SkyRadius.card), theme.menu).padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, color = theme.ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        SkyButton("Undo", onUndo, primary = false)
    }
}

/** A video card: picture, name, size and a thin watched bar. [selected] is null when nothing is being selected. */
@Composable
internal fun VideoCard(
    entry: WindowsMediaEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    detail: String? = null,
    listMode: Boolean = false,
    aspect: Float = CardAspect.SCENE,
    /** The length, watched tick and "New" tag on the picture; null shows none. */
    badges: VideoBadges? = null,
    /** A right click; a card that selects on hold opens its menu here ([cardPress]). */
    onRightClick: (() -> Unit)? = onLongClick,
) {
    val theme = LocalSkyTheme.current
    val picture: @Composable (Modifier) -> Unit = { pictureModifier ->
        Box(pictureModifier) {
            VideoPicture(entry, aspect < 1f, Modifier.fillMaxSize())
            if (badges != null) VideoBadgeMarks(badges, listMode)
            if (progress != null && progress > 0f) {
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                        .background(theme.accent),
                )
            }
            if (selected != null) SelectionMark(selected, Modifier.align(Alignment.TopEnd).padding(if (listMode) 4.dp else 8.dp))
        }
    }
    val percent = progress?.takeIf { it > 0f }?.let { "${(it.coerceIn(0f, 1f) * 100).roundToInt()}% watched" }
    // The marks are drawn without words of their own, so the card's name stays its title; they join its description.
    val watched = if (badges == null) percent else listOfNotNull(
        if (badges.new) "New" else null,
        if (badges.watched) "Watched" else percent,
        badges.length?.takeIf { it > 0 }?.let { "Length " + formatClock(it) },
    ).joinToString(", ").ifEmpty { null }
    CardFrame(modifier, selected, watched, listMode, aspect, onClick, onLongClick, onRightClick, picture) { active ->
        CardTitle(entry.title(), theme.ink, TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium), active)
        Text(
            detail ?: listOf(formatSize(entry.size), entry.sourceName).filter { it.isNotBlank() }.joinToString("  ·  "),
            color = theme.muted, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The frame shared by folder and video cards: a picture of the given [aspect] (16:9, 3:4 or 2:3) over the text, or a row with a small
 * picture in list mode. Screen readers get a push button named by the first text, the title (M3 design brief 5.7), with
 * [watched] as its description and, only while cards are being selected, its [selected] state. [text] is told whether
 * the card is active: the pointer rests on it, or it has the focus with the keyboard in use (a cut title then slides,
 * [CardTitle]). A pointer left on the card by a tap doesn't count.
 */
@Composable
private fun CardFrame(
    modifier: Modifier,
    selected: Boolean?,
    watched: String?,
    listMode: Boolean,
    aspect: Float,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onRightClick: (() -> Unit)?,
    picture: @Composable (Modifier) -> Unit,
    text: @Composable (active: Boolean) -> Unit,
) {
    val theme = LocalSkyTheme.current
    val shape = RoundedCornerShape(SkyRadius.card)
    val pointer = remember { MutableInteractionSource() }
    val hovered by pointer.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    // A page puts the focus on a card by itself, so the focus counts only while its ring shows (the keyboard is in use).
    // Windows turns a tap into mouse input and leaves the hidden pointer where the finger lifted, so the pointer counts
    // only in mouse mode.
    val mouse = LocalAdaptive.current.input == InputMode.Mouse
    val active = hovered && mouse || focused && LocalFocusVisible.current
    val frame = modifier.fillMaxWidth().clip(shape)
        .background(if (selected == true) theme.accent.copy(alpha = 0.22f) else theme.surface)
        .hoverable(pointer)
        .onFocusChanged { focused = it.hasFocus }
        .skyClickable(onClick, onLongClick, role = Role.Button, ringShape = shape, onRightClick = onRightClick)
        .semantics {
            if (selected != null) this.selected = selected
            if (watched != null) contentDescription = watched
        }
    if (listMode) {
        Row(frame.padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            picture(Modifier.width(if (aspect < 1f) 72.dp else 128.dp).aspectRatio(aspect).clip(RoundedCornerShape(SkyRadius.inner(SkyRadius.card, 6.dp))))
            Column(Modifier.weight(1f)) { text(active) }
        }
    } else {
        Column(frame) {
            picture(Modifier.fillMaxWidth().aspectRatio(aspect))
            Column(Modifier.padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 9.dp)) { text(active) }
        }
    }
}

/**
 * One entry of a card's or a page's menu. [shortcut] (or else [hint]) shows on the right in the muted colour; a
 * [dividerBefore] item starts a new group; an item with [children] opens them at the side of the menu. A [chosen]
 * item is a choice (a dot when it is the chosen one), a [heading] names the group under it, and a [danger] item (Delete)
 * is drawn in the danger colour.
 */
internal data class MenuAction(
    val label: String,
    val icon: SkyIcon? = null,
    val enabled: Boolean = true,
    val shortcut: String? = null,
    val hint: String? = null,
    val dividerBefore: Boolean = false,
    val children: List<MenuAction> = emptyList(),
    val danger: Boolean = false,
    val chosen: Boolean? = null,
    val heading: Boolean = false,
    val action: () -> Unit = {},
)

/** A menu row's height (canvas board 1): 32 dp with a mouse, 44 dp with touch. */
internal fun menuRowHeight(input: InputMode): Dp = if (input == InputMode.Touch) 44.dp else 32.dp

/**
 * A small menu that opens where it is placed, in the theme's menu colour (owner, 2026-11-30: one style for every
 * menu). Grey icons in one column, keys or the current choice on the right, and an item's [MenuAction.children] open
 * beside it: by pointing at it, a click, or →; ← or Esc closes only them.
 */
@Composable
internal fun SkyMenu(expanded: Boolean, onDismiss: () -> Unit, actions: List<MenuAction>) {
    val theme = LocalSkyTheme.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, modifier = Modifier.background(theme.menu).padding(horizontal = 4.dp)) {
        MenuRows(actions, onChoose = { item -> onDismiss(); item.action() }, onClose = null, first = null)
    }
}

/**
 * The rows of a menu, or of the choices beside one. [onClose] closes these choices (← in them); [first] is given the
 * first row that can be chosen, so the keyboard lands there when they open.
 */
@Composable
private fun MenuRows(actions: List<MenuAction>, onChoose: (MenuAction) -> Unit, onClose: (() -> Unit)?, first: FocusRequester?) {
    val theme = LocalSkyTheme.current
    val height = menuRowHeight(LocalAdaptive.current.input)
    val density = LocalDensity.current
    // The item whose choices are open beside the menu, and whether → opened them (then the keyboard goes there).
    var open by remember { mutableStateOf<MenuAction?>(null) }
    var byKey by remember { mutableStateOf(false) }
    val firstChoosable = actions.indexOfFirst { it.enabled && !it.heading }
    actions.forEachIndexed { index, item ->
        if (item.dividerBefore) Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(theme.muted.copy(alpha = 0.3f)))
        if (item.heading) {
            Text(
                item.label, color = theme.muted, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 2.dp),
            )
            return@forEachIndexed
        }
        val self = remember { FocusRequester() }
        var width by remember { mutableStateOf(0) }
        Box {
            MenuRow(
                item, height,
                onHover = {
                    if (open !== item) {
                        open = if (item.children.isNotEmpty() && item.enabled) item else null
                        byKey = false
                    }
                },
                onClick = {
                    if (item.children.isEmpty()) onChoose(item)
                    else { open = item; byKey = false }
                },
                modifier = Modifier.onSizeChanged { width = it.width }
                    .then(if (index == firstChoosable && first != null) Modifier.focusRequester(first) else Modifier)
                    .focusRequester(self)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            event.key == Key.DirectionRight && item.children.isNotEmpty() && item.enabled -> { open = item; byKey = true; true }
                            event.key == Key.DirectionLeft && onClose != null -> { onClose(); true }
                            else -> false
                        }
                    },
            )
            if (open === item) {
                val inside = remember { FocusRequester() }
                // Beside the row, the first choice level with it: on the right, or on the left when the window has
                // no room there (a menu at the window's right edge). The library's menu never flips a side menu, it
                // pushes it back over its own menu.
                val beside = remember(width, density) {
                    with(density) { BesideRow(width, 4.dp.roundToPx(), MENU_PAD_TOP.roundToPx()) }
                }
                Popup(
                    popupPositionProvider = beside,
                    onDismissRequest = { open = null },
                    // Opened by pointing, the choices leave the keyboard and the pointer to the menu, so pointing at
                    // another row still switches; opened with →, they take the keyboard.
                    properties = PopupProperties(focusable = byKey),
                ) {
                    val focus = LocalFocusManager.current
                    Surface(
                        shape = RoundedCornerShape(SkyRadius.card),
                        color = MenuDefaults.containerColor,
                        tonalElevation = MenuDefaults.TonalElevation,
                        shadowElevation = MenuDefaults.ShadowElevation,
                    ) {
                        Column(
                            Modifier.background(theme.menu).padding(horizontal = 4.dp)
                                .onPreviewKeyEvent { event ->
                                    // Esc closes only these choices.
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                                        open = null
                                        tookFocus(self)
                                        true
                                    } else false
                                }
                                // ↓ and ↑ move through the choices, as in the menu itself.
                                .onKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                                    when (event.key) {
                                        Key.DirectionDown -> { focus.moveFocus(FocusDirection.Next); true }
                                        Key.DirectionUp -> { focus.moveFocus(FocusDirection.Previous); true }
                                        else -> false
                                    }
                                }
                                .padding(vertical = MENU_PAD_TOP)
                                .width(IntrinsicSize.Max)
                                .then(rememberScrollState().let { s -> Modifier.fingerScroll(s).verticalScroll(s) }),
                        ) {
                            MenuRows(item.children, onChoose, onClose = { open = null; tookFocus(self) }, first = inside)
                        }
                    }
                }
                if (byKey) LaunchedEffect(item) {
                    repeat(FOCUS_TRIES) {
                        if (tookFocus(inside)) return@LaunchedEffect
                        withFrameNanos {}
                    }
                }
            }
        }
    }
}

/** The space above a menu's first row and below its last (the library menu's own). */
private val MENU_PAD_TOP = 8.dp

/**
 * Places a row's choices beside it, [gap] away, with the first choice level with the row ([padTop] is the space above
 * it): on the right when they fit, else on the left, else against the window's right edge.
 */
internal class BesideRow(private val rowWidth: Int, private val gap: Int, private val padTop: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val right = anchorBounds.left + rowWidth + gap
        val left = anchorBounds.left - gap - popupContentSize.width
        val x = when {
            right + popupContentSize.width <= windowSize.width -> right
            left >= 0 -> left
            else -> (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        }
        val y = (anchorBounds.top - padTop).coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
        return IntOffset(x, y)
    }
}

/** One menu row: the icon (or a choice's dot) in a fixed column, the label, and the key or current choice on the right. */
@Composable
private fun MenuRow(item: MenuAction, height: Dp, onHover: () -> Unit, onClick: () -> Unit, modifier: Modifier) {
    val theme = LocalSkyTheme.current
    val pointer = remember { MutableInteractionSource() }
    val hovered by pointer.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(hovered) { if (hovered) onHover() }
    val ink = when {
        !item.enabled -> theme.muted
        item.danger -> theme.colors.danger
        else -> theme.ink
    }
    val shape = RoundedCornerShape(SkyRadius.inner(SkyRadius.card, 4.dp))
    Row(
        modifier.widthIn(min = 200.dp).fillMaxWidth().height(height).clip(shape)
            .background(if ((hovered || focused) && item.enabled) theme.colors.control else Color.Transparent)
            .hoverable(pointer)
            .onFocusChanged { focused = it.hasFocus }
            .skyClickable(onClick, enabled = item.enabled, ringShape = shape)
            .semantics { if (item.chosen != null) selected = item.chosen }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            when {
                item.chosen == true -> Box(Modifier.size(8.dp).clip(CircleShape).background(theme.accent))
                item.chosen == null && item.icon != null ->
                    SkyIconView(item.icon, if (item.danger && item.enabled) theme.colors.danger else theme.muted, size = 16.dp)
            }
        }
        Text(item.label, color = ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.weight(1f))
        (item.shortcut ?: item.hint)?.let { Text(it, color = theme.muted, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
        if (item.children.isNotEmpty()) SkyIconView(SkyIcon.ChevronRight, theme.muted, size = 16.dp)
    }
}

/** A round button that opens a menu under it. */
@Composable
internal fun SkyMenuButton(icon: SkyIcon, description: String, actions: List<MenuAction>, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box {
        SkyIconButton(icon, description, { open = true }, enabled = enabled)
        SkyMenu(open, { open = false }, actions)
    }
}

/**
 * A setting with one choice of several (next build Part 3, board 8): its name, then the current choice with a
 * chevron. The whole line opens the choices as a menu, with a dot on the current one. A screen reader hears the
 * name first, then the choice.
 */
@Composable
internal fun SkyDropdown(label: String, value: String, options: List<String>, onPick: (Int) -> Unit) {
    val c = LocalSkyTheme.current.colors
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = LocalAdaptive.current.rowHeight).clip(RoundedCornerShape(SkyRadius.control))
            .skyClickable({ open = true }, role = Role.Button).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, color = c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(SkyRadius.control)).background(c.control).padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(value, color = c.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                SkyIconView(SkyIcon.ExpandMore, c.textSecondary, size = 18.dp)
            }
            SkyMenu(open, { open = false }, options.mapIndexed { index, option -> MenuAction(option, chosen = option == value) { onPick(index) } })
        }
    }
}

/** The accessible name of [OverflowButtons]' ⋮ button. */
internal const val MORE_ACTIONS = "More actions"

/** Whether a selection bar shows Select all: while something on the page isn't picked (there is no Unselect all; the ✕ ends selecting). */
internal fun selectAllShown(picked: Int, total: Int): Boolean = total > 0 && picked < total

/** Whether [action] is drawn in the danger colour: Delete, which can't be undone. */
internal fun dangerAction(action: MenuAction): Boolean = action.label.removeSuffix("…") == "Delete"

/**
 * [actions] as buttons in one line, at the end of the space they get. Those that don't fit go, from the last one back,
 * into a ⋮ menu after the ones shown (owner, 2026-11-29: the selection bars were cut off in a smaller window). An action
 * with an icon is a round icon named for it (small batch polish, owner 2026-12-01: "Icons only"); the ⋮ menu keeps the
 * words. [accent] is the label drawn as the page's main action when it has no icon.
 */
@Composable
internal fun OverflowButtons(actions: List<MenuAction>, modifier: Modifier = Modifier, accent: String? = null, gap: Dp = 8.dp) {
    @Composable
    fun button(action: MenuAction, enabled: Boolean, onClick: () -> Unit) {
        val icon = action.icon
        if (icon != null) RoundIconButton(icon, action.label, onClick, enabled = enabled, danger = dangerAction(action))
        else SkyButton(action.label, onClick, enabled = enabled, primary = action.label == accent)
    }
    SubcomposeLayout(modifier) { constraints ->
        val gapPx = gap.roundToPx()
        // Copies that are only measured: never placed, disabled (so never focused) and without semantics.
        val widths = subcompose("measure") {
            actions.forEach { action -> Box(Modifier.clearAndSetSemantics {}) { button(action, enabled = false) {} } }
        }.map { it.measure(Constraints()).width }
        fun span(count: Int) = widths.take(count).sum() + gapPx * (count - 1).coerceAtLeast(0)
        val more = 40.dp.roundToPx() // SkyIconButton's box
        val room = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val shown = if (span(actions.size) <= room) actions.size
        else (actions.size - 1 downTo 1).firstOrNull { span(it) + gapPx + more <= room } ?: 0
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = subcompose("shown") {
            actions.take(shown).forEach { action -> button(action, action.enabled, action.action) }
            if (shown < actions.size) Box {
                var open by remember { mutableStateOf(false) }
                SkyIconButton(SkyIcon.MoreVert, MORE_ACTIONS, { open = true })
                SkyMenu(open, { open = false }, actions.drop(shown))
            }
        }.map { it.measure(loose) }
        val total = placeables.sumOf { it.width } + gapPx * (placeables.size - 1).coerceAtLeast(0)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else total.coerceAtLeast(constraints.minWidth)
        val height = (placeables.maxOfOrNull { it.height } ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            var x = width - total
            placeables.forEach { p -> p.placeRelative(x, (height - p.height) / 2); x += p.width + gapPx }
        }
    }
}

/** Asks for one line of text (a folder name). */
@Composable
internal fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    hint: String? = null,
) {
    val theme = LocalSkyTheme.current
    var name by remember(initial) { mutableStateOf(initial) }
    val canConfirm = name.isNotBlank()
    val confirm = {
        onConfirm(name.trim())
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.keyboardLift(),
        containerColor = theme.menu,
        titleContentColor = theme.ink,
        textContentColor = theme.ink,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hint != null) Text(hint, color = theme.muted, style = MaterialTheme.typography.bodySmall)
                SkyField(name, { name = it }, "Name", Modifier.fillMaxWidth(), enter = EnterAction.Done(canConfirm, confirm))
            }
        },
        confirmButton = { SkyButton(confirmLabel, onClick = confirm, enabled = canConfirm) },
        dismissButton = { SkyButton("Cancel", onDismiss, primary = false) },
    )
}

/** The slim scroll bar used everywhere: drag it, click the track, or use the mouse wheel. */
@Composable
internal fun SkyScrollbar(
    adapter: ScrollbarAdapter,
    modifier: Modifier = Modifier,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val theme = LocalSkyTheme.current
    VerticalScrollbar(
        adapter = adapter,
        modifier = modifier.fillMaxHeight(),
        interactionSource = interaction,
        style = ScrollbarStyle(
            minimalHeight = 40.dp,
            thickness = 8.dp,
            shape = LineShape,
            hoverDurationMillis = 200,
            unhoverColor = theme.ink.copy(alpha = 0.28f),
            hoverColor = theme.ink.copy(alpha = 0.55f),
        ),
    )
}

/**
 * The scroll bar at the right edge of a grid. While it is dragged, a bubble shows the letter of the current
 * position when [labelFor] gives one for an item index (lists sorted by name), like the letter rail on Android.
 */
@Composable
internal fun GridScrollbar(state: LazyGridState, modifier: Modifier = Modifier, labelFor: ((Int) -> String?)? = null) {
    val theme = LocalSkyTheme.current
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    BoxWithConstraints(modifier.fillMaxHeight()) {
        SkyScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.TopEnd), interaction)
        val letter = if (dragged && labelFor != null) labelFor(state.firstVisibleItemIndex) else null
        if (letter != null) {
            val info = state.layoutInfo
            val range = (info.totalItemsCount - info.visibleItemsInfo.size).coerceAtLeast(1)
            val fraction = (state.firstVisibleItemIndex.toFloat() / range).coerceIn(0f, 1f)
            Box(
                Modifier.align(Alignment.TopEnd)
                    .offset(x = (-20).dp, y = (maxHeight - 56.dp).coerceAtLeast(0.dp) * fraction)
                    .size(56.dp).clip(CircleShape).background(theme.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(letter, color = theme.onAccent, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** The scroll bar for a plain list. */
@Composable
internal fun ListScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    SkyScrollbar(rememberScrollbarAdapter(state), modifier)
}

/** The scroll bar for a scrolling column (Settings pages, Files). */
@Composable
internal fun ColumnScrollbar(state: ScrollState, modifier: Modifier = Modifier) {
    SkyScrollbar(rememberScrollbarAdapter(state), modifier)
}

/** Ctrl + mouse wheel over a grid: [onStep] gets +1 (wheel up, larger cards) or -1. The grid does not scroll meanwhile. */
internal fun Modifier.ctrlWheel(onStep: (Int) -> Unit): Modifier = composed {
    // The handler outlives recompositions, so it must call the latest lambda, not the first one's page.
    val latest by rememberUpdatedState(onStep)
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll || !event.keyboardModifiers.isCtrlPressed) continue
                val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (dy != 0f) latest(if (dy < 0f) 1 else -1)
                event.changes.forEach { it.consume() }
            }
        }
    }
}
