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
}
