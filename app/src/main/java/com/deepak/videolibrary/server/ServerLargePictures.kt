package com.deepak.videolibrary.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.File
import java.io.IOException

/** The name of a server picture that can have a large version: a film's thumbnail or scene poster, whole ([fileNameFor]). */
private val CAN_BE_LARGE = Regex("(item)-(itm_[A-Za-z0-9_-]+)-(thumb|poster)-(\\d+)\\.jpg")

/** The address of a picture's large version, from [small], the picture's own (the server's doc 04, `size`). */
internal fun largeUrl(small: HttpUrl): HttpUrl = small.newBuilder().addQueryParameter("size", "large").build()

/**
 * The large versions of the pictures the Videos banner shows (owner, 2026-12-16: "high quality banner"; server 0.5.3,
 * D-114): the same frame or scene poster, up to 2560 px. Each is asked for when the banner shows its small one, never
 * ahead, and kept in [dir] (`server-art/large/`) under the small one's name; the least recently shown go past [maxBytes].
 * [widthOf] reads a picture's width.
 */
class ServerLargePictures(
    private val dir: File,
    private val urlFor: (PictureWant) -> HttpUrl?,
    private val fetch: suspend (HttpUrl, File) -> Boolean,
    private val widthOf: (File) -> Int,
    private val maxBytes: Long = 60L * 1024 * 1024,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()

    /** When the server last had no larger one, by name: it is not asked again at every turn of the banner. */
    private val askedInVain = HashMap<String, Long>()

    /**
     * The large version of [shown], a picture file of the server's, fetched only when [mayFetch]. Null when there is
     * none (a hand-chosen picture, no server in reach, none made yet) or the server is older and sends the small
     * picture again: then the small one stays.
     */
    suspend fun of(shown: File, mayFetch: Boolean): File? {
        val (ownerKind, ownerId, slot, version) = CAN_BE_LARGE.matchEntire(shown.name)?.destructured ?: return null
        val want = PictureWant(ownerKind, ownerId, slot, tall = false, version = version.toLongOrNull() ?: return null)
        return lock.withLock { withContext(Dispatchers.IO) { keptOrFetched(shown, want, mayFetch) } }
    }

    private suspend fun keptOrFetched(shown: File, want: PictureWant, mayFetch: Boolean): File? {
        val file = File(dir, shown.name)
        if (file.isFile) {
            file.setLastModified(now())
            return file
        }
        val askedAt = askedInVain[file.name]
        if (!mayFetch || (askedAt != null && now() - askedAt < ASK_AGAIN_MS)) return null
        val url = urlFor(want) ?: return null
        dir.mkdirs()
        val part = File(dir, file.name + ".part")
        return try {
            val isLarger = fetch(url, part) && part.isFile && widthOf(shown) in 1 until widthOf(part)
            if (isLarger && part.renameTo(file)) {
                file.setLastModified(now())
                trim(keep = file)
                file
            } else {
                askedInVain[file.name] = now()
                null
            }
        } catch (e: IOException) {
            null // the connection broke off: the next turn of the banner asks again
        } finally {
            part.delete()
        }
    }

    /** Deletes the least recently shown pictures while they hold more than [maxBytes]; [keep] stays. */
    private fun trim(keep: File) {
        val pictures = dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") }.orEmpty().sortedBy { it.lastModified() }
        var total = pictures.sumOf { it.length() }
        for (picture in pictures) {
            if (total <= maxBytes) break
            if (picture == keep) continue
            total -= picture.length()
            picture.delete()
        }
    }

    private companion object {
        /** The server may be making it meanwhile: its first run over a library takes about an hour. */
        const val ASK_AGAIN_MS = 10 * 60_000L
    }
}
