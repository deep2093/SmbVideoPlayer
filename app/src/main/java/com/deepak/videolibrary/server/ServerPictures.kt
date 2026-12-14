package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.api.ArtworkEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.File
import java.io.FileOutputStream

/** One fill: pictures copied, downloads that failed (tried again next time), and pictures still wanted after it. */
data class FillResult(val fetched: Int, val failed: Int, val left: Int)

/**
 * Copies the server's pictures to [dir] (`<library files>/server-art/`, D-108): every picture a known owner has and this
 * device lacks at the feed's version, hand-chosen and online pictures before the thumbnails. Nothing here runs inside
 * a database transaction while it downloads, so the library and hide syncs never wait for pictures. A downloaded file
 * is recorded only if the feed still wants that version; the previous version's file goes once the new one is in.
 * [urlFor] is the picture's address at the server address in use (null: none); [fetch] writes the body to the given
 * file and answers false on any failure; [closing] stops a fill at once (the services are closing).
 */
class ServerPictures(
    private val db: LibraryDatabase,
    private val dir: File,
    private val closing: () -> Boolean,
    private val urlFor: (PictureWant) -> HttpUrl?,
    private val fetch: suspend (HttpUrl, File) -> Boolean,
    private val onChanged: () -> Unit,
) {
    private val art = db.serverArtDao()

    /** Pictures that failed to copy: they go after the others, so they never hold them up (final review I4). */
    private val failedBefore = java.util.Collections.synchronizedSet(HashSet<PictureWant>())

    private enum class Outcome { FETCHED, FAILED, SKIPPED }

    /** Copies up to [max] wanted pictures. */
    suspend fun fillBatch(max: Int = 50): FillResult {
        withContext(Dispatchers.IO) { dir.mkdirs() }
        val wants = inFetchOrder(allWants()).sortedBy { it in failedBefore }
        var fetched = 0
        var failed = 0
        var skipped = 0
        for (want in wants.take(max)) {
            if (closing()) break
            when (copy(want)) {
                Outcome.FETCHED -> fetched++.also { failedBefore -= want }
                Outcome.FAILED -> failed++.also { failedBefore += want }
                Outcome.SKIPPED -> skipped++
            }
        }
        if (fetched > 0) {
            // One write for the batch's thumbnails, none for videos already done: each write to `videos` reloads the
            // Videos grid, which flashed "Loading videos…" once per picture (device check, 2026-12-14).
            art.markServerThumbsDone()
            onChanged()
        }
        return FillResult(fetched, failed, wants.size - fetched - skipped)
    }

    /**
     * Deletes the files in [dir] (not in `pending/`) that no `server_art_files` row names, a left `.part` included.
     * Never while a fill runs: a fill's new file is named before it is recorded.
     */
    suspend fun deleteUnused(): Int {
        val used = art.allFiles().mapTo(HashSet()) { it.file }
        return withContext(Dispatchers.IO) {
            dir.listFiles().orEmpty().filter { it.isFile && it.name !in used }.count { it.delete() }
        }
    }

    private suspend fun allWants(): List<PictureWant> {
        val held = art.allFiles().groupBy { it.ownerKind to it.ownerId }
        return art.allOwners().flatMap { row ->
            val have = held[row.ownerKind to row.ownerId].orEmpty().associate { (it.slot to it.tall) to it.version }
            picturesWanted(decode(row.entry), have)
        }
    }

    private suspend fun copy(want: PictureWant): Outcome {
        val url = urlFor(want) ?: return Outcome.FAILED
        val part = File(dir, fileNameFor(want, PictureFormat.STILL) + ".part")
        withContext(Dispatchers.IO) { part.delete() }
        val ok = try {
            fetch(url, part)
        } catch (e: CancellationException) {
            part.delete()
            throw e
        } catch (e: Exception) {
            false
        }
        if (!ok || !part.isFile || part.length() == 0L) {
            withContext(Dispatchers.IO) { part.delete() }
            return Outcome.FAILED
        }
        val picture = art.ownerEntry(want.ownerKind, want.ownerId)?.pictureOf(want.slot)
        if (picture?.version != want.version) {
            withContext(Dispatchers.IO) { part.delete() }
            return Outcome.SKIPPED
        }
        val file = File(dir, fileNameFor(want, formatOf(withContext(Dispatchers.IO) { head(part) }, picture.moving)))
        withContext(Dispatchers.IO) {
            FileOutputStream(part, true).use { it.fd.sync() }
            file.delete()
            check(part.renameTo(file)) { "Could not name a fetched picture" }
        }
        val previous = record(want, file.name)
        withContext(Dispatchers.IO) {
            when {
                previous == null -> file.delete() // the feed moved on while it downloaded
                previous.isNotEmpty() && previous != file.name -> File(dir, previous).delete()
            }
        }
        return if (previous == null) Outcome.SKIPPED else Outcome.FETCHED
    }

    /**
     * Records [name] for [want] if the feed still wants that version, in one transaction; [fillBatch] then marks the
     * batch's thumbnails done (D-106). Returns the file it replaced ("" when none), or null when it recorded nothing.
     */
    private suspend fun record(want: PictureWant, name: String): String? = db.withTransaction {
        val picture = art.ownerEntry(want.ownerKind, want.ownerId)?.pictureOf(want.slot)
        if (picture?.version != want.version || (want.tall && !picture.hasTall)) return@withTransaction null
        val previous = art.file(want.ownerKind, want.ownerId, want.slot, want.tall)?.file.orEmpty()
        art.putFile(ServerArtFileEntity(want.ownerKind, want.ownerId, want.slot, want.tall, want.version, name))
        previous
    }

    private fun head(file: File): ByteArray = file.inputStream().use { input ->
        val buffer = ByteArray(4)
        val read = input.read(buffer)
        if (read <= 0) ByteArray(0) else buffer.copyOf(read)
    }

    private fun decode(entry: String): ArtworkEntry = artJson.decodeFromString(ArtworkEntry.serializer(), entry)
}
