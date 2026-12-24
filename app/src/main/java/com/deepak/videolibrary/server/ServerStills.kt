package com.deepak.videolibrary.server

import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import com.skywing.api.SpriteIndex
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The seek bar's still source for one film (D-108): null when the server doesn't know the film. Whether the film has
 * stills ([version]) is asked at each drag, so stills that reach the app while the video is open still show
 * (owner, 2026-12-14: none showed on a new film).
 */
fun <T> stillsSource(itemId: String?, version: () -> Long?, stillAt: suspend (String, Long, Long) -> T?): (suspend (Long) -> T?)? {
    itemId ?: return null
    return { positionMs -> version()?.let { stillAt(itemId, it, positionMs) } }
}

/** The kit's stills calls (`ArtworkApi.stills`, `stillsSheetUrl` at the address in use), so a test can stand in. */
interface StillsCalls {
    suspend fun index(itemId: String): ApiResult<SpriteIndex>

    fun sheetUrl(itemId: String, n: Int, version: Long): HttpUrl?
}

/**
 * The seek-bar stills while dragging (D-108): one index per film kept in memory, the sheets as files in
 * `cacheDir/server-stills/` (the least recently used go past [maxBytes]), one still cut from its sheet. Null when the
 * film has none or the server does not answer; never an error on screen.
 *
 * The newest place counts (D-176): it never waits for one before it. What comes in, comes in one thing at a time: a place on the same
 * sheet waits for it too, a place on another one ends it.
 */
class ServerStills(
    private val calls: StillsCalls,
    cacheDir: File,
    private val fetch: suspend (HttpUrl, File) -> Boolean,
    /** A sheet comes in here, whichever place waits for it. */
    private val scope: CoroutineScope,
    private val maxBytes: Long = 100L * 1024 * 1024,
) {
    private val dir = File(cacheDir, "server-stills")

    /** By film and version. A film without stills has an empty one, so that it is asked for once. */
    private val indexes = ConcurrentHashMap<Pair<String, Long>, SpriteIndex>()

    /** The number of the newest place. */
    private val newest = AtomicLong()
    private val parts = AtomicLong()

    private class Incoming(val what: Any, val job: Job)
    private var incoming: Incoming? = null

    suspend fun stillAt(itemId: String, version: Long, positionMs: Long): Bitmap? {
        val place = newest.incrementAndGet()
        return withContext(Dispatchers.IO) {
            val film = itemId to version
            if (!indexes.containsKey(film) && !comesIn(place, film) { readIndex(film) }) return@withContext null
            val spot = indexes[film]?.let { stillSpot(it, positionMs) } ?: return@withContext null
            val sheet = File(dir, "$itemId-$version-${spot.sheet}.jpg")
            if (sheet.isFile) {
                sheet.setLastModified(System.currentTimeMillis())
            } else {
                val url = calls.sheetUrl(itemId, spot.sheet, version) ?: return@withContext null
                if (!comesIn(place, sheet) { fetchSheet(url, sheet) }) return@withContext null
            }
            cutOut(sheet, spot)
        }
    }

    /**
     * Waits until [load] has brought [what], together with every other place that needs it. False when a newer place was asked for by
     * then: the finger is elsewhere.
     */
    private suspend fun comesIn(place: Long, what: Any, load: suspend () -> Unit): Boolean {
        val job = synchronized(this) {
            if (place != newest.get()) return false
            val now = incoming
            if (now != null && now.what == what && now.job.isActive) {
                now.job
            } else {
                now?.job?.cancel()
                scope.launch { load() }.also { incoming = Incoming(what, it) }
            }
        }
        job.join()
        return place == newest.get()
    }

    private suspend fun readIndex(film: Pair<String, Long>) {
        when (val reply = calls.index(film.first)) {
            is ApiResult.Ok -> indexes[film] = reply.value
            ApiResult.NotFound -> indexes[film] = NONE
            // No answer: the next place asks again.
            else -> Unit
        }
    }

    private suspend fun fetchSheet(url: HttpUrl, sheet: File) {
        dir.mkdirs()
        // A name of its own: a download that was ended may still be closing its part.
        val part = File(dir, "${sheet.name}.${parts.incrementAndGet()}.part")
        try {
            if (fetch(url, part) && part.length() > 0 && part.renameTo(sheet)) trim(keep = sheet)
        } catch (e: IOException) {
            // No answer, or it was ended: there is no picture then.
        } finally {
            part.delete()
        }
    }

    private fun cutOut(sheet: File, spot: StillSpot): Bitmap? = runCatching {
        @Suppress("DEPRECATION")
        val decoder = BitmapRegionDecoder.newInstance(sheet.path, false)
        try {
            decoder?.decodeRegion(Rect(spot.left, spot.top, spot.left + spot.width, spot.top + spot.height), null)
        } finally {
            decoder?.recycle()
        }
    }.getOrNull()

    /** Deletes the least recently used sheets while they hold more than [maxBytes]; [keep] stays. */
    private fun trim(keep: File) {
        val sheets = dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") }.orEmpty().sortedBy { it.lastModified() }
        var total = sheets.sumOf { it.length() }
        for (sheet in sheets) {
            if (total <= maxBytes) break
            if (sheet == keep) continue
            total -= sheet.length()
            sheet.delete()
        }
    }

    private companion object {
        val NONE = SpriteIndex(0, 0, 0, 0, 0, 0, 0)
    }
}
