package com.deepak.videolibrary.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Owner, 2026-12-16: pages scroll under the bars at the top ("it should take full screen to scroll"), the banner can
 * be bigger and turns by itself, and "Clear glass" is an experiment only Cinema Glass and Cinema Droplet follow.
 */
class FullScreenAndClearGlassTest {
    @Test fun `the page's own header keeps the room at the top and a header inside it only while that one is away`() {
        val top = PageTop(90)
        val hub = Any()
        val folder = Any()
        top.join(folder, inside = true)
        assertTrue("alone, the header inside has the top to itself", top.leads(folder))
        top.join(hub, inside = false)
        assertTrue(top.leads(hub))
        assertFalse("under the page's own header it keeps no room of its own", top.leads(folder))
        // The page's header goes (a folder is opened in the hub) and comes back: it leads again, whoever joined first.
        top.leave(hub)
        assertTrue(top.leads(folder))
        top.join(hub, inside = false)
        assertTrue(top.leads(hub))
        assertFalse(top.leads(folder))
        top.leave(hub)
        top.leave(folder)
        assertFalse("gone, it leads nothing", top.leads(folder) || top.leads(hub))
    }

    @Test fun `only the first of two headers of one kind keeps the room`() {
        val top = PageTop(90)
        val first = Any()
        val second = Any()
        top.join(first, inside = false)
        top.join(second, inside = false)
        top.join(first, inside = false)
        assertTrue(top.leads(first))
        assertFalse(top.leads(second))
        top.leave(first)
        assertTrue(top.leads(second))
    }

    @Test fun `scrolling down lets the list up into the header's space and scrolling up only floats the header back in`() {
        // At the top of a list, a header 200 tall (bars' room and its own bar).
        var at = headerScroll(offset = 0f, push = 0f, height = 200f, scroll = -60f)
        assertEquals(HeaderMove(offset = -60f, push = -60f, used = -60f), at)
        // More than is left: all of it away, and only what was left of it used.
        at = headerScroll(at.offset, at.push, 200f, -500f)
        assertEquals(HeaderMove(-200f, -200f, -140f), at)
        // Up, in the middle of the list: the header floats back in, the list keeps the scroll and the whole screen.
        at = headerScroll(at.offset, at.push, 200f, 80f)
        assertEquals(HeaderMove(-120f, -200f, 0f), at)
        at = headerScroll(at.offset, at.push, 200f, 500f)
        assertEquals(HeaderMove(0f, -200f, 0f), at)
        // Down again: it slides away again and nothing is used, the space is already the list's.
        at = headerScroll(at.offset, at.push, 200f, -50f)
        assertEquals(HeaderMove(-50f, -200f, 0f), at)
        // The list reaches its top with scroll to spare: the space comes back, and the header with it.
        at = headerSettle(at.offset, at.push, left = 30f)
        assertEquals(HeaderMove(-50f, -170f, 30f), at)
        at = headerSettle(at.offset, at.push, left = 400f)
        assertEquals(HeaderMove(0f, 0f, 170f), at)
        // With the page's bar on the tabs' line nothing slides back in before the top of the list.
        assertEquals(HeaderMove(-200f, -200f, 0f), headerScroll(-200f, -200f, 200f, 80f, returns = false))
        assertEquals(HeaderMove(-120f, -120f, 80f), headerSettle(-200f, -200f, left = 80f))
        // What is in it never hides further than the space that has been given up.
        val hidden = headerSettle(offset = -200f, push = -200f, left = 120f)
        assertEquals(HeaderMove(-80f, -80f, 120f), hidden)
    }

    @Test fun `only what has floated back in over the list has the page's colour behind it`() {
        // A header 228 tall: 172 of room for the bars and a bar of 56.
        assertEquals(null, headerFloat(offset = 0f, push = 0f, height = 228f, room = 172f))
        assertEquals("slid away with its space", null, headerFloat(-228f, -228f, 228f, 172f))
        // The list has the whole screen and the bar is back: all of the bar, below the bars' room.
        assertEquals(172f..228f, headerFloat(0f, -228f, 228f, 172f))
        // Half way in: its lower half shows, from under the room.
        assertEquals(172f..200f, headerFloat(-28f, -228f, 228f, 172f))
        // Still wholly behind the bars' room: nothing to see yet.
        assertEquals(null, headerFloat(-60f, -228f, 228f, 172f))
        // The list has given back 30 of the space: that much of the bar is in its own place again.
        assertEquals(198f..228f, headerFloat(0f, -30f, 228f, 172f))
    }

    @Test fun `the page's title and buttons float beside the tabs, under them, or on a line of their own`() {
        // The owner's tablet, lying down and held upright, with the tabs at the top.
        assertEquals(TopLinePlace.BESIDE_TABS, topLinePlace(tabsAtTop = true, fullTop = true, width = 1691.dp))
        assertEquals(TopLinePlace.BESIDE_TABS, topLinePlace(tabsAtTop = true, fullTop = true, width = 1056.dp))
        assertTrue(topLineSide(1691.dp, dockWidth(namesBeside = true)) > 500.dp)
        // Too narrow for a title and buttons beside the tabs: under them.
        assertEquals(TopLinePlace.UNDER_TABS, topLinePlace(tabsAtTop = true, fullTop = true, width = 900.dp))
        assertEquals(TopLinePlace.UNDER_TABS, topLinePlace(tabsAtTop = true, fullTop = true, width = 411.dp))
        // The tabs at the bottom, on a tablet or a phone: a line of its own at the top.
        assertEquals(TopLinePlace.ALONE, topLinePlace(tabsAtTop = false, fullTop = true, width = 1691.dp))
        assertEquals(TopLinePlace.ALONE, topLinePlace(tabsAtTop = false, fullTop = true, width = 411.dp))
        // The other themes keep the bar in the page.
        assertEquals(TopLinePlace.NONE, topLinePlace(tabsAtTop = true, fullTop = false, width = 1691.dp))
        assertEquals(TopLinePlace.NONE, topLinePlace(tabsAtTop = false, fullTop = false, width = 411.dp))
        // The two ends and the tabs between them are the whole line.
        val side = topLineSide(1691.dp, 560.dp)
        assertEquals(1691f, (side * 2 + 560.dp + TOP_LINE_GAP * 2 + PAGE_MARGIN * 2).value, 0.01f)
    }

    @Test fun `a bar on the line is taken away only by the part of the page that put it there`() {
        val line = TopLine()
        val first = Any()
        val second = Any()
        val titled = androidx.compose.runtime.mutableStateOf(true)
        line.put(2, TopLineBar(first, {}, {}, titled))
        line.put(2, TopLineBar(second, {}, {}, titled))
        line.drop(2, first)
        assertSame("the newer bar stays", second, line.bar(2)?.owner)
        line.drop(2, second)
        assertEquals(null, line.bar(2))
        assertEquals(null, line.bar(3))
    }

    @Test fun `the bigger banner is about a fifth taller except on a screen too low for it`() {
        // The owner's tablet on its side, then a phone.
        assertEquals(1056 * 0.64f * BANNER_LARGE, bannerHeight(1691.dp, 1056.dp, bleed = true, rise = 90.dp, size = BannerSize.BIGGER).value, 0.5f)
        assertEquals((411 * 1.08f + 44f) * BANNER_LARGE + 30f, bannerHeight(411.dp, 914.dp, bleed = true, rise = 30.dp, size = BannerSize.BIGGER).value, 0.5f)
        // The card, where the banner is not the page's top.
        assertEquals(480 * BANNER_LARGE, bannerHeight(1691.dp, 1056.dp, bleed = false, rise = 0.dp, size = BannerSize.BIGGER).value, 0.5f)
        for ((width, height) in listOf(1691.dp to 1056.dp, 411.dp to 914.dp, 2600.dp to 1600.dp, 700.dp to 1200.dp)) for (bleed in listOf(true, false)) {
            assertTrue(bannerHeight(width, height, bleed, 0.dp, size = BannerSize.BIGGER) > bannerHeight(width, height, bleed, 0.dp))
        }
        // A phone on its side: the banner already has most of the height.
        assertEquals(bannerHeight(914.dp, 411.dp, bleed = true, rise = 0.dp), bannerHeight(914.dp, 411.dp, bleed = true, rise = 0.dp, size = BannerSize.BIGGER))
        // And off, nothing has changed.
        assertEquals(bannerHeight(1691.dp, 1056.dp, bleed = true, rise = 0.dp), bannerHeight(1691.dp, 1056.dp, bleed = true, rise = 0.dp, size = BannerSize.STANDARD))
    }

    @Test fun `the banner turns by itself unless animations are off or a screen reader is exploring`() {
        assertTrue(bannerTurns(animatorScale = 1f, screenReader = false))
        assertTrue(bannerTurns(animatorScale = 0.5f, screenReader = false))
        assertFalse(bannerTurns(animatorScale = 0f, screenReader = false))
        assertFalse(bannerTurns(animatorScale = 1f, screenReader = true))
        assertTrue("long enough to read a title", BANNER_TURN_MS >= 4_000)
    }

    @Test fun `clear glass thins every film in the liquid looks and leaves their words and colours alone`() {
        for (look in libraryThemes.filter { it.liquid }) {
            val clear = glassLook(look, glassOn = true, tinted = false, liquidTint = 0.48f, clear = true)
            assertTrue(look.id, clear.clear)
            assertEquals(look.id, CLEAR_FILM, clear.glassTint.alpha, 0.005f)
            assertTrue(look.id, lensTint(clear).alpha <= CLEAR_FILM)
            assertTrue(look.id, clear.lensBlur.value == 0f && clear.blurRadius < look.blurRadius)
            assertTrue(look.id, clear.card.alpha < look.card.alpha && clear.panelFill!!.alpha < look.panelFill!!.alpha)
            assertTrue("a brighter rim: the glass is its rim now", clear.rimStrength > look.rimStrength)
            // What is not glass stays: the page, the words, the accent, and what kind of look it is.
            assertEquals(look.background, clear.background)
            assertEquals(look.ink, clear.ink)
            assertEquals(look.accent, clear.accent)
            assertEquals(look.droplet, clear.droplet)
            assertTrue(clear.liquid && clear.lens)
            // The Tint slider does not reach it.
            assertEquals(clear, glassLook(look, glassOn = true, tinted = false, liquidTint = 1f, clear = true))
        }
    }

    @Test fun `clear glass is off until it is switched on and no other theme follows it`() {
        for (look in libraryThemes) {
            assertFalse(look.id, look.clear)
            assertFalse(look.id, glassLook(look, glassOn = true, tinted = false).clear)
        }
        for (look in libraryThemes.filterNot { it.liquid }) {
            assertSame(look.id, look, glassLook(look, glassOn = true, tinted = false, clear = true))
            assertEquals(look.id, glassLook(look, glassOn = true, tinted = true), glassLook(look, glassOn = true, tinted = true, clear = true))
        }
        // With the glass effect off there is no glass to clear.
        for (look in libraryThemes.filter { it.liquid }) {
            val solid = glassLook(look, glassOn = false, tinted = false, clear = true)
            assertFalse(solid.clear)
            assertEquals(glassLook(look, glassOn = false, tinted = false), solid)
        }
    }

    @Test fun `the rims of the splitting button fade with the movement and are whole at both ends`() {
        assertEquals(1f, dropRimAlpha(0f), 0.0001f)
        assertEquals(1f, dropRimAlpha(1f), 0.0001f)
        assertEquals(0f, dropRimAlpha(0.5f), 0.0001f)
        // A bounce past the end leaves them whole.
        assertEquals(1f, dropRimAlpha(1.08f), 0.0001f)
        // The glass is joined on the way, and not through the bounce at the end: out past the end and back a little.
        assertTrue(dropsJoined(0.02f) && dropsJoined(0.5f) && dropsJoined(0.9f))
        for (settling in listOf(0.975f, 0.993f, 1f, 1.08f)) assertFalse("at $settling", dropsJoined(settling))
        assertFalse("closed", dropsJoined(0f))
        // No step anywhere on the way: a hundredth of the movement never changes them by more than a twentieth.
        var at = 0f
        while (at < 1.1f) {
            assertTrue("at $at", kotlin.math.abs(dropRimAlpha(at + 0.01f) - dropRimAlpha(at)) <= 0.05f)
            at += 0.01f
        }
    }
}
