package com.deepak.videolibrary

import org.junit.Test

/**
 * Android checks a class when it is first used, and refuses one whose compiled code is wrong. That happened to the player
 * (2026-12-21): its one large function needed more than 256 registers, and the dex compiler mixed two of them up, so every
 * film ended the app, with all other tests passing. Loading the class is enough to find it; the cure is a smaller function.
 */
class BigScreensLoadTest {
    private fun load(file: String) {
        Class.forName("com.deepak.videolibrary.ui.$file", true, javaClass.classLoader)
    }

    @Test fun thePlayer() = load("PlayerScreenKt")

    @Test fun theOtherPlayer() = load("VlcPlayerScreenKt")

    @Test fun theApp() = load("AppRootKt")

    @Test fun videos() = load("VideosScreenKt")
}
