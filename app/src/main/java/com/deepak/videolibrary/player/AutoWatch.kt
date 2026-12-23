package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.deepak.videolibrary.server.AutoLook
import com.deepak.videolibrary.server.AutoRules
import com.deepak.videolibrary.server.ORIGINAL
import com.deepak.videolibrary.server.SoundPlace
import com.deepak.videolibrary.server.StreamPlan
import com.deepak.videolibrary.server.pickedSubtitle
import com.deepak.videolibrary.server.soundOnScreen
import com.skywing.client.skywing.PlaybackOption

/**
 * What the player says about the film on the screen; [playing] also while it waits for data, [sound] only of the film's own file,
 * [subtitles] when somebody tapped the one that is on.
 */
data class FilmFacts(
    val atMs: Long, val positionMs: Long, val loadedToMs: Long, val lengthMs: Long,
    val loading: Boolean, val playing: Boolean, val speed: Float, val sound: SoundPlace?, val subtitles: Boolean,
)

@OptIn(UnstableApi::class)
fun Player.filmFacts(atMs: Long) = FilmFacts(
    atMs, currentPosition, bufferedPosition, duration, isLoading,
    playing = playWhenReady && (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING),
    playbackParameters.speed, soundOnScreen(currentTracks).takeIf { stretchOnScreen()?.plan == StreamPlan.Original },
    subtitles = pickedSubtitle()?.let { it.place >= 0 } == true,
)

/**
 * Auto at work on the film on the screen (D-167, D-168): once a second it looks how much is loaded and how fast the line
 * is, asks [rules], and has [film] go on in another size. Main thread.
 */
class AutoWatch(
    private val film: ChangingFilm,
    private val rules: AutoRules,
    private val meter: LineMeter,
    private val now: () -> Long,
    /** A size as a stream with the sound that is on; null when it can't have it. */
    private val streamOf: (PlaybackOption) -> FilmStream?,
    /** The film opens again in this size, at its place. */
    private val startAgain: (PlaybackOption) -> Unit,
    private val made: (PlaybackOption) -> Unit,
    private val log: (String) -> Unit,
) {
    private val growth = Growth()

    /** [LineMeter.forgotten] at the last look. */
    private var forgotten = meter.forgotten

    /** The size being prepared. */
    private var asked: PlaybackOption? = null

    /** Something was picked meanwhile: the size that has it. */
    private var wanted: PlaybackOption? = null

    private var seen: FilmFacts? = null

    fun look(facts: FilmFacts) {
        seen?.let { picks(it, facts) }
        seen = facts
        // While a change is prepared the download may be held, and while a film opens nothing has come in: that says nothing about the line.
        val comesIn = facts.loading && asked == null && facts.loadedToMs > facts.positionMs
        // Another network by now: however slow the old one was, it doesn't decide for this one.
        if (meter.forgotten != forgotten) growth.forget()
        val gain = growth.look(facts.atMs, facts.loadedToMs, comesIn, facts.speed)
        if (growth.stoodStill) meter.forget()
        forgotten = meter.forgotten
        if (asked != null) return
        val leftMs = ((facts.loadedToMs - facts.positionMs) / facts.speed).toLong()
        val line = meter.bps
        val to = rules.look(AutoLook(facts.atMs, leftMs, gain, line, facts.lengthMs - facts.loadedToMs, facts.speed, facts.playing, facts.subtitles)) ?: return
        ask(to, facts.atMs, "leftMs=$leftMs gain=${gain?.let { "%.2f".format(java.util.Locale.ROOT, it) }} lineKbps=${line?.div(1_000)}")
    }

    private fun ask(to: PlaybackOption, atMs: Long, why: String) {
        val what = "auto ${rules.inUse.quality} to ${to.quality} $why"
        val stream = streamOf(to)
        if (stream == null) {
            log("$what other sound")
            return rules.refused(atMs)
        }
        asked = to
        wanted = null
        film.goOnIn(stream) { change ->
            log("$what $change tookMs=${now() - atMs}")
            ended(to, change)
        }
    }

    /** True when the film starts again. */
    private fun ended(to: PlaybackOption, change: Change): Boolean {
        if (asked !== to) return true        // meanwhile already
        asked = null
        val pick = wanted
        val down = rules.sizes.indexOf(to) > rules.sizes.indexOf(rules.inUse)
        val startsAgainIn = when {
            // The change was called off for the pick, or a cut is there already.
            pick != null -> pick.takeIf { film.goingTo != null }
            // The film is about to stop, and this size is being made already.
            else -> to.takeIf { change == Change.TOO_LATE && down }
        }
        when {
            startsAgainIn != null -> again(startsAgainIn)
            // Asked for with the pick now.
            pick != null -> if (pick == to) ask(to, now(), "picked")
            // The line is gone, which says nothing about this size. The next request comes when something has come in again and is judged anew.
            change == Change.NO_ANSWER -> meter.forget()
            change != Change.MADE -> rules.refused(now())
            else -> {
                rules.changed(to, now())
                growth.forget()
                made(to)
            }
        }
        return startsAgainIn != null
    }

    private fun again(to: PlaybackOption) {
        asked = null
        rules.changed(to, now())
        startAgain(to)
    }

    /** Something was picked since the last look: what is prepared, or cut and not on the screen yet, doesn't have it. */
    private fun picks(last: FilmFacts, facts: FilmFacts) {
        val size = when {
            // Only the film's own file has subtitles.
            facts.subtitles && !last.subtitles -> rules.sizes.firstOrNull { it.quality == ORIGINAL }
            last.sound != null && facts.sound != null && facts.sound != last.sound -> asked ?: rules.inUse
            else -> null
        } ?: return
        if (asked != null) {
            wanted = size
            film.stay()
        } else if (film.goingTo != null) {
            again(size)
        }
    }

    /**
     * The person jumped. Where the size the film is leaving would have to come in once more, the film opens again in the new
     * one: behind the picture, and as long as the cut isn't made also past what is loaded.
     */
    fun jumped(fromMs: Long, toMs: Long) {
        growth.forget()
        val fineTo = if (asked == null) Long.MAX_VALUE else seen?.loadedToMs ?: fromMs
        if (film.goingTo != null && toMs !in fromMs..fineTo) again(asked ?: rules.inUse)
    }
}
