package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.skywing.api.ArtworkPicture
import com.skywing.api.CoverChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** How one slot of a target is answered on an attached device (Phase 3B, D-106). */
class SlotAnswerTest {
    private val picture = ArtworkPicture(4, moving = false, source = "frame", title = "Sample title")
    private val file = File("server-art/item-itm_1-frame-4.jpg")
    private val mine = SlotAnswer.Picture(File("server-art/pending/mine.jpg"), null, false, null)

    @Test fun aWaitingChoiceComesFirst() {
        assertEquals(mine, answerFor(mine, known = false, importDone = false, slot = picture, file = file, automatic = false))
        assertEquals(mine, answerFor(mine, known = true, importDone = true, slot = picture, file = file, automatic = false))
    }

    @Test fun unknownTargetUsesLocal() {
        assertEquals(SlotAnswer.UseLocal, answerFor(null, known = false, importDone = true, slot = null, file = null, automatic = false))
    }

    @Test fun beforeImportUsesLocal() {
        assertEquals(SlotAnswer.UseLocal, answerFor(null, known = true, importDone = false, slot = picture, file = file, automatic = false))
    }

    @Test fun emptySlotIsEmpty() {
        assertEquals(SlotAnswer.Empty, answerFor(null, known = true, importDone = true, slot = null, file = null, automatic = false))
    }

    @Test fun missingAutomaticThumbUsesLocal() {
        assertEquals(SlotAnswer.UseLocal, answerFor(null, known = true, importDone = true, slot = null, file = null, automatic = true))
        assertEquals(SlotAnswer.UseLocal, answerFor(null, known = true, importDone = true, slot = picture, file = null, automatic = true))
    }

    @Test fun missingChosenPictureIsEmpty() {
        assertEquals(SlotAnswer.Empty, answerFor(null, known = true, importDone = true, slot = picture, file = null, automatic = false))
    }

    @Test fun downloadedPictureIsShown() {
        assertEquals(
            SlotAnswer.Picture(file, null, false, "Sample title"),
            answerFor(null, known = true, importDone = true, slot = picture, file = file, automatic = false),
        )
    }

    @Test fun modeWithoutPicture() {
        assertEquals(
            SlotAnswer.Mode(ArtworkMode.COLLAGE),
            answerFor(null, known = true, importDone = true, slot = null, file = null, automatic = false, mode = ArtworkMode.COLLAGE),
        )
    }

    @Test fun wireModesMapToTheAppsModes() {
        assertEquals(ArtworkMode.EXISTING, artworkModeOf("existing"))
        assertEquals(ArtworkMode.FRAME, artworkModeOf("autoFrame"))
        assertEquals(ArtworkMode.FIRST_FRAME, artworkModeOf("firstFrame"))
        assertEquals(ArtworkMode.COLLAGE, artworkModeOf("collage"))
        assertEquals(ArtworkMode.NONE, artworkModeOf("none"))
        assertNull(artworkModeOf("custom"))
        assertNull(artworkModeOf(null))
    }

    @Test fun aWaitingCoverAnswersAsChosen() {
        val wide = File("pending/w.jpg")
        val tall = File("pending/t.jpg")
        val gif = File("pending/m.gif")
        assertEquals(SlotAnswer.Picture(wide, tall, false, null), waitingCover(CoverChoice("custom", 1), wide, tall, null))
        assertEquals(SlotAnswer.Picture(gif, tall, true, null), waitingCover(CoverChoice("custom", 1), wide, tall, gif))
        assertEquals(SlotAnswer.Mode(ArtworkMode.NONE), waitingCover(CoverChoice("none", 1), null, null, null))
        assertEquals(SlotAnswer.Empty, waitingCover(CoverChoice("reset", 1), null, null, null))
        assertNull("a candidate the server fetches has nothing to show yet", waitingCover(CoverChoice("custom", 1, candidateId = "cnd_1"), null, null, null))
    }

    @Test fun aWaitingFrameAnswersAsChosen() {
        val frame = File("pending/f.jpg")
        assertEquals(SlotAnswer.Picture(frame, null, false, null), waitingFrame(frame))
        assertEquals(SlotAnswer.Empty, waitingFrame(null))
    }
}
