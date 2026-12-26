package com.deepak.videolibrary.player

import android.content.Context
import android.content.SharedPreferences

/**
 * The sizes that were too much for this device, kept in the player's saved settings [prefs] from one film to the next,
 * for HDR films and the others apart: a film starts below such a size. They are kept across app updates, for as long as
 * the engine's state stays the same ([SmoothingState.ENGINE]).
 */
internal class KeptSizes(private val prefs: SharedPreferences, private val appVersion: Long) {
    private fun kind(hdr: Boolean) = if (hdr) "hdr" else "sdr"
    private fun failedKey(hdr: Boolean) = "native_failed_pixels_${kind(hdr)}_v${SmoothingState.ENGINE}"

    /** For one app version only: after an update the size is tried once again. */
    private fun settledKey(hdr: Boolean) = "native_failed_settled_${kind(hdr)}_v${SmoothingState.ENGINE}_$appVersion"

    /** The points of the size that was too much; 0 when none is kept. */
    fun failed(hdr: Boolean): Long = prefs.getLong(failedKey(hdr), 0L)

    /** That size failed again when it was tried from below: it is not tried any more. */
    fun settled(hdr: Boolean): Boolean = prefs.getBoolean(settledKey(hdr), false)

    /** A size of so many [pixels] failed (0: not known, or not the engine's doing). Kept is the smallest one; says whether this one is kept now. */
    fun keep(hdr: Boolean, pixels: Long): Boolean {
        val kept = prefs.getLong(failedKey(hdr), 0L)
        if (pixels <= 0L || kept in 1..pixels) return false
        prefs.edit().putLong(failedKey(hdr), pixels).apply()
        return true
    }

    fun settle(hdr: Boolean) = prefs.edit().putBoolean(settledKey(hdr), true).apply()

    /** The size holds now: it need not be kept any longer. */
    fun forget(hdr: Boolean) = prefs.edit().remove(failedKey(hdr)).remove(settledKey(hdr)).apply()

    companion object {
        /** Those of this device, for the app version that runs. */
        fun of(context: Context): KeptSizes = KeptSizes(
            context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE),
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrDefault(0L),
        )
    }
}
