package com.deepak.videolibrary.server

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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

    private fun answer(status: Int, type: String?, body: String = "") =
        Response.Builder().request(Request.Builder().url("https://server.test/film").build()).protocol(Protocol.HTTP_1_1).code(status).message("")
            .apply { if (type != null) header("Content-Type", type) }.body(body.toResponseBody()).build()

    /** What reads a film piece by piece goes by the same rule: a refusal is over, no answer is tried again. */
    @Test fun aStreamThatIsntServed() {
        val restarting = notServed(answer(502, null))
        assertFalse("$restarting", restarting is NotFromServer)
        val refused = notServed(answer(404, "application/problem+json", """{"title":"Sample","status":404,"code":"not_found"}"""))
        assertEquals(404, (refused as NotFromServer).status)
        assertTrue(notServed(answer(503, "application/problem+json")) is NotFromServer)
        assertTrue("a whole film where a piece was asked for", notServed(answer(200, "video/x-ms-wmv")) is NotFromServer)
    }

    /** "Not now" is no "no": what was sent so far still counts, and it may be asked for again. */
    @Test fun aStreamThatIsntServedNow() {
        fun forNow(status: Int, code: String) =
            (notServed(answer(status, "application/problem+json", """{"title":"Sample","status":$status,"code":"$code"}""")) as NotFromServer).forNow
        assertTrue("it is stopping, or its drive isn't ready", forNow(503, "unavailable"))
        assertFalse(forNow(404, "not_found"))
        assertFalse(forNow(502, "unreadable"))
    }

    /** A server that stops says "unavailable" to those who wait for a piece. That is no word about the copy. */
    @Test fun unavailableIsForNow() {
        assertTrue(problem(503, "unavailable", "Retry-After" to "30").isForNow)
        assertFalse(problem(503, "conversion_busy", "Retry-After" to "15").isForNow)
        assertFalse(problem(502, "unreadable").isForNow)
        assertFalse(serverReply(503, emptyMap(), ByteArray(0)).isForNow)
    }
}
