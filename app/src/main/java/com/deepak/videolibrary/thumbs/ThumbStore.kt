package com.deepak.videolibrary.thumbs

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import com.deepak.videolibrary.server.ServerArtwork
import com.deepak.videolibrary.server.SlotAnswer
import java.io.File

/** Where thumbnails and folder covers live. Both are in the app's private storage. */
object ThumbStore {
    const val THUMB_WIDTH = 480

    fun thumbDir(context: Context) = File(context.filesDir, "thumbs")

    fun coverDir(context: Context) = File(context.filesDir, "covers")

    fun thumbFile(context: Context, videoId: Long) = File(thumbDir(context), "$videoId.jpg")

    /**
     * What to show for a video: the user's custom thumbnail first, then the automatic one when it is ready. While the
     * library is attached to SkyWing Server, the server answers both for the videos it has (Phase 3B, D-106).
     */
    fun displayFile(context: Context, videoId: Long, thumbStatus: String): File? =
        CustomThumbs.fileFor(context, videoId) ?: when (val server = ServerArtwork.active()?.thumb(videoId)) {
            null, SlotAnswer.UseLocal -> if (thumbStatus == "DONE") thumbFile(context, videoId) else null
            is SlotAnswer.Picture -> server.file
            else -> null
        }

    /** Thumbnail used when building folder covers: custom first, automatic otherwise (the server's while attached). */
    fun coverSourceFile(context: Context, videoId: Long): File =
        CustomThumbs.fileFor(context, videoId)
            ?: (ServerArtwork.active()?.thumb(videoId) as? SlotAnswer.Picture)?.file
            ?: thumbFile(context, videoId)

    private val AUTOMATIC_THUMB = Regex("(\\d+)\\.jpg")

    /**
     * Deletes automatic thumbnails ("<id>.jpg") of videos that are no longer in the library. They are made from the
     * video and can always be made again; the thumbnails you picked yourself live elsewhere and are not touched.
     * [liveIds] must be every video id in the library; an empty set deletes nothing. Blocking. Returns the count.
     */
    fun pruneAutomatic(context: Context, liveIds: Set<Long>): Int {
        if (liveIds.isEmpty()) return 0
        var removed = 0
        for (file in thumbDir(context).listFiles().orEmpty()) {
            val id = AUTOMATIC_THUMB.matchEntire(file.name)?.groupValues?.get(1)?.toLongOrNull() ?: continue
            if (id !in liveIds && file.delete()) removed++
        }
        return removed
    }

    /** Private disk cache is persistent; it is not a video-stream buffer. */
    fun artworkBytes(context: Context): Long =
        listOf(thumbDir(context), coverDir(context)).sumOf { dir ->
            dir
                .listFiles()
                ?.asSequence()
                ?.filter { it.isFile }
                ?.sumOf { it.length() } ?: 0L
        }

    /**
     * Deletes cached artwork only (automatic thumbnails and folder covers). Custom thumbnails the user
     * picked are kept: they live in their own folder and are only removed by Reset or by deleting the video.
     * Nothing on the SMB drive is touched.
     */
    fun clearAll(context: Context) {
        thumbDir(context).deleteRecursively()
        coverDir(context).deleteRecursively()
        ImageMemoryCache.clear()
    }
}

/**
 * In-memory cache of decoded images, capped by size so it cannot grow with the library. A quarter of the app's
 * memory limit, at most 128 MB: full posters are about 6 MB each, and with the earlier 64 MB cap a page of them
 * did not fit, so scrolling back decoded them again. Android's low-memory signals still trim or empty it.
 */
object ImageMemoryCache {
    private val cache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 4)
            .coerceIn(
                16L * 1024 * 1024,
                128L * 1024 * 1024,
            ).toInt(),
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    @Volatile private var registered = false
    fun register(context: Context) {
        if (registered) return
        synchronized(this) {
            if (registered) return
            context.applicationContext.registerComponentCallbacks(object : android.content.ComponentCallbacks2 {
                override fun onConfigurationChanged(config: android.content.res.Configuration) = Unit
                override fun onLowMemory() = clear()
                override fun onTrimMemory(level: Int) {
                    if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                        level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                    ) {
                        clear()
                    } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                        cache.trimToSize(cache.maxSize() / 2)
                    }
                }
            })
            registered = true
        }
    }

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun put(key: String, image: ImageBitmap) {
        cache.put(key, image)
    }

    fun remove(key: String) {
        cache.remove(key)
    }

    fun clear() {
        cache.evictAll()
    }
}
