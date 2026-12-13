package com.deepak.videolibrary.server

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.deepak.videolibrary.artwork.ArtworkRepository
import com.deepak.videolibrary.artwork.MoviePosterCache
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.metadata.SceneMetadataStore
import com.deepak.videolibrary.thumbs.CustomThumbs
import com.skywing.api.ImportEntry
import com.skywing.client.skywing.LocalArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Reads this device's artwork history from its own stores for the one-time import (D-098): chosen frames, stored
 * artwork rows (hand covers and modes, portraits, refused portraits), scene matches and refusals, movie posters and
 * refused movies. Only reads: nothing in the device's stores changes. [context] is the library's files context;
 * [stills] is where a short moving strip's first frame is written (D-111).
 */
class LocalArtworkCollector(
    private val context: Context,
    private val db: LibraryDatabase,
    private val artwork: ArtworkRepository,
    private val scenes: SceneMetadataStore,
    private val moviePosters: MoviePosterCache,
    private val stills: File,
) {
    /** Every entry, with [labels] giving each Virtual and Custom folder's label as the names report sends it. */
    suspend fun collect(labels: Map<String, String>): LocalArtwork = withContext(Dispatchers.IO) {
        val videos = db.serverArtDao().allVideos()
        val byId = videos.associateBy { it.id }
        val entries = mutableListOf<ImportEntry>()
        frames(byId, entries)
        rows(byId, labels, entries)
        for (video in videos) sceneRecord(video, entries)
        val folders = db.serverArtDao().folderPaths().map { "original:" + it.appPath } + labels.keys
        for (key in folders.distinct()) posters(key, labels, entries)
        LocalArtwork(entries, picture = { id -> Paths.get(id).takeIf { Files.isRegularFile(it) } })
    }

    private fun frames(byId: Map<Long, VideoEntity>, into: MutableList<ImportEntry>) {
        for (file in CustomThumbs.dir(context).listFiles().orEmpty()) {
            val (videoId, _) = CustomThumbs.parse(file.name) ?: continue
            val video = byId[videoId] ?: continue
            frameEntry(video, file)?.let(into::add)
        }
    }

    private suspend fun rows(byId: Map<Long, VideoEntity>, labels: Map<String, String>, into: MutableList<ImportEntry>) {
        artwork.ensureLoaded()
        // A generated Virtual subfolder with nothing of its own shows its name's older "virtual:<name>" cover, so that
        // cover goes with the subfolder's name (final review I7).
        val keys = artwork.allKeys().toSet() + labels.keys.filter { it.startsWith("vset:") }
        for (key in keys) {
            val row = artwork.localEffectiveRow(key) ?: continue
            val target = when {
                key.startsWith("video:") -> key.removePrefix("video:").toLongOrNull()?.let(byId::get)?.let(::itemTarget)
                else -> labelOf(key, labels)?.let { folderTarget(key, it) }
            } ?: continue
            var image = row.imageName?.let(artwork::imageFile)
            var tall = image?.let { ArtworkRepository.forShape(it, true) }?.takeIf { it != image }
            if (image != null && needsStill(image.name)) {
                image = firstFrame(image)
                tall = tall?.let(::firstFrame)
            }
            into += artworkRowEntries(row, target, image, tall, artwork.isRejected(key), image?.lastModified() ?: 0)
        }
    }

    private fun sceneRecord(video: VideoEntity, into: MutableList<ImportEntry>) {
        val record = scenes.get(video.relativePath) ?: return
        val rejected = scenes.rejectedIds(video.relativePath).mapNotNull { id ->
            id.indexOf(':').takeIf { it > 0 }?.let { id.substring(0, it) to id.substring(it + 1) }
        }.toSet()
        into += sceneEntries(itemTarget(video), record, rejected)
    }

    private fun posters(key: String, labels: Map<String, String>, into: MutableList<ImportEntry>) {
        val target = labelOf(key, labels)?.let { folderTarget(key, it) } ?: return
        val poster = moviePosters.localPoster(key)
        into += moviePosterEntries(target, poster?.first, poster?.second, moviePosters.isRejected(key), poster?.first?.lastModified() ?: 0)
    }

    /** A folder key's label: an Original folder's path, else the label the names report uses. */
    private fun labelOf(key: String, labels: Map<String, String>): String? = when {
        key.startsWith("original:") -> key.removePrefix("original:")
        else -> labels[key]
    }

    /** The first frame of a moving strip (frames stacked top to bottom) as a still, or null when it cannot be read. */
    private fun firstFrame(strip: File): File? {
        val frames = stripFrames(strip.name) ?: return null
        val bitmap = BitmapFactory.decodeFile(strip.path) ?: return null
        return try {
            val height = (bitmap.height / frames).coerceAtLeast(1)
            val first = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, height)
            stills.mkdirs()
            val out = File(stills, strip.nameWithoutExtension.replace(".strip$frames", "") + "-still.jpg")
            out.outputStream().use { check(first.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            out
        } finally {
            bitmap.recycle()
        }
    }
}
