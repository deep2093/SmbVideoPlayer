package com.deepak.videolibrary.player

import java.nio.ByteBuffer

/**
 * A cheap mark of a picture, to tell a new finished picture from a repeat of the one before: 64 points of its
 * brightness, one from the middle of each field of an 8 by 8 grid over the whole picture. So what moves anywhere in
 * the picture is seen, in every size, and no point lies at an edge.
 */
internal object PictureMark {
    private const val GRID = 8

    /** Where point [k] (0 until 64, row by row) lies in a brightness plane of [width] by [height]. */
    fun at(k: Int, width: Int, height: Int): Int {
        val x = (2 * (k % GRID) + 1) * width / (2 * GRID)
        val y = (2 * (k / GRID) + 1) * height / (2 * GRID)
        return y * width + x
    }

    /** The mark of the picture whose brightness plane begins [pixels]. The buffer's own place is left alone. */
    fun of(pixels: ByteBuffer, width: Int, height: Int): Long {
        var mark = 17L
        for (k in 0 until GRID * GRID) mark = mark * 31 + pixels.get(at(k, width, height))
        return mark
    }
}
