package com.deepak.videolibrary.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlMatrixTransformation
import androidx.media3.effect.GlShaderProgram
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.server.SoundPlace
import com.deepak.videolibrary.server.StreamPlan
import com.deepak.videolibrary.server.goesOnInItsFile
import com.deepak.videolibrary.server.soundOnScreen
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * One film that goes on as another stream while it plays (Phase 5D, D-167): a made-up film of 36 s (1280x720, a key frame
 * every 4 s, three sounds) and two smaller copies in 6 s pieces (stereo), from a server made up here. No network.
 */
@OptIn(UnstableApi::class)
class StretchSourceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val main = Handler(Looper.getMainLooper())
    private val server = FakeFilms()
    private val screen = TestScreen()
    private lateinit var player: ExoPlayer

    private val film = StreamPlan.Original
    private val p360 = copy("640x360")
    private val p240 = copy("426x240")
    private fun copy(size: String) = StreamPlan.Converted("https://server.test/$size/index.m3u8".toHttpUrl(), size)

    private data class Wait(val ms: Long, val atMs: Long)

    // What was seen while it played, 50 times a second.
    @Volatile private var error: PlaybackException? = null
    private val waits = CopyOnWriteArrayList<Wait>()
    private val nextFilms = CopyOnWriteArrayList<Int>()
    private val stepsBack = CopyOnWriteArrayList<Pair<Long, Long>>()
    private val stretches = CopyOnWriteArrayList<Pair<Stretch, Long>>()
    private val lengths = CopyOnWriteArrayList<Long>()
    private var lastPlace: Pair<Int, Long>? = null

    /** A picture on the screen: from which place of its stretch, and when it was shown. */
    private data class Picture(val inStretchMs: Long, val shownAtMs: Long)
    private val pictures = CopyOnWriteArrayList<Picture>()

    private val look = object : Runnable {
        override fun run() {
            val place = player.currentMediaItemIndex to player.currentPosition
            lastPlace?.let { if (it.first == place.first && place.second < it.second - 5) stepsBack += it.second to place.second }
            lastPlace = place
            player.stretchOnScreen()?.let { if (it != stretches.lastOrNull()?.first) stretches += it to place.second }
            if (place.first == 0 && player.duration > 0 && player.duration != lengths.lastOrNull()) lengths += player.duration
            main.postDelayed(this, 20)
        }
    }

    @After fun end() {
        onMain { main.removeCallbacks(look); if (::player.isInitialized) player.release() }
        screen.close()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun until(what: String, ms: Long = 15_000, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + ms
        while (!onMain(done)) {
            check(SystemClock.elapsedRealtime() < end) { "Not in time: $what (${onMain { "${player.playbackState} at ${player.currentPosition}" }}, error $error, asked ${server.asked})" }
            Thread.sleep(20)
        }
    }

    private fun fileSource(data: DataSource.Factory, name: String): MediaSource =
        filmFileFactory(data).setContinueLoadingCheckIntervalBytes(16_384).createMediaSource(MediaItem.fromUri("https://server.test/$name"))

    /** For what is asked for next, not for the film's own download. */
    @Volatile private var noNetwork = false
    private val offline = OkHttpClient.Builder().addInterceptor { throw ConnectException("Network is unreachable") }.build()

    private fun stream(plan: StreamPlan, suits: (TrackGroupArray) -> Boolean = { true }): FilmStream {
        val line = StretchLine({ (if (noNetwork && plan != film) offline else server.client).newCall(it) }, LineMeter())
        return FilmStream(plan, line, suits) {
            when (plan) {
                is StreamPlan.Converted -> convertedSource(line, plan.url.toString())
                StreamPlan.Original -> fileSource(line, "film.mkv")
            }
        }
    }

    private fun source(plan: StreamPlan, patienceMs: Long = 45_000, silenceMs: Long = 10_000) =
        StretchSource(MediaItem.fromUri("https://server.test/film"), stream(plan), patienceMs, silenceMs)
    private fun nextFilm() = fileSource(StretchLine(server.client, LineMeter()), "next.mkv")

    private fun play(vararg sources: MediaSource, aheadMs: Int = 10_000, afterAStopMs: Int = 500, effects: List<Effect> = emptyList()) {
        open(*sources, aheadMs = aheadMs, afterAStopMs = afterAStopMs, effects = effects)
        until("it plays") { player.currentPosition > 1_000 }
    }

    private fun open(vararg sources: MediaSource, aheadMs: Int = 10_000, afterAStopMs: Int = 500, effects: List<Effect> = emptyList()) {
        onMain {
            // The emulator's own decoder never says that the picture became smaller; Android's does.
            val renderers = DefaultRenderersFactory(instrumentation.targetContext).setMediaCodecSelector { mime, secure, tunneling ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).filterNot { "goldfish" in it.name }
            }
            player = ExoPlayer.Builder(instrumentation.targetContext, renderers)
                .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(maxOf(aheadMs - 2_000, afterAStopMs), aheadMs, 500, afterAStopMs).build()).build()
            player.addListener(object : Player.Listener {
                private var waitsSince = 0L
                private var started = false
                override fun onPlayerError(e: PlaybackException) { error = e }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_BUFFERING && started) waitsSince = SystemClock.elapsedRealtime()
                    if (state == Player.STATE_READY) {
                        started = true
                        if (waitsSince > 0) waits += Wait(SystemClock.elapsedRealtime() - waitsSince, player.currentPosition)
                        waitsSince = 0
                    }
                }
                override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                    if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) nextFilms += reason
                }
            })
            if (effects.isNotEmpty()) player.setVideoEffects(effects)
            player.setVideoFrameMetadataListener { us, atNs, _, _ -> pictures += Picture(us / 1_000, atNs / 1_000_000) }
            player.setVideoSurface(screen.surface)
            player.setMediaSources(sources.toList())
            player.prepare()
            player.play()
            main.post(look)
        }
    }

    private fun position() = onMain { player.currentPosition }
    private fun onScreen() = onMain { player.stretchOnScreen() }
    private fun width() = onMain { player.videoSize.width }

    /** Where the last stretch begins, by the player's own timeline. */
    private fun lastCutMs() = onMain {
        val timeline = player.currentTimeline
        val window = timeline.getWindow(0, Timeline.Window())
        timeline.getPeriod(window.lastPeriodIndex, Timeline.Period()).positionInWindowMs
    }

    private fun ask(source: StretchSource, plan: StreamPlan, startsAgain: Boolean = false, suits: (TrackGroupArray) -> Boolean = { true }): CopyOnWriteArrayList<Change> {
        val answers = CopyOnWriteArrayList<Change>()
        onMain { source.goOnIn(stream(plan, suits)) { answers += it; startsAgain } }
        return answers
    }

    private fun change(source: StretchSource, plan: StreamPlan, startsAgain: Boolean = false, suits: (TrackGroupArray) -> Boolean = { true }): Change {
        val answers = ask(source, plan, startsAgain, suits)
        until("the change to $plan") { answers.isNotEmpty() }
        return answers.single()
    }

    /** Fast up to the cut, and over it as people see it: with the sound already handed to Android the player slows down a second later. */
    private fun playsPast(cutMs: Long) {
        onMain { player.setPlaybackSpeed(3f) }
        until("near the cut at $cutMs") { player.currentPosition > cutMs - 2_000 }
        onMain { player.setPlaybackSpeed(1f) }
        // The player reckons its place on by itself until it has gone over the cut, on a slow emulator some 0.3 s.
        until("the cut at $cutMs") { player.currentPosition > cutMs + 300 && player.stretchOnScreen()!!.fromUs == cutMs * 1_000 }
    }

    private fun jumpTo(ms: Long) = onMain { player.seekTo(ms); lastPlace = null }

    /** Four times as fast, and what must be true of every film that changed: no stop, no jump, the same length, one film. */
    private fun playsToTheEnd() {
        onMain { player.setPlaybackSpeed(4f) }
        until("the end", 30_000) { error != null || player.playbackState == Player.STATE_ENDED }
        assertNull(error)
        assertTrue("it stood still: $waits", waits.all { it.ms < 500 })
        assertEquals("steps back", emptyList<Pair<Long, Long>>(), stepsBack)
        assertEquals("another film", emptyList<Int>(), nextFilms)
        assertEquals("its length", listOf(36_000L), lengths.map { (it + 50) / 100 * 100 }.distinct())
        assertTrue("to the end: ${position()}", position() > 35_800)
    }

    /** The same from just before the end: what the test is about has been seen already. */
    private fun jumpsToTheEnd() {
        jumpTo(33_000)
        until("it plays there") { player.isPlaying && player.currentPosition > 33_000 }
        waits.clear()
        playsToTheEnd()
    }

    @Test fun aFilmGoesOnAsASmallerCopy() {
        val source = source(film)
        play(source)
        assertEquals(1280, width())
        assertEquals(Change.MADE, change(source, p360))
        val cut = lastCutMs()
        assertEquals("at a piece's start: $cut", 0L, cut % 6_000)
        assertTrue("ahead of the picture", cut > position() && cut > 0)
        assertEquals(Stretch(0, film), onScreen())
        assertEquals(p360, source.goingTo)
        playsPast(cut)
        assertEquals(Stretch(cut * 1_000, p360), onScreen())
        until("it was seen") { stretches.size == 2 }
        assertTrue("not before the cut: $stretches", stretches.last().second >= cut)
        assertNull(source.goingTo)
        until("the smaller picture") { player.videoSize.width == 640 }
        playsToTheEnd()
        assertEquals("one change", 2, stretches.size)
    }

    @Test fun andBackToTheFullFilmAtAKeyFrame() {
        val source = source(p360)
        play(source)
        assertEquals(2, onMain { player.audioFormat?.channelCount })
        until("it rests after a piece") { !player.isLoading }
        val loaded = onMain { player.bufferedPosition }
        assertEquals(Change.MADE, change(source, film))
        val cut = lastCutMs()
        assertEquals("a key frame of the film: $cut", 0L, cut % 4_000)
        assertTrue("up to it sound and picture are both there for sure: $cut of $loaded", cut <= loaded - 1_000)
        playsPast(cut)
        assertEquals(Stretch(cut * 1_000, film), onScreen())
        assertEquals(6, onMain { player.audioFormat?.channelCount })
        until("the full picture") { player.videoSize.width == 1280 }
        playsToTheEnd()
    }

    /** For two seconds each word on the screen is that of its second. */
    private fun itsWordsComeInTime() {
        val words = HashSet<String>()
        repeat(100) {
            val (word, atMs) = onMain { player.currentCues.cues.singleOrNull()?.text?.toString() to player.currentPosition }
            if (word != null) assertEquals("at $atMs ms", "mot ${atMs / 1_000}", word.also(words::add))
            Thread.sleep(20)
        }
        assertTrue("$words", words.size >= 2)
    }

    /**
     * By itself the player reads all the subtitles that are loaded, far ahead of the picture. A cut would lie behind that, and the player would load
     * the film once more from its place on: on a slow line the picture would stand still for as long as that takes.
     */
    @Test fun aFilmWithASubtitleOnGoesOnAsASmallerCopy() {
        server.withItsOwnSubtitle()
        val source = source(film)
        play(source)
        itsWordsComeInTime()
        until("enough for a cut") { player.bufferedPosition > player.currentPosition + 8_000 }
        waits.clear()
        server.bytesPerSecond["film.mkv"] = 5_000
        val before = server.asked.count { it == "film.mkv" }
        assertEquals(Change.MADE, change(source, p360))
        val cut = lastCutMs()
        Thread.sleep(500)
        assertEquals("the film isn't asked for once more", before, server.asked.count { it == "film.mkv" })
        assertTrue("some words are still to come: $cut", cut > position() + 3_000)
        itsWordsComeInTime()
        until("the last word before the cut", 20_000) { player.currentCues.cues.singleOrNull()?.text.toString() == "mot ${cut / 1_000 - 1}" }
        until("the cut at $cut") { player.stretchOnScreen()!!.fromUs == cut * 1_000 }
        assertEquals("a copy has none", 0, onMain { player.currentCues.cues.size })
        assertEquals("it stood still", emptyList<Wait>(), waits)

        server.bytesPerSecond.clear()
        assertEquals(Change.MADE, change(source, film))
        playsPast(lastCutMs())
        itsWordsComeInTime()
        jumpsToTheEnd()
    }

    /** Back in full size the pictures begin where the cut lies, and go on one after the other. Its index leads to subtitles as well, and no picture begins there. */
    @Test fun backInFullSizeThePicturesGoOnAtOnce() {
        server.withItsOwnSubtitle()
        thePicturesGoOnAtOnceAfterTheWayBack()
    }

    @Test fun backInFullSizeThePicturesGoOnAtOnceInAFilmOfShortBlocks() {
        server.withItsOwnSubtitleInShortBlocks()
        thePicturesGoOnAtOnceAfterTheWayBack()
    }

    /** Better a jump to a place without a key frame than none at all. */
    @Test fun aFilmWhoseIndexKnowsNoPictureCanStillBeJumpedIn() {
        server.withAnIndexOfItsSubtitlesOnly()
        play(source(film))
        assertTrue("it can be jumped in", onMain { player.isCurrentMediaItemSeekable })
        jumpTo(20_500)
        until("it plays there") { player.isPlaying && player.currentPosition in 21_000..24_000 }
        assertNull(error)
    }

    private fun thePicturesGoOnAtOnceAfterTheWayBack() {
        val source = source(p360)
        play(source)
        until("enough for a cut") { player.bufferedPosition > player.currentPosition + 8_000 }
        assertEquals(Change.MADE, change(source, film))
        val cut = lastCutMs()
        playsPast(cut)
        until("some seconds of it") { player.currentPosition > cut + 4_500 }
        val seen = pictures.toList()
        val first = seen.indices.last { it > 0 && seen[it].inStretchMs < seen[it - 1].inStretchMs }
        val gaps = (first until seen.size).map { seen[it].shownAtMs - seen[it - 1].shownAtMs }
        val told = "cut at $cut, its first pictures ${seen.drop(first).take(6)}, before them ${seen[first - 1]}, longest gap ${gaps.max()} ms, at ${gaps.indexOf(gaps.max())} of ${gaps.size}"
        assertEquals("at a key frame: $told", 0L, cut % 4_000)
        assertTrue("the first picture lies at the cut: $told", seen[first].inStretchMs in 0..80)
        assertTrue("one after the other: $told", gaps.max() < 400)
    }

    /** The film plays what is loaded, and loads on when the line is back. Whether it has to stop is for picture and sound to say, not for its subtitles. */
    @Test fun aLineThatFailsDoesNotStopAFilmBetweenTwoWords() {
        server.withItsOwnSubtitle(every = 5)
        play(source(film), aheadMs = 25_000)
        until("enough for a while without a line") { player.bufferedPosition > player.currentPosition + 22_000 }
        waits.clear()
        val loaded = onMain { player.bufferedPosition }
        val before = server.asked.size
        server.broken += "film.mkv"
        server.calls["film.mkv"]!!.cancel()
        until("the player takes the line for gone") { error != null || server.asked.size >= before + 4 }
        assertNull("$loaded ms were loaded, and it is at ${position()}", error)
        server.broken.clear()
        until("more comes in") { player.bufferedPosition > loaded + 1_000 }
        val next = position() / 5_000 + 1
        until("the next word") { player.currentCues.cues.singleOrNull()?.text.toString() == "mot ${next * 5}" }
        assertEquals("it stood still", emptyList<Wait>(), waits)
    }

    /** No picture and no sound is read as far as that one. The player has to get it all the same: before, no film is over for it. */
    @Test fun aFilmWithASubtitleAfterItsLastPictureEnds() {
        server.withASubtitleAfterItsEnd()
        play(source(film))
        jumpTo(33_000)
        until("the end") { player.playbackState == Player.STATE_ENDED }
        assertNull(error)
    }

    /** The film's own file starts in English by itself, and the copy on the screen was made with its second sound. */
    @Test fun theSoundStaysOnTheWayUp() {
        val source = source(p360)
        play(source)
        val heard = CopyOnWriteArrayList<String?>()
        val second = onMain {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage("en").build()
            player.addAnalyticsListener(object : AnalyticsListener {
                override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, reuse: DecoderReuseEvaluation?) { heard += format.language }
            })
            player.goesOnInItsFile(SoundPlace(1, of = 3), null)
        }
        assertEquals(Change.MADE, change(source, film, suits = second))
        playsPast(lastCutMs())
        assertEquals("not one moment of English", listOf<String?>("fr"), heard)
        assertEquals(SoundPlace(1, of = 3), onMain { soundOnScreen(player.currentTracks) })
        jumpsToTheEnd()
    }

    @Test fun aSoundThisDeviceCantPlayKeepsTheCopy() {
        val source = source(p360)
        play(source)
        assertEquals("AC-3", Change.REFUSED, change(source, film, suits = onMain { player.goesOnInItsFile(SoundPlace(2, of = 3), null) }))
        assertEquals("the file has other sounds than the server says", Change.REFUSED, change(source, film, suits = onMain { player.goesOnInItsFile(SoundPlace(0, of = 2), null) }))
        jumpsToTheEnd()
        assertEquals(listOf(Stretch(0, p360)), stretches.map { it.first })
    }

    /** What the app's smoothing demands: one size for all its pictures, until it is told that a stream has ended. */
    @Test fun theSmoothingIsToldOfTheNewSize() {
        val sizes = CopyOnWriteArrayList<Pair<Int, Int>>()
        val untold = CopyOnWriteArrayList<String>()
        val pictures = AtomicInteger()
        val strict = GlEffect { context, useHdr ->
            val inner = GlMatrixTransformation { GlUtil.create4x4IdentityMatrix() }.toGlShaderProgram(context, useHdr)
            object : GlShaderProgram by inner {
                private var size: Pair<Int, Int>? = null
                override fun queueInputFrame(glObjectsProvider: GlObjectsProvider, inputTexture: GlTextureInfo, presentationTimeUs: Long) {
                    val now = inputTexture.width to inputTexture.height
                    if (size != null && size != now) untold += "$size, then $now"
                    if (sizes.lastOrNull() != now) sizes += now
                    size = now
                    pictures.incrementAndGet()
                    inner.queueInputFrame(glObjectsProvider, inputTexture, presentationTimeUs)
                }
                override fun signalEndOfCurrentInputStream() { size = null; inner.signalEndOfCurrentInputStream() }
                override fun flush() { size = null; inner.flush() }
            }
        }
        val source = source(film)
        play(source, effects = listOf(strict))
        assertEquals(Change.MADE, change(source, p360))
        playsPast(lastCutMs())
        assertEquals(Change.MADE, change(source, film))
        playsPast(lastCutMs())
        until("the full picture again") { sizes.size >= 3 }
        jumpTo(33_000)
        val before = pictures.get()
        // Not to the end: with an effect on Media3 1.6 never ends a film whose last pictures are late by half a second, as an emulator's can be.
        until("the pictures go on after a jump") { pictures.get() > before + 20 }
        assertNull(error)
        assertEquals(emptyList<String>(), untold)
        assertEquals(listOf(1280 to 720, 640 to 360, 1280 to 720), sizes)
    }

    /** The line is wanted for the new copy at once: the server makes only two at a time, and the old one is not needed. */
    @Test fun fromOneCopyToTheOther() {
        val source = source(p360)
        play(source)
        assertEquals(Change.MADE, change(source, p240))
        playsPast(lastCutMs())
        playsToTheEnd()
        val after = server.asked.dropWhile { !it.startsWith("426x240") }
        assertEquals("none of the old copy's pieces", emptyList<String>(), after.filter { it.startsWith("640x360") })
        assertEquals(426, width())
    }

    @Test fun aSecondChangeBeforeTheFirstIsSeen() {
        val source = source(film)
        play(source)
        assertEquals(Change.MADE, change(source, p360))
        val first = lastCutMs()
        until("more is loaded") { player.bufferedPosition > first + 6_300 }
        assertEquals(Change.MADE, change(source, p240))
        val second = lastCutMs()
        assertTrue("$first, then $second", second > first && second % 6_000 == 0L)
        assertEquals(Stretch(0, film), onScreen())
        playsPast(first)
        playsPast(second)
        playsToTheEnd()
        assertEquals(listOf(Stretch(0, film), Stretch(first * 1_000, p360), Stretch(second * 1_000, p240)), stretches.map { it.first })
    }

    @Test fun theOldDownloadEnds() {
        server.bytesPerSecond["film.mkv"] = 90_000
        val source = source(film)
        play(source, aheadMs = 60_000)
        until("enough for a cut") { player.bufferedPosition > 7_500 }
        assertEquals(Change.MADE, change(source, p360))
        val then = server.sent["film.mkv"]
        Thread.sleep(700)
        assertEquals("not one byte more", then, server.sent["film.mkv"])
        assertTrue(server.calls["film.mkv"]!!.isCanceled())
        assertEquals("the old one is still on the screen", Stretch(0, film), onScreen())
        jumpsToTheEnd()
    }

    /**
     * Tried with the real server on a line of 6 Mbit/s: the film went on filling the line with what comes after the cut, and
     * what the copy needs, its list and then its first piece, had to wait behind that for seconds.
     */
    @Test fun theOldDownloadEndsWhenTheCopyIsAskedFor() {
        server.bytesPerSecond["film.mkv"] = 90_000
        server.lateMs["640x360/index.m3u8"] = 1_000
        val source = source(film)
        play(source, aheadMs = 60_000)
        until("enough for a cut") { player.bufferedPosition > 9_000 }
        val answers = ask(source, p360)
        until("the list is asked for") { server.calls.containsKey("640x360/index.m3u8") }
        Thread.sleep(300)
        assertTrue("before the list is there", server.calls["film.mkv"]!!.isCanceled())
        until("the change") { answers.isNotEmpty() }
        assertEquals(Change.MADE, answers.single())
        jumpsToTheEnd()
    }

    @Test fun afterARefusalTheFilmLoadsOn() {
        server.bytesPerSecond["film.mkv"] = 90_000
        server.busy += "640x360/1.ts"
        val source = source(film)
        play(source, aheadMs = 60_000)
        until("enough for a cut") { player.bufferedPosition > 7_500 }
        assertEquals(Change.REFUSED, change(source, p360))
        val loaded = onMain { player.bufferedPosition }
        until("more of it comes in") { player.bufferedPosition > loaded + 3_000 }
        server.bytesPerSecond.clear()
        playsToTheEnd()
        assertEquals(listOf(Stretch(0, film)), stretches.map { it.first })
    }

    @Test fun busyLeavesTheFilmAsItIs() {
        server.busy += "640x360/1.ts"
        val source = source(film)
        play(source)
        assertEquals(Change.REFUSED, change(source, p360))
        assertNull(source.goingTo)
        jumpsToTheEnd()
        assertEquals(listOf(Stretch(0, film)), stretches.map { it.first })
        assertEquals(1280, width())
    }

    @Test fun aCopyThatNeverComesLeavesTheFilmAsItIs() {
        server.lateMs["640x360/1.ts"] = 60_000
        val source = source(film, patienceMs = 1_500)
        play(source)
        assertEquals(Change.REFUSED, change(source, p360))
        until("nothing is asked for any more") { server.calls["640x360/1.ts"]!!.isCanceled() }
        jumpsToTheEnd()
        assertEquals(1280, width())
    }

    @Test fun aCutBehindThePictureIsNotMade() {
        server.lateMs["640x360/1.ts"] = 5_000
        val source = source(film)
        play(source)
        assertEquals(Change.TOO_LATE, change(source, p360))
        assertNull(source.goingTo)
        jumpsToTheEnd()
        assertEquals(listOf(Stretch(0, film)), stretches.map { it.first })
    }

    @Test fun stayUndoesAChange() {
        server.lateMs["640x360/1.ts"] = 1_500
        val source = source(film)
        play(source)
        val answers = ask(source, p360)
        until("the piece is asked for") { server.calls.containsKey("640x360/1.ts") }
        onMain { source.stay() }
        until("it is called off") { source.goingTo == null }
        until("nothing is asked for any more") { server.calls["640x360/1.ts"]!!.isCanceled() }
        Thread.sleep(1_800)
        jumpsToTheEnd()
        assertEquals(listOf(Stretch(0, film)), stretches.map { it.first })
        assertEquals(listOf(Change.REFUSED), answers)
    }

    /** After the cut, still before it, back to a moment that isn't loaded any more. */
    @Test fun aHeldStretchThatMustLoadAgainIsLetGo() {
        val source = source(film)
        play(source)
        assertEquals(Change.MADE, change(source, p360))
        val cut = lastCutMs()
        jumpTo(0)
        until("the cut, played again") { player.currentPosition > cut + 700 }
        assertEquals(Stretch(cut * 1_000, p360), onScreen())
        assertTrue("and its download ends again", server.calls["film.mkv"]!!.isCanceled())
        jumpsToTheEnd()
    }

    @Test fun aJumpBackPlaysTheSizeInUse() {
        val source = source(film)
        play(source)
        assertEquals(Change.MADE, change(source, p360))
        val cut = lastCutMs()
        playsPast(cut)
        val before = server.asked.count { it == "film.mkv" }
        jumpTo(2_000)
        until("it plays") { player.isPlaying && player.currentPosition > 2_500 }
        assertEquals(Stretch(0, p360), onScreen())
        assertEquals(640, width())
        jumpsToTheEnd()
        assertEquals("the full film isn't asked for", before, server.asked.count { it == "film.mkv" })
    }

    /** The cut is made and the full film still on the screen: what comes after it is the new size already. */
    @Test fun aJumpOverTheCutGoesOnInTheNewSize() {
        val source = source(film)
        play(source)
        assertEquals(Change.MADE, change(source, p360))
        val before = server.asked.count { it == "film.mkv" }
        jumpTo(31_000)
        until("it plays there") { error != null || (player.isPlaying && player.currentPosition > 31_500) }
        assertNull(error)
        assertEquals(p360, onScreen()!!.plan)
        assertEquals("the full film isn't asked for", before, server.asked.count { it == "film.mkv" })
        jumpsToTheEnd()
    }

    /** The place moved while the new stream was prepared: a cut past what is loaded would leave a hole. */
    @Test fun aJumpBackDuringAChangeLeavesNoHole() {
        server.lateMs["640x360/1.ts"] = 1_000
        server.bytesPerSecond["film.mkv"] = 90_000
        val source = source(film)
        play(source)
        until("enough for a cut") { player.bufferedPosition > 7_500 }
        val answers = ask(source, p360)
        until("the piece is asked for") { server.calls.containsKey("640x360/1.ts") }
        jumpTo(0)
        until("an answer") { answers.isNotEmpty() }
        assertEquals(Change.TOO_LATE, answers.single())
        server.bytesPerSecond.clear()
        playsToTheEnd()
    }

    /** The first change is cut but not on the screen yet, the second is being prepared: the stretch it goes on from is loaded anew. */
    @Test fun aJumpBackDuringASecondChange() {
        for (piece in 1..5) server.lateMs["426x240/$piece.ts"] = 1_500
        val source = source(film)
        play(source)
        assertEquals(Change.MADE, change(source, p360))
        val cut = lastCutMs()
        until("more is loaded") { player.bufferedPosition > cut + 6_300 }
        val answers = ask(source, p240)
        until("a piece is asked for") { server.asked.any { it.startsWith("426x240/") && it.endsWith(".ts") } }
        server.bytesPerSecond["film.mkv"] = 40_000
        jumpTo(0)
        until("an answer") { error != null || answers.isNotEmpty() }
        assertNull(error)
        assertEquals(Change.REFUSED, answers.single())
        Thread.sleep(2_000)
        server.bytesPerSecond.clear()
        playsPast(cut)
        assertEquals(p360, onScreen()!!.plan)
        jumpsToTheEnd()
    }

    @Test fun nextDuringAChangeDropsIt() {
        server.lateMs["640x360/1.ts"] = 60_000
        val source = source(film)
        play(source, nextFilm())
        ask(source, p360)
        until("the piece is asked for") { server.calls.containsKey("640x360/1.ts") }
        onMain { player.seekToNextMediaItem() }
        until("the next film") { player.currentMediaItemIndex == 1 && player.isPlaying }
        until("nothing is asked for any more") { server.calls["640x360/1.ts"]!!.isCanceled() }
        assertNull(source.goingTo)
        onMain { player.seekTo(0, 3_000) }
        until("the first film again") { player.currentMediaItemIndex == 0 && player.isPlaying && player.currentPosition > 3_500 }
        assertEquals(Stretch(0, film), onScreen())
        assertNull(error)
        assertEquals("and it can change", Change.MADE, change(source, p240))
    }

    @Test fun aChangeDoesNotOpenTheNextFilm() {
        val source = source(film)
        play(source, nextFilm())
        assertEquals(Change.MADE, change(source, p360))
        val cut = lastCutMs()
        playsPast(cut)
        assertFalse("${server.asked}", "next.mkv" in server.asked)
    }

    @Test fun theNextFilmFollowsAsBefore() {
        val source = source(film)
        play(source, nextFilm())
        assertEquals(Change.MADE, change(source, p360))
        playsPast(lastCutMs())
        // Not all of it: on a busy PC the emulator's decoder is slower than four times the speed.
        jumpTo(33_000)
        until("it plays there") { player.isPlaying && player.currentPosition > 33_000 }
        waits.clear()
        until("the next film") { player.currentMediaItemIndex == 1 && player.currentPosition > 1_000 }
        assertEquals(listOf(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO), nextFilms)
        assertNull(error)
        assertTrue("it stood still: $waits", waits.all { it.ms < 500 })
        assertNull("the next film has no stretches", onScreen())
    }

    /** The player's own way out of an error, for a film that hasn't changed: open it again, at the same place. */
    @Test fun afterAnErrorItOpensAgainAsBefore() {
        server.broken += "film.mkv"
        val source = source(film)
        open(source)
        until("the error", 20_000) { error != null }
        server.broken.clear()
        onMain { error = null; player.prepare() }
        until("it plays") { player.currentPosition > 1_000 }
        assertEquals(Change.MADE, change(source, p360))
        jumpsToTheEnd()
    }

    /**
     * The server needs longer for the copy than what is loaded lasts. The film's own download has ended for it: the picture would
     * stand still without a word for as long as the player is patient.
     */
    @Test fun aPieceThatIsStillNotThereAtTheEndOfWhatIsLoadedIsTooLate() {
        server.lateMs["640x360/1.ts"] = 40_000
        val source = source(film)
        play(source)
        val answers = ask(source, p360)
        until("the piece is asked for") { server.calls.containsKey("640x360/1.ts") }
        until("the film's download has ended") { !player.isLoading || server.calls["film.mkv"]!!.isCanceled() }
        val loadedTo = onMain { player.setPlaybackSpeed(3f); player.bufferedPosition }
        until("an answer") { answers.isNotEmpty() }
        assertEquals(Change.TOO_LATE, answers.single())
        assertTrue("what was loaded is played first: ${position()} of $loadedTo", position() > loadedTo - 2_500)
        until("the piece isn't waited for any more") { server.calls["640x360/1.ts"]!!.isCanceled() }
    }

    /** So little is loaded that a cut would come too late: the film starts again in the copy, but not before that one is there. */
    @Test fun whatIsLoadedIsPlayedUntilTheNewStart() {
        server.lateMs["640x360/0.ts"] = 1_500
        val source = source(film)
        play(source, aheadMs = 3_500)
        val from = position()
        assertEquals(Change.TOO_LATE, change(source, p360))
        assertTrue("its piece was asked for: ${server.asked}", "640x360/0.ts" in server.asked)
        assertTrue("and the film played meanwhile: from $from to ${position()}", position() > from + 1_000)
        assertEquals("without a stop", emptyList<Wait>(), waits)
    }

    /** Started again for a copy that isn't to be had, the film would lose what is loaded, and play at full size for good (tried with the real server). */
    @Test fun aBusyServerKeepsAFilmThatIsAboutToStop() {
        server.busy += "640x360/0.ts"
        val source = source(film)
        play(source, aheadMs = 3_500)
        assertEquals(Change.REFUSED, change(source, p360))
        playsToTheEnd()
        assertEquals(listOf(Stretch(0, film)), stretches.map { it.first })
    }

    /** The server's no takes a while on a slow line, and all that was loaded is played by then. */
    @Test fun aNoIsHeardAlsoWhenNothingIsLeft() {
        server.busy += "640x360/0.ts"
        server.lateMs["640x360/index.m3u8"] = 2_000
        server.lateMs["640x360/0.ts"] = 2_400
        val source = source(film)
        play(source, aheadMs = 3_500)
        onMain { player.setPlaybackSpeed(3f) }
        assertEquals(Change.REFUSED, change(source, p360))
        until("it goes on") { player.isPlaying }
        waits.clear()
        playsToTheEnd()
    }

    /** A tunnel: started again, the film would find no line either, and after the tunnel it would have to wait for the copy as well. */
    @Test fun withoutAnyAnswerTheFilmGoesOnWithItsOwnDownload() {
        server.lateMs["640x360/index.m3u8"] = 60_000
        val source = source(film, silenceMs = 5_000)
        play(source, aheadMs = 3_500)
        onMain { player.setPlaybackSpeed(3f) }
        val began = SystemClock.elapsedRealtime()
        assertEquals("all that was loaded is long played", Change.NO_ANSWER, change(source, p360))
        val ms = SystemClock.elapsedRealtime() - began
        assertTrue("$ms ms", ms in 5_000..6_500)
        assertNull(source.goingTo)
        until("it goes on") { player.isPlaying }
        waits.clear()
        playsToTheEnd()
        assertEquals(listOf(Stretch(0, film)), stretches.map { it.first })
    }

    /** Also from one copy to another, when more is loaded than is played until then. */
    @Test fun fromCopyToCopyWithoutAnyAnswerItGoesOnToo() {
        server.lateMs["640x360/2.ts"] = 3_000
        server.lateMs["426x240/index.m3u8"] = 60_000
        val source = source(p360, silenceMs = 1_500)
        play(source, aheadMs = 8_000)
        assertEquals(Change.NO_ANSWER, change(source, p240))
        jumpsToTheEnd()
        assertEquals(listOf(Stretch(0, p360)), stretches.map { it.first })
    }

    /** The same when each try fails at once, as without any network: nobody has said no. */
    @Test fun withoutANetworkItIsNoAnswerEither() {
        val source = source(film)
        play(source)
        noNetwork = true
        assertEquals(Change.NO_ANSWER, change(source, p360))
        jumpsToTheEnd()
        assertEquals(1280, width())
    }

    /** Of no use any more, and the new start would have to wait behind it: with the real server for 16 s on a slow line. */
    @Test fun aFilmThatStartsAgainTakesInNoMoreOfTheOldSize() {
        server.bytesPerSecond["film.mkv"] = 40_000
        val source = source(film)
        play(source, aheadMs = 60_000)
        assertEquals(Change.TOO_LATE, change(source, p360, startsAgain = true))
        val then = server.sent["film.mkv"]
        Thread.sleep(700)
        assertEquals("not one byte more", then, server.sent["film.mkv"])
    }

    /**
     * After a stop the app's player wants 5 s before it goes on. With less than that loaded, and its download ended for the copy,
     * the picture would stand there for as long as the server needs. A server that hasn't said no in 3 s is making the piece, and
     * a new start waits for the same one, with a word about it (tried with the real server: 5 s less than after the whole piece).
     */
    @Test fun aFilmThatStandsStillStartsAgainSoon() {
        for (piece in 0..5) server.lateMs["640x360/$piece.ts"] = 60_000
        val source = source(film)
        play(source, afterAStopMs = 5_000)
        server.bytesPerSecond["film.mkv"] = 13_000
        onMain { player.setPlaybackSpeed(3f) }
        until("it stands still, half as much comes in as it needs") { player.playbackState == Player.STATE_BUFFERING }
        onMain { player.setPlaybackSpeed(1f) }
        until("a little is loaded again") { player.bufferedPosition > player.currentPosition + 2_500 }
        server.lateMs["640x360/index.m3u8"] = 1_000
        val began = SystemClock.elapsedRealtime()
        assertEquals(Change.TOO_LATE, change(source, p360))
        val ms = SystemClock.elapsedRealtime() - began
        assertTrue("3 s after its list has come: $ms ms", ms in 4_000..4_900)
    }

    /**
     * The copy's piece has come, and the picture is less than a second before it. The film starts again where that piece begins: for the one
     * before, the server would have to begin anew (6 s of waiting, seen with the real one).
     */
    @Test fun aFilmThatJustMissesItsCutStartsAgainThere() {
        val source = source(film)
        play(source, aheadMs = 8_000)
        server.lateMs["640x360/1.ts"] = onMain { 5_400 - player.currentPosition }
        assertEquals(Change.TOO_LATE, change(source, p360, startsAgain = true))
        val at = onMain { player.currentPosition }
        assertTrue("$at ms", at in 6_000..6_900)
        assertTrue("$waits", waits.isEmpty())
        assertFalse("${server.asked}", "640x360/0.ts" in server.asked)
    }

    /** The piece isn't here yet, less than a second is left, and where it begins lies in that second: the film plays up to there first, too. */
    @Test fun aFilmThatIsAboutToStopGoesOnToWhereThePieceBegins() {
        server.lateMs["640x360/1.ts"] = 60_000
        val source = source(film)
        play(source, aheadMs = 6_200)
        val loadedTo = onMain { player.bufferedPosition }
        assertTrue("$loadedTo ms", loadedTo in 6_500..6_700)
        // It is looked at every half second from now on: also between 5.7 and 6 s.
        until("it plays a little further") { player.currentPosition > 1_250 }
        assertEquals(Change.TOO_LATE, change(source, p360, startsAgain = true))
        val at = position()
        assertTrue("$at ms, loaded to $loadedTo", at >= 6_000)
        assertFalse("${server.asked}", "640x360/0.ts" in server.asked)
    }

    /** The picture stands, and too little is loaded to get it going: it never comes to where that piece begins, and a new start needs the one before. */
    @Test fun aFilmThatStandsAsksForThePieceOnTheScreen() {
        server.lateMs["640x360/1.ts"] = 60_000
        server.lateMs["640x360/0.ts"] = 1_000
        val source = source(film)
        play(source, aheadMs = 3_500)
        until("a piece begins ahead of the picture") { player.bufferedPosition > 6_500 }
        onMain { player.pause() }
        val began = SystemClock.elapsedRealtime()
        assertEquals(Change.TOO_LATE, change(source, p360, startsAgain = true))
        val ms = SystemClock.elapsedRealtime() - began
        assertTrue("${server.asked}", "640x360/0.ts" in server.asked)
        assertTrue("as soon as that one has come: $ms ms", ms < 2_500)
    }

    /** Also from one copy to another. */
    @Test fun fromCopyToCopyWhatIsLoadedIsPlayedUntilTheNewStart() {
        server.bytesPerSecond["640x360/0.ts"] = 25_000
        server.lateMs["426x240/0.ts"] = 1_000
        val source = source(p360)
        play(source)
        val from = position()
        assertEquals(Change.TOO_LATE, change(source, p240, startsAgain = true))
        assertTrue("its piece was asked for: ${server.asked}", "426x240/0.ts" in server.asked)
        assertTrue("and the film played meanwhile: from $from to ${position()}", position() > from + 700)
        assertEquals("without a stop", emptyList<Wait>(), waits)
    }

    /**
     * From one copy to another the device keeps its place on the server: there is no no to wait for (tried with the real server: a line that
     * fell twice in 15 s, and the film stood for 8 s).
     */
    @Test fun fromCopyToCopyAFilmThatIsTooLateStartsAgainAtOnce() {
        server.lateMs["640x360/1.ts"] = 60_000
        server.lateMs["426x240/0.ts"] = 2_500
        val source = source(p360)
        play(source)
        until("less than a second is left") { player.currentPosition > 5_200 }
        val began = SystemClock.elapsedRealtime()
        assertEquals(Change.TOO_LATE, change(source, p240, startsAgain = true))
        val ms = SystemClock.elapsedRealtime() - began
        assertTrue("$ms ms", ms < 1_000)
        assertFalse("the new start asks for its piece: ${server.asked}", "426x240/0.ts" in server.asked)
    }

    /** The way up is cut but still ahead of the picture, and hardly anything of the full film has come in: it is the picture's place that is wanted. */
    @Test fun aSecondChangeThatIsTooLateAsksForThePieceOnTheScreen() {
        server.bytesPerSecond["film.mkv"] = 8_000
        val source = source(p360)
        play(source, aheadMs = 8_000)
        onMain { player.pause() }
        jumpTo(7_000)
        until("enough for a cut") { player.bufferedPosition > 13_000 }
        assertEquals(Change.MADE, change(source, film))
        assertEquals(Stretch(0, p360), onScreen())
        ask(source, p240)
        fun pieces() = server.asked.filter { it.startsWith("426x240/") && it.endsWith(".ts") }
        until("a piece is asked for") { pieces().isNotEmpty() }
        assertEquals("426x240/1.ts", pieces().first())
    }

    /** After the jump the film's own file has to be opened anew, and until then nobody can say how much of it is loaded. */
    @Test fun aChangeWhileTheFilmOpensAnewIsRefused() {
        val source = source(p360)
        play(source)
        assertEquals(Change.MADE, change(source, film))
        playsPast(lastCutMs())
        server.lateMs["film.mkv"] = 1_500
        val before = server.asked.count { it == "film.mkv" }
        jumpTo(200)
        until("the film is asked for again") { server.asked.count { it == "film.mkv" } > before }
        assertEquals(Change.REFUSED, change(source, p240))
        jumpsToTheEnd()
    }

    /** The player works out the second jump before it has heard that the first one did away with the stretch it leads to. */
    @Test fun aJumpToAStretchThatHasJustGone() {
        val source = source(film)
        play(source)
        val cuts = listOf(p360, p240).map { plan ->
            assertEquals(Change.MADE, change(source, plan))
            lastCutMs().also(::playsPast)
        }
        // On the player's own thread, in this order: the first jump, its period, the second jump, and only then the shorter list.
        val both = CountDownLatch(1)
        val firstDone = CountDownLatch(1)
        val secondAsked = CountDownLatch(1)
        onMain {
            val playback = Handler(player.playbackLooper)
            playback.post { both.await() }
            player.seekTo(2_000)
            playback.post { firstDone.countDown(); secondAsked.await() }
            both.countDown()
            firstDone.await()
            player.seekTo(cuts[0] + 1_000)
            lastPlace = null
            secondAsked.countDown()
        }
        until("it plays there") { error != null || (player.isPlaying && player.currentPosition > cuts[0] + 1_500) }
        assertNull(error)
        assertEquals(p240, onScreen()!!.plan)
        jumpsToTheEnd()
    }

    /** The rest of the film is here: another size gains nothing, and the player would start anew from its place for it. */
    @Test fun aFilmThatIsLoadedToItsEndStaysAsItIs() {
        val source = source(p360)
        play(source, aheadMs = 60_000)
        until("all of it is loaded") { player.bufferedPosition > 35_900 }
        assertEquals(Change.REFUSED, change(source, film))
        assertEquals(Change.REFUSED, change(source, p240))
        assertTrue("nothing was asked for in vain: ${server.asked}", server.asked.none { it == "film.mkv" || "426x240" in it })
        playsToTheEnd()
        assertEquals(listOf(Stretch(0, p360)), stretches.map { it.first })
    }

    /**
     * It reaches the player after the cut and before the old download ends. That one rests, as it does between a copy's pieces,
     * and has to load up to the cut once more; ended then, the film stood still for good.
     */
    @Test fun aJumpBackInTheMomentOfTheCut() {
        val source = source(p360)
        play(source)
        until("the beginning has been shown, and it rests") { player.currentPosition > 2_500 && !player.isLoading }
        assertEquals(Change.MADE, change(source, p240) { jumpTo(200); true })
        val cut = lastCutMs()
        playsPast(cut)
        assertEquals(Stretch(cut * 1_000, p240), onScreen())
        stepsBack.clear()
        jumpsToTheEnd()
    }

    @Test fun manyJumpsInARow() {
        val source = source(film)
        // Loaded less far ahead: the third change must come before the film is loaded to its end.
        play(source, aheadMs = 8_000)
        for (plan in listOf(p360, p240, film)) {
            assertEquals(Change.MADE, change(source, plan))
            // Not faster: a busy PC's decoder falls behind then, and the film loads on to its end before the cut is seen.
            val cut = lastCutMs()
            jumpTo(cut - 300)
            until("the cut at $cut") { player.currentPosition > cut + 200 && player.stretchOnScreen()!!.fromUs == cut * 1_000 }
        }
        val random = java.util.Random(5)
        repeat(60) {
            jumpTo(random.nextInt(30_000).toLong())
            Thread.sleep(random.nextInt(40).toLong())
        }
        until("it plays") { error != null || player.isPlaying }
        assertNull(error)
        stepsBack.clear()
        jumpsToTheEnd()
    }

    @Test fun itsPauseIsKept() {
        val source = source(film)
        play(source)
        onMain { player.pause() }
        Thread.sleep(200)
        val at = position()
        assertEquals(Change.MADE, change(source, p360))
        Thread.sleep(300)
        assertEquals(at, position())
        assertFalse(onMain { player.playWhenReady })
        val cut = lastCutMs()
        onMain { player.play() }
        playsPast(cut)
        assertEquals(Stretch(cut * 1_000, p360), onScreen())
        jumpsToTheEnd()
    }
}
