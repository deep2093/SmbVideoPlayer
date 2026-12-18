package com.deepak.videolibrary.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.R

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.thumbs.ThumbStore
import java.io.File
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import kotlin.math.roundToInt
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned

/** A card's length: watch history, then the server's length (as the banner), then what the phone saved; 0 when none. */
internal fun cardLengthMs(historyMs: Long?, serverMs: Long?, savedMs: Long?): Long =
    historyMs?.takeIf { it > 0L } ?: serverMs?.takeIf { it > 0L } ?: savedMs?.takeIf { it > 0L } ?: 0L

/** The two ways to set up a new device (Phase 4C): the server with a pairing code only, or a drive (SMB) as before. */
@Composable
private fun FirstRunChoice(onOpenSettings: (String) -> Unit) {
    Column(Modifier.padding(vertical = 24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
        Text("Set up SkyWing", style = MaterialTheme.typography.titleMedium)
        Text("Use your SkyWing Server with just a pairing code, or a network drive as before.")
        androidx.compose.material3.Button(onClick = { onOpenSettings("Server") }) { Text("Use a SkyWing Server") }
        androidx.compose.material3.OutlinedButton(onClick = { onOpenSettings("Drive") }) { Text("Use a drive (SMB)") }
        Text("Pair at home, on the same Wi-Fi as the server.", style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun VideosScreen(
    vm: LibraryViewModel,
    gridState: LazyGridState,
    onPlay: (VideoEntity, List<VideoEntity>) -> Unit,
    onBackToFolders: (() -> Unit)? = null,
    /** Opens a Settings page by its id ("Server", "Drive"): the empty screen's two ways to set up (Phase 4C). */
    onOpenSettings: (String) -> Unit = {},
) {
    val videos = vm.videoPages.collectAsLazyPagingItems()
    val studio = LocalLibraryTheme.current.studio
    val query by vm.query.collectAsStateWithLifecycle()
    val group by vm.groupFilter.collectAsStateWithLifecycle()
    val matchFolder by vm.matchFolderFilter.collectAsStateWithLifecycle()
    val selectedGroup = group ?: matchFolder?.name
    // Each folder page (and the all-videos page) has its own card shape.
    val page = when {
        group != null -> Pages.virtualFolder(group!!)
        matchFolder != null && matchFolder!!.id > 0 -> Pages.customFolder(matchFolder!!.id)
        matchFolder != null -> Pages.drivePick(matchFolder!!.sourcePath.orEmpty())
        else -> Pages.VIDEOS
    }
    val aspect = cardAspect(vm, page)
    var searchExpanded by rememberSaveable { mutableStateOf(query.isNotBlank()) }
    val total by vm.videoCount.collectAsStateWithLifecycle()
    // Phase 4C: the first-run choice and its words follow attaching and leaving at once.
    val serverNow by vm.serverNow.collectAsStateWithLifecycle()
    val count by vm.videoResultsCount.collectAsStateWithLifecycle()
    val continueWatching by vm.continuing.collectAsStateWithLifecycle()
    var addDialog by remember { mutableStateOf(false) }
    var videoSearch by remember { mutableStateOf("") }
    // The Videos banner (Settings > Videos banner): only on Videos itself, never inside a folder or a search, and only
    // once it is switched on and has folders ticked. Read again when the library changes (a scan found new videos).
    val library by vm.namespace.collectAsStateWithLifecycle()
    val banner by rememberBannerSettings(library)
    val bannerShown = banner.on && group == null && matchFolder == null && query.isEmpty() && !searchExpanded
    // What the loaded videos were asked for: another library, folders or order must never show the last one's videos.
    // How the banner looks is no part of it: made bigger it keeps its videos, and never goes away for a moment.
    val bannerSource = Triple(library, banner.folders, banner.order)
    val shuffled = banner.order == BannerOrder.SHUFFLE
    // Shuffle: a new order each time Videos opens (and for other folders or another library), gone through a
    // handful at a time. [0] is the order's seed, [1] the handful it has come to.
    val shuffle = remember(bannerSource) { longArrayOf(newBannerShuffle(), 0L) }
    // The handful after the one that shows, read while that shows: its first picture is looked at before its turn.
    var following by remember(bannerSource) { mutableStateOf<BannerHandful?>(null) }
    // Counted up each time a handful was loaded: what follows it is read then, and only then.
    var handfulsLoaded by remember { mutableIntStateOf(0) }
    // One load at a time: a scan's reload and the banner's next handful must not cross.
    val bannerGate = remember { kotlinx.coroutines.sync.Mutex() }
    var bannerLoad by remember { mutableStateOf<Pair<Any?, List<VideoEntity>>>(null to emptyList()) }
    val bannerSourceNow by androidx.compose.runtime.rememberUpdatedState(bannerSource)
    // A video hidden from a menu (the banner's own, say) leaves the banner as it leaves the list: the count above counts it.
    val hidden by vm.hiddenItems.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(bannerSource, bannerShown, total, hidden) {
        if (!bannerShown) return@LaunchedEffect
        // The same banner asked again because a scan counted more videos in, or one was hidden: wait until it settles.
        if (bannerLoad.first == bannerSource) kotlinx.coroutines.delay(600)
        bannerGate.withLock {
            var found = vm.bannerVideos(banner.folders, shuffled, shuffle[0], skip = shuffle[1].toInt() * BANNER_LIMIT)
            if (found.isEmpty() && shuffle[1] > 0L) {
                // Fewer videos than there were (a scan, a folder taken away): from the start of the order.
                shuffle[1] = 0L
                found = vm.bannerVideos(banner.folders, shuffled, shuffle[0])
            }
            bannerLoad = bannerSource to found
            following = null
            handfulsLoaded++
        }
    }
    suspend fun readFollowing(): BannerHandful {
        val next = vm.bannerVideos(banner.folders, true, shuffle[0], skip = (shuffle[1].toInt() + 1) * BANNER_LIMIT)
        if (next.isNotEmpty()) return BannerHandful(shuffle[0], shuffle[1] + 1, next)
        // Every video has had its turn: a new order, from its start.
        val seed = newBannerShuffle()
        return BannerHandful(seed, 0L, vm.bannerVideos(banner.folders, true, seed))
    }
    androidx.compose.runtime.LaunchedEffect(handfulsLoaded) {
        if (shuffled && bannerLoad.first == bannerSource) bannerGate.withLock { following = readFollowing() }
    }
    val nextHandful: (suspend () -> Unit)? = if (!shuffled) null else ({
        val source = bannerSource
        bannerGate.withLock {
            if (source != bannerSourceNow) return@withLock
            val next = following ?: readFollowing()
            if (next.videos.isEmpty() || source != bannerSourceNow) return@withLock
            shuffle[0] = next.seed
            shuffle[1] = next.number
            following = null
            bannerLoad = source to next.videos
            handfulsLoaded++
        }
    })
    // Kept while you are in a folder or a search, so coming back does not push the page down a moment later.
    val bannerVideos = if (bannerShown && bannerLoad.first == bannerSource) bannerLoad.second else emptyList()
    // Scroll to top only when the filter changes while visible; returning from the player or
    // another tab keeps the previous position.
    ScrollToTopOnChange(Triple(query, group, matchFolder?.id), gridState)
    // The whole top area slides away while scrolling down and comes back on any scroll up.
    val header = rememberCollapsingHeader()
    // With the banner the page is laid out differently: the list starts at the very top and runs from edge to edge,
    // and the top bar lies over the banner's picture. Without it nothing here changes anything.
    val bleed = bannerVideos.isNotEmpty()
    val bleedNow by androidx.compose.runtime.rememberUpdatedState(bleed)
    val bannerFadePx = with(androidx.compose.ui.platform.LocalDensity.current) { BANNER_FADE.toPx() }
    // With the banner the list also runs up behind the status bar, when the page starts right under it (nothing such
    // as a notice lies between them). Zero otherwise, and always without the banner.
    val statusBar = androidx.compose.foundation.layout.WindowInsets.systemBarsIgnoringVisibility.getTop(androidx.compose.ui.platform.LocalDensity.current)
    val riseLimit by androidx.compose.runtime.rememberUpdatedState(statusBar + LocalTopTabsStrip.current)
    // Cinema Glass and Cinema Droplet: the page itself reaches the top of the window (see PageTop.kt), so nothing is
    // lifted; the room the bars need is part of the top bar here.
    val top = LocalPageTop.current
    val reachesTop by androidx.compose.runtime.rememberUpdatedState(top != null)
    // Taken to start right under them until it is placed, as it nearly always does: so the banner does not jump up a
    // moment after the page appears. Read only through `rise`, so a page moving (a notice sliding in) composes
    // nothing again unless the answer changes.
    val pageTop = remember { androidx.compose.runtime.mutableIntStateOf(riseLimit) }
    val rise by remember { androidx.compose.runtime.derivedStateOf { if (reachesTop) 0 else bannerRise(bleedNow, pageTop.intValue, riseLimit) } }
    val riseNow by androidx.compose.runtime.rememberUpdatedState(rise)
    // How much of the banner's top lies behind the bars: what the list was lifted by, or the room the page keeps.
    val under = if (bleed && top != null) top.inset else rise
    StayAtTopWhenARowArrives(gridState, bleed, BANNER_KEY)
    // How much of the banner is still below the top bar, 1 to 0 over its last stretch. Read while drawing.
    val bannerPresence: () -> Float = {
        val first = gridState.layoutInfo.visibleItemsInfo.firstOrNull()
        if (!bleedNow || first == null || first.key != BANNER_KEY) 0f
        else bannerPresenceAt(first.offset.y + first.size.height, header.height + header.offset + riseNow, bannerFadePx)
    }
    // Over the picture the top bar's words and buttons are white, in every theme; off it they are the page's own.
    val overBanner by remember { androidx.compose.runtime.derivedStateOf { bannerPresence() > 0.5f } }
    val pageInk = androidx.compose.material3.LocalContentColor.current
    // (A light look's banner is light at its top, and keeps the page's dark ink.)
    val lightBanner = LocalLibraryTheme.current.light
    val ink = if (overBanner && !lightBanner) Color.White else pageInk
    val headerInk = if (studio != null && !LocalStudioMotion.current) ink else
        androidx.compose.animation.animateColorAsState(ink, label = "top bar ink").value
    // The banner's picture is its own shade under the status bar.
    // Asked through the newest of it: the same page shows another list when a folder is opened or left.
    val presenceNow by androidx.compose.runtime.rememberUpdatedState(bannerPresence)
    // With the banner the bar lies over the list and takes no room from it, so no scrolling is used up on it.
    header.overlaid = bleed
    // The section's button tapped again: the list goes to its top (AppRoot), and the header opens with it.
    OnScrollTopRequest(vm) {}
    if (top != null) androidx.compose.runtime.DisposableEffect(top) {
        top.shade = { 1f - presenceNow() }
        onDispose { top.shade = { 1f } }
    }
    VideosPage(
        bleed,
        Modifier.fillMaxSize()
            .onGloballyPositioned { pageTop.intValue = it.positionInWindow().y.roundToInt() }
            .nestedScroll(header.connection),
        rise = rise,
    ) {
        CollapsingHeader(header, resetKey = page) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides headerInk,
        ) {
        if (vm.selectedPaths.isNotEmpty() && vm.selectionScope == "videos") {
            VideoSelectionHeader(vm, Modifier.padding(top = 8.dp))
        } else if (vm.selectedPaths.isNotEmpty() && vm.selectionScope == CONTINUE_SCOPE) {
            ContinueSelectionHeader(vm, continueWatching.size, Modifier.padding(top = 8.dp))
        } else SearchableTopBar(
            title = selectedGroup ?: "Videos",
            searching = searchExpanded,
            onSearchingChange = { searchExpanded = it },
            query = query,
            onQueryChange = { vm.query.value = it },
            placeholder = stringResource(R.string.ui_search_videos_by_filename_1c7bc42),
            modifier = Modifier.padding(top = 8.dp),
            // The whole list has no title, its tab says where you are (owner, 2026-12-16: "remove skywing logo in
            // videos section on top left corner"); a folder's page keeps the folder's name.
            titled = selectedGroup != null,
            navigation = if (selectedGroup != null) {
                {
                    IconButton(onClick = {
                        // Going back to Folders clears the folder after the slide (see AppRoot), not now.
                        if (onBackToFolders != null) {
                            onBackToFolders()
                        } else {
                            vm.groupFilter.value = null
                            vm.matchFolderFilter.value = null
                        }
                    }) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back to folders") }
                }
            } else {
                null
            },
        ) {
            if (selectedGroup != null && matchFolder == null) {
                IconAction(Icons.Filled.Add, "Add videos to this folder", onClick = {
                    videoSearch = ""
                    vm.findVideosToAdd(selectedGroup, "")
                    addDialog = true
                })
            }
            RefreshLibraryAction(vm)
            // One main action: Play all inside a folder; on the whole list it waits in ⋮.
            IconAction(Icons.Filled.PlayArrow, stringResource(R.string.ui_play_all_ebb2ffd), enabled = count > 0, primary = selectedGroup != null, onClick = { vm.playLibrary("videos", onPlay = onPlay) })
            CardShapeButton(vm, page)
            LibraryDisplayMenu(vm)
        }
        }
        }
        val columns = libraryColumns(vm, folders = false)
        val unfiltered = group == null && matchFolder == null && query.isEmpty()
        val showContinue = unfiltered && continueWatching.isNotEmpty()
        val showGridTitle = studio != null && unfiltered && !searchExpanded && vm.selectedPaths.isEmpty() && videos.itemCount > 0
        // Keep the full-span rows in sync with the grid, including the Studio sort and layout controls.
        val headerRows = (if (bannerVideos.isNotEmpty()) 1 else 0) +
            (if (showContinue) 1 else 0) +
            (if (showGridTitle) 1 else 0) +
            (if (videos.loadState.refresh is androidx.paging.LoadState.Loading) 1 else 0) +
            (if (videos.loadState.refresh is androidx.paging.LoadState.Error) 1 else 0) +
            (if (count == 0 && videos.loadState.refresh is androidx.paging.LoadState.NotLoading) 1 else 0)
        FastScrollBox(
            state = gridState,
            // Once the banner has gone up past the top bar, the list is cut off under the bar, as it is without a banner.
            modifier = Modifier.fillMaxSize().then(
                // (Where pages reach the top of the window the list keeps the whole screen: nothing is cut off.)
                if (bleed && top == null) {
                    Modifier.drawWithContent {
                        val top = pageClipTop(bannerPresence(), header.height + header.offset + riseNow)
                        if (top <= 0f) drawContent() else clipRect(top = top) { this@drawWithContent.drawContent() }
                    }
                } else {
                    Modifier
                },
            ),
            labelFor = if (vm.videoSort == VideoSort.NAME) {
                { index ->
                    val at = index - headerRows
                    if (at in 0 until videos.itemCount) videos.peek(at)?.name?.let(::sectionLetter) else null
                }
            } else {
                null
            },
            bottomInset = if (floatingPadding(vm)) 100.dp else 16.dp,
            // With the banner the list starts above the page: the scroll thumb still starts at the page's top.
            topInset = with(androidx.compose.ui.platform.LocalDensity.current) { under.toDp() },
        ) {
            Box(Modifier.fillMaxSize()) { LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(if (vm.videoListMode) 1 else columns),
                horizontalArrangement = Arrangement.spacedBy(GRID_GAP),
                verticalArrangement = Arrangement.spacedBy(GRID_ROW_GAP),
                contentPadding = PaddingValues(
                    start = if (bleed) PAGE_MARGIN else 0.dp, end = if (bleed) PAGE_MARGIN else 0.dp,
                    bottom = if (floatingPadding(vm))112.dp else 24.dp,
                ),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (bannerVideos.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = BANNER_KEY, contentType = "banner") {
                        VideosBanner(
                            vm, bannerVideos, showText = banner.text, bleed = true, large = banner.large,
                            smartFraming = banner.smartFraming, onRound = nextHandful, next = following?.videos?.firstOrNull(),
                            // "Turn by itself" off in Settings: never; on: as the phone's own settings allow.
                            turns = if (banner.turns) null else false,
                            rise = with(androidx.compose.ui.platform.LocalDensity.current) { under.toDp() },
                            // Out to the screen's edges, and fading as its last stretch goes under the top bar.
                            modifier = Modifier.bleedOut(PAGE_MARGIN).graphicsLayer { alpha = bannerPresence() },
                            onPlay = { video -> onPlay(video, listOf(video)) },
                        )
                    }
                }
                if (showContinue) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "continue") {
                        Column {
                            Text(stringResource(R.string.ui_continue_watching_8fca30f),
                                style = if (studio == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(vertical = if (studio == null) 12.dp else 8.dp),
                            )
                            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(continueWatching, key = { it.id }) { video ->
                                    VideoCard(
                                        video,
                                        onClick = { onPlay(video, listOf(video)) },
                                        vm = vm,
                                        modifier = Modifier.width(if (studio == null) 280.dp else 168.dp),
                                        onRemoveFromContinue = {
                                            vm.hideContinue(video.relativePath)
                                        },
                                        selectionScope = CONTINUE_SCOPE,
                                    )
                                }
                            }
                        }
                    }
                }
                if (showGridTitle) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "studio-title") {
                        if (studio == StudioStyle.REDLINE) RedlineBrowser(vm) else StudioVideoGridTitle(vm)
                    }
                }
                if (videos.loadState.refresh is androidx.paging.LoadState.Loading) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
                        Row(Modifier.padding(vertical = 24.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.width(24.dp).height(24.dp), strokeWidth = 2.dp)
                            Text("Loading videos…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (videos.loadState.refresh is androidx.paging.LoadState.Error) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "retry") {
                        Column(Modifier.padding(vertical = 20.dp)) {
                            Text("Couldn’t load videos. Try loading your library again.")
                            TextButton(onClick = { videos.retry() }) { Text("Retry") }
                        }
                    }
                }
                if (count == 0 && videos.loadState.refresh is androidx.paging.LoadState.NotLoading) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        if (total == 0 && com.deepak.videolibrary.server.firstRunChoice(vm.driveSaved(), serverNow != null, total)) {
                            FirstRunChoice(onOpenSettings)
                        } else {
                            Text(
                                when {
                                    total != 0 -> "No videos match your search."
                                    serverNow?.serverOnly == true -> "Getting your library from SkyWing Server…"
                                    else -> "No videos yet. Add your server in Settings, then run a scan."
                                },
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        }
                    }
                }
                items(count = videos.itemCount, key = videos.itemKey { it.relativePath }, contentType = { "video" }) { index ->
                    val video = videos[index]
                    if (video == null) VideoCardPlaceholder(vm.videoListMode, aspect)
                    else run {
                        VideoCard(video, onClick = {
                            if (group != null ||
                                matchFolder != null ||
                                query.isNotBlank()
                            ) {
                                vm.playLibrary("videos", video, onPlay)
                            } else {
                                onPlay(video, listOf(video))
                            }
                        }, vm = vm, listMode = vm.videoListMode, aspect = aspect)
                    }
                }
                // The total sits at the end of the list.
                if (count > 0) item(span = { GridItemSpan(maxLineSpan) }, key = "count") { ListTotal("$count videos · ${vm.videoSort.label}") }
            } }
        }
    }

    if (addDialog && selectedGroup != null) {
        AlertDialog(
            onDismissRequest = { addDialog = false },
            title = { Text("Add videos to $group") },
            text = {
                Column {
                    PillTextField(
                        value = videoSearch,
                        onValueChange = {
                            videoSearch = it
                            vm.findVideosToAdd(selectedGroup, it)
                        },
                        label = stringResource(R.string.ui_search_filenames_50f3cf4),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    )
                    LazyColumn(Modifier.heightIn(max = 350.dp)) {
                        items(vm.assignCandidates, key = { it.id }) { video ->
                            TextButton(onClick = {
                                vm.assignVideo(video.id, selectedGroup)
                                vm.findVideosToAdd(selectedGroup, videoSearch)
                            }) {
                                Text(video.name, maxLines = 2)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addDialog = false }) { Text(stringResource(R.string.ui_done_e9b450d)) } },
        )
    }
}

/** The banner's place in the Videos list. */
private const val BANNER_KEY = "banner"

/** The banner's last stretch above the top bar's lower edge, over which it fades out. */
private val BANNER_FADE = 96.dp

/**
 * How much of the banner is still showing below the top bar: 1 while its lower edge ([bannerBottom]) is well below
 * the bar's ([barBottom]), 0 once it has reached it, and in between over the last [fade].
 */
internal fun bannerPresenceAt(bannerBottom: Int, barBottom: Float, fade: Float): Float =
    if (fade <= 0f) (if (bannerBottom > barBottom) 1f else 0f) else ((bannerBottom - barBottom) / fade).coerceIn(0f, 1f)

/** Where the list is cut off at the top: nowhere while the banner lies under the top bar, else at the bar's lower edge. */
internal fun pageClipTop(bannerPresence: Float, barBottom: Float): Float = if (bannerPresence > 0f) 0f else barBottom.coerceAtLeast(0f)

/**
 * How far the list runs up above the page's top with the banner: the whole way to the top of the window when the page
 * starts no lower than the status bar's foot ([pageTop], [statusBar], in pixels from the window's top), else not at all.
 */
internal fun bannerRise(bleed: Boolean, pageTop: Int, statusBar: Int): Int = if (bleed && pageTop in 1..statusBar) pageTop else 0

/**
 * The banner arrives a moment after the list (its videos are looked up), and a list goes on showing the row it was
 * showing: one standing at its top would be left at Continue watching, with the banner out of sight above it (owner,
 * 2026-12-16: "its doesnt open from top where banner starts"). So a list at its very top stays at its top when a first
 * row has [arrived]; one that was scrolled anywhere else is left where it is.
 *
 * Nor does leaving Videos part of the way down its banner (for Settings, to choose another size) lose that place: the
 * list goes back to it when the row, known by its [key], is there again. Not if it was moved by hand in the meantime.
 */
@Composable
internal fun StayAtTopWhenARowArrives(state: LazyGridState, arrived: Boolean, key: Any) {
    val was = remember { booleanArrayOf(false) }
    // How far down that row the page was left, or 0. The list still knows, until it is laid out without the row.
    val leftAt = remember {
        val offset = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
            if (state.layoutInfo.visibleItemsInfo.firstOrNull()?.key == key) state.firstVisibleItemScrollOffset else 0
        }
        intArrayOf(offset)
    }
    androidx.compose.runtime.LaunchedEffect(state) {
        androidx.compose.runtime.snapshotFlow { state.isScrollInProgress }.first { it }
        leftAt[0] = 0
    }
    // After composing and before the list is laid out with the new row, so it still says where it stood without it.
    androidx.compose.runtime.SideEffect {
        if (arrived && !was[0]) {
            val atTop = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
            if (atTop || leftAt[0] > 0) state.requestScrollToItem(0, leftAt[0])
            leftAt[0] = 0
        }
        was[0] = arrived
    }
}

/** Lets a full-width row of a list run out over the list's side margins ([margin] each side) to the screen's edges. */
internal fun Modifier.bleedOut(margin: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val px = margin.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + 2 * px, maxWidth = constraints.maxWidth + 2 * px))
    layout((placeable.width - 2 * px).coerceAtLeast(0), placeable.height) { placeable.place(-px, 0) }
}

/**
 * The Videos page: its top bar, then its list (exactly these two, in this order). Usually the list starts under the
 * bar and both keep the page's side margins. With the banner ([bleed]) the list takes the whole page from the very
 * top and from edge to edge, and the bar lies over it; the list then also starts [rise] pixels above the page.
 */
@Composable
internal fun VideosPage(bleed: Boolean, modifier: Modifier = Modifier, rise: Int = 0, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, modifier) { measurables, constraints ->
        val margin = PAGE_MARGIN.roundToPx()
        val inner = (constraints.maxWidth - 2 * margin).coerceAtLeast(0)
        val bar = measurables[0].measure(androidx.compose.ui.unit.Constraints(minWidth = inner, maxWidth = inner, maxHeight = constraints.maxHeight))
        val listWidth = if (bleed) constraints.maxWidth else inner
        val up = if (bleed) rise.coerceAtLeast(0) else 0
        val listHeight = if (bleed) constraints.maxHeight + up else (constraints.maxHeight - bar.height).coerceAtLeast(0)
        val list = measurables[1].measure(androidx.compose.ui.unit.Constraints.fixed(listWidth, listHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            list.place(if (bleed) 0 else margin, if (bleed) -up else bar.height)
            bar.place(margin, 0, zIndex = 1f)
        }
    }
}

/** The same artwork overrides, crops and invalidation keys serve the feature and the grid. */
@Composable
internal fun rememberVideoCover(
    vm: LibraryViewModel,
    video: VideoEntity,
    tall: Boolean,
    insideVirtualGeneratedFolder: Boolean = false,
    thumbnailOnly: Boolean = false,
): File? {
    // Custom thumbnail first, then the automatic one; refreshed as soon as a custom thumbnail changes.
    val customRevision by com.deepak.videolibrary.thumbs.CustomThumbs.revision.collectAsStateWithLifecycle()
    val artRevision by vm.artworkRevision.collectAsStateWithLifecycle()
    val metadataRevision by vm.metadataPosterRevision.collectAsStateWithLifecycle()
    val metadataSettings by vm.metadataSettings.collectAsStateWithLifecycle()
    val artworkOn = rememberArtworkEnabled(vm)
    val library by vm.namespace.collectAsStateWithLifecycle()
    return remember(
        library, video.id, video.relativePath, video.thumbStatus, video.customGroup, video.groupKey,
        customRevision, artRevision, artworkOn, metadataRevision, metadataSettings, tall, insideVirtualGeneratedFolder, thumbnailOnly,
    ) {
        if (thumbnailOnly) vm.bannerThumbnail(video)
        else com.deepak.videolibrary.artwork.ArtworkRepository.forShape(vm.videoArtwork(video, insideVirtualGeneratedFolder), tall)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoCard(
    video: VideoEntity,
    onClick: () -> Unit,
    vm: LibraryViewModel,
    modifier: Modifier = Modifier,
    onRemoveFromContinue: (() -> Unit)? = null,
    listMode: Boolean = false,
    selectionScope: String = "videos",
    insideVirtualGeneratedFolder: Boolean = false,
    /** Card shape of the page: 16:9 (default) or 3:4. */
    aspect: Float = com.deepak.videolibrary.artwork.CoverCrop.CARD_ASPECT,
) {
    var menuOpen by remember(video.relativePath) { mutableStateOf(false) }
    // Selections are kept apart (Continue watching, the video list, a folder…): a card only ticks while its own
    // list is being selected.
    val selectingHere = vm.selectedPaths.isNotEmpty() && vm.selectionScope == selectionScope
    val context = LocalContext.current
    val studio = LocalLibraryTheme.current.studio
    val print = studio == StudioStyle.REDLINE
    val tall = aspect < 1f
    val thumb = rememberVideoCover(vm, video, tall, insideVirtualGeneratedFolder)
    var pickThumbnail by remember(video.relativePath) { mutableStateOf(false) }
    var changeCover by remember(video.relativePath) { mutableStateOf(false) }
    val namespace by vm.namespace.collectAsStateWithLifecycle()
    val progressFlow = remember(video.relativePath, namespace) { vm.progressFlow(video.relativePath) }
    val progress by progressFlow.collectAsStateWithLifecycle(initialValue = null)
    val watchedMs = progress?.positionMs ?: 0L
    // Artwork changes must never remove the original video's time label.
    // Unplayed videos have no duration in watch history. It is read from what thumbnail creation saved on the phone;
    // a card never opens the drive just to show a length.
    // Phase 4C: the server's length comes before it (as on the banner), so a server-only library shows lengths too.
    val probedDuration by produceState<Long?>(null, video.relativePath, video.size, video.modified, progress?.durationMs, video.serverDurationMs) {
        value = if (cardLengthMs(progress?.durationMs, video.serverDurationMs, null) > 0L) {
            null
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.deepak.videolibrary.thumbs.VideoDurations.get(context, video) }
        }
    }
    val totalMs = cardLengthMs(progress?.durationMs, video.serverDurationMs, probedDuration)
    val haptics = rememberHaptics()
    val compactResume = studio != null && onRemoveFromContinue != null
    val resumeLabel = if (compactResume && totalMs > watchedMs && watchedMs > 0L) {
        DateUtils.formatElapsedTime((totalMs - watchedMs) / 1_000) + " left"
    } else null
    val artwork: @Composable () -> Unit = {
        Box(
            if (listMode) {
                if (print) Modifier.width(if (tall) 88.dp else 110.dp).aspectRatio(aspect)
                else Modifier.width(128.dp).height(if (tall) 170.dp else 80.dp)
            } else {
                Modifier.fillMaxWidth().aspectRatio(aspect)
            },
        ) {
            FileImage(thumb, Modifier.fillMaxSize().clip(RoundedCornerShape(if (print) 0.dp else 14.dp)))
            if (totalMs > 0L) {
                Text(
                    resumeLabel ?: DateUtils.formatElapsedTime(totalMs / 1_000),
                    color = androidx.compose.ui.graphics.Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(androidx.compose.ui.Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(
                            androidx.compose.ui.graphics
                                .Color(0xBB000000),
                            RoundedCornerShape(3.dp),
                        ).padding(horizontal = 4.dp),
                )
            }
            if (onRemoveFromContinue != null && !selectingHere) {
                val button = if (compactResume) LocalLibraryTheme.current.studioColor(if (studio == StudioStyle.SUGAR_POP) 4 else 0) else Color.White
                androidx.compose.material3.FilledIconButton(
                    onClick = { if (compactResume) haptics.tap(); onClick() },
                    modifier = Modifier.align(androidx.compose.ui.Alignment.Center).width(48.dp).height(48.dp),
                    colors = androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(
                        containerColor = button, contentColor = if (compactResume) studioInk(button) else Color.Black,
                    ),
                ) { Icon(androidx.compose.material.icons.Icons.Filled.PlayArrow, "Resume ${video.name}") }
            }
            if (totalMs > 0L && watchedMs > 0L) {
                Box(
                    Modifier
                        .align(androidx.compose.ui.Alignment.BottomStart)
                        .fillMaxWidth((watchedMs.toFloat() / totalMs).coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(MaterialTheme.colorScheme.tertiary),
                )
            }
        }
    }
    val caption: @Composable () -> Unit = {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            if (selectingHere) {
                SkyCheckbox(checked = video.relativePath in vm.selectedPaths, onCheckedChange = {
                    vm.toggleSelected(video.relativePath, selectionScope)
                })
            }
            // Compact caption: the name on one line and the size, in small type, so the picture gets the room.
            // The bottom padding keeps the size clear of the card's rounded corner.
            Column(Modifier.weight(1f).padding(start = if (listMode) 12.dp else 4.dp, end = 4.dp, top = if (listMode) 0.dp else 5.dp, bottom = if (listMode) 0.dp else 6.dp)) {
                Text(
                    video.name,
                    style = CardTitleStyle(),
                    maxLines = if (listMode) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    Formatter.formatShortFileSize(context, video.size),
                    style = CardDetailStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(modifier) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (studio != null) Modifier.studioPress(touch) else Modifier)
                .then(if (studio == null) Modifier.clip(RoundedCornerShape(14.dp)) else Modifier.studioPanel(video.id.hashCode().and(3)))
                .combinedClickable(
                    interactionSource = touch,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = {
                        haptics.tap()
                        if (selectingHere) vm.toggleSelected(video.relativePath, selectionScope) else onClick()
                    },
                    onLongClick = {
                        if (selectingHere) vm.toggleSelected(video.relativePath, selectionScope) else menuOpen = true
                    },
                    onLongClickLabel = "Options for ${video.name}",
                ),
        ) {
            if (print && listMode && !selectingHere) {
                RedlineListing(video, totalMs, watchedMs, artwork)
            } else if (listMode) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    artwork()
                    Box(Modifier.weight(1f)) { caption() }
                }
            } else {
                artwork()
                caption()
            }
        }
        FileActionsMenu(
            menuOpen,
            { menuOpen = false },
            vm,
            video.relativePath,
            selectionScope = selectionScope,
            onPlayFromStart = { vm.playFromStart(video.relativePath, onClick) },
            onRemoveContinue = onRemoveFromContinue,
            details = "${video.name}\n${Formatter.formatFileSize(context,video.size)}\n${vm.originalVideoLocation(video.relativePath)}",
            onChangeCover = if (video.id > 0) ({ changeCover = true }) else null,
        )
    }
    if (pickThumbnail) ThumbnailPicker(vm, video, onDismiss = { pickThumbnail = false })
    if (changeCover) {
        ChangeCoverDialog(
            vm,
            CoverTarget(com.deepak.videolibrary.artwork.ArtworkKeys.video(video.id), video.name, video.name, video),
            onPickFrame = { pickThumbnail = true },
            onDismiss = { changeCover = false },
        )
    }
}

@Composable
internal fun LibraryDisplayMenu(vm: LibraryViewModel) {
    ToolbarMenuButton(Icons.Filled.Sort, "Sort videos") { dismiss ->
            VideoSort.entries.forEach { sort ->
                DropdownMenuItem(text = {
                    Text(
                        sort.label + if (vm.videoSort == sort) {
                            if (vm.sortDescending) " ↓" else " ↑"
                        } else {
                            ""
                        },
                    )
                }, onClick = {
                    vm.selectVideoSort(sort)
                    dismiss()
                })
            }
    }
}

/**
 * Header shown while videos are selected (hold a video to start): close, the count, then icon-only
 * Select all, Unselect all and Delete. Cut, Copy, Paste and Merge sit in the overflow menu.
 */
@Composable
private fun VideoSelectionHeader(vm: LibraryViewModel, modifier: Modifier = Modifier) {
    PinHeader()
    var confirmDelete by remember { mutableStateOf(false) }
    var bulk by remember { mutableStateOf<String?>(null) }
    val artworkOn = rememberArtworkEnabled(vm)
    var more by remember { mutableStateOf(false) }
    var merge by remember { mutableStateOf(false) }
    val count = vm.selectedPaths.size
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, contentDescription = "Done") }
        Text(
            "$count selected",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        val results by vm.videoResultsCount.collectAsStateWithLifecycle()
        SelectAllToggle(allSelected = results in 1..count, onSelectAll = { vm.selectAll("videos") }, onDeselectAll = vm::clearSelection)
        IconButton(onClick = {
            vm.downloadFiles(vm.selectedPaths)
            vm.clearSelection()
        }) { Icon(Icons.Filled.Download, contentDescription = "Download selected") }
        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete selected") }
        Box {
            IconButton(onClick = { more = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More selection actions") }
            SkyDropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.ui_cut_38d13bd)) }, onClick = {
                    more = false
                    vm.stageSelected(true)
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.ui_copy_af74f7c)) }, onClick = {
                    more = false
                    vm.stageSelected(false)
                })
                if (vm.explorerClipboard != null) DropdownMenuItem(text = { Text(stringResource(R.string.ui_paste_9db2f69)) }, onClick = {
                    more = false
                    vm.pasteDestination = vm.settings.rootPath
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.ui_merge_into_56f0e1a)) }, onClick = {
                    more = false
                    merge = true
                })
                if (artworkOn) {
                    DropdownMenuItem(text = { Text("Generate frames") }, onClick = { more = false; bulk = "frames" })
                    DropdownMenuItem(text = { Text("Apply default cover") }, onClick = { more = false; bulk = "default" })
                    DropdownMenuItem(text = { Text("Reset covers") }, onClick = { more = false; bulk = "reset" })
                }
            }
        }
    }
    androidx.activity.compose.BackHandler { vm.clearSelection() }
    bulk?.let { action ->
        val what = when (action) {
            "frames" -> "Generate new automatic frames for $count ${if (count == 1) "video" else "videos"}? This reads each video from your server again and may use network data."
            "default" -> "Remove the cover overrides of $count ${if (count == 1) "video" else "videos"} so they follow the default? Hand-picked frames are kept."
            else -> "Reset the covers and hand-picked frames of $count ${if (count == 1) "video" else "videos"}? Source files are not changed."
        }
        AlertDialog(
            onDismissRequest = { bulk = null },
            title = { Text("Artwork") },
            text = { Text(what) },
            confirmButton = {
                TextButton(onClick = {
                    val paths = vm.selectedPaths.toList()
                    bulk = null
                    when (action) {
                        "frames" -> vm.bulkGenerateFrames(paths)
                        "default" -> vm.bulkApplyDefault(paths)
                        else -> vm.bulkResetOverrides(paths)
                    }
                    vm.clearSelection()
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { bulk = null }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete $count ${if (count == 1) "video" else "videos"}?") },
            text = { Text("The selected files are deleted from your server. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteSelected()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.ui_cancel_77dfd21)) } },
        )
    }
    if (merge) MergeWindow(vm) { merge = false }
}


/** Selection scope of the Continue watching row, kept apart from the video list. */
internal const val CONTINUE_SCOPE = "continue"

/** While Continue watching items are selected: Select all (that row only) and Remove from Continue watching. */
@Composable
private fun ContinueSelectionHeader(vm: LibraryViewModel, total: Int, modifier: Modifier = Modifier) {
    PinHeader()
    val count = vm.selectedPaths.size
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, contentDescription = "Done") }
        Text("$count selected", style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f))
        SelectAllToggle(allSelected = total in 1..count, onSelectAll = { vm.selectAll(CONTINUE_SCOPE) }, onDeselectAll = vm::clearSelection)
        IconAction(Icons.Filled.RemoveCircleOutline, "Remove from Continue watching", onClick = {
            vm.selectedPaths.forEach { vm.hideContinue(it) }
            vm.clearSelection()
        })
    }
}
