package com.skywing.desktop

import com.skywing.desktop.network.AddDriveDialogState
import com.skywing.desktop.network.AddDriveRequest
import com.skywing.desktop.network.AddNetworkDriveDialog
import com.skywing.desktop.network.AddStep
import com.skywing.desktop.network.DriveActions
import com.skywing.desktop.network.DriveConfirmDialog
import com.skywing.desktop.network.DrivePaths
import com.skywing.desktop.network.FoundDriveRow
import com.skywing.desktop.network.Reconnect
import com.skywing.desktop.network.SavedDriveRow
import com.skywing.desktop.network.SmbConnector
import com.skywing.desktop.network.checkDrive
import com.skywing.desktop.network.driveChoices
import com.skywing.desktop.network.removeConfirm
import com.skywing.desktop.network.rootOf
import com.skywing.desktop.network.videosToForget
import com.skywing.desktop.ui.theme.SkyRadius
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Path
import javax.swing.JFileChooser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Files and drives: where the videos come from. Folders on this PC and Windows network shares. [pendingFolder] is a
 * folder already chosen elsewhere (Home's or Videos' Add folder): it is added and scanned here at once, then
 * [onPendingTaken] is called. The page's title is the navigation's full name (M3 review: one name for one place).
 */
@Composable
internal fun FilesScreen(library: LibraryModel, onPlay: (File, List<File>) -> Unit, onRename: (File) -> Unit,
    pendingFolder: String? = null, onPendingTaken: () -> Unit = {}, folderStore: LocalFolderStore? = null,
    /** Deletes real folders and videos (the page asks first); null leaves Delete out. */
    delete: (suspend (List<File>) -> Unit)? = null,
    /** Reads where you stopped, watched and new marks again, after a network drive was added, replaced, removed or edited. */
    onHistoryChanged: () -> Unit = {},
    /** Adds, replaces, removes and edits network drives; null leaves Network shares without drives (This PC's tests). */
    drives: DriveActions? = null,
    /** The app's one sign-in connector, so the dialog, Check connection and Remove know SkyWing's own connections. */
    connector: SmbConnector? = null,
    /** The video playing now, if any: Replace and Remove of its drive wait until it stops. */
    nowPlaying: () -> File? = { null },
    /** Found on this PC: the letters Windows maps to a share. It blocks, so the page reads it off the screen thread. */
    foundOnThisPc: () -> List<Pair<Char, String>> = NetworkPaths::mapped,
    /** Where adds, removes and edits run, so leaving the page doesn't stop one half-way; the page's own when null. */
    background: CoroutineScope? = null,
    registerBack: (((() -> Boolean)?) -> Unit) = {}) {
    // Always opens on This PC, where a pending folder is added (it only comes from another page).
    var section by remember { mutableStateOf(0) }
    val store = remember(folderStore) { folderStore ?: LocalFolderStore() }
    if (section == 0) SideEffect { registerBack(null) }
    DisposableEffect(Unit) { onDispose { registerBack(null) } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageTitle("Files and drives", "Add the places your videos are kept")
        SkyChipBar(listOf("This PC", "Network shares"), section, { section = it })
        if (section == 0) LocalSources(library, store, pendingFolder, onPendingTaken, delete)
        else if (drives != null) {
            val smb = connector ?: remember { SmbConnector() }
            NetworkSources(library, onPlay, onRename, registerBack, delete, onHistoryChanged, drives, smb, nowPlaying, foundOnThisPc, background)
        }
    }
}

/** The folder chooser of "Add folder": a folder on this PC, or null when the person cancels. */
internal fun chooseVideoFolder(): File? {
    val chooser = JFileChooser().apply {
        dialogTitle = "Add a SkyWing video folder"
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

@Composable
private fun StatusLine(text: String) {
    val theme = LocalSkyTheme.current
    Text(text, color = theme.muted, style = MaterialTheme.typography.bodySmall)
}

/** The menu of a folder on this PC in Files and drives. A whole drive has no Delete. */
internal fun localFolderMenu(folder: String, onRemove: () -> Unit, onDelete: (() -> Unit)?): List<MenuAction> = listOfNotNull(
    MenuAction("Show in File Explorer", SkyIcon.Folder) { showInExplorer(File(folder), select = false) },
    MenuAction("Remove from SkyWing", SkyIcon.Close, action = onRemove),
    if (onDelete == null || isWholeDrive(File(folder))) null
    else MenuAction("Delete folder…", SkyIcon.Delete, dividerBefore = true, action = onDelete),
)

/** The menu of a folder or a video in a network share's list. */
internal fun shareEntryMenu(directory: Boolean, onOpen: () -> Unit, onRename: () -> Unit, onDelete: (() -> Unit)?): List<MenuAction> = listOfNotNull(
    if (directory) MenuAction("Open", SkyIcon.Folder, shortcut = "Enter", action = onOpen)
    else MenuAction("Play", SkyIcon.Play, shortcut = "Enter", action = onOpen),
    if (directory) null else MenuAction("Rename file…", SkyIcon.Edit, shortcut = "F2", action = onRename),
    onDelete?.let { MenuAction(if (directory) "Delete folder…" else "Delete…", SkyIcon.Delete, shortcut = "Del", dividerBefore = true, action = it) },
)

/** Calls [action] when the right button is let go over it, as a card opens its menu. */
private fun Modifier.onRightClick(action: () -> Unit): Modifier = pointerInput(action) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Press || !event.buttons.isSecondaryPressed) continue
            while (true) {
                val next = awaitPointerEvent()
                if (next.type == PointerEventType.Release || !next.buttons.isSecondaryPressed) break
            }
            action()
        }
    }
}

/** A row of Files and drives; with a [menu], a ⋮ button ([menuName]) and a right click open it. */
@Composable
private fun SourceRow(
    icon: SkyIcon, title: String, detail: String? = null,
    menu: List<MenuAction> = emptyList(), menuName: String = "",
    trailing: @Composable () -> Unit = {},
) {
    val theme = LocalSkyTheme.current
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().then(if (menu.isEmpty()) Modifier else Modifier.onRightClick { open = true })
            .skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SkyIconView(icon, theme.accent)
        Column(Modifier.weight(1f)) {
            Text(title, color = theme.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = theme.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
        if (menu.isNotEmpty()) Box {
            SkyIconButton(SkyIcon.MoreVert, menuName, { open = true })
            SkyMenu(open, { open = false }, menu)
        }
    }
}

@Composable
private fun LocalSources(library: LibraryModel, store: LocalFolderStore, pendingFolder: String?, onPendingTaken: () -> Unit,
    delete: (suspend (List<File>) -> Unit)?) {
    val scope = rememberCoroutineScope()
    // Null until the saved folders are read, off the screen thread (B8).
    var saved by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(store) {
        val loaded = withContext(Dispatchers.IO) { runCatching { store.load() }.getOrDefault(emptyList()) }
        // A folder added meanwhile was added to what the store holds, so that list wins.
        if (saved == null) saved = loaded
    }
    val folders = saved.orEmpty()
    var message by remember { mutableStateOf("Choose folders on this PC. SkyWing only scans the folders you add.") }
    var scanning by remember { mutableStateOf(false) }
    // The added folder Delete folder… asks about.
    var deleting by remember { mutableStateOf<String?>(null) }

    fun scan(paths: List<String>) {
        if (scanning) return
        scanning = true
        message = "Scanning your folders…"
        scope.launch {
            try {
                val result = LocalVideoScanner.scan(paths)
                withContext(Dispatchers.IO) { library.store.replaceSource("PC", "PC", "This PC", result.files) }
                library.changed()
                message = buildString {
                    append(result.files.size).append(" videos found")
                    if (result.unavailableFolders > 0) append("; ").append(result.unavailableFolders).append(" folder(s) unavailable")
                    if (result.truncated) append("; showing the first 20,000")
                }
            } catch (error: Exception) {
                message = error.message ?: "Folder scan failed"
            } finally {
                scanning = false
            }
        }
    }

    fun addFolder(path: String) {
        try {
            val added = store.add(path)
            saved = added
            scan(added)
        } catch (error: Exception) {
            message = error.message ?: "Could not add folder"
        }
    }

    // A folder chosen on Home or Videos: added and scanned as if it was chosen here.
    LaunchedEffect(pendingFolder) {
        if (pendingFolder == null) return@LaunchedEffect
        addFolder(pendingFolder)
        onPendingTaken()
    }

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(end = 14.dp).fingerScroll(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkyButton("Add folder", { chooseVideoFolder()?.let { addFolder(it.absolutePath) } }, enabled = !scanning, icon = SkyIcon.Add)
            SkyButton("Scan again", { scan(folders) }, enabled = !scanning && folders.isNotEmpty(), primary = false, icon = SkyIcon.Refresh)
        }
        StatusLine(message)
        if (saved?.isEmpty() == true) {
            EmptyNote("No folders added yet.")
        }
        folders.forEach { folder ->
            val name = File(folder).name.ifBlank { folder }
            fun remove() {
                if (scanning) return
                try {
                    val left = store.remove(folder)
                    saved = left
                    if (left.isEmpty()) {
                        scope.launch {
                            withContext(Dispatchers.IO) { library.store.replaceSource("PC", "PC", "This PC", emptyList()) }
                            library.changed()
                        }
                        message = "No folders selected."
                    } else scan(left)
                } catch (error: Exception) {
                    message = error.message ?: "Could not remove folder"
                }
            }
            // While a scan runs, nothing is taken away (the scan would put it back).
            val menu = localFolderMenu(folder, ::remove, delete?.let { { if (!scanning) deleting = folder } })
            SourceRow(SkyIcon.Computer, name, folder, menu, "Options for $name") {
                // Only SkyWing's list changes: a cross, not the bin of Delete folder….
                SkyIconButton(SkyIcon.Close, "Remove folder", ::remove, enabled = !scanning)
            }
        }
    }
    ColumnScrollbar(scroll, Modifier.align(Alignment.CenterEnd))
    }
    val doomed = deleting
    if (doomed != null && delete != null) {
        DeleteDialog(listOf(File(doomed)), { files ->
            delete(files)
            // The folder is gone with its videos (the delete took them out of the library): it leaves the list too.
            saved = withContext(Dispatchers.IO) { store.remove(doomed) }
            message = "Deleted ${File(doomed).name.ifBlank { doomed }}."
        }) { deleting = null }
    }
}

/**
 * Network shares (design 5.1): Add network drive, the saved drives (Open, Edit, Check connection, Remove), the letters
 * Windows maps that aren't saved drives yet (Found on this PC), and an opened drive's folders with Add/Update library.
 * Reading and writing the saved drives, adding, removing and checking all run off the screen thread.
 */
@Composable
private fun NetworkSources(library: LibraryModel, onPlay: (File, List<File>) -> Unit, onRename: (File) -> Unit,
    registerBack: (((() -> Boolean)?) -> Unit), delete: (suspend (List<File>) -> Unit)?, onHistoryChanged: () -> Unit,
    drives: DriveActions, connector: SmbConnector, nowPlaying: () -> File?, foundOnThisPc: () -> List<Pair<Char, String>>,
    background: CoroutineScope?) {
    val browser = remember { WindowsShareBrowser() }
    val scope = rememberCoroutineScope()
    val work = background ?: scope
    // Null until the saved drives are read, the library's never-saved drives made saved ones first (design 5.7).
    var profiles by remember { mutableStateOf<List<WindowsShareProfile>?>(null) }
    // Every letter Windows maps, read once; those that are saved drives are left out as the drives change.
    var mapped by remember { mutableStateOf(emptyList<Pair<Char, String>>()) }
    // The drive whose folders show, with the folder shown.
    var opened by remember { mutableStateOf<WindowsShareProfile?>(null) }
    var root by remember { mutableStateOf<Path?>(null) }
    var directory by remember { mutableStateOf<Path?>(null) }
    var listing by remember { mutableStateOf(WindowsShareBrowser.Listing(emptyList(), false)) }
    var message by remember { mutableStateOf(NETWORK_HINT) }
    var loading by remember { mutableStateOf(false) }
    // The change to the drives running now, whichever visit to the page started it (one at a time, for the app's life).
    val running by drives.running.collectAsState()
    val changes by drives.changes.collectAsState()
    val working = running != null
    var dialog by remember { mutableStateOf<AddDriveDialogState?>(null) }
    // The drive Remove asks about, with its videos in the library.
    var removing by remember { mutableStateOf<Pair<WindowsShareProfile, Int>?>(null) }
    // Each drive's line after Check connection or the reconnect at start (kept for the app's life), and the drives being
    // checked, by name in lower case.
    val statuses by drives.statuses.collectAsState()
    val checking = remember { mutableStateMapOf<String, Boolean>() }
    // The folder or video Delete asks about; the list reads the folder again once it is gone (library.revision).
    var deleting by remember { mutableStateOf<File?>(null) }

    // At page start the drives are read once with the library's never-saved drives adopted, then again whenever a
    // change to them ends, even one started on an earlier visit.
    var adopted by remember { mutableStateOf(false) }
    LaunchedEffect(drives, changes) {
        val now = withContext(Dispatchers.IO) {
            runCatching { if (adopted) drives.profiles.load() else drives.profiles.adoptLibraryDrives(library.store.load()) }
                .recoverCatching { drives.profiles.load() }.getOrNull()
        } ?: profiles.orEmpty()
        adopted = true
        profiles = now
        // A removed drive's folders close; a renamed one keeps its folders under its new name.
        val shown = opened
        if (shown != null) {
            val still = now.firstOrNull { it.primaryAddress.equals(shown.primaryAddress, ignoreCase = true) }
            if (still == null) {
                opened = null
                root = null
                directory = null
            } else opened = still
        }
        drives.keepStatuses(now.map { it.name })
    }
    LaunchedEffect(drives) {
        mapped = withContext(Dispatchers.IO) { runCatching(foundOnThisPc).getOrDefault(emptyList()) }
    }

    fun load(share: Path, folder: Path) {
        if (loading) return
        loading = true
        message = "Opening network folder…"
        scope.launch {
            try {
                val result = browser.list(share, folder)
                root = share
                directory = folder
                listing = result
                message = if (result.truncated) "Showing the first 500 items." else result.entries.size.toString() + " items"
            } catch (error: Exception) {
                message = error.message ?: "Cannot open network folder"
            } finally {
                loading = false
            }
        }
    }

    SideEffect {
        registerBack {
            val share = root
            val folder = directory
            if (loading || share == null || folder == null) false
            else {
                if (folder == share) {
                    opened = null
                    root = null
                    directory = null
                } else {
                    load(share, folder.parent?.takeIf { it.startsWith(share) } ?: share)
                }
                true
            }
        }
    }

    LaunchedEffect(library.revision) {
        val share = root
        val folder = directory
        if (share != null && folder != null && !loading) load(share, folder)
    }

    // Open asks to sign in again through the dialog, which is set up further down (showDialog).
    var signInAgain: (WindowsShareProfile) -> Unit = {}

    /**
     * Opens the saved [drive]. When its server does not answer on the SMB port, its other addresses are tried (for
     * example 192.0.2.249 when 192.0.2.250 is down) and the one that answered is remembered. The library keeps the
     * main address either way, like Other addresses on Android. A drive that signs in with a username and password and
     * that SkyWing isn't signed in to signs in first, with what Windows remembers; when that sign-in is wrong or
     * missing, the dialog opens at Sign in for it instead (design 5.3, R15).
     */
    fun open(drive: WindowsShareProfile) {
        if (loading) return
        val main = drive.primaryAddress.trim().trimEnd('\\', '/')
        val host = ShareHosts.hostOf(main)
        loading = true
        message = "Opening network share…"
        scope.launch {
            try {
                requireNotNull(host) { "Enter a network path such as \\\\server\\share" }
                val answered = withContext(Dispatchers.IO) { ShareHosts.resolve(host) }
                if (answered != null && withContext(Dispatchers.IO) { Reconnect.needsSignInToOpen(drive, answered, connector) }) {
                    message = "Sign in to ${drive.name} again."
                    signInAgain(drive)
                    return@launch
                }
                val answering = answered ?: host
                val share = browser.shareRoot(ShareHosts.withHost(main, answering))
                val result = browser.list(share, share)
                opened = drive
                root = share
                directory = share
                listing = result
                message = when {
                    !answering.equals(host, ignoreCase = true) -> "Connected using the other address $answering."
                    result.truncated -> "Connected. Showing the first 500 items."
                    else -> "Connected. " + result.entries.size + " items."
                }
                library.changed()
            } catch (error: Exception) {
                message = (error.message ?: "Cannot open network share") +
                    if (host == null || ShareHosts.othersOf(host).isEmpty()) "" else " (the other addresses did not answer either)"
            } finally {
                loading = false
            }
        }
    }

    fun closeDrive() {
        opened = null
        root = null
        directory = null
    }

    /**
     * Runs an add, replace, remove or edit on [work], so leaving the page doesn't stop it half-way; its answer is the
     * page's message (DriveActions refuses one while another runs). Afterwards the library and the history are read
     * again; the drives are read again when [DriveActions.changes] goes up.
     */
    fun act(action: suspend () -> String) {
        work.launch {
            try {
                message = action()
            } finally {
                library.changed()
                onHistoryChanged()
            }
        }
    }

    /** Adds, or replaces with, what the dialog handed over; the password in it is cleared once used, whatever happens. */
    fun add(request: AddDriveRequest) = act {
        try {
            drives.add(request.drive, request.signIn, request.replacing, nowPlaying())
        } finally {
            request.signIn?.second?.fill('\u0000')
        }
    }

    fun save(old: WindowsShareProfile, request: AddDriveRequest) = act {
        try {
            drives.edit(old, request)
        } finally {
            request.signIn?.second?.fill('\u0000')
        }
    }

    /**
     * Opens the Add network drive dialog: at Where for a new drive, at Choose share for a letter Windows maps ([address]
     * its share, Windows sign-in), or at Sign in to edit a drive. Replace's choices are counted off the screen thread.
     */
    fun showDialog(startAt: AddStep = AddStep.WHERE, editing: WindowsShareProfile? = null, address: String = "", signIn: SignInKind? = null) {
        val saved = profiles ?: return
        if (working || dialog != null) return
        val entries = library.all
        scope.launch {
            val choices = if (editing != null) emptyList() else withContext(Dispatchers.Default) { driveChoices(saved, entries) }
            fun named(name: String) = saved.firstOrNull { it.name.equals(name, ignoreCase = true) }
            dialog = AddDriveDialogState(
                scope, connector, saved, choices,
                onAdd = { request ->
                    dialog = null
                    if (editing == null) add(request) else save(editing, request)
                },
                onOpen = { name ->
                    dialog = null
                    named(name)?.let(::open)
                },
                onEdit = { name ->
                    dialog = null
                    named(name)?.let { showDialog(AddStep.SIGN_IN, editing = it) }
                },
                startAt = startAt,
                editing = editing,
                address = editing?.primaryAddress ?: address,
                signIn = signIn ?: editing?.signIn ?: SignInKind.PASSWORD,
                othersOf = ShareHosts::othersOf,
            )
        }
    }
    signInAgain = { showDialog(AddStep.SIGN_IN, editing = it) }

    /** Remove asks first, with the videos it would forget (counted off the screen thread). */
    fun askRemove(drive: WindowsShareProfile) {
        val saved = profiles ?: return
        if (working) return
        val entries = library.all
        scope.launch {
            removing = drive to withContext(Dispatchers.Default) { videosToForget(drive, saved, entries) }
        }
    }

    fun check(drive: WindowsShareProfile) {
        val key = drive.name.lowercase()
        if (checking[key] == true) return
        checking[key] = true
        scope.launch {
            try {
                checkDrive(drive, connector)?.let { status ->
                    drives.showStatus(drive.name, status)
                    // A wrong or missing sign-in also opens the dialog at Sign in, as Open does (design 5.3).
                    if (status.needsSignIn) signInAgain(drive)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                message = error.message ?: "SkyWing couldn't check ${drive.name}."
            } finally {
                checking.remove(key)
            }
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val share = root
        val folder = directory
        if (share == null || folder == null) {
            SkyButton(ADD_DRIVE, { showDialog() }, enabled = !working && profiles != null, icon = SkyIcon.Add)
            Text(running ?: message, color = LocalSkyTheme.current.muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            val saved = profiles
            val found = if (saved == null) emptyList() else DriveLetters.unsaved(mapped, saved, ShareHosts::othersOf)
            val scroll = rememberScrollState()
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Column(Modifier.fillMaxSize().padding(end = 14.dp).fingerScroll(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel("Saved drives")
                    if (saved?.isEmpty() == true) StatusLine("No network drives yet. Add one, or one Windows already has below.")
                    saved.orEmpty().forEach { drive ->
                        val key = drive.name.lowercase()
                        SavedDriveRow(
                            drive, statuses[key], checking[key] == true, enabled = !working && !loading,
                            onOpen = { open(drive) },
                            onEdit = { showDialog(AddStep.SIGN_IN, editing = drive) },
                            onCheck = { check(drive) },
                            onRemove = { askRemove(drive) },
                        )
                    }
                    if (found.isNotEmpty()) {
                        SectionLabel("Found on this PC", Modifier.padding(top = 8.dp))
                        found.forEach { (letter, mappedShare) ->
                            FoundDriveRow(letter, mappedShare, enabled = !working) {
                                showDialog(AddStep.CHOOSE_SHARE, address = mappedShare, signIn = SignInKind.WINDOWS)
                            }
                        }
                    }
                }
                ColumnScrollbar(scroll, Modifier.align(Alignment.CenterEnd))
            }
        }
        if (share != null && folder != null) {
            StatusLine(running ?: message)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // In a folder: up one folder; at the drive's top: back to the drives.
                SkyIconButton(SkyIcon.Back, if (folder == share) "Back to network drives" else "Up one folder", {
                    val parent = folder.parent
                    if (folder == share) closeDrive()
                    else if (parent != null && parent.startsWith(share)) load(share, parent)
                }, enabled = !loading)
                SkyIconButton(SkyIcon.Refresh, "Refresh", { load(share, folder) }, enabled = !loading)
                PageTitle(folder.toString(), null, Modifier.weight(1f))
                val drive = opened
                val driveRoot = drive?.let { rootOf(it.primaryAddress) }
                val inLibrary = driveRoot != null && library.shareRoots.any { it.equals(driveRoot, ignoreCase = true) }
                SkyButton(if (inLibrary) "Update library" else "Add to library", {
                    if (drive != null && driveRoot != null) {
                        loading = true
                        scope.launch {
                            try {
                                // The whole share, saved under the main address whichever address answered (design 5.2);
                                // refused while another change to the drives runs.
                                val problem = drives.update(driveRoot, drive.name)
                                library.changed()
                                message = problem ?: withContext(Dispatchers.IO) {
                                    val videos = library.store.load().count { it.sourceType == "SMB" && DrivePaths.isUnder(it.path, driveRoot) }
                                    "Added $videos videos from this share."
                                }
                            } finally {
                                loading = false
                            }
                        }
                    }
                }, enabled = !loading && !working && drive != null, icon = SkyIcon.VideoLibrary)
            }
            val listState = rememberLazyListState()
            Box(Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().padding(end = 14.dp).fingerScroll(listState), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(listing.entries, key = { it.file.absolutePath }) { entry ->
                    fun open() {
                        if (loading) return
                        if (entry.directory) load(share, entry.file.toPath())
                        else onPlay(entry.file, listing.entries.filter { !it.directory }.map { it.file })
                    }
                    var menuOpen by remember { mutableStateOf(false) }
                    val options = { shareEntryMenu(entry.directory, ::open, { onRename(entry.file) }, delete?.let { { deleting = entry.file } }) }
                    Box {
                        Row(
                            Modifier.fillMaxWidth().cardKeys(options) { menuOpen = true }.skyPanel(RoundedCornerShape(SkyRadius.card))
                                .skyClickable(::open, onLongClick = { if (!loading) menuOpen = true })
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val theme = LocalSkyTheme.current
                            SkyIconView(if (entry.directory) SkyIcon.Folder else SkyIcon.Play, theme.accent)
                            Text(entry.file.name, color = theme.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!entry.directory) SkyIconButton(SkyIcon.Edit, "Rename video", { onRename(entry.file) }, enabled = !loading)
                        }
                        SkyMenu(menuOpen, { menuOpen = false }, if (menuOpen) options() else emptyList())
                    }
                }
            }
            ListScrollbar(listState, Modifier.align(Alignment.CenterEnd))
            }
        }
    }
    val doomed = deleting
    if (doomed != null && delete != null) DeleteDialog(listOf(doomed), delete) { deleting = null }
    // Closing the dialog stops its work and drops its state; Cancel leaves nothing behind.
    dialog?.let { state -> AddNetworkDriveDialog(state) { dialog = null } }
    removing?.let { (drive, videos) ->
        val (title, text) = removeConfirm(drive.name, videos)
        DriveConfirmDialog(title, text, "Remove", onConfirm = {
            removing = null
            act { drives.remove(drive.name, nowPlaying()) }
        }, onCancel = { removing = null })
    }
}

private const val ADD_DRIVE = "Add network drive"
private const val NETWORK_HINT = "Add a network drive, or one Windows already has on this PC."
