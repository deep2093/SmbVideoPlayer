package com.skywing.desktop

import java.net.ServerSocket
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderOrganizerTest {
    @get:Rule val temp = TemporaryFolder()

    private fun entry(path: String, size: Long = 1, modified: Long = 1) =
        WindowsMediaEntry(path, "PC", "PC", "This PC", size, modified)

    private val library = listOf(
        entry("C:\\Videos\\Films\\Ava Stone, Mira Lake - Eyes.mp4", size = 10, modified = 5),
        entry("C:\\Videos\\Films\\Ava Stone - Night Run.mkv", size = 20, modified = 9),
        entry("C:\\Videos\\Films\\Old\\Leo Marsh movie part 2.mp4", size = 5, modified = 1),
        entry("C:\\Videos\\Other\\Peter - holiday.mp4"),
        entry("C:\\Videos\\Other\\Holiday with peter.mp4"),
    )

    @Test fun namesFollowTheThreeSwitches() {
        assertEquals(listOf("Ava Stone", "Mira Lake"), WindowsVirtualNames.of("Ava Stone, Mira Lake - Eyes.mp4"))
        assertEquals(listOf("Leo Marsh"), WindowsVirtualNames.of("Leo Marsh movie part 2.mp4"))
        assertEquals(listOf("Ava Stone, Mira Lake"), WindowsVirtualNames.of("Ava Stone, Mira Lake - Eyes.mp4", GroupingSwitches(splitAtCommas = false)))
        assertEquals(listOf("Leo Marsh Movie"), WindowsVirtualNames.of("Leo Marsh movie part 2.mp4", GroupingSwitches(firstTwoWords = false)))
    }

    /** Android's dash and comma sets: an en dash, an em dash, a minus sign, a wide comma and an ideographic comma. */
    @Test fun otherDashesAndCommasCountLikeTheirPlainOnes() {
        assertEquals(listOf("Jane Roe", "Mary Major"), WindowsVirtualNames.of("Jane Roe, Mary Major– Night Out - Studio- 23.07.22.mp4"))
        assertEquals(listOf("Mary Major"), WindowsVirtualNames.of("Mary Major — Scene.mp4"))
        assertEquals(listOf("Mary Major"), WindowsVirtualNames.of("Mary Major−Scene.mp4"))
        assertEquals(listOf("Jane Roe", "Mary Major"), WindowsVirtualNames.of("Jane Roe，Mary Major - Scene.mp4"))
        assertEquals(listOf("Jane Roe", "Mary Major"), WindowsVirtualNames.of("Jane Roe、Mary Major.mp4"))
        // The switches still decide: with the dash rule off, the long dash stays inside the name.
        assertEquals(listOf("Mary Major — Scene"), WindowsVirtualNames.of("Mary Major — Scene.mp4", GroupingSwitches(stopAtHyphen = false, firstTwoWords = false)))
        assertEquals(listOf("Jane Roe， Mary Major"), WindowsVirtualNames.of("Jane Roe， Mary Major - Scene.mp4", GroupingSwitches(splitAtCommas = false)))
    }

    @Test fun membersIncludeFolderContentsAndSingleFiles() {
        val shown = FolderLogic.members(listOf("c:\\videos\\films"), listOf("C:\\Videos\\Other\\Peter - holiday.mp4"), library)
        assertEquals(4, shown.size)
        assertFalse(FolderLogic.isWithin("C:\\Videos\\FilmsExtra\\a.mp4", "C:\\Videos\\Films"))
    }

    @Test fun selfFillingFoldersMatchNamesOrFolders() {
        assertEquals(2, FolderLogic.matchVideos(MatchFolder("1", "Peter", "peter"), library).size)
        assertEquals(2, FolderLogic.matchVideos(MatchFolder("2", "Films", "", "C:\\Videos\\Films", includeSubfolders = false), library).size)
        assertEquals(3, FolderLogic.matchVideos(MatchFolder("3", "Films", "", "C:\\Videos\\Films", includeSubfolders = true), library).size)
    }

    @Test fun virtualGroupsApplyRenamesHiddenAndHandFiling() {
        val set = VirtualSet("s", "Movies", folders = listOf("C:\\Videos\\Films"))
        val videos = FolderLogic.members(set.folders, set.files, library)
        val groups = FolderLogic.buildGroups(set, videos, GroupingSwitches(), emptyMap())
        assertEquals(setOf("ava stone", "mira lake", "leo marsh"), groups.map { it.identity }.toSet())
        assertEquals(2, groups.first { it.identity == "ava stone" }.videos.size)

        val renamed = set.copy(renames = mapOf("mira lake" to "Ava Stone"), hidden = setOf("leo marsh"))
        val joined = FolderLogic.buildGroups(renamed, videos, GroupingSwitches(), emptyMap())
        assertEquals(listOf("ava stone"), joined.map { it.identity })

        val filed = FolderLogic.buildGroups(set, videos, GroupingSwitches(), mapOf(library[2].path.lowercase() to "Favourites"))
        assertTrue(filed.any { it.identity == "favourites" })
        assertFalse(filed.any { it.identity == "leo marsh" })

        val bySize = FolderLogic.sorted(groups, "SIZE", descending = true)
        assertEquals("ava stone", bySize.first().identity)
    }

    @Test fun organizerSavesAndLoadsEverything() {
        val dir = temp.newFolder("skywing-folders").toPath()
        val store = FolderOrganizerStore(dir.resolve("folders.bin"))
        val organizer = Organizer(store) { listOf(WindowsCustomFolder("Old", listOf("C:\\Videos\\Other\\Peter - holiday.mp4"))) }
        assertEquals(listOf("Old"), organizer.data.own.map { it.name })

        val id = organizer.createOwn("Mine")!!
        organizer.setOwnMembers(id, listOf("C:\\Videos\\Films"), listOf("C:\\Videos\\Films\\Ava Stone - Night Run.mkv", "C:\\Videos\\Other\\Peter - holiday.mp4"))
        val setId = organizer.createSet("Movies")!!
        organizer.setSetMembers(setId, listOf("C:\\Videos\\Films"), emptyList())
        organizer.setDirectSetMembers(setId, listOf("\\\\server\\share\\films"), listOf(library[3].path))
        organizer.renameSubfolder(setId, "mira lake", "mira")
        organizer.addDriveFolders(listOf("C:\\Videos\\Films", "C:\\Videos\\Films"), includeSubfolders = true)
        organizer.createCollection("Peter")
        organizer.assign(listOf("C:\\Videos\\Other\\Holiday with peter.mp4"), "Peter")
        organizer.updatePrefs { it.copy(columns = 4, listMode = true, tabs = listOf(1, 0), tabNames = mapOf(1 to "Drive"), tallPages = setOf("custom"), videoCardSize = 210, folderCardSize = 170) }
        organizer.selectSort("SIZE")
        organizer.selectSort("SIZE")

        val again = Organizer(FolderOrganizerStore(dir.resolve("folders.bin")))
        val own = again.data.own.first { it.id == id }
        // A file inside a chosen folder is not kept twice.
        assertEquals(listOf("C:\\Videos\\Other\\Peter - holiday.mp4"), own.files)
        assertEquals(mapOf("mira lake" to "Mira"), again.data.sets.first().renames)
        assertEquals(listOf("\\\\server\\share\\films"), again.data.sets.first().directFolders)
        assertEquals(listOf(library[3].path), again.data.sets.first().directFiles)
        assertEquals(1, again.data.match.count { it.sourcePath != null })
        assertEquals(listOf(1, 0), again.data.prefs.tabs)
        assertEquals("Drive", again.data.prefs.tabName(1))
        // The old grid sizes and taller pages stay in the file, although the views no longer read them.
        assertEquals(4, again.data.prefs.columns)
        assertEquals(210, again.data.prefs.videoCardSize)
        assertEquals(170, again.data.prefs.folderCardSize)
        assertEquals(setOf("custom"), again.data.prefs.tallPages)
        assertTrue(again.data.prefs.descending)
        assertEquals("Peter", again.data.assignments["c:\\videos\\other\\holiday with peter.mp4"])

        again.deleteOwn(id)
        assertNull(again.data.own.firstOrNull { it.id == id })
        assertNull(again.createOwn("bad/name"))
    }

    @Test fun renamingASubfolderGivesItsNewIdentity() {
        val organizer = Organizer(FolderOrganizerStore(temp.newFolder("skywing-rename").toPath().resolve("folders.bin")))
        val setId = organizer.createSet("People")!!
        assertEquals("owen hale", organizer.renameSubfolder(setId, "owen pike", "owen  HALE"))
        assertEquals(mapOf("owen pike" to "Owen Hale"), organizer.data.sets.first().renames)
        // Renamed again, the name in the file names stays the key.
        assertEquals("owen vale", organizer.renameSubfolder(setId, "owen hale", "Owen Vale"))
        assertEquals(mapOf("owen pike" to "Owen Vale"), organizer.data.sets.first().renames)
        // A name that cannot be saved changes nothing and gives no identity.
        assertNull(organizer.renameSubfolder(setId, "owen vale", "bad/name"))
        assertEquals(mapOf("owen pike" to "Owen Vale"), organizer.data.sets.first().renames)
    }

    @Test fun renamingASubfolderIntoAnotherJoinsThemAndThePageDoesNotFollow() {
        val clips = listOf(entry("C:\\Clips\\Owen Pike - Harbour.mp4"), entry("C:\\Clips\\Mara Vale - Market.mp4"))
        val organizer = Organizer(FolderOrganizerStore(temp.newFolder("skywing-rename-join").toPath().resolve("folders.bin")))
        val setId = organizer.createSet("People")!!
        organizer.setSetMembers(setId, listOf("C:\\Clips"), emptyList())
        fun groups() = organizer.data.sets.first().let { FolderLogic.buildGroups(it, FolderLogic.members(it.folders, it.files, clips), GroupingSwitches(), emptyMap()) }
        val before = groups().map { it.identity }
        assertEquals(setOf("owen pike", "mara vale"), before.toSet())

        val renamed = organizer.renameSubfolder(setId, "owen pike", "Mara Vale")
        assertEquals("mara vale", renamed)
        assertEquals(listOf("mara vale" to 2), groups().map { it.identity to it.videos.size })
        assertNull(followRename("owen pike", renamed, before))
    }

    @Test fun moreVideosCanBeAddedToAnExistingVirtualSubfolder() {
        val dir = temp.newFolder("skywing-virtual-add").toPath()
        val path = dir.resolve("folders.bin")
        val organizer = Organizer(FolderOrganizerStore(path))
        val id = organizer.createSet("People")!!
        organizer.addToSetGroup(id, "Favourites", emptyList(), listOf(library[0].path), library)
        organizer.addToSetGroup(id, "Favourites", emptyList(), listOf(library[3].path), library)
        val saved = Organizer(FolderOrganizerStore(path)).data.sets.first { it.id == id }
        val videos = FolderLogic.members(saved.folders, saved.files, library)
        val favourites = FolderLogic.buildGroups(saved, videos, GroupingSwitches(), emptyMap()).first { it.identity == "favourites" }
        assertEquals(setOf(library[0].path, library[3].path), favourites.videos.map { it.path }.toSet())
    }

    @Test fun restoreSubfolderBringsBackOnlyThatOne() {
        val dir = temp.newFolder("skywing-restore-one").toPath()
        val path = dir.resolve("folders.bin")
        val organizer = Organizer(FolderOrganizerStore(path))
        val id = organizer.createSet("People")!!
        organizer.hideSubfolders(id, listOf("owen pike", "sam rowe"))
        organizer.restoreSubfolder(id, "owen pike")
        assertEquals(setOf("sam rowe"), organizer.data.sets.first { it.id == id }.hidden)
        assertEquals(setOf("sam rowe"), Organizer(FolderOrganizerStore(path)).data.sets.first { it.id == id }.hidden)
        organizer.restoreSubfolder(id, "someone else")
        assertEquals(setOf("sam rowe"), organizer.data.sets.first { it.id == id }.hidden)
    }

    @Test fun restoreSubfoldersBringsBackSeveralInOneCall() {
        val dir = temp.newFolder("skywing-restore-many").toPath()
        val path = dir.resolve("folders.bin")
        val organizer = Organizer(FolderOrganizerStore(path))
        val id = organizer.createSet("People")!!
        organizer.hideSubfolders(id, listOf("owen pike", "sam rowe", "ida lund"))
        organizer.restoreSubfolders(id, listOf("owen pike", "ida lund"))
        assertEquals(setOf("sam rowe"), organizer.data.sets.first { it.id == id }.hidden)
        assertEquals(setOf("sam rowe"), Organizer(FolderOrganizerStore(path)).data.sets.first { it.id == id }.hidden)
    }

    @Test fun cardSizesStepWithinTheirRange() {
        assertEquals(170, CardSizes.step(0, -1))
        assertEquals(470, CardSizes.step(420, 1))
        assertEquals(104, CardSizes.step(120, -1))
        assertEquals(88, CardSizes.step(88, -1))
        assertEquals(580, CardSizes.step(580, 1))
    }

    @Test fun driveFoldersBecomeVirtualFolders() {
        val organizer = Organizer(FolderOrganizerStore(temp.newFolder("skywing-drive-sets").toPath().resolve("folders.bin")))
        organizer.createSet("Movies")
        organizer.addDriveFoldersAsSets(listOf("D:\\Library\\Movies", "\\\\nas\\videos\\Clips"))
        val made = organizer.data.sets.filter { it.folders.isNotEmpty() }.sortedBy { it.name }
        assertEquals(
            listOf("Clips" to listOf("\\\\nas\\videos\\Clips"), "Movies (2)" to listOf("D:\\Library\\Movies")),
            made.map { it.name to it.folders },
            "one virtual folder per folder, named after it, with a number when the name is taken",
        )
        assertTrue(made.all { it.parentId == null })
        // A folder a virtual folder already reads on its own is not added again (any case).
        organizer.addDriveFoldersAsSets(listOf("d:\\library\\movies"))
        assertEquals(3, organizer.data.sets.size)
    }

    @Test fun aFolderCanBeTakenOutOfAVirtualFolder() {
        val organizer = Organizer(FolderOrganizerStore(temp.newFolder("skywing-take-out").toPath().resolve("folders.bin")))
        val id = organizer.createSet("Mix")!!
        organizer.setSetMembers(id, listOf("D:\\A", "D:\\B"), listOf("D:\\C\\clip.mp4"))
        organizer.setDirectSetMembers(id, listOf("\\\\nas\\x"), emptyList())
        organizer.removeSetFolder(id, "d:\\a")
        val set = organizer.data.sets.first { it.id == id }
        assertEquals(listOf("D:\\B"), set.folders)
        assertEquals(listOf("D:\\C\\clip.mp4"), set.files, "single videos stay")
        assertEquals(listOf("\\\\nas\\x"), set.directFolders, "what the main page shows as it is stays")
        // The last folder taken out, with nothing else chosen: the virtual folder is empty again.
        val only = organizer.createSet("One")!!
        organizer.setSetMembers(only, listOf("D:\\A"), emptyList())
        organizer.removeSetFolder(only, "D:\\A")
        assertTrue(organizer.data.sets.first { it.id == only }.isEmpty)
    }

    @Test fun otherAddressesAreTriedAndPathsKeepTheMainAddress() {
        assertEquals(listOf("192.168.71.249", "nas"), ShareHosts.parse("192.168.71.249, \\\\nas\\videos ; 192.168.71.249"))
        assertEquals(listOf("b", "a", "c"), ShareHosts.order("a", listOf("b", "c"), "B"))

        // Something listens on a local port for the "other address"; the main one points at a closed port.
        ServerSocket(0).use { open ->
            val closed = ServerSocket(0).let { val port = it.localPort; it.close(); port }
            val main = "127.0.0.1:$closed"
            val other = "127.0.0.1:${open.localPort}"
            ShareHosts.register("\\\\$main\\share", other)
            assertEquals(other, ShareHosts.resolve(main))
            val kept = "\\\\$main\\share\\film.mp4"
            assertEquals("\\\\$other\\share\\film.mp4", ShareHosts.reachable(kept))
            assertEquals(kept, ShareHosts.canonical(ShareHosts.reachable(kept)))
        }
    }
}
