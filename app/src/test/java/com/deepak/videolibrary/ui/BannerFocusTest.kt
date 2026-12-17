package com.deepak.videolibrary.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class BannerFocusTest {
    @get:Rule val folder = TemporaryFolder()
    private val focus = BannerFocus(1280, 720, listOf(BannerFace(0.33f, 0.1f, 0.61f, 0.52f)))

    @Test fun aPictureIsLookedAtOnce() = runBlocking {
        val dir = folder.newFolder()
        val cache = BannerFocusCache(dir)
        val looks = AtomicInteger(0)
        val results = List(8) { async(Dispatchers.Default) { cache.get("abc") { looks.incrementAndGet(); focus } } }.awaitAll()
        assertTrue(results.all { it == focus })
        assertEquals(1, looks.get())
        assertEquals(focus, cache.peek("abc"))
        // Another day: read back, and only numbers were kept.
        val later = BannerFocusCache(dir)
        assertNull(later.peek("abc"))
        assertEquals(focus, later.saved("abc"))
        assertEquals(focus, later.get("abc") { error("looked at again") })
        assertEquals(listOf("abc"), dir.list().orEmpty().toList())
        assertEquals(28L, File(dir, "abc").length())
    }

    @Test fun noFaceIsAnAnswerToo_butAFailureOrADamagedFileIsTriedAgain() = runBlocking {
        val dir = folder.newFolder()
        val cache = BannerFocusCache(dir)
        val none = focus.copy(faces = emptyList())
        assertNull(cache.get("123") { null })
        assertEquals(none, cache.get("123") { none })
        assertEquals(none, BannerFocusCache(dir).get("123") { error("looked at again") })
        cache.get("124") { focus }
        File(dir, "124").writeText("partial")
        assertNull(BannerFocusCache(dir).saved("124"))
        assertEquals(none, BannerFocusCache(dir).get("124") { none })
    }

    @Test fun onlySoManyAreKept() = runBlocking {
        val dir = folder.newFolder()
        val cache = BannerFocusCache(dir, 2)
        for (n in 1..7) cache.get(n.toString()) { focus }
        assertEquals(2, dir.listFiles()!!.size)
        assertNull(cache.peek("1"))
        val gone = (1..7).first { !File(dir, it.toString()).exists() }
        assertEquals(focus, BannerFocusCache(dir, 2).get(gone.toString()) { focus })
        assertEquals(2, dir.listFiles()!!.size)
    }

    @Test fun aPlaceSetByHandWins_theMiddleToo() {
        val middle = BannerPlacement().move(BannerAxis.VERTICAL, 0)
        assertFalse(middle.follows(BannerAxis.VERTICAL))
        assertTrue(middle.follows(BannerAxis.HORIZONTAL))
        assertEquals(BannerPosition(65, 0), middle.resolve(BannerPosition(65, 80)))
        assertEquals(BannerPosition(-100, 0), middle.move(BannerAxis.HORIZONTAL, -150).resolve(BannerPosition()))
        assertEquals(BannerPosition(65, 80), BannerPlacement().resolve(BannerPosition(65, 80)))
    }

    private val tablet = BannerGuides(1691f, 797.49f, 98f, 34f, topTabs = true, floatingLine = true, rtl = false, dots = true, fontScale = 1f, studio = null)

    @Test fun theTabsTheTitleAndRightToLeftCount() {
        val high = listOf(BannerFace(0.37f, 0.168f, 0.55f, 0.468f))
        fun y(guides: BannerGuides) = smartBannerPosition(1920, 1080, 2960, 1396, high, guides.regions(true)).y
        assertTrue(y(tablet) > y(tablet.copy(topTabs = false)))
        val left = tablet.regions(true)
        val right = tablet.copy(rtl = true).regions(true)
        assertEquals(left.size - 2, tablet.regions(false).size)
        for (i in left.indices) {
            assertEquals(1f - left[i].left, right[i].right, 0.001f)
            assertEquals(left[i].top, right[i].top, 0.001f)
        }
        assertTrue(tablet.copy(width = 0f).regions(true).isEmpty())
    }

    /** One line of the title for sure, and a second lightly: never measured, so no title moves the picture. */
    @Test fun theTitleHasRoomForItsLines() {
        for (guides in listOf(tablet, tablet.copy(fontScale = 1.6f), tablet.copy(width = 411f, height = 586f, topTabs = false))) {
            val line = 1.12f * (if (guides.width >= 600f) 36f else 28f) * guides.fontScale
            val second = guides.regions(true).single { it.weight == 0.2f }
            val first = guides.regions(true).single { it.weight == 1f && it.left == second.left }
            assertEquals(second.bottom, first.top, 0.0001f)
            assertEquals(line, (second.bottom - second.top) * guides.height, 0.1f)
            assertTrue((first.bottom - first.top) * guides.height >= line + 20f)
        }
    }

    /** The owner's title font is set a bit smaller (2026-12-18); the themes with a font of their own keep their size. */
    @Test fun theTitleIsSmallerWhereItsFontChanged() {
        assertEquals(listOf(36, 28), listOf(true, false).map { bannerTitleSize(it, null) })
        for (studio in StudioStyle.entries) assertEquals(listOf(44, 34), listOf(true, false).map { bannerTitleSize(it, studio) })
    }

    @Test fun itIsOnFromTheStartAndFoundInSettings() {
        assertTrue(BannerSettings().smartFraming)
        assertFalse(BannerSettings().large)
        assertEquals("Banner", searchSettings("smart framing").single().page)
    }
}
