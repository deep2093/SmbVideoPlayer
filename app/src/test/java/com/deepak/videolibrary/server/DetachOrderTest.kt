package com.deepak.videolibrary.server

import com.skywing.client.connect.LeaveResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    private val localCleanUp = listOf("forgetKey", "clearSecrets", "clearAttachment", "clearServerData", "close")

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
}
