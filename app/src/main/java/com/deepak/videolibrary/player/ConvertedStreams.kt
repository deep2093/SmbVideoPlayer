package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.deepak.videolibrary.server.ServerReply
import com.deepak.videolibrary.server.serverReply
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** The server names up to this many seconds for a piece that is being made; "busy" and "stopping" name more. */
private const val SOON_S = 5L

/** How long one piece is asked for again and again. A starting value, not a measurement (D-153). */
private const val NOT_READY_MS = 45_000L

/** How often it is asked for while the server starts again (D-173). */
private const val RESTART_MS = 2_000L

/**
 * When to ask for a piece of a smaller copy again; null: give up, and the film goes back to full size (D-153). "Not ready
 * yet" is asked again after the time the server names, until [loadingForMs] says it took too long, and so is a piece for which
 * only the front door answers, as the server is starting again (D-173). "Busy", a failed copy and any other reply end it at
 * once. Without a reply it is tried three times more, as Media3 does.
 */
fun convertedRetryDelayMs(reply: ServerReply?, errorCount: Int, loadingForMs: Long): Long? {
    if (reply == null) return ((errorCount - 1) * 1_000L).takeIf { errorCount <= 3 }
    val soonMs = when {
        reply.isFrontDoorOnly -> RESTART_MS
        reply.status == 503 || reply.status == 429 -> reply.retryAfterS?.takeIf { it in 0..SOON_S }?.times(1_000)
        else -> null
    }
    return soonMs.takeIf { loadingForMs < NOT_READY_MS }
}

/** [convertedRetryDelayMs] for Media3. A piece that arrived broken is not asked for again, as by default. */
@OptIn(UnstableApi::class)
class ConvertedLoadPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        if (super.getRetryDelayMsFor(loadErrorInfo) == C.TIME_UNSET) return C.TIME_UNSET
        return convertedRetryDelayMs(loadErrorInfo.exception.serverReply(), loadErrorInfo.errorCount, loadErrorInfo.loadEventInfo.loadDurationMs) ?: C.TIME_UNSET
    }

    /** Only giving up becomes an error of the player: waiting for a piece never does. */
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE
}

/** A smaller copy from the server, over the kit's stream client (it carries this device's key and waits for a piece). */
@OptIn(UnstableApi::class)
fun convertedSource(client: OkHttpClient, url: HttpUrl): MediaSource = convertedSource(OkHttpDataSource.Factory(client), url.toString())

@OptIn(UnstableApi::class)
fun convertedSource(data: DataSource.Factory, uri: String): MediaSource = HlsMediaSource.Factory(data)
    // Without this Media3 makes up a caption track, and the player would offer subtitles a copy doesn't have.
    .setExtractorFactory(DefaultHlsExtractorFactory(0, false))
    .setLoadErrorHandlingPolicy(ConvertedLoadPolicy())
    .createMediaSource(MediaItem.Builder().setUri(uri).setMimeType(MimeTypes.APPLICATION_M3U8).build())
