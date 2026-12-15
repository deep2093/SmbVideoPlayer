package com.deepak.videolibrary.ui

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
    Box(modifier.fillMaxWidth().height(HUB_LINE_HEIGHT), contentAlignment = Alignment.CenterStart) {
        val bar = bars[page]
        CompositionLocalProvider(LocalHubTitle provides title) {
            if (bar != null) {
                bar()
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
    Box(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = hapticClick(onClick), onLongClick = { menu = true }, onLongClickLabel = "Options for $title")
            .padding(vertical = 14.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        SkyDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { menuItems { menu = false } }
        Text(
            title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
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
    var confirmRemove by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Stop selecting") }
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
    val seen = remember { intArrayOf(request) }
    val latest = androidx.compose.runtime.rememberUpdatedState(action)
    val isActive = androidx.compose.runtime.rememberUpdatedState(active)
    androidx.compose.runtime.LaunchedEffect(request) {
        if (request == seen[0]) return@LaunchedEffect
        seen[0] = request
        if (isActive.value) latest.value()
    }
}

/** Scrolls a grid to the top on a repeated tap of its section's button. */
@Composable
internal fun ScrollTopOnRequest(vm: LibraryViewModel, state: androidx.compose.foundation.lazy.grid.LazyGridState, active: Boolean = true) {
    OnScrollTopRequest(vm, active) { state.glideToTop() }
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
    IconButton(onClick = { if (allSelected) onDeselectAll() else onSelectAll() }) {
        androidx.compose.animation.AnimatedContent(
            targetState = allSelected,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(tween(180)) + androidx.compose.animation.scaleIn(tween(220), initialScale = 0.6f)) togetherWith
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
                vm.updateFolderSections(shown.toMutableList().apply { add(at - 1, removeAt(at)) })
            }) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move ${vm.sectionName(section)} earlier") }
            IconButton(enabled = on && at in 0 until shown.lastIndex, onClick = {
                vm.updateFolderSections(shown.toMutableList().apply { add(at + 1, removeAt(at)) })
            }) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move ${vm.sectionName(section)} later") }
        }
    }
}

/* ---------- A header that slides away while scrolling down ---------- */

/** State of a [CollapsingHeader]: how far it is pushed up, and the scroll hook that moves it. */
internal class CollapsingHeaderState {
    var height by androidx.compose.runtime.mutableFloatStateOf(0f)
    var offset by androidx.compose.runtime.mutableFloatStateOf(0f)

    /** Scrolling down first pushes the header away; scrolling up (anywhere in the list) brings it back. */
    val connection = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
            val target = (offset + available.y).coerceIn(-height, 0f)
            val used = target - offset
            offset = target
            return androidx.compose.ui.geometry.Offset(0f, used)
        }
    }
}

@Composable
internal fun rememberCollapsingHeader(): CollapsingHeaderState = remember { CollapsingHeaderState() }

/**
 * Lays out [content] with the part pushed away cut off, so the list below rises into the space. Where pages reach the
 * top of the window ([LocalPageTop]), the page's header also keeps the room the bars there need, above its content,
 * and that room slides away and comes back with it.
 */
@Composable
internal fun CollapsingHeader(
    state: CollapsingHeaderState,
    resetKey: Any?,
    /** The header of a page shown inside another page that has a header of its own (a folder opened in the Folders hub). */
    inside: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    androidx.compose.runtime.LaunchedEffect(resetKey) { state.offset = 0f }
    val top = LocalPageTop.current
    val me = remember { Any() }
    if (top != null) androidx.compose.runtime.DisposableEffect(top) {
        top.join(me, inside)
        onDispose { top.leave(me) }
    }
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
            // Read while laying out, so the room is there in the very frame the header appears.
            val room = if (top != null && top.leads(me)) top.inset.coerceAtLeast(0) else 0
            val height = placeable.height + room
            state.height = height.toFloat()
            val shown = (height + state.offset).toInt().coerceIn(0, height)
            layout(placeable.width, shown) { placeable.place(0, room + state.offset.toInt()) }
        },
        content = content,
    )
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
