package com.deepak.videolibrary.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who answered instead of a stream: the server, or only the front door while the server starts again (D-173). */
class ServerReplyTest {
    private fun problem(status: Int, code: String, vararg headers: Pair<String, String>) = serverReply(
        status,
        headers.associate { (name, value) -> name to listOf(value) } + ("content-type" to listOf("application/problem+json; charset=UTF-8")),
        """{"type":"about:blank","title":"Sample","status":$status,"code":"$code","somethingNew":1}""".toByteArray(),
    )

    @Test fun theFrontDoorAloneHasNoProblemToTell() {
        for (status in 502..504) assertTrue("$status", serverReply(status, emptyMap(), ByteArray(0)).isFrontDoorOnly)
        assertTrue(serverReply(502, mapOf("Content-Type" to listOf("text/html")), "<html>".toByteArray()).isFrontDoorOnly)
    }

    @Test fun theServersOwnErrorsAreItsAnswer() {
        assertFalse(problem(502, "unreadable").isFrontDoorOnly)
        assertFalse(problem(503, "conversion_busy", "Retry-After" to "15").isFrontDoorOnly)
        assertFalse("its words can't be read", serverReply(502, mapOf("Content-Type" to listOf("application/problem+json")), "{".toByteArray()).isFrontDoorOnly)
        for (status in listOf(404, 500, 401)) assertFalse("$status", serverReply(status, emptyMap(), ByteArray(0)).isFrontDoorOnly)
    }

    @Test fun whatItSaysIsRead() {
        val reply = problem(503, "conversion_busy", "retry-after" to "15")
        assertEquals("conversion_busy", reply.code)
        assertEquals(15L, reply.retryAfterS)
        assertEquals(503, reply.status)
        assertNull(serverReply(404, emptyMap(), ByteArray(0)).code)
    }

    /** A server that stops says "unavailable" to those who wait for a piece. That is no word about the copy. */
    @Test fun unavailableIsForNow() {
        assertTrue(problem(503, "unavailable", "Retry-After" to "30").isForNow)
        assertFalse(problem(503, "conversion_busy", "Retry-After" to "15").isForNow)
        assertFalse(problem(502, "unreadable").isForNow)
        assertFalse(serverReply(503, emptyMap(), ByteArray(0)).isForNow)
    }
}
