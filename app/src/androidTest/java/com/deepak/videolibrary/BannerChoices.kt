package com.deepak.videolibrary

import android.content.Context
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Runs [body] with no choice made in Settings > Videos banner. The device's own (its folders, its order) are set aside
 * and put back whole: a test used to drop a saved order (the owner's phone, 2026-12-16).
 */
internal fun withBannerChoices(body: (SharedPreferences) -> Unit) {
    val prefs = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("videos_banner", Context.MODE_PRIVATE)
    val before = HashMap(prefs.all)
    prefs.edit().clear().commit()
    try {
        body(prefs)
    } finally {
        prefs.edit().clear().apply {
            for ((key, value) in before) when (value) {
                is Boolean -> putBoolean(key, value)
                is String -> putString(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }.commit()
    }
}
