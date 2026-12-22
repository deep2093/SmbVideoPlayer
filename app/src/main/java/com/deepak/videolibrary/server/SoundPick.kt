package com.deepak.videolibrary.server

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.source.TrackGroupArray
import com.skywing.api.PlaybackSound
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * One of a film's sounds, by its place among [of] of them. The server numbers a file's sounds among all its streams, the
 * player only among the sounds; both keep the file's order. Another number of sounds is another list, and matches nothing.
 */
data class SoundPlace(val place: Int, val of: Int)

/** One line under "Audio tracks" while a smaller copy plays; [index] is the server's number of the sound. */
data class SoundRow(val label: String, val index: Int, val selected: Boolean)

private val CODECS = mapOf(
    "ac3" to "AC-3", "eac3" to "E-AC-3", "truehd" to "TrueHD", "dts" to "DTS", "aac" to "AAC", "mp3" to "MP3",
    "opus" to "Opus", "flac" to "FLAC", "vorbis" to "Vorbis",
)

/** English stands first in every list of languages, whatever the file's order (the owner, 2026-12-22). */
fun isEnglish(language: String?): Boolean = language?.lowercase(Locale.ROOT)?.substringBefore('-') in setOf("en", "eng")

/** "English · AC-3 · Commentary", English first; a second row with the same words gets its number in the file. */
fun soundRows(sounds: List<PlaybackSound>, playing: Int?): List<SoundRow> {
    val used = HashSet<String>()
    return sounds.mapIndexed { place, sound ->
        val language = languageName(sound.language)
        val title = sound.title?.trim()?.takeIf { it.isNotEmpty() && it != language }
        val codec = sound.codec?.let { if (it.startsWith("pcm_")) "PCM" else CODECS[it] ?: it.uppercase(Locale.ROOT) }
        val label = listOfNotNull(language ?: "Track ${place + 1}".takeIf { title == null }, codec, title).joinToString(" · ")
        sound to SoundRow(if (used.add(label)) label else "$label (${place + 1})", sound.index, selected = sound.index == playing)
    }.sortedBy { (sound, _) -> !isEnglish(sound.language) }.map { it.second }
}

/** Files name a language with two letters or with three, of which some have two spellings ("ger", "deu"). */
@OptIn(UnstableApi::class)
private fun languageName(code: String?): String? {
    if (code.isNullOrBlank() || code == "und") return null
    val language = Locale.forLanguageTag(Util.normalizeLanguageCode(code)).language
    return Locale(language).displayLanguage.ifBlank { code }
}

/** The server's number of the sound at [pick]; null without a pick, or when the player counted another number of sounds. */
fun List<PlaybackSound>.numberAt(pick: SoundPlace?): Int? = pick?.takeIf { it.of == size }?.let { getOrNull(it.place) }?.index

/** Where the sound the server numbers [index] stands. */
fun List<PlaybackSound>.placeOf(index: Int): SoundPlace? =
    indexOfFirst { it.index == index }.takeIf { it >= 0 }?.let { SoundPlace(it, size) }

@OptIn(UnstableApi::class)
private fun Tracks.sounds(): List<Tracks.Group> = groups.filter { it.type == C.TRACK_TYPE_AUDIO }

/** The sound that plays, of the film's own file; null when none does. */
@OptIn(UnstableApi::class)
fun soundOnScreen(tracks: Tracks): SoundPlace? {
    val sounds = tracks.sounds()
    return sounds.indexOfFirst { it.isSelected }.takeIf { it >= 0 }?.let { SoundPlace(it, sounds.size) }
}

/** The sound of each film (by path), picked or last heard, for one visit to the player; kept over a rebuilt player (D-160). */
class SoundPicks {
    /** Read off the main thread too, when a copy is chosen. */
    private val places = ConcurrentHashMap<String, SoundPlace>()

    operator fun get(path: String): SoundPlace? = places[path]

    operator fun set(path: String, place: SoundPlace) {
        places[path] = place
    }

    /** The player starts again. The film at [path], which plays [stream] now, goes on with the sound that is heard. */
    fun keep(path: String, stream: PlannedStream?, tracks: Tracks) {
        val copy = stream?.plan as? StreamPlan.Converted
        if (copy == null) soundOnScreen(tracks)?.let { places[path] = it }
        // A copy plays the pick already, when there is one.
        else copy.sound?.let { stream.options?.sounds?.placeOf(it) }?.let { places.putIfAbsent(path, it) }
    }
}

/**
 * For a film that goes on in its own file while it plays (Phase 5D): is the sound at [place] there, and can this device play
 * it? Then it is chosen, before any other of the file's sounds is heard. Made on the main thread, asked on the playback thread.
 */
@OptIn(UnstableApi::class)
fun ExoPlayer.keepsSound(place: SoundPlace): (TrackGroupArray) -> Boolean {
    val renderers = (0 until rendererCount).filter { getRendererType(it) == C.TRACK_TYPE_AUDIO }.map { getRenderer(it).capabilities }
    val main = Handler(applicationLooper)
    fun plays(sound: TrackGroup) =
        renderers.any { runCatching { RendererCapabilities.isFormatSupported(it.supportsFormat(sound.getFormat(0)), false) }.getOrDefault(false) }
    return { groups ->
        val sounds = (0 until groups.length).map { groups[it] }.filter { it.type == C.TRACK_TYPE_AUDIO }
        val sound = sounds.getOrNull(place.place)?.takeIf { sounds.size == place.of && plays(it) }
        if (sound != null) main.post { trackSelectionParameters = trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(sound, 0)).build() }
        sound != null
    }
}

/** Goes on with the sound at [pick] in the film's own file, when it is there and this device can play it. */
@OptIn(UnstableApi::class)
fun Player.keepSound(pick: SoundPlace?) {
    val sounds = currentTracks.sounds()
    val group = sounds.getOrNull(pick?.takeIf { it.of == sounds.size }?.place ?: return) ?: return
    if (group.isSelected || !group.isTrackSupported(0)) return
    trackSelectionParameters = trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
}
