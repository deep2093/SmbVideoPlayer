package com.deepak.videolibrary.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A blocking call that ends with the coroutine that waits for it (D-176). No network: the client answers, or doesn't, by itself. */
class EndingCallTest {
    private val asked = CountDownLatch(1)
    private var answers = false

    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        asked.countDown()
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (!answers) {
            if (chain.call().isCanceled() || System.nanoTime() > end) throw IOException("Ended")
            Thread.sleep(5)
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("").body("picture".toResponseBody()).build()
    }.build()

    private fun call() = client.newCall(Request.Builder().url("https://server.test/sheet").build())

    @Test fun aCallNobodyWaitsForEndsAtOnce() = runBlocking {
        val call = call()
        val download = async(Dispatchers.Default) { runCatching { call.endingWithItsJob { withContext(Dispatchers.IO) { call.execute().close() } } } }
        assertTrue(asked.await(2, TimeUnit.SECONDS))
        assertNotNull("it ended", withTimeoutOrNull(1_000) { download.cancelAndJoin() })
        assertTrue(call.isCanceled())
    }

    @Test fun anAnswerComesThrough() = runBlocking {
        answers = true
        val call = call()
        assertEquals("picture", call.endingWithItsJob { withContext(Dispatchers.IO) { call.execute().use { it.body!!.string() } } })
        assertFalse(client.dispatcher.runningCallsCount() > 0)
    }

    @Test(expected = IOException::class) fun aFailureComesThrough(): Unit = runBlocking {
        call().endingWithItsJob { throw IOException("No answer") }
    }
}
