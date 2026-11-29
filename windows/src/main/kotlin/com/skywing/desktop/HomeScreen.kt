package com.skywing.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.theme.SkyRadius
import java.io.File
import kotlinx.coroutines.launch

internal const val HOME_PAGE = "home"

private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

/**
 * The start page (M3 design brief 5.3, decision O3): Continue watching, then the videos added most recently. No pinned
 * folders. With nothing in the library it says how to start; while the library loads it shows the shape of the page.
 */
@Composable
internal fun HomeScreen(
    library: LibraryModel,
    hub: HubState,
    history: Map<String, WindowsWatchRecord>,
    onPlay: (File, List<File>) -> Unit,
    onResume: (File, Double) -> Unit,
    /** Opens Videos, where every video is. */
    onSeeAll: () -> Unit,
    /** Opens the folder chooser; a chosen folder is added and scanned on Files and drives. */
    onAddFolder: () -> Unit,
    /** With it, every card has the video menu of the other pages (owner, 2026-11-29); without it, none. */
    organizer: Organizer? = null,
    marks: LibraryMarks = LibraryMarks(),
    onSetWatched: (List<File>, Boolean) -> Unit = { _, _ -> },
    onRename: (File) -> Unit = {},
    /** Resumes with a queue and says whether it moves on by itself (the card menu's Resume). */
    onResumeQueue: (file: File, position: Double, queue: List<File>, autoNext: Boolean) -> Unit = { file, position, _, _ -> onResume(file, position) },
    /** Takes videos out of Continue watching; they keep their place for Resume. */
    onHideFromContinue: (List<File>) -> Unit = {},
    /** Undo on the notice after a Remove: the videos are back in Continue watching. */
    onShowInContinue: (List<File>) -> Unit = {},
    /** Asks to delete real videos (Main shows the warning); null leaves Delete out. */
    onDelete: ((List<File>) -> Unit)? = null,
) {
    val adaptive = LocalAdaptive.current
    val byPath = library.byPath
    val continueItems = remember(history, byPath) { continueItems(history, byPath) }
    // With the row gone (its last video removed) its selection ends, so Esc isn't spent on one nobody sees.
    LaunchedEffect(continueItems.isEmpty()) { if (continueItems.isEmpty()) hub.continuePicks.clear() }
    val artwork = LocalCovers.current?.artwork
    val artworkOn = artwork?.settings?.enabled == true
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    var cover by remember { mutableStateOf<CoverTarget?>(null) }
    var filing by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    // Home's grid has no selection; Continue watching's cards get the row's own Select.
    val videoMenu: (WindowsMediaEntry, List<WindowsMediaEntry>, (() -> Unit)?) -> List<MenuAction> = { entry, queue, select ->
        if (organizer == null) emptyList() else libraryVideoMenu(
            entry, queue, history, marks, artwork, artworkOn, onPlay, onResumeQueue, onSetWatched, onRename,
            changePicture = { cover = videoCoverTarget(entry) },
            addToFolder = { filing = false to entry.path },
            addToVirtual = { filing = true to entry.path },
            details = { scope.launch { info = entry.file.name to videoDetailsText(entry, marks.isWatched(entry)) } },
            select = select,
            onDelete = onDelete,
        )
    }
    // The notice after a Remove from Continue watching, with Undo (canvas board 5); it outlives the row.
    var removed by remember { mutableStateOf<List<File>?>(null) }
    val recent = remember(library.all) { library.all.sortedByDescending { it.modified } }
    val newThisWeek = remember(recent) {
        val since = System.currentTimeMillis() - WEEK_MS
        recent.count { it.modified >= since }
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PageTitle("Home", library.notice ?: if (library.loading) "Loading your library…" else null)
        when {
            library.loading && library.all.isEmpty() -> HomeSkeleton(Modifier.weight(1f))
            library.all.isEmpty() -> HomeEmpty(onAddFolder, Modifier.weight(1f))
            else -> BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val gap = adaptive.gridGap
                val columns = adaptive.gridColumns(maxWidth)
                val column = (maxWidth - gap * (columns - 1)) / columns
                // Continue watching cards are at least 260 dp, so the time left and the title stay readable.
                val continueWidth = maxOf(260.dp, column)
                KeepFirstItemAcrossColumns(hub.grid(HOME_PAGE))
                // The whole page is one Tab stop (spec 5.10): the arrows move between its cards and See all.
                OneTabStop(Modifier.fillMaxSize()) { LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = hub.grid(HOME_PAGE),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (continueItems.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "continue-row") {
                            val queue = continueItems.map { it.first }
                            ContinueRow(
                                continueItems, cardWidth = continueWidth,
                                onOpen = { entry, record -> onResume(entry.file, record.position) },
                                menu = { entry, select -> videoMenu(entry, queue, select) },
                                onRemove = { chosen ->
                                    val files = chosen.map { it.file }
                                    onHideFromContinue(files)
                                    removed = files
                                },
                                gap = gap,
                                title = { modifier -> HomeSectionTitle(CONTINUE_TITLE, modifier) },
                                actions = { SkyButton("See all", onSeeAll, subtle = true) },
                                picks = hub.continuePicks,
                            )
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "recent-label") {
                        HomeSectionHeader("Recently added", detail = if (newThisWeek > 0) "$newThisWeek new this week" else null)
                    }
                    val shown = recent.take(columns * 2)
                    items(shown, key = { "recent:" + it.path.lowercase() }) { entry ->
                        var open by remember { mutableStateOf(false) }
                        val options = { videoMenu(entry, recent, null) }
                        Box {
                            VideoCard(
                                entry = entry, onClick = { onPlay(entry.file, recent.map { it.file }) },
                                onLongClick = { if (options().isNotEmpty()) open = true },
                                modifier = Modifier.cardKeys(options) { open = true },
                            )
                            SkyMenu(open, { open = false }, if (open) options() else emptyList())
                        }
                    }
                } }
            }
        }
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
    if (organizer != null) filing?.let { (virtual, path) -> FileIntoFolderDialog(organizer, virtual, listOf(path), onDismiss = { filing = null }, onDone = {}) }
}

/** A section heading on Home; Continue watching's sits in its row with the arrows ([ContinueRow]). */
@Composable
private fun HomeSectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, color = LocalSkyTheme.current.colors.text, style = MaterialTheme.typography.titleMedium, modifier = modifier.padding(top = 8.dp))
}

@Composable
private fun HomeSectionHeader(title: String, detail: String? = null, action: String? = null, onAction: () -> Unit = {}) {
    val c = LocalSkyTheme.current.colors
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = c.text, style = MaterialTheme.typography.titleMedium)
        if (detail != null) Text(detail, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        Box(Modifier.weight(1f))
        if (action != null) SkyButton(action, onAction, subtle = true)
    }
}

/** What Home says with no videos yet, and the way to add some. */
@Composable
private fun HomeEmpty(onAddFolder: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalSkyTheme.current.colors
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        SkyIconView(SkyIcon.VideoLibrary, c.textSecondary, size = 40.dp)
        Text("Add a folder to see your videos here", color = c.text, style = MaterialTheme.typography.titleMedium)
        SkyButton("Add folder", onAddFolder, icon = SkyIcon.Add)
    }
}

/** Grey card shapes where Home's cards will be, while the library loads. Still, so nothing moves before it's ready. */
@Composable
private fun HomeSkeleton(modifier: Modifier = Modifier) {
    val adaptive = LocalAdaptive.current
    val c = LocalSkyTheme.current.colors
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = adaptive.gridGap
        val columns = adaptive.gridColumns(maxWidth)
        val width: Dp = (maxWidth - gap * (columns - 1)) / columns
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            Box(Modifier.width(180.dp).height(20.dp).clip(RoundedCornerShape(6.dp)).background(c.layer2))
            repeat(2) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(columns) {
                        Box(Modifier.width(width).aspectRatio(16f / 9f).clip(RoundedCornerShape(SkyRadius.card)).background(c.layer2))
                    }
                }
            }
        }
    }
}
