package com.deepak.videolibrary.server

import com.skywing.api.AdminArtworkStatus
import com.skywing.api.ReviewCounts
import com.skywing.client.connect.ApiResult

/** What the admin page says when a server call did not work; null when it did. Never the server's own text. */
fun adminProblem(result: ApiResult<*>): String? = when (result) {
    is ApiResult.Ok -> null
    is ApiResult.Refused -> when (result.code) {
        "wrong_password" -> "Wrong password"
        "password_not_set" -> "Set the admin password on the NAS first."
        "unlock_required" -> "Enter the admin password again."
        else -> "The server said no (${result.code})."
    }
    is ApiResult.BadRequest -> "The server didn't accept that. Check what you typed."
    is ApiResult.TooManyRequests -> "Too many tries. Try again in ${AttachFlow.minutes(result.retryAfterSeconds)} min."
    ApiResult.UnlockRequired -> "Enter the admin password again."
    ApiResult.Unreachable -> "The server didn't answer. Try again."
    ApiResult.DeviceRemoved, ApiResult.Unauthenticated -> "This device was removed from the server."
    else -> "The server had a problem. Try again."
}

/** A one-time pairing code and until when it works. */
fun pairCodeLine(code: String, expiresAt: Long, time: (Long) -> String): String = "Pairing code: $code (works until ${time(expiresAt)})"

// Fingerprint or PIN in place of the typed admin password (Build 2, design 5.2).

const val REMEMBER_TICK = "Use fingerprint or PIN next time"
const val SCREEN_LOCK_LINE = "To unlock with fingerprint or PIN, set a screen lock on this phone."
const val SAVED_NO_LONGER_WORKS = "The saved password no longer works. Type it once again."
const val KEYS_CHANGED_NOTE =
    "Fingerprint or PIN unlock was turned off because this phone's fingerprints or screen lock changed. Type the password once again."
const val NOT_SAVED_NOTE = "Not saved. Tick the box next time to try again."
const val UNLOCK_OFF_AFTER_CHANGE = "Fingerprint or PIN unlock is off. Tick the box next time you type the password."

// The admin page's artwork part and the shared settings while attached (Phase 3B, D-107, D-110).

const val NEEDS_SERVER = "This needs SkyWing Server. Try again when it answers."
const val COPY_SETTINGS_BUTTON = "Use this device's artwork settings"
const val COPY_SETTINGS_CONFIRM = "The server's artwork settings become this device's. Consent and the StashDB address stay as they are."

/** The older films' seek-bar stills, as the server names the choices. */
val STILLS_BACKFILL_CHOICES = listOf("nightly", "allNow")

fun stillsBackfillLabel(value: String): String = if (value == "allNow") "All at once now" else "An hour each night"

fun organizedLabel(organized: Boolean): String = if (organized) "Mark as not organized" else "Mark as organized"

fun runStartedText(queued: Int): String = when (queued) {
    0 -> "Nothing to do now."
    1 -> "1 job queued."
    else -> "$queued jobs queued."
}

fun cacheClearedText(removed: Int): String = "Removed $removed thumbnails and stills. They are made again."

private val JOB_KINDS = linkedMapOf(
    "thumb" to "Thumbnails",
    "sprite" to "Seek-bar stills",
    "phash" to "Video fingerprints",
    "scene" to "Scene matches",
    "movie" to "Movie posters",
    "portrait" to "Portraits",
    "download" to "Picture downloads",
    "folder_scene" to "Folder scene pictures",
    "large" to "Large pictures",
)

private val JOB_STATES = linkedMapOf("pending" to "waiting", "running" to "running", "failed" to "failed", "done" to "done")

/**
 * The admin status's artwork lines: the jobs by kind and state (only kinds and states the app knows, so a line never
 * holds a name), why new pictures wait, and the portrait note.
 */
fun artworkJobLines(status: AdminArtworkStatus): List<String> {
    val lines = status.jobs.filter { it.kind in JOB_KINDS && it.state in JOB_STATES && it.count > 0 }
        .groupBy { it.kind }
        .map { (kind, counts) ->
            JOB_KINDS.getValue(kind) to counts.sortedBy { JOB_STATES.keys.indexOf(it.state) }
                .joinToString(", ") { "${it.count} ${JOB_STATES.getValue(it.state)}" }
        }
        .sortedBy { it.first }
        .map { (kind, counts) -> "$kind: $counts" }
        .toMutableList()
    // A kind or state this version doesn't know is counted, never named (it could be anything).
    val other = status.jobs.filterNot { it.kind in JOB_KINDS && it.state in JOB_STATES }.sumOf { it.count }
    if (other > 0) lines += "Other jobs: $other"
    when (status.paused) {
        "disk" -> lines += "New pictures wait: the data disk is short of room."
        "off" -> lines += "New pictures wait: the artwork settings turn them off."
    }
    status.lastNote?.let { lines += it }
    return lines.ifEmpty { listOf("No artwork jobs are waiting.") }
}

/** The review counts the artwork feed sent last. */
fun reviewCountsText(counts: ReviewCounts): String {
    val parts = listOfNotNull(
        counts.scenes.takeIf { it > 0 }?.let { if (it == 1) "1 scene match" else "$it scene matches" },
        counts.portraits.takeIf { it > 0 }?.let { if (it == 1) "1 performer portrait" else "$it performer portraits" },
        counts.movies.takeIf { it > 0 }?.let { if (it == 1) "1 movie poster" else "$it movie posters" },
    )
    return if (parts.isEmpty()) "Nothing waits for review." else "Waiting for review: " + parts.joinToString(", ")
}

/** Whether the server holds a key for an online look-up: either provider's, as the device's own check (final review M14). */
fun serverHasLookupKey(keys: com.skywing.api.ProviderKeysSaved): Boolean = keys.tpdb || keys.stashdb
