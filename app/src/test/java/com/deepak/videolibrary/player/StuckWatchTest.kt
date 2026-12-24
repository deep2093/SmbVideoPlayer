package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * When a film with smoothing sticks after a jump, the app writes down once where the threads concerned stand. This is
 * the rule for "it sticks now", and the form of what is written. Nothing here mends anything: it only looks.
 */
class StuckWatchTest {
    private val watch = StuckWatch()

    /** One look a second, from [fromMs] on, for [seconds]; what the last look said. */
    private fun looks(fromMs: Long, seconds: Int, loading: Boolean = false, loadedAheadMs: Long = 0, playing: Boolean = false, shown: Int = 0): String? {
        var said: String? = null
        for (s in 0 until seconds) said = watch.second(fromMs + s * 1000L, loading, loadedAheadMs, playing, shown) ?: said
        return said
    }

    // ---- "loads and loads": the player says loading, though the film is there ----

    @Test fun aJumpThatStillLoadsAfterFourSecondsWithFilmLoadedIsWrittenDown() {
        watch.jumped(10_000)
        assertNull(watch.second(14_000, loading = true, loadedAheadMs = 30_000, playing = false, shown = 0))
        assertEquals("loading", watch.second(14_001, loading = true, loadedAheadMs = 30_000, playing = false, shown = 0))
    }

    @Test fun itIsWrittenDownOnceForAJump() {
        watch.jumped(10_000)
        assertEquals("loading", watch.second(15_000, true, 30_000, false, 0))
        assertNull(looks(16_000, 60, loading = true, loadedAheadMs = 30_000))
    }

    /** The film played on after the jump: a stall much later belongs to the network, not to that jump. */
    @Test fun aJumpAfterWhichTheFilmPlayedIsOver() {
        watch.jumped(10_000)
        assertNull(looks(11_500, 5, playing = true, shown = 60))
        assertNull(looks(60_000, 30, loading = true, loadedAheadMs = 3_000))
    }

    /** Pictures in the very second of the jump may be from before it: they don't end the watching. */
    @Test fun picturesInTheSecondOfTheJumpDoNotEndIt() {
        watch.jumped(10_000)
        assertNull(watch.second(10_500, loading = true, loadedAheadMs = 30_000, playing = false, shown = 12))
        assertEquals("loading", watch.second(14_500, loading = true, loadedAheadMs = 30_000, playing = false, shown = 0))
    }

    /** A film that waits for the network has little loaded: that is no hang of ours. */
    @Test fun aJumpThatWaitsForTheNetworkIsNotWrittenDown() {
        watch.jumped(10_000)
        assertNull(looks(11_000, 30, loading = true, loadedAheadMs = 1_500))
    }

    @Test fun aJumpThatPlaysOnIsNotWrittenDown() {
        watch.jumped(10_000)
        assertNull(looks(11_000, 30, loading = false, loadedAheadMs = 30_000, playing = true, shown = 60))
    }

    @Test fun withoutAJumpLoadingIsNotWrittenDown() = assertNull(looks(0, 30, loading = true, loadedAheadMs = 30_000))

    @Test fun theNextJumpIsWatchedAnew() {
        watch.jumped(10_000)
        assertEquals("loading", watch.second(15_000, true, 30_000, false, 0))
        watch.jumped(20_000)
        assertNull(watch.second(23_000, true, 30_000, false, 0))
        assertEquals("loading", watch.second(25_000, true, 30_000, false, 0))
    }

    // ---- "the film goes on, the picture stands" ----

    @Test fun aFilmThatPlaysWithoutAPictureForFourSecondsIsWrittenDown() {
        assertNull(looks(0, 3, playing = true, shown = 0))
        assertEquals("standing", watch.second(3_000, false, 0, playing = true, shown = 0))
    }

    @Test fun itIsWrittenDownOnceUntilPicturesComeAgain() {
        assertEquals("standing", looks(0, 4, playing = true, shown = 0))
        assertNull(looks(4_000, 30, playing = true, shown = 0))
        assertNull(looks(34_000, 2, playing = true, shown = 60))
        assertEquals("standing", looks(36_000, 4, playing = true, shown = 0))
    }

    @Test fun aPausedFilmShowsNoPicturesAndIsNotWrittenDown() = assertNull(looks(0, 60, playing = false, shown = 0))

    @Test fun aSecondWithAPictureStartsTheCountAnew() {
        looks(0, 3, playing = true, shown = 0)
        watch.second(3_000, false, 0, playing = true, shown = 1)
        assertNull(looks(4_000, 3, playing = true, shown = 0))
    }

    // ---- what is written ----

    private fun thread(name: String) = Thread({}, name)
    private fun at(type: String, method: String, line: Int) = StackTraceElement(type, method, "File.kt", line)

    @Test fun onlyTheThreadsConcernedAreWrittenWithClassMethodAndLine() {
        val all = mapOf(
            thread("ExoPlayer:Playback") to arrayOf(at("java.lang.Object", "wait", -2), at("a.b.c", "d", 17)),
            thread("main") to arrayOf(at("android.os.Looper", "loop", 300)),
            thread("SkyWing-native-interpolation") to arrayOf(at("com.deepak.NativeSvpStream", "render", -2)),
        )
        assertEquals(
            listOf(
                "Smooth60 stack v=1 why=loading thread=ExoPlayer:Playback n=0 at=java.lang.Object.wait:-2",
                "Smooth60 stack v=1 why=loading thread=ExoPlayer:Playback n=1 at=a.b.c.d:17",
                "Smooth60 stack v=1 why=loading thread=SkyWing-native-interpolation n=0 at=com.deepak.NativeSvpStream.render:-2",
            ),
            ThreadPlaces.lines("loading", all),
        )
    }

    @Test fun onlyTheTopFifteenLinesOfAThreadAreWritten() {
        val deep = Array(40) { at("x.Y", "m$it", it) }
        val lines = ThreadPlaces.lines("standing", mapOf(thread("Effect:DefaultVideoFrameProcessor:GlThread") to deep))
        assertEquals(15, lines.size)
        assertEquals("Smooth60 stack v=1 why=standing thread=Effect:DefaultVideoFrameProcessor:GlThread n=14 at=x.Y.m14:14", lines.last())
    }

    /** A thread that does nothing is written too, so that a reader sees that it was looked at. */
    @Test fun aThreadWithoutAStackIsOneLine() = assertEquals(
        listOf("Smooth60 stack v=1 why=loading thread=ExoPlayer:Playback n=0 at=-"),
        ThreadPlaces.lines("loading", mapOf(thread("ExoPlayer:Playback") to emptyArray())),
    )

    /** The engine's own helpers carry the worker's name: a handful is enough. */
    @Test fun atMostFourThreadsOfOneKindAreWritten() {
        val all = (1..10).associate { thread("SkyWing-native-interpolation") to arrayOf(at("x.Y", "m", it)) }
        assertEquals(4, ThreadPlaces.lines("loading", all).size)
    }

    @Test fun aSpaceInAThreadsNameBecomesALowLine() = assertEquals(
        listOf("Smooth60 stack v=1 why=loading thread=ExoPlayer:Playback_2 n=0 at=x.Y.m:1"),
        ThreadPlaces.lines("loading", mapOf(thread("ExoPlayer:Playback 2") to arrayOf(at("x.Y", "m", 1)))),
    )
}
