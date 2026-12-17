package com.deepak.videolibrary.ui

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.sqrt

/** Where a face is, as parts of the picture's width and height from its left and top edge. */
internal data class BannerFace(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Finds faces in a picture, all on this device: YuNet (OpenCV Zoo, MIT), a network of 51,000 numbers made for this one
 * task, worked out here in plain Kotlin. With OpenCV itself the app would be 23 MB larger and carry a second copy of a
 * library the player also brings. See SMART-FRAMING.md for how it was checked against OpenCV.
 *
 * [weights] is assets/yunet_2023mar.f32, written by tools/yunet/export_weights.py. Not for two threads at once.
 */
internal class FaceFinder(weights: ByteArray) {
    private val numbers = FloatArray(weights.size / 4).also {
        ByteBuffer.wrap(weights).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it)
    }
    private var at = 0

    /** One value for each of [channels] at each place, channel after channel. */
    private class Plane(val channels: Int, val width: Int, val height: Int) {
        val size = width * height
        val values = FloatArray(channels * size)
    }

    /** What the network says about each [stride] x [stride] square of the picture. */
    class Level internal constructor(val stride: Int, val columns: Int, val rows: Int, private val kind: FloatArray, private val boxes: FloatArray, private val sure: FloatArray) {
        private fun part(x: Float) = 1f / (1f + exp(-x))

        /** 0 to 1: how sure it is that a face has its middle here. */
        fun sureness(cell: Int) = sqrt(part(kind[cell]) * part(sure[cell]))

        /** 0 and 1: the middle, in squares from this one's corner. 2 and 3: the width and height, as powers of e. */
        fun box(cell: Int, number: Int) = boxes[number * columns * rows + cell]
    }

    /** The faces it is sure of by at least [least], the surest first. [pixels] are ARGB, row after row. */
    fun find(pixels: IntArray, width: Int, height: Int, least: Float = SURE): List<BannerFace> {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return emptyList()
        // Left, top, right and bottom in pixels, and how sure.
        val found = ArrayList<FloatArray>()
        for (level in levels(pixels, width, height)) {
            for (cell in 0 until level.columns * level.rows) {
                val sure = level.sureness(cell)
                if (sure < least) continue
                val x = (cell % level.columns + level.box(cell, 0)) * level.stride
                val y = (cell / level.columns + level.box(cell, 1)) * level.stride
                val w = exp(level.box(cell, 2)) * level.stride / 2
                val h = exp(level.box(cell, 3)) * level.stride / 2
                found += floatArrayOf(x - w, y - h, x + w, y + h, sure)
            }
        }
        // Squares next to each other find the same face: the surest one stands.
        val kept = ArrayList<FloatArray>()
        for (face in found.sortedByDescending { it[4] }) if (kept.none { same(it, face) }) kept += face
        return kept.map {
            BannerFace(
                (it[0] / width).coerceIn(0f, 1f), (it[1] / height).coerceIn(0f, 1f),
                (it[2] / width).coerceIn(0f, 1f), (it[3] / height).coerceIn(0f, 1f),
            )
        }.filter { it.right > it.left && it.bottom > it.top }
    }

    private fun same(a: FloatArray, b: FloatArray): Boolean {
        val w = minOf(a[2], b[2]) - maxOf(a[0], b[0])
        val h = minOf(a[3], b[3]) - maxOf(a[1], b[1])
        if (w <= 0 || h <= 0) return false
        val shared = w * h
        return shared > 0.3f * ((a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - shared)
    }

    internal fun levels(pixels: IntArray, width: Int, height: Int): List<Level> {
        at = 0
        // It halves the picture five times, so the sides are filled up with black to a multiple of 32.
        val picture = Plane(3, (width + 31) / 32 * 32, (height + 31) / 32 * 32)
        for (y in 0 until height) for (x in 0 until width) {
            val pixel = pixels[y * width + x]
            val place = y * picture.width + x
            picture.values[place] = (pixel and 255).toFloat()
            picture.values[picture.size + place] = (pixel shr 8 and 255).toFloat()
            picture.values[2 * picture.size + place] = (pixel shr 16 and 255).toFloat()
        }
        var x = halved(unit(first(picture), 16))
        x = halved(unit(unit(unit(unit(x, 16), 32), 32), 64))
        val near = unit(unit(x, 64), 64)
        val middle = unit(unit(halved(near), 64), 64)
        val large = unit(unit(unit(halved(middle), 64), 64), 64)
        val medium = unit(added(middle, large), 64)
        val small = unit(added(near, medium), 64)
        val sizes = listOf(small, medium, large)
        val kinds = sizes.map { pair(it, 1) }
        val boxes = sizes.map { pair(it, 4) }
        val sure = sizes.map { pair(it, 1) }
        return sizes.indices.map { Level(8 shl it, sizes[it].width, sizes[it].height, kinds[it].values, boxes[it].values, sure[it].values) }
    }

    /** The only full 3 x 3 convolution, in steps of two, on the picture itself. */
    private fun first(from: Plane): Plane {
        val to = Plane(16, from.width / 2, from.height / 2)
        val bias = at + 16 * 3 * 9
        for (out in 0 until 16) {
            for (y in 0 until to.height) for (x in 0 until to.width) {
                var sum = numbers[bias + out]
                for (channel in 0 until 3) for (dy in 0..2) {
                    val row = y * 2 + dy - 1
                    if (row < 0 || row >= from.height) continue
                    for (dx in 0..2) {
                        val column = x * 2 + dx - 1
                        if (column < 0 || column >= from.width) continue
                        sum += numbers[at + (out * 3 + channel) * 9 + dy * 3 + dx] * from.values[channel * from.size + row * from.width + column]
                    }
                }
                to.values[out * to.size + y * to.width + x] = maxOf(0f, sum)
            }
        }
        at = bias + 16
        return to
    }

    private fun unit(from: Plane, channels: Int): Plane = pair(from, channels).also { to ->
        val values = to.values
        for (i in values.indices) values[i] = maxOf(0f, values[i])
    }

    /** Each place's channels mixed into [channels] new ones, then each of those with its eight neighbours. */
    private fun pair(from: Plane, channels: Int): Plane {
        val mixed = Plane(channels, from.width, from.height)
        val bias = at + channels * from.channels
        val size = from.size
        val source = from.values
        for (out in 0 until channels) {
            val target = mixed.values
            val to = out * size
            target.fill(numbers[bias + out], to, to + size)
            // Four at a time, in loops simple enough for the phone to work out several places at once.
            for (channel in 0 until from.channels step 4) {
                val a = numbers[at + out * from.channels + channel]
                val b = numbers[at + out * from.channels + channel + 1]
                val c = numbers[at + out * from.channels + channel + 2]
                val d = numbers[at + out * from.channels + channel + 3]
                val i0 = channel * size
                val i1 = i0 + size
                val i2 = i1 + size
                val i3 = i2 + size
                for (i in 0 until size) target[to + i] += a * source[i0 + i] + b * source[i1 + i] + c * source[i2 + i] + d * source[i3 + i]
            }
        }
        at = bias + channels
        return neighbours(mixed)
    }

    private fun neighbours(from: Plane): Plane {
        val to = Plane(from.channels, from.width, from.height)
        val bias = at + from.channels * 9
        // The channel with a border of nothing around it, so every place has eight neighbours.
        val wide = from.width + 2
        val framed = FloatArray(wide * (from.height + 2))
        val target = to.values
        for (channel in 0 until from.channels) {
            for (y in 0 until from.height) {
                val start = channel * from.size + y * from.width
                from.values.copyInto(framed, (y + 1) * wide + 1, start, start + from.width)
            }
            val k = at + channel * 9
            val k0 = numbers[k]; val k1 = numbers[k + 1]; val k2 = numbers[k + 2]
            val k3 = numbers[k + 3]; val k4 = numbers[k + 4]; val k5 = numbers[k + 5]
            val k6 = numbers[k + 6]; val k7 = numbers[k + 7]; val k8 = numbers[k + 8]
            val b = numbers[bias + channel]
            for (y in 0 until from.height) {
                val above = y * wide
                val here = above + wide
                val below = here + wide
                val row = channel * from.size + y * from.width
                for (x in 0 until from.width) {
                    target[row + x] = b +
                        k0 * framed[above + x] + k1 * framed[above + x + 1] + k2 * framed[above + x + 2] +
                        k3 * framed[here + x] + k4 * framed[here + x + 1] + k5 * framed[here + x + 2] +
                        k6 * framed[below + x] + k7 * framed[below + x + 1] + k8 * framed[below + x + 2]
                }
            }
        }
        at = bias + from.channels
        return to
    }

    /** Half as wide and high: of each two by two, the largest. */
    private fun halved(from: Plane): Plane {
        val to = Plane(from.channels, from.width / 2, from.height / 2)
        for (channel in 0 until from.channels) for (y in 0 until to.height) for (x in 0 until to.width) {
            val i = channel * from.size + y * 2 * from.width + x * 2
            val v = from.values
            to.values[channel * to.size + y * to.width + x] = maxOf(maxOf(v[i], v[i + 1]), maxOf(v[i + from.width], v[i + from.width + 1]))
        }
        return to
    }

    /** [fine] with [coarse], half its size, laid over it at twice its size. */
    private fun added(fine: Plane, coarse: Plane): Plane {
        val to = Plane(fine.channels, fine.width, fine.height)
        for (channel in 0 until fine.channels) for (y in 0 until fine.height) for (x in 0 until fine.width) {
            val i = channel * fine.size + y * fine.width + x
            to.values[i] = fine.values[i] + coarse.values[channel * coarse.size + y / 2 * coarse.width + x / 2]
        }
        return to
    }

    companion object {
        /** On 49 sample pictures what it was less sure of than this was mostly no face, or one far away. */
        const val SURE = 0.7f

        /** The longest side a picture is brought down to first: small enough to be quick, and faces a twelfth as high are found. */
        const val LONGEST = 320
    }
}
