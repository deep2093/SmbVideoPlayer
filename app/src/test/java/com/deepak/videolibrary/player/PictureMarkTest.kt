package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** The cheap mark that tells a new finished picture from a repeat: 64 points, spread over the whole picture. */
class PictureMarkTest {
    private val sizes = listOf(1920 to 960, 2560 to 1280, 1280 to 640, 1600 to 800, 1920 to 800, 2560 to 1440, 1920 to 1080, 3840 to 2160, 640 to 360, 128 to 128)

    /** In every size the points lie in eight columns and eight rows, one in each field of an 8 by 8 grid. */
    @Test fun thePointsLieInEveryColumnAndRowOfTheGrid() {
        for ((width, height) in sizes) {
            val points = (0 until 64).map { PictureMark.at(it, width, height) }
            assertEquals("$width x $height", 64, points.toSet().size)
            val fields = points.map { (it % width) * 8 / width to (it / width) * 8 / height }
            assertEquals("$width x $height: the fields", (0 until 8).flatMap { row -> (0 until 8).map { col -> col to row } }.toSet(), fields.toSet())
        }
    }

    /**
     * Away from the edges, where the engine's picture is a copy of its neighbour (six points wide): for every picture
     * of 128 points and more each way.
     */
    @Test fun noPointLiesAtAnEdge() {
        for ((width, height) in sizes) for (k in 0 until 64) {
            val x = PictureMark.at(k, width, height) % width
            val y = PictureMark.at(k, width, height) / width
            assertTrue("$width x $height point $k at $x, $y", x >= 6 && x < width - 6 && y >= 6 && y < height - 6)
        }
    }

    private fun picture(width: Int, height: Int, fill: Byte = 40) = ByteBuffer.allocateDirect(width * height * 3 / 2).apply { repeat(capacity()) { put(it, fill) } }

    @Test fun aPictureThatChangesAtOneOfThePointsHasAnotherMark() {
        val (width, height) = 1920 to 960
        val one = picture(width, height)
        val other = picture(width, height)
        other.put(PictureMark.at(37, width, height), 41)
        assertNotEquals(PictureMark.of(one, width, height), PictureMark.of(other, width, height))
        assertEquals(PictureMark.of(one, width, height), PictureMark.of(picture(width, height), width, height))
    }

    /** What moves in the middle of a picture is seen in every size, also where the height is a multiple of 64. */
    @Test fun aChangeInTheMiddleOfThePictureIsSeenInEverySize() {
        for ((width, height) in sizes) {
            val one = picture(width, height)
            val other = picture(width, height)
            // A bright square over the middle sixteenth of the picture.
            for (y in height * 3 / 8 until height * 5 / 8) for (x in width * 3 / 8 until width * 5 / 8) other.put(y * width + x, 200.toByte())
            assertNotEquals("$width x $height", PictureMark.of(one, width, height), PictureMark.of(other, width, height))
        }
    }

    /** Reading the mark leaves the picture's buffer where it was. */
    @Test fun theBufferIsNotMoved() {
        val buffer = picture(640, 360)
        buffer.position(5)
        PictureMark.of(buffer, 640, 360)
        assertEquals(5, buffer.position())
    }
}
