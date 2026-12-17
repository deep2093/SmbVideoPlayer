package com.deepak.videolibrary.ui

import android.content.Context
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAbsoluteAlignment
import java.io.File
import java.security.MessageDigest

/** Percent of the room on either side of centre. Positive values move the picture right or down. */
internal data class BannerPosition(val x: Int = 0, val y: Int = 0) {
    val alignment: Alignment
        get() = if (x == 0 && y == 0) Alignment.Center else BiasAbsoluteAlignment(
            horizontalBias = -x.coerceIn(-100, 100) / 100f,
            verticalBias = -y.coerceIn(-100, 100) / 100f,
        )
}

internal enum class BannerAxis { HORIZONTAL, VERTICAL, NONE, UNAVAILABLE }

/** Only one axis has spare pixels under ContentScale.Crop. Ignore sub-pixel differences. */
internal fun bannerAxis(imageWidth: Int, imageHeight: Int, width: Int, height: Int): BannerAxis {
    if (minOf(imageWidth, imageHeight, width, height) <= 0) return BannerAxis.UNAVAILABLE
    val excess = imageWidth.toLong() * height - imageHeight.toLong() * width
    return when {
        excess >= imageHeight -> BannerAxis.HORIZONTAL
        excess <= -imageWidth -> BannerAxis.VERTICAL
        else -> BannerAxis.NONE
    }
}

/** A strip contains several frames stacked vertically. Use one frame's aspect in the editor. */
internal fun bannerFrameHeight(name: String, height: Int): Int {
    val frames = Regex("\\.strip(\\d+)\\.jpg$", RegexOption.IGNORE_CASE)
        .find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 1
    return height / frames.coerceAtLeast(1)
}

/** Avoid putting the SMB host, folder or filename into the preference keys. */
internal fun bannerPictureId(library: String, namespace: String, path: String, file: File): String {
    val source = listOf(library, namespace, path, file.path, file.length().toString(), file.lastModified().toString()).joinToString("\u0000")
    val bytes = MessageDigest.getInstance("SHA-256").digest(source.toByteArray())
    return java.math.BigInteger(1, bytes).toString(16)
}

/** Settings for the device only. Offsets belong to each picture, source choice to its main cover. */
internal class BannerFramingPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("videos_banner_framing", Context.MODE_PRIVATE)

    fun alternativeFor(main: String): String? = prefs.getString("alt:$main", null)

    fun position(id: String) = BannerPosition(
        prefs.getInt("x:$id", 0).coerceIn(-100, 100),
        prefs.getInt("y:$id", 0).coerceIn(-100, 100),
    )

    fun save(main: String, selected: String, position: BannerPosition) {
        val edit = prefs.edit()
        if (selected == main) edit.remove("alt:$main") else edit.putString("alt:$main", selected)
        fun saveAxis(axis: String, value: Int) {
            if (value == 0) edit.remove("$axis:$selected")
            else edit.putInt("$axis:$selected", value.coerceIn(-100, 100))
        }
        saveAxis("x", position.x)
        saveAxis("y", position.y)
        edit.apply()
    }
}
