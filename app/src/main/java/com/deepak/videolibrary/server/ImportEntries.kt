package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkOverride
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.metadata.SceneMetadataRecord
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.deepak.videolibrary.metadata.sectionOf
import com.deepak.videolibrary.thumbs.CustomThumbs
import com.skywing.api.ImportEntry
import com.skywing.api.ImportTarget
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

// The device's artwork history as the kit's import entries (D-098). Pictures are named by their file's path; the kit
// uploads each once. Targets carry the app's own paths: the kit maps them to the server's.

/** A film by its path in the app and its size (the app keeps no OSHASH; it reads one from the drive on demand). */
fun itemTarget(video: VideoEntity): ImportTarget = ImportTarget("item", sharePath = video.relativePath, size = video.size)

/**
 * An Original folder by its path; a Virtual or Custom folder by its [label] when the app's [sectionOf] gives it one of
 * those sections (D-109); null for any other key (a Virtual folder you named yourself stays on this device).
 */
fun folderTarget(appKey: String, label: String): ImportTarget? = when {
    appKey.startsWith("original:") -> ImportTarget("folder", sharePath = appKey.removePrefix("original:"))
    sectionOf(appKey) == SceneMetadataSettings.SECTION_VIRTUAL || sectionOf(appKey) == SceneMetadataSettings.SECTION_CUSTOM ->
        ImportTarget("name", name = label)
    else -> null
}

/** A chosen frame (a custom thumbnail `<id>_<time>.jpg`) at the time in its name; null for anything else. */
fun frameEntry(video: VideoEntity, file: File): ImportEntry? = CustomThumbs.parse(file.name)?.let { (_, at) ->
    ImportEntry(itemTarget(video), "frame", at, manual = true, frame = file.path)
}

/**
 * A stored artwork row's entries: a hand cover with its picture (a chosen collage is one), a hand mode with none, an
 * automatic portrait with its provider, and a refused portrait. [image] and [tall] are its files on the device;
 * [fileTime] stands in for a row with no time of its own.
 */
fun artworkRowEntries(
    row: ArtworkOverride,
    target: ImportTarget,
    image: File?,
    tall: File?,
    rejected: Boolean,
    fileTime: Long,
): List<ImportEntry> = buildList {
    val at = row.updatedAt.takeIf { it > 0 } ?: fileTime
    when {
        row.manual && image != null -> add(
            if (isMoving(image.name)) {
                ImportEntry(target, "cover", at, manual = true, moving = image.path)
            } else {
                ImportEntry(target, "cover", at, manual = true, wide = image.path, tall = tall?.path)
            },
        )
        row.manual -> MODE_WIRE[row.mode]?.let { add(ImportEntry(target, "mode", at, manual = true, mode = it)) }
        row.mode == ArtworkMode.PORTRAIT && image != null -> add(
            ImportEntry(
                target, "portrait", at, wide = image.path, tall = tall?.path,
                provider = row.providerId?.let(ServerArtSettings::providerWire), remoteId = row.performerId, title = row.performerName,
            ),
        )
    }
    if (rejected) add(ImportEntry(target, "portraitRejected", at))
}

/** A film's scene record: the confirmed scene, each scene refused for it, or every scene refused (dismissed). */
fun sceneEntries(target: ImportTarget, record: SceneMetadataRecord, rejected: Set<Pair<String, String>>): List<ImportEntry> = buildList {
    val at = record.checked
    when (record.status) {
        "CONFIRMED" -> record.result?.let(::parsed)?.let { result ->
            val scene = result["scene"]?.let { runCatching { it.jsonObject }.getOrNull() }
            val id = scene?.text("id")
            val provider = result.text("provider")
            if (id != null && provider != null) {
                add(
                    ImportEntry(
                        target, "sceneConfirmed", at, manual = true, provider = ServerArtSettings.providerWire(provider),
                        remoteId = id, title = scene.text("title"), method = result.text("method"),
                    ),
                )
            }
        }
        "DISMISSED" -> add(ImportEntry(target, "sceneRejectAll", at))
    }
    for ((provider, scene) in rejected) {
        add(ImportEntry(target, "sceneRejected", at, provider = ServerArtSettings.providerWire(provider), remoteId = scene))
    }
}

/** A folder's movie poster and its refusal. */
fun moviePosterEntries(target: ImportTarget, file: File?, title: String?, rejected: Boolean, at: Long): List<ImportEntry> = buildList {
    if (file != null) add(ImportEntry(target, "moviePoster", at, wide = file.path, title = title))
    if (rejected) add(ImportEntry(target, "movieRejected", at))
}

/** The one notice on Home after the artwork import (D-098). */
fun artworkImportNotice(unmatched: Int): String =
    "Covers and matches from this device were copied to SkyWing Server." + if (unmatched > 0) " $unmatched could not be matched." else ""

/** Diagnostics' line on this device's artwork history going up to the server (device check, 2026-12-14). */
fun artworkHistoryLine(done: Boolean, unmatched: Int?): String = when {
    !done -> "Artwork history: not sent yet"
    unmatched == null -> "Artwork history: sent"
    unmatched == 0 -> "Artwork history: sent, everything matched"
    else -> "Artwork history: sent, $unmatched couldn't be matched"
}

/** The frame count of a moving strip named `…strip<N>.jpg`, or null. */
fun stripFrames(name: String): Int? = STRIP.find(name)?.groupValues?.get(1)?.toIntOrNull()

/** A moving strip of fewer than 8 frames goes as a still of its first frame (D-111). */
fun needsStill(name: String): Boolean = stripFrames(name)?.let { it < 8 } == true

private fun isMoving(name: String): Boolean = name.endsWith(".gif", ignoreCase = true) || stripFrames(name) != null

private val STRIP = Regex("strip(\\d+)\\.jpg$", RegexOption.IGNORE_CASE)

private val MODE_WIRE = mapOf(
    ArtworkMode.EXISTING to "existing",
    ArtworkMode.FRAME to "autoFrame",
    ArtworkMode.FIRST_FRAME to "firstFrame",
    ArtworkMode.COLLAGE to "collage",
    ArtworkMode.NONE to "none",
)

private val lenient = Json { ignoreUnknownKeys = true }

private fun parsed(text: String): JsonObject? = runCatching { lenient.parseToJsonElement(text).jsonObject }.getOrNull()

private fun JsonObject.text(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()
