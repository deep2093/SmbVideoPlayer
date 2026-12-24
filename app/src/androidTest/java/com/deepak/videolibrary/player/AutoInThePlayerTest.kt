package com.deepak.videolibrary.player

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.runtime.mutableStateMapOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.server.PlannedStream
import com.deepak.videolibrary.server.PlaybackCalls
import com.deepak.videolibrary.server.QualityPick
import com.deepak.videolibrary.server.SoundPicks
import com.deepak.videolibrary.server.SoundPlace
import com.deepak.videolibrary.server.StreamPlan
import com.deepak.videolibrary.server.mayPauseAway
import com.deepak.videolibrary.server.planWith
import com.deepak.videolibrary.server.qualityChips
import com.deepak.videolibrary.server.qualityLabel
import com.deepak.videolibrary.server.soundOnScreen
import com.deepak.videolibrary.server.speedFor
import com.deepak.videolibrary.server.subtitleOnScreen
import com.skywing.api.PlaybackSound
import com.skywing.client.connect.Address
import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ChoiceReason
import com.skywing.client.skywing.DeviceVideo
import com.skywing.client.skywing.PlaybackOption
import com.skywing.client.skywing.PlaybackOptions
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

private const val PATH = "Films/one.mkv"

/** Auto in the player (Phase 5D): what the screen shows, and what is asked, when a film goes on in another size. No network. */
@OptIn(UnstableApi::class)
class AutoInThePlayerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val server = FakeFilms()
    private val anyScreen = DeviceVideo(hevcMain10 = true, hdr10 = true, hlg = true)

    private fun option(quality: String, path: String, bitrate: Long, width: Int, height: Int) =
        PlaybackOption(quality, "https://server.test/$path".toHttpUrl(), "h264", width, height, "none", bitrate)

    private val original = option("original", "film.mkv", 14_000_000, 3840, 2160)
    private val p1080 = option("1080p", "426x240/index.m3u8", 8_160_000, 1920, 1080)
    private val p720 = option("720p", "640x360/index.m3u8", 4_160_000, 1280, 720)

    /** The film's own three; the emulator can't play the German one. */
    private var options = PlaybackOptions(
        original, listOf(p1080, p720), notConverted = null,
        sounds = listOf(PlaybackSound(1, "aac", "eng", isDefault = true), PlaybackSound(2, "aac", "fre"), PlaybackSound(3, "ac3", "ger")),
    )

    private val heard = CopyOnWriteArrayList<Long>()
    private val calls = object : PlaybackCalls {
        override suspend fun choices(itemId: String, via: Address): ApiResult<PlaybackOptions> = ApiResult.Ok(options)
        override suspend fun speed(via: Address): ApiResult<Long> = ApiResult.Unreachable
        override fun heard(bps: Long) { heard += bps }
    }
    private val log = CopyOnWriteArrayList<String>()
    private val changes get() = log.filter { " to " in it }
    private val sounds = SoundPicks()
    private var network: PlaybackCalls = calls
    private val auto = AutoPlay(server.client, { network }, sounds) { log += it }
    private val planned = mutableStateMapOf<String, PlannedStream>()
    private var again = 0

    private lateinit var scenario: ActivityScenario<ComponentActivity>
    private lateinit var player: ExoPlayer
    private val screen = TestScreen()

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun until(what: String, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 15_000
        while (!onMain(done)) {
            check(SystemClock.elapsedRealtime() < end) { "Not in time: $what (asked ${server.asked}, log $log, error ${onMain { player.playerError }})" }
            Thread.sleep(20)
        }
    }

    @Before fun start() {
        // Else the small film is loaded to its end before anything can change.
        server.bytesPerSecond["film.mkv"] = 90_000
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
    }

    @After fun end() {
        if (::player.isInitialized) onMain { player.release() }
        scenario.close()
        screen.close()
    }

    private val film = MediaItem.fromUri(original.url.toString())

    private fun source(stream: PlannedStream, via: Address = Address.OUTSIDE, pick: QualityPick = QualityPick.Auto) =
        auto.source(PATH, film, stream, via, pick, anyScreen, originalShows = true)

    private fun stream(option: PlaybackOption, sound: Int = 0) = PlannedStream(
        if (option == original) StreamPlan.Original else options.planWith(option, SoundPlace(sound, of = 3).takeIf { options.sounds.isNotEmpty() }, anyScreen)!!,
        options, ChoiceReason.NO_SPEED, null, option,
    )

    /** The film opens in [option], on a screen with Auto's eyes on it; a player that was there before is gone. */
    private fun play(option: PlaybackOption, sound: Int = 0) {
        planned[PATH] = stream(option, sound)
        scenario.onActivity { activity ->
            if (::player.isInitialized) player.release()
            player = ExoPlayer.Builder(instrumentation.targetContext)
                .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(8_000, 10_000, 500, 500).build()).build()
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage("en").build()
            player.setVideoFrameMetadataListener { _, releaseNs, _, _ -> auto.pictures.shown(releaseNs) }
            player.setVideoSurface(screen.surface)
            player.setMediaSource(ChosenSource(film) { checkNotNull(source(stream(option, sound))) })
            activity.setContent { AutoEyes(player, auto, { PATH }, planned) { again++ } }
            player.prepare()
            player.play()
        }
        until("it plays, with enough for a cut") { player.currentPosition > 1_000 && player.bufferedPosition > 7_500 }
    }

    /** Auto is told of a long film on a line of [mbit] Mbit/s, with [leftS] loaded ahead, as if [seconds] had gone by like this. The player says itself what it says of subtitles. */
    private fun line(mbit: Double, leftS: Int, grows: Double, seconds: Int = 900) = onMain {
        theLineReads(mbit)
        val watch = checkNotNull(auto.watch(player, PATH) { again++ })
        val began = SystemClock.elapsedRealtime()
        val subtitles = player.filmFacts(began).subtitles
        repeat(seconds) { watch.look(FilmFacts(began + it * 1_000L, it * 1_000L, (leftS * 1_000 + it * 1_000 * grows).toLong(), 3_600_000, true, true, 1f, null, subtitles)) }
    }

    private fun theLineReads(mbit: Double) {
        auto.meter.forget()
        val transfer = auto.meter.Transfer()
        val began = System.nanoTime() - 20_000_000_000
        repeat(2_000) { transfer.read((mbit * 1_250).toInt(), began + it * 10_000_000L, began + (it + 1) * 10_000_000L) }
    }

    private fun slowLine() = line(6.0, leftS = 17, grows = 0.99)
    private fun goodLine(seconds: Int = 900) = line(30.0, leftS = 40, grows = 1.0, seconds)

    private fun chips() = onMain { qualityChips(options, QualityPick.Auto, anyScreen, Address.OUTSIDE, planned[PATH]) }
    private fun changedOnScreen() = until("the new size is on the screen") { player.stretchOnScreen()!!.fromUs > 0 }

    @Test fun theListSaysTheSizeOnTheScreen() {
        play(original)
        assertEquals("Auto · Original", chips().first().label)
        slowLine()
        until("the cut is made") { changes.any { it.startsWith("auto original to 720p") && "MADE" in it } }
        assertEquals("not before it is seen", "Auto · Original", chips().first().label)
        changedOnScreen()
        assertEquals("Auto · 720p", chips().first().label)
        assertEquals("Auto", qualityLabel(chips()))
        assertTrue("in the sound that was on: ${server.asked}", "640x360/audio/1/index.m3u8" in server.asked)
        until("the pictures were looked at") { log.any { "gapMs=" in it } }
        assertEquals("the next film opens by what was heard", 6.0, heard.last() / 1e6, 0.1)
        assertEquals(0, again)
    }

    /** Up to a big film, on a line that carries it: there is nothing to say, and its sound stays. */
    @Test fun noNoteIsShownAtAChange() {
        fun note() = mayPauseAway(20_000_000_000, 3_600_000, Address.OUTSIDE, onMain { planned[PATH]!!.reason })
        play(p720, sound = 1)
        assertTrue("a film that opened at full size would have one", note())
        goodLine()
        changedOnScreen()
        assertEquals(StreamPlan.Original, onMain { planned[PATH]!!.plan })
        assertFalse(note())
        until("the French sound") { soundOnScreen(player.currentTracks) == SoundPlace(1, of = 3) }
        assertEquals("and the screen's own code asks for it too", SoundPlace(1, of = 3), sounds[PATH])
    }

    @Test fun onlyAutoAwayFromHomeGetsAnotherSource() {
        assertNotNull(source(stream(original)))
        assertNull("at home", source(stream(original), via = Address.HOME))
        assertNull("a picked size", source(stream(p720), pick = QualityPick.Size("720p")))
        assertNull("a picked Original", source(stream(original), pick = QualityPick.Original))
    }

    /** The copy is asked for, and the person jumps back: the film opens again, at a speed that leads to that copy. */
    @Test fun aJumpDuringAChangeOpensTheFilmAgain() {
        server.lateMs["640x360/1.ts"] = 5_000
        play(original)
        slowLine()
        until("the copy is asked for") { server.calls.containsKey("640x360/1.ts") }
        onMain { player.seekTo(0) }
        until("it is opened again") { again == 1 }
        assertEquals(speedFor(p720), heard.last())
        Thread.sleep(1_200)
        assertEquals("once", 1, onMain { again })
    }

    /** On the connection of the size in use it would come in behind all that the server has sent ahead. */
    @Test fun theNextSizeComesOverTheOtherConnection() {
        val usual = server.client.connectionPool
        play(original)
        assertSame("a film opens as ever", usual, server.connections["film.mkv"])
        slowLine()
        changedOnScreen()
        val other = server.connections["640x360/index.m3u8"]
        assertNotSame(usual, other)
        assertSame(other, server.connections["640x360/1.ts"])
        server.connections.clear()
        goodLine()
        until("the way back up is made") { changes.any { it.startsWith("auto 720p to original") && "MADE" in it } }
        assertSame(usual, server.connections["film.mkv"])
    }

    /** That one is open, and the piece it starts with has been asked for there. */
    @Test fun aFilmThatStartsAgainGoesOnOverTheConnectionOfItsNewSize() {
        server.lateMs["640x360/1.ts"] = 5_000
        play(original)
        slowLine()
        until("the copy is asked for") { server.calls.containsKey("640x360/1.ts") }
        onMain { player.seekTo(0) }
        until("it is opened again") { again == 1 }
        play(p720)
        assertSame(server.connections["640x360/1.ts"], server.connections["640x360/0.ts"])
        assertNotSame(server.client.connectionPool, server.connections["640x360/0.ts"])
    }

    /** Its own file would be silent here: Auto finds out once, and uses the copies. */
    @Test fun aFilmWithASoundThisDeviceCantPlayStaysACopy() {
        play(p720, sound = 2)
        goodLine()
        until("the full film is refused") { changes.any { it.startsWith("auto 720p to original") && "REFUSED" in it } }
        goodLine()
        until("the larger copy") { changes.any { it.startsWith("auto 720p to 1080p") && "MADE" in it } }
        assertTrue("${server.asked}", "426x240/audio/3/index.m3u8" in server.asked)
        play(original)
        slowLine()
        until("opened at full size it still goes down") { changes.last().startsWith("auto original to 720p") }
    }

    /** The other way round: the full film is silent here, and the copy has the sound a film starts with. */
    @Test fun aSilentFilmsCopyHasItsUsualSound() {
        play(original)
        onMain { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build() }
        until("it is silent") { soundOnScreen(player.currentTracks) == null }
        slowLine()
        until("the cut is made") { changes.any { "MADE" in it } }
        assertTrue("${server.asked}", "640x360/audio/1/index.m3u8" in server.asked)
    }

    /** A server before 0.8.0 names no sounds. The file has one: that is what the copy played. */
    @Test fun withAnOlderServerAFilmWithOneSoundComesBackUp() {
        options = options.copy(sounds = emptyList())
        server.withOneSound()
        play(p720)
        goodLine()
        until("the full film") { changes.any { it.startsWith("auto 720p to original") && "MADE" in it } }
        changedOnScreen()
        until("its sound") { soundOnScreen(player.currentTracks) == SoundPlace(0, of = 1) }
    }

    /** The file has three, and which of them the copy played nobody knows: it isn't tried again, and the larger copy has the same one. */
    @Test fun withAnOlderServerAFilmWithSeveralSoundsStaysWithItsCopies() {
        options = options.copy(sounds = emptyList())
        play(p720)
        goodLine()
        until("the full film is refused") { changes.any { it.startsWith("auto 720p to original") && "REFUSED" in it } }
        goodLine()
        until("the larger copy") { changes.any { it.startsWith("auto 720p to 1080p") && "MADE" in it } }
        assertEquals("${changes.toList()}", 2, changes.size)
    }

    /** The line is gone for a moment. */
    @Test fun afterAnErrorTheFilmGoesOnAtItsPlace() {
        play(p720)
        losesItsPieces()
        assertTrue(onMain { player.openAgain() })
        until("it goes on") { player.isPlaying && player.currentPosition > 17_000 }
    }

    /** D-173: the server starts again behind its front door. The film plays what is loaded and goes on in the same copy, with Auto on it. */
    @Test fun aServerThatStartsAgainIsNoErrorOfTheCopy() {
        play(p720)
        server.restarts["640x360/3.ts"] = 2
        onMain { player.setPlaybackSpeed(3f) }
        until("it plays past that piece") { player.currentPosition > 19_000 }
        assertEquals("${server.asked}", 3, server.asked.count { it.endsWith("/3.ts") })
        assertNull(onMain { player.playerError })
        assertEquals("Auto · 720p", chips().first().label)
        assertEquals("nothing had to start again", 0, again)
    }

    /** Without a new player such a film started at its beginning. */
    @Test fun afterAnErrorAChangedFilmNeedsANewPlayer() {
        play(original)
        slowLine()
        changedOnScreen()
        losesItsPieces()
        assertFalse(onMain { player.openAgain() })
    }

    /** "Play" on a headset or in the car: the session prepares a player that has stopped by itself, and that film began at 0, which was its saved place then. */
    @Test fun playOnAHeadsetAfterAnErrorDoesWhatRetryDoes() {
        var retries = 0
        play(p720)
        val inTheSession = onMain { player.forSession { retries++ } }
        losesItsPieces()
        onMain { Util.handlePlayButtonAction(inTheSession) }
        assertEquals(1, retries)
        assertEquals("the player is left to it", Player.STATE_IDLE, onMain { player.playbackState })

        assertTrue(onMain { player.openAgain() })
        until("it goes on") { player.isPlaying }
        onMain { player.stop(); Util.handlePlayButtonAction(inTheSession) }
        until("stopped without an error, it goes on by itself") { player.isPlaying }
        assertEquals(1, retries)
    }

    /** The car sends "stop", and "play" later. Without an error, too, a film in one of its later stretches would start at 0. */
    @Test fun stopAndPlayInTheCarKeepThePlaceOfAChangedFilm() {
        var retries = 0
        play(original)
        val inTheSession = onMain { player.forSession { retries++ } }
        slowLine()
        changedOnScreen()
        onMain { inTheSession.prepare() }
        assertEquals("it plays: there is nothing to prepare", 0, retries)
        onMain { player.stop(); Util.handlePlayButtonAction(inTheSession) }
        assertEquals(1, retries)
        assertEquals("the player is left to it", Player.STATE_IDLE, onMain { player.playbackState })
    }

    private fun untilItsOwnSubtitleIsOn() = until("the subtitle its file turns on") { subtitleOnScreen(player.currentTracks) == SoundPlace(0, of = 2) }

    /** The full film is on the screen again, and the player has said which subtitle is on. */
    private fun backInItsOwnFile() = until("the full film") { player.stretchOnScreen()!!.plan == StreamPlan.Original && subtitleOnScreen(player.currentTracks) != null }

    /** As the list in the player does; -1 is "Off". */
    private fun tap(place: Int) {
        onMain {
            val choice = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, place < 0)
            if (place >= 0) choice.setOverrideForType(TrackSelectionOverride(player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }[place].mediaTrackGroup, 0))
            player.trackSelectionParameters = choice.build()
        }
        until("the tap has done its work") { (subtitleOnScreen(player.currentTracks)?.place ?: place) == place }
    }

    /** D-209: nobody has chosen it, so the film gets smaller all the same. It is missing there, and is on again with the full size, as when the film is opened. */
    @Test fun aSubtitleThatTheFileTurnsOnDoesNotStopAuto() {
        server.withItsOwnSubtitle()
        play(original)
        untilItsOwnSubtitleIsOn()
        slowLine()
        changedOnScreen()
        assertEquals("a copy has none", null, onMain { subtitleOnScreen(player.currentTracks) })
        goodLine()
        backInItsOwnFile()
        untilItsOwnSubtitleIsOn()
        assertEquals("$changes", listOf(true, true), changes.map { "MADE" in it })
        assertEquals(0, again)
    }

    /** From the tap on it is theirs, also when it was on already. */
    @Test fun aSubtitleThatSomebodyTappedKeepsTheFullFilm() {
        server.withItsOwnSubtitle()
        play(original)
        untilItsOwnSubtitleIsOn()
        tap(0)
        slowLine()
        Thread.sleep(1_000)
        assertTrue("no copy is asked for: ${server.asked}", server.asked.all { it == "film.mkv" })
        tap(-1)
        slowLine()
        until("switched off, it no longer does") { changes.any { it.startsWith("auto original to 720p") } }
    }

    /** Smoothing switched on or off on a slow line, say: the film opens at full size again, and stays there. */
    @Test fun aTappedSubtitleKeepsTheFullFilmOverANewPlayer() {
        server.withItsOwnSubtitle()
        play(original)
        untilItsOwnSubtitleIsOn()
        tap(0)
        onMain { sounds.handOver(PATH, planned[PATH], player) }
        assertTrue(sounds.staysFull(PATH))
        play(original)
        onMain { sounds.takeUp(PATH, player) }
        slowLine()
        Thread.sleep(1_000)
        assertTrue("no copy is asked for: ${server.asked}", server.asked.all { it == "film.mkv" })
    }

    /** The line breaks, and the same player opens the film again: its size is chosen anew. */
    @Test fun aTappedSubtitleKeepsTheFullFilmAfterAnError() {
        server.withItsOwnSubtitle()
        play(original)
        untilItsOwnSubtitleIsOn()
        fun staysFull() = onMain { sounds.staysFull(PATH, player) }
        assertFalse("nobody has tapped it", staysFull())
        tap(0)
        server.broken += "film.mkv"
        server.calls["film.mkv"]!!.cancel()
        onMain { player.setPlaybackSpeed(3f) }
        until("it stops") { player.playerError != null }
        assertTrue(staysFull())
        server.broken.clear()
        assertTrue(onMain { player.openAgain() })
        assertTrue("while it opens", staysFull())
        until("it goes on") { player.isPlaying }
        assertTrue(staysFull())
        tap(-1)
        assertFalse(staysFull())
    }

    /** "Off" while a copy plays, which has none: it holds for the full film, that would turn its own one on. */
    @Test fun offTappedInACopyHoldsForTheFullFilm() {
        server.withItsOwnSubtitle()
        play(p720)
        tap(-1)
        goodLine()
        backInItsOwnFile()
        Thread.sleep(500)
        assertEquals(-1, onMain { subtitleOnScreen(player.currentTracks) }?.place)
    }

    /** The same over new players (smoothing switched on, another sound of the copy): one in the full film, and one while the copy plays. */
    @Test fun offHoldsAlsoOverNewPlayers() {
        server.withItsOwnSubtitle()
        play(original)
        untilItsOwnSubtitleIsOn()
        tap(-1)
        onMain { sounds.handOver(PATH, planned[PATH], player) }
        play(original)
        onMain { sounds.takeUp(PATH, player) }
        slowLine()
        changedOnScreen()
        onMain { sounds.handOver(PATH, planned[PATH], player) }
        play(p720)
        goodLine()
        backInItsOwnFile()
        Thread.sleep(500)
        assertEquals(-1, onMain { subtitleOnScreen(player.currentTracks) }?.place)
    }

    /** The copy's pieces from 18 s on aren't to be had until the player has stopped there. */
    private fun losesItsPieces() {
        server.broken += listOf("640x360/3.ts", "640x360/4.ts", "640x360/5.ts")
        onMain { player.setPlaybackSpeed(3f) }
        until("it stops") { player.playerError != null }
        onMain { player.setPlaybackSpeed(1f) }
        server.broken.clear()
    }

    /**
     * Tried with the real server: "Next" called off a change to 720p on a line that had become slow, and the next film opened by
     * the speed of the beginning, at full size: 12 s of waiting. One that starts again in a size of its own keeps that one's speed.
     */
    @Test fun anotherFilmOpensByTheNewestReading() {
        play(original)
        onMain { theLineReads(6.0) }
        until("the film is watched") { auto.watch(player, PATH) {} != null }
        auto.opens(PATH)
        assertEquals(emptyList<Long>(), heard)
        auto.opens("Films/two.mkv")
        assertEquals(6.0, heard.single() / 1_000_000.0, 0.1)
        // Picked by hand meanwhile: Auto no longer watches it, and comes back to it like to any other film.
        assertNull(source(stream(p720), pick = QualityPick.Size("720p")))
        auto.opens(PATH)
        assertEquals(2, heard.size)
    }

    /** From Wi-Fi to mobile data, say: what the old network could do says nothing about the new one. */
    @Test fun anotherNetworkIsReadAnew() {
        play(original)
        onMain { theLineReads(30.0) }
        network = object : PlaybackCalls by calls {}
        auto.opens("Films/two.mkv")
        assertEquals(emptyList<Long>(), heard)
        assertNull(auto.meter.bps)
    }

    @Test fun afterTheVisitTheNewestReadingCounts() {
        play(original)
        onMain { theLineReads(6.0) }
        scenario.onActivity { it.setContent {} }
        until("the player is left") { heard.isNotEmpty() }
        assertEquals(6.0, heard.single() / 1_000_000.0, 0.1)
    }

    /** Smoothing switched on, another sound, the server's other address: a new player, and the same film on the same line. */
    @Test fun aPlayerBuiltAgainKeepsTheRules() {
        play(original)
        slowLine()
        changedOnScreen()
        play(p720)
        goodLine(seconds = 100)
        assertEquals("the two minutes' rest goes on", 1, changes.size)
        play(original)
        slowLine()
        until("it knows what it opened in") { changes.size == 2 }
        assertTrue(changes.last().startsWith("auto original to 720p"))
    }
}
