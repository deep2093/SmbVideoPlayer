package com.deepak.videolibrary

import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.VLC_OPTIONS
import com.deepak.videolibrary.ui.vlcTrackOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import java.io.File

/** The player for .wmv films: English to start with, and first in its list (the owner, 2026-12-22). */
class VlcSoundTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** The clip's sounds are French, English and German. */
    @Test fun aFilmStartsInEnglish() {
        val clip = File(instrumentation.targetContext.cacheDir, "three-sounds.wmv")
        instrumentation.context.assets.open("sounds/Sample-three-sounds.wmv").use { from -> clip.outputStream().use { from.copyTo(it) } }
        val vlc = LibVLC(instrumentation.targetContext, ArrayList(VLC_OPTIONS))
        val player = MediaPlayer(vlc)
        try {
            Media(vlc, clip.path).apply { player.media = this; release() }
            player.play()
            val end = System.currentTimeMillis() + 15_000
            while ((player.audioTracks?.size ?: 0) < 3 || player.audioTrack < 0) {
                check(System.currentTimeMillis() < end) { "No sounds: ${player.audioTracks?.map { it.name }}" }
                Thread.sleep(50)
            }
            val names = player.audioTracks.map { it.id to it.name }
            assertTrue("$names, on ${player.audioTrack}", names.first { it.first == player.audioTrack }.second.contains("English"))
        } finally {
            player.release()
            vlc.release()
            clip.delete()
        }
    }

    @Test fun englishIsFirstInTheList() = assertEquals(
        listOf(-1, 2, 5, 1, 3),
        listOf(-1 to "Disable", 1 to "Track 1 - [French]", 2 to "Track 2 - [English]", 3 to "Track 3 - [German]", 5 to "Commentary - [English]")
            .sortedBy { (id, name) -> vlcTrackOrder(id, name) }.map { it.first },
    )
}
