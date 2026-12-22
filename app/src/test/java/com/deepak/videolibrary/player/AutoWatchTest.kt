package com.deepak.videolibrary.player

import com.deepak.videolibrary.server.AutoRules
import com.deepak.videolibrary.server.SoundPlace
import com.deepak.videolibrary.server.StreamPlan
import com.skywing.client.connect.Address
import com.skywing.client.skywing.DeviceVideo
import com.skywing.client.skywing.PlaybackOption
import com.skywing.client.skywing.PlaybackOptions
import com.skywing.client.skywing.chooseQuality
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Auto at work on the film on the screen (Phase 5D, D-167, D-168): what it asks of the film, and what it does with the answer. */
class AutoWatchTest {
    private fun option(quality: String, bitrate: Long) =
        PlaybackOption(quality, "https://server.test/$quality".toHttpUrl(), "h264", null, null, "none", bitrate)

    private val original = option("original", 14_000_000)
    private val p1080 = option("1080p", 8_160_000)
    private val p720 = option("720p", 4_160_000)

    private fun planOf(option: PlaybackOption) = if (option === original) StreamPlan.Original else StreamPlan.Converted(option.url, option.quality)

    private class Film : ChangingFilm {
        val asked = ArrayList<StreamPlan>()
        var stays = 0
        override var goingTo: StreamPlan? = null
        private var cutAhead: StreamPlan? = null
        private var done: (Change) -> Boolean = { false }
        override fun goOnIn(stream: FilmStream, done: (Change) -> Boolean) {
            asked += stream.plan
            goingTo = stream.plan
            this.done = done
        }
        override fun stay() { stays++ }
        /** True: the film starts again. */
        fun answers(change: Change): Boolean {
            if (change == Change.MADE) cutAhead = goingTo else goingTo = cutAhead
            return done(change)
        }

        /** The last cut has come on the screen. */
        fun cutIsSeen() {
            cutAhead = null
            goingTo = null
        }
    }

    private val film = Film()
    private var nowNs = 0L
    private val meter = LineMeter { nowNs }
    private val again = ArrayList<PlaybackOption>()
    private val made = ArrayList<PlaybackOption>()
    private val log = ArrayList<String>()
    private var canKeepTheSound = true
    private var second = 0

    private fun watch(inUse: PlaybackOption): AutoWatch {
        val rules = AutoRules(listOf(original, p1080, p720), inUse) {
            chooseQuality(PlaybackOptions(original, listOf(p1080, p720), null), Address.OUTSIDE, it, DeviceVideo(true, true, true)).option
        }
        return AutoWatch(
            film, rules, meter, now = { second * 1_000L },
            streamOf = { option -> FilmStream(planOf(option), StretchLine(OkHttpClient(), meter)) { error("not opened here") }.takeIf { canKeepTheSound } },
            startAgain = { again += it }, made = { made += it }, log = { log += it },
        )
    }

    /** The film's transfers have come in at [mbit] Mbit/s for a while. */
    private fun line(mbit: Double) {
        meter.forget()
        val transfer = meter.Transfer()
        nowNs = 0
        repeat(2_000) {
            transfer.read((mbit * 1_250).toInt(), nowNs, nowNs + 10_000_000)
            nowNs += 10_000_000
        }
    }

    /** One second of a film that is at [at] s and loaded to [to] s. */
    private fun AutoWatch.second(at: Double, to: Double, subtitles: Boolean = false, sound: Int? = 0) {
        second++
        val heard = sound?.let { SoundPlace(it, of = 2) }
        look(FilmFacts(second * 1_000L, (at * 1_000).toLong(), (to * 1_000).toLong(), 3_600_000, loading = true, playing = true, 1f, heard, subtitles))
    }

    /** A film on a line too slow for it: half a second of film comes in each second. It is at [from] s now, and began with 30 s loaded. */
    private fun AutoWatch.slow(seconds: Int, from: Int = 0) = repeat(seconds) { second((from + it).toDouble(), 30 + (from + it) * 0.5) }

    /** A film on a line that is fast enough: 40 s are loaded ahead. */
    private fun AutoWatch.good(seconds: Int, from: Double = 0.0) = repeat(seconds) { second(from + it, from + 40 + it) }

    private fun names(plans: List<StreamPlan>) = plans.map { (it as? StreamPlan.Converted)?.name ?: "original" }

    @Test fun aSlowLineAsksForTheSmallerCopyOnce() {
        val watch = watch(original)
        line(6.0)
        watch.slow(24)
        assertEquals("more than 18 s are left", 0, film.asked.size)
        watch.slow(10, from = 24)
        assertEquals(listOf("720p"), names(film.asked))
        film.answers(Change.MADE)
        assertEquals(listOf(p720), made)
        assertTrue(again.isEmpty())
    }

    /** Until its first data has come in nothing of a film is loaded, after a jump as well: that says nothing about the line. */
    @Test fun theTimeAFilmTakesToOpenDoesNotCount() {
        val watch = watch(original)
        line(60.0)
        repeat(3) { watch.second(20.0, 20.0) }
        repeat(12) { watch.second(20.0 + it, 20.5 + it * 1.5) }
        assertEquals(0, film.asked.size)
    }

    /** The app's log drops every other sign, and what is longer. */
    @Test fun theAppsLogKeepsEveryWord() {
        val watch = watch(original)
        line(6.0)
        watch.slow(34)
        film.answers(Change.MADE)
        val said = Regex("auto original to 720p leftMs=17500 gain=0\\.50 lineKbps=(59|60)\\d\\d MADE tookMs=\\d+")
        assertTrue("$log", said.matches(log.single()))
        assertTrue(Regex("[a-zA-Z0-9 _.,:=-]{1,160}").matches(log.single()))
    }

    @Test fun nothingIsAskedDuringAChange() {
        val watch = watch(p720)
        line(30.0)
        watch.good(70)
        assertEquals(listOf("original"), names(film.asked))
        line(6.0)
        watch.slow(40, from = 10)
        assertEquals("while it is prepared", 1, film.asked.size)
    }

    /** The answer to a change that was made: from then on it is the size in use. */
    @Test fun afterAChangeItGoesOnFromThere() {
        val watch = watch(original)
        line(6.0)
        watch.slow(34)
        film.answers(Change.MADE)
        film.cutIsSeen()
        line(30.0)
        watch.good(119, from = 100.0)
        assertEquals("a rest of two minutes", 1, film.asked.size)
        watch.good(5, from = 219.0)
        assertEquals(listOf("720p", "original"), names(film.asked))
    }

    @Test fun aNoIsAskedAgainLater() {
        val watch = watch(original)
        line(6.0)
        watch.slow(26)
        film.answers(Change.REFUSED)
        repeat(29) { watch.second(26.0, 40.0 + it * 0.5) }
        assertEquals("half a minute later", 1, film.asked.size)
        repeat(4) { watch.second(26.0, 40.0 + it * 0.1) }
        repeat(12) { watch.second(30.0 + it, 42.0 + it * 0.5) }
        assertEquals(listOf("720p", "720p"), names(film.asked))
        assertTrue(again.isEmpty())
    }

    /** The film is about to stop, and the copy is being made already: it opens again in it. */
    @Test fun tooLateOnTheWayDownStartsAgain() {
        val watch = watch(original)
        line(6.0)
        watch.slow(26)
        assertTrue("and no more of the old size has to come in", film.answers(Change.TOO_LATE))
        assertEquals(listOf(p720), again)
    }

    @Test fun tooLateOnTheWayUpStays() {
        val watch = watch(p720)
        line(30.0)
        watch.good(70)
        assertFalse("and loads on", film.answers(Change.TOO_LATE))
        assertTrue(again.isEmpty())
        watch.good(20, from = 70.0)
        assertEquals("and it is asked again later", 1, film.asked.size)
    }

    @Test fun aSizeWithoutTheSoundIsNotAsked() {
        val watch = watch(original)
        canKeepTheSound = false
        line(6.0)
        watch.slow(30)
        assertEquals(0, film.asked.size)
        assertTrue(again.isEmpty())
    }

    /** What was loaded is gone after such a jump, and the size the film is leaving would have to come in once more. */
    @Test fun aJumpDuringAChangeStartsAgainInTheNewSize() {
        for (to in listOf(15_000L, 600_000L)) {
            val watch = watch(original)
            again.clear()
            line(6.0)
            watch.slow(26)
            watch.jumped(25_000, to)
            assertEquals("to $to", listOf(p720), again)
        }
    }

    @Test fun afterTheCutOnlyAJumpBackStartsAgain() {
        val watch = watch(original)
        line(6.0)
        watch.slow(26)
        film.answers(Change.MADE)
        watch.jumped(26_000, 600_000)
        assertEquals("what comes after the cut is the new size already", emptyList<PlaybackOption>(), again)
        watch.jumped(26_000, 15_000)
        assertEquals(listOf(p720), again)
    }

    @Test fun aJumpInsideWhatIsLoadedChangesNothing() {
        val watch = watch(original)
        line(6.0)
        watch.slow(26)
        watch.jumped(25_000, 35_000)
        assertTrue(again.isEmpty())
    }

    @Test fun aJumpWithoutAChangeChangesNothing() {
        val watch = watch(original)
        line(6.0)
        watch.slow(10)
        watch.jumped(10_000, 0)
        watch.jumped(0, 900_000)
        assertTrue(again.isEmpty())
        assertEquals(0, film.stays)
    }

    /** Another sound: what is being prepared has the old one. */
    @Test fun anotherSoundCallsTheChangeOff() {
        val watch = watch(original)
        line(6.0)
        watch.slow(26)
        watch.second(26.0, 43.0, sound = 1)
        assertEquals(1, film.stays)
        film.answers(Change.REFUSED)
        assertEquals("asked again at once, with the new sound", listOf("720p", "720p"), names(film.asked))
        film.answers(Change.MADE)
        assertEquals(listOf(p720), made)
        assertTrue(again.isEmpty())
    }

    @Test fun anotherSoundAfterTheCutStartsAgain() {
        val watch = watch(original)
        line(6.0)
        watch.slow(26)
        watch.second(26.0, 43.0, sound = 1)
        film.answers(Change.MADE)
        assertEquals("the cut was made just before", listOf(p720), again)

        val second = watch(original)
        again.clear()
        second.slow(26)
        film.answers(Change.MADE)
        second.second(26.0, 43.0, sound = 1)
        assertEquals("it isn't on the screen yet", listOf(p720), again)
    }

    /** The cut to 1080p is made, 720p is being prepared, and the full film is still on the screen. */
    @Test fun aPickDuringASecondChangeStartsAgain() {
        for ((subtitles, sound, to) in listOf(Triple(true, 0, original), Triple(false, 1, p720))) {
            val watch = watch(original)
            again.clear()
            film.asked.clear()
            line(12.0)
            watch.slow(26)
            film.answers(Change.MADE)
            line(6.0)
            repeat(12) { watch.second(26.0 + it, 41.0 + it * 0.5) }
            assertEquals(listOf("1080p", "720p"), names(film.asked))
            watch.second(38.0, 47.0, subtitles, sound)
            film.answers(Change.REFUSED)
            assertEquals(listOf(to), again)
            film.cutIsSeen()
        }
    }

    /** Of a copy it isn't known which of the film's sounds it plays: that is no pick. */
    @Test fun theSoundOfACopyIsNoPick() {
        val watch = watch(original)
        line(6.0)
        watch.slow(26)
        film.answers(Change.MADE)
        watch.second(26.0, 43.0, sound = null)
        watch.second(27.0, 43.5, sound = 1)
        assertTrue(again.isEmpty())
    }

    /** Only the full film has subtitles, and with them it stays (D-168). */
    @Test fun subtitlesPickedDuringAChangeKeepTheFullFilm() {
        val watch = watch(original)
        line(6.0)
        watch.slow(26)
        repeat(20) {
            watch.second(26.0 + it, 43.0 + it * 0.5, subtitles = true)
            if (it == 0) film.answers(Change.REFUSED)
        }
        assertEquals(1, film.stays)
        assertEquals(1, film.asked.size)
        assertTrue(again.isEmpty())
    }

    @Test fun subtitlesPickedAfterTheCutBringTheFullFilmBack() {
        val watch = watch(original)
        line(6.0)
        watch.slow(26)
        film.answers(Change.MADE)
        watch.second(26.0, 43.0, subtitles = true)
        assertEquals(listOf(original), again)
        watch.second(27.0, 43.5, subtitles = true)
        assertEquals("once", listOf(original), again)

        val second = watch(original)
        again.clear()
        second.slow(26)
        second.second(26.0, 43.0, subtitles = true)
        film.answers(Change.MADE)
        assertEquals("the cut was made just before", listOf(original), again)
    }

    @Test fun aPickWithoutAChangeChangesNothing() {
        val watch = watch(original)
        line(6.0)
        watch.slow(10)
        watch.second(10.0, 35.0, sound = 1)
        watch.second(11.0, 35.5, sound = 1, subtitles = true)
        assertEquals(0, film.stays)
        assertTrue(again.isEmpty())
    }

    /** Between two copies the old one's download is held: that is no dead line. */
    @Test fun aHeldDownloadDoesNotMakeItForgetTheLine() {
        val watch = watch(p1080)
        line(5.0)
        watch.slow(26)
        assertEquals(1, film.asked.size)
        repeat(7) { watch.second(26.0 + it, 42.5) }
        assertEquals(5.0, meter.bps!! / 1_000_000.0, 0.1)
    }

    @Test fun aDeadLineIsForgotten() {
        val watch = watch(original)
        line(30.0)
        watch.good(20)
        repeat(4) { watch.second(20.0 + it, 60.0) }
        assertEquals(null, meter.bps)
        assertEquals(0, film.asked.size)
    }
}
