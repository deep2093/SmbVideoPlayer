package com.deepak.videolibrary.server

import com.deepak.videolibrary.player.Growth
import com.deepak.videolibrary.player.LineMeter
import com.skywing.client.connect.Address
import com.skywing.client.skywing.DeviceVideo
import com.skywing.client.skywing.PlaybackOption
import com.skywing.client.skywing.PlaybackOptions
import com.skywing.client.skywing.chooseQuality
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

/** One step of the play below. */
private const val STEP = 0.1

/** The server's pieces, and the longest its first one took on the NAS (D-146). */
private const val PIECE = 6.0
private const val FIRST_PIECE_AFTER = 7.0

/** What is on its way of the film when a copy is asked for on a slow line, and what the copy needs to open (spike S10). */
private const val ON_ITS_WAY_MBIT = 14.0
private const val TO_OPEN_MBIT = 2.4

/**
 * Auto on made-up lines (Phase 5D, D-168): its rules with its own measuring, against a small model of a player that keeps
 * 30 to 45 s loaded and of a server that sends 6 s pieces. The film needs 14 Mbit/s; the copies 8.16 and 4.16.
 */
class AutoOnALineTest {
    private fun option(quality: String, bitrate: Long) =
        PlaybackOption(quality, "https://server.test/$quality".toHttpUrl(), "h264", null, null, "none", bitrate)

    private val original = option("original", 14_000_000)
    private val p1080 = option("1080p", 8_160_000)
    private val p720 = option("720p", 4_160_000)

    private inner class Play(private val lineMbit: (Double) -> Double) {
        private val meter = LineMeter { (now * 1e9).toLong() }
        private val growth = Growth()
        private val rules = AutoRules(listOf(original, p1080, p720), original) {
            chooseQuality(PlaybackOptions(original, listOf(p1080, p720), null), Address.OUTSIDE, it, DeviceVideo(true, true, true)).option
        }
        val changes = ArrayList<Pair<Int, String>>()
        var stops = 0

        private var now = 0.0
        private var shown = 0.0
        private var loadedTo = 0.0
        private var transfer = meter.Transfer()
        private var standing = true
        private var loading = true

        /** The copy being loaded: each piece is a request of its own; from where its pieces are made, and since when. */
        private var pieceUnderWay = -1
        private var pieceFrom = 0
        private var madeSince = -1_000.0

        /** The size being prepared: what must come in before the list of its pieces, where it would go on, and when the server answers. */
        private inner class Coming(val to: PlaybackOption, var listMbit: Double, var held: Boolean) {
            var at = 0.0
            var answers = if (to === original) now + 1 else Double.MAX_VALUE
            var missingMbit = if (to === original) 0.0 else TO_OPEN_MBIT
        }
        private var coming: Coming? = null

        private fun mbit(option: PlaybackOption) = option.bitrate!! / 1_000_000.0

        fun on(seconds: Int): Play {
            var look = 1.0
            while (now < seconds) {
                load()
                arrive()
                show()
                now += STEP
                if (now >= look) { look += 1.0; look() }
            }
            return this
        }

        private fun load() {
            val left = loadedTo - shown
            loading = if (left < 30) true else if (left >= 45) false else loading
            if (!loading || coming?.held == true) return
            if (rules.inUse !== original) {
                val piece = floor(loadedTo / PIECE + 1e-6).toInt()
                if (now < madeSince + FIRST_PIECE_AFTER + (piece - pieceFrom) * PIECE / 2.1) return
                if (piece != pieceUnderWay) transfer = meter.Transfer()
                pieceUnderWay = piece
            }
            val came = lineMbit(now) * STEP
            loadedTo += came / mbit(rules.inUse)
            transfer.read((came * 125_000).toInt(), (now * 1e9).toLong(), ((now + STEP) * 1e9).toLong())
        }

        private fun arrive() {
            val change = coming ?: return
            if (change.answers == Double.MAX_VALUE) {
                change.listMbit -= lineMbit(now) * STEP
                if (change.listMbit > 0) return
                // From here on nothing more is needed of the old stream, and its download ends.
                change.at = floor(loadedTo / PIECE + 1e-6) * PIECE
                change.answers = now + FIRST_PIECE_AFTER
                change.held = true
            }
            if (now < change.answers) return
            change.missingMbit -= lineMbit(now) * STEP
            if (change.missingMbit > 0) return
            val at = if (change.to === original) floor(loadedTo / 5) * 5 else change.at
            coming = null
            if (at < shown + 1) {
                if (change.to === original) return rules.refused(look())
                stops++
                standing = true
            }
            if (change.to !== original) { pieceFrom = (change.at / PIECE).toInt(); madeSince = change.answers - FIRST_PIECE_AFTER }
            loadedTo = at
            transfer = meter.Transfer()
            rules.changed(change.to, (now * 1_000).toLong())
        }

        private fun show() {
            val left = loadedTo - shown
            if (standing) { if (left >= 1.5) standing = false } else if (left <= STEP) { standing = true; stops++ } else shown += STEP
        }

        private fun look(): Long {
            val at = (now * 1_000).toLong()
            val gain = growth.look(at, (loadedTo * 1_000).toLong(), loading && coming == null, 1f)
            if (growth.stoodStill) meter.forget()
            if (coming != null) return at
            val left = ((loadedTo - shown) * 1_000).toLong()
            val to = rules.look(AutoLook(at, left, gain, meter.bps, 3_600_000 - (loadedTo * 1_000).toLong(), 1f, playing = true, subtitles = false)) ?: return at
            changes += now.toInt() to to.quality
            val held = rules.inUse !== original && to !== original
            coming = Coming(to, if (held) 0.0 else ON_ITS_WAY_MBIT, held)
            return at
        }
    }

    /** ([from] second, Mbit/s), one after the other. */
    private fun line(vararg parts: Pair<Int, Double>): (Double) -> Double = { t -> parts.last { t >= it.first }.second }

    @Test fun aLineThatFallsCostsOneChangeAndNoStop() {
        for ((mbit, size) in listOf(6.0 to "720p", 5.0 to "720p", 12.5 to "1080p")) {
            val play = Play(line(0 to 30.0, 120 to mbit)).on(1_200)
            assertEquals("$mbit Mbit/s: ${play.changes}", listOf(size), play.changes.map { it.second })
            assertEquals("$mbit Mbit/s", 0, play.stops)
        }
    }

    @Test fun itComesBackUp() {
        val play = Play(line(0 to 30.0, 120 to 6.0, 420 to 30.0)).on(1_200)
        assertEquals("${play.changes}", listOf("720p", "original"), play.changes.map { it.second })
        assertTrue("within three minutes of the line's return: ${play.changes}", play.changes.last().first in 420..600)
        assertEquals(0, play.stops)
    }

    @Test fun itDoesNotSwing() {
        val play = Play { t -> if ((t / 60).toInt() % 2 == 0) 30.0 else 6.0 }.on(1_200)
        assertTrue("${play.changes}", play.changes.size <= 2)
        assertEquals(0, play.stops)
    }

    @Test fun aTunnelChangesNothing() {
        for (seconds in listOf(15, 40)) {
            val play = Play(line(0 to 30.0, 120 to 0.0, 120 + seconds to 30.0)).on(600)
            assertEquals("$seconds s", emptyList<Pair<Int, String>>(), play.changes)
        }
    }

    @Test fun aLineTooSlowForAnySizeEndsAtTheSmallest() {
        val play = Play(line(0 to 30.0, 120 to 3.0)).on(1_200)
        assertEquals("${play.changes}", listOf("720p"), play.changes.map { it.second })
    }

    @Test fun aGoodLineChangesNothing() = assertEquals(emptyList<Pair<Int, String>>(), Play(line(0 to 30.0)).on(1_800).changes)
}
