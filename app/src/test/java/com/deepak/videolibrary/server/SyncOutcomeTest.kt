package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.SyncResult
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncOutcomeTest {
    private val synced = SyncResult.Synced(pages = 1, changed = 0, removed = 0, resynced = false)
    private fun failed(result: ApiResult<Nothing>) = SyncResult.Failed(result)

    @Test fun bothSyncedIsSuccess() {
        assertEquals(SyncAction.SUCCESS, syncOutcome(SyncRun(synced, null, synced), queueEmpty = false, attempt = 1))
        // A failed import only waits for the next run.
        assertEquals(SyncAction.SUCCESS, syncOutcome(SyncRun(synced, ApiResult.Unreachable, synced), queueEmpty = false, attempt = 1))
    }

    @Test fun removedDeviceIsRemoved() {
        assertEquals(SyncAction.REMOVED, syncOutcome(SyncRun(failed(ApiResult.DeviceRemoved), null, null), queueEmpty = false, attempt = 1))
        assertEquals(SyncAction.REMOVED, syncOutcome(SyncRun(synced, null, failed(ApiResult.Unauthenticated)), queueEmpty = true, attempt = 1))
    }

    @Test fun unreachableWithAQueueRetries() {
        assertEquals(SyncAction.RETRY, syncOutcome(SyncRun(failed(ApiResult.Unreachable), null, synced), queueEmpty = false, attempt = 1))
    }

    @Test fun unreachableWithAnEmptyQueueSucceeds() {
        assertEquals(SyncAction.SUCCESS, syncOutcome(SyncRun(synced, null, failed(ApiResult.Unreachable)), queueEmpty = true, attempt = 1))
    }

    @Test fun fifthAttemptGivesUp() {
        val run = SyncRun(failed(ApiResult.Unreachable), null, failed(ApiResult.Unreachable))
        assertEquals(SyncAction.RETRY, syncOutcome(run, queueEmpty = false, attempt = 4))
        assertEquals(SyncAction.SUCCESS, syncOutcome(run, queueEmpty = false, attempt = 5))
    }

    @Test fun serverTooOldWithAQueueRetries() {
        val run = SyncRun(synced, null, failed(ApiResult.Refused("server_too_old")))
        assertEquals(SyncAction.RETRY, syncOutcome(run, queueEmpty = false, attempt = 1))
    }

    @Test fun serverAwayWithAQueueRetriesUntilTheFifthTry() {
        assertEquals(SyncAction.SUCCESS, awayOutcome(queueEmpty = true, attempt = 1))
        assertEquals(SyncAction.RETRY, awayOutcome(queueEmpty = false, attempt = 4))
        assertEquals(SyncAction.SUCCESS, awayOutcome(queueEmpty = false, attempt = 5))
    }

    @Test fun aWaitingLaterJobMakesThisOneStepAside() {
        val own = java.util.UUID.randomUUID()
        val later = java.util.UUID.randomUUID()
        assertEquals(false, ServerSyncWorker.stepAside(own, listOf(own to androidx.work.WorkInfo.State.RUNNING)))
        assertEquals(true, ServerSyncWorker.stepAside(own, listOf(own to androidx.work.WorkInfo.State.RUNNING, later to androidx.work.WorkInfo.State.BLOCKED)))
        assertEquals(true, ServerSyncWorker.stepAside(own, listOf(later to androidx.work.WorkInfo.State.ENQUEUED)))
        assertEquals(false, ServerSyncWorker.stepAside(own, listOf(later to androidx.work.WorkInfo.State.SUCCEEDED)))
    }

    @Test fun aStoppedSinkWaitsForTheNextTrigger() {
        val run = SyncRun(failed(ApiResult.ServerError(0, null)), null, null, stopped = "Library sync stopped: IllegalStateException")
        assertEquals(SyncAction.SUCCESS, syncOutcome(run, queueEmpty = false, attempt = 1))
    }
}
