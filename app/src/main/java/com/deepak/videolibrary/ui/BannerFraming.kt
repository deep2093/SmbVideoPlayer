package com.deepak.videolibrary.ui

import android.content.Context
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAbsoluteAlignment
import java.io.File
import java.security.MessageDigest

/** Percent of the room on either side of centre. Positive values move the picture right or down. */
internal data class BannerPosition(val x: Int = 0, val y: Int = 0) {
    val alignment: Alignment get() = bannerAlignment(x.toFloat(), y.toFloat())
}

/** The same with the steps in between, for a picture on its way to its place. */
internal fun bannerAlignment(x: Float, y: Float): Alignment = if (x == 0f && y == 0f) Alignment.Center else BiasAbsoluteAlignment(
    horizontalBias = -x.coerceIn(-100f, 100f) / 100f,
    verticalBias = -y.coerceIn(-100f, 100f) / 100f,
)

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

/** A missing axis follows automatic framing. An explicit zero is a deliberate centred crop. */
internal data class BannerPlacement(val x: Int? = null, val y: Int? = null) {
    fun resolve(automatic: BannerPosition) = BannerPosition(x ?: automatic.x, y ?: automatic.y)

    fun move(axis: BannerAxis?, value: Int) = when (axis) {
        BannerAxis.HORIZONTAL -> copy(x = value.coerceIn(-100, 100))
        BannerAxis.VERTICAL -> copy(y = value.coerceIn(-100, 100))
        else -> this
    }

    fun follows(axis: BannerAxis?) = when (axis) {
        BannerAxis.HORIZONTAL -> x == null
        BannerAxis.VERTICAL -> y == null
        else -> false
    }
}

/** Settings for the device only. Offsets belong to each picture, source choice to its main cover. */
internal class BannerFramingPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("videos_banner_framing", Context.MODE_PRIVATE)

    fun alternativeFor(main: String): String? = prefs.getString("alt:$main", null)

    // Existing versions only saved nonzero axes. Read them as overrides without a migration.
    fun placement(id: String): BannerPlacement {
        fun axis(key: String) = if (prefs.contains(key)) prefs.getInt(key, 0).coerceIn(-100, 100) else null
        return BannerPlacement(axis("x:$id"), axis("y:$id"))
    }

    fun save(main: String, selected: String, position: BannerPlacement) {
        val edit = prefs.edit()
        if (selected == main) edit.remove("alt:$main") else edit.putString("alt:$main", selected)
        fun saveAxis(axis: String, value: Int?) {
            if (value == null) edit.remove("$axis:$selected")
            else edit.putInt("$axis:$selected", value.coerceIn(-100, 100))
        }
        saveAxis("x", position.x)
        saveAxis("y", position.y)
        edit.apply()
    }
}
