package com.deepak.videolibrary.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Away from home the folders come from the saved library (owner, 2026-12-17); wherever the drive answers, from the drive. */
class DriveListingTest {
    private fun video(path: String, size: Long = 1, modified: Long = 1) = VideoStamp(path, size, modified)

    private fun SavedFolders.names(path: String) = list(path).map { it.name }.sorted()

    private class DriveAsked : Exception()

    /** A listing whose drive gives itself away when it is asked: the connection needs the profile first. */
    private fun listing(reachable: Boolean, library: SavedFolders = SavedFolders(emptyList(), emptyList())): DriveListing =
        DriveListing(profile = { throw DriveAsked() }, reachable = { reachable }, saved = { library })

    @Test fun eachFolderHoldsItsOwnSubfoldersAndVideos() {
        val saved = SavedFolders(listOf(video("Films/Top.mp4", 70, 7), video("Films/New/Deep/Two.mp4"), video("Loose.mp4")), emptyList())
        assertEquals(listOf("Films", "Loose.mp4"), saved.names(""))
        assertEquals(listOf("New", "Top.mp4"), saved.names("Films"))
        assertEquals(listOf("Deep"), saved.names("Films/New"))
        assertEquals(listOf("Two.mp4"), saved.names("Films/New/Deep"))
        assertEquals(emptyList<String>(), saved.names("Nowhere"))

        val top = saved.list("Films").single { it.name == "Top.mp4" }
        assertEquals(listOf(false, 70L, 7L), listOf(top.isDirectory, top.size, top.modified))
        assertTrue(saved.list("Films").single { it.name == "New" }.isDirectory)
    }

    @Test fun theServersFoldersShowAlsoWithoutVideos() {
        val saved = SavedFolders(listOf(video("Films/Top.mp4")), listOf("Films", "Films/Empty", "Shows/Season 1", ""))
        assertEquals(listOf("Films", "Shows"), saved.names(""))
        assertEquals(listOf("Empty", "Top.mp4"), saved.names("Films"))
        assertEquals(listOf("Season 1"), saved.names("Shows"))
    }

    /** Rows an earlier drive scan made keep that scan's letters: their folder must not show twice, nor lose its videos. */
    @Test fun aFolderInOtherLettersIsTheOneItsVideosAreIn() {
        val saved = SavedFolders(listOf(video("films/Top.mp4")), listOf("Films"))
        assertEquals(listOf("films"), saved.names(""))
        assertEquals(listOf("Top.mp4"), saved.names("films"))
    }

    @Test fun videosOnThePhoneAreNotOnTheDrive() {
        assertEquals(emptyList<String>(), SavedFolders(listOf(video("content://media/external/video/7")), emptyList()).names(""))
    }

    @Test fun awayTheSavedLibraryIsReadAndTheDriveNeverAsked() = runBlocking {
        val away = listing(reachable = false, SavedFolders(listOf(video("Films/Top.mp4")), emptyList()))
        assertEquals(listOf("Films") to true, away.read { folders -> folders.list("").map { it.name } to folders.saved })
        assertTrue(away.fromSaved.value)
    }

    @Test fun whereTheDriveAnswersItIsRead() = runBlocking {
        val home = listing(reachable = true)
        try {
            home.read { it.list("") }
            fail("the drive was not asked")
        } catch (asked: DriveAsked) {
            assertFalse(home.fromSaved.value)
        }
    }

    /** Home again, or the tunnel is up: the next listing is the drive's. */
    @Test fun eachListingLooksAgainWhetherTheDriveAnswers() = runBlocking {
        var reachable = false
        val listing = DriveListing(profile = { throw DriveAsked() }, reachable = { reachable }, saved = { SavedFolders(emptyList(), emptyList()) })
        listing.read { it.list("") }
        assertTrue(listing.fromSaved.value)
        reachable = true
        assertTrue(runCatching { listing.read { it.list("") } }.exceptionOrNull() is DriveAsked)
        assertFalse(listing.fromSaved.value)
    }

    @Test fun aWholeFolderIsEveryFileBeneathItButHiddenOnes() = runBlocking {
        val away = listing(
            reachable = false,
            SavedFolders(listOf(video("Films/A/One.mp4", 1), video("Films/A/B/Two.mp4", 2), video("Films/A/.trash/Old.mp4", 3), video("Films/C/Three.mp4", 4)), emptyList()),
        )
        assertEquals(setOf("Films/A/One.mp4" to 1L, "Films/A/B/Two.mp4" to 2L), away.filesBeneath("Films/A", limit = 10).toSet())
        assertEquals(1, away.filesBeneath("Films/A", limit = 1).size)
        assertEquals(3, away.filesBeneath("", limit = 10).size)
    }
}
