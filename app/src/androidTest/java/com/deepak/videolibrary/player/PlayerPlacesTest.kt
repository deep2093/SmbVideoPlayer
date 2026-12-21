package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The main player's save points on a real player with two silent 90-second films (Phase 4B, Review Focus 6). A new player
 * is built in the middle of a list when smoothing or HDR changes and when the server goes: it starts at the film that was
 * opened first, at 0, and then jumps to the one that was playing.
 */
@OptIn(UnstableApi::class)
class PlayerPlacesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val films = listOf("Films/One.mp4", "Films/Two.mp4")
    private val kept = mutableMapOf<String, Long>()
    private val atOnce = mutableListOf<String>()
    private val players = mutableListOf<ExoPlayer>()

    private class Visit(val player: ExoPlayer, val reports: PlaceReports)

    @After fun release() = instrumentation.runOnMainSync { players.forEach { it.release() } }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /** As the player screen builds it: at the first film, at 0, not yet prepared. */
    private fun playerFor(keeper: PlaceKeeper): Visit = onMain {
        val player = ExoPlayer.Builder(instrumentation.targetContext).build()
        players += player
        player.setMediaSources(films.map { SilenceMediaSource(90_000_000) })
        player.seekTo(0, 0)
        val reports = PlaceReports(player, films::get) { path, position, _, now ->
            if (keeper.offer(path, position)) kept[path] = position
            if (now) atOnce += path
        }
        player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) = reports.jumped(old, new, 90_000)
        })
        Visit(player, reports)
    }

    private fun Visit.ready() {
        val until = System.currentTimeMillis() + 10_000
        while (onMain { player.playbackState } != Player.STATE_READY) {
            check(System.currentTimeMillis() < until) { "The player is not ready" }
            Thread.sleep(20)
        }
    }

    private fun filmOneThenTwoThenANewPlayer(keeper: PlaceKeeper) {
        keeper.open(films[0], 0)
        val first = playerFor(keeper)
        onMain { first.player.prepare() }
        first.ready()
        onMain { first.player.seekTo(0, 40_000) }
        first.ready()
        onMain { first.player.seekToNextMediaItem() }
        assertTrue("film one was at 40 s: ${kept[films[0]]}", kept[films[0]] in 40_000L..41_000L)
        onMain {
            keeper.open(films[1], 0)
            first.player.seekTo(1, 20_000)
        }
        first.ready()
        onMain {
            first.reports.now()
            first.player.release()
        }
        assertEquals(20_000L, kept[films[1]])
        val second = playerFor(keeper)
        onMain {
            second.player.seekTo(1, 20_000)
            second.player.prepare()
        }
        second.ready()
        onMain { second.reports.now() }
    }

    @Test fun aNewPlayerInTheMiddleOfAListLeavesTheOtherFilmsPlace() {
        filmOneThenTwoThenANewPlayer(PlaceKeeper(strict = true))
        assertTrue("film one: ${kept[films[0]]}", kept[films[0]] in 40_000L..41_000L)
        assertEquals(20_000L, kept[films[1]])
        assertEquals("each change and pause asked for a send", listOf(films[0], films[1], films[1]), atOnce)
    }

    /** It is a fault of today as well, without any server. */
    @Test fun alsoWithoutAServer() {
        filmOneThenTwoThenANewPlayer(PlaceKeeper(strict = false))
        assertTrue("film one: ${kept[films[0]]}", kept[films[0]] in 40_000L..41_000L)
    }

    @Test fun aPlayerThatHasNotStartedReportsNothing() {
        val visit = playerFor(PlaceKeeper(strict = false))
        onMain {
            visit.reports.now()
            visit.reports.whilePlaying(0, 0)
        }
        assertEquals(emptyMap<String, Long>(), kept)
    }

    /** "Next" tapped while the app still asks the server for the first film's place: the second film stays on. */
    @Test fun aFilmChosenWhileThePlaceWasAskedForStaysOn() {
        val visit = playerFor(PlaceKeeper(strict = true))
        var opened = false
        onMain { visit.player.seekToNextMediaItem() }
        onMain { visit.reports.startAt(0, 40_000) { opened = true } }
        assertEquals(1, onMain { visit.player.currentMediaItemIndex })
        assertFalse("the first film's place is no place of the second", opened)
        assertTrue(onMain { visit.reports.placed })
    }

    @Test fun aFilmStillOnGoesToItsPlace() {
        val visit = playerFor(PlaceKeeper(strict = true))
        var opened = false
        onMain { visit.reports.startAt(0, 40_000) { opened = true } }
        assertEquals(0 to 40_000L, onMain { visit.player.currentMediaItemIndex to visit.player.currentPosition })
        assertTrue(opened)
    }

    /** The server's streams take over from the drive's before the film starts: the player stays at the film it was opened at. */
    @Test fun newSourcesKeepTheFilmThePlayerIsAt() {
        val visit = playerFor(PlaceKeeper(strict = false))
        onMain { visit.player.seekTo(1, 0) }
        onMain { visit.player.useSources(films.map { SilenceMediaSource(90_000_000) }) }
        assertEquals(1, onMain { visit.player.currentMediaItemIndex })
    }

    /** Smoothing or another size on a later film of a list: no change of film, or the screen would load its saved place. */
    @Test fun aRebuiltPlayerIsAtItsMomentFromTheStart() {
        val changes = mutableListOf<Int>()
        val player = onMain {
            val player = ExoPlayer.Builder(instrumentation.targetContext).build()
            players += player
            player.startQueue(films.map { SilenceMediaSource(90_000_000) }, first = 0, restart = 1 to 20_000L)
            player.addListener(object : Player.Listener {
                override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                    changes += reason
                }
            })
            player.useSources(films.map { SilenceMediaSource(90_000_000) })
            player.prepare()
            player
        }
        Visit(player, PlaceReports(player, films::get) { _, _, _, _ -> }).ready()
        assertEquals(emptyList<Int>(), changes.filter { it != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED })
        assertEquals(1 to 20_000L, onMain { player.currentMediaItemIndex to player.currentPosition })
    }

    /** Film two's saved place comes, or somebody jumps, while the rebuilt player waits for the server: that holds. */
    @Test fun aPlaceThatComesWhileTheServerIsAskedHolds() {
        val player = onMain {
            ExoPlayer.Builder(instrumentation.targetContext).build().also {
                players += it
                it.startQueue(films.map { SilenceMediaSource(90_000_000) }, first = 0, restart = 1 to 0L)
                it.seekTo(1, 45_000)
                it.useSources(films.map { SilenceMediaSource(90_000_000) })
                it.prepare()
            }
        }
        Visit(player, PlaceReports(player, films::get) { _, _, _, _ -> }).ready()
        assertEquals(1 to 45_000L, onMain { player.currentMediaItemIndex to player.currentPosition })
    }

    @Test fun aRestartOutsideTheListStartsAtTheFilmOpened() {
        val at = onMain {
            val player = ExoPlayer.Builder(instrumentation.targetContext).build()
            players += player
            player.startQueue(films.map { SilenceMediaSource(90_000_000) }, first = 0, restart = 5 to 20_000L)
            player.currentMediaItemIndex to player.currentPosition
        }
        assertEquals(0 to 0L, at)
    }

    @Test fun aFilmThatStandsStillReportsOnce() {
        val visit = playerFor(PlaceKeeper(strict = false))
        onMain { visit.player.prepare() }
        visit.ready()
        onMain { visit.reports.whilePlaying(5_000, 90_000) }
        kept.clear()
        onMain { visit.reports.whilePlaying(5_000, 90_000) }
        assertEquals(emptyMap<String, Long>(), kept)
        onMain { visit.reports.whilePlaying(10_000, 90_000) }
        assertEquals(10_000L, kept[films[0]])
    }
}
