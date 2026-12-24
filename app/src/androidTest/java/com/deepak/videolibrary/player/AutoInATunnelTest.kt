package com.deepak.videolibrary.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.server.PlannedStream
import com.deepak.videolibrary.server.PlaybackCalls
import com.deepak.videolibrary.server.QualityPick
import com.deepak.videolibrary.server.SoundPicks
import com.deepak.videolibrary.server.SoundPlace
import com.deepak.videolibrary.server.StreamPlan
import com.deepak.videolibrary.server.planWith
import com.skywing.api.PlaybackSound
import com.skywing.client.connect.Address
import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ChoiceReason
import com.skywing.client.skywing.DeviceVideo
import com.skywing.client.skywing.PlaybackOption
import com.skywing.client.skywing.PlaybackOptions
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList

private const val PATH = "Films/one.mkv"

/**
 * A slow line on which nothing comes in for a while (D-168), with the real player. Either only the film's own download hangs, as in the first check
 * on a phone: Auto has to ask in time. Or the line is gone, as in a tunnel after a weak stretch: then the film must not come back later than
 * without Auto, and never with an error.
 */
@OptIn(UnstableApi::class)
class AutoInATunnelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val trips = ArrayList<Trip>()

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun now() = SystemClock.elapsedRealtime()

    @After fun end() = trips.forEach { it.close() }

    /**
     * While it is dead nothing fails at once, everything waits, as OkHttp and TCP do it: a new connection is tried at 0, 1, 3 and 7 s and given up
     * after 10; a download that hangs goes on when the server repeats what was lost, each time after twice as long, or fails after 30 s.
     */
    private inner class Line {
        @Volatile var deadFromMs = Long.MAX_VALUE
        @Volatile var backAtMs = Long.MAX_VALUE

        /** Not the line: only the downloads that were there before. */
        @Volatile var onlyOldOnes = false
        private fun isDead() = now() in deadFromMs until backAtMs

        fun before(client: OkHttpClient) = client.newBuilder().apply { interceptors().add(0, Interceptor(::pass)) }.build()

        private fun pass(chain: Interceptor.Chain): Response {
            connect(chain.call())
            val answer = chain.proceed(chain.request())
            val body = checkNotNull(answer.body)
            val hangs = Hanging(chain.call(), body.source()).buffer()
            return answer.newBuilder().body(hangs.asResponseBody(body.contentType(), body.contentLength())).build()
        }

        private fun waitUntil(call: Call, atMs: Long) {
            while (now() < atMs) {
                if (call.isCanceled()) throw IOException("Canceled")
                Thread.sleep(10)
            }
        }

        private fun connect(call: Call) {
            val began = now()
            for (triedAt in listOf(0, 1_000, 3_000, 7_000)) {
                waitUntil(call, began + triedAt)
                if (!isDead() || onlyOldOnes) return
            }
            waitUntil(call, began + 10_000)
            throw SocketTimeoutException("no connection")
        }

        private inner class Hanging(private val call: Call, private val data: BufferedSource) : Source {
            private val openedAtMs = now()
            override fun read(sink: Buffer, byteCount: Long): Long {
                val began = now()
                var repeated = deadFromMs + 300
                var pause = 600L
                while (isDead() && !(onlyOldOnes && openedAtMs > deadFromMs)) {
                    waitUntil(call, minOf(repeated, began + 30_000))
                    if (now() >= began + 30_000) throw SocketTimeoutException("no data")
                    repeated += pause
                    pause *= 2
                }
                return data.read(sink, byteCount)
            }
            override fun timeout() = data.timeout()
            override fun close() = data.close()
        }
    }

    private fun option(quality: String, path: String, bitrate: Long, width: Int, height: Int) =
        PlaybackOption(quality, "https://server.test/$path".toHttpUrl(), "h264", width, height, "none", bitrate)

    /** One phone on the trip. */
    private inner class Trip(private val line: Line, private val withAuto: Boolean) {
        private val server = FakeFilms()
        private val screen = TestScreen()
        private val anyScreen = DeviceVideo(hevcMain10 = true, hdr10 = true, hlg = true)
        private val original = option("original", "film.mkv", 14_000_000, 3840, 2160)
        private val p720 = option("720p", "640x360/index.m3u8", 4_160_000, 1280, 720)
        private val options = PlaybackOptions(
            original, listOf(p720), notConverted = null,
            sounds = listOf(PlaybackSound(1, "aac", "eng", isDefault = true), PlaybackSound(2, "aac", "fre"), PlaybackSound(3, "ac3", "ger")),
        )
        private val calls = object : PlaybackCalls {
            override suspend fun choices(itemId: String, via: Address): ApiResult<PlaybackOptions> = ApiResult.Ok(options)
            override suspend fun speed(via: Address): ApiResult<Long> = ApiResult.Unreachable
            override fun heard(bps: Long) = Unit
        }
        val log = CopyOnWriteArrayList<String>()
        private val auto = AutoPlay(line.before(server.client), { calls }, SoundPicks()) { log += it }
        private val film = MediaItem.fromUri(original.url.toString())
        lateinit var player: ExoPlayer
            private set
        var newStarts = 0
            private set

        /** How long the picture has stood since the film first played. */
        var stoodMs = 0L
            private set
        private var hasPlayed = false
        private var noticedAtMs = 0L
        val isOver get() = player.playbackState == Player.STATE_ENDED || player.playerError != null

        init {
            // As long as the owner's NAS takes for the first piece of a big film.
            for (piece in 0..5) server.lateMs["640x360/$piece.ts"] = 5_000
            // The first 29 of its 36 s.
            server.atMost["film.mkv"] = 795_000
            open(original, 0)
        }

        fun loads(bytesPerSecond: Int) {
            server.bytesPerSecond["film.mkv"] = bytesPerSecond
            server.atMost.remove("film.mkv")
        }

        /** The copy needs half as much as the film. */
        fun copyLoads(bytesPerSecond: Int) { for (piece in 0..5) server.bytesPerSecond["640x360/$piece.ts"] = bytesPerSecond }

        private fun open(size: PlaybackOption, atMs: Long) {
            val plan = if (size == original) StreamPlan.Original else checkNotNull(options.planWith(size, SoundPlace(0, of = 3), anyScreen))
            val stream = PlannedStream(plan, options, ChoiceReason.NO_SPEED, null, size)
            player = ExoPlayer.Builder(instrumentation.targetContext)
                .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(50_000, 50_000, 500, 500).build()).build()
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage("en").build()
            player.setVideoSurface(screen.surface)
            player.volume = 0f
            player.setMediaSource(ChosenSource(film) { checkNotNull(auto.source(PATH, film, stream, Address.OUTSIDE, QualityPick.Auto, anyScreen, originalShows = true)) }, atMs)
            player.prepare()
        }

        /** The small film is over before it has shown Auto anything about the line, and Auto leaves the end of a film alone: it is told of a long one. */
        fun look() {
            if (!withAuto) return
            auto.watch(player, PATH) {
                newStarts++
                val at = player.currentPosition
                player.release()
                open(p720, at)
                player.play()
            }?.look(player.filmFacts(now()).copy(lengthMs = 3_600_000))
        }

        fun theLineReads(mbit: Double) {
            val transfer = auto.meter.Transfer()
            val began = System.nanoTime() - 20_000_000_000
            repeat(2_000) { transfer.read((mbit * 1_250).toInt(), began + it * 10_000_000L, began + (it + 1) * 10_000_000L) }
        }

        fun notice() {
            if (hasPlayed && player.playbackState == Player.STATE_BUFFERING) stoodMs += now() - noticedAtMs
            hasPlayed = hasPlayed || player.isPlaying
            noticedAtMs = now()
        }

        fun result() = "stood $stoodMs ms, new starts $newStarts, ended ${player.playbackState == Player.STATE_ENDED}, error ${player.playerError?.errorCodeName}, $log"

        fun close() {
            onMain { player.release() }
            screen.close()
        }
    }

    /** Both phones for [ms], or until [done]; Auto looks once a second. */
    private fun ride(ms: Long, done: () -> Boolean = { false }) {
        val end = now() + ms
        var look = now()
        while (now() < end && !onMain(done)) {
            onMain { trips.forEach { it.notice() } }
            if (now() >= look) {
                look += 1_000
                onMain { trips.forEach { it.look() } }
            }
            Thread.sleep(50)
        }
    }

    /**
     * The films begin to play when each of them has its first 29 s, however long a machine takes for that, and from then on they come in slowly.
     * Auto judges by the last ten seconds: after fewer weak ones it takes the line for gone, and asks for nothing. At the end it knows how fast the line is.
     */
    private fun twelveWeakSeconds(bytesPerSecond: Int) {
        ride(30_000) { trips.all { it.player.bufferedPosition > 29_000 } }
        onMain { trips.forEach { it.loads(bytesPerSecond); it.player.play() } }
        ride(12_000)
        onMain { trips.forEach { it.theLineReads(6.0) } }
    }

    /**
     * The first check on a phone, 23 December 2026: a film of 17 Mbit/s on 6 Mbit/s, for 13 s nothing at all comes in of it, and then it is slow
     * again. The copy takes a third of the film's line less than it gets, and its first piece as long as on the owner's NAS.
     */
    @Test fun aSlowLineThatHangsDoesNotStopTheFilm() {
        val line = Line().apply { onlyOldOnes = true }
        val trip = onMain { Trip(line, withAuto = true) }.also { trips += it }
        trip.copyLoads(19_700)
        twelveWeakSeconds(9_700)
        val aheadMs = onMain { trip.player.bufferedPosition - trip.player.currentPosition }
        line.backAtMs = now() + 13_000
        line.deadFromMs = now()
        ride(40_000) { trip.isOver }
        val said = onMain { "$aheadMs ms loaded ahead, ${trip.result()}" }
        android.util.Log.i("TUNNEL", "the course of the check: $said")
        assertTrue("it plays to its end: $said", onMain { trip.player.playbackState } == Player.STATE_ENDED)
        assertEquals(said, 0, trip.newStarts)
        // 1.2 s when a slow line that hangs is taken for gone. A slow test machine may take a moment at the change itself.
        assertTrue(said, trip.stoodMs < 500)
        assertTrue(said, trip.log.any { "original to 720p" in it && "MADE" in it })
    }

    private fun tunnel(seconds: Int) {
        val line = Line()
        val (today, withAuto) = onMain { listOf(false, true).map { Trip(line, it) } }.also { trips += it }
        twelveWeakSeconds(11_000)
        val aheadMs = onMain { trips.map { it.player.bufferedPosition - it.player.currentPosition } }
        line.backAtMs = now() + seconds * 1_000
        line.deadFromMs = now()
        onMain { trips.forEach { it.loads(400_000) } }
        ride((seconds + 40) * 1_000L) { trips.all { it.isOver } }
        val said = onMain { "$aheadMs ms loaded ahead: without Auto ${today.result()} | with Auto ${withAuto.result()}" }
        android.util.Log.i("TUNNEL", "$seconds s: $said")
        onMain { trips.forEach { assertEquals(said, Player.STATE_ENDED, it.player.playbackState) } }
        assertTrue("Auto asked in the tunnel: $said", withAuto.log.any { "NO_ANSWER" in it })
        // A new connection is tried at most every four seconds, and it is chance when: that much longer is no difference.
        assertTrue("with Auto it stands longer: $said", withAuto.stoodMs <= today.stoodMs + 4_000)
    }

    @Test fun aTunnelOfFortySecondsAfterAWeakLine() = tunnel(40)
    @Test fun aTunnelOfTwentySecondsAfterAWeakLine() = tunnel(20)
}
