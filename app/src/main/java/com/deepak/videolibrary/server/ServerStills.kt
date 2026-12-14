package com.deepak.videolibrary.server

import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import com.skywing.api.SpriteIndex
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.File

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
 */
class ServerStills(
    private val calls: StillsCalls,
    cacheDir: File,
    private val fetch: suspend (HttpUrl, File) -> Boolean,
    private val maxBytes: Long = 100L * 1024 * 1024,
) {
    private val dir = File(cacheDir, "server-stills")
    private val indexes = HashMap<Pair<String, Long>, SpriteIndex>()
    private val lock = Mutex()

    suspend fun stillAt(itemId: String, version: Long, positionMs: Long): Bitmap? = lock.withLock {
        val index = indexes[itemId to version] ?: (calls.index(itemId) as? ApiResult.Ok)?.value?.also { indexes[itemId to version] = it }
            ?: return@withLock null
        val spot = stillSpot(index, positionMs) ?: return@withLock null
        val sheet = sheetFile(itemId, version, spot.sheet) ?: return@withLock null
        withContext(Dispatchers.IO) {
            runCatching {
                @Suppress("DEPRECATION")
                val decoder = BitmapRegionDecoder.newInstance(sheet.path, false)
                try {
                    decoder?.decodeRegion(Rect(spot.left, spot.top, spot.left + spot.width, spot.top + spot.height), null)
                } finally {
                    decoder?.recycle()
                }
            }.getOrNull()
        }
    }

    /** The sheet's file, fetched when it is not kept yet; null when it can't be had. */
    private suspend fun sheetFile(itemId: String, version: Long, n: Int): File? = withContext(Dispatchers.IO) {
        val file = File(dir, "$itemId-$version-$n.jpg")
        if (file.isFile) {
            file.setLastModified(System.currentTimeMillis())
            return@withContext file
        }
        val url = calls.sheetUrl(itemId, n, version) ?: return@withContext null
        dir.mkdirs()
        val part = File(dir, file.name + ".part")
        val ok = try {
            fetch(url, part)
        } catch (e: java.io.IOException) {
            false
        }
        if (!ok || !part.isFile || part.length() == 0L || !part.renameTo(file)) {
            part.delete()
            return@withContext null
        }
        trim(keep = file)
        file
    }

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
}
