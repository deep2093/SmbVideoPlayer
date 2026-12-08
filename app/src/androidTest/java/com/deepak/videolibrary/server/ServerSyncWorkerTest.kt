package com.deepak.videolibrary.server

import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.deepak.videolibrary.ServiceLocator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The attached library's sync job (D-082, D-083). Its order and lock are SyncAllTest's (JVM). */
class ServerSyncWorkerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun worker(libraryId: String) = TestListenableWorkerBuilder<ServerSyncWorker>(context)
        .setInputData(workDataOf("libraryId" to libraryId))
        .build()

    @Test fun notAttachedSucceedsWithoutCalls() = runBlocking {
        val services = ServiceLocator.get(context)
        assumeTrue(services.server == null)
        assertEquals(ListenableWorker.Result.success(), worker(services.libraryId).doWork())
    }

    @Test fun otherLibraryFails() = runBlocking {
        assertEquals(ListenableWorker.Result.failure(), worker("another-library").doWork())
    }

    @Test fun enqueueAppendsWhileOneRuns() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val libraryId = "worker-test-library"
        // The first waits for its network condition (never met in the test); the second is appended, not dropped.
        ServerSyncWorker.enqueue(context, libraryId)
        ServerSyncWorker.enqueue(context, libraryId)
        val jobs = WorkManager.getInstance(context).getWorkInfosForUniqueWork(ServerSyncWorker.name(libraryId)).get()
        assertEquals(2, jobs.size)
        assertEquals(setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED), jobs.map { it.state }.toSet())
    }
}
