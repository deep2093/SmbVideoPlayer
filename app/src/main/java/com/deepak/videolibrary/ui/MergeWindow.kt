package com.deepak.videolibrary.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.data.countLabel
import com.deepak.videolibrary.smb.SmbErrors
import kotlinx.coroutines.CancellationException

/*
 * "Merge into…" for what is ticked in Files and Videos (owner, 2026-12-17). It asks which section of Folders, then which
 * folder, then which folder inside that one. In Virtual and Custom folders the files stay where they are on the drive;
 * an Original folder is a real one, so there the files themselves move or are copied.
 * It is made of the review windows' parts (ReviewParts.kt), so it follows every theme, by day and by night.
 */

// The sections, as everywhere in Folders (see FolderSections).
private const val CUSTOM = 0
private const val VIRTUAL = 1
private const val ORIGINAL = 2

private const val NEEDS_DRIVE = "Needs the drive: at home, or away with Remote access on"

/** More folders than this in one list, and it gets a search field. */
private const val SEARCH_FROM = 12

/** A folder you made, in Virtual or Custom folders. [nameFolders] finds the ones made from the file names inside it. */
private class MadeFolder(
    val id: String,
    val name: String,
    val parentId: String?,
    val empty: Boolean,
    val content: Any,
    val nameFolders: suspend () -> List<String>,
)

@Composable
internal fun MergeWindow(vm: LibraryViewModel, onClose: () -> Unit) {
    var section by remember { mutableStateOf<Int?>(null) }
    // The folders gone into, the outermost first: ids of folders you made, or paths on the drive.
    var inside by remember { mutableStateOf(emptyList<String>()) }
    val sets by vm.virtualSets.collectAsStateWithLifecycle()
    val owns by vm.ownFolders.collectAsStateWithLifecycle()
    val made = remember(section, sets, owns) {
        when (section) {
            VIRTUAL -> sets.map { set -> MadeFolder(set.id, set.name, set.parentId, set.isEmpty, set) { vm.virtualNameFolders(set) } }
            CUSTOM -> owns.map { own -> MadeFolder(own.id, own.name, own.parentId, own.isEmpty, own) { vm.customNameFolders(own) } }
            else -> emptyList()
        }
    }
    val picked = vm.mergeSelection()
    val them = if (picked.folders.size + picked.files.size == 1) "it" else "them"
    val here = inside.lastOrNull()
    fun nameOf(folder: String) = if (section == ORIGINAL) vm.originalDisplayName(folder) else made.firstOrNull { it.id == folder }?.name.orEmpty()
    val back: (() -> Unit)? = if (section == null) null else ({ if (inside.isEmpty()) section = null else inside = inside.dropLast(1) })
    val at = section
    ReviewWindow(
        title = when {
            at == null -> "Where do you want $them?"
            here == null -> vm.sectionName(at)
            else -> nameOf(here)
        },
        intro = when {
            at == null -> "${countLabel(picked)} selected"
            here != null -> (listOf(vm.sectionName(at)) + inside.map(::nameOf)).joinToString(" › ")
            at == CUSTOM -> "Pick a folder you made, or make a new one"
            at == VIRTUAL -> "Pick a folder, or make a new one"
            else -> "Pick a folder on your drive"
        },
        onClose = onClose,
        maxWidth = 560.dp,
        category = ReviewCategory.FOLDERS,
        onBack = back,
    ) {
        if (back != null) BackHandler(onBack = back)
        when (at) {
            null -> Sections(vm) { section = it }
            ORIGINAL -> DriveFolders(vm, here, taken = picked.folders, onOpen = { inside = inside + it }, onClose = onClose)
            else -> MadeFolders(
                made, here, them, swatch = at,
                onOpen = { inside = inside + it },
                onPut = { id, group ->
                    if (at == VIRTUAL) vm.mergeIntoVirtual(id, group) else vm.mergeIntoCustom(id, group)
                    onClose()
                },
                onNew = { name ->
                    vm.mergeIntoNewFolder(at, name, here)
                    onClose()
                },
            )
        }
    }
}

/** Whether files on the drive can be moved now; the window follows it when the connection changes while it is open. */
@Composable
private fun driveInReach(vm: LibraryViewModel): Boolean {
    val connection by vm.serverConnection.collectAsStateWithLifecycle()
    return remember(connection) { vm.fileActionsShown() }
}

/** The first question: the sections Folders shows, in its order and under the names you gave them. */
@Composable
private fun Sections(vm: LibraryViewModel, onPick: (Int) -> Unit) {
    val driveInReach = driveInReach(vm)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (section in vm.folderSections) {
            MergeRow(
                vm.sectionName(section),
                note = when {
                    section != ORIGINAL -> "The files stay where they are"
                    driveInReach -> "Real folders: the files move or copy on your drive"
                    else -> NEEDS_DRIVE
                },
                swatch = section, opens = true, enabled = section != ORIGINAL || driveInReach,
            ) { onPick(section) }
        }
    }
}

/** The folders you made at the top of a section ([here] null), or the one gone into and the folders inside it. */
@Composable
private fun ColumnScope.MadeFolders(
    made: List<MadeFolder>,
    here: String?,
    them: String,
    swatch: Int,
    onOpen: (String) -> Unit,
    onPut: (id: String, group: String?) -> Unit,
    onNew: (String) -> Unit,
) {
    val open = made.firstOrNull { it.id == here }
    val folders = made.filter { it.parentId == here }
    // Empty again for each folder gone into, so the one before never lends it its names.
    var names by remember(open?.content) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(open?.content) { names = open?.nameFolders?.invoke().orEmpty() }
    var naming by remember { mutableStateOf(false) }
    var query by remember(here) { mutableStateOf("") }
    fun wanted(name: String) = name.contains(query.trim(), ignoreCase = true)
    if (folders.size + names.size > SEARCH_FROM) FolderLevelSearch(query) { query = it }
    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (open != null) {
            item("here") { MergeRow("Put $them in ${open.name}", swatch = swatch, primary = true) { onPut(open.id, null) } }
            item("or") { ReviewLabel("Or in a folder inside it") }
        }
        item("new") { MergeRow(if (open == null) "New folder" else "New folder inside", icon = Icons.Rounded.CreateNewFolder, swatch = swatch) { naming = true } }
        items(folders.filter { wanted(it.name) }, key = { "made:" + it.id }) { folder ->
            val nested = made.count { it.parentId == folder.id }
            val count by produceState<Int?>(null, folder.content, nested) { value = nested + folder.nameFolders().size }
            MergeRow(
                folder.name,
                note = when (val n = count) {
                    null -> "…"
                    0 -> if (folder.empty) "Empty" else "No folders inside"
                    1 -> "1 folder inside"
                    else -> "$n folders inside"
                },
                swatch = swatch, opens = count != 0,
            ) { if (count == 0) onPut(folder.id, null) else onOpen(folder.id) }
        }
        items(names.filter(::wanted), key = { "name:$it" }) { name -> MergeRow(name, swatch = swatch) { open?.let { onPut(it.id, name) } } }
    }
    if (naming) {
        RenameDialog(
            title = if (open == null) "New folder" else "New folder inside ${open.name}",
            current = "",
            hint = "Give it any name. Nothing on your drive changes.",
            onDismiss = { naming = false },
            confirm = "Create",
            onRename = onNew,
        )
    }
}

/** The drive folders you added to Original folders ([here] null), or the one gone into, with its own folders on the drive. */
@Composable
private fun ColumnScope.DriveFolders(vm: LibraryViewModel, here: String?, taken: List<String>, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val roots by vm.originalRoots.collectAsStateWithLifecycle()
    var folders by remember(here) { mutableStateOf<List<String>?>(null) }
    var error by remember(here) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(here, attempt) {
        if (here == null) return@LaunchedEffect
        error = null
        try {
            folders = vm.driveEntries(here, withFiles = false).map { "$here/${it.name}" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = SmbErrors.describe(e)
        }
    }
    // A folder can't go inside itself.
    val shown = (if (here == null) roots else folders.orEmpty()).filterNot { it in taken }
    if (here != null) {
        // Away, the list is the saved library's: good for looking, not for moving files.
        val driveInReach = driveInReach(vm)
        val ready = folders != null && driveInReach
        fun put(move: Boolean) {
            vm.mergeIntoOriginal(here, move)
            onClose()
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReviewButton("Move here", { put(move = true) }, Modifier.weight(1f), ReviewKind.PRIMARY, enabled = ready)
            ReviewButton("Copy here", { put(move = false) }, Modifier.weight(1f), enabled = ready)
        }
        Text(
            if (driveInReach) "This changes real files on your drive. A file with the same name is never overwritten." else NEEDS_DRIVE,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            ReviewButton("Try again", { attempt++ })
        }
        if (folders == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (shown.isNotEmpty()) ReviewLabel("Or in a folder inside it")
    } else if (shown.isEmpty()) {
        Text("No other folders are listed there yet. Add the drive folders you want on the ${vm.sectionName(ORIGINAL)} page first.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(shown, key = { it }) { path -> MergeRow(vm.originalDisplayName(path), swatch = ORIGINAL, opens = true) { onOpen(path) } }
    }
}

/** One place to choose: a symbol, its name with a [note] under it, and an arrow when it [opens] another list. */
@Composable
private fun MergeRow(
    title: String,
    note: String? = null,
    icon: ImageVector = Icons.Rounded.Folder,
    swatch: Int,
    opens: Boolean = false,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val theme = LocalLibraryTheme.current
    val studio = theme.studio != null
    val colors = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val shape = if (studio) MaterialTheme.shapes.medium else RoundedCornerShape(20.dp)
    val ink = if (primary) colors.onPrimary else colors.onSurface
    val panel = when {
        !primary -> Modifier.reviewPanel(swatch)
        theme.studio == StudioStyle.REDLINE -> Modifier.clip(shape).background(colors.primary).border(2.dp, theme.ink, shape)
        else -> Modifier.clip(shape).background(colors.primary)
    }
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f)
            .liquidPress(enabled && (if (studio) LocalStudioMotion.current else theme.liquid))
            .then(panel)
            .clickable(enabled = enabled, role = Role.Button) {
                if (studio && !opens) haptics.confirm() else haptics.tap()
                onClick()
            }
            .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val fill = theme.studioColor(swatch)
        Icon(
            icon, contentDescription = null,
            tint = when {
                primary -> ink
                studio -> studioInk(fill)
                else -> theme.accent
            },
            modifier = if (studio && !primary) Modifier.clip(MaterialTheme.shapes.small).background(fill).padding(6.dp).size(20.dp) else Modifier.size(26.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (opens) Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant)
    }
}
