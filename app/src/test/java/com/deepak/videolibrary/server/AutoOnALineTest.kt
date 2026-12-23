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

/** What is still on its way of the film when a copy is asked for on a slow line, and what the copy needs to open (spike S10). */
private const val ON_ITS_WAY_MBIT = 14.0
private const val TO_OPEN_MBIT = 2.4

/** The player's memory for a film (96 MiB), what it loads at once, and what the network takes in by itself while the player has enough (16 MiB). */
private const val MEMORY_MBIT = 805.0
private const val SIP_MBIT = 8.4
private const val TAKEN_IN_MBIT = 134.0

/**
 * Auto on made-up lines (Phase 5D, D-168): its rules with its own measuring, against a small model of a player that keeps 30 to
 * 45 s loaded, as far as its memory goes, and of a server that sends 6 s pieces. The film needs 14 Mbit/s; the copies 8.16 and 4.16.
 */
class AutoOnALineTest {
    private fun option(quality: String, bitrate: Long) =
        PlaybackOption(quality, "https://server.test/$quality".toHttpUrl(), "h264", null, null, "none", bitrate)

    private val film = option("original", 14_000_000)
    private val bigFilm = option("original", 40_000_000)
    private val p1080 = option("1080p", 8_160_000)
    private val p720 = option("720p", 4_160_000)

    private inner class Play(private val original: PlaybackOption = film, private val lineMbit: (Double) -> Double) {
        private val meter = LineMeter { (now * 1e9).toLong() }
        private val growth = Growth()
        private val rules = AutoRules(listOf(original, p1080, p720), original) {
            chooseQuality(PlaybackOptions(original, listOf(p1080, p720), null), Address.OUTSIDE, it, DeviceVideo(true, true, true)).option
        }
        val changes = ArrayList<Pair<Int, String>>()
        var stops = 0

        /** The seconds in which nothing comes in of the film's own download, while a new connection has the line for itself. */
        var hangs = -1.0..-1.0

        private var now = 0.0
        private var shown = 0.0
        private var loadedTo = 0.0
        private var transfer = meter.Transfer()
        private var standing = true
        private var loading = true
        private var readyMbit = 0.0

        /** The copy being loaded: each piece is a request of its own; from where its pieces are made, and since when. */
        private var pieceUnderWay = -1
        private var pieceFrom = 0
        private var madeSince = -1_000.0

        /** The size being prepared: what must come in before the list of its pieces, where it would go on, and when the server answers. */
        private inner class Coming(val to: PlaybackOption, var listMbit: Double) {
            /** For a copy the old size's download ends at once. */
            val held = to !== original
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
            loading = if (isFull() || loadedTo - shown >= 45) false else if (loadedTo - shown < 30) true else loading
            if (coming?.held == true) return
            val came = if (rules.inUse === original && now in hangs) 0.0 else lineMbit(now) * STEP
            if (rules.inUse === original) {
                if (!loading || readyMbit >= SIP_MBIT) readyMbit = minOf(TAKEN_IN_MBIT, readyMbit + came)
                if (!loading) return
                if (readyMbit >= SIP_MBIT) return sip()
            } else {
                if (!loading) return
                val piece = floor(loadedTo / PIECE + 1e-6).toInt()
                if (now < madeSince + FIRST_PIECE_AFTER + (piece - pieceFrom) * PIECE / 2.1) return
                if (piece != pieceUnderWay) transfer = meter.Transfer()
                pieceUnderWay = piece
            }
            loadedTo += came / mbit(rules.inUse)
            transfer.read((came * 125_000).toInt(), (now * 1e9).toLong(), ((now + STEP) * 1e9).toLong())
        }

        private fun isFull() = (loadedTo - shown) * mbit(rules.inUse) >= MEMORY_MBIT

        /** What lies ready is read without waiting, until the player has enough. */
        private fun sip() {
            while (readyMbit >= SIP_MBIT && !isFull() && loadedTo - shown < 45) {
                readyMbit -= SIP_MBIT
                loadedTo += SIP_MBIT / mbit(rules.inUse)
                transfer.read((SIP_MBIT * 125_000).toInt(), (now * 1e9).toLong(), (now * 1e9).toLong())
            }
        }

        private fun arrive() {
            val change = coming ?: return
            if (change.answers == Double.MAX_VALUE) {
                change.listMbit -= lineMbit(now) * STEP
                if (change.listMbit > 0) return
                change.at = floor(loadedTo / PIECE + 1e-6) * PIECE
                change.answers = now + FIRST_PIECE_AFTER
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
            readyMbit = 0.0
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
            coming = Coming(to, if (rules.inUse === original) ON_ITS_WAY_MBIT else 0.0)
            return at
        }
    }

    /** ([from] second, Mbit/s), one after the other. */
    private fun line(vararg parts: Pair<Int, Double>): (Double) -> Double = { t -> parts.last { t >= it.first }.second }

    @Test fun aLineThatFallsCostsOneChangeAndNoStop() {
        for ((mbit, size) in listOf(6.0 to "720p", 5.0 to "720p", 12.5 to "1080p")) {
            val play = Play(lineMbit = line(0 to 30.0, 120 to mbit)).on(1_200)
            assertEquals("$mbit Mbit/s: ${play.changes}", listOf(size), play.changes.map { it.second })
            assertEquals("$mbit Mbit/s", 0, play.stops)
        }
    }

    /** 20 s of it fill the memory, so there is less time; and what the network has taken in ahead must not pass for a fast line. */
    @Test fun aBigFilmOnAFastLineThatDropsGoesOnWithoutAStopToo() {
        for ((mbit, size) in listOf(6.0 to "720p", 12.5 to "1080p")) {
            val play = Play(bigFilm, line(0 to 100.0, 120 to mbit)).on(300)
            assertEquals("$mbit Mbit/s: ${play.changes}", listOf(size), play.changes.map { it.second })
            assertEquals("$mbit Mbit/s", 0, play.stops)
        }
    }

    @Test fun aBigFilmOnAFastLineStays() = assertEquals(emptyList<Pair<Int, String>>(), Play(bigFilm, line(0 to 100.0)).on(1_200).changes)

    @Test fun itComesBackUp() {
        val play = Play(lineMbit = line(0 to 30.0, 120 to 6.0, 420 to 30.0)).on(1_200)
        assertEquals("${play.changes}", listOf("720p", "original"), play.changes.map { it.second })
        assertTrue("within three minutes of the line's return: ${play.changes}", play.changes.last().first in 420..600)
        assertEquals(0, play.stops)
    }

    @Test fun itDoesNotSwing() {
        val play = Play { t -> if ((t / 60).toInt() % 2 == 0) 30.0 else 6.0 }.on(1_200)
        assertTrue("${play.changes}", play.changes.size <= 2)
        assertEquals(0, play.stops)
    }

    /** The first check on a phone: the film's download stood still for 13 s, and Auto asked too late. */
    @Test fun aSlowLineThatHangsCostsOneChangeAndNoStop() {
        for (seconds in listOf(5, 13, 18)) {
            val play = Play(lineMbit = line(0 to 30.0, 120 to 6.0)).apply { hangs = 140.0..140.0 + seconds }.on(1_200)
            assertEquals("$seconds s: ${play.changes}", listOf("720p"), play.changes.map { it.second })
            assertEquals("$seconds s: ${play.changes}", 0, play.stops)
        }
    }

    @Test fun aSlowLineThatHangsAndComesBackGoodChangesNothing() {
        val play = Play(lineMbit = line(0 to 30.0, 120 to 6.0, 130 to 30.0)).apply { hangs = 130.0..136.0 }.on(600)
        assertEquals(emptyList<Pair<Int, String>>(), play.changes)
        assertEquals(0, play.stops)
    }

    @Test fun aTunnelChangesNothing() {
        for (seconds in listOf(15, 40)) {
            val play = Play(lineMbit = line(0 to 30.0, 120 to 0.0, 120 + seconds to 30.0)).on(600)
            assertEquals("$seconds s", emptyList<Pair<Int, String>>(), play.changes)
        }
    }

    @Test fun aLineTooSlowForAnySizeEndsAtTheSmallest() {
        val play = Play(lineMbit = line(0 to 30.0, 120 to 3.0)).on(1_200)
        assertEquals("${play.changes}", listOf("720p"), play.changes.map { it.second })
    }

    @Test fun aGoodLineChangesNothing() = assertEquals(emptyList<Pair<Int, String>>(), Play(lineMbit = line(0 to 30.0)).on(1_800).changes)
}
