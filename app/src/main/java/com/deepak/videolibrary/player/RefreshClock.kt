package com.deepak.videolibrary.player

import android.content.Context
import android.os.Build
import android.view.Choreographer
import android.view.WindowManager
import kotlinx.coroutines.delay

/** The screen's refreshes as the app sees them, for [AimWatch]. */
internal object RefreshClock {
    /**
     * Looks at one refresh of the screen every half second, as the player's library does, and tells [aim] when it
     * was and how often the screen refreshes. Runs until its caller is ended; to be called on the main thread.
     */
    suspend fun watch(context: Context, aim: AimWatch) {
        val choreographer = Choreographer.getInstance()
        while (true) {
            choreographer.postFrameCallback { atNs -> aim.refreshed(atNs, rate(context)) }
            delay(500)
        }
    }

    /** How often the screen the player is on refreshes in a second; 0 where the device doesn't tell. */
    @Suppress("DEPRECATION")
    private fun rate(context: Context): Float = runCatching {
        val display = if (Build.VERSION.SDK_INT >= 30) context.display else context.getSystemService(WindowManager::class.java)?.defaultDisplay
        display?.refreshRate
    }.getOrNull() ?: 0f
}
