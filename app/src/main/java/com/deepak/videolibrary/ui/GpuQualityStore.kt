package com.deepak.videolibrary.ui

import android.content.Context
import android.content.SharedPreferences
import com.deepak.videolibrary.player.SmoothingState

/**
 * The saved result of the GPU quality check ("<highest level that kept up>|<summary>"). It is stored once per device
 * and survives app updates, until a new state of the engine ([SmoothingState.ENGINE]) makes it meaningless: then the
 * device counts as not checked, and a new check is started in Settings.
 */
internal object GpuQualityStore {
    const val KEY = "native_gpu_levels_v${SmoothingState.ENGINE}"
    /** Where the answers of the engine before lie. They are not read as an answer any more. */
    private const val EARLIER = "native_gpu_levels_v2"

    private fun prefs(context: Context) = context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)

    fun read(context: Context): String? = read(prefs(context))
    fun read(prefs: SharedPreferences): String? = prefs.getString(KEY, null)

    /**
     * Whether the set-up window comes by itself: only where the [smoothing] is in the app file and the device was never
     * checked, neither with this engine nor with an earlier one.
     */
    fun windowDue(context: Context, smoothing: Boolean): Boolean = windowDue(prefs(context), smoothing)
    fun windowDue(prefs: SharedPreferences, smoothing: Boolean): Boolean = smoothing && !prefs.contains(KEY) && !prefs.contains(EARLIER)

    fun save(context: Context, result: String) {
        prefs(context).edit().putString(KEY, result).apply()
    }

    /**
     * A fresh check has just been through: the marker that the in-playback fallback had given the graphics chip up is
     * cleared, and so are the sizes that were too much ([com.deepak.videolibrary.player.KeptSizes]). The device starts anew.
     */
    fun clearFailure(context: Context) = clearFailure(prefs(context))
    fun clearFailure(prefs: SharedPreferences) {
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith("native_gpu_failed_") || it.startsWith("native_failed_") }.forEach { e.remove(it) }
        e.apply()
    }
}
