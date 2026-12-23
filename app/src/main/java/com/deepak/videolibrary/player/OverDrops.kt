package com.deepak.videolibrary.player

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A film as VLC reads it (WMV, ASF): a file descriptor with the drive or the server behind it. */
internal interface PlayedFile : Closeable {
    /** Why the last read failed; null when it didn't. VLC itself takes a read that failed for the end of the film. */
    val failure: String?

    /** The player is about to stop: a read that waits for the line ends now. */
    fun giveUp()
}

/**
 * Reads that go on after a short drop of the line (D-175). VLC ends a film at the first read that fails, so one that fails is tried
 * again here, after 1, 2, 3 and 4 s and over a new connection. A reason that [staysSo] ends it at once, and so does [giveUp]:
 * nothing is asked for any more then, as it could wait for the line again.
 */
internal class OverDrops(
    private val staysSo: (Exception) -> Boolean,
    private val reconnect: () -> Unit = {},
    private val secondMs: Long = 1_000,
) {
    private val leaving = CountDownLatch(1)

    fun <T> read(once: () -> T): T {
        var tries = 0
        while (true) {
            if (leaving.count == 0L) throw IOException("The player has left this film")
            try {
                if (tries > 0) reconnect()
                return once()
            } catch (e: Exception) {
                if (tries == MORE_TRIES || staysSo(e) || leaving.await(++tries * secondMs, TimeUnit.MILLISECONDS)) throw e
            }
        }
    }

    fun giveUp() = leaving.countDown()

    private companion object {
        const val MORE_TRIES = 4
    }
}
