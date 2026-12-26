package com.deepak.videolibrary.player

import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display

/** The size the smoothing starts from on this device, and for how long counts what it has learnt about the device. */
internal object SmoothingState {
    /**
     * The state of the engine that a device's limits were measured with. It goes up when the engine's texts change so
     * that a picture takes another time to make: what was measured before then no longer counts.
     */
    const val ENGINE = 3

    /** From this width of the short side on, in points of the display, a device is a tablet: Android's own line. */
    private const val TABLET_FROM_DP = 600f
    /** The size somebody picked in Settings; missing where nobody did. */
    const val PICKED = "native_size"
    /** The same from before phones started at 900p. It is read only: what is picked now goes to [PICKED]. */
    const val PICKED_BEFORE = "native_quality"

    /**
     * The size smooth playback works in, 0 = 720p to 3 = 1440p: the one [picked] in Settings. Where nobody picked one,
     * 1080p on a tablet and 900p on a phone, which holds larger sizes for minutes only, until it is warm.
     */
    fun startSize(picked: Int?, shortSideDp: Float): Int =
        picked?.coerceIn(0, 3) ?: if (shortSideDp < TABLET_FROM_DP) 1 else 2

    /** That size on this device now. */
    fun size(context: Context): Int = size(context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE), shortSideDp(context))
    fun size(prefs: SharedPreferences, shortSideDp: Float): Int {
        fun saved(name: String) = if (prefs.contains(name)) prefs.getInt(name, 0) else null
        // A size picked before that is larger than the one a phone starts at doesn't count there any more: every
        // device started at 1080p then, and a phone holds it for minutes only.
        val before = saved(PICKED_BEFORE)?.takeIf { it <= startSize(picked = null, shortSideDp) || shortSideDp >= TABLET_FROM_DP }
        return startSize(saved(PICKED) ?: before, shortSideDp)
    }

    /** The size this device starts at where nobody picked one. */
    fun startSize(context: Context): Int = startSize(picked = null, shortSideDp(context))

    /** Somebody picked [size] in Settings. */
    fun pick(context: Context, size: Int) = pick(context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE), size)
    fun pick(prefs: SharedPreferences, size: Int) = prefs.edit().putInt(PICKED, size).apply()

    /** The short side of the whole display, also while the app has only a part of it. */
    private fun shortSideDp(context: Context): Float {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return context.resources.configuration.smallestScreenWidthDp.toFloat()
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION") display.getRealMetrics(metrics)
        return minOf(metrics.widthPixels, metrics.heightPixels) / metrics.density
    }
}
