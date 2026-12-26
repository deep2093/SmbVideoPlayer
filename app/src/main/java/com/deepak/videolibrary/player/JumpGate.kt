package com.deepak.videolibrary.player

/**
 * Keeps the smoothing's worker out of Media3 while Media3 resets its place in a film: at a jump, and when it skips to a
 * key picture by itself. In a reset Media3 empties its picture stages one after the other, the smoothing's among them.
 * What the worker hands over, asks for or ends in between arrives at a stage that was emptied already. So the thread
 * that resets holds the gate for the length of the reset, and the worker's calls into Media3 go through it.
 *
 * A call only waits: no picture is thrown away for a hold, and when the reset is over the worker goes on where it
 * was. A worker that is being stopped meanwhile is let go without its call.
 */
internal class JumpGate(private val nowNs: () -> Long = System::nanoTime) {
    private val lock = Object()
    private var holds = 0 // resets under way
    private var under = 0 // calls of the worker into Media3 that are under way
    private var heldSinceNs = 0L
    private var quietNs = 0L
    private var kept = 0

    /** A reset holds the gate right now. */
    val held: Boolean get() = synchronized(lock) { holds > 0 }

    /**
     * A reset begins. From now on no call gets through, and this comes back when none is under way any more. Such a
     * call only hands Media3 a task and returns. Interrupted, it stops waiting and keeps the interrupt.
     */
    fun hold() {
        synchronized(lock) {
            val start = nowNs()
            if (holds++ == 0) { heldSinceNs = start; quietNs = 0; kept = 0 }
            try {
                while (under > 0) lock.wait()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            quietNs += nowNs() - start
        }
    }

    /**
     * The reset is over, however it ended. With the last one the gate is free, and this gives the line for Android's
     * log: how long the gate was held, how long the hold waited for a call under way, and how many calls waited for it.
     */
    fun open(): String? = synchronized(lock) {
        if (holds == 0 || --holds > 0) return null
        lock.notifyAll()
        SmoothLog.line("gate", "heldMs" to SmoothLog.msOf(nowNs() - heldSinceNs), "quietMs" to SmoothLog.msOf(quietNs), "kept" to kept)
    }

    /** For the thread that stops a worker, after it has told it to stop: a worker that waits here looks again whether it goes on. */
    fun wake() {
        synchronized(lock) { lock.notifyAll() }
    }

    /**
     * A call of the worker into Media3. It waits while a reset holds the gate. True when [call] was made; false, and
     * it was not made, when [still] says that the worker's run is over.
     */
    fun pass(still: () -> Boolean, call: () -> Unit): Boolean {
        synchronized(lock) {
            if (holds > 0 && still()) kept++
            while (holds > 0 && still()) lock.wait()
            if (!still()) return false
            under++
        }
        try {
            call()
        } finally {
            synchronized(lock) { under--; lock.notifyAll() }
        }
        return true
    }
}
