package com.skywing.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * M4: an update of one share scans only that share and doesn't count as the last full sync, and a sync never brings
 * back a share removed while it scanned. The shares are on `.invalid` hosts, which never answer; the index is a
 * temporary file.
 */
class LibrarySyncTest {
    private val folder = Files.createTempDirectory("skywing-library-sync-")

    @AfterTest
    fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    /** Review I1: a sync that scanned a share removed meanwhile (Remove or Replace) doesn't bring its videos back. */
    @Test
    fun aShareRemovedDuringAScanIsNotBroughtBack() {
        val index = WindowsMediaIndex(folder.resolve("media-index.bin"))
        val videos = listOf(FoundVideo(File("""\\share-a.invalid\Videos\a.mp4"""), 1, 1))
        index.replaceSource("SMB:test share a", "SMB", "Test share A", videos)
        index.removeWhere { it.sourceId == "SMB:test share a" }
        assertEquals(false, index.replaceSource("SMB:test share a", "SMB", "Test share A", videos, onlyIfPresent = true))
        assertTrue(index.load().isEmpty())
    }

    @Test
    fun aOneShareUpdateScansOnlyThatShare() {
        val index = WindowsMediaIndex(folder.resolve("media-index.bin"))
        index.replaceSource("SMB:test share a", "SMB", "Test share A", listOf(FoundVideo(File("""\\share-a.invalid\Videos\a.mp4"""), 1, 1)))
        index.replaceSource("SMB:test share b", "SMB", "Test share B", listOf(FoundVideo(File("""\\share-b.invalid\Videos\b.mp4"""), 1, 1)))
        val sync = LibrarySync(LibraryModel(index))
        val before = sync.lastSuccess

        sync.refresh("SMB:test share a")
        val deadline = System.currentTimeMillis() + 20_000
        while (sync.running && System.currentTimeMillis() < deadline) Thread.sleep(50)

        assertTrue(!sync.running, "the update finished")
        assertEquals(listOf("Test share A"), sync.problems.map { it.place })
        assertEquals(before, sync.lastSuccess)
    }
}
