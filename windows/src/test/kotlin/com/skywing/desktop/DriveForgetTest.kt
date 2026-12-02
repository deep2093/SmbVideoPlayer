package com.skywing.desktop

import com.skywing.desktop.artwork.ArtworkKeys
import com.skywing.desktop.network.DriveForget
import com.skywing.desktop.network.ForgetResult
import com.skywing.desktop.network.SmbFailure
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * M4: one job forgets a drive for Replace and Remove. Every store sits in a temporary folder, the saved drives in the
 * isolated test preferences, and the lambdas that reach the live app are fakes. Documentation addresses only.
 */
class DriveForgetTest {
    private val folder: Path = Files.createTempDirectory("skywing-drive-forget")
    private val profiles = WindowsShareProfileStore()
    private val saved = mutableListOf<String>()

    @AfterTest fun cleanUp() {
        saved.forEach { runCatching { profiles.delete(it) } }
        ShareHosts.register(drive, "")
        ShareHosts.register(near, "")
        ShareHosts.remember("192.0.2.250", "192.0.2.250")
        folder.toFile().deleteRecursively()
    }

    private val drive = """\\192.0.2.250\USB"""
    private val near = """\\192.0.2.250\USB2"""
    private val other = """\\198.51.100.5\Media"""

    private fun under(root: String, name: String) = "$root\\Movies\\$name"

    private fun save(name: String, primary: String) {
        saved += name
        profiles.save(WindowsShareProfile(name, primary, ""))
    }

    private fun names() = profiles.load().map { it.name }

    private inner class Fixture {
        val index = WindowsMediaIndex(folder.resolve("media-index.bin"))
        val historyFile: Path = folder.resolve("history.json")
        val history = WindowsPlaybackHistoryStore(historyFile, legacy = { null })
        val watched = WindowsWatchedStore(folder.resolve("watched.json"))
        val news = NewVideoStore(folder.resolve("new-videos.json"))
        val lengths = VideoLengthStore(folder.resolve("lengths.json"))
        val organizer: Organizer
        val thumbnailKeys = mutableListOf<String>()
        val artworkRoots = mutableListOf<String>()
        val artworkKeys = mutableListOf<String>()
        val viewRoots = mutableListOf<String>()
        val signOuts = mutableListOf<Pair<String, Boolean>>()
        /** The saved drives as each sign-out found them. */
        val listedAtSignOut = mutableListOf<List<String>>()
        var signOutFailure: Exception? = null
        val order = mutableListOf<String>()
        var foldersAnswer = true

        init {
            val organizerStore = FolderOrganizerStore(folder.resolve("folders.bin"))
            organizerStore.save(
                OrganizerData(
                    own = listOf(OwnFolder("o1", "Mine", files = listOf(under(drive, "a.mp4"), under(other, "o.mp4")))),
                    match = listOf(
                        MatchFolder("m1", "On the drive", "", sourcePath = under(drive, "Series")),
                        MatchFolder("m2", "On the other", "", sourcePath = under(other, "Series")),
                    ),
                ),
            )
            organizer = Organizer(organizerStore)
            seed(drive, "smb-usb", "USB", "a.mp4", "b.mp4")
            seed(near, "smb-near", "Near", "n.mp4")
            seed(other, "smb-other", "Media", "o.mp4")
        }

        fun entries(root: String) = index.load().filter { it.path.startsWith("$root\\") }

        private fun seed(root: String, id: String, name: String, vararg videos: String) {
            index.replaceSource(id, "SMB", name, videos.map { FoundVideo(File(under(root, it)), 10, 1000) })
            val files = videos.map { File(under(root, it)) }
            files.forEach { history.saveProgress(it, 30.0, 100.0) }
            watched.mark(files)
            news.add(files.map { it.path })
            videos.forEach { lengths.record(ThumbnailStore.keyOf(under(root, it), 1000), 60.0) }
            lengths.flush()
        }

        fun lengthOf(root: String, video: String) =
            VideoLengthStore(folder.resolve("lengths.json")).get(ThumbnailStore.keyOf(under(root, video), 1000))

        fun forget(index: WindowsMediaIndex = this.index) = DriveForget(
            index = index, history = history, watched = watched, news = news, lengths = lengths,
            thumbnails = { keys -> order += "thumbnails"; thumbnailKeys += keys; keys.size },
            artwork = { root -> order += "artwork"; artworkRoots += root; 0 },
            clearArtwork = { keys -> artworkKeys += keys },
            matchFolders = { root -> organizer.matchFolderIdsOn(root) },
            folders = { root -> order += "folders"; foldersAnswer && organizer.forgetDrive(root) },
            views = { root -> order += "views"; viewRoots += root },
            profiles = profiles,
            signOut = { root, keep ->
                order += "signOut"
                signOuts += root to keep
                listedAtSignOut += names()
                signOutFailure?.let { throw it }
            },
        )
    }

    @Test fun forgetRemovesEverythingUnderTheRoot() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        val keys = listOf("a.mp4", "b.mp4").map { ThumbnailStore.keyOf(under(drive, it), 1000) }

        val result = f.forget().forget(drive, "USB")

        assertEquals(ForgetResult.Done(2), result)
        assertTrue(f.entries(drive).isEmpty())
        assertNull(f.lengthOf(drive, "a.mp4"))
        assertNull(f.lengthOf(drive, "b.mp4"))
        assertEquals(keys.toSet(), f.thumbnailKeys.toSet())
        assertEquals(listOf(drive), f.artworkRoots)
        assertEquals(listOf(drive), f.viewRoots)
        assertTrue(f.history.load().none { it.path.startsWith(drive + "\\") })
        assertTrue(f.watched.load().none { it.startsWith(drive.lowercase() + "\\") })
        assertTrue(f.news.snapshot().firstSeen.keys.none { it.startsWith(drive.lowercase() + "\\") })
        assertEquals(listOf("m2"), f.organizer.data.match.map { it.id })
        assertFalse("USB" in names())
        assertEquals(listOf(drive to false), f.signOuts)
        assertEquals(listOf("folders", "views", "artwork", "thumbnails", "signOut"), f.order)
    }

    @Test fun otherDrivesAreUntouched() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        save("Near", near)
        save("Media", other)

        f.forget().forget(drive, "USB")

        assertEquals(1, f.entries(near).size)
        assertEquals(1, f.entries(other).size)
        assertEquals(60.0, f.lengthOf(near, "n.mp4"))
        assertEquals(60.0, f.lengthOf(other, "o.mp4"))
        assertEquals(2, f.history.load().size)
        assertEquals(2, f.watched.load().size)
        assertEquals(2, f.news.snapshot().firstSeen.size)
        assertTrue("Near" in names() && "Media" in names())
        assertEquals(listOf(under(other, "o.mp4")), f.organizer.data.own.single().files)
    }

    @Test fun anUnreadableStoreStopsBeforeTheSavedDriveGoes() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        Files.delete(f.historyFile)
        Files.createDirectory(f.historyFile)

        val result = f.forget().forget(drive, "USB")

        assertEquals(ForgetResult.Stopped("SkyWing couldn't finish forgetting USB. Try again."), result)
        assertTrue("USB" in names())
        assertEquals(2, f.entries(drive).size, "the index entries go last, so a re-run can still find the keys")
        assertTrue(f.signOuts.isEmpty())
    }

    @Test fun anUnreadableFolderListStopsFirst() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        f.foldersAnswer = false

        val result = f.forget().forget(drive, "USB")

        assertEquals(ForgetResult.Stopped("SkyWing couldn't finish forgetting USB. Try again."), result)
        assertEquals(listOf("folders"), f.order)
        assertEquals(2, f.entries(drive).size)
        assertTrue("USB" in names())
    }

    @Test fun aStoppedForgetFinishesWhenRunAgain() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        Files.delete(f.historyFile)
        Files.createDirectory(f.historyFile)
        assertTrue(f.forget().forget(drive, "USB") is ForgetResult.Stopped)
        Files.delete(f.historyFile)

        val result = f.forget().forget(drive, "USB")

        assertEquals(ForgetResult.Done(2), result)
        assertTrue(f.entries(drive).isEmpty())
        assertNull(f.lengthOf(drive, "a.mp4"))
        assertFalse("USB" in names())
        assertEquals(1, f.signOuts.size)
    }

    // Final review F3: the saved drive goes last (design 5.4), after the sign-out, so a stop in between leaves it listed.
    @Test fun theSavedDriveIsStillListedWhileItSignsOut() = runBlocking {
        val f = Fixture()
        save("USB", drive)

        f.forget().forget(drive, "USB")

        assertEquals(listOf(listOf("USB")), f.listedAtSignOut)
        assertFalse("USB" in names())
    }

    // R19: a sign-out that fails doesn't trap the drive in the list; the failure is the page's note, never a crash.
    @Test fun aFailedSignOutStillForgetsTheDriveWithANote() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        f.signOutFailure = SmbFailure(5)

        val result = f.forget().forget(drive, "USB")

        assertEquals(ForgetResult.Done(2, SmbFailure(5).message), result)
        assertFalse("USB" in names())
        assertTrue(f.entries(drive).isEmpty())
    }

    @Test fun theServerSignInStaysWhileAnotherDriveUsesIt() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        save("Near", near)

        f.forget().forget(drive, "USB")

        assertEquals(listOf(drive to true), f.signOuts)
    }

    @Test fun theServerSignInGoesWhenNoOtherDriveUsesIt() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        save("Media", other)

        f.forget().forget(drive, "USB")

        assertEquals(listOf(drive to false), f.signOuts)
    }

    @Test fun replacingOnTheSameServerKeepsItsSignIn() = runBlocking {
        val f = Fixture()
        save("USB", drive)

        f.forget().forget(drive, "USB", nextHost = "192.0.2.250")

        assertEquals(listOf(drive to true), f.signOuts)
    }

    @Test fun forgetIsRefusedWhileItsVideoPlays() {
        val forget = Fixture().forget()

        assertEquals("Stop the video from USB first.", forget.blockedBy(File(under(drive, "a.mp4")), drive, "USB"))
        assertNull(forget.blockedBy(File(under(other, "o.mp4")), drive, "USB"))
        assertNull(forget.blockedBy(File(under(near, "n.mp4")), drive, "USB"))
        assertNull(forget.blockedBy(null, drive, "USB"))
    }

    @Test fun aSyncDoesNotBringTheDriveBack() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        f.forget().forget(drive, "USB")

        val brought = f.index.replaceSource("smb-usb", "SMB", "USB", listOf(FoundVideo(File(under(drive, "a.mp4")), 10, 1000)), onlyIfPresent = true)

        assertFalse(brought)
        assertTrue(f.entries(drive).isEmpty())
    }

    @Test fun doneCountsTheVideos() = runBlocking {
        val f = Fixture()

        assertEquals(ForgetResult.Done(1), f.forget().forget(near, "Near"))
        assertEquals(ForgetResult.Done(0), f.forget().forget(near, "Near"))
    }

    @Test fun aMatchFolderOnTheDriveLosesItsCover() = runBlocking {
        val f = Fixture()
        assertEquals(listOf("m1"), f.organizer.matchFolderIdsOn(drive))

        f.forget().forget(drive, "USB")

        assertEquals(listOf(ArtworkKeys.matchFolder("m1")), f.artworkKeys)
        assertTrue(f.organizer.matchFolderIdsOn(drive).isEmpty())
    }

    @Test fun anUnreadableIndexStopsBeforeAnythingGoes() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        val locked = Files.createDirectory(folder.resolve("locked-index.bin"))

        val result = f.forget(WindowsMediaIndex(locked)).forget(drive, "USB")

        assertEquals(ForgetResult.Stopped("SkyWing couldn't finish forgetting USB. Try again."), result)
        assertTrue("USB" in names())
        assertTrue(f.order.isEmpty())
        assertTrue(f.signOuts.isEmpty())
    }

    @Test fun anotherDriveOnTheServerKeepsItsOtherAddresses() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        saved += "Near"
        profiles.save(WindowsShareProfile("Near", near, "192.0.2.249"))
        ShareHosts.register(drive, "192.0.2.248")
        ShareHosts.register(near, "192.0.2.249")

        f.forget().forget(drive, "USB")

        assertEquals("""\\192.0.2.250\USB2\x""", ShareHosts.canonical("""\\192.0.2.249\USB2\x"""))
    }

    // Final review F1: the drives left on the server put back all their other addresses, not the last one's.
    @Test fun theDrivesLeftOnTheServerKeepAllTheirOtherAddresses() = runBlocking {
        val f = Fixture()
        saved += listOf("Near", "Plain")
        profiles.save(WindowsShareProfile("Near", near, "192.0.2.249"))
        profiles.save(WindowsShareProfile("Plain", """\\192.0.2.250\Plain""", ""))
        save("USB", drive)
        ShareHosts.register(drive, "192.0.2.249")

        f.forget().forget(drive, "USB")

        assertEquals(listOf("192.0.2.249"), ShareHosts.othersOf("192.0.2.250"))
    }

    @Test fun theLastDriveOnAServerClearsItsOtherAddresses() = runBlocking {
        val f = Fixture()
        save("USB", drive)
        ShareHosts.register(drive, "192.0.2.248")
        ShareHosts.remember("192.0.2.250", "192.0.2.248")

        f.forget().forget(drive, "USB")

        assertEquals("""\\192.0.2.248\USB\x""", ShareHosts.canonical("""\\192.0.2.248\USB\x"""))
        assertNull(ShareHosts.lastAnswered("192.0.2.250"))
    }
}
