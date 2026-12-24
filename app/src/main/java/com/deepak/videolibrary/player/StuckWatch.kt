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
