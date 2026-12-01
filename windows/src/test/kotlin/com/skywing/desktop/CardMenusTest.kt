package com.skywing.desktop

import androidx.compose.ui.input.key.Key
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Actor pages: the video menu made for a PC, and Ctrl/Shift-click selection. */
class CardMenusTest {
    private val noActions = VideoMenuActions({}, {}, {}, {}, {}, {}, {}, {}, {})

    private fun menu(state: VideoMenuState, actions: VideoMenuActions = noActions) = videoMenu(state, actions)

    private val half = VideoMenuState(resumeAt = 754.0, watched = false, artworkOn = true)

    @Test fun videoMenuHalfWatched() {
        val items = menu(half)
        // Canvas board 1 (owner, 2026-11-30): play, watched, Add to › / picture / rename, explorer / details. Select left
        // the menu after the OneXPlayer test (owner, 2026-11-30): a hold selects.
        assertEquals(
            listOf(
                "Resume (12:34)", "Play from start", "Mark as watched", "Add to", "Change picture…", "Rename file…",
                "Show in File Explorer", "Details",
            ),
            items.map { it.label },
        )
        assertEquals(
            listOf("Mark as watched", "Add to", "Show in File Explorer"),
            items.filter { it.dividerBefore }.map { it.label },
        )
        assertEquals("Enter", items.first().shortcut)
        assertEquals("F2", items.first { it.label == "Rename file…" }.shortcut)
        assertEquals("Alt+Enter", items.first { it.label == "Details" }.shortcut)
        assertEquals(listOf("Folder…", "Virtual folder…"), items.first { it.label == "Add to" }.children.map { it.label })
    }

    /** M4 item 5: Details shows where a moved share's video lives now, not the key it is filed under. */
    @Test fun detailsShowAMovedVideosPlace() {
        val key = """\\192.0.2.250\USB"""
        val place = """\\198.51.100.5\Media\USB1"""
        val entry = WindowsMediaEntry("""$key\Films\a.mp4""", "SMB:test usb", "SMB", "Test USB", 100, 1)
        ShareMoves.use(ShareMoves.moved(key, place, 1L))
        try {
            val text = kotlinx.coroutines.runBlocking { videoDetailsText(entry, watched = false) }
            assertEquals("""$place\Films\a.mp4""", text.lines().first())
        } finally {
            ShareMoves.use(ShareMoveState())
        }
    }

    @Test fun eachVideoItemHasItsOwnIcon() {
        val items = menu(half)
        fun icon(label: String) = items.first { it.label == label }.icon
        assertEquals(SkyIcon.Replay, icon("Play from start"))
        assertEquals(SkyIcon.Visibility, icon("Mark as watched"))
        assertEquals(SkyIcon.FolderAdd, icon("Add to"))
        assertEquals(SkyIcon.VisibilityOff, menu(half.copy(watched = true)).first { it.label == "Mark as unwatched" }.icon)
    }

    @Test fun videoMenuWatchedArtworkOff() {
        val items = menu(VideoMenuState(resumeAt = null, watched = true, artworkOn = false))
        assertEquals("Play", items[0].label)
        assertEquals("Mark as unwatched", items[2].label)
        assertTrue(items.none { it.label == "Change picture…" })
        assertEquals(
            listOf("Mark as unwatched", "Add to", "Show in File Explorer"),
            items.filter { it.dividerBefore }.map { it.label },
        )
    }

    @Test fun changePictureNamesNoSourceInTheMenu() {
        // Where the picture comes from moved into the Change picture window (canvas board 1).
        assertEquals(null, menu(half).first { it.label == "Change picture…" }.hint)
    }

    @Test fun addToOpensFolderOrVirtualFolder() {
        val ran = mutableListOf<String>()
        val actions = VideoMenuActions({}, {}, {}, {}, { ran += "folder" }, { ran += "virtual" }, {}, {}, {}, {})
        menu(half, actions).first { it.label == "Add to" }.children.forEach { it.action() }
        assertEquals(listOf("folder", "virtual"), ran)
    }

    @Test fun thePictureWindowSaysWhereThePictureComesFrom() {
        assertEquals("Showing the automatic picture", pictureSourceText(null))
        assertEquals(
            "Showing a picture you chose",
            pictureSourceText(com.skywing.desktop.artwork.ArtworkOverride("k", com.skywing.desktop.artwork.ArtworkMode.CUSTOM, manual = true, imageName = "a.jpg")),
        )
        assertEquals(
            "Showing a portrait found online",
            pictureSourceText(com.skywing.desktop.artwork.ArtworkOverride("k", com.skywing.desktop.artwork.ArtworkMode.PORTRAIT, manual = false, imageName = "a.jpg")),
        )
    }

    @Test fun menuItemsRunTheirActions() {
        val ran = mutableListOf<String>()
        val actions = VideoMenuActions(
            play = { ran += "play" }, playFromStart = { ran += "start" }, setWatched = { ran += "watched=$it" },
            changePicture = {}, addToFolder = {}, addToVirtual = {}, rename = { ran += "rename" },
            showInExplorer = {}, details = {},
        )
        val items = menu(half, actions)
        items.first { it.label.startsWith("Resume") }.action()
        items.first { it.label == "Play from start" }.action()
        items.first { it.label == "Mark as watched" }.action()
        menu(half.copy(watched = true), actions).first { it.label == "Mark as unwatched" }.action()
        assertEquals(listOf("play", "start", "watched=true", "watched=false"), ran)
    }

    @Test fun shortcutFindsRename() {
        var renamed = false
        val items = menu(half, VideoMenuActions({}, {}, {}, {}, {}, {}, { renamed = true }, {}, {}, {}))
        shortcutAction(items, "F2")!!.action()
        assertTrue(renamed)
        assertNotNull(shortcutAction(items, "Alt+Enter"))
        assertNull(shortcutAction(items, "F9"))
    }

    @Test fun ctrlClickToggles() {
        val keys = listOf("a", "b", "c")
        assertEquals(setOf("a", "b"), clickSelection(keys, setOf("a"), "a", "b", ctrl = true, shift = false))
        assertEquals(emptySet(), clickSelection(keys, setOf("a"), "a", "a", ctrl = true, shift = false))
    }

    @Test fun shiftClickSelectsRange() {
        assertEquals(
            setOf("b", "c", "d"),
            clickSelection(listOf("a", "b", "c", "d"), setOf("b"), "b", "d", ctrl = false, shift = true),
        )
        assertEquals(
            setOf("b", "c"),
            clickSelection(listOf("a", "b", "c", "d"), emptySet(), "c", "b", ctrl = false, shift = true),
        )
        assertEquals(setOf("c"), clickSelection(listOf("a", "b", "c"), emptySet(), null, "c", ctrl = false, shift = true))
    }

    @Test fun plainClickIsNull() {
        assertNull(clickSelection(listOf("a"), emptySet(), null, "a", ctrl = false, shift = false))
    }

    @Test fun explorerSelectsAShareFile() {
        assertEquals(
            listOf("explorer.exe", "/select,\\\\192.0.2.10\\videos\\a b.mkv"),
            explorerCommand(File("\\\\192.0.2.10\\videos\\a b.mkv"), true),
        )
        assertEquals(
            listOf("explorer.exe", "\\\\192.0.2.10\\videos"),
            explorerCommand(File("\\\\192.0.2.10\\videos"), false),
        )
    }

    @Test fun detailsAddLengthAndWatched() {
        assertEquals("path\n1.0 KB\nSource", videoDetails(listOf("path", "1.0 KB", "Source"), null, false))
        assertEquals(
            "path\nSource\nLength: 1:02:03\nWatched",
            videoDetails(listOf("path", "Source"), 3723.0, true),
        )
    }

    @Test fun cardKeysMapToMenuShortcuts() {
        assertEquals("F2", cardKeyShortcut(Key.F2, alt = false, shift = false))
        assertEquals("Alt+Enter", cardKeyShortcut(Key.Enter, alt = true, shift = false))
        assertEquals(MENU_KEY, cardKeyShortcut(Key.F10, alt = false, shift = true))
        assertEquals(MENU_KEY, cardKeyShortcut(Key(java.awt.event.KeyEvent.VK_CONTEXT_MENU), alt = false, shift = false))
        assertNull(cardKeyShortcut(Key.Enter, alt = false, shift = false))
        assertNull(cardKeyShortcut(Key.F10, alt = false, shift = false))
    }

    @Test fun theDeleteKeyIsDel() {
        assertEquals("Del", cardKeyShortcut(Key.Delete, alt = false, shift = false))
        assertNull(cardKeyShortcut(Key.Delete, alt = true, shift = false))
        assertNull(cardKeyShortcut(Key.Delete, alt = false, shift = true))
    }

    @Test fun deleteComesLastWhenThePageCanDelete() {
        var deleted = false
        val items = menu(half, VideoMenuActions({}, {}, {}, {}, {}, {}, {}, {}, {}, delete = { deleted = true }))
        val last = items.last()
        assertEquals("Delete…", last.label)
        assertEquals("Del", last.shortcut)
        assertTrue(last.dividerBefore)
        assertTrue(last.danger, "Delete is drawn in the danger colour")
        assertTrue(items.dropLast(1).none { it.danger })
        shortcutAction(items, "Del")!!.action()
        assertTrue(deleted)
        assertTrue(menu(half).none { it.label == "Delete…" }, "no Delete where the page can't delete")
    }

    @Test fun theLibraryMenuDeletesItsVideo() {
        val entry = WindowsMediaEntry("C:/clips/a.mkv", "s", "PC", "Clips", 1, 1)
        val asked = mutableListOf<List<File>>()
        val items = libraryVideoMenu(
            entry, listOf(entry), emptyMap(), LibraryMarks(), null, false,
            { _, _ -> }, { _, _, _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {},
            onDelete = { asked += it },
        )
        items.last().action()
        assertEquals(listOf(listOf(entry.file)), asked)
    }

    @Test fun shiftClickReplacesTheTicks() {
        assertEquals(
            setOf("b", "c", "d"),
            clickSelection(listOf("a", "b", "c", "d", "e"), setOf("a"), "b", "d", ctrl = false, shift = true),
        )
    }

    @Test fun ctrlShiftClickAddsTheRange() {
        assertEquals(
            setOf("a", "b", "c", "d"),
            clickSelection(listOf("a", "b", "c", "d", "e"), setOf("a"), "b", "d", ctrl = true, shift = true),
        )
    }

    @Test fun shiftClickWithoutAnchorToggles() {
        val keys = listOf("a", "b")
        assertEquals(setOf("a"), clickSelection(keys, emptySet(), null, "a", ctrl = false, shift = true))
        assertEquals(emptySet(), clickSelection(keys, setOf("a"), null, "a", ctrl = false, shift = true))
    }

    @Test fun everyPageBuildsItsVideoMenuFromOneFunction() {
        val entry = WindowsMediaEntry("C:/clips/a.mkv", "s", "PC", "Clips", 1, 1)
        val history = mapOf(entry.path.lowercase() to WindowsWatchRecord(entry.path, 754.0, 1000.0, 1))
        val ran = mutableListOf<String>()
        val items = libraryVideoMenu(
            entry, listOf(entry), history, LibraryMarks(), null, true,
            { _, _ -> ran += "play" }, { _, at, _, auto -> ran += "resume $at $auto" }, { _, w -> ran += "watched $w" }, {},
            {}, {}, {}, {},
        )
        assertEquals("Resume (12:34)", items.first().label)
        assertEquals("Details", items.last().label)
        assertTrue(items.none { it.label == "Select" })
        items.first().action()
        items.first { it.label == "Play from start" }.action()
        items.first { it.label == "Mark as watched" }.action()
        assertEquals(listOf("resume 754.0 false", "play", "watched true"), ran)
    }

    private val noActorActions = ActorMenuActions({}, {}, {}, {}, {}, {}, {}, {})

    private val actor = ActorMenuState(
        folderName = "Example", onActorPage = false, artworkOn = true, canRename = true,
        folders = listOf("C:\\Clips" to 3), removal = ActorRemoval.HIDE,
    )

    @Test fun actorMenuVirtualGrid() {
        val items = actorMenu(actor, noActorActions)
        assertEquals(
            listOf("Open", "Play all", "Shuffle", "Change photo…", "Rename…", "Show in File Explorer", "Details", "Hide from Example"),
            items.map { it.label },
        )
        assertEquals(
            listOf("Change photo…", "Show in File Explorer", "Hide from Example"),
            items.filter { it.dividerBefore }.map { it.label },
        )
        assertEquals("Enter", items.first { it.label == "Open" }.shortcut)
        assertEquals("F2", items.first { it.label == "Rename…" }.shortcut)
        assertEquals("Alt+Enter", items.first { it.label == "Details" }.shortcut)
        assertEquals(SkyIcon.Shuffle, items.first { it.label == "Shuffle" }.icon)
        assertEquals(SkyIcon.VisibilityOff, items.last().icon)
    }

    // Like Windows (owner's picture review, 2026-11-30): the row is just "Sort by ›", and its side menu holds only the
    // choices, a dot on the ones in use and a line before the order.
    @Test fun theSortMenuHasTheSortsAndTheOrder() {
        val ran = mutableListOf<String>()
        val sort = sortMenu("COUNT", descending = true, onSort = { ran += it }, onOrder = { ran += "descending=$it" })
        assertEquals("Sort by", sort.label)
        assertNull(sort.hint)
        assertEquals(
            listOf("Name", "Number of videos", "Latest by date", "Total size", "Ascending", "Descending"),
            sort.children.map { it.label },
        )
        assertTrue(sort.children.none { it.heading })
        assertEquals(listOf("Number of videos", "Descending"), sort.children.filter { it.chosen == true }.map { it.label })
        assertEquals(listOf("Ascending"), sort.children.filter { it.dividerBefore }.map { it.label })
        sort.children.first { it.label == "Name" }.action()
        sort.children.first { it.label == "Ascending" }.action()
        assertEquals(listOf("NAME", "descending=false"), ran)
    }

    @Test fun theVideosSortMenuIsPlainSortByWithADotOnTheSortInUse() {
        val sort = videoSortMenu(1) {}
        assertEquals("Sort by", sort.label)
        assertNull(sort.hint)
        assertEquals(listOf("Name", "Recently added", "File size"), sort.children.map { it.label })
        assertEquals(listOf("Recently added"), sort.children.filter { it.chosen == true }.map { it.label })
    }

    @Test fun actorMenuArtworkOff() {
        val items = actorMenu(actor.copy(artworkOn = false), noActorActions)
        assertTrue(items.none { it.label == "Change photo…" })
        assertEquals(listOf("Rename…", "Show in File Explorer", "Hide from Example"), items.filter { it.dividerBefore }.map { it.label })
    }

    @Test fun actorMenuCustom() {
        val items = actorMenu(actor.copy(canRename = false, removal = ActorRemoval.TAKE_OUT), noActorActions)
        assertTrue(items.none { it.label == "Rename…" })
        assertEquals("Take out of Example…", items.last().label)
        assertTrue(items.last().dividerBefore)
    }

    @Test fun actorMenuOnActorPageHasNoOpen() {
        val items = actorMenu(actor.copy(onActorPage = true), noActorActions)
        assertTrue(items.none { it.label == "Open" })
        assertEquals("Play all", items.first().label)
    }

    @Test fun actorMenuSeveralFoldersHasChildren() {
        val shown = mutableListOf<String>()
        val actions = ActorMenuActions({}, {}, {}, {}, {}, { shown += it }, {}, {})
        val one = actorMenu(actor, actions).first { it.label == "Show in File Explorer" }
        assertTrue(one.children.isEmpty())
        one.action()
        assertEquals(listOf("C:\\Clips"), shown)

        val many = actorMenu(actor.copy(folders = listOf("C:\\Clips\\Alpha" to 5, "\\\\192.0.2.5\\share\\Beta" to 1)), actions)
            .first { it.label == "Show in File Explorer" }
        assertEquals(listOf("Alpha", "Beta"), many.children.map { it.label })
        assertEquals(listOf("5 videos", "1 video"), many.children.map { it.hint })
        many.children.last().action()
        assertEquals(listOf("C:\\Clips", "\\\\192.0.2.5\\share\\Beta"), shown)
    }

    @Test fun actorMenuItemsRunTheirActions() {
        val ran = mutableListOf<String>()
        val actions = ActorMenuActions(
            open = { ran += "open" }, playAll = { ran += "all" }, shuffle = { ran += "shuffle" }, changePhoto = { ran += "photo" },
            rename = { ran += "rename" }, showFolder = {}, details = { ran += "details" }, remove = { ran += "remove" },
        )
        actorMenu(actor, actions).forEach { if (it.children.isEmpty() && it.label != "Show in File Explorer") it.action() }
        assertEquals(listOf("open", "all", "shuffle", "photo", "rename", "details", "remove"), ran)
        ran.clear()
        shortcutAction(actorMenu(actor, actions), "F2")!!.action()
        assertEquals(listOf("rename"), ran)
    }

    @Test fun buildingTheMenuDoesNoWorkOverTheQueue() {
        val entry = WindowsMediaEntry("C:/clips/a.mkv", "s", "PC", "Clips", 1, 1)
        val other = WindowsMediaEntry("C:/clips/b.mkv", "s", "PC", "Clips", 1, 1)
        var reads = 0
        val queue = object : AbstractList<WindowsMediaEntry>() {
            private val items = listOf(entry, other)
            override val size get() = items.size
            override fun get(index: Int): WindowsMediaEntry { reads++; return items[index] }
        }
        var played = emptyList<java.io.File>()
        val menu = libraryVideoMenu(
            entry, queue, emptyMap(), LibraryMarks(), null, true,
            { _, files -> played = files }, { _, _, _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}, null,
        )
        assertEquals(0, reads)
        menu.first().action()
        assertEquals(listOf(entry.file, other.file), played)
        assertTrue(reads > 0)
    }
}
