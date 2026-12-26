package com.deepak.videolibrary.player

/**
 * The margin around the film in the picture the engine works on. The engine can leave a wrong line along the edge
 * of its picture, and its wrapper paints over the outermost [PAINTED] points of every finished picture to hide it.
 * So the film is laid into a picture that is [POINTS] larger on every side, the margin filled with the film's own
 * edge; the line and the painting-over then lie in the margin, and what is shown is read from inside it. No point
 * of the film is lost, and the picture on the screen keeps its size.
 */
internal object EngineMargin {
    /** The margin on every side, in points of the engine's picture (half as many in its colour planes). */
    const val POINTS = 8

    /** The outer points the engine's wrapper paints over (`edge` in native_svp_stream.cpp). */
    const val PAINTED = 6

    /** The engine's width or height for a [film] width or height. */
    fun engine(film: Int): Int = film + 2 * POINTS

    /** The film's point that lies at [point] of the engine's picture: its own inside the margin, its edge held outside. */
    fun filmPoint(point: Int, film: Int): Int = (point - POINTS).coerceIn(0, film - 1)

    /** Where the film's [point] lies in the engine's picture. */
    fun enginePoint(point: Int): Int = point + POINTS
}
