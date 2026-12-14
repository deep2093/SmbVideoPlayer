package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkOverride
import com.deepak.videolibrary.artwork.chosenFrameIsHidden
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixes from the owner's device checks (Phase 3B, 2026-12-14). */
class DeviceCheckFixesTest {
    // Change cover's scene previews while attached showed "No image available": a server candidate's picture comes
    // from the server, an ordinary address from the internet as before.
    @Test fun aCandidatePictureComesFromTheServer() = runBlocking {
        val asked = mutableListOf<String>()
        val server: suspend (String) -> String? = { asked += "server $it"; "picture" }
        val internet: suspend (String) -> String? = { asked += "internet $it"; "picture" }
        assertEquals("picture", sceneImage(candidateUrl("cand_1", 0, false), server, internet))
        assertEquals("picture", sceneImage("https://images.example.test/a.jpg", server, internet))
        assertNull(sceneImage("http://images.example.test/a.jpg", server, internet))
        assertNull(sceneImage(null, server, internet))
        assertEquals(listOf("server skywing-candidate:cand_1/0", "internet https://images.example.test/a.jpg"), asked)
    }

    // A frame chosen for a video with a hand-chosen cover picture stayed behind that picture until Reset.
    @Test fun aChosenFrameIsHiddenBehindAHandCover() {
        assertTrue(chosenFrameIsHidden(ArtworkOverride("video:1", ArtworkMode.CUSTOM, manual = true, imageName = "a.jpg")))
        assertTrue(chosenFrameIsHidden(ArtworkOverride("video:1", ArtworkMode.PORTRAIT, manual = true, imageName = "a.jpg")))
        assertTrue(chosenFrameIsHidden(ArtworkOverride("video:1", ArtworkMode.NONE, manual = true)))
        assertFalse(chosenFrameIsHidden(null))
        assertFalse(chosenFrameIsHidden(ArtworkOverride("video:1", ArtworkMode.CUSTOM, manual = false, imageName = "a.jpg")))
        assertFalse(chosenFrameIsHidden(ArtworkOverride("video:1", ArtworkMode.FRAME, manual = true)))
    }

    // Diagnostics showed nothing about the artwork history going up (device check, 2026-12-14).
    @Test fun diagnosticsSaysWhetherTheArtworkHistoryWentUp() {
        assertEquals("Artwork history: not sent yet", artworkHistoryLine(done = false, unmatched = null))
        assertEquals("Artwork history: sent", artworkHistoryLine(done = true, unmatched = null))
        assertEquals("Artwork history: sent, everything matched", artworkHistoryLine(done = true, unmatched = 0))
        assertEquals("Artwork history: sent, 4 couldn't be matched", artworkHistoryLine(done = true, unmatched = 4))
    }
}

