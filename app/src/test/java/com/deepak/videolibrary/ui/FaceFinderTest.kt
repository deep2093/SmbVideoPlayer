package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The expected numbers come from running the model's own file step by step, apart from this code (SMART-FRAMING.md). */
class FaceFinderTest {
    private val finder = FaceFinder(File("src/main/assets/yunet_2023mar.f32").readBytes())

    private fun pixels(width: Int, height: Int, rgb: (Int, Int) -> Triple<Int, Int, Int>) = IntArray(width * height) {
        val (r, g, b) = rgb(it % width, it / width)
        (255 shl 24) or (r and 255 shl 16) or (g and 255 shl 8) or (b and 255)
    }

    @Test fun everySizeGivesTheModelsOwnNumbers() {
        val levels = finder.levels(pixels(96, 64) { x, y -> Triple(x * 7 + y * 3, x * x + y, x * y) }, 96, 64)
        assertEquals(listOf(8, 16, 32), levels.map { it.stride })
        assertEquals(listOf(12 to 8, 6 to 4, 3 to 2), levels.map { it.columns to it.rows })
        fun check(level: Int, cell: Int, sure: Float, vararg box: Float) {
            val at = levels[level]
            assertEquals(sure, at.sureness(cell), sure * 0.002f)
            for (i in 0..3) assertEquals("level $level, cell $cell, number $i", box[i], at.box(cell, i), 0.0005f)
        }
        check(0, 0, 1.109854e-03f, 0.24401f, 0.24477f, 0.73432f, 1.0072f)
        check(0, 48, 2.380093e-03f, 0.54216f, 0.61409f, 1.03919f, 1.57264f)
        check(0, 95, 1.146489e-03f, 0.22835f, 0.01059f, 1.04596f, 1.17452f)
        check(1, 0, 6.864279e-03f, 0.47752f, 0.41791f, -0.09426f, 0.09597f)
        check(1, 23, 2.112099e-03f, 0.38693f, 0.41433f, -0.00781f, 0.04001f)
        check(2, 3, 3.387849e-03f, 0.87262f, 0.72577f, 0.86618f, 0.89643f)
        check(2, 5, 5.476645e-03f, 0.32722f, 0.75238f, 0.91567f, 0.91766f)
    }

    private fun painting(): IntArray {
        val rgb = checkNotNull(javaClass.getResourceAsStream("/painted-face-160x90.rgb")).readBytes()
        return pixels(160, 90) { x, y -> ((y * 160 + x) * 3).let { Triple(rgb[it].toInt(), rgb[it + 1].toInt(), rgb[it + 2].toInt()) } }
    }

    /** Vermeer's Girl with a Pearl Earring, high and to the left in a wide frame. 90 rows are no multiple of 32. */
    @Test fun aFaceIsFoundWhereItIs() {
        val face = finder.find(painting(), 160, 90).single()
        assertEquals(FACE[0], face.left, 0.002f)
        assertEquals(FACE[1], face.top, 0.002f)
        assertEquals(FACE[2], face.right, 0.002f)
        assertEquals(FACE[3], face.bottom, 0.002f)
    }

    @Test fun withoutASureFaceThereIsNone() {
        assertEquals(emptyList<BannerFace>(), finder.find(pixels(160, 90) { _, _ -> Triple(120, 90, 70) }, 160, 90))
        assertEquals(emptyList<BannerFace>(), finder.find(pixels(160, 90) { x, y -> Triple(x * 31 + y * 17, x * y, x xor y) }, 160, 90))
        assertEquals(emptyList<BannerFace>(), finder.find(IntArray(0), 0, 0))
        assertTrue(finder.find(painting(), 160, 90, least = 0.99f).isEmpty())
    }

    /** One after the other with the same finder: nothing is left over from the picture before. */
    @Test fun onePictureDoesNotChangeTheNext() {
        val first = finder.find(painting(), 160, 90)
        finder.find(pixels(64, 96) { x, y -> Triple(x * 4, y * 2, 200) }, 64, 96)
        assertEquals(first, finder.find(painting(), 160, 90))
    }

    private companion object { val FACE = floatArrayOf(0.1862f, 0.2366f, 0.2935f, 0.4909f) }
}
