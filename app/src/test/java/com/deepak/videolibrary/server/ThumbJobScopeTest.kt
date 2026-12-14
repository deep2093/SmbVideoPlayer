package com.deepak.videolibrary.server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Today's SMB thumbnail job, while attached, makes thumbnails only for videos the server does not have (D-110). */
class ThumbJobScopeTest {
    @Test fun notAttachedMakesAll() {
        assertTrue(thumbnailsWanted(serverId = null, attached = false))
        assertTrue(thumbnailsWanted(serverId = "itm_1", attached = false))
    }

    @Test fun attachedMakesOnlyThoseTheServerLacks() {
        assertTrue(thumbnailsWanted(serverId = null, attached = true))
        assertFalse(thumbnailsWanted(serverId = "itm_1", attached = true))
    }
}
