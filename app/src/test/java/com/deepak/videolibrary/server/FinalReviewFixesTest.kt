package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkRepository
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/** Fixes from the Phase 3B final review that are plain logic (I3, I6). */
class FinalReviewFixesTest {
    // I3: a moving cover the app and the server take can always be copied to the other devices.
    @Test fun pictureCapTakesTheLargestMovingCover() {
        assertTrue(PICTURE_BYTES >= ArtworkRepository.MAX_ANIMATED_BYTES)
    }

    // I6: a photo for the review is read only up to 8 MB, never all of a huge file.
    @Test fun aPhotoIsReadOnlyUpToItsLimit() {
        val small = ByteArray(1_000) { it.toByte() }
        assertArrayEquals(small, readAtMost(ByteArrayInputStream(small), 8L * 1024 * 1024))
        assertNull(readAtMost(ByteArrayInputStream(ByteArray(9 * 1024 * 1024)), 8L * 1024 * 1024))
    }

    // M14 (re-graded): "Fetch posters/scenes" on the server needs either provider key, as on the device itself.
    @Test fun eitherKeyLetsTheServerLookUp() {
        assertTrue(serverHasLookupKey(com.skywing.api.ProviderKeysSaved(stashdb = true, tpdb = false)))
        assertTrue(serverHasLookupKey(com.skywing.api.ProviderKeysSaved(stashdb = false, tpdb = true)))
        assertTrue(!serverHasLookupKey(com.skywing.api.ProviderKeysSaved(stashdb = false, tpdb = false)))
    }
}

