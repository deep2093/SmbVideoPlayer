package com.deepak.videolibrary.server

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.skywing.api.PlaybackSound
import com.skywing.client.skywing.PlaybackOption
import com.skywing.client.skywing.PlaybackOptions
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Locale

/** The sounds of a film while its smaller copy plays (Phase 5C, D-160). */
@androidx.annotation.OptIn(UnstableApi::class)
class SoundPickTest {
    private val before = Locale.getDefault()

    @Before fun english() = Locale.setDefault(Locale.ENGLISH)

    @After fun asItWas() = Locale.setDefault(before)

    private fun labels(vararg sounds: PlaybackSound) = soundRows(sounds.toList(), playing = null).map { it.label }

    @Test fun rowsSayLanguageCodecAndTitle() = assertEquals(
        listOf("English · AC-3 · Commentary", "English · AAC", "French · E-AC-3", "German · TrueHD", "Hindi · DTS", "Japanese · PCM", "WMAV2 · Extra"),
        labels(
            PlaybackSound(1, "ac3", "eng", "Commentary"), PlaybackSound(2, "eac3", "fre"), PlaybackSound(3, "truehd", "ger"),
            PlaybackSound(4, "dts", "hin"), PlaybackSound(5, "pcm_s24le", "ja"), PlaybackSound(6, "aac", "en-US", "English"),
            PlaybackSound(7, "wmav2", "und", "Extra"),
        ),
    )

    @Test fun rowsAreNeverAlike() {
        val sounds = List(10) { PlaybackSound(it + 1, "aac", if (it in 2..5) null else "eng") }
        val labels = soundRows(sounds, playing = null).map { it.label }
        assertEquals(10, labels.toSet().size)
        assertEquals("English · AAC", labels[0])
        assertEquals("English · AAC (2)", labels[1])
        assertEquals("English · AAC (10)", labels[5])
        assertEquals("numbered as in the file", "Track 3 · AAC", labels[6])
        assertEquals("nothing known", listOf("Track 1"), labels(PlaybackSound(1)))
    }

    /** English stands at the top, whatever the file's order (the owner, 2026-12-22); the rest keep theirs. */
    @Test fun englishIsFirstAndThePlayingOneIsMarked() {
        val rows = soundRows(listOf(PlaybackSound(1, "ac3", "hin"), PlaybackSound(2, "ac3", "fre"), PlaybackSound(3, "ac3", "eng")), playing = 3)
        assertEquals(listOf(3 to true, 1 to false, 2 to false), rows.map { it.index to it.selected })
    }

    private val sounds = listOf(PlaybackSound(1, "ac3", "eng"), PlaybackSound(2, "truehd", "eng"), PlaybackSound(4, "aac", "fre"))
    private val option = PlaybackOption("720p", "https://server.test/720p".toHttpUrl(), "h264", 1280, 720, "none", 4_000_000)

    /** [sound]'s copy on screen; null: the film's own file. */
    private fun stream(sound: Int?) = PlannedStream(
        if (sound == null) StreamPlan.Original else StreamPlan.Converted(option.url, "720p", sound),
        PlaybackOptions(option, listOf(option), null, sounds), null, null,
    )

    private fun tracks(place: Int, of: Int = 3) = Tracks(List(of) {
        Tracks.Group(TrackGroup(Format.Builder().setId(it).setSampleMimeType("audio/ac3").build()), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(it == place))
    })

    /** Of two English sounds the full film may take the second and a copy the first: what was heard goes on, both ways. */
    @Test fun whatIsHeardGoesAlong() {
        val picks = SoundPicks()
        assertNull(picks["a"])
        picks.keep("a", stream(sound = 1), Tracks.EMPTY)
        assertEquals(SoundPlace(0, of = 3), picks["a"])
        picks.keep("a", stream(sound = null), tracks(place = 1))
        assertEquals("the film's own file", SoundPlace(1, of = 3), picks["a"])
        picks.keep("a", null, Tracks.EMPTY)
        assertEquals("nothing plays yet", SoundPlace(1, of = 3), picks["a"])
        assertNull("another film", picks["b"])
    }

    /** The copy on screen is left for the sound just picked. */
    @Test fun aPickInACopyWins() {
        val picks = SoundPicks()
        picks["a"] = SoundPlace(2, of = 3)
        picks.keep("a", stream(sound = 1), Tracks.EMPTY)
        assertEquals(SoundPlace(2, of = 3), picks["a"])
    }

    /** The server numbers all of a file's streams, the player only the sounds: the place in the list is what both know. */
    @Test fun aPlaceIsTheServersNumber() {
        val sounds = listOf(PlaybackSound(1), PlaybackSound(2), PlaybackSound(5))
        assertEquals(SoundPlace(2, of = 3), sounds.placeOf(5))
        assertEquals(5, sounds.numberAt(SoundPlace(2, of = 3)))
        assertNull(sounds.placeOf(4))
        assertNull(sounds.numberAt(null))
        assertNull("the player found another number of sounds", sounds.numberAt(SoundPlace(1, of = 2)))
        assertNull("an older server", emptyList<PlaybackSound>().numberAt(SoundPlace(0, of = 1)))
    }
}
