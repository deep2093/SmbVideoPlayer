package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The device check's answer, read from the lines of its log: the highest level that kept up, or no answer at all. */
class GpuCheckAnswerTest {
    @Test fun theHighestLevelThatKeptUpIsTheAnswer() {
        val answer = GpuLabRunner.answer(listOf(
            "  4.1s level=0 720p PASS · 61.0 fps", "  9.3s level=1 900p PASS · 60.8 fps", " 14.9s level=2 1080p PASS · 60.2 fps", " 21.0s level=3 1440p FAIL · 48.0 fps",
        ))
        assertTrue(answer, answer!!.startsWith("2|1080p is the highest level that kept up · level=0 720p PASS"))
        assertTrue(answer, answer.endsWith("level=3 1440p FAIL · 48.0 fps"))
    }

    /** Levels were measured and none kept up: 720p is taken as workable, as before. */
    @Test fun whereNoMeasuredLevelKeptUpTheLowestOneIsTheAnswer() {
        val answer = GpuLabRunner.answer(listOf("  6.0s level=0 720p FAIL · 41.0 fps"))
        assertTrue(answer, answer!!.startsWith("0|720p is the highest level that kept up"))
    }

    /** The check could not run: that is no answer, and nothing is stored for it. */
    @Test fun aCheckThatMeasuredNoLevelGivesNoAnswer() {
        assertNull(GpuLabRunner.answer(emptyList()))
        assertNull(GpuLabRunner.answer(listOf("[lab] HANG: no progress for 45 s; lab process killed")))
        assertNull(GpuLabRunner.answer(listOf("  0.4s error: no graphics chip found", "  0.5s outputs done")))
    }

    @Test fun aLevelThatHungCountsAsNotKeptUp() {
        val answer = GpuLabRunner.answer(listOf("  4.1s level=0 720p PASS · 61.0 fps", "[lab] HANG: no progress for 45 s; lab process killed"))
        assertEquals("0", answer!!.substringBefore('|'))
    }
}
