package com.deepak.videolibrary.ui

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class BannerFramingTest {
    @Test fun layoutAndCropOnTheUltra() {
        val width = 1691.dp
        val height = 1056.dp
        assertEquals(675.84f, bannerHeight(width, height, true, 0.dp).value, 0.02f)
        assertEquals(797.49f, bannerHeight(width, height, true, 0.dp, true).value, 0.02f)
        assertEquals(BannerAxis.VERTICAL, bannerAxis(1920, 1080, 2960, 1396))
        assertEquals(BannerAxis.HORIZONTAL, bannerAxis(1920, 1080, 411, 664))
        assertEquals(BannerAxis.NONE, bannerAxis(1920, 1080, 1280, 720))
        assertEquals(BannerAxis.UNAVAILABLE, bannerAxis(0, -1, 1280, 720))
    }

    @Test fun sixtyPercentLowerMatchesTheTwentyPercentCropInThePreview() {
        val scaled = IntSize(1600, 900)
        val frame = IntSize(1600, 700)
        val center = BannerPosition().alignment
        assertEquals(Alignment.Center, center)
        assertEquals(-100, center.align(scaled, frame, LayoutDirection.Ltr).y)
        assertEquals(-40, BannerPosition(y = 60).alignment.align(scaled, frame, LayoutDirection.Ltr).y)
        assertEquals(0, BannerPosition(y = 100).alignment.align(scaled, frame, LayoutDirection.Ltr).y)
        assertEquals(-200, BannerPosition(y = -100).alignment.align(scaled, frame, LayoutDirection.Ltr).y)
    }

    @Test fun theImageCoversEveryEdgeAtAllOffsetsEvenWithInvalidPreferences() {
        for (direction in LayoutDirection.entries) {
            for (value in listOf(Int.MIN_VALUE, -101, -100, -37, 0, 60, 100, 101, Int.MAX_VALUE)) {
                val alignment = BannerPosition(value, value).alignment
                for (source in listOf(IntSize(313, 790), IntSize(921, 333), IntSize(313, 333))) {
                    val space = IntSize(313, 333)
                    val offset = alignment.align(source, space, direction)
                    assertTrue(offset.x in (space.width - source.width)..0)
                    assertTrue(offset.y in (space.height - source.height)..0)
                }
            }
        }
    }

    @Test fun aSavedHorizontalCropKeepsItsPhysicalDirectionAndLeavesTheVerticalCropAlone() {
        val alignment = BannerPosition(x = 50, y = -60).alignment
        for (direction in LayoutDirection.entries) {
            val offset = alignment.align(IntSize(1100, 700), IntSize(700, 700), direction)
            assertEquals(-100, offset.x)
            assertEquals(0, offset.y)
        }
    }

    @Test fun frameStripsUseTheShapeOfOneFrame() {
        assertEquals(720, bannerFrameHeight("frame.strip8.jpg", 5760))
        assertEquals(720, bannerFrameHeight("FRAME.STRIP2.JPG", 1440))
        assertEquals(720, bannerFrameHeight("frame.strip0.jpg", 720))
        assertEquals(720, bannerFrameHeight("frame.jpg", 720))
    }

    @Test fun identitiesAreScopedToLibraryShareVideoAndCoverWithoutWritingNames() {
        val file = File("private.jpg")
        val id = bannerPictureId("A", "host/share", "Films/One", file)
        assertFalse(id.contains("host") || id.contains("private") || id.contains("Films"))
        assertEquals(id, bannerPictureId("A", "host/share", "Films/One", file))
        assertNotEquals(id, bannerPictureId("B", "host/share", "Films/One", file))
        assertNotEquals(id, bannerPictureId("A", "host/share2", "Films/One", file))
        assertNotEquals(id, bannerPictureId("A", "host/share", "Films/Two", file))
        assertNotEquals(id, bannerPictureId("A", "host/share", "Films/One", File("other.jpg")))
    }
}
