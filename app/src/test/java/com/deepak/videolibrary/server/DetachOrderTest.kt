package com.deepak.videolibrary.server

import com.skywing.client.connect.LeaveResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

/** The order of a detach, on the JVM (the database cases are in the instrumented DetachTest). */
class DetachOrderTest {
    private val calls = mutableListOf<String>()

    private fun detach(
        flush: suspend () -> Unit = { calls += "flush" },
        leave: suspend () -> LeaveResult = { calls += "leave"; LeaveResult.Left },
    ) = Detach(
        flush = flush,
        leave = leave,
        forgetKey = { calls += "forgetKey" },
        clearSecrets = { calls += "clearSecrets" },
        clearAttachment = { calls += "clearAttachment" },
        clearServerData = { calls += "clearServerData" },
        close = { calls += "close" },
    )

    // The server's data goes first: a stop cut short there comes back attached with empty server tables (a resync),
    // never detached with an old cursor.
    private val localCleanUp = listOf("clearServerData", "forgetKey", "clearSecrets", "clearAttachment", "close")

    @Test
    fun detachFlushesFirst() = runBlocking {
        assertEquals(LeaveResult.Left, detach().run())
        assertEquals(listOf("flush", "leave") + localCleanUp, calls)
    }

    @Test
    fun unreachableServerStillDetaches() = runBlocking {
        assertEquals(LeaveResult.ServerNotReached, detach(leave = { calls += "leave"; LeaveResult.ServerNotReached }).run())
        assertEquals(listOf("flush", "leave") + localCleanUp, calls)
    }

    @Test
    fun failuresOnTheWayStillDetach() = runBlocking {
        val result = detach(flush = { throw IOException("gone") }, leave = { throw IOException("gone") }).run()
        assertEquals(LeaveResult.ServerNotReached, result)
        assertEquals(localCleanUp, calls)
    }

    @Test
    fun aFailingStepDoesNotStopTheOthers() = runBlocking {
        val failing = Detach(
            flush = { calls += "flush" },
            leave = { calls += "leave"; LeaveResult.Left },
            forgetKey = { calls += "forgetKey" },
            clearSecrets = { calls += "clearSecrets"; throw IllegalStateException("disk") },
            clearAttachment = { calls += "clearAttachment" },
            clearServerData = { calls += "clearServerData" },
            close = { calls += "close" },
        )
        assertThrows(IllegalStateException::class.java) { runBlocking { failing.run() } }
        assertEquals(listOf("flush", "leave") + localCleanUp, calls)
    }

    /** Phase 4C (D-133): a server-only device's videos go too: after the server's data, before the attachment. */
    @Test
    fun serverOnlyForgetsTheVideosToo() = runBlocking {
        val serverOnly = Detach(
            flush = { calls += "flush" },
            leave = { calls += "leave"; LeaveResult.Left },
            forgetKey = { calls += "forgetKey" },
            clearSecrets = { calls += "clearSecrets" },
            clearAttachment = { calls += "clearAttachment" },
            clearServerData = { calls += "clearServerData" },
            close = { calls += "close" },
            forgetVideos = { calls += "forgetVideos" },
        )
        assertEquals(LeaveResult.Left, serverOnly.run())
        assertEquals(listOf("flush", "leave", "clearServerData", "forgetVideos", "forgetKey", "clearSecrets", "clearAttachment", "close"), calls)
    }

    // Phase 3B: before leaving, the waiting hand choices are sent once, even when the user-data flush fails.
    @Test
    fun aWaitingChoiceIsSentOnceBeforeLeaving() = runBlocking {
        val sent = mutableListOf<String>()
        flushEach({ sent += "userData"; throw IOException("away") }, { sent += "choices" })
        assertEquals(listOf("userData", "choices"), sent)
    }

    @Test
    fun lookupWorkersStandAsideWhenAttached() {
        assertEquals(false, ownLookupsRun(attached = true))
        assertEquals(true, ownLookupsRun(attached = false))
    }
}

