package com.deepak.videolibrary.ui

import androidx.compose.ui.unit.dp

/**
 * What lies over the banner's picture, in dp: the status bar, the tabs, the page's buttons, the title and the buttons
 * under it. All of it follows from the layout and nothing is measured on the screen: the same picture gets the same
 * place each time, known before it slides in. Scrolling and turning don't count.
 */
internal data class BannerGuides(
    val width: Float,
    val height: Float,
    val rise: Float,
    val status: Float,
    val topTabs: Boolean,
    val floatingLine: Boolean,
    val rtl: Boolean,
    val dots: Boolean,
    val fontScale: Float,
    val studio: StudioStyle?,
) {
    fun regions(text: Boolean): List<BannerObstruction> = buildList {
        val sugar = studio == StudioStyle.SUGAR_POP
        val dx = if (sugar) 18f else 0f
        val dy = if (sugar) rise + 66f else 0f
        val w = width - 2 * dx
        val h = height - dy - if (sugar) 42f else 0f
        if (w <= 0 || h <= 0) return@buildList
        // As parts of the picture itself, which Sugar Pop sets in from the banner's edges.
        fun area(l: Float, t: Float, r: Float, b: Float, weight: Float = 1f) {
            val left = if (rtl) width - r else l
            val right = if (rtl) width - l else r
            add(BannerObstruction((left - dx) / w, (t - dy) / h, (right - dx) / w, (b - dy) / h, weight))
        }
        val beside = tabNamesBeside((width - 32).dp)
        val strip = if (topTabs) topTabsStrip(beside).value else 0f
        val header = topLinePlace(topTabs, floatingLine, width.dp)
        val top = status.coerceIn(0f, rise.coerceAtLeast(0f))
        area(0f, 0f, width, top, 0.55f)
        if (topTabs) {
            val edge = maxOf(0f, (width - dockWidth(beside).value) / 2f - 6f)
            area(edge, top, width - edge, top + strip)
        }
        val lineTop = if (header == TopLinePlace.UNDER_TABS || header == TopLinePlace.NONE) top + strip else top
        // The two buttons at the end of the page's line are there with or without its title.
        area(width - if (width >= 700f) 126f else 110f, lineTop, width, lineTop + 64f)
        val covered = if (header == TopLinePlace.NONE) top + strip else lineTop + 64f
        if (rise > covered + 1) area(0f, covered, width, rise) // a notice above the library
        val wide = width >= 600f
        val bottom = height - if (dots) 44f else 0f
        val start = if (wide) 20f else (width - BUTTONS) / 2f
        area(start - 6f, bottom - 58f, start + BUTTONS + 6f, bottom + 6f)
        if (text || studio == StudioStyle.FIESTA) {
            val end = when {
                studio == StudioStyle.FIESTA && wide -> 460f
                wide -> 20f + (width - 40f) * 0.6f
                else -> width - 12f
            }
            val line = if (text) 1.12f * bannerTitleSize(wide, studio) * fontScale else 0f
            val ticket = if (studio == StudioStyle.FIESTA) 36f else 0f
            val words = bottom - 58f - ticket - if (text) 20f + line + 20f * fontScale else 0f
            area(12f, words, end, bottom - 52f)
            // A long title has a second line above the first. Most have not, so it counts for little.
            if (text) area(12f, words - line, end, words, 0.2f)
        }
        // The fade at the foot stays, words or not.
        area(0f, height * 0.78f, width, height, 0.28f)
    }

    private companion object {
        /** Play or Resume, and the round button beside it. */
        const val BUTTONS = 216f
    }
}
