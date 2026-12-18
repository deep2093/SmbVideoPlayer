package com.deepak.videolibrary.server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The empty Videos screen offers "Use a SkyWing Server" and "Use a drive (SMB)" only on a device not set up yet (Phase 4C). */
class FirstRunRuleTest {
    @Test fun aDeviceWithNothingSetUpIsOfferedTheChoice() {
        assertTrue(firstRunChoice(driveSaved = false, attached = false, videos = 0))
    }

    @Test fun savedDriveSettingsWithNoVideosYetKeepTodaysScreen() {
        assertFalse(firstRunChoice(driveSaved = true, attached = false, videos = 0))
    }

    @Test fun anAttachedLibraryIsNotOfferedIt() {
        assertFalse(firstRunChoice(driveSaved = false, attached = true, videos = 0))
    }

    @Test fun aLibraryWithVideosIsNotOfferedIt() {
        assertFalse(firstRunChoice(driveSaved = false, attached = false, videos = 3))
    }
}
