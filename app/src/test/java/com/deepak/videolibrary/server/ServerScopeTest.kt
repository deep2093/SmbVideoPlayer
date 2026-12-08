package com.deepak.videolibrary.server

import com.deepak.videolibrary.scan.GroupingRule
import com.deepak.videolibrary.scan.scanRoots
import com.skywing.client.skywing.PathMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerScopeTest {
    private val usbAtTop = PathMapping("USB", "")

    private fun scope(roots: List<String>, mapping: PathMapping = usbAtTop, rule: GroupingRule = GroupingRule.COMMA_OR_HYPHEN) =
        ServerScope(mapping, roots, rule)

    @Test fun mapsUnderTheStartFolder() {
        assertEquals("USB/Films/a.mkv", scope(listOf("USB/Films")).appPathOf("Films/a.mkv"))
    }

    @Test fun outsideEveryRootIsNull() {
        assertNull(scope(listOf("USB/Films")).appPathOf("Music/b.mkv"))
    }

    @Test fun extraRootsCount() {
        val s = scope(listOf("USB/Films", "USB/Music/Live"))
        assertEquals("USB/Music/Live/c.mkv", s.appPathOf("Music/Live/c.mkv"))
        assertNull(s.appPathOf("Music/d.mkv"))
    }

    @Test fun emptyRootCoversEverything() {
        assertEquals("USB/x/y.mkv", scope(listOf("")).appPathOf("x/y.mkv"))
    }

    @Test fun pathTheMappingDoesNotCoverIsNull() {
        assertNull(scope(listOf(""), PathMapping("USB", "Media")).appPathOf("Other/a.mkv"))
    }

    @Test fun rootBoundaryIsWholeSegments() {
        assertNull(scope(listOf("USB/Films")).appPathOf("Films2/a.mkv"))
    }

    /** The library's own scan writes paths under its start folder as the folder was typed; the server's must match. */
    @Test fun rootTypedInAnotherCaseStillMatches() {
        assertEquals("usb/films/a.mkv", scope(listOf("usb/films")).appPathOf("Films/a.mkv"))
        assertEquals("usb/films/Sub/B.mkv", scope(listOf("usb/films")).appPathOf("Films/Sub/B.mkv"))
    }

    @Test fun rootInAnotherUnicodeFormStillMatches() {
        val decomposed = "USB/Ciné"
        assertEquals("$decomposed/a.mkv", scope(listOf(decomposed)).appPathOf("Ciné/a.mkv"))
    }

    @Test fun theOutermostRootSpellsThePath() {
        assertEquals("usb/films/Set/a.mkv", scope(listOf("usb/films", "USB/FILMS/Set")).appPathOf("Films/Set/a.mkv"))
    }

    @Test fun sharePathRoundTrips() {
        val s = scope(listOf("USB/Films"))
        assertEquals("Films/a.mkv", s.sharePathOf("USB/Films/a.mkv"))
        assertEquals("USB/Films/a.mkv", s.appPathOf(s.sharePathOf("USB/Films/a.mkv")!!))
        assertNull(s.sharePathOf("USB/Music/a.mkv"))
    }

    @Test fun keyChangesWithMappingRootsOrRule() {
        val base = scope(listOf("USB/Films", "USB/Music"))
        val changed = listOf(
            scope(listOf("USB/Films", "USB/Music"), PathMapping("USB", "Media")),
            scope(listOf("USB/Films")),
            scope(listOf("USB/Films", "USB/Music"), rule = GroupingRule.FULL_NAME),
        )
        assertEquals(4, (changed.map { it.key } + base.key).toSet().size)
        assertEquals(base.key, scope(listOf("USB/Music", "USB/Films")).key)
    }

    @Test fun pathKeyIsComposedLowerCase() {
        assertEquals(pathKey("usb/ciné"), pathKey("USB/Ciné"))
    }

    @Test fun scanRootsKeepOnlyTheOutermostFolders() {
        assertEquals(listOf("USB/Films", "USB/Music"), scanRoots("USB/Films", listOf("USB/Films/Set", "USB/Music"), listOf("USB/Films")))
        assertEquals(listOf(""), scanRoots("", listOf("USB/Films"), emptyList()))
    }
}
