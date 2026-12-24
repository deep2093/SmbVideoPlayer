package com.deepak.videolibrary.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** A film that is past its length, and for [forMs] has neither decoded nor shown anything, is over. */
class PastItsEnd(private val forMs: Long = 1_000) {
    private var since = 0L
    private var wasPast = false
    private var doneThen = 0
    private var said = false

    /** True once for each end. [done] counts what has been decoded and shown so far. */
    fun look(nowMs: Long, past: Boolean, done: Int): Boolean {
        if (!past || !wasPast || done != doneThen) since = nowMs
        if (!past) said = false
        wasPast = past
        doneThen = done
        val over = past && !said && nowMs - since >= forMs
        if (over) said = true
        return over
    }
}

/**
 * What the player's screen does when a film is over (D-178): the list's next one starts, and after the last one [listOver] is
 * called. The player starts the next one itself and reports the end of the last one, but not always: with a picture effect on,
 * Media3 1.6 that has fallen behind leaves out the pictures a film still had, then waits for one more while its place runs on.
 * So [look] is asked too. [pictures] counts those shown.
 */
@OptIn(UnstableApi::class)
class FilmEnd(private val player: ExoPlayer, private val pictures: () -> Int, private val listOver: () -> Unit) : Player.Listener {
    private val pastItsEnd = PastItsEnd()

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) listOver()
    }

    /** Twice a second while the player is open. */
    fun look() {
        val past = player.isPlaying && player.duration > 0 && player.currentPosition >= player.duration
        val decoded = listOfNotNull(player.videoDecoderCounters, player.audioDecoderCounters).onEach { it.ensureUpdated() }.sumOf { it.renderedOutputBufferCount }
        if (!pastItsEnd.look(SystemClock.elapsedRealtime(), past, pictures() + decoded)) return
        if (player.hasNextMediaItem()) player.seekToNextMediaItem() else listOver()
    }
}
