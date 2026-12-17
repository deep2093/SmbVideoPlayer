package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.skywing.api.ArtworkSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a choice made on this device is named on the server (Phase 3B, D-097). */
class ChoiceMappingTest {
    @Test fun everyModeHasItsWireName() {
        assertEquals("existing", wireMode(ArtworkMode.EXISTING, fromProvider = false))
        assertEquals("autoFrame", wireMode(ArtworkMode.FRAME, fromProvider = false))
        assertEquals("firstFrame", wireMode(ArtworkMode.FIRST_FRAME, fromProvider = false))
        assertEquals("collage", wireMode(ArtworkMode.COLLAGE, fromProvider = false))
        assertEquals("none", wireMode(ArtworkMode.NONE, fromProvider = false))
        assertEquals("custom", wireMode(ArtworkMode.CUSTOM, fromProvider = false))
        assertEquals("portrait", wireMode(ArtworkMode.PORTRAIT, fromProvider = true))
        assertEquals("custom", wireMode(ArtworkMode.PORTRAIT, fromProvider = false))
        for (mode in ArtworkMode.entries) assertTrue(wireMode(mode, false).isNotEmpty())
    }

    /** The portrait review plays a video from the folder it asks about (owner, 2026-12-15), so a server row must lead back to it. */
    @Test fun aServerFolderOrNameLeadsBackToTheAppsFolders() {
        val folders = mapOf("Films/Alpha" to "fld_1", "Films/Beta" to "fld_2")
        val names = mapOf("virtual:alpha" to "nam_1", "match:7" to "nam_1", "vset:3:beta" to "nam_2")
        assertEquals(listOf("original:Films/Alpha"), appKeysOf(ServerOwner("folder", "fld_1"), folders, names))
        assertEquals(listOf("virtual:alpha", "match:7"), appKeysOf(ServerOwner("name", "nam_1"), folders, names))
        assertEquals(emptyList<String>(), appKeysOf(ServerOwner("name", "nam_9"), folders, names))
        // A film is its own video: no folder to look in.
        assertEquals(emptyList<String>(), appKeysOf(ServerOwner("item", "itm_1"), folders, names))
    }

    @Test fun aFilmsProviderPictureIsCustom() {
        assertEquals("custom", coverModeFor(ServerOwner("item", "itm_1"), "portrait"))
        assertEquals("portrait", coverModeFor(ServerOwner("folder", "fld_1"), "portrait"))
        assertEquals("none", coverModeFor(ServerOwner("item", "itm_1"), "none"))
    }

    @Test fun appKeysMapToOwners() {
        assertEquals("item", ownerKindOf("video:7"))
        assertEquals("folder", ownerKindOf("original:Films/Set"))
        assertEquals("name", ownerKindOf("vset:s1:Sample"))
        assertEquals("name", ownerKindOf("virtual:Group"))
        assertEquals("name", ownerKindOf("own:3"))
        assertEquals("name", ownerKindOf("match:4"))
        assertNull(ownerKindOf("vset:s1"))
    }

    @Test fun unknownTargetIsNull() {
        assertNull(ownerKindOf("somewhere:else"))
        assertNull(ownerKindOf(""))
    }

    @Test fun candidateGoesByIdOnlyWithConsent() {
        val on = ArtworkSettings(adultConsent = true, matchOnline = true)
        assertTrue(goesByCandidate(portrait = true, server = on, allowedOnce = false))
        assertTrue(goesByCandidate(portrait = false, server = on, allowedOnce = false))
        assertFalse(goesByCandidate(portrait = true, server = on.copy(adultConsent = false), allowedOnce = false))
        assertFalse(goesByCandidate(portrait = false, server = on.copy(matchOnline = false), allowedOnce = false))
        assertFalse("after Allow this one search the device's crop goes", goesByCandidate(portrait = true, server = on, allowedOnce = true))
        assertFalse(goesByCandidate(portrait = true, server = null, allowedOnce = false))
    }

    @Test fun aShortStripIsNotSent() {
        assertTrue(stripSendable(8))
        assertFalse(stripSendable(7))
        assertFalse(stripSendable(2))
    }
}
