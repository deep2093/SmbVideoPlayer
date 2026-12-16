package com.deepak.videolibrary.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.roundToLong

/*
 * The Videos banner (owner, 2026-12-15): a few videos shown large at the top of Videos, from the folders you tick. An
 * experiment with its own switch: while it is off, Videos looks as it always has.
 */

/** Which videos of the ticked folders the banner shows. */
enum class BannerOrder(val label: String) { NEWEST("Newest"), SHUFFLE("Shuffle") }

/**
 * Settings > Videos banner. [folders] are drive folders of this library; a ticked folder stands for every video in it
 * and in all the folders beneath it ("" is the whole drive).
 */
data class BannerSettings(
    val on: Boolean = false,
    val text: Boolean = true,
    val order: BannerOrder = BannerOrder.NEWEST,
    val folders: Set<String> = emptySet(),
    /** How tall it is where it has a phone's layout, and where it has a tablet's (owner, 2026-12-17). */
    val phoneSize: BannerSize = BannerSize.STANDARD,
    val tabletSize: BannerSize = BannerSize.STANDARD,
    /** Off: it moves on only when you swipe it (it still stays put with animations off or a screen reader on). */
    val turns: Boolean = true,
)

/** How many videos the banner turns through. */
internal const val BANNER_LIMIT = 5

/** How long each video stays before the banner turns to the next by itself, and how long the turn takes. */
internal const val BANNER_TURN_MS = 6_000L
internal const val BANNER_SLIDE_MS = 650

/**
 * Whether the banner turns by itself (owner, 2026-12-16: "banners doesnt move automatically"): not with the phone's
 * animations switched off ([animatorScale] 0), and not while a screen reader is exploring the screen by touch.
 */
internal fun bannerTurns(animatorScale: Float, screenReader: Boolean): Boolean = animatorScale > 0f && !screenReader

/** [bannerTurns] as this phone is set now. */
internal fun bannerTurnsByItself(context: Context): Boolean = bannerTurns(
    android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f),
    (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true,
)

/**
 * Swiping on past the last video: how far the finger has pulled on there, after one more move of it. [pulled] is the
 * sum so far, [draggedX] the whole move and [leftoverX] the part of it the banner could not turn with. On is to the
 * left, and to the right in right-to-left languages. A move back the other way starts the sum again.
 */
internal fun bannerPullOn(pulled: Float, draggedX: Float, leftoverX: Float, rightToLeft: Boolean): Float {
    val on = if (rightToLeft) 1f else -1f
    return if (draggedX * on < 0f) 0f else pulled + (leftoverX * on).coerceAtLeast(0f)
}

/** Settings > Videos banner > Phone banner size and Tablet banner size (owner, 2026-12-17). See [bannerHeight]. */
enum class BannerSize(val label: String) { STANDARD("Standard"), BIGGER("Bigger"), XL("XL") }

/** The size [saved] by its name. Until one is, what the "Bigger banner" switch both sizes replaced was set to. */
internal fun bannerSizeOf(saved: String?, wasLarge: Boolean): BannerSize =
    BannerSize.entries.firstOrNull { it.name == saved } ?: if (wasLarge) BannerSize.BIGGER else BannerSize.STANDARD

/** How much taller than Standard the banner is at Bigger and at XL. */
internal const val BANNER_LARGE = 1.18f
internal const val BANNER_XL = 1.25f

/** XL's limits: this share of the screen's height, and this much over Bigger. */
internal const val BANNER_XL_MOST = 0.78f
internal val BANNER_XL_OVER = 40.dp

/** XL on a tablet held upright: this share of the screen's height, and no other limit. */
internal const val BANNER_XL_UPRIGHT = 0.42f

/** The Folders row: what is ticked, in a few words. */
internal fun bannerSummary(folders: Set<String>): String = when {
    folders.isEmpty() -> "None"
    folders.size > 2 -> "${folders.size} folders"
    else -> folders.map { if (it.isEmpty()) "Whole drive" else it.substringAfterLast('/') }.sorted().joinToString(", ")
}

/** A file's name as a title, for a video with no matched title: no ending, dots and underscores as spaces. */
internal fun bannerTitleOf(fileName: String): String {
    val dot = fileName.lastIndexOf('.')
    if (dot == 0) return fileName
    val stem = if (dot > 0) fileName.substring(0, dot) else fileName
    return stem.replace('.', ' ').replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifEmpty { fileName }
}

/**
 * Shuffle (owner, 2026-12-16: "it should shuffle between whole selected folders not just few videos"; it used to be
 * the same five all day). Each time Videos opens the ticked folders' videos are put in a new order, and the banner
 * goes through that order a handful at a time: the next handful each time it has shown the last of one. At the end
 * of the order it makes a new one.
 */
internal fun newBannerShuffle(): Long = kotlin.random.Random.nextLong(1, 1_000_000)

/** The line under the title: year, studio and length, each only when known. */
internal fun bannerDetails(year: String?, studio: String?, durationMs: Long): List<String> = listOfNotNull(
    year?.trim()?.takeIf { it.isNotEmpty() },
    studio?.trim()?.takeIf { it.isNotEmpty() },
    durationMs.takeIf { it > 0 }?.let { ms ->
        val minutes = (ms / 60_000.0).roundToLong().coerceAtLeast(1)
        when {
            minutes < 60 -> "${minutes}m"
            minutes % 60 == 0L -> "${minutes / 60}h"
            else -> "${minutes / 60}h ${minutes % 60}m"
        }
    },
)

/**
 * "Banner dots that stretch": where the marker's back and front are for a [page] part-way between two dots. Its front
 * reaches the next dot over the first half of the way, and only then does its back let go of the last one.
 */
internal fun dotPillSpan(page: Float): Pair<Float, Float> {
    val from = floor(page)
    val way = page - from
    return (from + (way * 2f - 1f).coerceIn(0f, 1f)) to (from + (way * 2f).coerceIn(0f, 1f))
}

/** A video's title and details as the banner words them. */
internal data class BannerInfo(val title: String, val year: String? = null, val studio: String? = null)

/** The banner's settings, kept in their own small file. The ticked folders are kept per library ([library]). */
internal class BannerPrefs(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("videos_banner", Context.MODE_PRIVATE)

    fun load(library: String) = BannerSettings(
        on = prefs.getBoolean("on", false),
        text = prefs.getBoolean("text", true),
        order = if (prefs.getString("order", null) == BannerOrder.SHUFFLE.name) BannerOrder.SHUFFLE else BannerOrder.NEWEST,
        folders = prefs.getStringSet("folders:$library", null).orEmpty().toSet(),
        phoneSize = size("size_phone"),
        tabletSize = size("size_tablet"),
        turns = prefs.getBoolean("turns", true),
    )

    fun setOn(on: Boolean) = prefs.edit().putBoolean("on", on).apply()

    fun setText(text: Boolean) = prefs.edit().putBoolean("text", text).apply()

    /** "large" is the old switch. It is only read, so an older version of the app finds it as it was. */
    private fun size(key: String) = bannerSizeOf(prefs.getString(key, null), prefs.getBoolean("large", false))

    fun setPhoneSize(size: BannerSize) = prefs.edit().putString("size_phone", size.name).apply()

    fun setTabletSize(size: BannerSize) = prefs.edit().putString("size_tablet", size.name).apply()

    fun setTurns(turns: Boolean) = prefs.edit().putBoolean("turns", turns).apply()

    fun setOrder(order: BannerOrder) = prefs.edit().putString("order", order.name).apply()

    fun setFolders(library: String, folders: Set<String>) = prefs.edit().putStringSet("folders:$library", folders.map { it.trim('/') }.toSet()).apply()

    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.registerOnSharedPreferenceChangeListener(listener)

    fun forget(listener: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.unregisterOnSharedPreferenceChangeListener(listener)
}

/** The banner's settings for [library], kept up to date as they change in Settings. */
@Composable
internal fun rememberBannerSettings(library: String): State<BannerSettings> {
    val context = LocalContext.current
    val prefs = remember(context) { BannerPrefs(context) }
    val value = remember(prefs, library) { mutableStateOf(prefs.load(library)) }
    DisposableEffect(prefs, library) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> value.value = prefs.load(library) }
        prefs.listen(listener)
        onDispose { prefs.forget(listener) }
    }
    return value
}
