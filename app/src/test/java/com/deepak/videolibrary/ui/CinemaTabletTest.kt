package com.deepak.videolibrary.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cinema Glass and Cinema Droplet on a tablet (owner, 2026-12-16): where the tabs go, where the shrunk bar goes, how
 * tall the banner is and how far it runs up, how soft the glass is, and that Cinema Droplet is a theme of its own.
 */
class CinemaTabletTest {
    @Test fun `until a place is chosen the bar is at the top only in a liquid look on a tablet`() {
        assertTrue(tabsAtTop(null, liquid = true, width = 1691.dp, height = 1056.dp))
        assertTrue(tabsAtTop(null, liquid = true, width = 1056.dp, height = 1691.dp))
        assertFalse("the other themes", tabsAtTop(null, liquid = false, width = 1691.dp, height = 1056.dp))
        assertFalse("a phone", tabsAtTop(null, liquid = true, width = 411.dp, height = 914.dp))
        assertFalse("a phone on its side", tabsAtTop(null, liquid = true, width = 914.dp, height = 411.dp))
        assertFalse("a saved word that means nothing", tabsAtTop("SIDE", liquid = false, width = 411.dp, height = 914.dp))
    }

    @Test fun `the place chosen in settings is followed in every theme on every screen`() {
        for (liquid in listOf(true, false)) for ((width, height) in listOf(411.dp to 914.dp, 914.dp to 411.dp, 1691.dp to 1056.dp)) {
            assertTrue(tabsAtTop(BAR_TOP, liquid, width, height))
            assertFalse(tabsAtTop(BAR_BOTTOM, liquid, width, height))
        }
    }

    @Test fun `at the top names go beside symbols only where there is room and the strip is as tall as the bar needs`() {
        assertFalse("a phone", tabNamesBeside(411.dp - 32.dp))
        assertTrue("a tablet", tabNamesBeside(1056.dp - 32.dp))
        assertTrue(topTabsStrip(namesBeside = true) < topTabsStrip(namesBeside = false))
        // Names under symbols: the bar is as tall as it is at the bottom (56dp tabs, 6dp of glass round them).
        assertTrue(topTabsStrip(namesBeside = false) >= 68.dp)
        assertTrue(topTabsStrip(namesBeside = true) >= 56.dp)
        assertTrue(dockWidth(namesBeside = true) > dockWidth(namesBeside = false))
        assertEquals(428.dp, dockWidth(namesBeside = false))
    }

    @Test fun `the whole bar lies in the middle and the pill goes to the corner`() {
        assertEquals(500, dockStart(slack = 1000f, shrink = 0f))
        assertEquals(250, dockStart(slack = 1000f, shrink = 0.5f))
        assertEquals(0, dockStart(slack = 1000f, shrink = 1f))
        // A phone: the bar is as wide as its place, so it never moves.
        for (shrink in listOf(0f, 0.3f, 1f)) assertEquals(0, dockStart(slack = 0f, shrink = shrink))
        // A spring may overshoot either end.
        assertEquals(0, dockStart(slack = 1000f, shrink = 1.08f))
        assertEquals(500, dockStart(slack = 1000f, shrink = -0.05f))
    }

    @Test fun `as a card the banner is as tall as it always was`() {
        assertEquals(444.dp.value, bannerHeight(411.dp, 914.dp, bleed = false, rise = 0.dp).value, 0.5f)
        assertEquals(480.dp, bannerHeight(1691.dp, 1056.dp, bleed = false, rise = 0.dp))
        assertEquals(300.dp, bannerHeight(200.dp, 914.dp, bleed = false, rise = 0.dp))
    }

    @Test fun `on a phone's page the banner takes in the top bar and what it runs up behind`() {
        assertEquals((411 * 1.08f + 44f + 30f), bannerHeight(411.dp, 914.dp, bleed = true, rise = 30.dp).value, 0.5f)
        assertEquals((411 * 1.08f + 44f), bannerHeight(411.dp, 914.dp, bleed = true, rise = 0.dp).value, 0.5f)
    }

    @Test fun `on a tablet's page the banner is the smaller of the width's and the height's share`() {
        // Lying down: 64% of the height is the smaller. Standing: 42.5% of the width, held to the least it may be.
        assertEquals(1056 * 0.64f, bannerHeight(1691.dp, 1056.dp, bleed = true, rise = 90.dp).value, 0.5f)
        assertEquals(1056 * 0.425f, bannerHeight(1056.dp, 1691.dp, bleed = true, rise = 90.dp).value, 0.5f)
        assertEquals(440.dp, bannerHeight(700.dp, 1200.dp, bleed = true, rise = 0.dp))
        assertEquals(820.dp, bannerHeight(2600.dp, 1600.dp, bleed = true, rise = 0.dp))
        // Taller than the card it replaces there (owner: "make it bigger on tab").
        assertTrue(bannerHeight(1691.dp, 1056.dp, bleed = true, rise = 0.dp) > bannerHeight(1691.dp, 1056.dp, bleed = false, rise = 0.dp))
        // A phone on its side: most of the screen, never more than the screen.
        val low = bannerHeight(914.dp, 411.dp, bleed = true, rise = 0.dp)
        assertEquals(411 * 0.86f, low.value, 0.5f)
        assertTrue(low < 411.dp)
    }

    @Test fun `the banner runs up only when the page starts right under the status bar or the tabs`() {
        assertEquals(63, bannerRise(bleed = true, pageTop = 63, statusBar = 63))
        assertEquals(63, bannerRise(bleed = true, pageTop = 63, statusBar = 63 + 168))
        assertEquals(231, bannerRise(bleed = true, pageTop = 231, statusBar = 63 + 168))
        assertEquals("a notice lies between", 0, bannerRise(bleed = true, pageTop = 140, statusBar = 63))
        assertEquals("no banner", 0, bannerRise(bleed = false, pageTop = 63, statusBar = 63))
        assertEquals("not yet placed", 0, bannerRise(bleed = true, pageTop = 0, statusBar = 63))
    }

    @Test fun `cinema glass is only lightly blurred until the blur slider is turned up`() {
        val cinema = themeFamilies.first { it.key == "CINEMA_GLASS" }.night
        assertEquals(3.dp, lensBlurAt(cinema.lensBlur, cinema.blurRadius, 1f))
        assertEquals(0.dp, lensBlurAt(cinema.lensBlur, cinema.blurRadius, 0f))
        assertEquals(1.5.dp, lensBlurAt(cinema.lensBlur, cinema.blurRadius, 0.5f))
        // The slider's upper end is the thick frost it used to start at.
        assertEquals(cinema.blurRadius, lensBlurAt(cinema.lensBlur, cinema.blurRadius, 2f))
        assertEquals(cinema.blurRadius, lensBlurAt(cinema.lensBlur, cinema.blurRadius, 9f))
        var last = (-1).dp
        for (step in 0..20) {
            val now = lensBlurAt(cinema.lensBlur, cinema.blurRadius, step / 10f)
            assertTrue("step $step", now >= last)
            last = now
        }
    }

    @Test fun `the other themes' bars blur exactly as they did`() {
        libraryThemes.filterNot { it.liquid }.forEach { look ->
            assertEquals(look.id, Dp.Unspecified, look.lensBlur)
            assertEquals(look.id, look.blurRadius, lensBlurAt(look.lensBlur, look.blurRadius, 1f))
        }
    }

    @Test fun `cinema droplet is a theme of its own beside cinema glass`() {
        assertEquals(13, themeFamilies.size)
        assertEquals(listOf("CINEMA_GLASS", "CINEMA_DROPLET"), themeFamilies.slice(6..7).map { it.key })
        val glass = themeFamilies.first { it.key == "CINEMA_GLASS" }
        val droplet = themeFamilies.first { it.key == "CINEMA_DROPLET" }
        listOf(droplet.day, droplet.night).forEach { look ->
            assertTrue(look.id, look.droplet && look.liquid && look.glass && look.lens)
        }
        listOf(glass.day, glass.night).forEach { look -> assertTrue(look.id, look.liquid && !look.droplet) }
        // Only Lagoon Glass joins the two liquid themes.
        assertEquals(setOf("CINEMA_GLASS", "CINEMA_DROPLET", "LAGOON_GLASS"), themeFamilies.filter { it.day.liquid || it.night.liquid }.map { it.key }.toSet())
        assertEquals(libraryThemes.size, libraryThemes.map { it.id }.toSet().size)
        // The same colours: only the bar differs.
        assertEquals(glass.night.background, droplet.night.background)
        assertEquals(glass.day.glassTint, droplet.day.glassTint)
    }
}
