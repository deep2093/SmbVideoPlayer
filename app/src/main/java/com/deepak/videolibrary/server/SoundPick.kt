package com.deepak.videolibrary.server

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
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

@OptIn(UnstableApi::class)
private fun Tracks.subtitles(): List<Tracks.Group> = groups.filter { it.type == C.TRACK_TYPE_TEXT }

/** The subtitle on the screen, by its place among the file's; place -1 when none is on. Null for a file (or a copy) without any. */
@OptIn(UnstableApi::class)
fun subtitleOnScreen(tracks: Tracks): SoundPlace? =
    tracks.subtitles().takeIf { it.isNotEmpty() }?.let { all -> SoundPlace(all.indexOfFirst { it.isSelected }, all.size) }

/**
 * What somebody tapped under "Subtitles": the place of that one, or -1 for "Off". Null when nobody did, and one may be on all the same,
 * as the film's file asks for it (D-209). The player keeps a tap while a copy plays, too, which has no subtitles.
 */
@OptIn(UnstableApi::class)
fun Player.pickedSubtitle(): SoundPlace? {
    val all = currentTracks.subtitles()
    val choice = trackSelectionParameters
    val pick = choice.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_TEXT }
    // As the list says it, or as it was handed over ([withSubtitle]).
    val isOff = C.TRACK_TYPE_TEXT in choice.disabledTrackTypes || pick?.trackIndices?.isEmpty() == true
    val place = if (isOff) -1 else all.indexOfFirst { it.mediaTrackGroup == pick?.mediaTrackGroup }
    return SoundPlace(place, all.size).takeIf { isOff || place >= 0 }
}

/** Somebody tapped a subtitle of the film, and not "Off": known also while the player opens the film again, when it doesn't know the film's tracks. */
@OptIn(UnstableApi::class)
private fun Player.hasATappedSubtitle(): Boolean {
    val choice = trackSelectionParameters
    return C.TRACK_TYPE_TEXT !in choice.disabledTrackTypes && choice.overrides.values.any { it.type == C.TRACK_TYPE_TEXT && it.trackIndices.isNotEmpty() }
}

/** The sound of each film (by path), picked or last heard, for one visit to the player; kept over a rebuilt player (D-160). */
class SoundPicks {
    /** Read off the main thread too, when a copy is chosen. */
    private val places = ConcurrentHashMap<String, SoundPlace>()

    /** The subtitle, or "Off", that was tapped when another player took over. */
    private val subtitles = ConcurrentHashMap<String, SoundPlace>()

    /** The films that had such a subtitle on the screen, until the next player has taken it up. */
    private val full = ConcurrentHashMap.newKeySet<String>()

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

    /** Another player takes over: the sound as in [keep], and the subtitle that was tapped. One that the file turns on comes by itself. */
    fun handOver(path: String, stream: PlannedStream?, player: Player) {
        keep(path, stream, player.currentTracks)
        val pick = player.pickedSubtitle()
        if (pick != null) subtitles[path] = pick
        // A player that hasn't opened the film says nothing about it.
        if (!player.currentTracks.isEmpty) if ((pick?.place ?: -1) >= 0) full += path else full -= path
    }

    /**
     * The film at [path] is opened again, in a new player or in [player], which had it on the screen. On Auto it keeps its full size when a
     * subtitle was on that somebody tapped (D-209).
     */
    fun staysFull(path: String, player: Player? = null) = path in full || player?.hasATappedSubtitle() == true

    /** The film at [path] plays its own file. A subtitle handed over is taken up once: what is tapped after that counts. */
    fun takeUp(path: String, player: Player) {
        player.keepSound(places[path])
        if (subtitleOnScreen(player.currentTracks) == null) return
        full -= path
        subtitles.remove(path)?.let(player::keepSubtitle)
    }

    /** The subtitle handed over and not taken up yet, as a copy has none. */
    fun subtitleOf(path: String): SoundPlace? = subtitles[path]
}

/**
 * For a film that goes on in its own file while it plays (Phase 5D): does it go on as it was? This device must show its picture
 * and play the sound at [sound]; without a place (an older server names no sounds) the file may have one at most. Then that
 * sound is chosen before any other is heard, and [subtitle], when one was handed over; else it is as when the film is opened
 * (D-209). Made on the main thread, asked on the playback thread.
 */
@OptIn(UnstableApi::class)
fun ExoPlayer.goesOnInItsFile(sound: SoundPlace?, subtitle: SoundPlace?): (TrackGroupArray) -> Boolean {
    fun of(type: Int) = (0 until rendererCount).filter { getRendererType(it) == type }.map { getRenderer(it).capabilities }
    val forPictures = of(C.TRACK_TYPE_VIDEO)
    val forSounds = of(C.TRACK_TYPE_AUDIO)
    val main = Handler(applicationLooper)
    /** [atALimit]: also what may be more than the device can do; at home the film would be tried too. */
    fun List<RendererCapabilities>.play(track: TrackGroup, atALimit: Boolean) =
        any { runCatching { RendererCapabilities.isFormatSupported(it.supportsFormat(track.getFormat(0)), atALimit) }.getOrDefault(false) }
    return { groups ->
        val tracks = (0 until groups.length).map { groups[it] }
        val pictures = tracks.filter { it.type == C.TRACK_TYPE_VIDEO }
        val sounds = tracks.filter { it.type == C.TRACK_TYPE_AUDIO }
        val same = if (sound == null) sounds.singleOrNull() else sounds.getOrNull(sound.place)?.takeIf { sounds.size == sound.of }
        val isHeard = if (same == null) sound == null && sounds.isEmpty() else forSounds.play(same, atALimit = false)
        val goesOn = isHeard && (pictures.isEmpty() || pictures.any { forPictures.play(it, atALimit = true) })
        if (goesOn) {
            main.post {
                var choice = trackSelectionParameters
                if (subtitle != null) choice = choice.withSubtitle(tracks.filter { it.type == C.TRACK_TYPE_TEXT }, subtitle)
                if (same != null) choice = choice.buildUpon().setOverrideForType(TrackSelectionOverride(same, 0)).build()
                trackSelectionParameters = choice
            }
        }
        goesOn
    }
}

/** The one at [pick] of a file's subtitles is on, else none. A choice without a track holds for this file only: the next film shows its own. */
@OptIn(UnstableApi::class)
private fun TrackSelectionParameters.withSubtitle(all: List<TrackGroup>, pick: SoundPlace): TrackSelectionParameters {
    val first = all.firstOrNull() ?: return this
    val on = pick.takeIf { it.of == all.size }?.let { all.getOrNull(it.place) }
    return buildUpon().setOverrideForType(if (on == null) TrackSelectionOverride(first, emptyList()) else TrackSelectionOverride(on, 0)).build()
}

/** Goes on with the subtitle at [pick] of the film's own file, or with none. */
@OptIn(UnstableApi::class)
fun Player.keepSubtitle(pick: SoundPlace) {
    trackSelectionParameters = trackSelectionParameters.withSubtitle(currentTracks.subtitles().map { it.mediaTrackGroup }, pick)
}

/** Goes on with the sound at [pick] in the film's own file, when it is there and this device can play it. */
@OptIn(UnstableApi::class)
fun Player.keepSound(pick: SoundPlace?) {
    val sounds = currentTracks.sounds()
    val group = sounds.getOrNull(pick?.takeIf { it.of == sounds.size }?.place ?: return) ?: return
    if (group.isSelected || !group.isTrackSupported(0)) return
    trackSelectionParameters = trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
}
