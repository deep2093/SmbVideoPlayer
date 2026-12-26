package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the player's note goes between the player's controls. */
class NotePlaceTest {
    // A screen 400 high: the top bar ends at 56, the middle buttons lie from 162 to 238, the timeline begins at 290.
    private fun where(height: Int, topEnd: Int = 56, middleFrom: Int = 162, middleTo: Int = 238, bottomFrom: Int = 290) =
        NotePlace.where(topEnd, middleFrom, middleTo, bottomFrom, height, room = 8)

    private fun top(height: Int, topEnd: Int = 56, middleFrom: Int = 162, middleTo: Int = 238, bottomFrom: Int = 290) =
        NotePlace.top(topEnd, middleFrom, middleTo, bottomFrom, height, room = 8)

    @Test fun `a note that fits under the top bar goes there`() {
        assertEquals(NotePlace.Where.UNDER_THE_TOP, where(height = 40))
        assertEquals(64, top(height = 40))
    }

    @Test fun `it fits there as long as it keeps its room to the bar above and the buttons below`() {
        // 162 - 56 = 106 between them; 8 above and 8 below leave 90.
        assertEquals(NotePlace.Where.UNDER_THE_TOP, where(height = 90))
        assertEquals(NotePlace.Where.OVER_THE_MIDDLE, where(height = 91))
    }

    @Test fun `a note too high for that goes just above the timeline when it fits there`() {
        // The middle buttons end at 120 here, the timeline begins at 290: 170 between them.
        assertEquals(NotePlace.Where.ABOVE_THE_TIMELINE, where(height = 100, middleFrom = 60, middleTo = 120))
        assertEquals(290 - 8 - 100, top(height = 100, middleFrom = 60, middleTo = 120))
        assertEquals(NotePlace.Where.ABOVE_THE_TIMELINE, where(height = 154, middleFrom = 60, middleTo = 120))
        assertEquals(NotePlace.Where.OVER_THE_MIDDLE, where(height = 155, middleFrom = 60, middleTo = 120))
    }

    @Test fun `a note that fits nowhere goes under the top bar all the same`() {
        assertEquals(NotePlace.Where.OVER_THE_MIDDLE, where(height = 120))
        assertEquals(64, top(height = 120))
    }

    @Test fun `under the top bar comes first when both places are free`() {
        assertEquals(NotePlace.Where.UNDER_THE_TOP, where(height = 30, middleFrom = 120, middleTo = 160))
    }
}
