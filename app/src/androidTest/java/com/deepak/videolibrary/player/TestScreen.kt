package com.deepak.videolibrary.player

import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface

/**
 * A screen for a player in a test: it takes each picture, as a real one does. On a surface nobody empties the decoder waits for
 * every free buffer (on an emulator 8 pictures a second instead of 57), and a film's change and its end come late.
 */
class TestScreen {
    private val thread = HandlerThread("test screen").apply { start() }
    private val reader = ImageReader.newInstance(1280, 720, ImageFormat.PRIVATE, 3).apply {
        setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(thread.looper))
    }
    val surface: Surface = reader.surface

    fun close() {
        reader.close()
        thread.quit()
    }
}
