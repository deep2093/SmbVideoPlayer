package com.deepak.videolibrary.player

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20 as GL
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.ByteBuffer
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the smoothing's own two passes on the graphics chip with a made-up film picture, and without the engine: the
 * picture goes into the engine's YUV picture, the test paints over its outer points the way the engine's wrapper does
 * with every finished picture, and the second pass turns it back into colours. With the margin around the film the
 * painting-over lies outside it, and the film comes back whole, to its last row and column.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class EnginePassesTest {
    private val sizes = listOf(1600 to 900, 1920 to 1080, 1920 to 960, 1280 to 720)

    /** A film at 1280 by 720 is drawn larger, with the sharp filter. */
    private val enlarged = listOf(2560 to 1440, 1920 to 1080)

    @Test fun withTheMarginTheFilmComesBackWhole() = onTheChip {
        for ((width, height) in sizes) {
            val film = Film(width, height, colour = false)
            val parts = parts(width, height, BAND)
            withFilm(film) { texture ->
                val shown = through(texture, film, EngineMargin.POINTS, painted = true, width, height, parts)
                assertEquals("${width}x$height", null, apartFromTheFilm(parts, shown, film))
            }
        }
    }

    /** The picture without the margin: the film's frame, one point wide, is painted over on all four sides. */
    @Test fun withoutAMarginThePaintingOverTakesTheFilmsOuterPoints() = onTheChip {
        for ((width, height) in sizes) {
            val film = Film(width, height, colour = false)
            val parts = parts(width, height, BAND)
            withFilm(film) { texture ->
                val shown = through(texture, film, 0, painted = true, width, height, parts)
                val what = "${width}x$height: points of the frame that are still there"
                assertEquals("$what, top", 0, (0 until width).count { abs(FRAME - red(shown[0], parts[0], it, 0)) <= CLEAR })
                assertEquals("$what, bottom", 0, (0 until width).count { abs(FRAME - red(shown[1], parts[1], it, height - 1)) <= CLEAR })
                assertEquals("$what, left", 0, (0 until height).count { abs(FRAME - red(shown[2], parts[2], 0, it)) <= CLEAR })
                assertEquals("$what, right", 0, (0 until height).count { abs(FRAME - red(shown[3], parts[3], width - 1, it)) <= CLEAR })
                // The middle of the picture is the film's all the same.
                assertEquals("${width}x$height", null, apartFromTheFilm(parts.takeLast(1), shown.takeLast(1), film))
            }
        }
    }

    /**
     * In colour: with the margin and the painting-over, every point is what the passes alone give without either.
     * The made-up film keeps each colour over two points each way, as the engine's colour planes do. Where a film
     * changes colour from its outermost point to the next, the margin's held edge weighs an eighth of that step more
     * in that one row or column; brightness is the film's own there too.
     */
    @Test fun inColourTheMarginLeavesEveryPointAsItIs() = onTheChip {
        for ((width, height) in sizes) same(Film(width, height, colour = true), width, height)
    }

    @Test fun drawnLargerTheMarginLeavesEveryPointAsItIs() = onTheChip {
        for ((outWidth, outHeight) in enlarged) for (colour in listOf(false, true)) same(Film(1280, 720, colour), outWidth, outHeight)
    }

    private fun same(film: Film, outWidth: Int, outHeight: Int) {
        val what = "${film.width}x${film.height} as ${outWidth}x$outHeight, colour ${film.colour}"
        // The band is as many of the film's points wide at every size it is drawn in.
        val parts = parts(outWidth, outHeight, BAND * outWidth / film.width)
        withFilm(film) { texture ->
            val plain = through(texture, film, 0, painted = false, outWidth, outHeight, parts)
            val today = through(texture, film, 0, painted = true, outWidth, outHeight, parts)
            val margin = through(texture, film, EngineMargin.POINTS, painted = true, outWidth, outHeight, parts)
            assertEquals(what, null, apart(parts, margin, plain))
            assertTrue("$what: without the margin the painting-over shows", apart(parts, today, plain) != null)
        }
    }

    /** A made-up film picture with a frame along its edges and a pattern that changes strongly from point to point. */
    private class Film(val width: Int, val height: Int, val colour: Boolean) {
        /** The colour of a point, as 0xRRGGBB. In grey the frame is one point wide; in colour everything is two points wide, as colour is kept. */
        fun at(x: Int, y: Int): Int {
            if (!colour) {
                val grey = if (x == 0 || y == 0 || x == width - 1 || y == height - 1) FRAME else 20 + (x * 37 + y * 91) % 181
                return (grey shl 16) or (grey shl 8) or grey
            }
            val bx = x / 2
            val by = y / 2
            val lastX = (width - 1) / 2
            val lastY = (height - 1) / 2
            return when {
                (bx == 0 || bx == lastX) && (by == 0 || by == lastY) -> 0xFFFFFF
                bx == 0 -> 0xE02020
                by == 0 -> 0x20E020
                bx == lastX -> 0x2020E0
                by == lastY -> 0xE0E020
                else -> ((40 + (bx * 53 + by * 17) % 160) shl 16) or ((40 + (bx * 29 + by * 71) % 160) shl 8) or (40 + (bx * 13 + by * 43) % 160)
            }
        }
    }

    /** A part of the finished picture that is read back and compared. */
    private class Part(val x: Int, val y: Int, val width: Int, val height: Int)

    /** All four edges with their corners, [band] points deep, and a piece of the middle. */
    private fun parts(width: Int, height: Int, band: Int) = listOf(
        Part(0, 0, width, band), Part(0, height - band, width, band), Part(0, 0, band, height), Part(width - band, 0, band, height),
        Part(width / 2 - 32, height / 2 - 32, 64, 64),
    )

    private fun red(pixels: ByteBuffer, part: Part, x: Int, y: Int): Int =
        pixels.get(((y - part.y) * part.width + (x - part.x)) * 4).toInt() and 255

    /** The first point that differs from the film by more than the rounding of the two colour changes, or null. */
    private fun apartFromTheFilm(parts: List<Part>, shown: List<ByteBuffer>, film: Film): String? {
        for ((n, part) in parts.withIndex()) for (i in 0 until part.width * part.height) {
            val x = part.x + i % part.width
            val y = part.y + i / part.width
            val wanted = film.at(x, y)
            for (c in 0..2) {
                val got = shown[n].get(i * 4 + c).toInt() and 255
                val want = (wanted shr (16 - 8 * c)) and 255
                if (abs(got - want) > ROUNDING) return "point $x,$y colour $c: the film has $want, shown is $got"
            }
        }
        return null
    }

    /** The first point at which two finished pictures differ by more than rounding, or null. */
    private fun apart(parts: List<Part>, one: List<ByteBuffer>, other: List<ByteBuffer>): String? {
        for ((n, part) in parts.withIndex()) for (i in 0 until part.width * part.height) for (c in 0..2) {
            val a = one[n].get(i * 4 + c).toInt() and 255
            val b = other[n].get(i * 4 + c).toInt() and 255
            if (abs(a - b) > ROUNDING) return "point ${part.x + i % part.width},${part.y + i / part.width} colour $c: $a against $b"
        }
        return null
    }

    /** What the engine's wrapper does to every finished picture (native_svp_stream.cpp): the outer points become copies of the first one inside. */
    private fun paintOver(yuv: ByteBuffer, width: Int, height: Int) {
        var start = 0
        for (p in 0..2) {
            val pw = width shr (if (p == 0) 0 else 1)
            val ph = height shr (if (p == 0) 0 else 1)
            val edge = if (p == 0) EngineMargin.PAINTED else EngineMargin.PAINTED / 2
            if (pw > edge * 4 && ph > edge * 4) {
                for (y in 0 until ph) {
                    val row = start + y * pw
                    for (x in 0 until edge) {
                        yuv.put(row + x, yuv.get(row + edge))
                        yuv.put(row + pw - edge + x, yuv.get(row + pw - edge - 1))
                    }
                }
                for (y in 0 until edge) for (x in 0 until pw) {
                    yuv.put(start + y * pw + x, yuv.get(start + edge * pw + x))
                    yuv.put(start + (ph - 1 - y) * pw + x, yuv.get(start + (ph - 1 - edge) * pw + x))
                }
            }
            start += pw * ph
        }
    }

    /**
     * The film through the app's two passes, the engine left out: into the engine's picture with [margin] points
     * around it, painted over as the wrapper does when [painted], and out again at [outWidth] by [outHeight].
     * Returns the [parts] of the finished picture, four bytes a point.
     */
    private fun through(
        filmTexture: Int, film: Film, margin: Int, painted: Boolean, outWidth: Int, outHeight: Int, parts: List<Part>,
    ): List<ByteBuffer> {
        val width = film.width
        val height = film.height
        val engineWidth = width + 2 * margin
        val engineHeight = height + 2 * margin
        val textures = IntArray(5) // the packed read-back, the engine's three planes, the finished picture
        val framebuffer = IntArray(1)
        GL.glGenTextures(textures.size, textures, 0)
        GL.glGenFramebuffers(1, framebuffer, 0)
        var into: GlProgram? = null
        var out: GlProgram? = null
        try {
            val packedWidth = EnginePasses.packedWidth(engineWidth)
            val packedHeight = EnginePasses.packedHeight(engineWidth, engineHeight)
            GL.glActiveTexture(GL.GL_TEXTURE0)
            texture(textures[0], GL.GL_RGBA, packedWidth, packedHeight)
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, framebuffer[0])
            GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, textures[0], 0)
            check(GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER) == GL.GL_FRAMEBUFFER_COMPLETE)
            GL.glViewport(0, 0, packedWidth, packedHeight)
            GL.glDisable(GL.GL_DITHER)
            GL.glDisable(GL.GL_BLEND)
            into = EnginePasses.intoYuv(false, width, height, margin).apply {
                use(); setSamplerTexIdUniform("uRgb", filmTexture, 0); bindAttributesAndUniforms()
            }
            GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
            val yuv = ByteBuffer.allocateDirect(packedWidth * packedHeight * 4)
            GL.glReadPixels(0, 0, packedWidth, packedHeight, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, yuv)
            GlUtil.checkGlError()

            if (painted) paintOver(yuv, engineWidth, engineHeight)

            GL.glPixelStorei(GL.GL_UNPACK_ALIGNMENT, 1)
            var offset = 0
            for (p in 0..2) {
                val pw = engineWidth shr (if (p == 0) 0 else 1)
                val ph = engineHeight shr (if (p == 0) 0 else 1)
                GL.glActiveTexture(GL.GL_TEXTURE0 + p)
                texture(textures[1 + p], GL.GL_LUMINANCE, pw, ph)
                yuv.position(offset)
                GL.glTexSubImage2D(GL.GL_TEXTURE_2D, 0, 0, 0, pw, ph, GL.GL_LUMINANCE, GL.GL_UNSIGNED_BYTE, yuv)
                offset += pw * ph
            }
            GL.glPixelStorei(GL.GL_UNPACK_ALIGNMENT, 4)
            GL.glActiveTexture(GL.GL_TEXTURE0)
            texture(textures[4], GL.GL_RGBA, outWidth, outHeight)
            GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, textures[4], 0)
            check(GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER) == GL.GL_FRAMEBUFFER_COMPLETE)
            GL.glViewport(0, 0, outWidth, outHeight)
            out = EnginePasses.outOfYuv(false, outWidth != width || outHeight != height, width, height, margin).apply {
                use()
                setSamplerTexIdUniform("uY", textures[1], 0)
                setSamplerTexIdUniform("uU", textures[2], 1)
                setSamplerTexIdUniform("uV", textures[3], 2)
                bindAttributesAndUniforms()
            }
            GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
            GL.glFinish()
            GlUtil.checkGlError()
            return parts.map { part ->
                ByteBuffer.allocateDirect(part.width * part.height * 4).also {
                    GL.glReadPixels(part.x, part.y, part.width, part.height, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, it)
                    GlUtil.checkGlError()
                }
            }
        } finally {
            into?.delete()
            out?.delete()
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, 0)
            GL.glDeleteFramebuffers(1, framebuffer, 0)
            GL.glDeleteTextures(textures.size, textures, 0)
        }
    }

    /** An empty texture of a size, read the way the effect's textures are: between its points, held at its edges. */
    private fun texture(id: Int, format: Int, width: Int, height: Int) {
        GL.glBindTexture(GL.GL_TEXTURE_2D, id)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE)
        GL.glTexImage2D(GL.GL_TEXTURE_2D, 0, format, width, height, 0, format, GL.GL_UNSIGNED_BYTE, null)
    }

    /** The film as a texture, filled a few rows at a time so that no large piece of memory is needed. */
    private fun withFilm(film: Film, block: (Int) -> Unit) {
        val id = IntArray(1)
        GL.glGenTextures(1, id, 0)
        try {
            GL.glActiveTexture(GL.GL_TEXTURE0)
            texture(id[0], GL.GL_RGBA, film.width, film.height)
            val rows = ByteBuffer.allocateDirect(film.width * ROWS * 4)
            var y = 0
            while (y < film.height) {
                val count = minOf(ROWS, film.height - y)
                rows.clear()
                for (j in 0 until count) for (x in 0 until film.width) {
                    val colour = film.at(x, y + j)
                    rows.put((colour shr 16).toByte()).put((colour shr 8).toByte()).put(colour.toByte()).put(255.toByte())
                }
                rows.flip()
                GL.glBindTexture(GL.GL_TEXTURE_2D, id[0])
                GL.glTexSubImage2D(GL.GL_TEXTURE_2D, 0, 0, y, film.width, count, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, rows)
                y += count
            }
            GlUtil.checkGlError()
            block(id[0])
        } finally {
            GL.glDeleteTextures(1, id, 0)
        }
    }

    /** A graphics context of the test's own, drawing nowhere on the screen. */
    private fun onTheChip(block: () -> Unit) {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1))
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE,
        ), 0, configs, 0, 1, count, 0))
        check(count[0] > 0)
        val context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        val surface = EGL14.eglCreatePbufferSurface(display, configs[0],
            intArrayOf(EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, surface, surface, context))
        try {
            // A chip made of software (an emulator without a real one) does the colour arithmetic a step coarser than
            // the rounding this test allows, in the middle of the picture too: there the test steps aside and says so.
            val chip = GL.glGetString(GL.GL_RENDERER).orEmpty()
            assumeFalse("a software chip ($chip): its arithmetic is coarser than the rounding this test allows", softwareChip(chip))
            block()
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
        }
    }

    /** Whether a chip of this name draws in software. */
    private fun softwareChip(name: String): Boolean = listOf("swiftshader", "llvmpipe", "softpipe", "software").any { name.contains(it, ignoreCase = true) }

    private companion object {
        /** The brightness of the grey film's frame; everything inside it is darker by more than [CLEAR]. */
        const val FRAME = 255

        /** A difference no rounding makes. */
        const val CLEAR = 20

        /** What the two colour changes and the chip's own arithmetic may differ by, of 255. */
        const val ROUNDING = 3

        /** How deep the edges are looked at, in the film's points: well past the margin and what is painted over. */
        const val BAND = 32

        /** The film's texture is filled this many rows at a time. */
        const val ROWS = 32
    }
}
