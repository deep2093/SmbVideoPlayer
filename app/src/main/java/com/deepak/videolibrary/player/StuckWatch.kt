package com.deepak.videolibrary.player

/**
 * Says when a film with smoothing sticks, so that the app can write down once where the threads concerned stand. It only
 * looks, once a second; nothing is mended here.
 *
 * Two ways of sticking are known after a jump: the player says "loading" although film is loaded behind the place, and
 * the film goes on while no picture is shown.
 */
internal class StuckWatch {
    private var jumpAtMs = -1L
    private var saidForJump = false
    private var secondsWithoutPicture = 0
    private var saidStanding = false

    /** A jump at [nowMs]: it is watched anew. */
    fun jumped(nowMs: Long) {
        jumpAtMs = nowMs
        saidForJump = false
        secondsWithoutPicture = 0
        saidStanding = false
    }

    /**
     * One look a second: whether the player says [loading], how much film is loaded behind the place, whether the film is
     * [playing], and how many pictures were [shown] in the second. Returns "loading" or "standing" at the moment the
     * threads' places should be written down, once for a jump and once until pictures come again; else null.
     */
    fun second(nowMs: Long, loading: Boolean, loadedAheadMs: Long, playing: Boolean, shown: Int): String? {
        if (shown > 0) { secondsWithoutPicture = 0; saidStanding = false }
        else if (playing) secondsWithoutPicture++
        else secondsWithoutPicture = 0
        // The film showed pictures in a whole second after the jump: that jump is over, and a stall later on is not its doing.
        if (shown > 0 && jumpAtMs >= 0 && nowMs - jumpAtMs > 1_000L) jumpAtMs = -1L
        if (!saidForJump && jumpAtMs >= 0 && nowMs - jumpAtMs > AFTER_MS && loading && loadedAheadMs >= LOADED_MS) {
            saidForJump = true
            return "loading"
        }
        if (!saidStanding && playing && secondsWithoutPicture >= AFTER_MS / 1000) {
            saidStanding = true
            return "standing"
        }
        return null
    }

    private companion object {
        /** So long after a jump, or without a picture, it counts as sticking. */
        const val AFTER_MS = 4_000L
        /** With so much film loaded behind the place, "loading" is no waiting for the network. */
        const val LOADED_MS = 2_000L
    }
}

/**
 * Counts what the smoothing's worker does towards Media3 between the moment Media3 begins a jump and the smoothing's own
 * flush: pictures handed over, and film pictures asked for. Media3 empties its stages one by one in that time, the last
 * one first and the smoothing's just before the end, so a picture handed over then may lie in a stage that was emptied
 * already. This only counts: nothing is held back.
 */
internal class StaleCalls(private val nowNs: () -> Long = System::nanoTime) {
    private var jumping = false
    private var handed = 0
    private var asked = 0
    private var handedAtNs = 0L
    private var askedAtNs = 0L

    /** How many jumps were told. */
    var jumps = 0
        @Synchronized get
        private set

    /** Media3 begins a jump. */
    @Synchronized fun jumpComes() {
        jumping = true; jumps++
        handed = 0; asked = 0
    }

    /** The worker hands a picture to Media3. */
    @Synchronized fun handing() { if (jumping) { handed++; handedAtNs = nowNs() } }

    /** The smoothing asks Media3 for a film picture. */
    @Synchronized fun asking() { if (jumping) { asked++; askedAtNs = nowNs() } }

    /**
     * The smoothing's flush, begun at [flushStartNs], has stopped the worker: the counting ends. The line to write, once
     * for every jump, noughts too: how often, and how long before the flush began the last time was (below nought:
     * after it began).
     */
    @Synchronized fun close(run: Int, flushStartNs: Long): String? {
        if (!jumping) return null
        jumping = false
        fun ago(count: Int, atNs: Long) = if (count == 0) "-" else SmoothLog.decimal((flushStartNs - atNs) / 1e6, 1)
        return SmoothLog.line("stale", "run" to run, "handed" to handed, "handedAgoMs" to ago(handed, handedAtNs), "asked" to asked, "askedAgoMs" to ago(asked, askedAtNs))
    }
}

/**
 * What follows when a film with smoothing sticks ([StuckWatch] says when): the player is built anew.
 *
 * Where the film loads and loads after a jump: as soon as six seconds are loaded and it still loads. The player
 * itself goes on with a second and a half loaded, and with five after a stall, so with six it is not the network it
 * waits for. Where the picture stands: only when it still stands two seconds later (a finished picture that only
 * waits for its time comes within about three seconds), only for a film that has shown a picture and is not at its
 * end, only while a picture can be shown at all, and only once the player's place has passed the newest film picture
 * the engine got. A film whose pictures lie far apart has its next picture ahead of the place: there nothing stands.
 */
internal class StuckGuard {
    private var loads = false
    private var watched = false // the watch said that the picture stands, and none has come since
    private var standingSinceMs = -1L

    /**
     * One look a second, with [StuckWatch]'s word for it, whether the player says [loading] and how much film is
     * loaded behind the place, whether a standing picture can mean anything ([mayStand]), and the player's place
     * beside the time of the newest film picture the engine got, on the same clock. Says "loading" or "standing"
     * once, when the player is to be built anew.
     */
    fun second(
        nowMs: Long, stuck: String?, shown: Int, playing: Boolean, loading: Boolean, loadedAheadMs: Long, mayStand: Boolean,
        placeUs: Long, newestFilmUs: Long,
    ): String? {
        if (stuck == "loading") loads = true
        if (loads) {
            if (!loading) loads = false
            else if (loadedAheadMs >= ENOUGH_LOADED_MS) { loads = false; watched = false; standingSinceMs = -1L; return "loading" }
        }
        if (stuck == "standing") watched = true
        if (!watched) return null
        if (shown > 0 || !playing || !mayStand) { watched = false; standingSinceMs = -1L; return null }
        // The film has no picture for this place yet: the next one the engine holds lies ahead. Nothing stands.
        if (placeUs <= newestFilmUs) { standingSinceMs = -1L; return null }
        if (standingSinceMs < 0) { standingSinceMs = nowMs; return null }
        if (nowMs - standingSinceMs >= STILL_MS) { watched = false; standingSinceMs = -1L; return "standing" }
        return null
    }

    private companion object {
        const val STILL_MS = 2_000L
        const val ENOUGH_LOADED_MS = 6_000L
    }
}

/** Where the threads that carry a film's pictures stand: lines for Android's log, class and method names only. */
internal object ThreadPlaces {
    /** Media3's playback thread, its thread for the picture effects, and the smoothing's worker (with the engine's helpers of its name). */
    private val CONCERNED = listOf("ExoPlayer:Playback", "Effect:", "SkyWing-native")
    private const val DEPTH = 15
    private const val OF_A_KIND = 4

    /**
     * The top [DEPTH] lines of the stacks of the threads concerned, of [all] threads, for the reason [why]. Asking for
     * all stacks holds every thread for a moment: only from a thread that is none of them, and never from the main one.
     */
    fun lines(why: String, all: Map<Thread, Array<StackTraceElement>> = Thread.getAllStackTraces()): List<String> =
        CONCERNED.flatMap { kind ->
            all.entries.filter { it.key.name.startsWith(kind) }.sortedBy { it.key.name }.take(OF_A_KIND).flatMap { (thread, stack) ->
                if (stack.isEmpty()) listOf(SmoothLog.line("stack", "why" to why, "thread" to thread.name, "n" to 0, "at" to "-"))
                else stack.take(DEPTH).mapIndexed { n, frame ->
                    SmoothLog.line("stack", "why" to why, "thread" to thread.name, "n" to n, "at" to "${frame.className}.${frame.methodName}:${frame.lineNumber}")
                }
            }
        }
}
