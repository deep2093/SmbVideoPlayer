package com.deepak.videolibrary.server

import com.skywing.api.ScanCountsInfo
import com.skywing.api.ScanReport
import com.skywing.api.ScanSummary
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Following the server's scan from the Sync screen (doc 06 section 4). */
class ServerScanWatchTest {
    private val waits = mutableListOf<Duration>()
    private var done = 0

    private fun report(state: String) = ScanReport(
        state = state,
        scan = ScanSummary("s1", "manual", startedAt = 1, finishedAt = if (state == "running") null else 2, status = "ok",
            counts = ScanCountsInfo(seen = 10, added = 1, changed = 0, moved = 0, removed = 0, errors = 0, probed = 1, hashed = 1)),
        errors = emptyList(),
    )

    private fun watch(vararg answers: ApiResult<ScanReport>): ServerScanWatch {
        val queue = ArrayDeque(answers.toList())
        return ServerScanWatch(
            latest = { if (queue.size > 1) queue.removeFirst() else queue.first() },
            wait = { waits += it },
            onDone = { done++ },
        )
    }

    @Test fun checksEveryFiveSecondsUntilItEnds() = runBlocking {
        val w = watch(ApiResult.Ok(report("running")), ApiResult.Ok(report("running")), ApiResult.Ok(report("idle")))
        w.follow()
        assertEquals(listOf(5.seconds, 5.seconds), waits)
        assertEquals("idle", w.report.value?.state)
        assertEquals(1, done)
    }

    @Test fun givesUpAfterThirtyMinutes() = runBlocking {
        val w = watch(ApiResult.Ok(report("running")))
        w.follow()
        assertEquals(360, waits.size)
        assertEquals(0, done)
        assertEquals("running", w.report.value?.state)
    }

    @Test fun endedScanSyncsOnce() = runBlocking {
        val w = watch(ApiResult.Ok(report("idle")))
        w.follow()
        assertEquals(emptyList<Duration>(), waits)
        assertEquals(1, done)
    }

    @Test fun aRefusedScanSaysWhy() {
        assertEquals("The server didn't start a scan (scan_running).", scanNotStarted(ApiResult.Refused("scan_running")))
        assertEquals("The server didn't start a scan (unreachable).", scanNotStarted(ApiResult.Unreachable))
    }

    @Test fun unreachableStopsQuietly() = runBlocking {
        val w = watch(ApiResult.Unreachable)
        w.follow()
        assertEquals(emptyList<Duration>(), waits)
        assertEquals(0, done)
        assertNull(w.report.value)
    }
}
