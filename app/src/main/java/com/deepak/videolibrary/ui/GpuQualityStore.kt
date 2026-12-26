package com.deepak.videolibrary.ui

import android.content.Context
import android.content.SharedPreferences
import com.deepak.videolibrary.player.SmoothingState

/**
 * The saved result of the GPU quality check ("<highest level that kept up>|<summary>"). It is stored once per device
 * and survives app updates, until a new state of the engine ([SmoothingState.ENGINE]) makes it meaningless: then the
 * device counts as not checked. A check runs only when somebody starts it in Settings ([DeviceCheckRow]).
 */
internal object GpuQualityStore {
    const val KEY = "native_gpu_levels_v${SmoothingState.ENGINE}"
    /** The day of that check, in milliseconds. */
    const val CHECKED_AT = "${KEY}_at"

    private fun prefs(context: Context) = context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)

    fun read(context: Context): String? = read(prefs(context))
    fun read(prefs: SharedPreferences): String? = prefs.getString(KEY, null)

    /** When the check ran that the answer is from; null without one. */
    fun checkedAt(context: Context): Long? = checkedAt(prefs(context))
    fun checkedAt(prefs: SharedPreferences): Long? = prefs.getLong(CHECKED_AT, 0L).takeIf { it > 0L }

    fun save(context: Context, result: String) = save(prefs(context), result, System.currentTimeMillis())
    fun save(prefs: SharedPreferences, result: String, nowMs: Long) =
        prefs.edit().putString(KEY, result).putLong(CHECKED_AT, nowMs).apply()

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
