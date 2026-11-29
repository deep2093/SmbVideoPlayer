package com.skywing.desktop

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Delete… on a video or a drive folder (owner, 2026-11-29): on this PC it goes to the Recycle Bin, on a network drive it
 * is deleted for good after a warning, and the library and the playback marks follow. Only temporary folders and a
 * stand-in Recycle Bin are used.
 */
class VideoDeleteTest {
    private val folder = Files.createTempDirectory("skywing-delete").toFile()
    private val trashed = mutableListOf<File>()

    @AfterTest fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun video(path: String) = File(folder, path).also { it.parentFile.mkdirs(); it.writeText("x") }

    private val records = PlaybackRecords(
        WindowsPlaybackHistoryStore(folder.toPath().resolve("history.json")) { null },
        WindowsWatchedStore(folder.toPath().resolve("watched.json")),
        NewVideoStore(folder.toPath().resolve("new-videos.json")),
    )

    private fun library(vararg videos: File) = LibraryModel(WindowsMediaIndex(folder.toPath().resolve("media-index.bin"))).also { model ->
        model.store.replaceSource("PC", "PC", "This PC", videos.map { FoundVideo(it, 1, 2) })
        runBlocking { model.reload() }
    }

    /** The stand-in Recycle Bin: it takes the file away, as Windows would. */
    private val recycleBin: (File) -> Unit = { trashed += it; it.deleteRecursively() }

    private fun names(library: LibraryModel) = library.store.load().map { it.file.name }.sorted()

    @Test fun aVideoOnThisPcGoesToTheRecycleBinAndLeavesTheLibrary() {
        val clip = video("Clip.mkv")
        val other = video("Other.mkv")
        val library = library(clip, other)
        records.save(clip, 60.0, 600.0)
        records.setWatched(other, true)
        val before = library.revision

        runBlocking { VideoDeleteService(library, records, recycleBin) { false }.delete(listOf(clip)) }

        assertEquals(listOf(clip), trashed)
        assertEquals(listOf("Other.mkv"), names(library))
        assertTrue(records.history.load().isEmpty(), "its place is forgotten")
        assertEquals(1, records.watched.load().size, "the other video keeps its mark")
        assertTrue(library.revision > before, "every page reads the library again")
    }

    @Test fun aFolderOnANetworkDriveIsDeletedForGoodWithEverythingInside() {
        val a = video("Shows/One/a.mkv")
        val b = video("Shows/b.mkv")
        // Same start of the name, but another folder: it stays.
        val c = video("Shows 2/c.mkv")
        val library = library(a, b, c)
        records.setWatched(listOf(a, c), true)

        runBlocking {
            VideoDeleteService(library, records, { fail("a network folder never goes to the Recycle Bin") }) { true }
                .delete(listOf(File(folder, "Shows")))
        }

        assertFalse(File(folder, "Shows").exists())
        assertTrue(c.exists())
        assertEquals(listOf("c.mkv"), names(library))
        assertEquals(setOf(markKey(c.absolutePath)), records.watched.load())
    }

    @Test fun aDeleteThatFailsChangesNothingAndSaysWhy() {
        val clip = video("Clip.mkv")
        val library = library(clip)
        records.save(clip, 60.0, 600.0)

        val error = assertFailsWith<IOException> {
            runBlocking { VideoDeleteService(library, records, { throw IOException("it is open in another program") }) { false }.delete(listOf(clip)) }
        }

        assertTrue("Clip.mkv" in error.message.orEmpty() && "it is open in another program" in error.message.orEmpty(), error.message)
        assertTrue(clip.exists())
        assertEquals(listOf("Clip.mkv"), names(library))
        assertEquals(1, records.history.load().size)
    }

    @Test fun aVideoThatIsNotThereStaysInTheLibrary() {
        // Its drive may only be away (a share that does not answer): the library keeps it until the next scan.
        val clip = video("Clip.mkv")
        val library = library(clip)
        clip.delete()

        assertFailsWith<IOException> {
            runBlocking { VideoDeleteService(library, records, recycleBin) { false }.delete(listOf(clip)) }
        }

        assertTrue(trashed.isEmpty())
        assertEquals(listOf("Clip.mkv"), names(library))
    }

    @Test fun afterAFailureWhatWasDeletedBeforeStaysDeleted() {
        val first = video("First.mkv")
        val second = video("Second.mkv")
        val library = library(first, second)
        val trash: (File) -> Unit = { if (it == second) throw IOException("no access") else recycleBin(it) }

        assertFailsWith<IOException> {
            runBlocking { VideoDeleteService(library, records, trash) { false }.delete(listOf(first, second)) }
        }

        assertEquals(listOf("Second.mkv"), names(library))
    }

    @Test fun aNetworkFolderThatGoesPartwayKeepsOnlyWhatIsLeft() {
        val gone = video("Shows/a.mkv")
        val held = video("Shows/b.mkv")
        val library = library(gone, held)

        // A file another program holds open can't be deleted on Windows.
        FileInputStream(held).use {
            assertFailsWith<IOException> {
                runBlocking { VideoDeleteService(library, records, recycleBin) { true }.delete(listOf(File(folder, "Shows"))) }
            }
        }

        assertFalse(gone.exists())
        assertEquals(listOf("b.mkv"), names(library))
    }

    @Test fun aNetworkFolderThatGoesPartwayForgetsOnlyWhatItDeleted() {
        // Review 1: a share that stops answering makes its files look gone; only what the delete removed is forgotten.
        val gone = video("Shows/a.mkv")
        val held = video("Shows/b.mkv")
        val unanswered = video("Shows/c.mkv")
        val library = library(gone, held, unanswered)
        records.setWatched(listOf(gone, held, unanswered), true)
        unanswered.delete()

        FileInputStream(held).use {
            assertFailsWith<IOException> {
                runBlocking { VideoDeleteService(library, records, recycleBin) { true }.delete(listOf(File(folder, "Shows"))) }
            }
        }

        assertEquals(listOf("b.mkv", "c.mkv"), names(library))
        assertEquals(setOf(markKey(held.absolutePath), markKey(unanswered.absolutePath)), records.watched.load())
    }

    @Test fun aRecycleBinThatSaysYesButLeavesTheFileKeepsIt() {
        // Review 3: Windows' own dialog can skip a file and still report success.
        val clip = video("Clip.mkv")
        val library = library(clip)

        runBlocking { VideoDeleteService(library, records, { }) { false }.delete(listOf(clip)) }

        assertEquals(listOf("Clip.mkv"), names(library))
    }

    @Test fun aDriveThatGoesAwayDuringTheDeleteKeepsItsLibrary() {
        val clip = video("Drive/Shows/a.mkv")
        val library = library(clip)
        records.save(clip, 60.0, 600.0)

        // The whole drive vanishes (a USB stick pulled out): nothing can be told apart from "deleted".
        runBlocking { VideoDeleteService(library, records, { File(folder, "Drive").deleteRecursively() }) { false }.delete(listOf(File(folder, "Drive/Shows"))) }

        assertEquals(listOf("a.mkv"), names(library))
        assertEquals(1, records.history.load().size)
    }

    @Test fun aJunctionInsideIsRemovedWithoutTouchingWhatItPointsTo() {
        // Review 2: a junction is a door to another folder; deleting for good removes the door only.
        val kept = video("Elsewhere/keep.mkv")
        video("Shows/a.mkv")
        val link = File(folder, "Shows/Door")
        val made = ProcessBuilder("cmd", "/c", "mklink", "/J", link.absolutePath, kept.parentFile.absolutePath)
            .redirectErrorStream(true).start().waitFor()
        org.junit.Assume.assumeTrue("mklink /J is needed for this test", made == 0 && link.exists())
        val library = library(kept)

        runBlocking { VideoDeleteService(library, records, recycleBin) { true }.delete(listOf(File(folder, "Shows"))) }

        assertFalse(File(folder, "Shows").exists())
        assertTrue(kept.exists(), "what the junction pointed to is untouched")
        assertEquals(listOf("keep.mkv"), names(library))
    }

    @Test fun aWholeDriveOrShareIsNeverDeleted() {
        assertTrue(isWholeDrive(File("D:\\")))
        assertTrue(isWholeDrive(File("\\\\192.0.2.10\\videos")))
        assertFalse(isWholeDrive(File("D:\\Videos")))
        assertFalse(isWholeDrive(File("\\\\192.0.2.10\\videos\\Shows")))

        // An added folder can be a whole drive: Delete refuses it before anything is touched.
        val drive = File(folder.toPath().root.toString())
        val library = library(video("Clip.mkv"))
        val touched = mutableListOf<File>()
        val error = assertFailsWith<IOException> {
            runBlocking { VideoDeleteService(library, records, { touched += it }) { false }.delete(listOf(drive)) }
        }
        assertTrue(touched.isEmpty(), "nothing was sent to the Recycle Bin")
        assertTrue("whole drive" in error.message.orEmpty(), error.message)
        assertEquals(listOf("Clip.mkv"), names(library))
    }

    @Test fun aSelectionKeepsOnlyWhatIsStillInTheLibrary() {
        // After a delete, also one that stopped partway (review 6), the ticks of videos that left the library go.
        val gone = File(folder, "Shows\\a.mkv").path
        val left = File(folder, "Shows\\b.mkv").path
        val library = setOf(left.lowercase())

        assertEquals(setOf(left), stillInLibrary(setOf(gone, left), library))
        // The Folders page ticks "file:" keys among its folder keys; only those are looked at.
        assertEquals(setOf("dir:$folder", "file:$left"), stillInLibrary(setOf("dir:$folder", "file:$gone", "file:$left"), library, prefix = "file:"))
    }

    @Test fun theWarningSaysWhereThingsGo() {
        val clip = File(folder, "Clip.mkv")
        val shows = File(folder, "Shows")
        val isFolder: (File) -> Boolean = { it == shows }

        val pc = deleteWarning(listOf(clip), { false }, isFolder)
        assertEquals("Delete this video?", pc.title)
        assertEquals("“Clip.mkv” goes to the Recycle Bin.", pc.text)
        assertEquals("Delete", pc.confirm)

        val pcFolder = deleteWarning(listOf(shows), { false }, isFolder)
        assertEquals("Delete this folder?", pcFolder.title)
        assertEquals("“Shows” and everything inside it go to the Recycle Bin.", pcFolder.text)

        val net = deleteWarning(listOf(clip), { true }, isFolder)
        assertEquals("“Clip.mkv” is on a network drive, so it is deleted for good. This can't be undone.", net.text)
        assertEquals("Delete permanently", net.confirm)

        val netFolder = deleteWarning(listOf(shows), { true }, isFolder)
        assertEquals("“Shows” and everything inside it are on a network drive, so they are deleted for good. This can't be undone.", netFolder.text)
    }

    @Test fun theWarningForSeveralVideos() {
        val videos = (1..3).map { File(folder, "Clip $it.mkv") }

        val pc = deleteWarning(videos, { false }) { false }
        assertEquals("Delete 3 videos?", pc.title)
        assertEquals("They go to the Recycle Bin.", pc.text)
        assertEquals("Delete", pc.confirm)

        val net = deleteWarning(videos, { true }) { false }
        assertEquals("They are on a network drive, so they are deleted for good. This can't be undone.", net.text)
        assertEquals("Delete permanently", net.confirm)

        val mixed = deleteWarning(videos, { it.endsWith("Clip 1.mkv") }) { false }
        assertEquals("Some are on a network drive and are deleted for good. This can't be undone. The rest go to the Recycle Bin.", mixed.text)
        assertEquals("Delete permanently", mixed.confirm)
    }
}
