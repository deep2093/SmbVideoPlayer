package com.deepak.videolibrary.player

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A fence of the device itself: made on one thread behind its drawing, waited for on another thread with a context of its own, as the player and the smoothing's worker have it. */
@RunWith(AndroidJUnit4::class)
class FencesOnTheDeviceTest {
    @Test fun aFenceOfOneContextIsReachedInAnother() {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        assertTrue(EGL14.eglInitialize(display, version, 0, version, 1))
        val configs = arrayOfNulls<EGLConfig>(1); val found = IntArray(1)
        assertTrue(EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_NONE), 0, configs, 0, 1, found, 0) && found[0] > 0)
        val two = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        val size = intArrayOf(EGL14.EGL_WIDTH, 64, EGL14.EGL_HEIGHT, 64, EGL14.EGL_NONE)
        val mine = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, two, 0)
        val workers = EGL14.eglCreateContext(display, configs[0], mine, two, 0)
        val surface = EGL14.eglCreatePbufferSurface(display, configs[0], size, 0)
        val workersSurface = EGL14.eglCreatePbufferSurface(display, configs[0], size, 0)
        try {
            assertTrue(EGL14.eglMakeCurrent(display, surface, surface, mine))
            val count = FenceCount()
            val fences = TextureFences(count, make = EglFences::make)
            assumeTrue("this device gives no fences", fences.has())
            GLES20.glClearColor(1f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            fences.givenBack(1)
            val answer = AtomicReference<TextureFences.Answer>(); val wrong = AtomicReference<Throwable>()
            Thread {
                try {
                    assertTrue(EGL14.eglMakeCurrent(display, workersSurface, workersSurface, workers))
                    answer.set(fences.beforeDrawing(1))
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                } catch (e: Throwable) { wrong.set(e) }
            }.apply { start(); join(5_000) }
            assertNull(wrong.get())
            assertNotNull(answer.get())
            assertTrue("${answer.get()}", answer.get() == TextureFences.Answer.FREE || answer.get() == TextureFences.Answer.WAITED)
            assertEquals("the fence was used", TextureFences.Answer.FREE, fences.beforeDrawing(1))
            assertEquals(EGL14.EGL_SUCCESS, EGL14.eglGetError())
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface); EGL14.eglDestroySurface(display, workersSurface)
            EGL14.eglDestroyContext(display, workers); EGL14.eglDestroyContext(display, mine)
        }
    }
}
