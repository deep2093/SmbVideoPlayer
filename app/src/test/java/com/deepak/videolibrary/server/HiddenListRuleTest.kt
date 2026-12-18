package com.deepak.videolibrary.server

import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.HiddenPresence
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which hides Settings' Hidden list shows (D-134). */
class HiddenListRuleTest {
    private fun row(kind: String, target: String, present: Boolean) = HiddenPresence(HiddenItem("nas/share", kind, target, target), present)

    /** The server covers everything under "Films". */
    private val covers: (String) -> Boolean = { it == "Films" || it.startsWith("Films/") }

    private fun shown(rows: List<HiddenPresence>, attached: Boolean = true) = hiddenListShown(rows, attached, covers).map { it.target }

    @Test fun notAttachedShowsEveryRow() {
        val rows = listOf(row("FILE", "Films/gone.mkv", false), row("DIRECTORY", "Films/Old", false), row("GROUP", "g", true))
        assertEquals(listOf("Films/gone.mkv", "Films/Old", "g"), shown(rows, attached = false))
    }

    @Test fun attachedLeavesOutAFileTheLibraryLostWhereTheServerLooks() {
        assertEquals(emptyList<String>(), shown(listOf(row("FILE", "Films/gone.mkv", false))))
    }

    @Test fun attachedKeepsAFileOutsideTheServersFolders() {
        assertEquals(listOf("Other/new.mkv"), shown(listOf(row("FILE", "Other/new.mkv", false))))
    }

    @Test fun attachedKeepsFilesAndFoldersTheLibraryHas() {
        val rows = listOf(row("FILE", "Films/here.mkv", true), row("DIRECTORY", "Films/Kept", true))
        assertEquals(listOf("Films/here.mkv", "Films/Kept"), shown(rows))
    }

    @Test fun attachedLeavesOutAFolderTheLibraryLostWhereTheServerLooks() {
        assertEquals(emptyList<String>(), shown(listOf(row("DIRECTORY", "Films/Old", false))))
    }

    @Test fun groupAndMatchHidesAlwaysShow() {
        val rows = listOf(row("GROUP", "Films/g", false), row("MATCH", "7", false))
        assertEquals(listOf("Films/g", "7"), shown(rows))
    }

    @Test fun theOrderIsKept() {
        val rows = listOf(
            row("MATCH", "7", true),
            row("FILE", "Films/gone.mkv", false),
            row("FILE", "Films/b.mkv", true),
            row("FILE", "Other/a.mkv", false),
        )
        assertEquals(listOf("7", "Films/b.mkv", "Other/a.mkv"), shown(rows))
    }
}
