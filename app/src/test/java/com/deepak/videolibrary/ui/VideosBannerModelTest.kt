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
        // It turns by itself until "Turn by itself" is switched off.
        assertEquals(true, fresh.turns)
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

    /** Swiping on past the last video goes round to the first: only a pull onwards counts, and turning back starts again. */
    @Test fun aPullOnPastTheLastVideoAddsUpUntilItTurnsBack() {
        val farEnough = 56f
        // Left to right: on is to the left. Three moves the banner could not turn with add up past the mark.
        var pulled = bannerPullOn(0f, draggedX = -20f, leftoverX = -20f, rightToLeft = false)
        assertEquals(20f, pulled, 0.001f)
        pulled = bannerPullOn(pulled, draggedX = -20f, leftoverX = -20f, rightToLeft = false)
        assertTrue(pulled < farEnough)
        pulled = bannerPullOn(pulled, draggedX = -20f, leftoverX = -20f, rightToLeft = false)
        assertTrue(pulled >= farEnough)
        // What the banner turned with does not count, and a move that goes nowhere changes nothing.
        assertEquals(20f, bannerPullOn(20f, draggedX = -30f, leftoverX = 0f, rightToLeft = false), 0.001f)
        assertEquals(20f, bannerPullOn(20f, draggedX = 0f, leftoverX = 0f, rightToLeft = false), 0.001f)
        // Turning back starts the sum again, whether or not the banner turned with it.
        assertEquals(0f, bannerPullOn(40f, draggedX = 5f, leftoverX = 0f, rightToLeft = false), 0.001f)
        assertEquals(0f, bannerPullOn(40f, draggedX = 5f, leftoverX = 5f, rightToLeft = false), 0.001f)
        // Right to left: on is to the right, and a move to the left is the one that turns back.
        assertEquals(30f, bannerPullOn(10f, draggedX = 20f, leftoverX = 20f, rightToLeft = true), 0.001f)
        assertEquals(0f, bannerPullOn(40f, draggedX = -5f, leftoverX = -5f, rightToLeft = true), 0.001f)
        // At the first video a pull back leaves the same kind of leftover: it never counts as a pull on.
        assertEquals(0f, bannerPullOn(0f, draggedX = 25f, leftoverX = 25f, rightToLeft = false), 0.001f)
    }

    /** On Videos the banner lies behind the top bar and fades as its last stretch goes up under it. */
    @Test fun theBannerFadesAsItGoesUnderTheTopBar() {
        assertEquals(1f, bannerPresenceAt(bannerBottom = 900, barBottom = 160f, fade = 200f), 0.0001f)
        assertEquals(0.5f, bannerPresenceAt(bannerBottom = 260, barBottom = 160f, fade = 200f), 0.0001f)
        assertEquals(0f, bannerPresenceAt(bannerBottom = 160, barBottom = 160f, fade = 200f), 0.0001f)
        assertEquals(0f, bannerPresenceAt(bannerBottom = -40, barBottom = 160f, fade = 200f), 0.0001f)
        // With the bar slid away there is nothing to go under: the banner shows to its last line.
        assertEquals(1f, bannerPresenceAt(bannerBottom = 300, barBottom = 0f, fade = 200f), 0.0001f)
    }

    /** The list is cut off under the top bar only once the banner has gone: cards never show through the bar. */
    @Test fun theListIsCutUnderTheBarOnceTheBannerHasGone() {
        assertEquals(0f, pageClipTop(bannerPresence = 1f, barBottom = 160f), 0.0001f)
        assertEquals(0f, pageClipTop(bannerPresence = 0.01f, barBottom = 160f), 0.0001f)
        assertEquals(160f, pageClipTop(bannerPresence = 0f, barBottom = 160f), 0.0001f)
        assertEquals(0f, pageClipTop(bannerPresence = 0f, barBottom = -4f), 0.0001f)
    }

    /** "Buttons that split and merge like liquid": where the drops are, how big, and when their rims show. */
    @Test fun theDropsLeaveTogetherAndSpreadOut() {
        // Closed: all inside the main button, small. Open: one step apart each, full size.
        (0..2).forEach { assertEquals(0f, dropDistance(it, step = 64f, progress = 0f), 0.0001f) }
        assertEquals(listOf(64f, 128f, 192f), (0..2).map { dropDistance(it, step = 64f, progress = 1f) })
        assertTrue(dropRadius(26f, 0f) < 26f * 0.6f)
        assertEquals(26f, dropRadius(26f, 1f), 0.0001f)
        // A spring that overshoots carries the drops a little past their place, but never makes them bigger.
        assertTrue(dropDistance(2, 64f, 1.05f) > 192f)
        assertEquals(26f, dropRadius(26f, 1.05f), 0.0001f)
        // Half way the nearest drop still overlaps the main button: that is when they are joined.
        assertTrue(dropDistance(0, 64f, 0.5f) < 26f + dropRadius(26f, 0.5f))
        assertEquals(1f, dropRimAlpha(0f), 0.0001f)
        assertEquals(0f, dropRimAlpha(0.5f), 0.0001f)
        assertEquals(1f, dropRimAlpha(1f), 0.0001f)
        assertEquals(1f, dropRimAlpha(1.05f), 0.0001f)
    }

    @Test fun `each size is the one chosen, and until then what Bigger banner was set to`() {
        assertEquals(BannerSize.BIGGER, bannerSizeOf(null, wasLarge = true))
        assertEquals(BannerSize.STANDARD, bannerSizeOf(null, wasLarge = false))
        assertEquals(BannerSize.XL, bannerSizeOf("XL", wasLarge = true))
        assertEquals("what was chosen since counts", BannerSize.STANDARD, bannerSizeOf("STANDARD", wasLarge = true))
        assertEquals("a size this version does not know", BannerSize.STANDARD, bannerSizeOf("HUGE", wasLarge = false))
    }
}
