package com.deepak.videolibrary.server

import com.skywing.api.AdminArtworkStatus
import com.skywing.api.JobCount
import com.skywing.api.ReviewCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The admin page's artwork texts (Phase 3B, D-110). */
class AdminArtworkTextTest {
    @Test fun copyConfirmText() {
        assertEquals("The server's artwork settings become this device's. Consent and the StashDB address stay as they are.", COPY_SETTINGS_CONFIRM)
        assertEquals("Use this device's artwork settings", COPY_SETTINGS_BUTTON)
    }

    @Test fun needsServerText() {
        assertEquals("This needs SkyWing Server. Try again when it answers.", NEEDS_SERVER)
    }

    @Test fun stillsBackfillChoices() {
        assertEquals("An hour each night", stillsBackfillLabel("nightly"))
        assertEquals("All at once now", stillsBackfillLabel("allNow"))
        assertEquals(listOf("nightly", "allNow"), STILLS_BACKFILL_CHOICES)
    }

    @Test fun organizedItems() {
        assertEquals("Mark as organized", organizedLabel(organized = false))
        assertEquals("Mark as not organized", organizedLabel(organized = true))
    }

    @Test fun runResults() {
        assertEquals("3 jobs queued.", runStartedText(3))
        assertEquals("1 job queued.", runStartedText(1))
        assertEquals("Nothing to do now.", runStartedText(0))
        assertEquals("Removed 5 thumbnails and stills. They are made again.", cacheClearedText(5))
    }

    @Test fun jobLinesByKind() {
        val status = AdminArtworkStatus(
            jobs = listOf(
                JobCount("thumb", "pending", 3), JobCount("thumb", "running", 1), JobCount("portrait", "failed", 2),
                JobCount("large", "pending", 40),
            ),
            lastNote = "Portraits: 4 found.",
            paused = "disk",
        )
        assertEquals(
            listOf(
                "Large pictures: 40 waiting",
                "Portraits: 2 failed",
                "Thumbnails: 3 waiting, 1 running",
                "New pictures wait: the data disk is short of room.",
                "Portraits: 4 found.",
            ),
            artworkJobLines(status),
        )
        assertEquals(listOf("New pictures wait: the artwork settings turn them off."), artworkJobLines(AdminArtworkStatus(paused = "off")))
        assertEquals(listOf("No artwork jobs are waiting."), artworkJobLines(AdminArtworkStatus()))
    }

    @Test fun reviewCountsLine() {
        assertEquals("Waiting for review: 2 scene matches, 1 performer portrait", reviewCountsText(ReviewCounts(scenes = 2, portraits = 1)))
        assertEquals("Nothing waits for review.", reviewCountsText(ReviewCounts()))
    }

    @Test fun jobLinesNeverHoldAName() {
        val status = AdminArtworkStatus(jobs = listOf(JobCount("Films/Secret name.mkv", "pending", 1), JobCount("thumb", "Some file.mkv", 1)))
        val text = artworkJobLines(status).joinToString("\n")
        assertFalse(text.contains("Secret"))
        assertFalse(text.contains("Some file"))
        assertEquals("Other jobs: 2", text)
    }
}
