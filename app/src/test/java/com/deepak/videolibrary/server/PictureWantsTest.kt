package com.deepak.videolibrary.server

import com.skywing.api.ArtworkEntry
import com.skywing.api.ArtworkPicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which of the server's pictures this device still has to copy (Phase 3B, D-108). */
class PictureWantsTest {
    private fun picture(version: Long, hasTall: Boolean = false) = ArtworkPicture(version, hasTall = hasTall, source = "auto")

    private val entry = ArtworkEntry(
        "item",
        "itm_1",
        thumb = picture(3),
        cover = picture(5, hasTall = true),
        changeSeq = 5,
    )

    @Test fun newOwnerWantsEveryPresentSlot() {
        assertEquals(
            setOf(
                PictureWant("item", "itm_1", "thumb", false, 3),
                PictureWant("item", "itm_1", "cover", false, 5),
                PictureWant("item", "itm_1", "cover", true, 5),
            ),
            picturesWanted(entry, emptyMap()).toSet(),
        )
    }

    @Test fun sameVersionWantsNothing() {
        val have = mapOf(("thumb" to false) to 3L, ("cover" to false) to 5L, ("cover" to true) to 5L)
        assertTrue(picturesWanted(entry, have).isEmpty())
    }

    @Test fun newerVersionWantsAgain() {
        val have = mapOf(("thumb" to false) to 2L, ("cover" to false) to 5L, ("cover" to true) to 5L)
        assertEquals(listOf(PictureWant("item", "itm_1", "thumb", false, 3)), picturesWanted(entry, have))
    }

    @Test fun stillsAreNeverWanted() {
        val withStills = ArtworkEntry("item", "itm_2", sprites = picture(9), changeSeq = 9)
        assertTrue(picturesWanted(withStills, emptyMap()).isEmpty())
    }

    @Test fun everyShownSlotIsWanted() {
        val all = ArtworkEntry(
            "name",
            "nam_1",
            frame = picture(1),
            poster = picture(2),
            portrait = picture(3),
            changeSeq = 3,
        )
        assertEquals(listOf("frame", "poster", "portrait"), picturesWanted(all, emptyMap()).map { it.slot })
    }

    @Test fun chosenPicturesComeBeforeThumbnails() {
        val wants = listOf(
            PictureWant("item", "itm_1", "thumb", false, 1),
            PictureWant("item", "itm_2", "cover", false, 2),
            PictureWant("item", "itm_3", "thumb", false, 3),
            PictureWant("folder", "fld_1", "poster", false, 4),
        )
        assertEquals(listOf("itm_2", "fld_1", "itm_1", "itm_3"), inFetchOrder(wants).map { it.ownerId })
    }

    @Test fun fileNamesFitTheDisplayCode() {
        val want = PictureWant("item", "itm_1", "cover", false, 5)
        assertEquals("item-itm_1-cover-5.jpg", fileNameFor(want, PictureFormat.STILL))
        assertEquals("item-itm_1-cover-5_t.jpg", fileNameFor(want.copy(tall = true), PictureFormat.STILL))
        assertEquals("item-itm_1-cover-5.gif", fileNameFor(want, PictureFormat.GIF))
        assertEquals("item-itm_1-cover-5.strip8.jpg", fileNameFor(want, PictureFormat.STRIP))
    }

    @Test fun formatComesFromTheBytes() {
        assertEquals(PictureFormat.GIF, formatOf("GIF89a".toByteArray(), moving = true))
        assertEquals(PictureFormat.STRIP, formatOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()), moving = true))
        assertEquals(PictureFormat.STILL, formatOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()), moving = false))
    }
}
