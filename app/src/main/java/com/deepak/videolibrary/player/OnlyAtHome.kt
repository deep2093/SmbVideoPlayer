package com.deepak.videolibrary.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CancellationException
import java.io.FileNotFoundException

/** Why a film doesn't play away from home: only the drive has it, and the drive isn't in reach (D-174). Media3 doesn't try this kind again. */
internal class OnlyAtHome : FileNotFoundException("Only the drive has it, and that isn't in reach")

internal fun Throwable.saysOnlyAtHome(): Boolean = generateSequence(this) { it.cause }.any { it is OnlyAtHome }

/**
 * [local], a film from the drive, unless [onlyAtHome] says that it can't be had here: then nothing is tried over the drive and the player
 * ends with [OnlyAtHome]. That is asked when the player opens the film, and again at each new try.
 */
@OptIn(UnstableApi::class)
internal fun unlessOnlyAtHome(local: MediaSource, onlyAtHome: suspend () -> Boolean): MediaSource = ChosenSource(local.mediaItem) {
    val notHere = try {
        onlyAtHome()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false // Not known: it is tried, as at home.
    }
    if (notHere) ProgressiveMediaSource.Factory { NotInReach() }.createMediaSource(local.mediaItem) else local
}

@OptIn(UnstableApi::class)
private class NotInReach : BaseDataSource(true) {
    override fun open(dataSpec: DataSpec): Long = throw OnlyAtHome()
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = throw OnlyAtHome()
    override fun getUri(): Uri? = null
    override fun close() = Unit
}

/** Another film was picked while the player stood at an error: what was said is about the film before, and this one is still to be opened. */
internal fun Player.pickedAfterAnError(reason: Int): Boolean = reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && playerError != null
