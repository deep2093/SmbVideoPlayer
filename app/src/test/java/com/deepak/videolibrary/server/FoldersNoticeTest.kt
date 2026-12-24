package com.deepak.videolibrary.server

import com.skywing.api.LeftOut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Phase 6C (D-200, D-206): the note when the folders of all devices come together, and what stayed here. */
class FoldersNoticeTest {
    private val back = "Settings > Backup can put this device's folders back as they were."

    @Test fun nothingMet() {
        assertEquals("Your folders are on SkyWing Server now. Your other devices show the same ones.\n$back", foldersNotice(FirstShare(0), emptyList()))
    }

    @Test fun someBecameOne() {
        assertEquals(
            "The folders of your devices are together now. Folders with the same name became one (3). What was hidden on one device is hidden on all.\n$back",
            foldersNotice(FirstShare(3), emptyList()),
        )
    }

    @Test fun noNoteWithoutNews() {
        assertNull(foldersNotice(null, emptyList()))
        assertNull("nothing that could be named", foldersNotice(null, listOf(LeftOut("folder", "not_valid", id = "x"))))
    }

    /** By its own name; a film or a drive folder by the last part of its path. Five names, then how many more. */
    @Test fun whatStaysOnThisDevice() {
        val left = listOf(
            LeftOut("folder", "full", "f1", "Sample A"), LeftOut("group", "not_valid", name = "Sample B"),
            LeftOut("film", "no_film", name = "Filed", path = "Films/Sample C.mp4"), LeftOut("member", "no_path", "f1", path = "Other/Sample D"),
            LeftOut("folder", "no_path", "f2", "Sample E", path = "Other/Drive folder"),
        )
        assertEquals("Only on this device: Sample A.", foldersNotice(null, left.take(1)))
        assertEquals("Only on this device: Sample A and Sample B.", foldersNotice(null, left.take(2)))
        assertEquals("Only on this device: Sample A, Sample B, Sample C.mp4, Sample D and Sample E.", foldersNotice(null, left))
        val more = left + (1..3).map { LeftOut("film", "full", name = "x", path = "Films/$it.mp4") }
        assertEquals("Only on this device: Sample A, Sample B, Sample C.mp4, Sample D, Sample E and 3 more.", foldersNotice(null, more))
        assertEquals("each name once", "Only on this device: Sample A.", foldersNotice(null, left.take(1) + left.take(1)))
    }

    @Test fun whatIsInNoFolderAnyMore() {
        val left = listOf(LeftOut("member", "full", "f1", path = "Films/Sample C.mp4"), LeftOut("title", "not_valid", "f1", name = "sample"))
        assertEquals("Left out of their folder: Sample C.mp4 and sample.", foldersNotice(null, left))
    }

    /** No loss: the film or subfolder has a name, the other device's. */
    @Test fun namesOfTheOtherDevice() {
        val left = listOf(LeftOut("film", "other_name", name = "Mine", path = "Films/1.mp4"), LeftOut("title", "other_name", "f1", "sample"))
        assertEquals("2 names are the ones from your other device.", foldersNotice(null, left))
        assertEquals("1 name is the one from your other device.", foldersNotice(null, left.take(1)))
    }

    @Test fun deletedOnAnotherDevice() {
        assertEquals("Deleted on your other device, and here now, too: Sample A.", foldersNotice(null, listOf(LeftOut("folder", DELETED, "f", "Sample A"))))
    }

    @Test fun allOfItTogether() {
        val left = listOf(LeftOut("film", "other_name", name = "Mine"), LeftOut("folder", "full", "f", "Sample A"))
        assertEquals(
            "Your folders are on SkyWing Server now. Your other devices show the same ones.\n$back\nOnly on this device: Sample A.\n1 name is the one from your other device.",
            foldersNotice(FirstShare(0), left),
        )
    }
}
