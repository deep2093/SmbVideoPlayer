package com.deepak.videolibrary.server

import com.skywing.api.ArtworkEntry
import com.skywing.api.ArtworkPicture

/** One picture of the server's this device should hold: an owner's [slot] in one shape at the feed's [version]. */
data class PictureWant(val ownerKind: String, val ownerId: String, val slot: String, val tall: Boolean, val version: Long)

/** What a fetched picture is, from its first bytes: a still JPEG, a moving GIF, or a moving strip of 8 frames (D-108). */
enum class PictureFormat { STILL, GIF, STRIP }

/** The slots a device shows, in the order they are listed; the seek-bar stills are never copied ahead (D-108). */
private val SHOWN_SLOTS = listOf("thumb", "frame", "cover", "poster", "portrait")

/**
 * The pictures of [entry] this device lacks at the feed's version (D-108): for each slot the entry has, the wide picture
 * and, when it has one, the 3:4 twin. [have] is the version held of each (slot, tall).
 */
fun picturesWanted(entry: ArtworkEntry, have: Map<Pair<String, Boolean>, Long>): List<PictureWant> = buildList {
    for (slot in SHOWN_SLOTS) {
        val picture = entry.pictureOf(slot) ?: continue
        for (tall in if (picture.hasTall) listOf(false, true) else listOf(false)) {
            if (have[slot to tall] != picture.version) add(PictureWant(entry.ownerKind, entry.ownerId, slot, tall, picture.version))
        }
    }
}

/** Hand-chosen and online pictures first, then the automatic thumbnails, each in the order given (D-108). */
fun inFetchOrder(wants: List<PictureWant>): List<PictureWant> = wants.sortedBy { it.slot == "thumb" }

/**
 * The file name the display code expects (D-108): `<base>.jpg`, its 3:4 twin `<base>_t.jpg` (`ArtworkRepository.forShape`),
 * a moving GIF `<base>.gif`, a moving strip `<base>.strip8.jpg` (`FileImage` plays `strip<N>`), with
 * `base = <ownerKind>-<ownerId>-<slot>-<version>`.
 */
fun fileNameFor(want: PictureWant, format: PictureFormat): String {
    val base = "${want.ownerKind}-${want.ownerId}-${want.slot}-${want.version}"
    return when {
        want.tall -> "${base}_t.jpg"
        format == PictureFormat.GIF -> "$base.gif"
        format == PictureFormat.STRIP -> "$base.strip8.jpg"
        else -> "$base.jpg"
    }
}

/** A moving picture is a GIF when it starts `GIF8`, else a strip; anything else is a still. */
fun formatOf(head: ByteArray, moving: Boolean): PictureFormat = when {
    !moving -> PictureFormat.STILL
    head.size >= 4 && String(head, 0, 4, Charsets.US_ASCII) == "GIF8" -> PictureFormat.GIF
    else -> PictureFormat.STRIP
}

/** The entry's picture in [slot], or null. */
fun ArtworkEntry.pictureOf(slot: String): ArtworkPicture? = when (slot) {
    "thumb" -> thumb
    "frame" -> frame
    "cover" -> cover
    "poster" -> poster
    "portrait" -> portrait
    else -> null
}
