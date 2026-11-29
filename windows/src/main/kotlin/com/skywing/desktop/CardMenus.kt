package com.skywing.desktop

import java.io.File

/** What the video menu needs to know about the video. */
internal data class VideoMenuState(
    /** Where the video stopped, when it is half watched. */
    val resumeAt: Double?,
    val watched: Boolean,
    val artworkOn: Boolean,
)

/** What each item of the video menu does. */
internal class VideoMenuActions(
    val play: () -> Unit,
    val playFromStart: () -> Unit,
    val setWatched: (Boolean) -> Unit,
    val changePicture: () -> Unit,
    val addToFolder: () -> Unit,
    val addToVirtual: () -> Unit,
    val rename: () -> Unit,
    val showInExplorer: () -> Unit,
    val details: () -> Unit,
    val select: () -> Unit,
    /** Delete… (Del): null where the page can't delete, and the item is left out. */
    val delete: (() -> Unit)? = null,
)

/**
 * The menu of a video card, made for a PC (canvas board 1): play, watched, Add to › / picture / rename, then File
 * Explorer / Details / Select, and Delete last in the danger colour. Resume comes first when it is half watched.
 */
internal fun videoMenu(state: VideoMenuState, actions: VideoMenuActions): List<MenuAction> = listOfNotNull(
    MenuAction(
        state.resumeAt?.let { "Resume (${formatClock(it)})" } ?: "Play", SkyIcon.Play,
        shortcut = "Enter", action = actions.play,
    ),
    MenuAction("Play from start", SkyIcon.Replay, action = actions.playFromStart),
    if (state.watched) {
        MenuAction("Mark as unwatched", SkyIcon.VisibilityOff, dividerBefore = true) { actions.setWatched(false) }
    } else {
        MenuAction("Mark as watched", SkyIcon.Visibility, dividerBefore = true) { actions.setWatched(true) }
    },
    MenuAction(
        "Add to", SkyIcon.FolderAdd, dividerBefore = true,
        children = listOf(
            MenuAction("Folder…", SkyIcon.Folder, action = actions.addToFolder),
            MenuAction("Virtual folder…", SkyIcon.Grid, action = actions.addToVirtual),
        ),
    ),
    if (state.artworkOn) MenuAction("Change picture…", SkyIcon.Image, action = actions.changePicture) else null,
    MenuAction("Rename file…", SkyIcon.Edit, shortcut = "F2", action = actions.rename),
    MenuAction("Show in File Explorer", SkyIcon.Folder, dividerBefore = true, action = actions.showInExplorer),
    MenuAction("Details", SkyIcon.Info, shortcut = "Alt+Enter", action = actions.details),
    MenuAction("Select", SkyIcon.SelectBox, action = actions.select),
    actions.delete?.let { MenuAction("Delete…", SkyIcon.Delete, shortcut = "Del", dividerBefore = true, danger = true, action = it) },
)

/**
 * "Sort by ›" in a page's ⋮ (canvas boards 1 and 3): the sorts of an actor list, then the order, each with a dot on
 * the one in use. Choosing the sort in use again keeps its order.
 */
internal fun sortMenu(sort: String, descending: Boolean, onSort: (String) -> Unit, onOrder: (Boolean) -> Unit): MenuAction =
    MenuAction(
        "Sort by", SkyIcon.Sort, hint = ACTOR_SORTS.firstOrNull { it.first == sort }?.second,
        children = listOf(MenuAction("Sort by", heading = true)) +
            ACTOR_SORTS.map { (key, label) -> MenuAction(label, chosen = key == sort) { onSort(key) } } +
            listOf(
                MenuAction("Order", heading = true, dividerBefore = true),
                MenuAction("Ascending", chosen = !descending) { onOrder(false) },
                MenuAction("Descending", chosen = descending) { onOrder(true) },
            ),
    )

/**
 * The menu of an actor card, the name in the actor list and the actor page: the same dividers and keys as the video menu.
 * Open is left out on the actor page itself, Change photo when Artwork is off and Rename where the group has no rename.
 * With videos in several folders, Show in File Explorer lists them (name and count) in place of the menu.
 */
internal fun actorMenu(state: ActorMenuState, actions: ActorMenuActions): List<MenuAction> = listOfNotNull(
    if (state.onActorPage) null else MenuAction("Open", SkyIcon.Folder, shortcut = "Enter", action = actions.open),
    MenuAction("Play all", SkyIcon.Play, enabled = state.canPlay, action = actions.playAll),
    MenuAction("Shuffle", SkyIcon.Shuffle, enabled = state.canPlay, action = actions.shuffle),
    if (state.artworkOn) MenuAction("Change photo…", SkyIcon.Image, dividerBefore = true, action = actions.changePhoto) else null,
    if (state.canRename) MenuAction("Rename…", SkyIcon.Edit, shortcut = "F2", dividerBefore = !state.artworkOn, action = actions.rename) else null,
    when (state.folders.size) {
        0 -> MenuAction("Show in File Explorer", SkyIcon.Folder, enabled = false, dividerBefore = true)
        1 -> MenuAction("Show in File Explorer", SkyIcon.Folder, dividerBefore = true) { actions.showFolder(state.folders.single().first) }
        else -> MenuAction(
            "Show in File Explorer", SkyIcon.Folder, dividerBefore = true,
            children = state.folders.map { (path, count) ->
                MenuAction(folderLeaf(path), SkyIcon.Folder, hint = if (count == 1) "1 video" else "$count videos") { actions.showFolder(path) }
            },
        )
    },
    MenuAction("Details", SkyIcon.Info, shortcut = "Alt+Enter", action = actions.details),
    MenuAction("Select", SkyIcon.SelectBox, action = actions.select),
    MenuAction(
        if (state.removal == ActorRemoval.HIDE) "Hide from ${state.folderName}" else "Take out of ${state.folderName}…",
        SkyIcon.VisibilityOff, dividerBefore = true, action = actions.remove,
    ),
)

/** The enabled item of [menu] shown with [shortcut] on its right, for the key that was pressed. */
internal fun shortcutAction(menu: List<MenuAction>, shortcut: String): MenuAction? =
    menu.firstOrNull { it.enabled && it.shortcut == shortcut }

/**
 * The selection after a click on [clicked] among [keys] (in the order shown), as in Windows: Shift with an [anchor] (the
 * last card clicked) selects exactly the range from it (Ctrl+Shift adds the range to [selected]); Ctrl, or Shift with
 * no anchor, toggles the card. A plain click returns null: it opens or plays.
 */
internal fun clickSelection(
    keys: List<String>,
    selected: Set<String>,
    anchor: String?,
    clicked: String,
    ctrl: Boolean,
    shift: Boolean,
): Set<String>? {
    val from = keys.indexOf(anchor)
    val to = keys.indexOf(clicked)
    return when {
        shift && from >= 0 && to >= 0 -> {
            val range = keys.subList(minOf(from, to), maxOf(from, to) + 1).toSet()
            if (ctrl) selected + range else range
        }
        ctrl || shift -> if (clicked in selected) selected - clicked else selected + clicked
        else -> null
    }
}

/** The text of a video's Details: the lines given, then its length when known and "Watched" when marked. */
internal fun videoDetails(lines: List<String>, length: Double?, watched: Boolean): String =
    (lines + listOfNotNull(length?.takeIf { it > 0 }?.let { "Length: " + formatClock(it) }, if (watched) "Watched" else null))
        .joinToString("\n")

/** Where a half-watched video stopped, or null. [history] is keyed by lower-cased path. */
internal fun resumePosition(history: Map<String, WindowsWatchRecord>, entry: WindowsMediaEntry): Double? =
    history[entry.path.lowercase(java.util.Locale.ROOT)]?.takeIf { it.duration > 0 && it.position > 0 && it.position < it.duration }?.position

/**
 * The menu of a video card on any library page, so it is the same everywhere. A step 1 call: the picture hint only
 * says whether a picture was chosen; step 2's dialog names the exact source. [select] null leaves Select out.
 */
internal fun libraryVideoMenu(
    entry: WindowsMediaEntry,
    queue: List<WindowsMediaEntry>,
    history: Map<String, WindowsWatchRecord>,
    marks: LibraryMarks,
    artwork: com.skywing.desktop.artwork.ArtworkRepository?,
    artworkOn: Boolean,
    onPlay: (File, List<File>) -> Unit,
    onResume: (file: File, position: Double, queue: List<File>, autoNext: Boolean) -> Unit,
    onSetWatched: (List<File>, Boolean) -> Unit,
    onRename: (File) -> Unit,
    changePicture: () -> Unit,
    addToFolder: () -> Unit,
    addToVirtual: () -> Unit,
    details: () -> Unit,
    select: (() -> Unit)?,
    /** Asks to delete the video (the page shows the warning first); null leaves Delete out. */
    onDelete: ((List<File>) -> Unit)? = null,
): List<MenuAction> {
    // Nothing is mapped over the queue until an item is chosen: a page builds this menu only when it opens.
    val at = resumePosition(history, entry)
    return videoMenu(
        VideoMenuState(
            resumeAt = at,
            watched = marks.isWatched(entry),
            artworkOn = artworkOn,
        ),
        VideoMenuActions(
            play = { val files = queue.map { it.file }
                if (at != null) onResume(entry.file, at, files, false) else onPlay(entry.file, files) },
            playFromStart = { onPlay(entry.file, queue.map { it.file }) },
            setWatched = { onSetWatched(listOf(entry.file), it) },
            changePicture = changePicture,
            addToFolder = addToFolder,
            addToVirtual = addToVirtual,
            rename = { onRename(entry.file) },
            showInExplorer = { showInExplorer(entry.file, select = true) },
            details = details,
            select = select ?: {},
            delete = onDelete?.let { ask -> { ask(listOf(entry.file)) } },
        ),
    ).filter { select != null || it.label != "Select" }
}

/** The text of a video's Details; its length is read off the screen thread (the store loads its file on first use). */
internal suspend fun videoDetailsText(entry: WindowsMediaEntry, watched: Boolean): String {
    val length = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching { ThumbnailStore.lengths.get(ThumbnailStore.keyOf(entry.path, entry.modified)) }.getOrNull()
    }
    return videoDetails(listOf(entry.path, formatSize(entry.size), entry.sourceName).filter { it.isNotBlank() }, length, watched)
}
