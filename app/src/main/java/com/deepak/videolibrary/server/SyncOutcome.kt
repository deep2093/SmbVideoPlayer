package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ImportSummary
import com.skywing.client.skywing.ProgressSyncResult
import com.skywing.client.skywing.SharedFolderSyncResult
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
    /** The artwork step that failed (Phase 3B): `names`, `import`, `choices`, `feed`, or an exception's class; null when none. */
    val artworkStopped: String? = null,
    /** The positions (Phase 4B); null when they had to wait for the library. */
    val progress: ProgressSyncResult? = null,
    /** Positions and removals that waited before this run and wait still: the server could not take them. */
    val progressLeft: Int = 0,
    /** The shared folders (Phase 6C); null when their step broke off here: then [foldersStopped] is the exception's class. */
    val folders: SharedFolderSyncResult? = null,
    val foldersStopped: String? = null,
    /** Changes of folders, hidden groups and films' names that waited before this run and wait still. */
    val foldersLeft: Int = 0,
)

/** What the sync job does after a run. */
enum class SyncAction { SUCCESS, RETRY, REMOVED }

/** The last job's result, for Settings and Diagnostics. [folders]: why the folders are not on all devices yet ([foldersProblem]). */
data class SyncStatus(val at: Long?, val action: SyncAction?, val removed: Boolean, val stopped: String? = null, val folders: String? = null)

/** The most tries of one job before it waits for the next trigger (an app open, a tap, the server coming back). */
const val SYNC_ATTEMPTS = 5

/**
 * Everything synced → done (a failed import only waits for the next run). A removed or signed-out device → removed. Any
 * other failure → try again while hides or positions wait to be sent, up to [SYNC_ATTEMPTS] tries; else done until the
 * next trigger. A position or a folder's change the server could not take counts as a failure, though the sync went on
 * (Phase 4B, rule 13). A server from before the shared folders is none: their changes wait for its update (Phase 6C).
 */
fun syncOutcome(run: SyncRun, queueEmpty: Boolean, attempt: Int): SyncAction {
    if (run.stopped != null) return SyncAction.SUCCESS
    val results = listOfNotNull(run.library, run.userData)
    if (results.any { it.isRemoved() } || run.progress.isRemoved() || run.folders.isRemoved()) return SyncAction.REMOVED
    // A failed artwork step is tried again while hides or hand choices wait to be sent (Phase 3B).
    val positionsGone = run.progress !is ProgressSyncResult.Failed && run.progressLeft == 0
    if (run.library is SyncResult.Synced && run.userData is SyncResult.Synced && run.artworkStopped == null && positionsGone && run.foldersDone()) return SyncAction.SUCCESS
    return if (!queueEmpty && attempt < SYNC_ATTEMPTS) SyncAction.RETRY else SyncAction.SUCCESS
}

private fun SyncRun.foldersDone(): Boolean =
    folders.serverTooOld() || (foldersStopped == null && folders !is SharedFolderSyncResult.Failed && foldersLeft == 0)

/** The server is from before the shared folders (API 1.8): nothing went, and everything stays as it is. */
fun SharedFolderSyncResult?.serverTooOld(): Boolean =
    this is SharedFolderSyncResult.Failed && result == ApiResult.Refused("server_too_old")

/** Today's SMB thumbnail job makes a thumbnail for a video unless the library is attached and the server has it (D-110). */
fun thumbnailsWanted(serverId: String?, attached: Boolean): Boolean = !attached || serverId == null

/** The app's own artwork look-ups (portraits, movie posters, scenes, scene posters) run only while not attached (D-110). */
fun ownLookupsRun(attached: Boolean): Boolean = !attached

/**
 * The artwork steps of a sync run (Phase 3B, D-106). [names], [flushChoices], [feed], [dropConfirmed] and [settings] run
 * under the sync lock; the one-time [import] (until it is done) runs between the two locked parts, outside the lock, as
 * it only reads the device's stores and uploads; [pictures] runs after the lock, batch after batch, until nothing is
 * left or a whole batch fails (the server is gone), then [cleanUp]. [settings] is kept when it can be read; its failure
 * stops nothing.
 */
class ArtworkSteps(
    val names: suspend () -> ApiResult<Unit>,
    val importNeeded: () -> Boolean,
    val import: suspend () -> ApiResult<*>,
    val flushChoices: suspend () -> ApiResult<Unit>,
    val feed: suspend () -> SyncResult,
    val dropConfirmed: suspend () -> Unit,
    val settings: suspend () -> Unit,
    val pictures: suspend () -> FillResult,
    val cleanUp: suspend () -> Unit,
)

/** The server is not there (or too old) when the job starts: try again while hides wait, up to [SYNC_ATTEMPTS] tries. */
fun awayOutcome(queueEmpty: Boolean, attempt: Int): SyncAction =
    if (!queueEmpty && attempt < SYNC_ATTEMPTS) SyncAction.RETRY else SyncAction.SUCCESS

internal fun SyncResult.isRemoved(): Boolean = this is SyncResult.Failed && result.isRemoved()

internal fun ProgressSyncResult?.isRemoved(): Boolean = this is ProgressSyncResult.Failed && result.isRemoved()

internal fun SharedFolderSyncResult?.isRemoved(): Boolean = this is SharedFolderSyncResult.Failed && result.isRemoved()

private fun ApiResult<*>.isRemoved(): Boolean = this is ApiResult.DeviceRemoved || this is ApiResult.Unauthenticated

/**
 * The steps of ServerServices.syncAll under its lock: the shared folders (Phase 6C); the library sync; while the old hides have not gone up, the
 * one-time import (after a library sync that worked, so the server knows the files); then the user-data sync, unless
 * the device was removed; then the positions (Phase 4B). On attach this order keeps every local hide (D-082).
 */
class SyncAll(
    private val lock: Mutex,
    private val library: suspend () -> SyncResult,
    private val importNeeded: () -> Boolean,
    private val import: suspend () -> ApiResult<ImportSummary>,
    private val userData: suspend () -> SyncResult,
    /** Phase 3B: the artwork steps, after the library's (null: none). They never hold the library's steps up. */
    private val artwork: ArtworkSteps? = null,
    /** Phase 4B: the positions, after the hides, once the library synced: the server must know the films first. */
    private val progress: suspend () -> ProgressSyncResult? = { null },
    /** How many positions and removals made before that time still wait. */
    private val progressLeft: suspend (before: Long) -> Int = { 0 },
    /** Asks the server for its addresses, before anything else: the kit saves a new one, so the device follows a server that moved. */
    private val whereNow: suspend () -> Unit = {},
    /**
     * Phase 6C: the shared folders, before the library: what they hold is part of what the library covers (D-207), so its
     * films are asked for in the same run. A fault here never holds the library up.
     */
    private val folders: suspend () -> SharedFolderSyncResult? = { null },
    /** How many of the changes that waited when [folders] began still wait. */
    private val foldersLeft: suspend () -> Int = { 0 },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** [withArtwork] false: the library and user-data steps only (the attach screen's first sync, final review I1). */
    /** Held while a run imports or copies pictures, outside [lock]: a second run leaves that to the first (final review I2). */
    private val artworkBusy = Mutex()

    suspend fun run(withArtwork: Boolean = true): SyncRun {
        val artwork = artwork.takeIf { withArtwork }
        val started = clock()
        val first = lock.withLock {
            try {
                whereNow()
                var foldersStopped: String? = null
                val foldersResult = try {
                    folders()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    foldersStopped = e.javaClass.simpleName
                    null
                }
                val libraryResult = library()
                val imported = if (libraryResult is SyncResult.Synced && importNeeded()) import() else null
                val userDataResult = if (libraryResult.isRemoved()) null else userData()
                val progressResult = if (libraryResult is SyncResult.Synced) progress() else null
                val left = if (progressResult != null) progressLeft(started) else 0
                val names = if (artwork != null && libraryResult is SyncResult.Synced) artwork.names() else null
                SyncRun(
                    libraryResult, imported, userDataResult, artworkStopped = if (names == null || names is ApiResult.Ok) null else "names",
                    progress = progressResult, progressLeft = left,
                    folders = foldersResult, foldersStopped = foldersStopped, foldersLeft = foldersLeft(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncRun(SyncResult.Failed(ApiResult.ServerError(0, null)), null, null, stopped = "Library sync stopped: ${e.javaClass.simpleName}")
            }
        }
        if (artwork == null || first.stopped != null || first.library !is SyncResult.Synced || first.artworkStopped != null) return first
        if (!artworkBusy.tryLock()) return first
        return try {
            first.copy(artworkStopped = artworkAfterNames(artwork))
        } finally {
            artworkBusy.unlock()
        }
    }

    /** The artwork steps after the names report; the step that failed, or null. */
    private suspend fun artworkAfterNames(steps: ArtworkSteps): String? = try {
        when {
            steps.importNeeded() && steps.import() !is ApiResult.Ok -> "import"
            else -> lock.withLock {
                when {
                    steps.flushChoices() !is ApiResult.Ok -> "choices"
                    steps.feed() !is SyncResult.Synced -> "feed"
                    else -> {
                        steps.dropConfirmed()
                        steps.settings()
                        null
                    }
                }
            } ?: run {
                while (true) {
                    val fill = steps.pictures()
                    if (fill.left == 0 || fill.fetched == 0) break
                }
                steps.cleanUp()
                null
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "artwork: ${e.javaClass.simpleName}"
    }
}
