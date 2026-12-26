package com.deepak.videolibrary.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The engine works on a picture with a margin around the film. The engine's wrapper paints over the outermost points
 * of every finished picture; with the margin that lies outside the film, and the film's own edges stay as they are.
 */
class EngineMarginTest {
    private val sizes = listOf(1600 to 900, 1920 to 1080, 1920 to 960, 1280 to 720)

    /** A made-up film picture: a frame one point wide, and inside it a strong gradient towards every edge. */
    private fun film(width: Int, height: Int) = IntArray(width * height) { i ->
        val x = i % width
        val y = i / width
        if (x == 0 || y == 0 || x == width - 1 || y == height - 1) 255 else (x * 7 + y * 13) % 200
    }

    /** What the engine's wrapper does to the brightness of every finished picture (native_svp_stream.cpp): the outer points become copies. */
    private fun paintedOver(picture: IntArray, width: Int, height: Int): IntArray {
        val out = picture.copyOf()
        val edge = EngineMargin.PAINTED
        for (y in 0 until height) {
            for (x in 0 until edge) { out[y * width + x] = out[y * width + edge]; out[y * width + width - 1 - x] = out[y * width + width - edge - 1] }
        }
        for (y in 0 until edge) for (x in 0 until width) {
            out[y * width + x] = out[edge * width + x]
            out[(height - 1 - y) * width + x] = out[(height - 1 - edge) * width + x]
        }
        return out
    }

    /** The film laid into the engine's picture by the app's rule, and read back out of it. The engine itself is left out. */
    private fun throughTheEngine(film: IntArray, width: Int, height: Int): IntArray {
        val wide = EngineMargin.engine(width)
        val high = EngineMargin.engine(height)
        val engine = IntArray(wide * high) { i -> film[EngineMargin.filmPoint(i / wide, height) * width + EngineMargin.filmPoint(i % wide, width)] }
        val finished = paintedOver(engine, wide, high)
        return IntArray(width * height) { i -> finished[EngineMargin.enginePoint(i / width) * wide + EngineMargin.enginePoint(i % width)] }
    }

    /** Without a margin the film's frame and the points beside it are painted over: the line at the edges. */
    @Test fun withoutAMarginTheFilmsEdgesArePaintedOver() {
        for ((width, height) in sizes) {
            val film = film(width, height)
            val shown = paintedOver(film, width, height)
            assertFalse("${width}x$height", film.contentEquals(shown))
            assertEquals("${width}x$height: the frame's corner is gone", film[6 * width + 6], shown[0])
        }
    }

    @Test fun withTheMarginEveryPointOfTheFilmComesBackAsItWas() {
        for ((width, height) in sizes) {
            val film = film(width, height)
            assertArrayEquals("${width}x$height", film, throughTheEngine(film, width, height))
        }
    }

    /** The margin holds the film's own edge: no black comes in beside the film. */
    @Test fun theMarginIsFilledWithTheFilmsOwnEdge() {
        assertEquals(0, EngineMargin.filmPoint(0, 1920))
        assertEquals(0, EngineMargin.filmPoint(EngineMargin.POINTS, 1920))
        assertEquals(1, EngineMargin.filmPoint(EngineMargin.POINTS + 1, 1920))
        assertEquals(1919, EngineMargin.filmPoint(EngineMargin.engine(1920) - 1, 1920))
        assertEquals(1919, EngineMargin.filmPoint(EngineMargin.POINTS + 1919, 1920))
    }

    /** Two clean points lie between what is painted over and the film: what the sharp enlarging filter reads beyond an edge. */
    @Test fun theMarginIsWiderThanWhatIsPaintedOverByTheFiltersReach() =
        assertTrue(EngineMargin.POINTS - EngineMargin.PAINTED >= 2)

    /** The colour planes are half as large, and half as much of them is painted over: one clean point stays, which is what their reading takes. */
    @Test fun inTheColourPlanesOneCleanPointStaysBesideTheFilm() =
        assertTrue(EngineMargin.POINTS / 2 - EngineMargin.PAINTED / 2 >= 1)

    /** The engine takes even sizes, and its colour planes are half as large: the margin keeps both whole. */
    @Test fun theEnginesSizesStayInFours() {
        for ((width, height) in sizes + (1212 to 2144) + (2560 to 1280) + (4 to 4)) {
            assertEquals(0, EngineMargin.engine(width) % 4)
            assertEquals(0, EngineMargin.engine(height) % 4)
        }
        assertEquals(0, EngineMargin.POINTS % 4)
    }
}
