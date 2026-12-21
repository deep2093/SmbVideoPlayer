package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi

const val DOLBY_ONLY_TEXT = "This film is Dolby Vision only. This device plays its sound but can't show its picture."
const val NO_PICTURE_TEXT = "This device plays this film's sound but can't show its picture."
const val COPY_INSTEAD_TEXT = "Playing a smaller copy: this device can't show the full film."

/**
 * What to say when a film has video but none this device can show; null when it shows, or before that is known. A picture that
 * is only more than the decoder promises counts as shown: the player tries it.
 */
@OptIn(UnstableApi::class)
fun noPictureText(tracks: Tracks): String? {
    if (!tracks.containsType(C.TRACK_TYPE_VIDEO) || tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true)) return null
    val dolby = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.getTrackFormat(0).sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION }
    return if (dolby) DOLBY_ONLY_TEXT else NO_PICTURE_TEXT
}

/** The films (by path) whose own file showed no picture here, for one visit to the player; kept over a rebuilt player. */
class NoPicture {
    /** Each such film, and whether the person has been told that a copy plays instead. */
    private val films = mutableStateMapOf<String, Boolean>()

    /** What stands in the middle of the picture for as long as the film on screen has none. */
    var text by mutableStateOf<String?>(null)
        private set

    /** The player starts again: what it shows isn't known yet. */
    fun startingAgain() {
        text = null
    }

    fun originalShows(path: String): Boolean = path !in films

    /**
     * The tracks of the film at [path] are known, and [said] is [noPictureText] for them; [copy]: it is the server's smaller
     * copy. True the first time a film's own file shows no picture and a copy [mayAsk] to be looked for: start it again.
     */
    fun heard(path: String, said: String?, copy: Boolean, mayAsk: Boolean): Boolean {
        text = said
        if (said == null || copy || path in films) return false
        films[path] = false
        if (mayAsk) startingAgain()
        return mayAsk
    }

    /** True once for a film that plays as a copy because its own file shows no picture. */
    fun tellOnce(path: String): Boolean = films[path] == false && films.put(path, true) == false
}
