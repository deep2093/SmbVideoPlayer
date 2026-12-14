package com.deepak.videolibrary.server

import android.graphics.Bitmap
import androidx.room.withTransaction
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.api.CoverChoice
import com.skywing.client.skywing.PendingChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Hand choices made on this device while attached (D-097): each call writes its pictures to [dir]
 * (`server-art/pending/`) and its `pending_choices` row in one Room transaction (never under the sync lock), so a
 * failure leaves neither; then [artwork] reloads, so the card shows the waiting choice at once, and [onQueued] starts
 * the sync job that sends it.
 */
class ServerChoiceWriter(
    private val db: LibraryDatabase,
    private val pending: RoomPendingChoices,
    private val dir: File,
    private val artwork: ServerArtwork,
    private val clock: () -> Long,
    private val onQueued: () -> Unit,
) {
    private val sequence = AtomicLong()

    /** A still cover: [wide] (16:9, at most 640 px wide) and [tall] (3:4, at most 480 px wide), JPEG 88. */
    /** A picture cut on this device: always a `custom` cover, the only mode the server takes with pictures. */
    suspend fun picture(owner: ServerOwner, wide: Bitmap, tall: Bitmap) {
        val at = clock()
        queue { files ->
            val wideFile = jpeg(owner, "cover", wide, COVER_QUALITY, files)
            val tallFile = jpeg(owner, "cover", tall, COVER_QUALITY, files, "_t")
            PendingChoice(
                owner.kind, owner.id, PendingChoice.COVER, at, CoverChoice("custom", at),
                wide = wideFile.toPath(), tall = tallFile.toPath(),
            )
        }
    }

    /** A moving cover as made: an animated GIF, or a strip of 8 frames stacked top to bottom. */
    suspend fun moving(owner: ServerOwner, bytes: ByteArray) {
        val at = clock()
        queue { files ->
            val gif = bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "GIF8"
            val file = newFile(owner, "cover", if (gif) ".gif" else ".strip$STRIP_FRAMES.jpg").also(files::add)
            file.writeBytes(bytes)
            PendingChoice(owner.kind, owner.id, PendingChoice.COVER, at, CoverChoice("custom", at), moving = file.toPath())
        }
    }

    /** A cover mode with no picture of its own (`existing`, `autoFrame`, `firstFrame`, `collage`, `none`). */
    suspend fun mode(owner: ServerOwner, mode: String) {
        val at = clock()
        queue { PendingChoice(owner.kind, owner.id, PendingChoice.COVER, at, CoverChoice(mode, at)) }
    }

    /** A server candidate by its id, cut as the device showed it (D-110). */
    suspend fun candidate(owner: ServerOwner, candidateId: String, picture: Int, focusX: Double, focusY: Double, zoom: Double, mode: String) {
        val at = clock()
        val choice = CoverChoice(mode, at, candidateId = candidateId, candidatePicture = picture, focusX = focusX, focusY = focusY, zoom = zoom)
        queue { PendingChoice(owner.kind, owner.id, PendingChoice.COVER, at, choice) }
    }

    /** Back to the default: the hand cover goes. */
    suspend fun reset(owner: ServerOwner) = mode(owner, RESET)

    /** A hand-picked frame for a film: at most 640 px wide, JPEG 85. */
    suspend fun frame(itemId: String, jpeg: Bitmap) {
        val at = clock()
        val owner = ServerOwner("item", itemId)
        queue { files ->
            val file = jpeg(owner, "frame", jpeg, FRAME_QUALITY, files)
            PendingChoice(owner.kind, owner.id, PendingChoice.FRAME, at, frame = file.toPath())
        }
    }

    /** Back to the automatic frame. */
    suspend fun resetFrame(itemId: String) {
        val at = clock()
        queue { PendingChoice("item", itemId, PendingChoice.FRAME, at) }
    }

    /**
     * Writes the files [build] makes (it lists each in the list it is given), then the row; on any failure the new
     * files go and nothing is queued. The files of the choice it replaced go after the commit.
     */
    private suspend fun queue(build: (MutableList<File>) -> PendingChoice) {
        val files = mutableListOf<File>()
        val unused = try {
            val choice = withContext(Dispatchers.IO) {
                check(dir.isDirectory || dir.mkdirs()) { "No folder for the waiting choices" }
                build(files)
            }
            db.withTransaction { pending.putInTransaction(choice) }
        } catch (e: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { files.forEach(File::delete) }
            throw e
        }
        withContext(Dispatchers.IO) { unused.forEach(File::delete) }
        artwork.reload()
        onQueued()
    }

    private fun newFile(owner: ServerOwner, slot: String, suffix: String): File =
        File(dir, "${owner.kind}-${owner.id}-$slot-${clock()}-${sequence.incrementAndGet()}$suffix")

    private fun jpeg(owner: ServerOwner, slot: String, image: Bitmap, quality: Int, files: MutableList<File>, tag: String = ""): File {
        val width = if (slot == "frame") FRAME_WIDTH else if (tag.isEmpty()) WIDE_WIDTH else TALL_WIDTH
        val scaled = if (image.width > width) Bitmap.createScaledBitmap(image, width, (image.height.toLong() * width / image.width).toInt().coerceAtLeast(1), true) else image
        val file = newFile(owner, slot, "$tag.jpg").also(files::add)
        try {
            file.outputStream().use { check(scaled.compress(Bitmap.CompressFormat.JPEG, quality, it)) { "Could not encode the picture" } }
        } finally {
            if (scaled !== image) scaled.recycle()
        }
        return file
    }

    private companion object {
        const val RESET = "reset"
        const val COVER_QUALITY = 88
        const val FRAME_QUALITY = 85
        const val WIDE_WIDTH = 640
        const val TALL_WIDTH = 480
        const val FRAME_WIDTH = 640
    }
}
