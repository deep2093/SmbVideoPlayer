package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartBannerCropTest {
    private val tabs = BannerObstruction(0.33f, 0.05f, 0.67f, 0.12f)
    private val high = BannerFace(0.37f, 0.168f, 0.55f, 0.468f)
    private fun ultra(subject: BannerFace, vararg controls: BannerObstruction) =
        smartBannerPosition(1920, 1080, 2960, 1396, listOf(subject), controls.toList())

    @Test fun aHighFaceClearsTheTabsWithAboutSixtyPercentLowerOnTheUltra() {
        val offset = ultra(high, tabs)
        assertEquals(0, offset.x)
        assertTrue(offset.y in 58..66)
        val top = high.top * 1665f - (1665 - 1396) * (100 - offset.y) / 200f
        assertTrue(top > 1396f * tabs.bottom)
        // A face actually beside the tabs should keep the original composition.
        val beside = high.copy(left = 0.05f, right = 0.2f)
        assertEquals(ultra(beside), ultra(beside, tabs))
        assertTrue(ultra(beside, tabs).y < offset.y)
    }

    @Test fun aTitleOnTheLeftLiftsTheFaceOnlyOnThatSide() {
        val title = BannerObstruction(-0.05f, 0.65f, 0.35f, 1.02f)
        val left = BannerFace(0.10f, 0.40f, 0.30f, 0.64f)
        val right = left.copy(left = 0.7f, right = 0.9f)
        assertTrue(ultra(left, title).y < ultra(left).y)
        assertEquals(ultra(right), ultra(right, title))
    }

    @Test fun aRotationCanChangeTheMovableAxisUsingTheSameDetection() {
        val subject = BannerFace(0.16f, 0.08f, 0.32f, 0.42f)
        val wide = ultra(subject)
        val tall = smartBannerPosition(1920, 1080, 411, 664, listOf(subject), emptyList())
        assertTrue(wide.x == 0 && wide.y > 0)
        assertTrue(tall.x > 0 && tall.y == 0)
        assertEquals(wide, smartBannerPosition(640, 360, 1480, 698, listOf(subject), emptyList()))
    }

    @Test fun bothFacesRemainInViewRegardlessOfDetectionOrder() {
        val first = BannerFace(0.32f, 0.30f, 0.46f, 0.53f)
        val second = BannerFace(0.66f, 0.33f, 0.80f, 0.56f)
        fun group(a: BannerFace, b: BannerFace) =
            smartBannerPosition(1920, 1080, 1000, 1000, listOf(a, b), emptyList())
        val offset = group(first, second)
        assertEquals(offset, group(second, first))
        val visibleWidth = 1080f / 1920
        val start = (1 - visibleWidth) * (100 - offset.x) / 200
        assertTrue(start <= first.left && second.right <= start + visibleWidth)
        assertEquals(0, offset.y)
    }

    /** On a phone there is room for one of two faces: it shows one whole, not half of each. */
    @Test fun noFaceIsCutInHalfToShowPartOfAnother() {
        val left = BannerFace(0.14f, 0.3f, 0.30f, 0.6f)
        val right = BannerFace(0.62f, 0.3f, 0.78f, 0.6f)
        val x = smartBannerPosition(1920, 1080, 411, 664, listOf(left, right), emptyList()).x
        val across = 411f * 1080 / (664 * 1920f)
        val start = (1 - across) * (100 - x) / 200
        fun seen(face: BannerFace) = ((minOf(face.right, start + across) - maxOf(face.left, start)) / (face.right - face.left)).coerceIn(0f, 1f)
        val whole = listOf(left, right).map(::seen)
        assertTrue("$whole", whole.any { it > 0.99f } && whole.any { it < 0.01f })
    }

    /** The one in front is kept clear of the title, though that hides more of the two small ones behind. */
    @Test fun theLargestFaceCountsForMost() {
        val front = BannerFace(0.18f, 0.22f, 0.36f, 0.72f)
        val behind = listOf(BannerFace(0.5f, 0.1f, 0.58f, 0.28f), BannerFace(0.7f, 0.1f, 0.78f, 0.28f))
        val title = BannerObstruction(0f, 0.6f, 0.6f, 0.85f, 0.78f)
        assertTrue(ultra(front, title).y < 0)
        assertTrue(smartBannerPosition(1920, 1080, 2960, 1396, behind + front, listOf(title)).y < 0)
    }

    /** A crowd far behind someone does not pull the picture away from them. */
    @Test fun smallFacesInTheBackgroundDoNotCount() {
        val speaker = BannerFace(0.12f, 0.2f, 0.30f, 0.55f)
        val crowd = List(8) { BannerFace(0.60f + it * 0.04f, 0.6f, 0.63f + it * 0.04f, 0.68f) }
        fun phone(vararg faces: BannerFace) = smartBannerPosition(1920, 1080, 411, 664, faces.toList(), emptyList())
        assertEquals(phone(speaker), phone(speaker, *crowd.toTypedArray()))
        assertTrue(phone(speaker).x > 0)
        assertTrue(phone(*crowd.toTypedArray()).x < 0)
    }

    @Test fun emptyInvalidOrAlreadyWellComposedPicturesStayCentered() {
        val center = BannerPosition()
        assertEquals(center, smartBannerPosition(1920, 1080, 411, 664, emptyList(), listOf(tabs)))
        assertEquals(center, smartBannerPosition(1920, 1080, 1280, 720, listOf(high), listOf(tabs)))
        assertEquals(center, smartBannerPosition(-1, 1080, 411, 0, listOf(high), listOf(tabs)))
        assertEquals(center, ultra(high.copy(top = Float.NaN)))
        assertEquals(center, ultra(high.copy(bottom = 0f)))
        assertEquals(center, ultra(high.copy(left = 1.2f, right = 1.3f)))
        assertEquals(center, ultra(BannerFace(0.4f, 0.3f, 0.6f, 0.6f), tabs))
        assertEquals(ultra(high), ultra(high, tabs.copy(weight = Float.NaN), tabs.copy(weight = -1f)))
    }

    @Test fun impossibleFramingStaysInsideTheAvailableCrop() {
        val edge = BannerFace(-0.05f, 0.01f, 0.65f, 0.71f)
        assertEquals(BannerPosition(y = 100), ultra(edge))
        for (height in listOf(1, 200, 600, 1090, 3000)) {
            val position = smartBannerPosition(1920, 1080, 996, height, listOf(high, edge), listOf(tabs))
            assertTrue(position.x in -100..100 && position.y in -100..100)
            assertTrue(position.x == 0 || position.y == 0)
        }
    }
}
