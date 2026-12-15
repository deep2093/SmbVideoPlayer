package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Videos banner (owner, 2026-12-15): an experiment with its own switch, fed by the folders you tick. These are
 * its words and sums; what it reads from the library is tested on a device (VideosBannerTest).
 */
class VideosBannerModelTest {
    @Test fun itIsOffUntilYouTurnItOnAndShowsItsWords() {
        val fresh = BannerSettings()
        assertEquals(false, fresh.on)
        assertEquals(true, fresh.text)
        assertEquals(BannerOrder.NEWEST, fresh.order)
        assertTrue(fresh.folders.isEmpty())
        assertEquals(listOf("Newest", "Shuffle"), BannerOrder.entries.map { it.label })
    }

    @Test fun theFoldersRowSaysWhatIsTicked() {
        assertEquals("None", bannerSummary(emptySet()))
        assertEquals("Movie Night", bannerSummary(setOf("Films/Movie Night")))
        assertEquals("Favourites, Movie Night", bannerSummary(setOf("Films/Movie Night", "Favourites")))
        assertEquals("3 folders", bannerSummary(setOf("A", "B", "C/D")))
        // The whole drive, ticked at its top.
        assertEquals("Whole drive", bannerSummary(setOf("")))
    }

    @Test fun aFileNameReadsAsATitle() {
        assertEquals("Some Great Film", bannerTitleOf("Some.Great_Film.mkv"))
        assertEquals("A Quiet Morning", bannerTitleOf("A Quiet Morning.mp4"))
        assertEquals("Take 2", bannerTitleOf("Take  2.webm"))
        // A name with no ending, and one that is only an ending, stay as they are.
        assertEquals("Readme", bannerTitleOf("Readme"))
        assertEquals(".hidden", bannerTitleOf(".hidden"))
    }

    @Test fun shuffleKeepsOneOrderForADayThenChanges() {
        val morning = 1_800_000_000_000L
        assertEquals(bannerSeed(morning), bannerSeed(morning + 60 * 60 * 1000L))
        assertNotEquals(bannerSeed(morning), bannerSeed(morning + 26 * 60 * 60 * 1000L))
        assertTrue(bannerSeed(morning) > 0)
    }

    @Test fun theDetailsLineLeavesOutWhatIsNotKnown() {
        assertEquals(listOf("2021", "Sample Studio", "1h 52m"), bannerDetails("2021", "Sample Studio", 6_720_000L))
        assertEquals(listOf("45m"), bannerDetails(null, " ", 45 * 60_000L))
        assertEquals(listOf("2021"), bannerDetails("2021", null, 0L))
        assertEquals(emptyList<String>(), bannerDetails(null, null, 0L))
        // Under a minute still says something.
        assertEquals(listOf("1m"), bannerDetails(null, null, 20_000L))
    }

    /** "Banner dots that stretch": the marker reaches for the next dot before it lets go of the last one. */
    @Test fun theMarkerReachesTheNextDotBeforeItLetsGo() {
        assertEquals(2f to 2f, dotPillSpan(2f))
        val (start, end) = dotPillSpan(2.5f)
        assertEquals(2f, start, 0.001f)
        assertEquals(3f, end, 0.001f)
        assertEquals(3f to 3f, dotPillSpan(3f))
        // On the way: the front is always ahead of the back, and neither goes backwards.
        var lastStart = 2f
        var lastEnd = 2f
        for (step in 0..20) {
            val (s, e) = dotPillSpan(2f + step / 20f)
            assertTrue(e >= s)
            assertTrue(s >= lastStart - 0.0001f && e >= lastEnd - 0.0001f)
            lastStart = s
            lastEnd = e
        }
    }
}
