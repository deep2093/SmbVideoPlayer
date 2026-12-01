package com.skywing.desktop

import com.skywing.desktop.ui.theme.SkyRadius
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Path
import javax.swing.JFileChooser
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
    /** Updates one network share of the library (a source id) after it moved or was joined (M4 item 5). */
    updateShare: (String) -> Unit = {},
    /** Reads history and watched marks again, after a join carried a copy's over (M4 item 5). */
    onHistoryChanged: () -> Unit = {},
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
        else NetworkSources(library, onPlay, onRename, registerBack, delete, updateShare, onHistoryChanged)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkSources(library: LibraryModel, onPlay: (File, List<File>) -> Unit, onRename: (File) -> Unit,
    registerBack: (((() -> Boolean)?) -> Unit), delete: (suspend (List<File>) -> Unit)?, updateShare: (String) -> Unit,
    onHistoryChanged: () -> Unit) {
    val browser = remember { WindowsShareBrowser() }
    val profileStore = remember { WindowsShareProfileStore() }
    val moveActions = remember { ShareMoveActions(index = library.store, profiles = profileStore) }
    val scope = rememberCoroutineScope()
    var profileName by remember { mutableStateOf("") }
    var primaryAddress by remember { mutableStateOf("") }
    var alternateAddress by remember { mutableStateOf("") }
    var profiles by remember { mutableStateOf(runCatching { profileStore.load() }.getOrDefault(emptyList())) }
    var root by remember { mutableStateOf<Path?>(null) }
    var directory by remember { mutableStateOf<Path?>(null) }
    var listing by remember { mutableStateOf(WindowsShareBrowser.Listing(emptyList(), false)) }
    var message by remember { mutableStateOf("Enter a network share. SkyWing uses your Windows sign-in.") }
    var loading by remember { mutableStateOf(false) }
    var indexedCount by remember { mutableStateOf<Int?>(null) }
    // The share as the library keeps it (main address), even when it was opened through another address.
    var mainRoot by remember { mutableStateOf<String?>(null) }
    // The folder or video Delete asks about; the list reads the folder again once it is gone (library.revision).
    var deleting by remember { mutableStateOf<File?>(null) }
    // The offer or join being asked about (M4 item 5), the opened share it is about, and the saved share being moved.
    var asking by remember { mutableStateOf<OpenedShare?>(null) }
    var askingRoot by remember { mutableStateOf("") }
    var changing by remember { mutableStateOf<WindowsShareProfile?>(null) }

    /** Lists a folder through [answering], the address of its server that answered. */
    fun listerAt(answering: String): (String) -> List<Listed>? = { folder -> ShareMatch.listFolder(ShareHosts.withHost(folder, answering)) }

    /** The library source of the share filed under [key], or null when none of its videos are in the library. */
    fun sourceOf(key: String, index: List<WindowsMediaEntry>): String? = index.firstOrNull {
        it.sourceType == "SMB" && LibrarySync.shareRootOf(it.path)?.equals(key.trim().trimEnd('\\', '/'), ignoreCase = true) == true
    }?.sourceId

    /** After a move or a join: the saved shares, the library and an update of [source] (the moved share). */
    fun afterMove(source: String?, done: String) {
        profiles = runCatching { profileStore.load() }.getOrDefault(profiles)
        message = done
        library.changed()
        onHistoryChanged()
        source?.let(updateShare)
    }

    /** Runs a move or a join of the share filed under [key] off the screen thread, then [afterMove]. */
    fun answer(key: String, done: String, work: () -> String?) {
        scope.launch {
            val source = sourceOf(key, withContext(Dispatchers.IO) { library.store.load() })
            val problem = try {
                withContext(Dispatchers.IO) { work() }
            } catch (error: Exception) {
                error.message ?: "Couldn't change where the share lives."
            }
            if (problem != null) message = problem else afterMove(source, done)
        }
    }

    fun decline(key: String, root: String) {
        scope.launch { withContext(Dispatchers.IO) { moveActions.decline(key, root) } }
    }

    /**
     * After Open share: whether [opened] is a library share's drive at a new place, a copy of one, or a join to finish
     * (spec 5.5, 5.5a). Once per share per session, in the background; listed through [answering].
     */
    fun checkOpened(opened: String, answering: String) {
        if (!offeredRoots.add(opened.lowercase())) return
        scope.launch {
            val index = withContext(Dispatchers.IO) { library.store.load() }
            val found = try {
                withContext(Dispatchers.IO) { ShareOffers.opened(opened, index, listerAt(answering)) }
            } catch (error: Exception) {
                // The share is open either way; only the offer is missed.
                System.err.println("The moved-drive check failed: " + error.javaClass.simpleName)
                OpenedShare.Nothing
            }
            when (found) {
                is OpenedShare.Offer, is OpenedShare.Join -> {
                    asking = found
                    askingRoot = opened
                }
                is OpenedShare.FinishJoin -> answer(found.key, "Finished joining " + found.name + ".") {
                    moveActions.join(found.key, found.name, opened, found.copySourceId)
                }
                else -> Unit
            }
        }
    }

    /** Check in Change address: reaches [typed], then looks for a sample of [name]'s videos (filed under [key]) there. */
    suspend fun checkPlace(name: String, key: String, typed: String): PlaceCheck = withContext(Dispatchers.IO) {
        val place = typed.trim().trimEnd('\\', '/')
        fun unreached(line: String) = PlaceCheck(line, reached = false, clears = false)
        try {
            ShareMoves.refusal(key, place)?.let { return@withContext unreached(it) }
            browser.shareRoot(place)
            val host = ShareHosts.hostOf(place) ?: return@withContext unreached("Enter a network path such as \\\\server\\share")
            val answering = ShareHosts.resolve(host)
                ?: return@withContext unreached("$host didn't answer. Check that it's switched on and on the same network as this PC.")
            if (ShareMatch.listFolder(ShareHosts.withHost(place, answering)) == null) return@withContext unreached("Can't open $place.")
            ShareOffers.placeCheck(name, key, place, library.store.load(), listerAt(answering))
        } catch (error: Exception) {
            unreached(error.message ?: "Can't check $place.")
        }
    }

    /** Save in Change address: joins when [typed] is another library share's root (its copy), else moves. */
    suspend fun savePlace(profile: WindowsShareProfile, key: String, typed: String): String? {
        val place = typed.trim().trimEnd('\\', '/')
        return try {
            val index = withContext(Dispatchers.IO) { library.store.load() }
            val source = sourceOf(key, index)
            // The same share Check named ("Save joins them").
            val copy = ShareOffers.copyAt(place, key, index)
            val problem = withContext(Dispatchers.IO) {
                if (copy != null) moveActions.join(key, profile.name, place, copy.first) else moveActions.move(key, place, profile.name)
            }
            if (problem == null) afterMove(source, profile.name + " now lives at " + place + ".")
            problem
        } catch (error: Exception) {
            error.message ?: "Couldn't save the new place."
        }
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

    /**
     * Opens [main] (\\server\share). When its server does not answer on the SMB port, the [others] addresses are
     * tried (for example 192.0.2.249 when 192.0.2.250 is down) and the one that answered is remembered. The
     * library keeps the main address either way, like Other addresses on Android.
     */
    fun connect(main: String, others: String) {
        val clean = main.trim().trimEnd('\\', '/')
        if (clean.isEmpty()) {
            message = "Enter a network path."
            return
        }
        if (loading) return
        // A new drive at a moved share's old address would be filed under the moved share (spec 5.7).
        ShareOffers.refusal(clean, library.all)?.let {
            message = it
            return
        }
        loading = true
        message = "Opening network share…"
        scope.launch {
            try {
                browser.shareRoot(clean)
                val host = requireNotNull(ShareHosts.hostOf(clean)) { "Enter a network path such as \\\\server\\share" }
                ShareHosts.register(clean, others)
                val answering = withContext(Dispatchers.IO) { ShareHosts.resolve(host) } ?: host
                val share = browser.shareRoot(ShareHosts.withHost(clean, answering))
                val result = browser.list(share, share)
                root = share
                directory = share
                mainRoot = clean
                listing = result
                message = when {
                    !answering.equals(host, ignoreCase = true) -> "Connected using the other address $answering."
                    result.truncated -> "Connected. Showing the first 500 items."
                    else -> "Connected. " + result.entries.size + " items."
                }
                library.changed()
                checkOpened(clean, answering)
            } catch (error: Exception) {
                message = (error.message ?: "Cannot open network share") +
                    if (ShareHosts.parse(others).isEmpty()) "" else " (the other addresses did not answer either)"
            } finally {
                loading = false
            }
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            SkyField(profileName, { profileName = it }, "Name (for example Home server)", Modifier.width(220.dp))
            SkyField(primaryAddress, { primaryAddress = it }, "\\\\server\\share", Modifier.weight(1f))
            SkyField(alternateAddress, { alternateAddress = it }, "Other addresses, e.g. 192.0.2.249", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkyButton("Open share", { connect(primaryAddress, alternateAddress) }, enabled = !loading, icon = SkyIcon.Cloud)
            SkyButton("Save", {
                try {
                    profiles = profileStore.save(WindowsShareProfile(profileName.trim(), primaryAddress.trim(), alternateAddress.trim()))
                    ShareHosts.register(primaryAddress, alternateAddress)
                    message = "Share saved."
                } catch (error: Exception) {
                    message = error.message ?: "Could not save the share"
                }
            }, enabled = !loading, primary = false)
        }
        StatusLine(message)
        if (profiles.isNotEmpty()) {
            // Wraps onto more lines instead of running off the side.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                profiles.forEach { profile ->
                    SkyChip(profile.name, false, {
                        profileName = profile.name
                        primaryAddress = profile.primaryAddress
                        alternateAddress = profile.alternateAddress
                        connect(profile.primaryAddress, profile.alternateAddress)
                    }, icon = SkyIcon.Cloud)
                    SkyIconButton(SkyIcon.Edit, "Change address of " + profile.name, { changing = profile },
                        box = 30.dp, glyph = 16.dp, enabled = !loading)
                    SkyIconButton(SkyIcon.Close, "Remove " + profile.name, {
                        try {
                            profiles = profileStore.delete(profile.name)
                            message = "Share removed."
                        } catch (error: Exception) {
                            message = error.message ?: "Could not remove the share"
                        }
                    }, box = 30.dp, glyph = 16.dp, enabled = !loading)
                }
            }
        }
        val share = root
        val folder = directory
        if (share != null && folder != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SkyIconButton(SkyIcon.Back, "Up one folder", {
                    val parent = folder.parent
                    if (parent != null && parent.startsWith(share)) load(share, parent)
                }, enabled = !loading && folder != share)
                SkyIconButton(SkyIcon.Refresh, "Refresh", { load(share, folder) }, enabled = !loading)
                PageTitle(folder.toString(), null, Modifier.weight(1f))
                SkyButton(if (indexedCount == null) "Add to library" else "Update library", {
                    loading = true
                    message = "Adding this share to your library…"
                    scope.launch {
                        try {
                            val sourceName = profileName.ifBlank { mainRoot ?: share.toString() }
                            // A library share's drive at a new place is offered instead of added twice (spec 5.5).
                            val opened = mainRoot ?: share.toString()
                            val answering = ShareHosts.hostOf(share.toString()).orEmpty()
                            val index = withContext(Dispatchers.IO) { library.store.load() }
                            when (val first = withContext(Dispatchers.IO) { ShareOffers.beforeAdd(opened, sourceName, index, listerAt(answering)) }) {
                                is OpenedShare.Refuse -> {
                                    message = first.message
                                    return@launch
                                }
                                is OpenedShare.Offer, is OpenedShare.Join -> {
                                    asking = first
                                    askingRoot = opened
                                    message = "This share looks like one already in your library."
                                    return@launch
                                }
                                else -> Unit
                            }
                            val result = browser.scan(share, share)
                            val sourceId = "SMB:" + sourceName.trim().lowercase()
                            // Saved under the main address, so the library stays the same whichever address answered.
                            withContext(Dispatchers.IO) { library.store.replaceSource(sourceId, "SMB", sourceName, result.files, ShareHosts::canonical) }
                            indexedCount = result.files.size
                            library.changed()
                            message = if (result.truncated) "Added the first 20,000 videos from this share." else "Added " + result.files.size + " videos from this share."
                        } catch (error: Exception) {
                            message = error.message ?: "Could not scan this share"
                        } finally {
                            loading = false
                        }
                    }
                }, enabled = !loading, icon = SkyIcon.VideoLibrary)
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
    val askedRoot = askingRoot
    when (val ask = asking) {
        is OpenedShare.Offer -> MoveOfferDialog(ask, ShareMoves.placeOf(ask.key), askedRoot, onUse = {
            asking = null
            answer(ask.key, ask.name + " now lives at " + askedRoot + ".") { moveActions.move(ask.key, askedRoot, ask.name) }
        }, onApart = {
            asking = null
            decline(ask.key, askedRoot)
        })
        is OpenedShare.Join -> JoinDialog(ask, askedRoot, onJoin = {
            asking = null
            answer(ask.key, "Joined " + ask.copyName + " to " + ask.name + ".") { moveActions.join(ask.key, ask.name, askedRoot, ask.copySourceId) }
        }, onApart = {
            asking = null
            decline(ask.key, askedRoot)
        })
        else -> Unit
    }
    changing?.let { profile ->
        val current = profile.primaryAddress.trim().trimEnd('\\', '/')
        val key = ShareMoves.keyOfPlace(current) ?: current
        ChangeAddressDialog(profile.name, current, profile.alternateAddress,
            onCheck = { typed -> checkPlace(profile.name, key, typed) },
            onSave = { typed -> savePlace(profile, key, typed) },
            onClose = { changing = null })
    }
}

/** The shares already checked for a moved drive after Open share, once each while SkyWing runs (spec 5.5). */
private val offeredRoots: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
