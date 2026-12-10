package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ImportSummary
import com.skywing.client.skywing.SyncResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One run of the library's syncs. [userData] is null when the library sync found the device removed or signed out;
 * [stopped] is set (with the exception's class only, never its message) when the app's own tables refused a page.
 */
data class SyncRun(
    val library: SyncResult,
    val imported: ApiResult<ImportSummary>?,
    val userData: SyncResult?,
    val stopped: String? = null,
)

/** What the sync job does after a run. */
enum class SyncAction { SUCCESS, RETRY, REMOVED }

/** The last job's result, for Settings and Diagnostics. */
data class SyncStatus(val at: Long?, val action: SyncAction?, val removed: Boolean, val stopped: String? = null)

/** The most tries of one job before it waits for the next trigger (an app open, a tap, the server coming back). */
const val SYNC_ATTEMPTS = 5

/**
 * Both synced → done (a failed import only waits for the next run). A removed or signed-out device → removed. Any
 * other failure → try again while hides wait to be sent, up to [SYNC_ATTEMPTS] tries; else done until the next trigger.
 */
fun syncOutcome(run: SyncRun, queueEmpty: Boolean, attempt: Int): SyncAction {
    if (run.stopped != null) return SyncAction.SUCCESS
    val results = listOfNotNull(run.library, run.userData)
    if (results.any { it.isRemoved() }) return SyncAction.REMOVED
    if (run.library is SyncResult.Synced && run.userData is SyncResult.Synced) return SyncAction.SUCCESS
    return if (!queueEmpty && attempt < SYNC_ATTEMPTS) SyncAction.RETRY else SyncAction.SUCCESS
}

/** The server is not there (or too old) when the job starts: try again while hides wait, up to [SYNC_ATTEMPTS] tries. */
fun awayOutcome(queueEmpty: Boolean, attempt: Int): SyncAction =
    if (!queueEmpty && attempt < SYNC_ATTEMPTS) SyncAction.RETRY else SyncAction.SUCCESS

internal fun SyncResult.isRemoved(): Boolean =
    this is SyncResult.Failed && (result is ApiResult.DeviceRemoved || result is ApiResult.Unauthenticated)

/**
 * The steps of ServerServices.syncAll under its lock: the library sync; while the old hides have not gone up, the
 * one-time import (after a library sync that worked, so the server knows the files); then the user-data sync, unless
 * the device was removed. On attach this order keeps every local hide (D-082).
 */
class SyncAll(
    private val lock: Mutex,
    private val library: suspend () -> SyncResult,
    private val importNeeded: () -> Boolean,
    private val import: suspend () -> ApiResult<ImportSummary>,
    private val userData: suspend () -> SyncResult,
) {
    suspend fun run(): SyncRun = lock.withLock {
        try {
            val libraryResult = library()
            val imported = if (libraryResult is SyncResult.Synced && importNeeded()) import() else null
            val userDataResult = if (libraryResult.isRemoved()) null else userData()
            SyncRun(libraryResult, imported, userDataResult)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncRun(SyncResult.Failed(ApiResult.ServerError(0, null)), null, null, stopped = "Library sync stopped: ${e.javaClass.simpleName}")
        }
    }
}
