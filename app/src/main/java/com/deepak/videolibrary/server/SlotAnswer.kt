package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.skywing.api.ArtworkEntry
import com.skywing.api.ArtworkPicture
import com.skywing.api.CoverChoice
import com.skywing.client.skywing.PendingChoice
import java.io.File

/** What an attached library shows in one slot of a target (D-106). */
sealed interface SlotAnswer {
    /** The app's own stores answer, as when the library is not attached. */
    data object UseLocal : SlotAnswer

    /** Nothing: what today's code gives when it has nothing for the slot. */
    data object Empty : SlotAnswer

    /** A picture on the device, its 3:4 twin if any, whether it moves, and a provider's title if any. */
    data class Picture(val file: File, val tall: File?, val moving: Boolean, val title: String?) : SlotAnswer

    /** A cover mode chosen by hand with no picture of its own (the folder's collage, no cover, ...). */
    data class Mode(val mode: ArtworkMode) : SlotAnswer
}

/**
 * The rule for one slot (D-106): a choice of this device's not yet settled by the feed ([waiting]) first; then the
 * app's own stores for a target the server does not know, and before the artwork import is done; then the server's
 * slot is final: its downloaded picture, a hand [mode] with no picture, or nothing. An [automatic] thumbnail the server
 * lacks, or has not copied here yet, falls back to the device's own.
 */
fun answerFor(
    waiting: SlotAnswer?,
    known: Boolean,
    importDone: Boolean,
    slot: ArtworkPicture?,
    file: File?,
    automatic: Boolean,
    mode: ArtworkMode? = null,
): SlotAnswer = when {
    waiting != null -> waiting
    !known || !importDone -> SlotAnswer.UseLocal
    slot == null -> when {
        mode != null -> SlotAnswer.Mode(mode)
        automatic -> SlotAnswer.UseLocal
        else -> SlotAnswer.Empty
    }
    file != null -> SlotAnswer.Picture(file, null, slot.moving, slot.title)
    automatic -> SlotAnswer.UseLocal
    else -> SlotAnswer.Empty
}

/** The app's mode for a cover mode on the wire; null for one that comes with its own picture (`custom`, `portrait`). */
fun artworkModeOf(wire: String?): ArtworkMode? = when (wire) {
    "existing" -> ArtworkMode.EXISTING
    "autoFrame" -> ArtworkMode.FRAME
    "firstFrame" -> ArtworkMode.FIRST_FRAME
    "collage" -> ArtworkMode.COLLAGE
    "none" -> ArtworkMode.NONE
    else -> null
}

/**
 * A waiting cover choice as it shows: its own pictures (a moving one first), a mode, or nothing for `reset` (back to the
 * automatic pictures). Null when it has nothing to show yet (a provider candidate the server fetches itself).
 */
fun waitingCover(choice: CoverChoice?, wide: File?, tall: File?, moving: File?): SlotAnswer? = when {
    moving != null -> SlotAnswer.Picture(moving, tall, true, null)
    wide != null -> SlotAnswer.Picture(wide, tall, false, null)
    choice == null -> null
    choice.mode == "reset" -> SlotAnswer.Empty
    else -> artworkModeOf(choice.mode)?.let { SlotAnswer.Mode(it) }
}

/** A waiting frame choice as it shows: the chosen frame, or nothing for a reset. */
fun waitingFrame(frame: File?): SlotAnswer = frame?.let { SlotAnswer.Picture(it, null, false, null) } ?: SlotAnswer.Empty

/**
 * Whether the feed has settled a choice this device made (D-106), so it no longer shows over the server's entry: never
 * while it waits to be sent; once sent, when the owner is gone, when the server holds a newer choice of the slot (or,
 * for a frame, none), or when it holds this one and its picture is on the device ([downloadedVersion]).
 */
fun choiceSettled(row: PendingChoiceEntity, entry: ArtworkEntry?, downloadedVersion: Long?): Boolean {
    if (!row.sent) return false
    entry ?: return true
    val picture = if (row.slot == PendingChoice.FRAME) entry.frame else entry.cover
    val at = if (row.slot == PendingChoice.FRAME) picture?.choiceUpdatedAt else entry.coverUpdatedAt
    return when {
        at == null -> true
        at > row.updatedAt -> true
        at < row.updatedAt -> false
        picture == null -> true
        else -> downloadedVersion == picture.version
    }
}
