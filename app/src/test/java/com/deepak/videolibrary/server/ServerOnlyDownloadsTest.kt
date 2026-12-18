package com.deepak.videolibrary.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 4C (D-132): a server-only library downloads from the server, and waits for it rather than ending with nothing done. */
class ServerOnlyDownloadsTest {
    @Test fun downloadsRunWithADriveOrServerOnly() {
        assertTrue(downloadsCanRun(driveSaved = true, serverOnly = false))
        assertTrue(downloadsCanRun(driveSaved = false, serverOnly = true))
        assertFalse("blank drive settings and not server-only: as today", downloadsCanRun(driveSaved = false, serverOnly = false))
    }

    @Test fun aDriveLibraryGoesOnOverSmb() {
        assertEquals(WithoutServer.OverSmb, withoutServer(serverOnly = false, serverAnswered = false, attempt = 0, maxAttempts = 20))
        assertEquals(WithoutServer.OverSmb, withoutServer(serverOnly = false, serverAnswered = true, attempt = 25, maxAttempts = 20))
    }

    @Test fun serverOnlyWaitsWhileTheServerIsAway() {
        assertEquals(WithoutServer.Wait, withoutServer(serverOnly = true, serverAnswered = false, attempt = 0, maxAttempts = 20))
        assertEquals(WithoutServer.Wait, withoutServer(serverOnly = true, serverAnswered = false, attempt = 19, maxAttempts = 20))
    }

    @Test fun serverOnlyGivesUpWithAReason() {
        assertEquals(WithoutServer.Fail(SERVER_UNREACHABLE), withoutServer(serverOnly = true, serverAnswered = false, attempt = 20, maxAttempts = 20))
        assertEquals(
            "the server answered but can't send this file",
            WithoutServer.Fail(SERVER_COULD_NOT_SEND),
            withoutServer(serverOnly = true, serverAnswered = true, attempt = 0, maxAttempts = 20),
        )
    }
}
