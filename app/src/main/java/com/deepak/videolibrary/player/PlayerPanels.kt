package com.deepak.videolibrary.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.deepak.videolibrary.R
import com.deepak.videolibrary.server.SoundPlace
import com.deepak.videolibrary.server.SoundRow
import com.deepak.videolibrary.server.isEnglish

// Parts of the player that stand on their own. PlayerScreen is one very large function: above 256 registers the dex
// compiler can get it wrong (BigScreensLoadTest), so what needs little of its state belongs here.

/**
 * Audio and subtitles, from the player's menu: the film's own tracks. [smallerCopy]: the server's copy has one sound at a
 * time. Its [sounds] are the server's list then, and [onSound] starts it again with another; without a list (an older server,
 * or a film with one sound) it says that it has the main sound only. [onPlace]: a sound picked in the film's own file.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun PlayerTracks(
    player: Player, smallerCopy: Boolean, sounds: List<SoundRow>, onSound: (Int) -> Unit, onPlace: (SoundPlace) -> Unit,
    onPicked: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier,
) {
    val otherSounds = smallerCopy && sounds.size > 1
    val studioTouch = rememberStudioHaptics()
    var trackGroups by remember(player) { mutableStateOf(player.currentTracks.groups) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                trackGroups = tracks.groups
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    Column(
        modifier
            .widthIn(max = 320.dp)
            .heightIn(max = 340.dp)
            // Cinema Glass: a dark glass panel; every other theme keeps this solid colour.
            .playerGlassPanel(RoundedCornerShape(16.dp), solid = Color(0xF21A1A1E))
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(stringResource(R.string.ui_audio_subtitles_e06b742), color = Color.White, style = MaterialTheme.typography.titleMedium)
        if (smallerCopy) {
            Text(
                if (otherSounds) "Another sound starts the copy again from here. For subtitles, pick Original under Quality."
                else "A smaller copy has the main sound and no subtitles. For the others, pick Original under Quality.",
                color = Color.LightGray, style = MaterialTheme.typography.bodySmall,
            )
        }
        listOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT).forEach { trackType ->
            Text(
                if (trackType == C.TRACK_TYPE_AUDIO) "Audio tracks" else "Subtitles",
                color = Color.LightGray,
                style = MaterialTheme.typography.labelLarge,
            )
            if (trackType == C.TRACK_TYPE_AUDIO && otherSounds) {
                sounds.forEach { sound -> TrackLine(sound.label, sound.selected) { onSound(sound.index) } }
                return@forEach
            }
            val groups = trackGroups.filter { it.type == trackType }
            if (trackType == C.TRACK_TYPE_TEXT) {
                TrackLine(stringResource(R.string.ui_off_e3de5ab), selected = groups.none { it.isSelected }) {
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                    onPicked()
                }
            }
            if (groups.isEmpty()) Text(stringResource(R.string.ui_no_available_tracks_d613c90), color = Color.Gray, style = MaterialTheme.typography.bodySmall)
            groups.withIndex().sortedBy { !isEnglish(it.value.getTrackFormat(0).language) }.forEach { (place, group) ->
                for (index in 0 until group.length) {
                    val supported = group.isTrackSupported(index)
                    val format = group.getTrackFormat(index)
                    val label = trackLabel(format, index)
                    TrackLine(
                        if (supported) label else "$label · unsupported (${format.sampleMimeType ?: "codec"})",
                        selected = supported && group.isTrackSelected(index), supported = supported,
                    ) {
                        if (trackType == C.TRACK_TYPE_AUDIO && !smallerCopy) onPlace(SoundPlace(place, groups.size))
                        player.trackSelectionParameters = player.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(trackType, false)
                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                            .build()
                        onPicked()
                    }
                }
            }
        }
        TextButton(onClick = { studioTouch?.tap(); onClose() }) { Text(stringResource(R.string.ui_close_bbfa773)) }
    }
}

/** One sound or subtitle, or "Off"; a tick marks the one that is on, as in the Quality list. */
@Composable
internal fun TrackLine(
    label: String, selected: Boolean, supported: Boolean = true, color: Color = Color.White, tick: Color = LocalLibraryTheme.current.playbackAccent,
    onClick: () -> Unit,
) {
    val studioTouch = rememberStudioHaptics()
    TextButton(enabled = supported, onClick = { studioTouch?.tap(); onClick() }, modifier = Modifier.semantics { this.selected = selected }) {
        // Material centres a word that is shorter than its button ("Off"): in a row as wide as that it stands under the others.
        Row(Modifier.widthIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, color = if (supported) color else Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = tick, modifier = Modifier.padding(start = 10.dp).size(20.dp))
        }
    }
}

/** Why the film stopped, and Retry. */
@Composable
internal fun PlayerWarning(warning: String, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    val studioTouch = rememberStudioHaptics()
    Row(modifier.playerReadout(Color(0xDD202020), 0.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(warning, color = Color.White, modifier = Modifier.weight(1f))
        TextButton(onClick = { studioTouch?.tap(); onRetry() }) { Text(stringResource(R.string.ui_retry_9f5cd8a)) }
    }
}

/** The tag of the player's note, for tests. */
internal const val PLAYER_NOTE_TAG = "player-note"

/** How long the player's note stays. */
internal const val PLAYER_NOTE_MS = 4_000L

/** The player's note of the moment. Showing one, also the same again, starts its time anew. */
internal class PlayerNoteState {
    /** The note and its number: a note shown again is another one. */
    var shown by mutableStateOf<Pair<Int, String>?>(null)
        private set
    private var count = 0

    val text: String? get() = shown?.second

    fun show(text: String) { shown = ++count to text }

    /** The time of note [number] is over: it goes, unless a newer one has taken its place. */
    fun over(number: Int) { if (shown?.first == number) shown = null }
}

/**
 * What the player's screen keeps about "60" and the film that plays, in one place: the note of the moment, what is
 * known of each film by its own track list, and the film that has told its picture last.
 */
internal class SixtyOnScreen {
    val note = PlayerNoteState()
    val films = com.deepak.videolibrary.player.FilmPictures()
    /** The moments in which heat may raise the size again, and whether this film has had its note about warmth. */
    val heat = com.deepak.videolibrary.player.HeatMoments()

    /** The sizes that were too much for this device ([of]). */
    lateinit var sizes: com.deepak.videolibrary.player.KeptSizes

    /** The points of the size that was too much for the device as warm as it is now; 0 when none is kept. */
    fun failedPixels(hdr: Boolean): Long =
        if (com.deepak.videolibrary.player.NativeSvpTuning.rememberFailed) sizes.failed(hdr, heat.warm) else 0L

    /** The film whose own track list has told its picture last, and its kind. */
    private var told by mutableStateOf<Pair<String, com.deepak.videolibrary.player.NoSixty?>?>(null)

    /**
     * [film]'s kind for the choice whether it goes through "60": by the picture that plays ([hdrPicture]), or by
     * the film when it is known as HDR and a smaller copy of it plays. Null for a film that can go through.
     */
    fun kind(film: String, hdrPicture: Boolean): com.deepak.videolibrary.player.NoSixty? =
        if (hdrPicture) com.deepak.videolibrary.player.NoSixty.HDR else told?.takeIf { it.first == film }?.second

    /** The film that did not tell its kind within its wait: the screen is asked for it all the same. */
    private var waitedFor by mutableStateOf<String?>(null)

    /**
     * Whether the screen is asked for 60 now, for a film that is one for "60" ([wants]): only once the film has told
     * its kind by its own track list, now or at an earlier opening. A film opens before it has told it, and an HDR
     * film would else be asked for and the ask taken back a moment later. The track list comes before the first
     * picture; a film that never tells is asked for after [SCREEN_WAIT_MS]. Only the ask waits, not the smoothing.
     */
    fun asksScreen(wants: Boolean, film: String): Boolean {
        this.wants = wants
        return wants && (told?.first == film || films.known(film) || waitedFor == film)
    }

    /**
     * The film that was asked about last is one for "60", whether its ask of the screen waits or not: such a film
     * does not ask the screen for anything by itself.
     */
    var wants = false
        private set

    /** [film]'s wait for its kind is over. */
    fun waited(film: String) { waitedFor = film }

    /** [film]'s track list came ([com.deepak.videolibrary.player.FilmPictures.tracks]); its note is shown if one is due. */
    fun tracks(film: String, own: com.deepak.videolibrary.player.FilmPictures.Track?, noPicture: Boolean, sixtyOn: Boolean, floating: Boolean) {
        val say = films.tracks(film, own, noPicture, sixtyOn, floating)
        if (films.known(film)) told = film to films.kind(film)
        say?.let(note::show)
    }

    companion object {
        /** For a player that opens on this device, with the sizes that were too much for it. */
        fun of(context: android.content.Context) =
            SixtyOnScreen().also { it.sizes = com.deepak.videolibrary.player.KeptSizes.of(context) }
    }
}

/** Whether the player is in the small floating window now. */
@Composable
private fun inFloatingWindow(): Boolean {
    var context = androidx.compose.ui.platform.LocalContext.current
    while (context is android.content.ContextWrapper && context !is com.deepak.videolibrary.MainActivity) context = context.baseContext
    return (context as? com.deepak.videolibrary.MainActivity)?.playbackInPip == true
}

/** How long the screen's ask for 60 waits for a film to tell its kind. */
internal const val SCREEN_WAIT_MS = 2_000L

/**
 * What the player's screen shows and times for "60": its note, and for [film] the wait for its kind before the screen
 * is asked for 60 ([SixtyOnScreen.asksScreen]). Put last on the player's screen, as the note has to lie over everything.
 */
@Composable
internal fun SixtyHost(sixty: SixtyOnScreen, film: String) {
    LaunchedEffect(film) {
        kotlinx.coroutines.delay(SCREEN_WAIT_MS)
        sixty.waited(film)
    }
    PlayerNoteHost(sixty.note)
}

/**
 * Shows [state]'s note for [PLAYER_NOTE_MS] and then takes it away. The small floating window ([floating]) shows none.
 * Put last on the player's screen, so that it lies over the picture and over the buttons.
 */
@Composable
internal fun PlayerNoteHost(state: PlayerNoteState, floating: Boolean = inFloatingWindow(), insets: WindowInsets = WindowInsets.safeDrawing) {
    val shown = state.shown ?: return
    LaunchedEffect(shown) {
        kotlinx.coroutines.delay(PLAYER_NOTE_MS)
        state.over(shown.first)
    }
    // A note shown again is a new one on the screen too, so that a screen reader says it again.
    if (!floating) androidx.compose.runtime.key(shown.first) { PlayerNoteLayer(shown.second, insets) }
}

/**
 * A short note of the player's own over the picture, in the look of its other readouts. It takes as many lines as
 * it needs and is never cut: it lies inside what [insets] leave (clear of a camera hole and the screen's round
 * corners), and a screen too narrow for one line gets two or three. Its place is between the player's controls
 * ([NotePlace]): under the top bar, else just above the timeline, as [places] tells where those lie. TalkBack reads
 * it out when it comes. It takes no taps: what lies under it stays in reach.
 */
@Composable
internal fun PlayerNoteLayer(text: String, insets: WindowInsets = WindowInsets.safeDrawing, places: PlayerControlPlaces = PlayerControlPlaces.shared) {
    NoteBetweenControls(insets, places) {
        Text(
            text, color = Color.White, textAlign = TextAlign.Center,
            // What a screen reader and a test take for the note is its whole box, not only its words.
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag(PLAYER_NOTE_TAG)
                .widthIn(max = 420.dp).playerReadout(Color(0xE6101010), 12.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/** What stands in the middle for as long as the film has no picture this device can show; [text] null: nothing. */
@Composable
internal fun NoPictureNote(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    Text(
        text, color = Color.White, textAlign = TextAlign.Center,
        modifier = modifier.offset(y = (-96).dp).widthIn(max = 420.dp).playerReadout(Color(0xCC101010), 12.dp).padding(12.dp),
    )
}

/** "English · AC-3 · 5.1" style name for an audio or subtitle track, so tracks can be told apart. */
private fun trackLabel(format: androidx.media3.common.Format, index: Int): String {
    val language = format.language?.takeIf { it != "und" }?.let { java.util.Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }
    val codec = when (format.sampleMimeType) {
        "audio/ac3" -> "AC-3"; "audio/eac3" -> "E-AC-3"; "audio/eac3-joc" -> "Dolby Atmos"
        "audio/true-hd" -> "TrueHD"; "audio/vnd.dts" -> "DTS"; "audio/vnd.dts.hd" -> "DTS-HD"
        "audio/mp4a-latm" -> "AAC"; "audio/mpeg" -> "MP3"; "audio/opus" -> "Opus"; "audio/flac" -> "FLAC"
        else -> null
    }
    val channels = when (format.channelCount) {
        androidx.media3.common.Format.NO_VALUE, 0 -> null
        1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "${format.channelCount} ch"
    }
    val parts = listOfNotNull(format.label?.takeIf { it != language }, language, codec, channels.takeIf { codec != null || language != null })
    return parts.joinToString(" · ").ifBlank { "Track ${index + 1}" }
}
