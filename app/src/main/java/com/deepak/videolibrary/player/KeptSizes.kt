package com.deepak.videolibrary.player

import android.content.Context
import android.content.SharedPreferences

/**
 * The sizes that were too much for this device, kept in the player's saved settings [prefs] from one film to the next,
 * for HDR films and the others apart: a film starts below such a size. They are kept across app updates, for as long as
 * the engine's state stays the same ([SmoothingState.ENGINE]).
 *
 * What failed while the device was warm is kept apart too, and counts only while it is warm: a warm phone falls behind
 * in a size that it holds when it is cool. What failed while it was cool counts always.
 */
internal class KeptSizes(private val prefs: SharedPreferences, private val appVersion: Long) {
    private fun kind(hdr: Boolean, warm: Boolean) = (if (hdr) "hdr" else "sdr") + (if (warm) "_warm" else "")
    private fun failedKey(hdr: Boolean, warm: Boolean) = "native_failed_pixels_${kind(hdr, warm)}_v${SmoothingState.ENGINE}"

    /** For one app version only: after an update the size is tried once again. */
    private fun settledKey(hdr: Boolean, warm: Boolean) = "native_failed_settled_${kind(hdr, warm)}_v${SmoothingState.ENGINE}_$appVersion"

    private fun pixels(hdr: Boolean, warm: Boolean): Long = prefs.getLong(failedKey(hdr, warm), 0L)

    /** Whether the size kept from a warm device is the one to go by now: the device is warm, and nothing smaller failed while it was cool. */
    private fun byTheWarmOne(hdr: Boolean, warm: Boolean): Boolean {
        if (!warm) return false
        val cool = pixels(hdr, false)
        val hot = pixels(hdr, true)
        return hot > 0L && (cool == 0L || hot <= cool)
    }

    /** The points of the size that was too much for the device as it is now, [warm] or cool; 0 when none is kept. */
    fun failed(hdr: Boolean, warm: Boolean): Long = pixels(hdr, byTheWarmOne(hdr, warm))

    /** That size failed again when it was tried from below: it is not tried any more. */
    fun settled(hdr: Boolean, warm: Boolean): Boolean = prefs.getBoolean(settledKey(hdr, byTheWarmOne(hdr, warm)), false)

    /** A size of so many [pixels] failed (0: not known, or not the engine's doing). Kept is the smallest one; says whether this one is kept now. */
    fun keep(hdr: Boolean, warm: Boolean, pixels: Long): Boolean {
        if (pixels <= 0L || pixels(hdr, warm) in 1..pixels) return false
        prefs.edit().putLong(failedKey(hdr, warm), pixels).apply()
        return true
    }

    /**
     * A size of so many [pixels] failed again as it was tried from below: it is not tried any more. Only where it had
     * failed in the same warmth before: a device that has cooled down, or got warm, since the try began is another
     * matter, and that is its first failure there. To be asked before [keep]; says whether it is settled now.
     */
    fun settle(hdr: Boolean, warm: Boolean, pixels: Long): Boolean {
        if (pixels(hdr, warm) !in 1..pixels) return false
        prefs.edit().putBoolean(settledKey(hdr, warm), true).apply()
        return true
    }

    /** The size holds now: it need not be kept any longer. One that holds on a warm device holds on a cool one too. */
    fun forget(hdr: Boolean, warm: Boolean) {
        val edit = prefs.edit().remove(failedKey(hdr, false)).remove(settledKey(hdr, false))
        if (warm) edit.remove(failedKey(hdr, true)).remove(settledKey(hdr, true))
        edit.apply()
    }

    companion object {
        /** Those of this device, for the app version that runs. */
        fun of(context: Context): KeptSizes = KeptSizes(
            context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE),
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrDefault(0L),
        )
    }
}
