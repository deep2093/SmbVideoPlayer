package com.skywing.desktop

import com.google.gson.JsonParser
import com.skywing.desktop.artwork.ArtworkKeys
import com.skywing.desktop.artwork.ArtworkMode
import com.skywing.desktop.artwork.ArtworkPreferences
import com.skywing.desktop.artwork.ArtworkRepository
import com.skywing.desktop.network.DrivePaths
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * M4: the stores can forget everything kept about one network drive, and say so when they can't be read (so forgetting
 * one drive can never wipe the rest). Documentation addresses only; every store sits in a temporary folder.
 */
class DriveStoresTest {
    private val folder: Path = Files.createTempDirectory("skywing-drive-stores")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    private val drive = """\\192.0.2.250\USB"""
    private val near = """\\192.0.2.250\USB2"""
    private val other = """\\198.51.100.5\Media"""

    private fun under(root: String, name: String) = "$root\\Movies\\$name"

    private fun markOf(path: String) = markKey(path)

    // ---- DrivePaths ----

    @Test fun isUnderTakesWholeParts() {
        assertTrue(DrivePaths.isUnder("""\\192.0.2.250\USB""", drive), "the root itself counts")
        assertTrue(DrivePaths.isUnder("""\\192.0.2.250\usb\Movies\a.mp4""", drive), "case is ignored")
        assertTrue(DrivePaths.isUnder("""\\192.0.2.250\USB\Movies""", """\\192.0.2.250\USB\"""), "a trailing slash on the root is ignored")
        assertTrue(DrivePaths.isUnder("""\\192.0.2.250\USB\""", drive), "a trailing slash on the path is ignored")
        assertFalse(DrivePaths.isUnder("""\\192.0.2.250\USB2\a.mp4""", drive), "USB2 is another drive")
        assertFalse(DrivePaths.isUnder("""\\192.0.2.250\USB2""", drive))
        assertFalse(DrivePaths.isUnder("""\\198.51.100.5\USB\a.mp4""", drive))
        assertFalse(DrivePaths.isUnder("""\\192.0.2.250\USB\a.mp4""", ""), "a blank root holds nothing")
    }

    // ---- Playback history ----

    private fun writeHistory(file: Path, vararg records: Triple<String, Pair<Double, Double>, Boolean>) {
        val body = records.joinToString(",") { (path, times, hidden) ->
            val escaped = path.replace("\\", "\\\\")
            """{"path":"$escaped","position":${times.first},"duration":${times.second},"updated":1000""" +
                (if (hidden) ""","hidden":true""" else "") + "}"
        }
        Files.writeString(file, """{"version":1,"records":[$body]}""")
    }

    private fun historyPaths(file: Path): List<String> =
        JsonParser.parseString(Files.readString(file)).asJsonObject.getAsJsonArray("records").map { it.asJsonObject.get("path").asString }

    @Test fun historyForgetsHiddenAndFinishedUnderTheRoot() {
        val file = folder.resolve("history.json")
        writeHistory(
            file,
            Triple(under(drive, "shown.mp4"), 30.0 to 100.0, false),
            Triple(under(drive, "hidden.mp4"), 30.0 to 100.0, true),
            Triple(under(drive, "finished.mp4"), 99.0 to 100.0, false),
            Triple(under(near, "near.mp4"), 30.0 to 100.0, false),
            Triple(under(other, "other.mp4"), 30.0 to 100.0, false),
        )

        assertTrue(WindowsPlaybackHistoryStore(file, legacy = { null }).forgetUnder(drive))

        assertEquals(listOf(under(near, "near.mp4"), under(other, "other.mp4")), historyPaths(file))
    }

    @Test fun historyThatCannotBeReadIsNotWritten() {
        val file = folder.resolve("history.json")
        Files.createDirectory(file)

        assertFalse(WindowsPlaybackHistoryStore(file, legacy = { null }).forgetUnder(drive))

        assertTrue(Files.isDirectory(file), "nothing was written over it")
    }

    // ---- Watched and new marks ----

    @Test fun watchedForgetsUnderTheRoot() {
        val file = folder.resolve("watched.json")
        val store = WindowsWatchedStore(file)
        store.mark(listOf(File(under(drive, "a.mp4")), File(under(drive, "b.mp4")), File(under(near, "n.mp4")), File(under(other, "o.mp4"))))

        assertTrue(store.forgetUnder(drive))

        assertEquals(setOf(markOf(under(near, "n.mp4")), markOf(under(other, "o.mp4"))), WindowsWatchedStore(file).load())
    }

    @Test fun watchedThatCannotBeReadIsNotWritten() {
        val file = folder.resolve("watched.json")
        Files.createDirectory(file)

        assertFalse(WindowsWatchedStore(file).forgetUnder(drive))

        assertTrue(Files.isDirectory(file))
    }

    @Test fun newMarksForgetUnderTheRoot() {
        val file = folder.resolve("new-videos.json")
        val store = NewVideoStore(file)
        store.add(listOf(under(drive, "a.mp4"), under(near, "n.mp4"), under(other, "o.mp4")))
        store.openedActor("actor one")

        assertTrue(store.forgetUnder(drive))

        val marks = NewVideoStore(file).snapshot()
        assertEquals(setOf(markOf(under(near, "n.mp4")), markOf(under(other, "o.mp4"))), marks.firstSeen.keys)
        assertTrue("actor one" in marks.opened, "actor pages are not paths and stay")
    }

    @Test fun newMarksThatCannotBeReadAreNotWritten() {
        val file = folder.resolve("new-videos.json")
        Files.createDirectory(file)

        assertFalse(NewVideoStore(file).forgetUnder(drive))

        assertTrue(Files.isDirectory(file))
    }

    // ---- Lengths and thumbnails ----

    @Test fun lengthsForgetTheirKeys() {
        val file = folder.resolve("lengths.json")
        val store = VideoLengthStore(file)
        store.record("key-a", 10.0)
        store.record("key-b", 20.0)
        store.record("key-c", 30.0)
        store.flush()

        assertTrue(store.forget(listOf("key-a", "key-c", "key-missing")))

        val again = VideoLengthStore(file)
        assertNull(again.get("key-a"))
        assertNull(again.get("key-c"))
        assertEquals(20.0, again.get("key-b"))
    }

    @Test fun lengthsThatCannotBeReadAreNotWritten() {
        val file = folder.resolve("lengths.json")
        Files.createDirectory(file)

        assertFalse(VideoLengthStore(file).forget(listOf("key-a")))

        assertTrue(Files.isDirectory(file))
    }

    @Test fun thumbnailsDeleteTheirPictures() {
        val pictures = Files.createDirectory(folder.resolve("thumbs")).toFile()
        File(pictures, "aaa.jpg").writeBytes(byteArrayOf(1))
        File(pictures, "bbb.jpg").writeBytes(byteArrayOf(2))
        File(pictures, "ccc.jpg").writeBytes(byteArrayOf(3))
        ThumbnailStore.directoryOverride = pictures
        try {
            assertEquals(2, ThumbnailStore.forget(listOf("aaa", "ccc", "missing")))
        } finally {
            ThumbnailStore.directoryOverride = null
        }

        assertEquals(listOf("bbb.jpg"), pictures.list()!!.toList())
    }

    // ---- Folders ----

    private fun foldersData() = OrganizerData(
        own = listOf(
            OwnFolder(
                "o1", "Mine",
                folders = listOf(under(drive, "Dir"), under(near, "Dir"), under(other, "Dir")),
                files = listOf(under(drive, "a.mp4"), under(other, "o.mp4")),
            ),
            OwnFolder("o2", "Only the drive", folders = listOf(drive), files = listOf(under(drive, "b.mp4"))),
        ),
        match = listOf(
            MatchFolder("m1", "On the drive", "", sourcePath = under(drive, "Series")),
            MatchFolder("m2", "On the near one", "", sourcePath = under(near, "Series")),
            MatchFolder("m3", "By name", "holiday"),
        ),
        sets = listOf(
            VirtualSet(
                "s1", "Set",
                folders = listOf(under(drive, "Dir"), under(other, "Dir")),
                files = listOf(under(drive, "c.mp4"), under(near, "d.mp4")),
                manualGroups = mapOf(under(drive, "e.mp4").lowercase() to "Group", under(other, "f.mp4").lowercase() to "Group"),
                directFolders = listOf(under(drive, "Dir"), under(other, "Dir")),
                directFiles = listOf(under(drive, "g.mp4"), under(other, "h.mp4")),
            ),
        ),
    )

    @Test fun foldersLoseTheDrivesPathsAndKeepTheFolder() {
        val path = folder.resolve("folders.bin")
        val store = FolderOrganizerStore(path)
        store.save(foldersData())

        val result = foldersData().withoutDrive(drive)

        val mine = result.own.first { it.id == "o1" }
        assertEquals(listOf(under(near, "Dir"), under(other, "Dir")), mine.folders)
        assertEquals(listOf(under(other, "o.mp4")), mine.files)
        val only = result.own.first { it.id == "o2" }
        assertTrue(only.folders.isEmpty() && only.files.isEmpty(), "a folder you made stays, even empty")
        val set = result.sets.single()
        assertEquals(listOf(under(other, "Dir")), set.folders)
        assertEquals(listOf(under(near, "d.mp4")), set.files)
        assertEquals(mapOf(under(other, "f.mp4").lowercase() to "Group"), set.manualGroups)
        assertEquals(listOf(under(other, "Dir")), set.directFolders)
        assertEquals(listOf(under(other, "h.mp4")), set.directFiles)

        // The set fields that live in folder-placements.bin are saved with the set.
        store.save(result)
        val reloaded = FolderOrganizerStore(path).load().sets.single()
        assertEquals(set.manualGroups, reloaded.manualGroups)
        assertEquals(set.directFolders, reloaded.directFolders)
        assertEquals(set.directFiles, reloaded.directFiles)
    }

    @Test fun handFiledVideosOnTheDriveAreForgotten() {
        val data = foldersData().copy(
            assignments = mapOf(
                under(drive, "a.mp4").lowercase() to "Group",
                under(near, "n.mp4").lowercase() to "Group",
                under(other, "o.mp4").lowercase() to "Other",
            ),
        )

        val result = data.withoutDrive(drive)

        assertEquals(mapOf(under(near, "n.mp4").lowercase() to "Group", under(other, "o.mp4").lowercase() to "Other"), result.assignments)
    }

    @Test fun aMatchFolderOnTheDriveGoes() {
        val result = foldersData().withoutDrive(drive)

        assertEquals(listOf("m2", "m3"), result.match.map { it.id })
    }

    @Test fun organizerThatCannotBeReadReturnsNull() {
        val path = folder.resolve("folders.bin")
        Files.createDirectory(path)
        assertNull(FolderOrganizerStore(path).read())

        val garbled = folder.resolve("garbled.bin")
        Files.write(garbled, byteArrayOf(1, 2, 3))
        assertNull(FolderOrganizerStore(garbled).read())
    }

    @Test fun organizerReadsWhatWasSavedAndAMissingFileIsEmpty() {
        val path = folder.resolve("folders.bin")
        assertEquals(OrganizerData(), FolderOrganizerStore(path).read())

        FolderOrganizerStore(path).save(foldersData())
        assertEquals(foldersData().own, FolderOrganizerStore(path).read()!!.own)
    }

    @Test fun liveOrganizerForgetsTheDriveAndSaves() {
        val path = folder.resolve("folders.bin")
        val store = FolderOrganizerStore(path)
        store.save(foldersData())
        val organizer = Organizer(store)

        assertTrue(organizer.forgetDrive(drive))

        assertEquals(listOf("m2", "m3"), organizer.data.match.map { it.id })
        assertEquals(listOf(under(other, "o.mp4")), organizer.data.own.first { it.id == "o1" }.files)
        val onDisk = FolderOrganizerStore(path).load()
        assertEquals(organizer.data.own, onDisk.own)
        assertEquals(organizer.data.match, onDisk.match)
        assertEquals(listOf(under(other, "h.mp4")), onDisk.sets.single().directFiles)
    }

    @Test fun liveOrganizerThatCannotReadChangesNothing() {
        val path = folder.resolve("folders.bin")
        val store = FolderOrganizerStore(path)
        store.save(foldersData())
        val organizer = Organizer(store)
        val before = organizer.data
        // The file is now unreadable (another program has it, or it is damaged).
        Files.write(path, byteArrayOf(1, 2, 3))
        val damaged = Files.readAllBytes(path)

        assertFalse(organizer.forgetDrive(drive))

        assertEquals(before, organizer.data)
        assertTrue(damaged.contentEquals(Files.readAllBytes(path)), "nothing was written")
    }

    @Test fun liveOrganizerThatStartedUnreadableChangesNothing() {
        for (garbled in listOf("folders.bin", "folder-placements.bin")) {
            val dir = Files.createDirectory(folder.resolve("start-" + garbled.substringBefore('.')))
            val path = dir.resolve("folders.bin")
            FolderOrganizerStore(path).save(foldersData())
            val target = dir.resolve(garbled)
            val good = Files.readAllBytes(target)
            Files.write(target, byteArrayOf(1, 2, 3))
            val organizer = Organizer(FolderOrganizerStore(path))
            // The file is readable again when the drive is forgotten.
            Files.write(target, good)
            val foldersBefore = Files.readAllBytes(path)
            val placementsBefore = Files.readAllBytes(dir.resolve("folder-placements.bin"))

            assertFalse(organizer.forgetDrive(drive), garbled)

            assertTrue(foldersBefore.contentEquals(Files.readAllBytes(path)), garbled)
            assertTrue(placementsBefore.contentEquals(Files.readAllBytes(dir.resolve("folder-placements.bin"))), garbled)
        }
    }

    // ---- Views ----

    @Test fun viewsDropTheDrivesPages() {
        val view = PageView(list = true)
        val data = ViewsData(
            pages = mapOf(
                "orig:" + drive.lowercase() to view,
                "orig:" + under(drive, "Series").lowercase() to view,
                "orig:" + near.lowercase() to view,
                "orig:" + other.lowercase() to view,
                "own:abc" to view,
                "videos" to view,
            ),
        )

        val result = data.withoutDrive(drive)

        assertEquals(setOf("orig:" + near.lowercase(), "orig:" + other.lowercase(), "own:abc", "videos"), result.pages.keys)
        assertEquals(data.last, result.last)
    }

    @Test fun liveViewsForgetTheDrive() {
        val path = folder.resolve("views.json")
        val views = LibraryViews(LibraryViewStore(path), FolderPrefs())
        views.change("orig:" + under(drive, "Series").lowercase()) { it.copy(list = true) }
        views.change("orig:" + other.lowercase()) { it.copy(list = true) }
        views.flush()

        views.forgetDrive(drive)
        views.flush()

        // (A new views file starts with the Videos page too.)
        val drivePage = "orig:" + under(drive, "Series").lowercase()
        val otherPage = "orig:" + other.lowercase()
        assertFalse(drivePage in views.data.pages)
        assertTrue(otherPage in views.data.pages)
        val saved = LibraryViewStore(path).load(FolderPrefs()).pages
        assertFalse(drivePage in saved)
        assertTrue(otherPage in saved)
    }

    // ---- Artwork ----

    @Test fun artworkClearsTheDrivesRows() = runBlocking {
        val node = Preferences.userRoot().node("com/skywing/desktop/test-drive-artwork-" + System.nanoTime())
        try {
            val repo = ArtworkRepository(folder.resolve("artwork"), ArtworkPreferences(node))
            val keep = listOf(
                ArtworkKeys.video(under(near, "n.mp4")), ArtworkKeys.video(under(other, "o.mp4")),
                ArtworkKeys.originalFolder(other), ArtworkKeys.ownFolder("abc"), ArtworkKeys.virtualFolder("jane"),
            )
            val gone = listOf(
                ArtworkKeys.video(under(drive, "a.mp4")), ArtworkKeys.originalFolder(drive),
                ArtworkKeys.originalFolder(under(drive, "Series")),
            )
            (keep + gone).forEach { repo.setMode(it, ArtworkMode.FIRST_FRAME) }

            assertEquals(3, repo.clearUnder(drive))

            gone.forEach { assertNull(repo.row(it), it) }
            keep.forEach { assertNotNull(repo.row(it), it) }
            assertNull(ArtworkRepository(folder.resolve("artwork"), ArtworkPreferences(node)).row(gone.first()))
        } finally {
            node.removeNode()
        }
    }
}
