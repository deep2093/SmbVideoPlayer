package com.deepak.videolibrary

import android.content.SharedPreferences

/** An app's saved settings in memory, for tests off a device. */
internal class SavedSettings : SharedPreferences {
    val values = HashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values
    override fun getString(key: String, other: String?): String? = values[key] as String? ?: other
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, other: MutableSet<String>?): MutableSet<String>? = values[key] as MutableSet<String>? ?: other
    override fun getInt(key: String, other: Int): Int = values[key] as Int? ?: other
    override fun getLong(key: String, other: Long): Long = values[key] as Long? ?: other
    override fun getFloat(key: String, other: Float): Float = values[key] as Float? ?: other
    override fun getBoolean(key: String, other: Boolean): Boolean = values[key] as Boolean? ?: other
    override fun contains(key: String): Boolean = key in values
    override fun edit(): SharedPreferences.Editor = Change()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    /** What is asked for is done when it is applied, and nothing of it before. */
    private inner class Change : SharedPreferences.Editor {
        private val steps = ArrayList<() -> Unit>()
        private fun then(step: () -> Unit) = apply { steps.add(step) }
        override fun putString(key: String, value: String?) = then { values[key] = value }
        override fun putStringSet(key: String, value: MutableSet<String>?) = then { values[key] = value }
        override fun putInt(key: String, value: Int) = then { values[key] = value }
        override fun putLong(key: String, value: Long) = then { values[key] = value }
        override fun putFloat(key: String, value: Float) = then { values[key] = value }
        override fun putBoolean(key: String, value: Boolean) = then { values[key] = value }
        override fun remove(key: String) = then { values.remove(key) }
        override fun clear() = then { values.clear() }
        override fun commit(): Boolean { steps.forEach { it() }; return true }
        override fun apply() { commit() }
    }
}
