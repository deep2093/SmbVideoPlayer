package com.deepak.videolibrary.server

import android.content.SharedPreferences
import com.skywing.client.connect.Address
import com.skywing.client.skywing.ChoiceReason

/** Above this average bit rate a film streamed from outside home may pause to buffer (D-084). */
const val AWAY_NOTE_BITS_PER_SECOND = 20_000_000L
private const val AWAY_NOTES_KEPT = 500
private const val AWAY_NOTES_KEY = "awayNoteShown"

/** What the player says then. The film plays at full size because it has no smaller copy, or because that was picked. */
const val AWAY_NOTE_TEXT = "This video may pause away from home: it plays at full size"

/** Not when the link was measured and has room for the film ([reason]). */
fun mayPauseAway(sizeBytes: Long, durationMs: Long?, via: Address, reason: ChoiceReason? = null): Boolean {
    if (via != Address.OUTSIDE || durationMs == null || durationMs <= 0 || reason == ChoiceReason.FITS) return false
    return sizeBytes * 8_000 / durationMs > AWAY_NOTE_BITS_PER_SECOND
}

/** The ids to keep after showing the note for [serverId], or null when it was shown before. Oldest first. */
fun awayNoteKept(kept: List<String>, serverId: String, limit: Int = AWAY_NOTES_KEPT): List<String>? =
    if (serverId in kept) null else (kept + serverId).takeLast(limit)

/** Remembers which films already showed the away note, so each shows it once. */
class AwayNoteStore(private val prefs: SharedPreferences) {
    @Synchronized
    fun shouldShow(serverId: String): Boolean {
        val kept = prefs.getString(AWAY_NOTES_KEY, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
        val next = awayNoteKept(kept, serverId) ?: return false
        prefs.edit().putString(AWAY_NOTES_KEY, next.joinToString("\n")).apply()
        return true
    }
}
