package com.deepak.videolibrary.ui

import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ui.BannerSize.BIGGER
import com.deepak.videolibrary.ui.BannerSize.STANDARD
import com.deepak.videolibrary.ui.BannerSize.XL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings > Videos banner > Phone and Tablet banner size (owner, 2026-12-17): Standard, Bigger and XL. */
class BannerSizeTest {
    /** How tall the banner is on Videos (or as a card), under the 88 dp of bars a phone has in Cinema Glass. */
    private fun tall(width: Int, height: Int, size: BannerSize, bleed: Boolean = true): Float =
        bannerHeight(width.dp, height.dp, bleed, rise = 88.dp, size = size).value

    @Test fun `on a phone held upright XL is a quarter taller, and the bars above count once`() {
        assertEquals((411 * 1.08f + 44f) * 1.25f + 88f, tall(411, 914, XL), 0.5f)
        assertTrue(tall(411, 914, XL) - tall(411, 914, BIGGER) in 1f..40f)
    }

    @Test fun `on a lower phone XL stops at 78 percent of the screen, bars included`() {
        assertEquals(860 * 0.78f, tall(411, 860, XL), 0.5f)
        assertTrue(tall(411, 860, XL) > tall(411, 860, BIGGER))
    }

    @Test fun `on a tablet held upright XL is 42 percent of the screen`() {
        assertEquals(1691 * 0.42f, tall(1056, 1691, XL), 0.5f)
    }

    @Test fun `on a tablet on its side XL stops at 78 percent of the screen or 40 dp over Bigger`() {
        assertEquals(1056 * 0.78f, tall(1691, 1056, XL), 0.5f)
        assertEquals(820 * 1.18f + 40f, tall(2600, 1600, XL), 0.5f)
    }

    @Test fun `where the limits are lower than Bigger XL is Bigger`() {
        // A short phone, a small tablet upright, and half of a tablet's screen beside another app.
        for ((width, height) in listOf(360 to 640, 700 to 1200, 845 to 1056)) {
            assertEquals("$width x $height", tall(width, height, BIGGER), tall(width, height, XL), 0.01f)
        }
    }

    @Test fun `a phone on its side has one height`() {
        for (size in BannerSize.entries) assertEquals(411 * 0.86f, tall(914, 411, size), 0.5f)
    }

    @Test fun `on every screen each size is at least as tall as the one before, and Standard is what it was`() {
        for (bleed in listOf(true, false)) for (width in 320..2600 step 40) for (height in 320..1700 step 20) {
            val (standard, bigger, xl) = BannerSize.entries.map { tall(width, height, it, bleed) }
            assertTrue("$width x $height", standard <= bigger && bigger <= xl)
            assertEquals(bannerHeight(width.dp, height.dp, bleed, 88.dp).value, standard, 0f)
        }
        assertEquals(STANDARD, BannerSize.entries.first())
    }
}
