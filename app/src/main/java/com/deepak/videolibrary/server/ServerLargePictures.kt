package com.deepak.videolibrary.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.File

/** The name of a server picture that can have a large version: a film's thumbnail or scene poster, whole ([fileNameFor]). */
private val CAN_BE_LARGE = Regex("(item)-(itm_[A-Za-z0-9_-]+)-(thumb|poster)-(\\d+)\\.jpg")

/** The address of a picture's large version, from [small], the picture's own (the server's doc 04, `size`). */
internal fun largeUrl(small: HttpUrl): HttpUrl = small.newBuilder().addQueryParameter("size", "large").build()

/**
 * The large versions of the pictures the Videos banner shows (owner, 2026-12-16: "high quality banner"; server 0.5.3,
 * D-114): the same frame or scene poster, up to 2560 px. Each is asked for when the banner gets its small one ready, and
 * kept in [dir] (`server-art/large/`) under the small one's name; the least recently shown go past [maxBytes].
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
     * The large version of [shown], a picture file of the server's: the kept one at once, else fetched, one at a time and
     * only when [mayFetch], asked just before, says so. Null when there is none (a hand-chosen picture, no server in
     * reach, none made yet), the server is older and sends the small picture again, or anything goes wrong: then the
     * small one stays.
     */
    suspend fun of(shown: File, mayFetch: () -> Boolean): File? {
        val (ownerKind, ownerId, slot, version) = CAN_BE_LARGE.matchEntire(shown.name)?.destructured ?: return null
        val want = PictureWant(ownerKind, ownerId, slot, tall = false, version = version.toLongOrNull() ?: return null)
        val file = File(dir, shown.name)
        return withContext(Dispatchers.IO) { kept(file) ?: lock.withLock { kept(file) ?: fetched(shown, want, file, mayFetch) } }
    }

    /** [file] when it is there, marked as shown now; an empty one, left by a power cut, goes. */
    private fun kept(file: File): File? {
        if (file.length() > 0) return file.also { it.setLastModified(now()) }
        file.delete()
        return null
    }

    private suspend fun fetched(shown: File, want: PictureWant, file: File, mayFetch: () -> Boolean): File? {
        val askedAt = askedInVain[file.name]
        if (askedAt != null && now() - askedAt < ASK_AGAIN_MS) return null
        val url = urlFor(want) ?: return null
        if (!mayFetch()) return null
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null // mostly a connection that broke off: the next time asks again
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
