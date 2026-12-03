package com.skywing.desktop

import com.skywing.desktop.ui.theme.SkyTypography
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.Adaptive
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.adaptive.LocalLiveInput
import com.skywing.desktop.ui.adaptive.NavigationShape
import com.skywing.desktop.ui.adaptive.LocalFocusVisible
import com.skywing.desktop.ui.adaptive.followFocusVisibility
import com.skywing.desktop.ui.adaptive.followInputMode
import com.skywing.desktop.ui.adaptive.rememberSettledWidth
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.skywing.desktop.playback.EmbeddedMpv
import com.skywing.desktop.playback.SmoothingStatus
import com.skywing.desktop.playback.SmoothingMode
import com.skywing.desktop.playback.SmoothingStore
import java.awt.Canvas
import java.awt.AWTEvent
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyEventDispatcher
import java.awt.KeyEventPostProcessor
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.event.AWTEventListener
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import com.skywing.desktop.platform.LocalKeyboardWindow
import com.skywing.desktop.platform.LocalTouchKeyboard
import com.skywing.desktop.platform.TouchKeyboard
import java.io.File
import javax.swing.SwingUtilities
import javax.swing.text.JTextComponent
import com.skywing.desktop.artwork.ArtworkKeys
import com.skywing.desktop.artwork.ArtworkRepository
import com.skywing.desktop.artwork.LookupTarget
import com.skywing.desktop.artwork.PortraitLookup
import com.skywing.desktop.network.DriveActions
import com.skywing.desktop.network.DriveForget
import com.skywing.desktop.network.DriveSignOut
import com.skywing.desktop.network.Reconnect
import com.skywing.desktop.network.SmbConnector
import com.skywing.desktop.network.registerServers
import com.skywing.desktop.network.currentNetwork
import com.skywing.desktop.network.scanDrive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.system.exitProcess

/** Continue watching's Remove and Undo, written one after another in the order they were asked for. */
private val CONTINUE_WRITES = Dispatchers.IO.limitedParallelism(1)

fun main(args: Array<String>) {
    // The hidden benchmark (plan 5.6) runs before the single-instance check, so it never hands its video to a
    // running SkyWing, and it opens no library or settings.
    BenchOptions.parse(args.toList())?.let { parsed ->
        exitProcess(parsed.fold(Bench::run) { Bench.reject(it.message ?: "bad bench arguments") })
    }
    val mainStarted = System.currentTimeMillis()
    // A restart after Reset everything first waits for the SkyWing it replaces to be gone (its pipe and files).
    SkyWingReset.awaitPrevious(System.getenv(SkyWingReset.PREVIOUS_PID))
    // A second start hands its video to the SkyWing already open and exits (B38).
    val claim = SingleInstance.claim(SingleInstance.dataFolder(), args.toList())
    val checkMs = System.currentTimeMillis() - mainStarted
    val instance = when (claim) {
        SingleInstance.HandedOff -> return
        is SingleInstance.Owner -> claim
        is SingleInstance.Alone -> null.also { System.err.println("SkyWing runs without the single-instance check: " + claim.reason) }
    }
    // Reset everything is done here, as the only SkyWing, before any setting or file is opened.
    SkyWingReset.finishPending()
    PerfMonitor.startIfLogging()
    // The recorder starts after the check, so it logs what came before it: Java reaching this code, then the check.
    PerfMonitor.mark("single instance", "main_ms" to PerfMonitor.sinceStart(mainStarted), "check_ms" to checkMs, "alone" to if (instance == null) 1 else 0)
    skyWingApplication(args, instance)
}

private fun skyWingApplication(args: Array<String>, instance: SingleInstance.Owner?) = application {
    // Where the window opens and what it remembers (M3 item 8, plan 6.8).
    val placementStore = remember { WindowPlacementStore() }
    val (start, state) = remember { startWindowState(placementStore) }
    val placementSaver = remember { WindowPlacementSaver(placementStore, start) }
    var closing by remember { mutableStateOf(false) }
    val embedded = remember { EmbeddedMpv() }
    val initialFile = remember { args.firstOrNull()?.let(::File) }
    val scope = rememberCoroutineScope()
    DisposableEffect(embedded) {
        val hook = Thread({ embedded.close() }, "skywing-mpv-shutdown")
        Runtime.getRuntime().addShutdownHook(hook)
        onDispose {
            runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
            // Also cover unexpected composition disposal. close is idempotent.
            Thread({ embedded.close() }, "skywing-mpv-dispose").start()
        }
    }
    // Asks first while artwork loads (owner, 2026-12-01); "Close anyway" comes back here.
    val closeGuard = remember { CloseGuard() }
    // Set by Reset everything: SkyWing starts again once this one has closed.
    val restart = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            val placement = placementSaver.pending(state)
            scope.launch {
                // A start from now on opens its own window rather than handing its video to this closing one.
                try {
                    withContext(Dispatchers.IO) {
                        // A running artwork lookup stops and saves what it found (at most 5 s).
                        runCatching { withTimeoutOrNull(5_000) { closeGuard.stopLoading() } }
                        // First and on its own: it needs no player, and nothing below may stop it.
                        runCatching { ThumbnailStore.lengths.flush() }
                        runCatching { LibraryViews.flushAll() }
                        placement?.let { (screen, start) -> placementStore.save(screen, start) }
                        instance?.close()
                        embedded.close()
                    }
                }
                finally {
                    if (restart.get()) SkyWingReset.relaunch()
                    exitApplication()
                }
            }
        }
    }
    // Reset everything: mark it for the next start, close as usual (nothing asks), and start again.
    val resetEverything: () -> Unit = {
        if (runCatching { SkyWingReset.markPending() }.isSuccess) {
            restart.set(true)
            close()
        } else SaveTrouble.app.failed(background = false)
    }
    Window(
        onCloseRequest = { if (!closing && closeGuard.mayClose()) close() },
        title = "SkyWing for Windows (Development Preview)",
        state = state,
    ) {
        RememberWindowPlacement(window, state, placementSaver)
        SkyWingWindowContent(
            window, embedded, closing, initialFile, handoffs = instance?.handoffs,
            onFullscreenChange = { placementSaver.fullscreen = it },
            onResetWindow = { resetWindow(window, placementStore) },
            closeGuard = closeGuard, onCloseAnyway = close, onResetEverything = resetEverything,
        )
    }
}

/** How far left of its column the idle video surface is placed, so the window clips it (it keeps its HWND). */
internal val PARKED_VIDEO_OFFSET = (-4096).dp

@Composable
internal fun SkyWingWindowContent(
    awtWindow: java.awt.Window,
    embedded: EmbeddedMpv,
    closing: Boolean,
    initialFile: File? = null,
    initialSection: String = "Home",
    handoffs: ReceiveChannel<List<String>>? = null,
    /** Told of every change of the full-screen player, as it happens (the window placement is not saved meanwhile). */
    onFullscreenChange: (Boolean) -> Unit = {},
    /** "Reset window size" in Appearance. */
    onResetWindow: () -> Unit = {},
    /** Asks before closing while artwork loads; [onCloseAnyway] closes after all. */
    closeGuard: CloseGuard? = null,
    onCloseAnyway: () -> Unit = {},
    /** Help › Reset SkyWing › Reset everything: closes and starts again with nothing saved. */
    onResetEverything: () -> Unit = {},
) {
    var fullscreen by remember { mutableStateOf(false) }
    var theme by remember { mutableStateOf(SkyThemeStore.load()) }
    val controller = remember(awtWindow) { BorderlessFullscreen(awtWindow) }
    val changeFullscreen: (Boolean) -> Unit = { enabled ->
        if (!closing) {
            // One EDT transaction; never set WindowPlacement.Fullscreen or
            // undecorated (either can dispose/recreate the native AWT peer).
            try { fullscreen = controller.set(enabled) }
            catch (failure: Exception) {
                fullscreen = controller.isFullscreen
                System.err.println("Fullscreen transition failed: ${failure.message}")
            }
            onFullscreenChange(fullscreen)
        }
    }
    // The Windows title bar follows the theme.
    LaunchedEffect(awtWindow, theme) {
        repeat(20) {
            if (awtWindow.isDisplayable) {
                SwingUtilities.invokeLater { WindowChrome.apply(awtWindow, theme) }
                return@LaunchedEffect
            }
            delay(100)
        }
    }
    // The touch keyboard (M5 Part 1): one for the window and its dialogs, closed when the window goes to the background.
    val keyboardScope = rememberCoroutineScope()
    val touchKeyboard = remember { TouchKeyboard(keyboardScope) }
    DisposableEffect(awtWindow, touchKeyboard) {
        val listener = object : WindowAdapter() {
            override fun windowDeactivated(e: WindowEvent) = touchKeyboard.windowGone(awtWindow)
            override fun windowIconified(e: WindowEvent) = touchKeyboard.windowGone(awtWindow)
        }
        awtWindow.addWindowListener(listener)
        onDispose {
            awtWindow.removeWindowListener(listener)
            touchKeyboard.dispose()
        }
    }
    CompositionLocalProvider(
        LocalSkyTheme provides theme, LocalContentColor provides theme.ink,
        LocalTouchKeyboard provides touchKeyboard, LocalKeyboardWindow provides awtWindow,
    ) {
        ProvideKeyboardCover {
            MaterialTheme(colorScheme = theme.colorScheme(), typography = SkyTypography) {
                SkyWingDesktopShell(
                    awtWindow, embedded, fullscreen, closing, changeFullscreen, initialFile, initialSection,
                    theme, { chosen -> theme = chosen; SkyThemeStore.save(chosen) }, handoffs, onResetWindow,
                    closeGuard, onCloseAnyway, onResetEverything,
                )
            }
        }
    }
}

private fun chooseLocalVideo(): File? {
    val dialog = FileDialog(null as Frame?, "Open local video", FileDialog.LOAD)
    dialog.isVisible = true
    val file = dialog.file?.let { File(dialog.directory, it) }
    dialog.dispose()
    return file
}

@Composable
private fun SkyWingDesktopShell(
    awtWindow: java.awt.Window,
    embedded: EmbeddedMpv,
    fullscreen: Boolean,
    closing: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    initialFile: File?,
    initialSection: String,
    theme: SkyTheme,
    onTheme: (SkyTheme) -> Unit,
    handoffs: ReceiveChannel<List<String>>?,
    onResetWindow: () -> Unit,
    closeGuard: CloseGuard?,
    onCloseAnyway: () -> Unit,
    onResetEverything: () -> Unit,
) {
    var selected by remember { mutableStateOf(initialSection) }
    var previous by remember { mutableStateOf("Home") }
    var message by remember { mutableStateOf("") }
    var playbackProblem by remember { mutableStateOf<PlaybackProblem?>(null) }
    var reportedFailure by remember { mutableStateOf<String?>(null) }
    var currentFile by remember { mutableStateOf<File?>(null) }
    var queue by remember { mutableStateOf<List<File>>(emptyList()) }
    var queueIndex by remember { mutableStateOf(-1) }
    var queueAutoNext by remember { mutableStateOf(false) }
    var openCount by remember { mutableStateOf(0) }
    val historyStore = remember { WindowsPlaybackHistoryStore() }
    val records = remember { PlaybackRecords(historyStore, WindowsWatchedStore(), NewVideoStore()) }
    var historyRevision by remember { mutableStateOf(0) }
    val playbackScope = rememberCoroutineScope()
    var videoCanvas by remember { mutableStateOf<Canvas?>(null) }
    val searchTargets = remember { SearchTargets() }
    var seekTarget by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var playbackTime by remember { mutableStateOf(0.0) }
    var duration by remember { mutableStateOf(0.0) }
    var paused by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var initialFilePending by remember { mutableStateOf(initialFile) }
    var smoothingMode by remember { mutableStateOf(SmoothingStore.load()) }
    var smoothingStatus by remember { mutableStateOf(SmoothingStatus()) }
    var smoothingMenu by remember { mutableStateOf(false) }
    fun selectSmoothing(mode: SmoothingMode) {
        smoothingMode = mode
        playbackScope.launch(Dispatchers.IO) { SmoothingStore.save(mode) }
    }
    // The last input used (M3 item 3). In full screen a touch leaves the hidden pointer over a bar, which must not hold it.
    val inputMode = remember { mutableStateOf(InputMode.Mouse) }
    val topInteractions = remember { MutableInteractionSource() }
    val bottomInteractions = remember { MutableInteractionSource() }
    val topHovered by topInteractions.collectIsHoveredAsState()
    val bottomHovered by bottomInteractions.collectIsHoveredAsState()
    val barHovered = inputMode.value == InputMode.Mouse && (topHovered || bottomHovered)
    val (chromeVisible, showPlayerChrome, playerVideoClick) = rememberPlayerChrome(awtWindow, fullscreen,
        paused || dragging || smoothingMenu || barHovered) { visible -> embedded.setCursorHidden(!visible) }
    val currentShowPlayerChrome by rememberUpdatedState(showPlayerChrome)
    // A click or tap on the video reaches the window of mpv, not AWT; mpv passes it on (M3 item 10).
    val currentVideoClick by rememberUpdatedState(playerVideoClick)
    DisposableEffect(embedded) {
        embedded.onVideoClick = { SwingUtilities.invokeLater { currentVideoClick() } }
        onDispose { embedded.onVideoClick = null }
    }
    val playerFullscreen by rememberUpdatedState(fullscreen)
    LaunchedEffect(embedded, smoothingMode, currentFile, closing) {
        if (closing) return@LaunchedEffect
        while (true) {
            smoothingStatus = withContext(Dispatchers.IO) { embedded.updateSmoothing(smoothingMode, playerFullscreen) }
            embedded.playbackFailure?.takeIf { it != reportedFailure }?.let { failure ->
                reportedFailure = failure
                message = failure
                playbackProblem = PlaybackProblem("Can’t play this video", failure)
            }
            if (smoothingStatus.requestOff) selectSmoothing(SmoothingMode.OFF)
            delay(1000)
        }
    }

    // What the pages show.
    val library = remember { LibraryModel(WindowsMediaIndex()) }
    LaunchedEffect(library.revision) { library.reload() }
    // Videos that arrive in folders SkyWing already knows are marked new; the first load marks nothing.
    var previousLibrary by remember { mutableStateOf<List<WindowsMediaEntry>>(emptyList()) }
    // Keyed on the list itself: reload() fills it after the revision goes up, so that is when the scan result is there.
    LaunchedEffect(library.all) {
        val before = previousLibrary
        val after = library.all
        previousLibrary = after
        withContext(Dispatchers.IO) {
            runCatching { NewVideos.arrivals(before, after).takeIf { it.isNotEmpty() }?.let(records::arrived) }
        }
    }
    // Thumbnails for the whole library are made in the background, cards on screen first.
    LaunchedEffect(library.all) {
        if (library.revision > 0) ThumbnailStore.prefetch(library.all.map { it.file to it.modified })
    }
    // While a video plays, thumbnails wait so they don't take the processor or disk from it (B24).
    LaunchedEffect(currentFile != null) { ThumbnailStore.playing = currentFile != null }
    val organizer = remember { Organizer(FolderOrganizerStore()) { WindowsCustomFolderStore().load() } }
    // How each page shows its cards, kept on this PC; a first run starts from the old folder settings.
    val libraryViews = remember {
        LibraryViews(LibraryViewStore(), organizer.data.prefs).apply {
            // A fixed column count from Settings gives way to a chosen size, as it always has.
            onSizeChange = { if (organizer.data.prefs.columns != 0) organizer.updatePrefs { it.autoColumns() } }
        }
    }
    // Once folders.bin holds the custom folders, their old registry copy goes (B20). It can hold one value per video,
    // so it is removed off the screen thread.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { if (FolderOrganizerStore().exists()) WindowsCustomFolderStore().clear() } }
    }
    // Videos an older rule (the last 30 s) left in the history past 90% count as watched now (review fix). A file that
    // can't be written now is tried again at the next start.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { records.settleFinished() } }
    }
    // Covers and portraits: one store for the app, and the background portrait lookup after each scan.
    val artwork = remember { ArtworkRepository() }
    val videoRenamer = remember(library, organizer, artwork, records) { VideoRenameService(library, organizer, artwork, records) }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    // Delete… on the library pages: one dialog for all of them (Files and drives asks on its own page).
    val videoDeleter = remember(library, records) { VideoDeleteService(library, records) }
    var deleteTargets by remember { mutableStateOf<List<File>?>(null) }
    val askDelete: (List<File>) -> Unit = { files -> if (files.isNotEmpty()) deleteTargets = files }
    // A folder chosen by Home's or Videos' Add folder, added on Files and drives once that page shows (M3 review).
    var pendingFolder by remember { mutableStateOf<String?>(null) }
    // Always check for library changes at startup; the optional periodic scan runs while the app is open.
    val sync = remember { LibrarySync(library) }
    LaunchedEffect(sync) {
        sync.refresh()
        while (true) {
            if (sync.due()) sync.refresh()
            delay(15 * 60 * 1000L)
        }
    }
    val portraits = remember { PortraitLookup(artwork) }
    // The window asks before closing while this lookup runs.
    if (closeGuard != null) SideEffect {
        closeGuard.loading = { portraits.progress }
        closeGuard.stopLoading = { portraits.stop() }
    }
    // The menu's artwork line opens this Settings page.
    var settingsPage by remember { mutableStateOf<String?>(null) }
    val covers = remember(artwork, organizer.data.prefs.virtualRules) { CoverContext(artwork, organizer.data.prefs.virtualRules) }
    LaunchedEffect(library.all) {
        if (library.revision > 0 && library.all.isNotEmpty()) portraits.start(forced = false) { lookupTargets(library.all, organizer.data) }
    }
    // Network drives: one sign-in connector for the app, so Remove and Replace know the connections SkyWing made.
    val smb = remember { SmbConnector() }
    val drives = remember(library, records, organizer, libraryViews, artwork, smb) {
        val profiles = WindowsShareProfileStore()
        val signOut = DriveSignOut(smb)
        val forget = DriveForget(
            index = library.store, history = records.history, watched = records.watched, news = records.newVideos,
            lengths = ThumbnailStore.lengths, thumbnails = ThumbnailStore::forget,
            artwork = artwork::clearUnder, clearArtwork = { keys -> artwork.clear(keys) },
            matchFolders = organizer::matchFolderIdsOn,
            // The folders and page views are Compose state: they change on the screen thread.
            folders = { root -> withContext(Dispatchers.Main) { organizer.forgetDrive(root) } },
            views = { root -> withContext(Dispatchers.Main) { libraryViews.forgetDrive(root) } },
            profiles = profiles, signOut = signOut::signOut,
        )
        DriveActions(profiles, forget, smb::remember, { root, name, retired -> scanDrive(library.store, root, name, retired) }, signOut, library.store)
    }
    // Saved network shares: learn their other addresses, and find the one that answers if the main one is down. Then,
    // once per start and in the background, sign in again to those that use a username and password, with what Windows
    // remembers (design 5.3); a drive that doesn't answer, or whose sign-in fails, says nothing until it is used.
    LaunchedEffect(Unit) {
        val saved = withContext(Dispatchers.IO) { runCatching { WindowsShareProfileStore().load() }.getOrDefault(emptyList()) }
        val switched = withContext(Dispatchers.IO) {
            // One list per server: the other addresses of all its saved drives together.
            registerServers(saved)
            saved.mapNotNull { ShareHosts.hostOf(it.primaryAddress) }.distinctBy { it.lowercase() }.count { host ->
                ShareHosts.othersOf(host).isNotEmpty() && ShareHosts.resolve(host)?.equals(host, ignoreCase = true) == false
            }
        }
        if (switched > 0) library.changed()
        val signedIn = Reconnect.all(saved, connect = { drive -> Reconnect.connect(drive, smb) })
        // The rows show it: "Connected via <address> · Wi-Fi", or Not connected.
        withContext(Dispatchers.IO) { Reconnect.statuses(saved, signedIn) { address -> currentNetwork(address) { null }.kind } }
            .forEach { (name, status) -> drives.showStatus(name, status) }
    }
    // Folders opens on the tab used last (Virtual folders the first time).
    val hub = rememberHub(libraryViews)
    val selection = remember { SelectionState() }
    val filesBack = remember { mutableStateOf<(() -> Boolean)?>(null) }
    // What Back does inside Settings (one pane: back to the list); Settings chosen again does the same (B1).
    val settingsBack = remember { mutableStateOf<(() -> Boolean)?>(null) }
    // Read off the screen thread (B8). The pages keep the last history until the new one is read.
    val history by produceState(emptyMap<String, WindowsWatchRecord>(), historyRevision, records.revision.value) {
        value = withContext(Dispatchers.IO) { historyStore.load().associateBy { it.path.lowercase() } }
    }
    // Watched and new marks, read off the screen thread like the history.
    val marks by produceState(LibraryMarks(), historyRevision, records.revision.value) {
        value = withContext(Dispatchers.IO) { LibraryMarks(records.watched.load(), records.newVideos.snapshot()) }
    }

    fun go(section: String) {
        if (section == selected) {
            if (section == SETTINGS) settingsBack.value?.invoke()
            return
        }
        // Leaving the player pauses the video; Now playing in the navigation brings it back.
        if (selected == "Now Playing") {
            embedded.pause()
            if (fullscreen) onFullscreenChange(false)
            // Back in Folders, focus lands on the card of the video that was playing (spec 5.5).
            if (section == "Folders") currentFile?.let { hub.focusTile = videoFocusKey(it) }
        } else previous = selected
        selected = section
        selection.clear()
        hub.continuePicks.clear()
        hub.endFolderSelection()
    }

    // Whether the keyboard is in use, so the focused control shows its ring (M3 item 9).
    val focusVisible = remember { mutableStateOf(false) }
    // One back for the mouse back button, Esc and Alt+← (shellBack).
    val back by rememberUpdatedState<() -> Boolean>({
        shellBack(selected, previous, { hub.navigateBack(organizer.data) }, filesBack.value, settingsBack.value, selection, hub.continuePicks) { go(previous) }
    })
    // A back from the keyboard is keyboard use: the card focus lands on shows its ring (spec 5.4).
    val keyboardBack: () -> Boolean = { back().also { if (it) focusVisible.value = true } }
    // Windows side mouse buttons arrive as AWT button 4/5, including over the native video canvas.
    DisposableEffect(awtWindow) {
        val listener = AWTEventListener { event ->
            val mouse = event as? MouseEvent ?: return@AWTEventListener
            if (mouse.id == MouseEvent.MOUSE_PRESSED && mouse.button == 4 &&
                SwingUtilities.getWindowAncestor(mouse.component) === awtWindow
            ) {
                back()
                mouse.consume()
            }
        }
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.MOUSE_EVENT_MASK)
        onDispose { Toolkit.getDefaultToolkit().removeAWTEventListener(listener) }
    }

    val currentClosing by rememberUpdatedState(closing)
    // Opens a video the check before playing found (openVideo below).
    fun startVideo(file: File, queuedFiles: List<File>, resumePosition: Double?, autoNext: Boolean?) {
        currentFile?.let { earlier ->
            val previousPosition = embedded.playbackPosition() ?: 0.0
            val previousDuration = embedded.playbackDuration() ?: 0.0
            playbackScope.launch(Dispatchers.IO) { runCatching { records.save(earlier, previousPosition, previousDuration) } }
        }
        openCount++
        val safeQueue = queuedFiles.ifEmpty { listOf(file) }
        val selectedIndex = safeQueue.indexOfFirst { it.absolutePath.equals(file.absolutePath, ignoreCase = true) }
        queue = if (selectedIndex >= 0) safeQueue else listOf(file)
        queueIndex = if (selectedIndex >= 0) selectedIndex else 0
        if (autoNext != null) queueAutoNext = autoNext
        if (selected != "Now Playing") previous = selected
        selected = "Now Playing"
        selection.clear()
        hub.continuePicks.clear()
        currentFile = file
        playbackScope.launch(Dispatchers.IO) { runCatching { records.started(file) } }
        reportedFailure = null
        val canvas = videoCanvas
        val accepted = canvas != null && embedded.attach(canvas) && embedded.open(file)
        message = if (accepted) {
            if (embedded.lastLoadCommandMillis >= 0) "Load request accepted in " + embedded.lastLoadCommandMillis + " ms (not first-frame time)" else "Load request accepted"
        } else embedded.lastError ?: "Embedded load failed"
        if (accepted && resumePosition != null && resumePosition > 0) {
            playbackScope.launch {
                delay(1200)
                if (currentFile?.absolutePath.equals(file.absolutePath, ignoreCase = true)) {
                    embedded.seekAbsolute(resumePosition)
                }
            }
        }
    }
    // Every way of playing comes here (M4 item 4). Whether the video is there is found off the screen thread, a network
    // drive's port first and its other addresses too (PlayCheck.kt); a drive that doesn't answer is named. A drive that
    // answered but signs in with a password SkyWing doesn't hold now is named too: a lookup, never a call to the drive.
    val currentDrives by rememberUpdatedState(drives)
    val playChecks = remember(playbackScope) {
        PlayChecks(playbackScope) { file, queue ->
            withContext(Dispatchers.IO) {
                VideoReach(needsSignIn = { root ->
                    val saved = runCatching { currentDrives.profiles.load() }.getOrDefault(emptyList())
                    Reconnect.signInNeeded(root, saved, smb::signedInTo)
                }).check(file, queue)
            }
        }
    }
    fun openVideo(file: File, queuedFiles: List<File> = listOf(file), resumePosition: Double? = null,
        autoNext: Boolean? = null) {
        if (closing) return
        playChecks.start(file, queuedFiles) { found ->
            if (currentClosing) return@start
            when (found) {
                is PlayCheck.Ready -> startVideo(found.file, found.queue, resumePosition, autoNext)
                is PlayCheck.Missing -> {
                    message = "File not available: " + file.name
                    playbackProblem = PlaybackProblem("Video not available", file.name + " can’t be found. It may have " +
                        "been moved or renamed, or the drive or network share it is on is offline.")
                }
                is PlayCheck.NoAnswer -> {
                    message = "Drive not answering: " + found.drive
                    playbackProblem = PlaybackProblem("Video not available", file.name + " can’t be reached: the network " +
                        "drive " + found.drive + " didn’t answer. Check that it’s switched on and on the same network as " +
                        "this PC.")
                }
                is PlayCheck.SignIn -> {
                    message = "Sign in needed: " + found.drive
                    playbackProblem = PlaybackProblem("Video not available", file.name + " can’t be reached: the network " +
                        "drive " + found.drive + " needs its sign-in. Sign in to " + found.drive + " again in Network shares.")
                }
            }
        }
    }
    /** Stops the video, keeps where it was for Continue watching, and goes back to the page it was played from. */
    fun stopPlayback() {
        // A video still being checked (Next on a slow drive, say) doesn't open after Stop.
        playChecks.cancel()
        val file = currentFile ?: return
        val position = embedded.playbackPosition() ?: 0.0
        val length = embedded.playbackDuration() ?: 0.0
        embedded.stop()
        currentFile = null
        queue = emptyList()
        queueIndex = -1
        queueAutoNext = false
        message = ""
        playbackScope.launch(Dispatchers.IO) {
            runCatching { records.save(file, position, length) }
            historyRevision++
        }
        if (fullscreen) onFullscreenChange(false)
        if (selected == "Now Playing") {
            // Back in Folders, focus lands on the card of the video that played (spec 5.5).
            if (previous == "Folders") hub.focusTile = videoFocusKey(file)
            selected = previous
        }
    }
    fun openQueueAt(index: Int) {
        val files = queue
        files.getOrNull(index)?.let { openVideo(it, files, autoNext = null) }
    }
    val latestOpenVideo by rememberUpdatedState<(File) -> Unit>({ file -> openVideo(file) })
    // Compose puts its own drop target on the window content, so drops there come through Compose (B37). The video
    // Canvas is a native window of its own that Compose doesn't reach, so it keeps an AWT drop target.
    @OptIn(ExperimentalComposeUiApi::class)
    val videoDrop = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val file = droppedVideo(event.awtTransferable) ?: return false
                latestOpenVideo(file)
                return true
            }
        }
    }
    DisposableEffect(videoCanvas) {
        val canvas = videoCanvas ?: return@DisposableEffect onDispose { }
        val listener = LocalVideoDropHandler { file -> latestOpenVideo(file) }
        val oldCanvasTarget = canvas.dropTarget
        val canvasTarget = DropTarget(canvas, DnDConstants.ACTION_COPY, listener, true)
        onDispose {
            canvas.dropTarget = oldCanvasTarget
            canvasTarget.removeDropTargetListener(listener)
        }
    }
    LaunchedEffect(currentFile, closing) {
        val file = currentFile ?: return@LaunchedEffect
        suspend fun savePosition() {
            val reading = withContext(Dispatchers.IO) { embedded.reading() }
            val position = reading.position ?: return
            val length = reading.duration ?: return
            runCatching { withContext(Dispatchers.IO) { records.save(file, position, length) } }
                .onSuccess { historyRevision++ }
        }
        if (closing) {
            savePosition()
            return@LaunchedEffect
        }
        // While it plays, the place is written after a pause or a seek and at most every 30 s (B20). Stopping, closing
        // and the next video write it straight away.
        val saves = HistorySaves(startedAt = System.nanoTime() / 1_000_000)
        var lengthNoted = -1
        while (true) {
            delay(5000)
            // Read off the screen thread: the player may be busy, for example starting motion smoothing (B7).
            val reading = withContext(Dispatchers.IO) { embedded.reading() }
            val position = reading.position ?: continue
            val length = reading.duration ?: continue
            // The video's length, once per open, written off the screen thread and never in the way of playback.
            if (lengthNoted != openCount) {
                lengthNoted = openCount
                withContext(Dispatchers.IO) {
                    runCatching {
                        // A failed stat gives 0; that would store a key no scan ever asks for.
                        val stamp = file.lastModified()
                        if (stamp != 0L) {
                            ThumbnailStore.lengths.record(ThumbnailStore.keyOf(file.path, stamp), length)
                            ThumbnailStore.lengths.flushIfDue()
                        }
                    }
                }
            }
            val now = System.nanoTime() / 1_000_000
            if (!saves.due(now, position, paused = reading.paused == true)) continue
            runCatching { withContext(Dispatchers.IO) { records.save(file, position, length) } }
                .onSuccess {
                    saves.saved(now, position)
                    historyRevision++
                }
        }
    }

    // A video that played to its end: write it as watched, then go on when this queue moves on by itself. Read off the
    // screen thread; a failed read counts as not ended, and a failed save never stops the next video.
    LaunchedEffect(currentFile, openCount, closing) {
        val file = currentFile ?: return@LaunchedEffect
        if (closing) return@LaunchedEffect
        val opened = openCount
        while (true) {
            delay(750)
            val reading = withContext(Dispatchers.IO) {
                runCatching { if (embedded.ended()) embedded.reading() else null }.getOrNull()
            } ?: continue
            // What this video's queue looked like when it ended; the save below may suspend while the user moves on.
            val index = queueIndex
            val size = queue.size
            val auto = queueAutoNext
            val length = reading.duration
            if (length != null && length.isFinite() && length > 0) {
                withContext(Dispatchers.IO) { runCatching { records.save(file, length, length) } }
                    .onSuccess { historyRevision++ }
            }
            if (!isActive) return@LaunchedEffect
            QueueAdvance.afterEnd(
                index, size, auto,
                // A video still being checked counts as opened: the end of this one doesn't replace it.
                sameOpen = openCount == opened && !playChecks.pending,
                sameFile = currentFile == file,
                onPlayerPage = selected == NOW_PLAYING,
            )?.let(::openQueueAt)
            return@LaunchedEffect
        }
    }

    // Another start of SkyWing handed this window its video (B38): come forward and play it the way a start file plays.
    LaunchedEffect(handoffs) {
        for (paths in handoffs ?: return@LaunchedEffect) {
            SingleInstance.bringToFront(awtWindow)
            paths.firstOrNull()?.let { initialFilePending = File(it) }
        }
    }
    LaunchedEffect(videoCanvas, initialFilePending) {
        val file = initialFilePending ?: return@LaunchedEffect
        val canvas = videoCanvas ?: return@LaunchedEffect
        repeat(100) {
            if (canvas.isDisplayable) {
                initialFilePending = null
                openVideo(file)
                return@LaunchedEffect
            }
            delay(50)
        }
        initialFilePending = null
        message = "Video surface not ready"
    }
    LaunchedEffect(embedded, closing) {
        if (closing) return@LaunchedEffect
        while (true) {
            val reading = withContext(Dispatchers.IO) { embedded.reading() }
            duration = (reading.duration ?: 0.0).coerceAtLeast(0.0)
            playbackTime = (reading.position ?: 0.0).coerceAtLeast(0.0)
            paused = reading.paused ?: true
            muted = reading.muted ?: false
            if (!dragging && duration > 0) seekTarget = (playbackTime / duration * 100.0).toFloat().coerceIn(0f, 100f)
            delay(500)
        }
    }
    val latestStop by rememberUpdatedState<() -> Unit>({ stopPlayback() })
    val currentSection by rememberUpdatedState(selected)
    val currentFullscreen by rememberUpdatedState(fullscreen)
    val currentFullscreenChange by rememberUpdatedState(onFullscreenChange)
    // AWT dispatch works regardless of whether Compose controls or Canvas own focus.
    DisposableEffect(awtWindow, embedded) {
        val manager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        var fullscreenKeyDown = false
        // Back acts once per press of Esc or Alt+←, not on the presses Windows repeats while the key is held.
        val heldKeys = HeldKeys()
        val focusListener = java.beans.PropertyChangeListener { fullscreenKeyDown = false; heldKeys.reset() }
        manager.addPropertyChangeListener("focusedWindow", focusListener)
        val dispatcher = KeyEventDispatcher { event ->
            heldKeys.track(event.id, event.keyCode)
            if (event.id == KeyEvent.KEY_PRESSED && manager.focusedWindow === awtWindow) currentShowPlayerChrome()
            if (event.keyCode == KeyEvent.VK_F && event.id == KeyEvent.KEY_RELEASED) fullscreenKeyDown = false
            val handled = if (event.id != KeyEvent.KEY_PRESSED || manager.focusedWindow !== awtWindow || currentClosing) {
                false
            } else if (currentFullscreen && event.keyCode == KeyEvent.VK_ESCAPE) {
                // Escape must work even when a text field or a slider owns focus.
                currentFullscreenChange(false)
                true
            } else if (event.keyCode == KeyEvent.VK_F12 && event.isControlDown && event.isShiftDown && !event.isAltDown) {
                PerfMonitor.toggleOverlay()
                true
            } else if (isAltBack(event.keyCode, event.isAltDown, event.isControlDown, event.isShiftDown, event.isMetaDown)) {
                // Alt+← goes back on every page and on the player, even where a field has the focus (spec 5.10).
                !heldKeys.repeat && keyboardBack()
            } else if (
                event.isControlDown || event.isAltDown || event.isMetaDown ||
                manager.focusOwner is JTextComponent
            ) {
                false
            } else if (currentSection != "Now Playing") {
                false
            } else {
                // The same list Settings › Keyboard shortcuts shows.
                when (playerKeyFor(event.keyCode)) {
                    PlayerKey.FULLSCREEN -> {
                        if (!fullscreenKeyDown) {
                            fullscreenKeyDown = true
                            currentFullscreenChange(!currentFullscreen)
                        }
                        true
                    }
                    PlayerKey.PLAY_PAUSE -> { embedded.togglePause(); true }
                    PlayerKey.BACK -> { embedded.seek(-5); true }
                    PlayerKey.FORWARD -> { embedded.seek(10); true }
                    PlayerKey.VOLUME_UP -> { embedded.volumeUp(); true }
                    PlayerKey.VOLUME_DOWN -> { embedded.volumeDown(); true }
                    PlayerKey.MUTE -> { embedded.toggleMute(); true }
                    PlayerKey.STOP -> { latestStop(); true }
                    null -> false
                }
            }
            if (handled) event.consume()
            handled
        }
        manager.addKeyEventDispatcher(dispatcher)
        // A key that nothing on the page used: Esc goes back, Ctrl+F goes to the page's search. This runs after the
        // page: Compose marks the keys it uses consumed (a search clearing, a menu closing, Folders closing a folder, a
        // page's own Ctrl+F), and it also runs when nothing in the window has the focus, where the page's own key
        // handlers never hear the key. A held key acts once.
        val leftovers = KeyEventPostProcessor { event ->
            if (event.id != KeyEvent.KEY_PRESSED || manager.focusedWindow !== awtWindow || currentClosing || heldKeys.repeat) {
                return@KeyEventPostProcessor false
            }
            val alt = event.isAltDown
            val ctrl = event.isControlDown
            val shift = event.isShiftDown
            val meta = event.isMetaDown
            val used = isLeftoverEscBack(event.keyCode, alt, ctrl, shift, meta, event.isConsumed, currentSection) && keyboardBack() ||
                isLeftoverSearchKey(event.keyCode, alt, ctrl, shift, meta, event.isConsumed, currentSection) && searchTargets.focusNewest()
            if (used) event.consume()
            used
        }
        manager.addKeyEventPostProcessor(leftovers)
        onDispose {
            manager.removeKeyEventDispatcher(dispatcher)
            manager.removeKeyEventPostProcessor(leftovers)
            manager.removePropertyChangeListener("focusedWindow", focusListener)
        }
    }

    // A drive whose address stopped answering is tried through its other addresses by the check in openVideo.
    fun playQueue(file: File, files: List<File>, autoNext: Boolean) = openVideo(file, files, autoNext = autoNext)
    // Plain disk writes: off the screen thread, and a failed one never reaches the UI.
    val setWatched: (List<File>, Boolean) -> Unit = { files, watched ->
        // The whole selection at once: one read and one write of each store, and one revision.
        playbackScope.launch(Dispatchers.IO) { runCatching { records.setWatched(files, watched) } }
    }
    // Remove from Continue watching: the place is kept for Resume. Written off the screen thread, as above, one write
    // after another (CONTINUE_WRITES), so a quick Undo never runs before the Remove it undoes.
    val hideFromContinue: (List<File>) -> Unit = { files ->
        playbackScope.launch(CONTINUE_WRITES) { runCatching { records.hideFromContinue(files) } }
    }
    // Undo on the notice after a Remove: back in the row where they stopped.
    val showInContinue: (List<File>) -> Unit = { files ->
        playbackScope.launch(CONTINUE_WRITES) { runCatching { records.showInContinue(files) } }
    }
    val playOne: (File, List<File>) -> Unit = { file, files -> playQueue(file, files, autoNext = false) }
    val playerShown = selected == NOW_PLAYING
    val nowPlaying = currentFile?.let { NowPlaying(it.nameWithoutExtension, paused, if (duration > 0) (playbackTime / duration).toFloat() else 0f) }
    // One answer for every screen (M3 item 3): the window's width, read again once a resize settles, and the last input.
    val density = LocalDensity.current
    @OptIn(ExperimentalComposeUiApi::class)
    val windowWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val adaptive = Adaptive(rememberSettledWidth(windowWidth), inputMode.value)

    @OptIn(ExperimentalComposeUiApi::class)
    val takesDrop: (DragAndDropEvent) -> Boolean = { it.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) }
    val liveInput = remember(inputMode) { { inputMode.value } }
    // The on-screen Back arrow (small batch, owner 2026-12-01), greyed when Back has nowhere to go.
    val canGoBack = shellCanGoBack(selected, previous, hub.canNavigateBack(), selection.active || hub.continuePicks.active)
    CompositionLocalProvider(
        LocalAdaptive provides adaptive, LocalLiveInput provides liveInput, LocalFocusVisible provides focusVisible.value,
        LocalLibraryViews provides libraryViews,
    ) {
        Box(Modifier.fillMaxSize().background(theme.colors.base).followInputMode(inputMode).followFocusVisibility(focusVisible).dragAndDropTarget(shouldStartDragAndDrop = takesDrop, target = videoDrop)) {
            Row(Modifier.fillMaxSize()) {
                // The rail by width (M3 design brief 5.2); the video's SwingPanel below keeps its one place in the tree.
                if (!fullscreen && adaptive.navigation != NavigationShape.TopTabs) {
                    val wideRail = adaptive.navigation == NavigationShape.WideRail
                    val rail = railShape(wideRail, libraryViews.data)
                    val fold = libraryViews.data.foldMenu
                    NavRail(
                        canGoBack = canGoBack,
                        onBack = { back() },
                        wide = rail.wide,
                        selected = selected,
                        nowPlaying = nowPlaying,
                        onSelect = { go(it) },
                        onTogglePause = { embedded.togglePause() },
                        artwork = portraits.progress,
                        onArtwork = { settingsPage = "Artwork"; go(SETTINGS) },
                        footer = if (rail.switch) ({ shownWide, labelAlpha ->
                            FoldMenuSwitch(shownWide, fold, labelAlpha) { libraryViews.setFoldMenu(!fold) }
                        }) else null,
                    )
                }
                Column(
                    modifier = when {
                        fullscreen -> Modifier.weight(1f).fillMaxHeight()
                        playerShown -> Modifier.weight(1f).fillMaxHeight().padding(12.dp)
                        else -> Modifier.weight(1f).fillMaxHeight()
                            .padding(
                                start = pageStartPadding(adaptive.pagePadding, actorPage = selected == "Folders" && hub.onActorPage),
                                end = adaptive.pagePadding, top = 16.dp, bottom = 12.dp,
                            )
                            // Room above a docked touch keyboard, so the last results can scroll above it.
                            .keyboardSpace()
                    },
                ) {
                    if (!fullscreen && adaptive.navigation == NavigationShape.TopTabs) {
                        TopTabs(selected, nowPlaying, { go(it) }, Modifier.padding(bottom = 8.dp),
                            artwork = portraits.progress, onArtwork = { settingsPage = "Artwork"; go(SETTINGS) },
                            canGoBack = canGoBack, onBack = { back() })
                    }
                    if (!fullscreen && !playerShown) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            CompositionLocalProvider(LocalCovers provides covers, LocalSearchTargets provides searchTargets) { SectionEnter(selected) { when (selected) {
                                "Home" -> HomeScreen(library, hub, history, playOne, { file, position -> openVideo(file, listOf(file), position) },
                                    { go("Videos") }, { chooseVideoFolder()?.let { pendingFolder = it.absolutePath; go("Files") } },
                                    organizer = organizer, marks = marks, onSetWatched = setWatched, onRename = { renameTarget = it },
                                    onResumeQueue = { file, position, files, auto -> openVideo(file, files, position, autoNext = auto) },
                                    onHideFromContinue = hideFromContinue, onShowInContinue = showInContinue, onDelete = askDelete)
                                "Folders" -> FoldersScreen(library, organizer, hub, history,
                                    playOne,
                                    { files -> files.firstOrNull()?.let { playQueue(it, files, autoNext = true) } },
                                    { file, position, files, auto -> openVideo(file, files, position, autoNext = auto) },
                                    { renameTarget = it },
                                    setWatched, marks,
                                    // new.json is written as it is called, so never on the screen thread.
                                    onOpenedActor = { key -> playbackScope.launch(Dispatchers.IO) { runCatching { records.openedActor(key) } } },
                                    // A back by Esc or Alt+← is keyboard use: the card focus lands on shows its ring (spec 5.4).
                                    onKeyboardBack = { focusVisible.value = true }, onDelete = askDelete)
                                "Videos" -> VideosScreen(library, organizer, hub, selection, history, playOne, { files -> files.firstOrNull()?.let { playQueue(it, files, autoNext = true) } }, { file, position -> openVideo(file, listOf(file), position) }, { renameTarget = it },
                                    onAddFolder = { chooseVideoFolder()?.let { pendingFolder = it.absolutePath; go("Files") } },
                                    onResumeQueue = { file, position, files, auto -> openVideo(file, files, position, autoNext = auto) },
                                    onSetWatched = setWatched, marks = marks, onHideFromContinue = hideFromContinue,
                                    onShowInContinue = showInContinue, onDelete = askDelete)
                                "Files" -> FilesScreen(library, playOne, { renameTarget = it }, pendingFolder = pendingFolder,
                                    onPendingTaken = { pendingFolder = null }, delete = videoDeleter::delete,
                                    onHistoryChanged = { historyRevision++ }, drives = drives, connector = smb,
                                    nowPlaying = { currentFile }, background = playbackScope) { filesBack.value = it }
                                else -> SettingsScreen(theme, onTheme, library, organizer, portraits, sync,
                                    smoothingMode, smoothingStatus, ::selectSmoothing, { settingsBack.value = it }, onResetWindow,
                                    openPage = settingsPage, onPageOpened = { settingsPage = null },
                                    onResetPictures = { playbackScope.launch { runCatching { SkyWingReset.pictures(artwork, portraits) } } },
                                    onResetEverything = onResetEverything,
                                    // The page's Back arrow leaves for the section before, as Esc does.
                                    leaveTo = SECTIONS.firstOrNull { it.id == previous }?.label,
                                    onLeave = { go(previous) }) { go("Files") }
                            } } }
                            // A change that couldn't be saved: shown here only, so never over the video.
                            SaveNotice(SaveTrouble.app, Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp))
                        }
                    }
                    FullscreenChrome(awtWindow, fullscreen, playerShown && chromeVisible, bottom = false) {
                        PlayerTopBar(
                            title = currentFile?.nameWithoutExtension ?: "Nothing playing",
                            queueLabel = if (queueIndex >= 0 && queue.size > 1) "Queue " + (queueIndex + 1) + " / " + queue.size else null,
                            onBack = { if (fullscreen) onFullscreenChange(false); go(previous) },
                            modifier = Modifier.hoverable(topInteractions),
                        )
                    }
                    // Keep the AWT Canvas HWND alive across navigation. Removing SwingPanel
                    // destroys the native window while libmpv still renders into it.
                    // On other pages it stays, 1 × 1 dp, left of the window where the window clips it (a strip under
                    // the page drew a black line, M3 review); the same Canvas and HWND, so nothing is torn down.
                    SwingPanel(
                        modifier = if (fullscreen || playerShown) Modifier.fillMaxWidth().weight(1f)
                            else Modifier.width(1.dp).height(1.dp).offset(x = PARKED_VIDEO_OFFSET),
                        factory = {
                            Canvas().apply {
                                background = java.awt.Color.BLACK
                                // Never the keyboard focus: the player's keys go through the window's key dispatcher,
                                // and a click on the video that took the focus would keep Esc and the arrows from the
                                // page's controls and menus after the player (M3 review).
                                isFocusable = false
                                videoCanvas = this
                                SwingUtilities.invokeLater { embedded.attach(this) }
                            }
                        },
                    )
                    FullscreenChrome(awtWindow, fullscreen, playerShown && chromeVisible, bottom = true) {
                        PlayerControls(
                            position = playbackTime,
                            duration = duration,
                            seekFraction = seekTarget,
                            paused = paused,
                            muted = muted,
                            canPrevious = queueIndex > 0,
                            canNext = queueIndex >= 0 && queueIndex + 1 < queue.size,
                            status = listOf(smoothingStatus.detail, message).filter { it.isNotBlank() }.joinToString(" · "),
                            smoothingMode = smoothingMode,
                            smoothingActive = smoothingStatus.motionActive,
                            onSmoothingToggle = { selectSmoothing(if (smoothingMode == SmoothingMode.OFF) SmoothingMode.MOTION else SmoothingMode.OFF) },
                            onSmoothingOptions = { smoothingMenu = true },
                            onSeekChange = { dragging = true; seekTarget = it },
                            onSeekFinished = {
                                message = if (duration > 0 && embedded.seekAbsolute(duration * seekTarget / 100.0)) "Seeked to ${seekTarget.toInt()}%" else "Duration unavailable"
                                dragging = false
                            },
                            onTogglePause = { message = if (embedded.togglePause()) "" else "Embedded not ready" },
                            onStop = { stopPlayback() },
                            onBack10 = { embedded.seek(-10) },
                            onForward10 = { embedded.seek(10) },
                            onPrevious = { openQueueAt(queueIndex - 1) },
                            onNext = { openQueueAt(queueIndex + 1) },
                            onAudio = { message = if (embedded.nextAudioTrack()) "Audio track changed" else "No audio track" },
                            onSubtitles = { message = if (embedded.nextSubtitleTrack()) "Subtitle track changed" else "No subtitle track" },
                            onSubtitlesOff = { message = if (embedded.subtitleOff()) "Subtitles off" else "Player not ready" },
                            onVolumeDown = { message = if (embedded.volumeDown()) "Volume -5" else "Player not ready" },
                            onVolumeUp = { message = if (embedded.volumeUp()) "Volume +5" else "Player not ready" },
                            onMute = { embedded.toggleMute() },
                            onFullscreen = { onFullscreenChange(!fullscreen) },
                            onOpenFile = { chooseLocalVideo()?.let { openVideo(it) } },
                            modifier = Modifier.hoverable(bottomInteractions),
                        )
                    }
                }
            }
            PerfOverlay(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 20.dp))
        }
        // The dialogs follow the same input mode: bigger targets after a touch.
        playbackProblem?.let { PlaybackProblemDialog(it) { playbackProblem = null } }
        playChecks.waiting?.takeIf { !closing }?.let { ConnectingDialog(it) { playChecks.cancel() } }
        closeGuard?.asking?.let { loading ->
            // The count goes on while the question is open.
            CloseWhileLoadingDialog(portraits.progress ?: loading, onKeepOpen = closeGuard::answered) { closeGuard.answered(); onCloseAnyway() }
        }
        if (smoothingMenu) SmoothingDialog(smoothingMode, smoothingStatus, ::selectSmoothing) { smoothingMenu = false }
        renameTarget?.let { file ->
            RenameVideoDialog(file, videoRenamer::rename) { renameTarget = null; historyRevision++ }
        }
        deleteTargets?.let { targets ->
            DeleteDialog(targets, { files ->
                try {
                    videoDeleter.delete(files)
                } finally {
                    // Ticked videos that left the library leave the selections (the count would still have them), also
                    // after a delete that stopped partway. The index is in memory once the delete has read it.
                    val present = library.store.load().mapTo(HashSet()) { it.path.lowercase(java.util.Locale.ROOT) }
                    val ticked = stillInLibrary(selection.paths, present)
                    if (ticked.size != selection.paths.size) selection.set(ticked)
                    val keys = stillInLibrary(hub.folderKeys, present, prefix = "file:")
                    if (keys.size != hub.folderKeys.size) { if (keys.isEmpty()) hub.endFolderSelection() else hub.folderKeys = keys }
                }
            }) { deleteTargets = null; historyRevision++ }
        }
    }
    PerfFrameProbe()
}

/**
 * What a portrait lookup may cover: filename collections, every name found in the video names (which also gives the
 * videos and the virtual subfolders of that name their portrait), and the drive folders holding videos.
 */
internal fun lookupTargets(all: List<WindowsMediaEntry>, data: OrganizerData): List<LookupTarget> {
    val custom = data.own.map { LookupTarget(ArtworkKeys.ownFolder(it.id), it.name) }
    val matches = data.match.filter { !it.hidden }.map { LookupTarget(ArtworkKeys.matchFolder(it.id), it.name) }
    val virtualSets = data.sets.map { LookupTarget(ArtworkKeys.virtualSet(it.id), it.name) }
    val names = FolderLogic.groupByNames(all, data.prefs.virtualRules, data.assignments).keys
        .map { LookupTarget(ArtworkKeys.virtualFolder(it), FolderLogic.groupTitle(it)) }
    val drives = all.mapNotNull { it.file.parentFile }.distinctBy { it.path.lowercase() }
        .map { LookupTarget(driveCoverKey(it.path), FolderLogic.originalLabel(it.name)) }
    return custom + matches + virtualSets + names + drives
}
