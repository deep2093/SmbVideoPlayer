package com.deepak.videolibrary.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import com.deepak.videolibrary.server.AutoRules
import com.deepak.videolibrary.server.PlannedStream
import com.deepak.videolibrary.server.PlaybackCalls
import com.deepak.videolibrary.server.QualityPick
import com.deepak.videolibrary.server.SoundPicks
import com.deepak.videolibrary.server.StreamPlan
import com.deepak.videolibrary.server.autoSizes
import com.deepak.videolibrary.server.goesOnInItsFile
import com.deepak.videolibrary.server.placeOf
import com.deepak.videolibrary.server.planWith
import com.deepak.videolibrary.server.soundOf
import com.deepak.videolibrary.server.soundOnScreen
import com.deepak.videolibrary.server.speedFor
import com.skywing.client.connect.Address
import com.skywing.client.skywing.ChoiceReason
import com.skywing.client.skywing.DeviceVideo
import com.skywing.client.skywing.PlaybackOption
import com.skywing.client.skywing.PlaybackOptions
import com.skywing.client.skywing.chooseQuality
import com.skywing.client.skywing.startsWith
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

private const val LOOK_EVERY_MS = 1_000L

/** So long before and after a change of size the pictures are looked at, for the app's log. */
private const val AROUND_MS = 1_500L

/**
 * Auto for the films of one visit to the player (Phase 5D): which of them may change their size while they play, how fast
 * the line is, and the rules of each film, which a player that is built again goes on with.
 */
@OptIn(UnstableApi::class)
class AutoPlay(
    private val client: OkHttpClient,
    /** Asked anew each time: every network has its own. */
    private val calls: () -> PlaybackCalls,
    private val sounds: SoundPicks,
    val log: (String) -> Unit,
) {
    /**
     * The app's connection to the server, and another one. The next size of a film comes in over the one that its size in use doesn't
     * have, so that one can be closed ([StretchLine]). A film opens as ever: a new connection takes a device's key its time to sign.
     */
    private val connections = listOf(client, client.newBuilder().connectionPool(ConnectionPool()).build())

    val meter = LineMeter()
    val pictures = PictureTimes()

    /** By path, as this player opened them. */
    private val films = ConcurrentHashMap<String, Film>()
    private val rules = HashMap<String, AutoRules>()

    /** The films that wouldn't go on as they are in their own file, by its picture or its sound: Auto isn't to go up to it a second time. */
    private val copiesOnly: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile private var network = calls()

    /** The film that was on the screen last with Auto on. */
    @Volatile private var watched: String? = null

    /**
     * The film at [path], opened as [stream], as a source that can go on in another size; null when Auto may not change this
     * film, and then it plays as before. Off the main thread.
     */
    fun source(
        path: String, item: MediaItem, stream: PlannedStream, via: Address, pick: QualityPick, device: DeviceVideo, originalShows: Boolean,
    ): MediaSource? {
        val before = films.remove(path)
        if (path == watched) watched = null
        val options = stream.options ?: return null
        val option = stream.option ?: return null
        if (autoSizes(stream, via, pick, device, originalShows)?.contains(option) != true) return null
        return Film(path, item, stream, options, option, via, device, originalShows, before?.newestConnection ?: 0).also { films[path] = it }.source
    }

    /** Before the film at [path] is opened. One that starts again has its speed already, that of the size it is to have. */
    fun opens(path: String) {
        if (path != watched) tell()
    }

    /** The next film opens by the newest reading of the line, not by a test of up to ten minutes ago. */
    fun tell() {
        val here = here()
        meter.bps?.let(here::heard)
    }

    /** The film at [path] is on the screen in another size. */
    fun changed(path: String, from: StreamPlan) {
        if (from == StreamPlan.Original) sounds.goesOnAsACopy(path)
    }

    /** What was read of the line on another network says nothing about this one. */
    private fun here(): PlaybackCalls = calls().also {
        if (it !== network) meter.forget()
        network = it
    }

    /** What watches the film at [path], when it is on the screen and Auto may change it. Main thread. */
    fun watch(player: ExoPlayer, path: String, startAgain: () -> Unit): AutoWatch? {
        if (player.stretchOnScreen() == null) return null
        here()
        return films[path]?.watch(player, startAgain)?.also { watched = path }
    }

    private inner class Film(
        private val path: String, private val item: MediaItem, private val opened: PlannedStream, private val options: PlaybackOptions,
        private val option: PlaybackOption, private val via: Address, private val device: DeviceVideo, private val originalShows: Boolean,
        /** Which of the two [connections] the size in use has. */
        private var connection: Int,
    ) {
        /** Which one the size that was asked for last has. A film that starts again in it finds it open. */
        @Volatile var newestConnection = connection
            private set

        val source = StretchSource(item, stream(opened.plan))
        private var watch: AutoWatch? = null

        fun watch(player: ExoPlayer, startAgain: () -> Unit): AutoWatch? {
            val before = rules[path]
            val inUse = if (watch == null || before == null) option else before.inUse
            val withOriginal = originalShows && (path !in copiesOnly || inUse == options.original)
            val sizes = autoSizes(opened, via, QualityPick.Auto, device, withOriginal) ?: return null
            if (watch != null && before?.sizes == sizes) return watch
            val now = before?.takeIf { it.sizes == sizes } ?: AutoRules(sizes, inUse) { chooseQuality(options, via, it, device, null, withOriginal).option }
            if (now.inUse != inUse) now.changed(inUse, SystemClock.elapsedRealtime())
            rules[path] = now
            return AutoWatch(
                source, now, meter, SystemClock::elapsedRealtime, streamOf = { stream(it, player) },
                startAgain = { size ->
                    here().heard(speedFor(size))
                    startAgain()
                },
                made = {
                    connection = newestConnection
                    tell()
                },
                log,
            ).also { watch = it }
        }

        /** The film as [size], with the sound that is on; null when that can't go along. */
        private fun stream(size: PlaybackOption, player: ExoPlayer): FilmStream? {
            val onScreen = opened.copy(plan = player.stretchOnScreen()?.plan ?: return null)
            sounds.keep(path, onScreen, player.currentTracks)
            // Nothing is heard of a film whose sound this device can't play: its copy has the one a film starts with.
            val sound = options.soundOf(onScreen.plan, soundOnScreen(player.currentTracks))
                ?: options.sounds.startsWith("en")?.let { options.sounds.placeOf(it.index) }
            val plan = options.planWith(size, sound, device) ?: return null
            newestConnection = 1 - connection
            if (plan != StreamPlan.Original) return stream(plan)
            val goesOn = player.goesOnInItsFile(sound, sounds.subtitleOf(path))
            return stream(plan) { tracks -> goesOn(tracks).also { if (!it) copiesOnly += path } }
        }

        private fun stream(plan: StreamPlan, suits: (TrackGroupArray) -> Boolean = { true }): FilmStream {
            val client = connections[newestConnection]
            val line = StretchLine(client, meter, client.connectionPool::evictAll)
            return FilmStream(plan, line, suits) {
                if (plan is StreamPlan.Converted) convertedSource(line, plan.url.toString()) else ProgressiveMediaSource.Factory(line).createMediaSource(item)
            }
        }
    }
}

/**
 * Auto's eyes on the film on the screen, at [path]: a look every second. When the film goes on in another size, [planned]
 * says so from the moment that size is on the screen: the Quality list, the notes and the way on after an error go by it.
 */
@OptIn(UnstableApi::class)
@Composable
fun AutoEyes(player: ExoPlayer, auto: AutoPlay, path: () -> String?, planned: MutableMap<String, PlannedStream>, startAgain: () -> Unit) {
    val again by rememberUpdatedState(startAgain)
    val scope = rememberCoroutineScope()
    LaunchedEffect(player, auto) {
        while (true) {
            path()?.let { film -> auto.watch(player, film) { again() } }?.look(player.filmFacts(SystemClock.elapsedRealtime()))
            delay(LOOK_EVERY_MS)
        }
    }
    DisposableEffect(auto) { onDispose { auto.tell() } }
    DisposableEffect(player, auto) {
        val listener = object : Player.Listener {
            private fun sizeOnScreen() {
                val film = path() ?: return
                val plan = player.stretchOnScreen()?.plan ?: return
                val said = planned[film]?.takeIf { it.plan != plan } ?: return
                planned[film] = said.copy(plan = plan, reason = ChoiceReason.FITS)
                auto.changed(film, from = said.plan)
                val sinceNs = System.nanoTime() - AROUND_MS * 1_000_000
                scope.launch {
                    delay(AROUND_MS)
                    auto.log("auto on the screen gapMs=${auto.pictures.longestGapMs(sinceNs)}")
                }
            }

            // The player tells all its listeners of these two before it speaks of the new tracks.
            override fun onTimelineChanged(timeline: Timeline, reason: Int) = sizeOnScreen()

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                sizeOnScreen()
                if (reason != Player.DISCONTINUITY_REASON_SEEK || oldPosition.mediaItemIndex != newPosition.mediaItemIndex) return
                path()?.let { film -> auto.watch(player, film) { again() } }?.jumped(oldPosition.positionMs, newPosition.positionMs)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
}

/** When the last pictures were shown. */
class PictureTimes {
    private val atNs = LongArray(512)
    private var count = 0

    @Synchronized fun shown(releaseNs: Long) {
        atNs[count++ % atNs.size] = releaseNs
    }

    /** The longest time between two of them since [sinceNs]; null for less than two. */
    @Synchronized fun longestGapMs(sinceNs: Long): Long? =
        atNs.take(count).filter { it >= sinceNs }.sorted().zipWithNext { one, next -> next - one }.maxOrNull()?.div(1_000_000)
}
