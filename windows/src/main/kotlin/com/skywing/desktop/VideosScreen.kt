package com.skywing.desktop

import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SORT_NAMES = listOf("Name", "Recently added", "File size")
private val SOURCE_NAMES = listOf("All", "This PC", "Network")

/**
 * "Sort by ›" in the Videos page's ⋮ (canvas board 3): the sorts, with a dot on the one in use. Like Windows, the row
 * doesn't repeat the sort in use (owner's picture review, 2026-11-30).
 */
internal fun videoSortMenu(sort: Int, onSort: (Int) -> Unit): MenuAction = MenuAction(
    "Sort by", SkyIcon.Sort,
    children = SORT_NAMES.mapIndexed { index, name -> MenuAction(name, chosen = index == sort) { onSort(index) } },
)

/** Whether [entry] belongs under the source chip [source] ([SOURCE_NAMES]); every row on the page uses it (B39). */
private fun inSource(entry: WindowsMediaEntry, source: Int): Boolean = when (source) {
    1 -> entry.sourceType == "PC"
    2 -> entry.sourceType == "SMB"
    else -> true
}

/** Every video in one grid, with Continue watching on top, like the Videos tab on Android. */
@Composable
internal fun VideosScreen(
    library: LibraryModel,
    organizer: Organizer,
    hub: HubState,
    selection: SelectionState,
    history: Map<String, WindowsWatchRecord>,
    onPlay: (File, List<File>) -> Unit,
    onPlayAll: (List<File>) -> Unit,
    onResume: (File, Double) -> Unit,
    onRename: (File) -> Unit,
    /** Opens Files, where folders on this PC are added. */
    onAddFolder: () -> Unit,
    /** Resumes with a queue and says whether it moves on by itself (the card menu's Resume). */
    onResumeQueue: (file: File, position: Double, queue: List<File>, autoNext: Boolean) -> Unit = { file, position, _, _ -> onResume(file, position) },
    onSetWatched: (List<File>, Boolean) -> Unit = { _, _ -> },
    marks: LibraryMarks = LibraryMarks(),
    /** Takes videos out of Continue watching; they keep their place for Resume. */
    onHideFromContinue: (List<File>) -> Unit = {},
    /** Undo on the notice after a Remove: the videos are back in Continue watching. */
    onShowInContinue: (List<File>) -> Unit = {},
    /** Asks to delete real videos (Main shows the warning); null leaves Delete out. */
    onDelete: ((List<File>) -> Unit)? = null,
) {
    val views = LocalLibraryViews.current
    // Starts with the last list shown, so the grid keeps its place when coming back from a video.
    val shown by produceState(hub.lastResult<List<WindowsMediaEntry>>(VIDEOS_PAGE) ?: emptyList(), library.all, hub.videoSource, hub.videoSort, hub.videoQuery) {
        val source = hub.videoSource
        val sort = hub.videoSort
        val term = hub.videoQuery.trim()
        value = withContext(Dispatchers.Default) {
            val filtered = library.all.filter { entry ->
                inSource(entry, source) &&
                    (term.isEmpty() || entry.file.name.contains(term, ignoreCase = true))
            }
            when (sort) {
                1 -> filtered.sortedByDescending { it.modified }
                2 -> filtered.sortedByDescending { it.size }
                else -> filtered
            }
        }.also { hub.keepResult(VIDEOS_PAGE, it) }
    }
    val byPath = library.byPath
    val artwork = LocalCovers.current?.artwork
    val artworkOn = artwork?.settings?.enabled == true
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    var cover by remember { mutableStateOf<CoverTarget?>(null) }
    var filing by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val continueItems = remember(history, byPath, hub.videoSource) { continueItems(history, byPath) { inSource(it, hub.videoSource) } }
    // The same menu on the grid's cards and on Continue watching's; its Select starts the selection of the card's own
    // place (the grid's, or the row's: canvas board 5).
    val videoMenu: (WindowsMediaEntry, () -> Unit) -> List<MenuAction> = { entry, select ->
        libraryVideoMenu(
            entry, shown, history, marks, artwork, artworkOn, onPlay, onResumeQueue, onSetWatched, onRename,
            changePicture = { cover = videoCoverTarget(entry) },
            addToFolder = { filing = false to entry.path },
            addToVirtual = { filing = true to entry.path },
            details = { scope.launch { info = entry.file.name to videoDetailsText(entry, marks.isWatched(entry)) } },
            select = select,
            onDelete = onDelete,
        )
    }
    // Continue watching's selection is its own: it ends when the grid starts selecting, when the search hides the row,
    // when another source is chosen and when the row's last video goes.
    LaunchedEffect(selection.active, hub.videoQuery.isBlank(), hub.videoSource, continueItems.isEmpty()) { hub.continuePicks.clear() }
    // The notice after a Remove from Continue watching, with Undo; it outlives the row.
    var removed by remember { mutableStateOf<List<File>?>(null) }

    // Ctrl+F anywhere on the page opens its search (not while selecting, when the search isn't shown).
    val search = remember { SearchBox() }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().searchKey(search), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (selection.active) {
            SelectionBar(selection, shown, organizer, { _, files -> onPlayAll(files) }, onSetWatched, onDelete = onDelete)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PageTitle(
                    "Videos",
                    if (library.loading) "Loading your library…" else "${shown.size} of ${library.all.size} videos",
                    Modifier.weight(1f),
                )
                // Esc clears what is typed and closes the box; Esc again goes back (shellBack).
                SearchButton(search, hub.videoQuery, { hub.videoQuery = it }, "Search videos", width = 260.dp)
            }
            // One line (canvas board 3): Select moves into the ⋮ when the line is short of room; Sort is in the ⋮.
            ToolbarLine(
                lead = { SkyChipBar(SOURCE_NAMES, hub.videoSource, { hub.videoSource = it }) },
                optional = listOf(BarButton(MenuAction("Select", SkyIcon.SelectBox, enabled = shown.isNotEmpty()) { selection.active = true })),
                more = listOf(videoSortMenu(hub.videoSort) { hub.videoSort = it }),
                primary = {
                    SkyButton("Play all", {
                        if (shown.isNotEmpty()) onPlayAll(shown.map { e -> e.file })
                    }, enabled = shown.isNotEmpty(), icon = SkyIcon.Play)
                },
            ) {
                ViewButton(VIDEOS_PAGE, actors = false, videos = true)
            }
        }
        // With This PC chosen and nothing found on it, the page says so and offers the way to add a folder (B39).
        val thisPcEmpty = !library.loading && hub.videoSource == 1 && hub.videoQuery.isBlank() && shown.isEmpty()
        // Continue watching sits at the top of the same grid, so the whole page scrolls top to bottom.
        val header: LazyGridScope.() -> Unit = {
            if (continueItems.isNotEmpty() && hub.videoQuery.isBlank() && !selection.active) {
                // One row with arrows (owner, 2026-11-29), not a block of the grid's lines.
                item(span = { GridItemSpan(maxLineSpan) }, key = "continue-row") {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val adaptive = LocalAdaptive.current
                        val columns = adaptive.gridColumns(maxWidth)
                        val column = (maxWidth - adaptive.gridGap * (columns - 1)) / columns
                        ContinueRow(
                            continueItems, cardWidth = maxOf(260.dp, column),
                            onOpen = { entry, record -> onResume(entry.file, record.position) },
                            menu = videoMenu,
                            onRemove = { chosen ->
                                val files = chosen.map { it.file }
                                onHideFromContinue(files)
                                removed = files
                            },
                            gap = adaptive.gridGap,
                            aspect = views.of(VIDEOS_PAGE).videoAspect,
                            detail = { record -> formatClock(record.position) + " of " + formatClock(record.duration) },
                            picks = hub.continuePicks,
                        )
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "all-label") { SectionLabel("All videos") }
            }
        }
        VideoGridView(
            entries = shown,
            state = hub.grid(VIDEOS_PAGE),
            organizer = organizer,
            selection = selection,
            history = history,
            onPlay = onPlay,
            modifier = Modifier.weight(1f),
            header = header,
            emptyText = when {
                library.loading -> "Loading…"
                thisPcEmpty -> "No videos on this PC yet. Add a folder on this PC to see its videos here."
                else -> "No videos yet. Add folders or a network share in Files."
            },
            emptyAction = if (thisPcEmpty) MenuAction("Add folder", SkyIcon.Add) { onAddFolder() } else null,
            menu = { entry -> videoMenu(entry) { selection.toggle(entry.path) } },
            onOpen = { entry ->
                val at = resumePosition(history, entry)
                if (at != null) onResumeQueue(entry.file, at, shown.map { it.file }, false) else onPlay(entry.file, shown.map { it.file })
            },
        )
    }
    removed?.let { files ->
        key(files) {
            UndoNotice(
                continueRemovedText(files.size),
                onUndo = { onShowInContinue(files); removed = null },
                onGone = { if (removed === files) removed = null },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp),
            )
        }
    }
    }
    info?.let { (title, text) -> InfoDialog(title, text) { info = null } }
    cover?.let { target -> ChangeCoverDialog(target) { cover = null } }
    filing?.let { (virtual, path) -> FileIntoFolderDialog(organizer, virtual, listOf(path), onDismiss = { filing = null }, onDone = {}) }
}
