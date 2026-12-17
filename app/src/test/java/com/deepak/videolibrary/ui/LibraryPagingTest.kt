package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fast scroll on Videos (owner, 2026-12-14: "it drags really fast to bottom even though I am only on A or B"): the list
 * counted only the videos loaded so far (90, then 60 more at a time), so the scroller's bottom was the end of the B's.
 * The pages now hold a place for every video, so the scroller spans the whole list and can jump far.
 */
class LibraryPagingTest {
    @Test fun theScrollerSpansTheWholeListNotJustWhatIsLoaded() {
        assertTrue(LIBRARY_PAGING.enablePlaceholders)
        assertEquals(180, LIBRARY_PAGING.jumpThreshold)
    }
}
