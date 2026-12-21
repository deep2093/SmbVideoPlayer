package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource

/**
 * The main player's save points: where a film is while it plays, on a pause, on a change of film and on leaving (Phase 4B).
 * [pathAt] names the film at a place in the queue; [keep] takes a report, `atOnce` when the server should have it now.
 */
class PlaceReports(
    private val player: Player,
    private val pathAt: (index: Int) -> String,
    private val keep: (path: String, position: Long, duration: Long, atOnce: Boolean) -> Unit,
) {
    private var lastPosition = -1L
    private var lastDuration = -1L

    /** Every few seconds; a film that stands still reports nothing new. */
    fun whilePlaying(position: Long, duration: Long) {
        if (player.playbackState == Player.STATE_IDLE || (position == lastPosition && duration == lastDuration)) return
        keep(pathAt(player.currentMediaItemIndex.coerceAtLeast(0)), position, duration, false)
        lastPosition = position
        lastDuration = duration
    }

    /** A pause, or the player closes. */
    fun now() {
        if (player.playbackState == Player.STATE_IDLE) return
        keep(pathAt(player.currentMediaItemIndex.coerceAtLeast(0)), player.currentPosition, player.duration, true)
    }

    /** The player has been told where its film starts. */
    var placed = false

    /**
     * The place of the film at [index] has come: [open] tells the keeper, then the player goes to [positionMs]. Not when
     * "Next" or "Previous" was tapped while the app asked: the film chosen then has had its own place already.
     */
    fun startAt(index: Int, positionMs: Long, open: () -> Unit) {
        placed = true
        if (player.currentMediaItemIndex != index) return
        open()
        player.seekTo(index, positionMs)
    }

    /**
     * The film and the moment a new player carries on from; null while this one still waits for its film's place, as it
     * stands at 0 then.
     */
    fun restartPoint(): Pair<Int, Long>? =
        if (placed) player.currentMediaItemIndex.coerceAtLeast(0) to player.currentPosition.coerceAtLeast(0) else null

    /**
     * The player went from [old] to [new]; [oldDuration] is the length of the film it left. A player that has not started
     * says nothing: a new one, built in the middle of a list, jumps from the first film at 0 to the one that was playing.
     */
    fun jumped(old: Player.PositionInfo, new: Player.PositionInfo, oldDuration: Long) {
        if (player.playbackState == Player.STATE_IDLE) return
        if (old.mediaItemIndex != new.mediaItemIndex) keep(pathAt(old.mediaItemIndex), old.positionMs, oldDuration, true)
    }
}

/** The player plays [sources] in place of the ones it had, at the same film and moment: it may have moved on already. */
@OptIn(UnstableApi::class)
fun ExoPlayer.useSources(sources: List<MediaSource>) = setMediaSources(sources, currentMediaItemIndex, currentPosition)

/**
 * A new player's queue: at the film and moment the last player left ([restart]), else at the [first] film's beginning. Set
 * at once, as a jump to another film later counts as a change of film, and the screen then loads that film's saved place.
 */
@OptIn(UnstableApi::class)
fun ExoPlayer.startQueue(sources: List<MediaSource>, first: Int, restart: Pair<Int, Long>?) {
    val (film, moment) = restart?.takeIf { it.first in sources.indices } ?: (first to 0L)
    setMediaSources(sources, film, moment)
}
