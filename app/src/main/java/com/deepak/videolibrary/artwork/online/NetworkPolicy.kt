package com.deepak.videolibrary.artwork.online

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.deepak.videolibrary.artwork.ArtworkSettings

/** Applies the user's "Wi-Fi only" and "metered downloads" choices to artwork downloads, and the one for films (D-214). */
object NetworkPolicy {
    fun allowed(context: Context, settings: ArtworkSettings): Boolean = allowed(context, settings.wifiOnly, settings.allowMetered)

    /** The rule for pictures as it is at first: neither over mobile data nor over a network with a limit, such as a phone's hotspot. */
    fun onWifi(context: Context): Boolean = allowed(context, wifiOnly = true, allowMetered = false)

    /** Mobile data without a limit, if only for a while. Android's own rule for jobs (`NetworkType.UNMETERED`) may take it for Wi-Fi, [onWifi] doesn't. */
    fun onMobileWithoutLimit(context: Context): Boolean {
        if (onWifi(context)) return false
        val caps = capabilities(context) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            Build.VERSION.SDK_INT >= 30 && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED)
    }

    private fun capabilities(context: Context): NetworkCapabilities? {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        return cm.getNetworkCapabilities(cm.activeNetwork)
    }

    private fun allowed(context: Context, wifiOnly: Boolean, allowMetered: Boolean): Boolean {
        val caps = capabilities(context) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        if (metered && !allowMetered) return false
        if (wifiOnly && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return false
        return true
    }
}
