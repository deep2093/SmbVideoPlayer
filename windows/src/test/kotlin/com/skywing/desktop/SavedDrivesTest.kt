package com.skywing.desktop

import com.skywing.desktop.network.ReplaceChoice
import com.skywing.desktop.network.SavedDrives
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M4: saved drives keep their sign-in kind, library-only drives become saved drives, and the dialog's rules
 * (already a drive, name taken, same server, Replace choices). The drives live in a unique test preferences node and
 * the library in a temporary folder. Documentation addresses only.
 */
class SavedDrivesTest {
    private val nodeName = "test-saved-drives-" + System.nanoTime()
    private val store = WindowsShareProfileStore(nodeName)
    private val folder: Path = Files.createTempDirectory("skywing-saved-drives")

    @AfterTest fun cleanUp() {
        val parent = Preferences.userNodeForPackage(WindowsShareProfileStore::class.java)
        if (parent.nodeExists(nodeName)) parent.node(nodeName).removeNode()
        parent.flush()
        folder.toFile().deleteRecursively()
    }

    private fun node() = Preferences.userNodeForPackage(WindowsShareProfileStore::class.java).node(nodeName)

    private fun entry(path: String, id: String, name: String) = WindowsMediaEntry(path, id, "SMB", name, 1, 2)

    private fun drive(name: String, primary: String, alternate: String = "", signIn: SignInKind = SignInKind.WINDOWS) =
        WindowsShareProfile(name, primary, alternate, signIn)

    private val none: (String) -> List<String> = { emptyList() }

    @Test fun oldProfilesLoadAsWindowsSignIn() {
        node().apply { put("count", "1"); put("name.0", "Old"); put("primary.0", """\\192.0.2.10\Movies"""); put("alternate.0", "") }
        assertEquals(listOf(drive("Old", """\\192.0.2.10\Movies""")), store.load())
        assertEquals(SignInKind.WINDOWS, store.load().single().signIn)
    }

    @Test fun theSignInKindIsSaved() {
        store.save(drive("A", """\\192.0.2.10\A""", signIn = SignInKind.GUEST))
        store.save(drive("B", """\\192.0.2.11\B""", signIn = SignInKind.PASSWORD))
        store.save(drive("C", """\\192.0.2.12\C"""))
        assertEquals(listOf(SignInKind.GUEST, SignInKind.PASSWORD, SignInKind.WINDOWS), store.load().map { it.signIn })
        // Deleting a drive keeps each kind with its own drive.
        store.delete("A")
        assertEquals(listOf("B" to SignInKind.PASSWORD, "C" to SignInKind.WINDOWS), store.load().map { it.name to it.signIn })
        // A saved drive replaced by name takes its new kind.
        store.save(drive("b", """\\192.0.2.11\B""", signIn = SignInKind.GUEST))
        assertEquals(listOf("C" to SignInKind.WINDOWS, "b" to SignInKind.GUEST), store.load().map { it.name to it.signIn })
    }

    @Test fun libraryDrivesBecomeSavedDrives() {
        val index = listOf(
            entry("""\\192.0.2.10\Movies\a.mkv""", "SMB:films", "Films"),
            entry("""\\192.0.2.10\Movies\b.mkv""", "SMB:films", "Films"),
            entry("""\\192.0.2.20\Shows\c.mkv""", "SMB:shows", "Shows"),
            WindowsMediaEntry("""C:\Videos\d.mkv""", "PC:videos", "PC", "Videos", 1, 2),
        )
        val adopted = store.adoptLibraryDrives(index)
        assertEquals(
            listOf(drive("Films", """\\192.0.2.10\Movies"""), drive("Shows", """\\192.0.2.20\Shows""")),
            adopted,
        )
        assertEquals(adopted, store.load(), "they are saved")
        assertTrue(adopted.all { it.signIn == SignInKind.WINDOWS })
    }

    @Test fun aSavedDriveIsNotAdoptedTwice() {
        store.save(drive("Mine", """\\192.0.2.10\movies\""", signIn = SignInKind.PASSWORD))
        val index = listOf(entry("""\\192.0.2.10\Movies\a.mkv""", "SMB:films", "Films"))
        assertEquals(listOf(drive("Mine", """\\192.0.2.10\movies\""", signIn = SignInKind.PASSWORD)), store.adoptLibraryDrives(index))
        assertEquals(1, store.load().size)
        // Running it again changes nothing.
        assertEquals(1, store.adoptLibraryDrives(index).size)
    }

    @Test fun aTakenNameGetsANumber() {
        store.save(drive("Films", """\\192.0.2.99\Other"""))
        val index = listOf(
            entry("""\\192.0.2.10\Movies\a.mkv""", "SMB:films", "films"),
            entry("""\\192.0.2.11\Movies\a.mkv""", "SMB:films2", "Films"),
        )
        assertEquals(listOf("Films", "films (2)", "Films (3)"), store.adoptLibraryDrives(index).map { it.name })
    }

    @Test fun adoptingStopsAtTheTwentyDriveLimit() {
        repeat(19) { store.save(drive("D$it", """\\192.0.2.${it + 100}\S""")) }
        val index = listOf(
            entry("""\\192.0.2.10\A\a.mkv""", "SMB:a", "A"),
            entry("""\\192.0.2.11\B\a.mkv""", "SMB:b", "B"),
        )
        val adopted = store.adoptLibraryDrives(index)
        assertEquals(20, adopted.size)
        assertEquals("A", adopted.last().name)
        assertEquals(20, store.load().size)
    }

    @Test fun theSameShareIsAlreadyADrive() {
        val profiles = listOf(drive("Films", """\\192.0.2.10\Movies"""))
        assertEquals("Films", SavedDrives.alreadyADrive("""\\192.0.2.10\movies\""", profiles, none))
        assertEquals("Films", SavedDrives.alreadyADrive("""\\192.0.2.10\MOVIES""", profiles, none))
        assertNull(SavedDrives.alreadyADrive("""\\192.0.2.10\Shows""", profiles, none))
        assertNull(SavedDrives.alreadyADrive("""\\192.0.2.10\Movies2""", profiles, none))
        assertNull(SavedDrives.alreadyADrive("""\\192.0.2.77\Movies""", profiles, none))
    }

    @Test fun anOtherAddressIsAlreadyADrive() {
        val profiles = listOf(
            drive("Films", """\\nas.invalid\Movies""", alternate = "192.0.2.249"),
            drive("Shows", """\\198.51.100.5\Shows"""),
        )
        assertEquals("Films", SavedDrives.alreadyADrive("""\\192.0.2.249\Movies""", profiles, none))
        assertNull(SavedDrives.alreadyADrive("""\\192.0.2.249\Shows""", profiles, none), "another share of that server")
        val others = { host: String -> if (host.equals("198.51.100.5", ignoreCase = true)) listOf("203.0.113.8") else emptyList() }
        assertEquals("Shows", SavedDrives.alreadyADrive("""\\203.0.113.8\shows""", profiles, others))
        assertNull(SavedDrives.alreadyADrive("""\\203.0.113.8\shows""", profiles, none))
    }

    @Test fun aTakenNameIsRefused() {
        val profiles = listOf(drive("Films", """\\192.0.2.10\Movies"""))
        assertTrue(SavedDrives.nameTaken("films", profiles))
        assertTrue(SavedDrives.nameTaken("  FILMS ", profiles))
        assertFalse(SavedDrives.nameTaken("Films 2", profiles))
        assertFalse(SavedDrives.nameTaken("Films", emptyList()))
    }

    @Test fun aDriveOnTheSameServerIsFound() {
        val films = drive("Films", """\\nas.invalid\Movies""", alternate = "192.0.2.249, 192.0.2.248")
        val shows = drive("Shows", """\\198.51.100.5\Shows""")
        val profiles = listOf(films, shows)
        assertEquals(films, SavedDrives.sameServer("NAS.invalid", profiles))
        assertEquals(films, SavedDrives.sameServer("192.0.2.248", profiles))
        assertEquals(shows, SavedDrives.sameServer("198.51.100.5", profiles))
        assertNull(SavedDrives.sameServer("203.0.113.1", profiles))
    }

    @Test fun replaceChoicesCountVideos() {
        val profiles = listOf(drive("Films", """\\192.0.2.10\Movies"""), drive("Empty", """\\192.0.2.20\Shows"""))
        val index = listOf(
            entry("""\\192.0.2.10\Movies\a.mkv""", "SMB:films", "Films"),
            entry("""\\192.0.2.10\movies\sub\b.mkv""", "SMB:films", "Films"),
            entry("""\\192.0.2.10\Movies2\c.mkv""", "SMB:other", "Other"),
            WindowsMediaEntry("""C:\Movies\d.mkv""", "PC:m", "PC", "M", 1, 2),
        )
        assertEquals(
            listOf(
                ReplaceChoice("Films", """\\192.0.2.10\Movies""", 2),
                ReplaceChoice("Empty", """\\192.0.2.20\Shows""", 0),
            ),
            SavedDrives.replaceChoices(profiles, index),
        )
    }

    @Test fun renamingASourceKeepsItsVideos() {
        val index = WindowsMediaIndex(folder.resolve("media-index.bin"))
        index.replaceSource("SMB:old", "SMB", "Old", listOf(FoundVideo(File("""\\192.0.2.10\Movies\a.mkv"""), 1, 2), FoundVideo(File("""\\192.0.2.10\Movies\b.mkv"""), 3, 4)))
        index.replaceSource("SMB:other", "SMB", "Other", listOf(FoundVideo(File("""\\192.0.2.20\Shows\c.mkv"""), 5, 6)))
        val before = index.load()
        assertTrue(index.renameSource("SMB:old", "SMB:new", "New"))
        val after = index.load()
        val moved = after.filter { it.sourceId == "SMB:new" }
        assertEquals(before.filter { it.sourceId == "SMB:old" }.map { it.path }, moved.map { it.path }, "paths unchanged")
        assertTrue(moved.all { it.sourceName == "New" })
        assertEquals(before.filter { it.sourceId == "SMB:other" }, after.filter { it.sourceId == "SMB:other" }, "other sources untouched")
        assertEquals(0, after.count { it.sourceId == "SMB:old" })
        // It is saved.
        assertEquals(after, WindowsMediaIndex(folder.resolve("media-index.bin")).load())
        assertFalse(index.renameSource("SMB:old", "SMB:again", "Again"), "no entries under the old id")
        assertFalse(index.renameSource("SMB:new", "SMB:other", "Other"), "the new id already exists")
        assertEquals(after, index.load())
    }

    @Test fun aSavedDriveWithAFolderIsThatShare() {
        val profiles = listOf(drive("Films", """\\192.0.2.250\Movies\Sub""", alternate = "192.0.2.249"))
        assertEquals("Films", SavedDrives.alreadyADrive("""\\192.0.2.250\Movies""", profiles, none))
        assertEquals("Films", SavedDrives.alreadyADrive("""\\192.0.2.250\movies\""", profiles, none))
        assertEquals("Films", SavedDrives.alreadyADrive("""\\192.0.2.249\Movies""", profiles, none), "the other-address rule too")
        assertNull(SavedDrives.alreadyADrive("""\\192.0.2.250\Shows""", profiles, none))
    }

    @Test fun aLibraryDriveUnderASavedFolderIsNotAdopted() {
        store.save(drive("Films", """\\192.0.2.250\Movies\Sub"""))
        val index = listOf(entry("""\\192.0.2.250\Movies\Sub\a.mkv""", "SMB:films", "Films"))
        assertEquals(1, store.adoptLibraryDrives(index).size)
        assertEquals(1, store.load().size)
    }
}
