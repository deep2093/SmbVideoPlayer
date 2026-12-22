package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.skywing.DeviceVideo
import com.skywing.client.skywing.PlaybackOption
import com.skywing.client.skywing.PlaybackOptions
import com.skywing.client.skywing.chooseQuality
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When Auto goes to a smaller size and back, during a film (Phase 5D, D-168). */
class AutoRulesTest {
    private fun option(quality: String, bitrate: Long) =
        PlaybackOption(quality, "https://server.test/$quality".toHttpUrl(), "h264", null, null, "none", bitrate)

    private val original = option("original", 14_000_000)
    private val p1080 = option("1080p", 8_160_000)
    private val p720 = option("720p", 4_160_000)

    private fun rules(inUse: PlaybackOption = original, sizes: List<PlaybackOption> = listOf(original, p1080, p720)) = AutoRules(sizes, inUse) { lineBps ->
        val film = PlaybackOptions(original, listOf(p1080, p720), notConverted = null)
        chooseQuality(film, Address.OUTSIDE, lineBps, DeviceVideo(hevcMain10 = true, hdr10 = true, hlg = true), originalShows = original in sizes).option
    }

    /** One look at the film, [at] seconds in; [line] in Mbit/s, [left] and [rest] in seconds. */
    private fun look(
        at: Int, left: Double = 40.0, gain: Float? = null, line: Double? = null, rest: Double = 3_000.0, speed: Float = 1f, playing: Boolean = true,
        subtitles: Boolean = false,
    ) = AutoLook(at * 1_000L, (left * 1_000).toLong(), gain, line?.let { (it * 1_000_000).toLong() }, (rest * 1_000).toLong(), speed, playing, subtitles)

    /** The first second from [from] on at which the rules want another size on a line of [line] Mbit/s, and which. */
    private fun AutoRules.firstWish(from: Int, line: Double = 30.0): Pair<Int, PlaybackOption>? =
        (from..from + 3_000).firstNotNullOfOrNull { at -> look(look(at, line = line))?.let { at to it } }

    @Test fun aLineThatKeepsUpChangesNothing() = assertNull(rules().look(look(20, left = 10.0, gain = 1f, line = 14.0)))

    @Test fun itGoesDownWithLessThan18sLeft() {
        val rules = rules()
        assertNull(rules.look(look(20, left = 18.0, gain = 0.6f, line = 6.0)))
        assertEquals(p720, rules.look(look(21, left = 17.9, gain = 0.6f, line = 6.0)))
    }

    @Test fun itGoesToTheSizeTheLineCarries() = assertEquals(p1080, rules().look(look(20, left = 14.0, gain = 0.6f, line = 12.5)))

    /** The line reads as fast enough on average, but this scene needs more than comes in. */
    @Test fun aHeavySceneCountsByWhatItLoads() {
        assertEquals(p1080, rules().look(look(20, left = 14.0, gain = 0.8f, line = 25.0)))
        assertNull("the reserve covers it", rules().look(look(20, left = 20.0, gain = 0.8f, line = 25.0)))
    }

    @Test fun theSmallestSizeStays() = assertNull(rules(p720).look(look(20, left = 5.0, gain = 0.5f, line = 3.0)))

    @Test fun itGoesUpAfterAMinuteOfAGoodLine() = assertEquals(60 to original, rules(p720).firstWish(from = 0))

    /** Straight to the largest size that fits. */
    @Test fun itGoesUpToWhatTheLineCarries() = assertEquals(60 to p1080, rules(p720).firstWish(from = 0, line = 12.5))

    @Test fun itDoesNotGoUpOnAThinReserve() {
        val rules = rules(p720)
        for (at in 0..90) assertNull("$at", rules.look(look(at, left = 17.9, gain = 1f, line = 30.0)))
        assertEquals(original, rules.look(look(91, left = 18.0, gain = 1f, line = 30.0)))
    }

    @Test fun oneBadReadingStartsTheMinuteAgain() {
        val rules = rules(p720)
        for (at in 0..29) assertNull(rules.look(look(at, line = 30.0)))
        assertNull(rules.look(look(30, line = 5.0)))
        assertEquals(91 to original, rules.firstWish(from = 31))
    }

    @Test fun twoMinutesBetweenChanges() {
        val rules = rules()
        rules.changed(p720, 0)
        assertEquals(p720, rules.inUse)
        assertEquals(120 to original, rules.firstWish(from = 1))
    }

    @Test fun anUndoneUpDoublesTheRest() {
        val rules = rules(p720)
        var at = 100
        for (rest in listOf(240, 480, 960, 960)) {
            rules.changed(original, at * 1_000L)
            at += 179
            rules.changed(p720, at * 1_000L)
            assertEquals(at + rest to original, rules.firstWish(from = at + 1))
            at += rest
        }
        val calm = rules(p720)
        calm.changed(original, 100_000)
        calm.changed(p720, 280_000)
        assertEquals("it held for three minutes", 400 to original, calm.firstWish(from = 281))
    }

    /** Nothing comes in at all, or nothing is known yet: no size would help. */
    @Test fun aDeadLineIsNoReasonToChange() {
        assertNull(rules().look(look(20, left = 5.0, gain = null, line = null)))
        assertNull(rules().look(look(20, left = 5.0, gain = 0f, line = null)))
    }

    @Test fun subtitlesKeepTheFullFilm() {
        assertNull(rules().look(look(20, left = 10.0, gain = 0.6f, line = 6.0, subtitles = true)))
        assertEquals("copies have none anyway", p720, rules(p1080).look(look(20, left = 10.0, gain = 0.6f, line = 6.0, subtitles = true)))
    }

    @Test fun aPauseChangesNothing() {
        assertNull(rules().look(look(20, left = 10.0, gain = 0.6f, line = 6.0, playing = false)))
        val rules = rules(p720)
        for (at in 0..50) assertNull(rules.look(look(at, line = 30.0)))
        for (at in 51..200) assertNull(rules.look(look(at, line = 30.0, playing = false)))
        assertEquals("the minute is one of playing", 261 to original, rules.firstWish(from = 201))
    }

    /** A film that is about to stop, or stops all the time: a place on the server may be free again. */
    @Test fun afterANoOnTheWayDownItAsksEveryMinute() {
        val rules = rules()
        fun nextAsk(from: Int) = (from..from + 2_000).first { rules.look(look(it, left = 10.0, gain = 0.6f, line = 6.0)) != null }
        var at = 20
        for (wait in listOf(30, 60, 60, 60, 60)) {
            rules.refused(at * 1_000L)
            assertEquals(at + wait, nextAsk(at + 1))
            at += wait
        }
        rules.changed(p1080, at * 1_000L)
        rules.refused(at * 1_000L)
        assertEquals("a change that worked sets it back", at + 30, nextAsk(at + 1))
    }

    /** Nothing is wrong with a film that plays: it asks more and more rarely. */
    @Test fun afterANoOnTheWayUpItWaitsLongerEachTime() {
        val rules = rules(p720)
        fun nextAsk(from: Int) = (from..from + 2_000).first { rules.look(look(it, line = 30.0)) != null }
        assertEquals(60, nextAsk(0))
        var at = 60
        for (wait in listOf(30, 60, 120, 240, 480, 960, 960)) {
            rules.refused(at * 1_000L)
            assertEquals(at + wait, nextAsk(at + 1))
            at += wait
        }
        assertEquals("a film that is about to stop doesn't wait as long", p720, rules().let { late ->
            repeat(5) { late.refused(0) }
            late.look(look(60, left = 10.0, gain = 0.6f, line = 6.0))
        })
    }

    @Test fun noChangeWhenTheRestIsNearlyLoaded() {
        assertNull(rules().look(look(20, left = 10.0, gain = 0.6f, line = 6.0, rest = 29.9)))
        assertEquals(p720, rules().look(look(20, left = 10.0, gain = 0.6f, line = 6.0, rest = 30.0)))
    }

    /** At 1.5 times the speed a film needs 1.5 times the line. */
    @Test fun fasterPlayingNeedsMoreLine() {
        val rules = rules(p720)
        val wish = (0..100).firstNotNullOf { rules.look(look(it, line = 21.0, speed = 1.5f)) }
        assertEquals(p1080, wish)
    }

    /** A film whose own file shows no picture here (D-163). */
    @Test fun aFilmWithoutItsOwnFileNeverGoesThere() = assertEquals(60 to p1080, rules(p720, listOf(p1080, p720)).firstWish(from = 0, line = 100.0))
}
