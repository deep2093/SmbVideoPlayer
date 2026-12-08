package com.deepak.videolibrary.server

import com.skywing.api.ResolveCandidate
import com.skywing.api.ResolveMatch
import com.skywing.api.ResolveReply
import com.skywing.api.ResolveSample
import com.skywing.client.skywing.MappingProposal
import com.skywing.client.skywing.PathMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MappingCheckTest {
    @Test fun spreadTakesAtMostTwoHundredEvenly() {
        val videos = (0 until 1_000).map { "USB/Films/%04d.mkv".format(it) to it.toLong() }.shuffled()
        val samples = spreadSamples(videos)
        assertEquals(200, samples.size)
        assertEquals("USB/Films/0000.mkv", samples.first().path)
        assertEquals("USB/Films/0999.mkv", samples.last().path)
        assertEquals(samples.sortedBy { it.path }, samples)
        assertEquals(200, samples.map { it.path }.toSet().size)
        assertEquals(ResolveSample("USB/Films/0000.mkv", 0), samples.first())
    }

    @Test fun spreadKeepsAFewVideosWhole() {
        assertEquals(listOf(ResolveSample("a.mkv", 1), ResolveSample("b.mkv", 2)), spreadSamples(listOf("b.mkv" to 2L, "a.mkv" to 1L)))
    }

    @Test fun spreadLeavesOutPhoneFiles() {
        val samples = spreadSamples(listOf("content://media/external/video/1" to 5L, "USB/a.mkv" to 1L))
        assertEquals(listOf(ResolveSample("USB/a.mkv", 1)), samples)
    }

    @Test fun lineForAPrefixPair() {
        assertEquals("Your library's ‘USB’ is the server's top level", mappingLine(MappingProposal.Confirm(PathMapping("USB", ""), 9, 10)))
        assertEquals("Your library's ‘USB’ is the server's ‘Media’", mappingLine(MappingProposal.Confirm(PathMapping("USB", "Media"), 9, 10)))
    }

    @Test fun lineForTheWholeLibrary() {
        assertEquals("Your whole library is the server's ‘Media’", mappingLine(MappingProposal.Confirm(PathMapping("", "Media"), 9, 10)))
        assertEquals("Your whole library is the server's top level", mappingLine(MappingProposal.Confirm(PathMapping("", ""), 9, 10)))
    }

    @Test fun checkCountsOnlyExactMatches() {
        val samples = listOf(ResolveSample("USB/a.mkv", 1), ResolveSample("USB/b.mkv", 2), ResolveSample("USB/c.mkv", 3), ResolveSample("USB/d.mkv", 4))
        val reply = ResolveReply(
            listOf(
                ResolveMatch(0, listOf(ResolveCandidate("i1", "a.mkv"))),
                ResolveMatch(1, listOf(ResolveCandidate("i2", "B.MKV"))),
                ResolveMatch(2, listOf(ResolveCandidate("i3", "c.mkv"), ResolveCandidate("i4", "Other/c.mkv"))),
                ResolveMatch(3, listOf(ResolveCandidate("i5", "Elsewhere/d.mkv"))),
            ),
        )
        // a and b (any case) agree; c has two candidates; d is somewhere else.
        assertEquals(2, mappingCheck(PathMapping("USB", ""), samples, reply))
        assertTrue(mappingCheck(PathMapping("USB", "Media"), samples, reply) == 0)
    }
}
