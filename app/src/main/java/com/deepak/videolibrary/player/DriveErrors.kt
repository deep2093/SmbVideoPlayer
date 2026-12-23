package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.deepak.videolibrary.smb.SmbErrors
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
import java.io.IOException

/** The drive answered that there is no such film: it was deleted, moved or renamed since the library was read (D-175). */
fun Throwable.saysNoSuchFilm(): Boolean = generateSequence(this) { it.cause }.any {
    it is SMBApiException && (it.status == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND || it.status == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND)
}

/** What the player says about a film that is no longer on the drive. */
internal const val GONE_FROM_THE_DRIVE = "This video is no longer on the drive. Refresh the library."

/** Why a film from the drive doesn't play, in words for the screen. */
internal fun driveErrorText(e: Throwable): String = if (e.saysNoSuchFilm()) GONE_FROM_THE_DRIVE else SmbErrors.describe(e)

/** Why a film on the drive didn't open, as Media3 knows it: a film that is gone has a code of its own there. */
@OptIn(UnstableApi::class)
internal fun cantOpen(why: Exception): IOException =
    if (why.saysNoSuchFilm()) DataSourceException(why, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) else IOException("Unable to open SMB video", why)

/** Films from the drive. Media3 tries again after a drop, but not for a film that is gone. */
@OptIn(UnstableApi::class)
internal fun driveSourceFactory(drive: DataSource.Factory): ProgressiveMediaSource.Factory =
    ProgressiveMediaSource.Factory(drive).setLoadErrorHandlingPolicy(
        object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                if ((loadErrorInfo.exception as? DataSourceException)?.reason == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) C.TIME_UNSET
                else super.getRetryDelayMsFor(loadErrorInfo)
        },
    )
