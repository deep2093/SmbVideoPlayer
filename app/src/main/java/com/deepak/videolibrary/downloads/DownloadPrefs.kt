package com.deepak.videolibrary.downloads

import android.content.Context
import com.deepak.videolibrary.artwork.online.NetworkPolicy

/** Download settings that are not per server. */
object DownloadPrefs {
    private const val FILE = "downloads"
    private const val PARALLEL = "parallel"
    private const val ONLY_OVER_WIFI = "only_over_wifi"
    const val MIN_PARALLEL = 1
    const val MAX_PARALLEL = 4

    /** How many files download at the same time (1 by default, at most 4). */
    fun parallel(context: Context): Int =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(PARALLEL, MIN_PARALLEL).coerceIn(MIN_PARALLEL, MAX_PARALLEL)

    fun setParallel(context: Context, value: Int) {
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt(PARALLEL, value.coerceIn(MIN_PARALLEL, MAX_PARALLEL)).apply()
    }

    /** "Download films only over Wi-Fi" (D-214); off by default. */
    fun onlyOverWifi(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ONLY_OVER_WIFI, false)

    fun setOnlyOverWifi(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(ONLY_OVER_WIFI, on).apply()
    }

    /** Whether a film may come in over the network of this moment. */
    fun mayDownload(context: Context): Boolean = !onlyOverWifi(context) || NetworkPolicy.onWifi(context)
}
