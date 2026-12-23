package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ImportSummary
import com.skywing.client.skywing.ProgressSyncResult
import com.skywing.client.skywing.SharedFolderSyncResult
import com.skywing.client.skywing.SyncResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** ServerServices.syncAll's order and lock (D-082): the library, the one-time import, then the user data. */
class SyncAllTest {
    private val synced = SyncResult.Synced(pages = 1, changed = 0, removed = 0, resynced = false)
    private val calls = mutableListOf<String>()
    private var importDone = false
    private var library: suspend () -> SyncResult = { calls += "library"; synced }

    private fun steps(lock: Mutex = Mutex(), whereNow: suspend () -> Unit = {}, folders: suspend () -> SharedFolderSyncResult? = { null }) = SyncAll(
        lock = lock,
        library = { library() },
        importNeeded = { !importDone },
        import = {
            calls += "import"
            importDone = true
            ApiResult.Ok(ImportSummary(applied = 2, skippedOlder = 0, unmatched = 1, unmatchedSample = listOf("x")))
        },
        userData = { calls += "userData"; synced },
        whereNow = whereNow,
        folders = folders,
        foldersLeft = { 2 },
    )

    /** Phase 6C (D-207): what is in the folders belongs to what the library covers, so they are there before its films are asked for. */
    @Test fun foldersGoBeforeTheLibrary() = runBlocking {
        val result = SharedFolderSyncResult.Synced(sent = 1, changed = 3, left = emptyList(), imported = true)
        val run = steps(whereNow = { calls += "where" }, folders = { calls += "folders"; result }).run()
        assertEquals(listOf("where", "folders", "library", "import", "userData"), calls)
        assertEquals(result to 2, run.folders to run.foldersLeft)
        assertNull(run.foldersStopped)
    }

    @Test fun aFolderFaultDoesNotStopTheLibrary() = runBlocking {
        val run = steps(folders = { throw IllegalStateException("Films/secret.mkv") }).run()
        assertEquals(listOf("library", "import", "userData"), calls)
        assertEquals("the class only, never its message", "IllegalStateException", run.foldersStopped)
        assertNull(run.folders)
        assertNull(run.stopped)
    }

    /** A server that moved to another home address answers from outside: the devices learn the new one by asking. */
    @Test fun eachSyncAsksWhereTheServerIsNow() = runBlocking {
        importDone = true
        val steps = steps(whereNow = { calls += "where" })
        repeat(2) { steps.run() }
        assertEquals(listOf("where", "library", "userData", "where", "library", "userData"), calls)
    }

    @Test fun syncAllImportsUntilDone() = runBlocking {
        val first = steps().run()
        assertEquals(listOf("library", "import", "userData"), calls)
        assertEquals(2, (first.imported as ApiResult.Ok).value.applied)
        calls.clear()
        val second = steps().run()
        assertEquals(listOf("library", "userData"), calls)
        assertNull(second.imported)
    }

    @Test fun aFailedLibrarySyncWaitsWithTheImport() = runBlocking {
        library = { calls += "library"; SyncResult.Failed(ApiResult.Unreachable) }
        val run = steps().run()
        assertEquals(listOf("library", "userData"), calls)
        assertNull(run.imported)
        assertFalse(importDone)
    }

    @Test fun aRemovedDeviceStopsBeforeTheUserData() = runBlocking {
        library = { calls += "library"; SyncResult.Failed(ApiResult.DeviceRemoved) }
        val run = steps().run()
        assertEquals(listOf("library"), calls)
        assertNull(run.userData)
    }

    @Test fun syncAllRunsOneAtATime() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        library = {
            calls += "library start"
            if (calls.count { it == "library start" } == 1) gate.await()
            calls += "library end"
            synced
        }
        importDone = true
        val lock = Mutex()
        val first = async { steps(lock).run() }
        yield()
        val second = async { steps(lock).run() }
        yield()
        assertEquals(listOf("library start"), calls)
        gate.complete(Unit)
        first.await()
        second.await()
        assertEquals(
            listOf("library start", "library end", "userData", "library start", "library end", "userData"),
            calls,
        )
    }

    @Test fun sinkExceptionIsRecordedWithoutItsMessage() = runBlocking {
        library = { throw IllegalStateException("sample-name.example Films/secret.mkv") }
        val run = steps().run()
        assertEquals("Library sync stopped: IllegalStateException", run.stopped)
        assertFalse(run.stopped!!.contains("sample-name"))
        assertFalse(run.library is SyncResult.Synced)
        assertNull(run.userData)
    }

    // Phase 3B (D-106): the artwork steps after the library's, the import outside the lock, the pictures after it.

    private var artworkImportDone = false
    private var flush: suspend () -> ApiResult<Unit> = { calls += "flush"; ApiResult.Ok(Unit) }
    private var lockHeld: Mutex? = null
    private var fills = mutableListOf(FillResult(50, 0, 30), FillResult(30, 0, 0))

    private fun record(step: String, lock: Mutex) {
        calls += if (lock.isLocked) "$step(locked)" else step
    }

    private fun artworkSteps(lock: Mutex = Mutex()): SyncAll {
        lockHeld = lock
        return SyncAll(
            lock = lock,
            library = { library() },
            importNeeded = { false },
            import = { ApiResult.NotFound },
            userData = { calls += "userData"; synced },
            artwork = ArtworkSteps(
                names = { record("names", lock); ApiResult.Ok(Unit) },
                importNeeded = { !artworkImportDone },
                import = { record("artworkImport", lock); artworkImportDone = true; ApiResult.Ok(Unit) },
                flushChoices = { flush().also { record("flush", lock); calls.remove("flush") } },
                feed = { record("feed", lock); synced },
                dropConfirmed = { record("dropConfirmed", lock) },
                settings = { record("settings", lock) },
                pictures = { record("pictures", lock); fills.removeAt(0) },
                cleanUp = { record("cleanUp", lock) },
            ),
        )
    }

    @Test fun artworkStepsRunInOrderAfterTheLibrary() = runBlocking {
        val run = artworkSteps().run()
        assertEquals(
            listOf(
                "library", "userData", "names(locked)", "artworkImport", "flush(locked)", "feed(locked)", "dropConfirmed(locked)",
                "settings(locked)", "pictures", "pictures", "cleanUp",
            ),
            calls,
        )
        assertNull(run.artworkStopped)
    }

    @Test fun aFailedArtworkStepDoesNotStopTheLibrary() = runBlocking {
        flush = { ApiResult.Unreachable }
        val run = artworkSteps().run()
        assertEquals(listOf("library", "userData", "names(locked)", "artworkImport", "flush(locked)"), calls)
        assertEquals(synced, run.library)
        assertEquals(synced, run.userData)
        assertEquals("choices", run.artworkStopped)
    }

    @Test fun importRunsUntilOkOutsideTheLock() = runBlocking {
        artworkSteps().run()
        calls.clear()
        fills = mutableListOf(FillResult(0, 0, 0))
        artworkSteps().run()
        assertFalse(calls.any { it.startsWith("artworkImport") })
    }

    @Test fun picturesRunAfterTheLockIsReleased() = runBlocking {
        artworkSteps().run()
        assertEquals(listOf("pictures", "pictures"), calls.filter { it.startsWith("pictures") })
    }

    @Test fun aWholeBatchThatFailsStopsThePictures() = runBlocking {
        fills = mutableListOf(FillResult(0, 50, 80), FillResult(50, 0, 0))
        artworkSteps().run()
        assertEquals(1, calls.count { it.startsWith("pictures") })
    }

    @Test fun noArtworkStepsWhenTheLibraryFailed() = runBlocking {
        library = { calls += "library"; SyncResult.Failed(ApiResult.Unreachable) }
        val run = artworkSteps().run()
        assertEquals(listOf("library", "userData"), calls)
        assertNull(run.artworkStopped)
    }

    @Test fun waitingChoicesKeepTheJobRetrying() {
        val run = SyncRun(synced, null, synced, artworkStopped = "choices")
        assertEquals(SyncAction.RETRY, syncOutcome(run, queueEmpty = false, attempt = 1))
        assertEquals(SyncAction.SUCCESS, syncOutcome(run, queueEmpty = true, attempt = 1))
        assertEquals(SyncAction.SUCCESS, syncOutcome(run, queueEmpty = false, attempt = SYNC_ATTEMPTS))
    }

    // Final review I1: the attach screen's first sync leaves the artwork to the sync job.
    @Test fun theAttachRunLeavesTheArtworkToTheSyncJob() = runBlocking {
        artworkSteps().run(withArtwork = false)
        assertEquals(listOf("library", "userData"), calls)
    }

    // Final review I2: two runs never copy pictures or import at the same time; the second leaves it to the first.
    @Test fun twoRunsNeverCopyPicturesAtOnce() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var copying = 0
        var most = 0
        val lock = Mutex()
        fun steps() = SyncAll(
            lock = lock,
            library = { synced },
            importNeeded = { false },
            import = { ApiResult.NotFound },
            userData = { synced },
            artwork = ArtworkSteps(
                names = { ApiResult.Ok(Unit) },
                importNeeded = { false },
                import = { ApiResult.Ok(Unit) },
                flushChoices = { ApiResult.Ok(Unit) },
                feed = { synced },
                dropConfirmed = {},
                settings = {},
                pictures = {
                    copying++
                    most = maxOf(most, copying)
                    release.await()
                    copying--
                    FillResult(0, 0, 0)
                },
                cleanUp = {},
            ),
        )
        val shared = steps()
        val first = async { shared.run() }
        yield()
        val second = async { shared.run() }
        yield()
        release.complete(Unit)
        first.await()
        second.await()
        assertEquals(1, most)
    }

    // Phase 4B (D-127): the positions after the hides, once the library synced.

    private val here = ProgressSyncResult.Synced(sent = 1, changed = 0, imported = null)
    private var progress: suspend () -> ProgressSyncResult = { calls += "progress"; here }
    private var left: (Long) -> Int = { 0 }

    private fun withProgress(artwork: ArtworkSteps? = null) = SyncAll(
        lock = Mutex(),
        library = { library() },
        importNeeded = { false },
        import = { ApiResult.NotFound },
        userData = { calls += "userData"; synced },
        artwork = artwork,
        progress = { progress() },
        progressLeft = { left(it) },
        clock = { 5_000 },
    )

    @Test fun thePositionsComeAfterTheLibraryAndTheHides() = runBlocking {
        val run = withProgress().run()
        assertEquals(listOf("library", "userData", "progress"), calls)
        assertEquals(here, run.progress)
        assertEquals(0, run.progressLeft)
    }

    @Test fun withoutTheLibraryThePositionsWait() = runBlocking {
        library = { calls += "library"; SyncResult.Failed(ApiResult.Unreachable) }
        val run = withProgress().run()
        assertEquals(listOf("library", "userData"), calls)
        assertNull(run.progress)
    }

    /** The attach screen's run: the first sync says how much of the watch history went up. */
    @Test fun theAttachRunTakesThePositionsToo() = runBlocking {
        withProgress(ArtworkSteps({ error("") }, { false }, { error("") }, { error("") }, { error("") }, {}, {}, { error("") }, {})).run(withArtwork = false)
        assertEquals(listOf("library", "userData", "progress"), calls)
    }

    /** Only what waited before the run counts: a film being watched always has a newer save. */
    @Test fun whatIsLeftIsCountedFromTheStartOfTheRun() = runBlocking {
        left = { before -> if (before == 5_000L) 2 else 99 }
        assertEquals(2, withProgress().run().progressLeft)
    }

    @Test fun positionsThatDidNotGoAreTriedAgain() {
        val failed = SyncRun(synced, null, synced, progress = ProgressSyncResult.Failed(ApiResult.Unreachable), progressLeft = 1)
        assertEquals(SyncAction.RETRY, syncOutcome(failed, queueEmpty = false, attempt = 1))
        assertEquals(SyncAction.SUCCESS, syncOutcome(failed, queueEmpty = false, attempt = SYNC_ATTEMPTS))
        val refused = SyncRun(synced, null, synced, progress = here, progressLeft = 1)
        assertEquals("rule 13: one the server could not take", SyncAction.RETRY, syncOutcome(refused, queueEmpty = false, attempt = 1))
        val nothingToSend = failed.copy(progressLeft = 0)
        assertEquals(SyncAction.SUCCESS, syncOutcome(nothingToSend, queueEmpty = true, attempt = 1))
    }

    @Test fun aNewerSaveMadeMeanwhileDoesNotKeepTheJobTrying() {
        val run = SyncRun(synced, null, synced, progress = here, progressLeft = 0)
        assertEquals(SyncAction.SUCCESS, syncOutcome(run, queueEmpty = false, attempt = 1))
    }

    @Test fun aDeviceRemovedWhileThePositionsWentIsRemoved() {
        val run = SyncRun(synced, null, synced, progress = ProgressSyncResult.Failed(ApiResult.DeviceRemoved))
        assertEquals(SyncAction.REMOVED, syncOutcome(run, queueEmpty = true, attempt = 1))
        val signedOut = run.copy(progress = ProgressSyncResult.Failed(ApiResult.Unauthenticated))
        assertEquals(SyncAction.REMOVED, syncOutcome(signedOut, queueEmpty = true, attempt = 1))
    }
}
