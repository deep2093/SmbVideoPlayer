package com.deepak.videolibrary.ui

import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.R

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deepak.videolibrary.data.VideoEntity
import kotlinx.coroutines.launch

/** The tablet sidebar is always expanded, with labels, at a fixed width. */
private val SIDEBAR_WIDTH = 204.dp

// Downloads open from the download button at the top right of every page; scan and thumbnails live in Settings.
private val TAB_LABELS = listOf("Phone", "Folders", "Videos", "Files", "Settings")
private val TAB_ICONS = listOf(Icons.Filled.PhoneAndroid, Icons.Filled.Folder, Icons.Filled.PlayArrow, Icons.Filled.Storage, Icons.Filled.Settings)
private const val PHONE_TAB = 0
private const val FOLDERS_TAB = 1
private const val VIDEOS_TAB = 2

/** The home section: the app opens here and Back returns here (owner, 2026-12-16: "make video section default page"). */
private const val HOME_TAB = VIDEOS_TAB
private const val FILES_TAB = 3
private const val SETTINGS_TAB = 4
private const val NOTICE_MS = 8_000L
private const val SECTION_SLIDE_MS = 360L

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AppRoot(vm: LibraryViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(HOME_TAB) }
    var folderDetails by rememberSaveable { mutableStateOf(false) }
    var playing by remember { mutableStateOf<VideoEntity?>(null) }
    var playQueue by remember { mutableStateOf<List<VideoEntity>>(emptyList()) }
    val foldersScrollState = rememberLazyGridState()
    val phoneFoldersScrollState = rememberLazyGridState()
    val phoneVideosScrollState = rememberLazyGridState()
    val videosScrollState = rememberLazyGridState()
    val folderVideosScrollState = rememberLazyGridState()
    val customFoldersScrollState = rememberLazyGridState()
    val appScope = rememberCoroutineScope()
    // Opening a folder always starts at its top; coming back to a list keeps its position.
    val openFolder: () -> Unit = {
        appScope.launch { folderVideosScrollState.scrollToItem(0) }
        folderDetails = true
        tab = VIDEOS_TAB
    }
    // Status notices are informational: they clear themselves after a while (a newer notice restarts the timer).
    LaunchedEffect(vm.notice) {
        if (vm.notice != null) {
            kotlinx.coroutines.delay(NOTICE_MS)
            vm.dismissNotice()
        }
    }
    var returnToThumbnails by remember { mutableStateOf(false) }
    LaunchedEffect(vm.explorerNavigationRequest) {
        vm.explorerNavigationRequest?.let { path ->
            vm.explorerQuery = ""
            vm.browse(path.substringBeforeLast('/', ""), focus = path)
            tab = FILES_TAB
            returnToThumbnails = true
            vm.consumeExplorerNavigation()
        }
    }
    // Leaving an opened folder: switch section first and clear the folder only after the slide, so the page
    // sliding out keeps showing that folder instead of flashing the full Videos list.
    val leaveFolderTo: (Int) -> Unit = { target ->
        vm.downloadsOpen = false
        tab = target
        appScope.launch {
            kotlinx.coroutines.delay(SECTION_SLIDE_MS)
            if (tab != VIDEOS_TAB) {
                folderDetails = false
                vm.groupFilter.value = null
                vm.matchFolderFilter.value = null
            }
        }
    }
    var closing by remember { mutableStateOf(false) }
    // Closing fades the player out first; the real teardown happens when that animation ends.
    val closePlayer: () -> Unit = { if (!closing) closing = true }
    BackHandler(enabled = playing != null || folderDetails || tab != HOME_TAB) {
        when {
            playing != null -> closePlayer()
            tab == FILES_TAB && returnToThumbnails -> {
                tab = SETTINGS_TAB
                returnToThumbnails = false
            }
            folderDetails -> leaveFolderTo(FOLDERS_TAB)
            else -> {
                tab = HOME_TAB
                vm.groupFilter.value = null
                vm.matchFolderFilter.value = null
            }
        }
    }
    val playList: (VideoEntity, List<VideoEntity>) -> Unit = { next, queue -> playing = next; playQueue = queue }
    val nextBatch: () -> Unit = { vm.nextPlaybackBatch(onPlay = playList) }
    // The list's last film is over. A long list goes on with its next films; else the player closes, as with Back (D-178).
    val queueEnded: () -> Unit = { vm.nextPlaybackBatch(whenNone = closePlayer, onPlay = playList) }
    if (playing != null) {
        // The player fades and scales in when it opens (not on every queue change).
        val animatePlayer = LocalLibraryTheme.current.studio == null || LocalStudioMotion.current
        val enter = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(if (animatePlayer) 0f else 1f) }
        LaunchedEffect(closing, animatePlayer) {
            if (closing) {
                if (animatePlayer) enter.animateTo(0f, tween(240, easing = androidx.compose.animation.core.FastOutLinearInEasing))
                playing = null
                playQueue = emptyList()
                vm.resetPlaybackQueue()
                closing = false
            } else {
                if (animatePlayer) enter.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) else enter.snapTo(1f)
            }
        }
        val entering by androidx.compose.runtime.remember { androidx.compose.runtime.derivedStateOf { enter.value < 1f } }
        Box(
            Modifier.fillMaxSize().then(
                if (entering) {
                    Modifier.graphicsLayer {
                        alpha = enter.value
                        val scale = 0.94f + 0.06f * enter.value
                        scaleX = scale
                        scaleY = scale
                    }
                } else {
                    Modifier
                },
            ),
        ) {
            // The player is always dark (its controls sit over video), whatever the app theme: light themes would
            // otherwise give its menus and buttons dark text on dark panels.
            PlayerDarkColors {
                androidx.compose.runtime.key(playing!!.relativePath) {
                    if(playQueue.any { it.name.endsWith(".wmv",true) || it.name.endsWith(".asf",true) }) {
                        VlcPlayerScreen(video=playing!!,settings=vm.settings,vm=vm,playlist=playQueue,onQueueEnded=queueEnded,onNextBatch=nextBatch,onClose=closePlayer)
                    } else {
                        PlayerScreen(video=playing!!,settings=vm.settings,vm=vm,playlist=playQueue,onQueueEnded=queueEnded,onNextBatch=nextBatch,onClose=closePlayer)
                    }
                }
            }
        }
        return
    }
    // The small window is the film's: it goes away with it, and the library waits behind the Home screen.
    val activity = androidx.compose.ui.platform.LocalContext.current.findActivity() as? com.deepak.videolibrary.MainActivity
    if (activity?.playbackInPip == true) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        LaunchedEffect(Unit) { activity.moveTaskToBack(false) }
        return
    }
    // Tapping the section you are already in takes its page back to the top. Inside an opened folder on Videos,
    // a tap when already at the top goes back to all videos (as tapping Videos always did).
    val onTabTapped: (Int) -> Unit = { index ->
        val reselect = index == tab && !vm.downloadsOpen
        if (!reselect && folderDetails && tab == VIDEOS_TAB) {
            leaveFolderTo(index)
        } else if (!reselect) {
            vm.downloadsOpen = false
            tab = index
            folderDetails = false
            vm.groupFilter.value = null
            vm.matchFolderFilter.value = null
        } else if (index == VIDEOS_TAB) {
            val state = if (folderDetails) folderVideosScrollState else videosScrollState
            val atTop = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
            if (folderDetails && atTop) {
                folderDetails = false
                vm.groupFilter.value = null
                vm.matchFolderFilter.value = null
            } else {
                appScope.launch { state.glideToTop() }
            }
        } else {
            vm.ui.scrollTopRequest++
        }
    }
    val floating = vm.navigationPosition == "FLOATING"
    // Swiping between sections follows the order Custom, Virtual, Original folders, Videos, Files, Settings. Inside Folders the tab pager moves between its three pages itself.
    val selectSection: (Int) -> Unit = { index ->
        if (folderDetails && tab == VIDEOS_TAB) {
            leaveFolderTo(index)
        } else {
            vm.downloadsOpen = false
            tab = index
            folderDetails = false
            vm.groupFilter.value = null
            vm.matchFolderFilter.value = null
        }
    }
    val design = LocalLibraryTheme.current.studio
    val motion = LocalStudioMotion.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val glassTheme = LocalLibraryTheme.current.glass
    val hazeState = androidx.compose.runtime.remember { dev.chrisbanes.haze.HazeState() }
    // Lens glass (Android 13+, Blur at 0): the dock bends the recorded content behind it.
    val lensGlass = rememberLensGlass()
    val lensOn = LocalGlassSettings.current.lensOn
    // The shrinking bottom bar: scrolling a page down shrinks it to the page you're on (Settings can turn this off).
    val barShrinkDistance = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
    val barShrink = androidx.compose.runtime.remember { BarShrink(barShrinkDistance) }
    val barShrinkOn = rememberBarShrinkSetting().value
    androidx.compose.runtime.SideEffect { barShrink.enabled = barShrinkOn }
    // "Bar position" in Settings. Until it is chosen: at the top in Cinema Glass and Cinema Droplet on a tablet.
    val barPosition = rememberBarPositionSetting().value
    val liquidLook = LocalLibraryTheme.current.liquid
    // Any other page (a section, a folder, a Folders tab, Downloads) starts with the whole bar.
    androidx.compose.runtime.LaunchedEffect(tab, folderDetails, vm.downloadsOpen, vm.foldersTab) { barShrink.expand() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tabletLayout = maxWidth >= 700.dp
        val useDock = floating || (glassTheme && !tabletLayout)
        val topTabs = useDock && tabsAtTop(barPosition, liquidLook, maxWidth, maxHeight)
        // The strip the bar floats in: lower where the tabs' names fit beside their symbols (the bar's place has 16dp each side).
        val topStrip = topTabsStrip(tabNamesBeside(maxWidth - 32.dp))
        // Cinema Glass, Cinema Droplet and the five handoff themes: pages reach the very top of the window, and keep
        // the room the bars there need in their own sliding header (see PageTop.kt). The other themes start their
        // pages below the bars. (Owner, 2026-12-16, of the handoff themes: "when scrolling up top header show
        // scrolling doesnt take full screen fix this too".)
        val fullTop = liquidLook || design != null
        var noticesHeight by remember { mutableIntStateOf(0) }
        // The pages' own top bars float on a line at the top of the window (see TopLine.kt): beside the tabs where
        // there is room at both ends of them, under them where there is not, by itself where the tabs are at the bottom.
        val topLine = remember { TopLine() }
        val linePlace = topLinePlace(topTabs, fullTop, maxWidth)
        // The other themes: the tabs' strip, for the Videos banner, which there runs up above its page behind the bars.
        val topStripPx = if (topTabs && !fullTop) with(androidx.compose.ui.platform.LocalDensity.current) { topStrip.roundToPx() } else 0
        // Pages may draw above their own top (that banner), never sideways.
        val overTopPx = with(androidx.compose.ui.platform.LocalDensity.current) { 400.dp.toPx() }
        Scaffold(
            // The player hides the system bars; using their size even while hidden keeps the library from
            // jumping when it comes back after a video (most visible on tablets in landscape).
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.systemBarsIgnoringVisibility,
            bottomBar = {
                if (!tabletLayout && !useDock) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                        TAB_LABELS.forEachIndexed { index, label ->
                            NavigationBarItem(
                                selected = tab == index,
                                colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSurface,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                onClick = { onTabTapped(index) },
                                icon = { Icon(TAB_ICONS[index], contentDescription = label) },
                                label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize()) {
                // Glass themes: the content is the source the floating bar blurs.
                val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
                val statusTop = padding.calculateTopPadding()
                val density = androidx.compose.ui.platform.LocalDensity.current
                // What floats over the top of a section's page, for the page to keep room for (PageTop.kt): the
                // status bar, the tabs if they are there, the line with the page's title and buttons where it is
                // not beside the tabs, and any notice showing under them. Settings and Downloads have no such line.
                val barsRoom: (Int?) -> androidx.compose.ui.unit.Dp = { section ->
                    statusTop + (if (topTabs) topStrip else 0.dp) +
                        (if (section != null && section != SETTINGS_TAB && (linePlace == TopLinePlace.ALONE || linePlace == TopLinePlace.UNDER_TABS)) TOP_LINE_ROOM else 0.dp)
                }
                val pageTopPx: (Int?) -> Int = { section -> if (fullTop) with(density) { barsRoom(section).roundToPx() } + noticesHeight else 0 }
                // What scrolls under the status bar's clock and symbols is shaded a little, over the bar and a bit
                // more; and behind the tabs' line and the page's own line too, where words lie on them.
                val topShadePx: (Int) -> Int = { section ->
                    with(density) { ((if (linePlace == TopLinePlace.NONE) statusTop else barsRoom(section)) + 12.dp).roundToPx() }
                }
                // What the app has to say above a page: a strip in the page's column in the other themes, floating
                // under the bars where pages reach the top of the window (nothing moves when one comes or goes).
                val notices: @Composable (Modifier) -> Unit = { place ->
                    Column(place.onSizeChanged { noticesHeight = it.height }.animateContentSize(tween(260, easing = FastOutSlowInEasing))) {
                        if (tab == FILES_TAB && returnToThumbnails) {
                            TextButton(onClick = {
                                tab = SETTINGS_TAB
                                returnToThumbnails = false
                            }) { Text(stringResource(R.string.ui_thumbnail_failures_737d640)) }
                        }
                        ArtworkProgressStrip(vm)
                        VpnStatusBanner(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        ServerOfflineNote(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        FileClipboardBar(vm)
                        vm.notice?.let { message ->
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(message, Modifier.weight(1f).padding(8.dp), color = MaterialTheme.colorScheme.onSurface)
                                TextButton(onClick = vm::dismissNotice) { Text(stringResource(R.string.ui_dismiss_70afe9e)) }
                            }
                        }
                    }
                }
                Row(
                    (if (fullTop) Modifier.padding(
                        start = padding.calculateStartPadding(layoutDirection), end = padding.calculateEndPadding(layoutDirection),
                        bottom = padding.calculateBottomPadding(),
                    ) else Modifier.padding(padding)).fillMaxSize()
                        .then(if (glassTheme && useDock) Modifier.hazeSource(hazeState) else Modifier)
                        .then(if (glassTheme && useDock && lensGlass != null) lensGlass.source(lensOn) else Modifier),
                ) {
                    if (tabletLayout && !useDock) {
                        // The handoff themes' own side panel starts under the status bar, as it did before their pages
                        // reached the top of the window; Cinema Glass and Cinema Droplet's is as it was.
                        LibrarySidebar(
                            selected = tab, labels = TAB_LABELS, icons = TAB_ICONS,
                            modifier = Modifier.width(SIDEBAR_WIDTH).fillMaxHeight().then(if (fullTop && !liquidLook) Modifier.padding(top = statusTop) else Modifier),
                            onSelect = onTabTapped,
                        )
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        // The other themes: the tabs at the top float over this room, and a notice has a strip of its own.
                        if (!fullTop) {
                            if (topTabs) androidx.compose.foundation.layout.Spacer(Modifier.height(topStrip))
                            notices(Modifier)
                        }
                        val downloadsButton: @Composable () -> Unit = { DownloadsButton(vm) }
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalTopBarEnd provides downloadsButton, LocalTopTabsStrip provides topStripPx, LocalLibraryInView provides (playing == null),
                            LocalBarBelow provides !topTabs,
                        ) {
                        if (vm.downloadsOpen) {
                            PageTopSlot(pageTopPx(null), Modifier.weight(1f)) {
                                // No sliding bar of its own: it starts below the bars.
                                Box(Modifier.fillMaxSize().belowPageTop()) { DownloadsPage(vm, onClose = { vm.downloadsOpen = false }) }
                            }
                        } else
                        // Sections and folder pages slide in the direction of travel and fade, like VLC.
                        AnimatedContent(
                            targetState = tab,
                            modifier = Modifier.weight(1f).nestedScroll(barShrink.connection)
                                .drawWithContent { clipRect(top = -overTopPx) { this@drawWithContent.drawContent() } },
                            transitionSpec = {
                                // Preserve the branch's overscroll into the floating top line.
                                studioTransition(design, motion, rtl) using androidx.compose.animation.SizeTransform(clip = false)
                            },
                            label = "section_transition",
                        ) { currentTab ->
                            // Each section has the top of the window to itself, also while one slides over another.
                            val seat = remember(currentTab, linePlace) { if (linePlace != TopLinePlace.NONE) TopLineSeat(topLine, currentTab) else null }
                            androidx.compose.runtime.CompositionLocalProvider(LocalTopLine provides seat) {
                            PageTopSlot(pageTopPx(currentTab), Modifier.fillMaxSize(), shade = topShadePx(currentTab)) { when (currentTab) {
                                PHONE_TAB -> PhoneVideosScreen(vm, foldersState = phoneFoldersScrollState, videosState = phoneVideosScrollState, onPlay = { video, queue ->
                                    vm.resetPlaybackQueue()
                                    playing = video
                                    playQueue = queue
                                })
                                FOLDERS_TAB -> FoldersHub(vm, gridState = foldersScrollState, customGridState = customFoldersScrollState, onOpenGroup = openFolder, onPlay = {
                                    video,
                                    queue,
                                    ->
                                    playing =
                                        video
                                    playQueue = queue
                                }, onOpenSettings = { tab = SETTINGS_TAB }, showBrand = !tabletLayout || useDock)
                                VIDEOS_TAB -> VideosScreen(
                                    vm,
                                    gridState = if (folderDetails) folderVideosScrollState else videosScrollState,
                                    onOpenSettings = { section ->
                                        vm.ui.settingsSection = section
                                        tab = SETTINGS_TAB
                                    },
                                    onPlay = {
                                        video,
                                        queue,
                                        ->
                                        playing =
                                            video
                                        playQueue = queue
                                    },
                                    onBackToFolders = if (folderDetails) {
                                        ({ leaveFolderTo(FOLDERS_TAB) })
                                    } else {
                                        null
                                    },
                                )
                                FILES_TAB -> ExplorerScreen(vm, onPlay = { video, queue ->
                                    vm.resetPlaybackQueue()
                                    playing = video
                                    playQueue = queue
                                })
                                else -> SettingsScreen(vm, onPreviewVideo = { video ->
                                    // Playback from metadata review uses only this file, never a folder queue.
                                    // The Settings tab, open Metadata page and review-scroll snapshot survive
                                    // until the built-in player closes through its normal Back handling.
                                    vm.resetPlaybackQueue()
                                    playQueue = listOf(video)
                                    closing = false
                                    playing = video
                                })
                            } }
                            }
                        }
                        }
                    }
                }
                // The notes show once per release, before the review pop-up; Settings > What's new opens them again.
                val appContext = androidx.compose.ui.platform.LocalContext.current
                var whatsNewDue by remember { mutableStateOf(!WhatsNew.seen(appContext)) }
                val whatsNewShowing = whatsNewDue || vm.ui.whatsNewOpen
                if (whatsNewShowing && playing == null) {
                    WhatsNewDialog(onClose = {
                        WhatsNew.markSeen(appContext)
                        whatsNewDue = false
                        vm.ui.whatsNewOpen = false
                    })
                }
                // Once, after this device's covers and matches went up to SkyWing Server (device check, 2026-12-14).
                val noticeServer = com.deepak.videolibrary.ServiceLocator.get(appContext).server
                val importUnmatched = noticeServer?.artworkImportNotice?.collectAsState()?.value
                val importNoticeShowing = importUnmatched != null && !whatsNewShowing
                if (importNoticeShowing && playing == null) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { noticeServer?.closeArtworkNotice() },
                        title = { Text("SkyWing Server") },
                        text = { Text(com.deepak.videolibrary.server.artworkImportNotice(importUnmatched ?: 0)) },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { noticeServer?.closeArtworkNotice() }) { Text("OK") }
                        },
                    )
                }
                // Once, when the folders of all devices came together, and for what of them stayed on this one (Phase 6C).
                val foldersNotice by vm.foldersNotice.collectAsState()
                val foldersNoticeShowing = foldersNotice != null && !whatsNewShowing && !importNoticeShowing
                if (foldersNoticeShowing && playing == null) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = vm::closeFoldersNotice,
                        title = { Text("Your folders") },
                        text = { Text(foldersNotice.orEmpty(), Modifier.verticalScroll(rememberScrollState())) },
                        confirmButton = { androidx.compose.material3.TextButton(onClick = vm::closeFoldersNotice) { Text("OK") } },
                    )
                }
                val windowShowing = whatsNewShowing || importNoticeShowing || foldersNoticeShowing
                val historyNotice by vm.historyNotice.collectAsState()
                LaunchedEffect(historyNotice, playing == null, windowShowing) {
                    if (historyNotice != null && playing == null && !windowShowing) vm.showHistoryNotice()
                }
                LookupConditionPrompt(canShow = playing == null && !windowShowing)
                MatchReviewPrompt(vm, canShow = playing == null && !windowShowing, onPreviewVideo = { video ->
                    vm.resetPlaybackQueue()
                    playQueue = listOf(video)
                    closing = false
                    playing = video
                })
                // Where pages reach the top of the window a notice floats under the bars, on glass of its own.
                if (fullTop) {
                    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
                    androidx.compose.runtime.CompositionLocalProvider(LocalLensGlass provides (if (glassTheme) lensGlass else null)) {
                        notices(
                            Modifier.align(androidx.compose.ui.Alignment.TopStart)
                                .padding(
                                    start = padding.calculateStartPadding(layoutDirection) + (if (tabletLayout && !useDock) SIDEBAR_WIDTH else 0.dp),
                                    end = padding.calculateEndPadding(layoutDirection),
                                    top = barsRoom(if (vm.downloadsOpen) null else tab),
                                )
                                .padding(horizontal = PAGE_MARGIN).fillMaxWidth()
                                .then(
                                    if (noticesHeight > 0) Modifier.glassChrome(androidx.compose.foundation.shape.RoundedCornerShape(18.dp), if (glassTheme) hazeState else null, elevation = 0.dp)
                                    else Modifier,
                                ),
                        )
                    }
                }
                // The page's title and its buttons, floating at the top of the window in capsules of the bar's own
                // glass, so they read over whatever scrolls under them (the list has the whole screen): at the two
                // ends of the tabs' line, or on a line of their own. Not while Downloads has the page.
                val lineBar = if (linePlace != TopLinePlace.NONE && !vm.downloadsOpen) topLine.bar(tab) else null
                if (lineBar != null) {
                    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
                    androidx.compose.foundation.layout.Row(
                        Modifier.align(androidx.compose.ui.Alignment.TopCenter).fillMaxWidth()
                            .padding(
                                start = padding.calculateStartPadding(layoutDirection) + (if (tabletLayout && !useDock) SIDEBAR_WIDTH else 0.dp),
                                end = padding.calculateEndPadding(layoutDirection),
                                top = statusTop + (if (linePlace == TopLinePlace.UNDER_TABS) topStrip else TOP_TABS_GAP),
                            )
                            .height(56.dp).padding(horizontal = PAGE_MARGIN)
                            // Read out, and reached by keys, before the page they belong to.
                            .semantics { isTraversalGroup = true; traversalIndex = -1f },
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalLensGlass provides (if (glassTheme) lensGlass else null),
                            // A phone's line is lower, with smaller buttons (owner, 2026-12-16: "on phone search icon
                            // and 3 dot on top right corner is too big ... on tab its look alright").
                            LocalTopLineLow provides !tabletLayout,
                        ) {
                            val capsule = androidx.compose.foundation.shape.CircleShape
                            val glass = Modifier.glassChrome(capsule, if (glassTheme) hazeState else null, elevation = 0.dp)
                            Box(Modifier.weight(1f)) {
                                // A page with nothing to put here has no empty glass either; its search field brings the
                                // glass and takes it away. Another section's title is there at once.
                                val still = LocalLibraryTheme.current.studio != null && !motion
                                androidx.compose.runtime.key(tab) {
                                    androidx.compose.animation.AnimatedVisibility(
                                        lineBar.hasStart,
                                        enter = if (still) androidx.compose.animation.EnterTransition.None else fadeIn(tween(200)),
                                        exit = if (still) androidx.compose.animation.ExitTransition.None else fadeOut(tween(120)),
                                    ) { Box(glass.testTag(TOP_LINE_START_TAG).padding(horizontal = 12.dp)) { lineBar.start() } }
                                }
                            }
                            if (linePlace == TopLinePlace.BESIDE_TABS) {
                                // The tabs lie between the two ends.
                                androidx.compose.foundation.layout.Spacer(Modifier.width(dockWidth(namesBeside = true) + TOP_LINE_GAP * 2))
                                Box(Modifier.weight(1f), contentAlignment = androidx.compose.ui.Alignment.CenterEnd) { Box(glass.padding(horizontal = 4.dp)) { lineBar.end() } }
                            } else {
                                androidx.compose.foundation.layout.Spacer(Modifier.width(TOP_LINE_GAP))
                                Box(glass.padding(horizontal = 4.dp)) { lineBar.end() }
                            }
                        }
                    }
                }
                if (useDock) androidx.compose.runtime.CompositionLocalProvider(LocalLensGlass provides (if (glassTheme) lensGlass else null)) {
                    FloatingLibraryNavigation(
                        tab,
                        TAB_LABELS,
                        TAB_ICONS,
                        if (topTabs) Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(top = padding.calculateTopPadding() + TOP_TABS_GAP)
                        else Modifier.align(androidx.compose.ui.Alignment.BottomCenter).windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.navigationBarsIgnoringVisibility).padding(bottom = 12.dp),
                        hazeState = if (glassTheme) hazeState else null,
                        shrunk = barShrink.shrunk && !topTabs,
                        onExpand = barShrink::expand,
                        atTop = topTabs,
                        // Only the full Videos page may surface watch history.
                        resume = if (LocalLibraryTheme.current.studio == StudioStyle.LAGOON_GLASS &&
                            tab == VIDEOS_TAB && !topTabs && barShrink.shrunk && !folderDetails &&
                            !vm.downloadsOpen && vm.selectedPaths.isEmpty()
                        ) lagoonResume(vm) { video ->
                            vm.resetPlaybackQueue()
                            playQueue = listOf(video)
                            playing = video
                        } else null,
                        onSelect = onTabTapped,
                    )
                }
            }
        }
    }
}

/**
 * The strip at the top of the window that the tab bar floats in when it is there: the bar (56dp with names beside
 * symbols, 68dp with names under them) and a little air.
 */
internal fun topTabsStrip(namesBeside: Boolean) = if (namesBeside) 64.dp else 76.dp
private val TOP_TABS_GAP = 4.dp

/** "Server offline", one line with a close button, only while an attached library's server is offline (doc 06 section 5). */
@androidx.compose.runtime.Composable
private fun ServerOfflineNote(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val server = com.deepak.videolibrary.ServiceLocator.get(context).server ?: return
    val state by server.hub.state.collectAsState()
    var dismissedFor by androidx.compose.runtime.remember(server) {
        androidx.compose.runtime.mutableStateOf<com.skywing.client.connect.ConnectionState?>(null)
    }
    // Closing keeps it away only until the state changes.
    LaunchedEffect(state) { dismissedFor = com.deepak.videolibrary.server.keptDismissal(state, dismissedFor) }
    if (!com.deepak.videolibrary.server.showOfflineNote(state, dismissedFor)) return
    Row(modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("Server offline", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
        androidx.compose.material3.IconButton(onClick = { dismissedFor = state }) {
            Icon(androidx.compose.material.icons.Icons.Default.Close, contentDescription = "Close")
        }
    }
}

/** Whether the tab bar floats over the foot of the page. Not with the tabs at the top of the window. */
internal val LocalBarBelow = androidx.compose.runtime.compositionLocalOf { true }

/**
 * Whether a list keeps room at its end for the bar floating over it. With the tabs at the top that room was empty
 * space under every list; the page itself already ends above the system's navigation bar.
 */
@androidx.compose.runtime.Composable
@Suppress("UNUSED_PARAMETER")
internal fun floatingPadding(vm: LibraryViewModel): Boolean = LocalBarBelow.current
