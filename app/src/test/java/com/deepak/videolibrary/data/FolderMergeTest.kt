package com.deepak.videolibrary.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** What "Merge into…" adds to a folder, and where a path points after a move on the drive. */
class FolderMergeTest {
    @Test fun aSelectedFolderIsKeptAsAFolder() {
        val picked = selectionMembers(setOf("Films/New", "Films/Top.mp4"), setOf("Films/New"))
        assertEquals(FolderMembers(listOf("Films/New"), listOf("Films/Top.mp4")), picked)
    }

    /** Found by a search, a folder and something in it can both be ticked: it goes along with its folder, once. */
    @Test fun whatASelectedFolderHoldsIsNotTakenTwice() {
        val picked = selectionMembers(
            setOf("Films/New", "Films/New/Deep", "Films/New/One.mp4", "Films/Newer/Two.mp4"),
            setOf("Films/New", "Films/New/Deep"),
        )
        assertEquals(FolderMembers(listOf("Films/New"), listOf("Films/Newer/Two.mp4")), picked)
    }

    @Test fun addingKeepsWhatTheFolderHas() {
        val all = FolderMembers(listOf("Old"), listOf("a.mp4")) + FolderMembers(listOf("New", "Old"), listOf("b.mp4", "a.mp4"))
        assertEquals(FolderMembers(listOf("Old", "New"), listOf("a.mp4", "b.mp4")), all)
    }

    @Test fun aVideoInsideAnAddedFolderIsNotListedOnItsOwnAsWell() {
        val all = FolderMembers(emptyList(), listOf("Films/One.mp4", "Filmset/Two.mp4")) + FolderMembers(listOf("Films"), emptyList())
        assertEquals(FolderMembers(listOf("Films"), listOf("Filmset/Two.mp4")), all)
        val whole = FolderMembers(listOf(""), emptyList()) + FolderMembers(emptyList(), listOf("Films/One.mp4"))
        assertEquals(FolderMembers(listOf(""), emptyList()), whole)
    }

    /** A folder added over one of its own folders takes its place; one added on its own stays a card of its own. */
    @Test fun anAddedFolderTakesInTheFoldersInsideIt() {
        val over = FolderMembers(listOf("Films/New", "Other"), emptyList()) + FolderMembers(listOf("Films"), emptyList())
        assertEquals(listOf("Other", "Films"), over.folders)
        val inside = FolderMembers(listOf("Films"), emptyList()) + FolderMembers(listOf("Films/New"), emptyList())
        assertEquals(listOf("Films", "Films/New"), inside.folders)
    }

    @Test fun aPathFollowsItsFolder() {
        assertEquals("B/A", movedPath("A", "A", "B/A"))
        assertEquals("B/A/x/y.mp4", movedPath("A/x/y.mp4", "A", "B/A"))
        assertEquals("Another/x.mp4", movedPath("Another/x.mp4", "A", "B/A"))
        assertEquals("", movedPath("", "A", "B/A"))
    }

    @Test fun whatIsTakenIsCountedInWords() {
        assertEquals("1 folder", countLabel(FolderMembers(listOf("a"), emptyList())))
        assertEquals("2 videos", countLabel(FolderMembers(emptyList(), listOf("a", "b"))))
        assertEquals("2 folders and 1 video", countLabel(FolderMembers(listOf("a", "b"), listOf("c"))))
    }

    // ---- What a list of ticks changes (Phase 6C, D-204) ----

    private fun films(numbers: IntRange) = numbers.map { "Many/%04d.mp4".format(it) }

    /** "Choose folders and files" was open while another device put a film in: "Done" leaves that one alone. */
    @Test fun aPickerChangesOnlyWhatWasTicked() {
        val opened = FolderMembers(listOf("A", "B"), listOf("x.mp4", "y.mp4"))
        val done = FolderMembers(listOf("B", "C"), listOf("y.mp4", "z.mp4"))
        val byNow = FolderMembers(listOf("A", "B", "Theirs"), listOf("x.mp4", "y.mp4", "theirs.mp4"))
        assertEquals(FolderMembers(listOf("B", "Theirs", "C"), listOf("y.mp4", "theirs.mp4", "z.mp4")), byNow.changed(opened, done))
        assertEquals("nothing ticked, nothing changed", byNow, byNow.changed(opened, opened))
        assertEquals("what another device took out stays out", FolderMembers(listOf("B"), emptyList()), FolderMembers(listOf("B"), emptyList()).changed(opened, opened))
    }

    /** What a chosen folder holds is shown with it. */
    @Test fun aTickedFolderTakesInItsVideosAndFolders() {
        val has = FolderMembers(listOf("Films/New", "Other"), listOf("Films/One.mp4", "Two.mp4"))
        val now = FolderMembers(listOf("Films", "Films/New", "Other"), listOf("Films/One.mp4", "Two.mp4"))
        assertEquals(FolderMembers(listOf("Films/New", "Other", "Films"), listOf("Two.mp4")), has.changed(has, now))
    }

    @Test fun addingStopsAtTheLimit() {
        val before = FolderMembers((1..99).map { "F$it" }, films(1..499))
        val more = FolderMembers(before.folders + listOf("New 1", "New 2"), before.files + listOf("a.mp4", "b.mp4"))
        assertEquals(FolderMembers(before.folders + "New 1", before.files + "a.mp4"), more.withinLimits(before))
    }

    @Test fun whatWasThereIsNeverCutOff() {
        val before = FolderMembers(listOf("A"), films(1..700))
        assertEquals(700, before.withinLimits(before).files.size)
        val ticked = before.changed(before, FolderMembers(listOf("A", "B"), before.files)).withinLimits(before)
        assertEquals(FolderMembers(listOf("A", "B"), before.files), ticked)
        // Above the limit nothing more goes in, and taking out works.
        val swapped = FolderMembers(listOf("A"), films(2..700) + "new.mp4")
        assertEquals(films(2..700), swapped.withinLimits(before).files)
    }

    /** Android 10 and 11 take 999 values in one query. */
    @Test fun aLongFolderIsReadInParts() {
        val long = FolderMembers((1..250).map { "F$it" }, films(1..1_201))
        val parts = long.parts()
        assertEquals(listOf(100 to 500, 100 to 500, 50 to 201), parts.map { it.folders.size to it.files.size })
        assertEquals(long, FolderMembers(parts.flatMap { it.folders }, parts.flatMap { it.files }))
        // Counts add the parts up, so what lies inside one of the folders is not in another part once more.
        val twice = FolderMembers(long.folders + "F1/Deep", long.files + listOf("F1/One.mp4", "F2/Deep/Two.mp4")).parts()
        assertEquals(parts, twice)
        assertEquals("the whole drive is all of it", listOf(FolderMembers(listOf(""), emptyList())), FolderMembers(long.folders + "", long.files).parts())
    }

    @Test fun whatAPersonCanChooseIsOnePart() {
        val most = FolderMembers((1..100).map { "F$it" }, films(1..500))
        assertEquals(listOf(most), most.parts())
        assertEquals(listOf(FolderMembers(emptyList(), emptyList())), FolderMembers(emptyList(), emptyList()).parts())
    }
}
