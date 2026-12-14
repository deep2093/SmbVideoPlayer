package com.deepak.videolibrary.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** Change cover's results (design phase, owner 2026-12-14): big pictures, as many across as fit, at most four. */
class PictureGridTest {
    @Test fun scenesShowOneAcrossOnAPhoneAndMoreOnATablet() {
        assertEquals(1, pictureColumns(330.dp, SCENE_MIN_WIDTH))
        assertEquals(3, pictureColumns(900.dp, SCENE_MIN_WIDTH))
    }

    @Test fun postersShowTwoAcrossOnAPhoneAndFourOnATablet() {
        assertEquals(2, pictureColumns(330.dp, POSTER_MIN_WIDTH))
        assertEquals(4, pictureColumns(900.dp, POSTER_MIN_WIDTH))
    }
}
