package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ImportSummary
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

    private fun steps(lock: Mutex = Mutex()) = SyncAll(
        lock = lock,
        library = { library() },
        importNeeded = { !importDone },
        import = {
            calls += "import"
            importDone = true
            ApiResult.Ok(ImportSummary(applied = 2, skippedOlder = 0, unmatched = 1, unmatchedSample = listOf("x")))
        },
        userData = { calls += "userData"; synced },
    )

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
}
