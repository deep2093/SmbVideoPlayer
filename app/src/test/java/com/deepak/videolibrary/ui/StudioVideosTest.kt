package com.deepak.videolibrary.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioVideosTest {
    private fun inset(
        style: StudioStyle? = StudioStyle.NIGHTWAVE,
        widthDp: Int = 390,
        riseDp: Int = 24,
        text: Boolean = true,
        fontScale: Float = 1f,
        size: BannerSize = BannerSize.STANDARD,
    ) = studioPosterInset(
        style, widthDp.dp,
        bannerHeight(widthDp.dp, 780.dp, bleed = true, rise = riseDp.dp, size = size),
        riseDp.dp, text, fontScale,
    )

    @Test fun onlyNightwaveUsesThePosterCrop() {
        assertEquals(0.dp, inset(null))
        for (style in StudioStyle.entries) {
            if (style != StudioStyle.NIGHTWAVE) assertEquals(0.dp, inset(style))
        }
        val gutter = inset()
        assertTrue(gutter > 0.dp)
        assertTrue(390.dp - gutter * 2 >= 126.dp)
    }

    @Test fun fullBleedArtworkKeepsTheControlsVisibleWhenThereIsNoRoomForPosters() {
        assertEquals(0.dp, inset(widthDp = 320))
        assertEquals(0.dp, inset(widthDp = 800))
        assertEquals(0.dp, inset(widthDp = 350, fontScale = 2f))
        assertTrue(inset(widthDp = 350, fontScale = 2f, text = false) > 0.dp)
    }

    @Test fun statusBarsDontChangeTheCropAndBiggerBannersCanUseMoreArt() {
        assertEquals(inset(riseDp = 0).value, inset(riseDp = 48).value, 0.01f)
        assertTrue(inset(size = BannerSize.BIGGER) < inset())
    }

    @Test fun nightwavesPostersHaveTheirRoomAtXlToo() {
        assertTrue(inset(size = BannerSize.XL) > 0.dp)
        assertTrue("no smaller than at Bigger", inset(size = BannerSize.XL) <= inset(size = BannerSize.BIGGER))
    }
}
