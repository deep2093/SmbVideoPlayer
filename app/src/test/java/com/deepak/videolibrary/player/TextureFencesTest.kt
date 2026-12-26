package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A texture Media3 has given back is drawn into again only when the graphics chip has carried out Media3's own
 * drawing of it. The chip here is made up: it is done with a drawing at a time the test names.
 */
class TextureFencesTest {
    private var now = 0L
    private val ms = 1_000_000L
    private val closed = ArrayList<Int>()
    private var made = 0

    /** A fence the chip reaches at [doneAt]; waiting for it lets the clock run. */
    private inner class MadeUp(val number: Int, val doneAt: Long) : Fence {
        override fun look(waitNs: Long): Fence.State {
            if (doneAt == BROKEN) return Fence.State.FAILED
            if (doneAt > now) now = minOf(doneAt, now + waitNs)
            return if (doneAt <= now) Fence.State.DONE else Fence.State.NOT_YET
        }
        override fun close() { closed += number }
    }

    private val count = FenceCount()
    private var chipDoneAt = 0L
    private val fences = TextureFences(count, { now }) { MadeUp(++made, chipDoneAt) }

    @Test fun aTextureThatWasNeverGivenBackIsFree() {
        assertEquals(TextureFences.Answer.FREE, fences.beforeDrawing(7))
        assertEquals(FenceSecond(), count.take())
    }

    @Test fun aDrawingTheChipHasDoneAsksForNoWait() {
        chipDoneAt = 2 * ms
        fences.givenBack(7)
        now = 5 * ms
        assertEquals(TextureFences.Answer.FREE, fences.beforeDrawing(7))
        assertEquals(5 * ms, now)
        assertEquals(FenceSecond(), count.take())
        assertEquals(listOf(1), closed)
    }

    /** The fault this is for: the chip has not drawn the picture yet when the worker wants its texture for a later one. */
    @Test fun aDrawingTheChipHasNotDoneIsWaitedFor() {
        chipDoneAt = 12 * ms
        fences.givenBack(7)
        now = 3 * ms
        assertEquals(TextureFences.Answer.WAITED, fences.beforeDrawing(7))
        assertEquals("the worker goes on when the chip is done, not before", 12 * ms, now)
        assertEquals(FenceSecond(late = 1, waitedUs = 9_000), count.take())
        assertEquals(listOf(1), closed)
    }

    /** A chip that hangs does not hang the worker: it goes on after a tenth of a second. */
    @Test fun theWaitHasAnEnd() {
        chipDoneAt = Long.MAX_VALUE
        fences.givenBack(7)
        assertEquals(TextureFences.Answer.GAVE_UP, fences.beforeDrawing(7))
        assertEquals(TextureFences.LONGEST_NS, now)
        assertEquals(FenceSecond(late = 1, waitedUs = 100_000), count.take())
        assertEquals(listOf(1), closed)
    }

    /** A fence that tells nothing is no reason to wait, and not counted as late: the log says so. */
    @Test fun aFenceThatFailsIsNoReasonToWait() {
        chipDoneAt = BROKEN
        fences.givenBack(7)
        assertEquals(TextureFences.Answer.GAVE_UP, fences.beforeDrawing(7))
        assertEquals(0L, now)
        assertEquals(FenceSecond(), count.take())
    }

    /** Each texture has its own fence, the newest one; the one before it is let go. */
    @Test fun eachTextureHasItsOwnNewestFence() {
        chipDoneAt = 50 * ms
        fences.givenBack(7)
        chipDoneAt = 10 * ms
        fences.givenBack(8)
        assertEquals(TextureFences.Answer.WAITED, fences.beforeDrawing(8))
        assertEquals(10 * ms, now)
        chipDoneAt = 20 * ms
        fences.givenBack(7)
        assertEquals(TextureFences.Answer.WAITED, fences.beforeDrawing(7))
        assertEquals(20 * ms, now)
        assertEquals("a fence is used once", TextureFences.Answer.FREE, fences.beforeDrawing(7))
        assertEquals(setOf(1, 2, 3), closed.toSet())
    }

    /** A texture that comes back twice without having been drawn into keeps the newer fence, and the older one is let go at once. */
    @Test fun aFenceThatIsReplacedIsLetGo() {
        chipDoneAt = 5 * ms
        assertTrue(fences.givenBack(7))
        chipDoneAt = 9 * ms
        assertTrue(fences.givenBack(7))
        assertEquals(listOf(1), closed)
        assertEquals(TextureFences.Answer.WAITED, fences.beforeDrawing(7))
        assertEquals(9 * ms, now)
        assertEquals(listOf(1, 2), closed)
    }

    @Test fun aNewEngineBeginsWithoutTheOldOnesFences() {
        chipDoneAt = 50 * ms
        fences.givenBack(7); fences.givenBack(8)
        fences.clear()
        assertEquals(setOf(1, 2), closed.toSet())
        assertEquals(TextureFences.Answer.FREE, fences.beforeDrawing(7))
    }

    /** Whether the device gives fences at all is asked once before the ring is made; the one made for that is let go. */
    @Test fun aDeviceIsAskedWhetherItGivesFences() {
        assertTrue(fences.has())
        assertEquals(listOf(1), closed)
        val none = TextureFences(count, { now }) { null }
        assertFalse(none.has())
        assertFalse(none.givenBack(7))
        assertEquals(TextureFences.Answer.FREE, none.beforeDrawing(7))
    }

    /** A device without fences gets two textures more in its ring: the chip then has more time to be done with each. */
    @Test fun withoutFencesTheRingHoldsTwoTexturesMore() {
        for (usual in listOf(3, 5)) {
            assertEquals(usual, TextureFences.ring(usual, fenced = true))
            assertEquals(usual + 2, TextureFences.ring(usual, fenced = false))
        }
    }

    @Test fun aSecondsCountIsTakenOnce() {
        count.waited(4 * ms)
        count.waited(7 * ms)
        assertEquals(FenceSecond(late = 2, waitedUs = 11_000), count.take())
        assertEquals(FenceSecond(), count.take())
    }

    private companion object { const val BROKEN = -1L }
}
