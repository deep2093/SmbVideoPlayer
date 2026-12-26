package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The device check's answer, read from the lines of its log: the highest level that kept up, or no answer at all.
 * The check measures 900p, 1080p and 1440p in turn and stops at the first that doesn't keep up; 720p is never
 * measured and counts as workable.
 */
class GpuCheckAnswerTest {
    private val head = "[lab]   0.02s GPU quality check: A B"

    @Test fun theHighestLevelThatKeptUpIsTheAnswer() {
        val answer = GpuLabRunner.answer(listOf(
            head, "[lab]   0.05s testing 900p (1600x900)", "[lab]   9.30s level=1 900p PASS · 60.8 fps",
            "[lab]   9.31s testing 1080p (1920x1080)", "[lab]  14.90s level=2 1080p PASS · 60.2 fps",
            "[lab]  14.91s testing 1440p (2560x1440)", "[lab]  21.00s level=3 1440p FAIL · 48.0 fps", "[lab]  21.01s DONE max=2",
        ))
        assertTrue(answer, answer!!.startsWith("2|1080p is the highest level that kept up · level=1 900p PASS"))
        assertTrue(answer, answer.endsWith("level=3 1440p FAIL · 48.0 fps"))
    }

    @Test fun whereTheFirstMeasuredLevelDidNotKeepUpTheAnswerIsTheLowestOne() {
        val answer = GpuLabRunner.answer(listOf(head, "[lab]   0.05s testing 900p (1600x900)", "[lab]   6.00s level=1 900p FAIL · 41.0 fps", "[lab]   6.01s DONE max=0"))
        assertTrue(answer, answer!!.startsWith("0|720p is the highest level that kept up"))
    }

    /** The check hung while it measured a level: that level didn't keep up, and what was reached before it is the answer. */
    @Test fun aLevelThatHungDidNotKeepUp() {
        assertEquals("0", GpuLabRunner.answer(listOf(head, "[lab]   0.05s testing 900p (1600x900)", "[lab] HANG: no progress for 45 s; lab process killed"))!!.substringBefore('|'))
        assertEquals("1", GpuLabRunner.answer(listOf(
            head, "[lab]   0.05s testing 900p (1600x900)", "[lab]   9.30s level=1 900p PASS · 60.8 fps",
            "[lab]   9.31s testing 1080p (1920x1080)", "[lab] HANG: no progress for 45 s; lab process killed",
        ))!!.substringBefore('|'))
    }

    /** The check could not run: that is no answer, and nothing is stored for it. */
    @Test fun aCheckThatBeganNoLevelGivesNoAnswer() {
        assertNull(GpuLabRunner.answer(emptyList()))
        assertNull(GpuLabRunner.answer(listOf("[lab]   0.01s DONE max=-1 native libraries missing")))
        assertNull(GpuLabRunner.answer(listOf("[lab] HANG: no progress for 45 s; lab process killed")))
        assertNull(GpuLabRunner.answer(listOf(head, "[lab]   0.40s level error: no graphics chip found")))
    }

    /** Something broke while the first level was measured, and nothing was measured: no answer either. */
    @Test fun anErrorBeforeAnythingWasMeasuredGivesNoAnswer() {
        assertNull(GpuLabRunner.answer(listOf(head, "[lab]   0.05s testing 900p (1600x900)", "[lab]   0.90s level error: Could not open the engine")))
    }
}
