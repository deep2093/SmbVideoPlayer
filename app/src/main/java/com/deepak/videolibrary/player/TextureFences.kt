package com.deepak.videolibrary.player

import android.opengl.EGL14
import android.opengl.EGL15
import android.opengl.EGLDisplay
import android.opengl.EGLSync
import android.opengl.GLES20

/** A mark behind all drawing that was asked of the graphics chip until now: reached once the chip has carried it out. */
internal interface Fence {
    enum class State { DONE, NOT_YET, FAILED }

    /** Whether the chip has reached it, after waiting for that at most [waitNs]; 0 only looks. */
    fun look(waitNs: Long): State

    /** It is not needed any more. */
    fun close()
}

/**
 * For how many textures in a second the chip still had Media3's drawing before it when the worker wanted to draw into
 * them ([late]), and how long the worker waited for these in all ([waitedUs]).
 */
internal data class FenceSecond(val late: Int = 0, val waitedUs: Long = 0)

/** The count for [FenceSecond]: the worker notes, the player's screen takes it once a second. */
internal class FenceCount {
    private var late = 0
    private var waitedNs = 0L

    /** The worker waited [ns] for a texture the chip was not done with. */
    @Synchronized fun waited(ns: Long) {
        late++
        waitedNs += ns
    }

    @Synchronized fun take(): FenceSecond = FenceSecond(late, waitedNs / 1_000).also {
        late = 0
        waitedNs = 0L
    }
}

/**
 * Keeps each finished picture whole until the graphics chip has shown it. The pictures lie in a ring of textures, and
 * the smoothing's worker draws the next one into the texture that has been out the longest. Media3 gives a texture
 * back as soon as it has ASKED the chip to draw it onto the screen; the chip does so later, often not before the
 * screen has a buffer free. The worker draws in a context of its own, to which the order of Media3's context says
 * nothing: OpenGL promises nothing for a texture that is drawn into in one context while another still has to read it.
 * A driver may then keep two memories for that texture for a while, and an older picture can take the place of a newer.
 *
 * So Media3's thread sets a [Fence] behind its drawing as the texture comes back ([givenBack]), and the worker waits
 * for it before it draws into the texture ([beforeDrawing]). Media3's thread never waits. The
 * worker mostly stands waiting for the next free texture anyway, and one the chip is not done with is not free yet.
 */
internal class TextureFences(private val count: FenceCount, private val clock: () -> Long = System::nanoTime, private val make: () -> Fence?) {
    enum class Answer {
        /** The worker may draw: the chip was done, or Media3 never had the texture. */
        FREE,
        /** The chip was not done; the worker has waited until it was. */
        WAITED,
        /** The chip was not done after [LONGEST_NS], or the fence tells nothing: the worker goes on all the same. */
        GAVE_UP,
    }

    private val held = HashMap<Int, Fence>()

    /** Whether this device gives fences, on the thread and in the context of the caller. */
    fun has(): Boolean = make()?.also { it.close() } != null

    /**
     * On Media3's thread, before the worker can take [texture]: what was asked of the chip until now is to be done
     * first. False when the device gave no fence: the texture then goes back without one.
     */
    fun givenBack(texture: Int): Boolean {
        val fence = make() ?: return false
        synchronized(held) { held.put(texture, fence) }?.close()
        return true
    }

    /** On the worker's thread, right before it draws into [texture]. */
    fun beforeDrawing(texture: Int): Answer {
        val fence = synchronized(held) { held.remove(texture) } ?: return Answer.FREE
        try {
            when (fence.look(0L)) {
                Fence.State.DONE -> return Answer.FREE
                Fence.State.FAILED -> return Answer.GAVE_UP
                Fence.State.NOT_YET -> Unit
            }
            val from = clock()
            val then = fence.look(LONGEST_NS)
            count.waited(clock() - from)
            return if (then == Fence.State.DONE) Answer.WAITED else Answer.GAVE_UP
        } finally {
            fence.close()
        }
    }

    /** The engine is closed: its textures are gone, and their fences with them. */
    fun clear() {
        val old = synchronized(held) { held.values.toList().also { held.clear() } }
        old.forEach { it.close() }
    }

    companion object {
        /** The longest the worker waits for one texture: a chip that hangs must not hang the worker. */
        const val LONGEST_NS = 100_000_000L

        /**
         * How many textures the ring holds: the [usual] number, and two more where the device gives no fences
         * ([fenced] false), so that the chip has more time to be done with one before the worker draws into it again.
         */
        fun ring(usual: Int, fenced: Boolean): Int = if (fenced) usual else usual + 2
    }
}

/**
 * The device's own fences (EGL 1.5, on Android 10 and later). EGL's and not OpenGL's, because the worker's context is
 * asked for as OpenGL ES 2, which has none; EGL's hold across contexts of any kind.
 */
internal object EglFences {
    /** A fence behind everything the calling thread's context has asked of the chip; null where the device gives none. */
    fun make(): Fence? = runCatching {
        val display = EGL14.eglGetCurrentDisplay()
        val sync = EGL15.eglCreateSync(display, EGL15.EGL_SYNC_FENCE, longArrayOf(EGL14.EGL_NONE.toLong()), 0)
        if (sync == null || sync == EGL15.EGL_NO_SYNC) {
            EGL14.eglGetError() // read, so that it is not taken for the next call's
            null
        } else {
            // Handed on to the chip now: another thread waits for it, and this one may ask nothing more for a while.
            GLES20.glFlush()
            Reached(display, sync)
        }
    }.getOrNull()

    private class Reached(private val display: EGLDisplay, private val sync: EGLSync) : Fence {
        override fun look(waitNs: Long): Fence.State = when (runCatching { EGL15.eglClientWaitSync(display, sync, 0, waitNs) }.getOrDefault(EGL14.EGL_FALSE)) {
            EGL15.EGL_CONDITION_SATISFIED -> Fence.State.DONE
            EGL15.EGL_TIMEOUT_EXPIRED -> Fence.State.NOT_YET
            else -> Fence.State.FAILED.also { EGL14.eglGetError() }
        }

        override fun close() { runCatching { EGL15.eglDestroySync(display, sync) } }
    }
}
