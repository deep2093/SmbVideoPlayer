package com.deepak.videolibrary.ui

import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.zIndex
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/*
 * The Folders section shows the page buttons (search, card shape, add, download…) on the "SkyWing" line
 * instead of a second title row under the tabs. Each folder page hands its top bar to the hub, and the hub shows
 * the bar of the page that is in view.
 */

/** Where one folder page puts its top bar: the hub's slot for that page. */
internal class HubBarSlot(val bars: MutableMap<Int, @Composable () -> Unit>, val index: Int)

internal val LocalHubBarSlot = compositionLocalOf<HubBarSlot?> { null }

/** Title used by a top bar that sits on the hub line ("SkyWing"), or null for the page's own title. */
internal val LocalHubTitle = compositionLocalOf<String?> { null }

/** A page's top bar: handed to the hub when there is one, otherwise drawn in place. */
@Composable
internal fun HubTopBar(content: @Composable () -> Unit) {
    val slot = LocalHubBarSlot.current
    if (slot == null) {
        content()
        return
    }
    SideEffect { slot.bars[slot.index] = content }
    DisposableEffect(slot) { onDispose { slot.bars.remove(slot.index) } }
}

/** The hub's top line: the bar of [page], or just the title and the download button when the page has none. */
@Composable
internal fun HubBarLine(bars: Map<Int, @Composable () -> Unit>, page: Int, title: String, modifier: Modifier = Modifier) {
    // A fixed height, so switching tabs never moves the tabs or the page up or down.
    // On the tab line (TopLine.kt) the bar is not here, and a bar that stays here (a selection's) has its own height.
    Box(
        if (LocalTopLine.current != null) Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp) else modifier.fillMaxWidth().height(HUB_LINE_HEIGHT),
        contentAlignment = Alignment.CenterStart,
    ) {
        val bar = bars[page]
        CompositionLocalProvider(LocalHubTitle provides title) {
            if (bar != null) {
                HandedOver(bar)
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIconMark(modifier = Modifier.padding(end = 10.dp))
                    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f), maxLines = 1)
                    AdaptiveToolbarActions { LocalTopBarEnd.current() }
                }
            }
        }
    }
}

private val HUB_LINE_HEIGHT = 56.dp

@Composable
internal fun rememberHubBars(): MutableMap<Int, @Composable () -> Unit> = remember { mutableStateMapOf<Int, @Composable () -> Unit>() }

/** One of the Folders tabs, whose name can be held to rename it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HubTab(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    menuItems: @Composable androidx.compose.foundation.layout.ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val studio = LocalLibraryTheme.current.studio
    val feedback = rememberHaptics()
    val tabSelected = selected
    Box(
        Modifier.fillMaxWidth()
            .semantics { role = Role.Tab; this.selected = tabSelected }
            .combinedClickable(onClick = {
                if (studio != null && !selected) feedback.tick() else feedback.tap()
                onClick()
            }, onLongClick = { menu = true }, onLongClickLabel = "Options for $title")
            .folderTab(selected)
            .padding(vertical = if (studio == null) 14.dp else 11.dp, horizontal = if (studio == null) 4.dp else 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        SkyDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { menuItems { menu = false } }
        Text(
            title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = if (studio == null) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            color = when {
                studio != null && selected -> studioInk(folderTabFill())
                selected -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/* ---------- Selecting several folders on one page ---------- */

/** Folders ticked on one page; [page] keeps a selection from leaking into another page. */
data class FolderSelection(val page: String, val keys: Set<String>)

internal object SelectionPages {
    const val CUSTOM = "select:custom"
    const val VIRTUAL = "select:virtual"
    const val ORIGINAL = "select:original"
}

internal fun UiSession.selectionOn(page: String): FolderSelection? = folderSelection?.takeIf { it.page == page }

/** Null when [page] is not selecting, otherwise whether [key] is ticked. */
internal fun UiSession.tick(page: String, key: String): Boolean? = selectionOn(page)?.let { key in it.keys }

internal fun UiSession.toggleFolder(page: String, key: String) {
    val current = selectionOn(page)
    folderSelection = if (current == null) {
        FolderSelection(page, setOf(key))
    } else {
        val keys = if (key in current.keys) current.keys - key else current.keys + key
        if (keys.isEmpty()) null else current.copy(keys = keys)
    }
}

internal fun UiSession.selectAllFolders(page: String, keys: Collection<String>) {
    if (keys.isNotEmpty()) folderSelection = FolderSelection(page, keys.toSet())
}

internal fun UiSession.endSelection(page: String) {
    if (folderSelection?.page == page) folderSelection = null
}

/** The top bar while folders are being selected: close, count, select all, then the page's actions. */
@Composable
internal fun FolderSelectionBar(
    count: Int,
    total: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onDownload: () -> Unit,
    onHide: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    removeLabel: String = "Remove",
) {
    PinHeader()
    var confirmRemove by remember { mutableStateOf(false) }
    val feedback = rememberHaptics()
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).studioEnter("select").studioPanel(2), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = hapticClick(onClose)) { Icon(Icons.Filled.Close, contentDescription = "Stop selecting") }
        Text("$count selected", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1)
        SelectAllToggle(allSelected = total in 1..count, onSelectAll = onSelectAll, onDeselectAll = onClose)
        SelectionActions(onDownload, onHide, onRemove?.let { { confirmRemove = true } })
    }
    if (confirmRemove && onRemove != null) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("$removeLabel $count ${if (count == 1) "folder" else "folders"}?") },
            text = { Text("They are taken off this page only. Files on your drive are not touched.") },
            confirmButton = {
                TextButton(onClick = {
                    feedback.confirm()
                    confirmRemove = false
                    onRemove()
                }) { Text(removeLabel) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RowScope.SelectionActions(onDownload: () -> Unit, onHide: (() -> Unit)?, onRemove: (() -> Unit)?) {
    IconAction(Icons.Filled.Download, "Download selected folders", onClick = onDownload)
    if (onHide != null) IconAction(Icons.Filled.VisibilityOff, "Hide selected folders from this page", onClick = onHide)
    if (onRemove != null) IconAction(Icons.Filled.DeleteOutline, "Remove selected folders from this page", onClick = onRemove)
}

/* ---------- Tapping the current section again ---------- */

/** Runs [action] each time the section's button is tapped again while this page is in view. */
@Composable
internal fun OnScrollTopRequest(vm: LibraryViewModel, active: Boolean = true, action: suspend () -> Unit) {
    val request = vm.ui.scrollTopRequest
    val top = LocalPageTop.current
    val seen = remember { intArrayOf(request) }
    val latest = androidx.compose.runtime.rememberUpdatedState(action)
    val isActive = androidx.compose.runtime.rememberUpdatedState(active)
    androidx.compose.runtime.LaunchedEffect(request) {
        if (request == seen[0]) return@LaunchedEffect
        seen[0] = request
        if (isActive.value) {
            top?.let { it.opens++ }
            latest.value()
        }
    }
}

/** Scrolls a grid to the top on a repeated tap of its section's button. */
@Composable
internal fun ScrollTopOnRequest(vm: LibraryViewModel, state: androidx.compose.foundation.lazy.grid.LazyGridState, active: Boolean = true) {
    val glide = LocalLibraryTheme.current.studio == null || LocalStudioMotion.current
    OnScrollTopRequest(vm, active) { if (glide) state.glideToTop() else state.scrollToItem(0) }
}

/** From far down, jump most of the way first so the glide to the top stays short and smooth. */
internal suspend fun androidx.compose.foundation.lazy.grid.LazyGridState.glideToTop() {
    if (firstVisibleItemIndex > 24) scrollToItem(12)
    animateScrollToItem(0)
}

internal suspend fun androidx.compose.foundation.lazy.LazyListState.glideToTop() {
    if (firstVisibleItemIndex > 24) scrollToItem(12)
    animateScrollToItem(0)
}


/**
 * One button for Select all and Unselect all: it shows Select all until everything is ticked, then turns into
 * Unselect all. The icon flips with a short scale-and-fade so the change of job is visible.
 */
@Composable
internal fun SelectAllToggle(allSelected: Boolean, onSelectAll: () -> Unit, onDeselectAll: () -> Unit) {
    val label = if (allSelected) "Unselect all" else "Select all"
    val feedback = rememberHaptics()
    val studio = LocalLibraryTheme.current.studio
    val animate = studio == null || LocalStudioMotion.current
    IconButton(onClick = {
        if (studio != null) feedback.toggle(!allSelected)
        if (allSelected) onDeselectAll() else onSelectAll()
    }) {
        androidx.compose.animation.AnimatedContent(
            targetState = allSelected,
            transitionSpec = {
                if (!animate) {
                    androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                } else (androidx.compose.animation.fadeIn(tween(180)) + androidx.compose.animation.scaleIn(tween(220), initialScale = 0.6f)) togetherWith
                    (androidx.compose.animation.fadeOut(tween(120)) + androidx.compose.animation.scaleOut(tween(160), targetScale = 0.6f))
            },
            label = "select_all_toggle",
        ) { all ->
            Icon(if (all) Icons.Filled.Deselect else Icons.Filled.SelectAll, contentDescription = label)
        }
    }
}


/* ---------- Choosing and ordering the Folders tabs ---------- */

/** Visible Folders tabs in order, stored as "0,1,2" (0 Custom, 1 Virtual, 2 Original). */
object FolderSections {
    val ALL = listOf(0, 1, 2)

    fun parse(text: String?): List<Int> {
        val parsed = text.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in ALL }.distinct()
        return parsed.ifEmpty { ALL }
    }

    /** All three in display order: shown ones first in their order, then hidden ones. */
    fun arranged(shown: List<Int>): List<Int> = shown + ALL.filterNot { it in shown }
}

/**
 * Settings › Layout: which Folders tabs show and in what order, one row per tab. Untick a tab to hide it (one always
 * stays); the arrows move a tab left or right. The group around the rows gives the heading and the help.
 */
@Composable
internal fun FolderTabsSetting(vm: LibraryViewModel) {
    val shown = vm.folderSections
    val feedback = rememberHaptics()
    val rows = FolderSections.arranged(shown)
    rows.forEach { section ->
        val on = section in shown
        val at = shown.indexOf(section)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            SkyCheckbox(
                checked = on,
                enabled = !on || shown.size > 1,
                onCheckedChange = { tick -> vm.updateFolderSections(if (tick) shown + section else shown - section) },
            )
            Text(vm.sectionName(section), modifier = Modifier.weight(1f), color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(enabled = on && at > 0, onClick = {
                feedback.tick()
                vm.updateFolderSections(shown.toMutableList().apply { add(at - 1, removeAt(at)) })
            }) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move ${vm.sectionName(section)} earlier") }
            IconButton(enabled = on && at in 0 until shown.lastIndex, onClick = {
                feedback.tick()
                vm.updateFolderSections(shown.toMutableList().apply { add(at + 1, removeAt(at)) })
            }) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move ${vm.sectionName(section)} later") }
        }
    }
}

/* ---------- A header that slides away while scrolling down ---------- */

/**
 * State of a [CollapsingHeader]: how far it is pushed up, and the scroll hook that moves it.
 *
 * As it always was ([floats] false): scrolling down pushes the header away and the list rises into its space; any
 * scroll up brings it back and pushes the list down again.
 *
 * Where pages reach the top of the window ([floats], Cinema Glass and Cinema Droplet; owner, 2026-12-16: "when
 * scrolling up its still creating border where top bar is"): the list is let up into the header's space on the way
 * down as before, and a scroll up does not push it back down: the list keeps the whole screen, and the space comes
 * back when the list is at its top again. Where the page's bar is in the header ([returns]: a phone, with no room for
 * it on the tabs' line) a scroll up slides it back in over the list, so search and the menu are always a flick away;
 * where it is on the tabs' line nothing comes back before the top. A selection's bar is always kept on show ([pins]).
 */
internal class CollapsingHeaderState {
    var height by androidx.compose.runtime.mutableFloatStateOf(0f)

    /** How far what is in the header is slid up out of sight (0 to minus [height]). */
    var offset by androidx.compose.runtime.mutableFloatStateOf(0f)

    /** How far the list has been let up into the header's space (0 to minus [height]). The same as [offset] unless it [floats]. */
    var push by androidx.compose.runtime.mutableFloatStateOf(0f)

    var floats = false

    /** A scroll up slides what is in the header back in over the list. */
    var returns = true

    /** How many things in the header must stay on show (see [PinHeader]). */
    var pins by androidx.compose.runtime.mutableIntStateOf(0)

    /** The header lies over its list and takes no room from it (Videos with its banner): scrolling is never used up on it. */
    var overlaid = false

    /** Whole again, as at the top of a list. */
    fun open() {
        offset = 0f
        push = 0f
    }

    val connection = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
            if (!floats) {
                val target = (offset + available.y).coerceIn(-height, 0f)
                val used = target - offset
                offset = target
                push = target
                return androidx.compose.ui.geometry.Offset(0f, used)
            }
            val moved = headerScroll(offset, push, height, available.y, returns)
            offset = moved.offset
            push = moved.push
            return androidx.compose.ui.geometry.Offset(0f, if (overlaid) 0f else moved.used)
        }

        override fun onPostScroll(
            consumed: androidx.compose.ui.geometry.Offset,
            available: androidx.compose.ui.geometry.Offset,
            source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
        ): androidx.compose.ui.geometry.Offset {
            if (!floats || available.y <= 0f) return androidx.compose.ui.geometry.Offset.Zero
            val moved = headerSettle(offset, push, available.y)
            offset = moved.offset
            push = moved.push
            return androidx.compose.ui.geometry.Offset(0f, if (overlaid) 0f else moved.used)
        }

        /** A fling that reached the top of the list with speed to spare: the header gets its space back, quickly. */
        override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
            if (floats && available.y > 0f && push < 0f) {
                androidx.compose.animation.core.animate(push, 0f, animationSpec = androidx.compose.animation.core.tween(180)) { value, _ ->
                    push = value
                    offset = maxOf(offset, value)
                }
            }
            return androidx.compose.ui.unit.Velocity.Zero
        }
    }
}

/** The header the caller is in; null outside one. */
internal val LocalHeader = androidx.compose.runtime.compositionLocalOf<CollapsingHeaderState?> { null }

/** Keeps the header it is in on show for as long as the caller is on the page: a selection's bar must never be out of sight. */
@Composable
internal fun PinHeader() {
    val header = LocalHeader.current ?: return
    androidx.compose.runtime.DisposableEffect(header) {
        header.pins++
        onDispose { header.pins-- }
    }
}

/** Where a floating header is after a scroll: [offset] and [push] as in [CollapsingHeaderState], and how much of the scroll it [used]. */
internal data class HeaderMove(val offset: Float, val push: Float, val used: Float)

/**
 * A floating header before the list has had [scroll] (up is positive). Down: the list is let up into the header's
 * space, which uses the scroll up, and what is in the header slides away with it. Up: the scroll is left to the
 * list, and what is in the header slides back in over it if it [returns].
 */
internal fun headerScroll(offset: Float, push: Float, height: Float, scroll: Float, returns: Boolean = true): HeaderMove =
    if (scroll < 0f) {
        val pushed = (push + scroll).coerceAtLeast(-height)
        HeaderMove((offset + scroll).coerceAtLeast(-height), pushed, pushed - push)
    } else {
        HeaderMove(if (returns) (offset + scroll).coerceAtMost(0f) else offset, push, 0f)
    }

/** A floating header after the list could not use [left] of a scroll up: it is at its top, and gets its space back. */
internal fun headerSettle(offset: Float, push: Float, left: Float): HeaderMove {
    val pushed = (push + left).coerceAtMost(0f)
    return HeaderMove(maxOf(offset, pushed), pushed, pushed - push)
}

@Composable
internal fun rememberCollapsingHeader(): CollapsingHeaderState = remember { CollapsingHeaderState() }

/**
 * Lays out [content] with the part pushed away cut off, so the list below rises into the space. Where pages reach the
 * top of the window ([LocalPageTop]), the page's header also keeps the room the bars there need, above its content,
 * and floats back over the list on a scroll up (see [CollapsingHeaderState]).
 */
@Composable
internal fun CollapsingHeader(
    state: CollapsingHeaderState,
    resetKey: Any?,
    /** The header of a page shown inside another page that has a header of its own (a folder opened in the Folders hub). */
    inside: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val top = LocalPageTop.current
    state.floats = top != null
    // With the page's bar on the tabs' line there is nothing in the header that has to be within reach mid-list.
    state.returns = LocalTopLine.current == null
    // A new page, or the section's button tapped again: whole again.
    androidx.compose.runtime.LaunchedEffect(resetKey, top?.opens) { state.open() }
    val me = remember { Any() }
    if (top != null) androidx.compose.runtime.DisposableEffect(top) {
        top.join(me, inside)
        onDispose { top.leave(me) }
    }
    val veil = LocalLibraryTheme.current.background
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth()
            // Floating, it is drawn over the list below it and reaches out of its own (shrunk) box; else it is cut to it.
            .then(if (top != null) Modifier.zIndex(1f) else Modifier.clipToBounds())
            .then(
                if (top == null) Modifier else Modifier.drawWithContent {
                    val whole = state.height
                    val room = if (top.leads(me)) top.inset.coerceAtLeast(0).toFloat() else 0f
                    // What has slid back in lies over the list, below the space the list has not been let into.
                    val span = headerFloat(if (state.pins > 0) 0f else state.offset, state.push, whole, room)
                    // (Videos says how much of its banner is under the bars: on the banner they need nothing behind them.)
                    val strength = top.shade().coerceIn(0f, 1f)
                    if (span != null && strength > 0f) {
                        // Behind it the page's own colour, so its words never lie on the list's: from the top of the
                        // page, thinning out below it, and as wide as the page whatever margins the header stands in.
                        val foot = span.endInclusive
                        val tail = 28.dp.toPx()
                        val wide = 64.dp.toPx()
                        drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to veil.copy(alpha = 0.9f), foot / (foot + tail) to veil.copy(alpha = 0.8f), 1f to veil.copy(alpha = 0f),
                                startY = 0f, endY = foot + tail,
                            ),
                            androidx.compose.ui.geometry.Offset(-wide, 0f), androidx.compose.ui.geometry.Size(size.width + wide * 2, foot + tail), alpha = strength,
                        )
                    }
                    // It slides out from under the bars' room, and is cut off there.
                    clipRect(left = 0f, top = room, right = size.width, bottom = Float.MAX_VALUE / 4) { this@drawWithContent.drawContent() }
                },
            )
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
                // Read while laying out, so the room is there in the very frame the header appears.
                val room = if (top != null && top.leads(me)) top.inset.coerceAtLeast(0) else 0
                val height = placeable.height + room
                val was = state.height
                state.height = height.toFloat()
                // Taller or shorter while it is wholly away (a notice came or went above a list in mid-scroll): still wholly away.
                if (top != null && was > 0f && was != state.height && state.push <= -was) {
                    state.push = -state.height
                    if (state.offset <= -was) state.offset = -state.height
                }
                if (top == null) {
                    val shown = (height + state.offset).toInt().coerceIn(0, height)
                    layout(placeable.width, shown) { placeable.place(0, room + state.offset.toInt()) }
                } else {
                    // Its box is the space the list has not been let into; what is in it slides by itself, fading as it goes.
                    val kept = (height + state.push).toInt().coerceIn(0, height)
                    val slid = if (state.pins > 0) 0 else state.offset.toInt()
                    layout(placeable.width, kept) { placeable.place(0, room + slid) }
                }
            },
        content = { androidx.compose.runtime.CompositionLocalProvider(LocalHeader provides state) { content() } },
    )
}

/**
 * Where a floating header's content lies over the list, top to bottom in the header's own measure: from the foot of
 * the space the list has not been let into (never above the bars' [room]) to the content's foot. Null when none of it does.
 */
internal fun headerFloat(offset: Float, push: Float, height: Float, room: Float): ClosedFloatingPointRange<Float>? {
    val from = maxOf(room, height + push)
    val to = height + offset
    return if (to > from + 0.5f) from..to else null
}


/** The total at the end of a list ("581 folders · Name ↑"). */
@Composable
internal fun ListTotal(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}
