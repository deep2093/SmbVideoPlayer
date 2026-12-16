package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** One admin unlock for the whole app: the admin page, the artwork pages and the setup (Build 2, design 5.1). */
class AdminGateTest {
    private var now = 0L
    private var answer: () -> ApiResult<*> = { ApiResult.Ok(Unit) }
    private val gate = AdminGate({ answer() }, { now })

    @Test fun opensOnlyWhenTheServerSaysYes() = runBlocking {
        answer = { ApiResult.Refused("wrong_password") }
        assertEquals(ApiResult.Refused("wrong_password"), gate.unlock("sample".toCharArray()))
        assertFalse(gate.isOpen())
        answer = { ApiResult.Ok(Unit) }
        assertEquals(ApiResult.Ok(Unit), gate.unlock("sample".toCharArray()))
        assertTrue(gate.isOpen())
    }

    @Test fun zeroesThePasswordEveryTime() {
        val answers = listOf<() -> ApiResult<*>>(
            { ApiResult.Ok(Unit) },
            { ApiResult.Refused("wrong_password") },
            { throw IOException("sample") },
        )
        answers.forEachIndexed { index, next ->
            answer = next
            val password = "sample".toCharArray()
            if (index == 2) assertThrows(IOException::class.java) { runBlocking { gate.unlock(password) } }
            else runBlocking { gate.unlock(password) }
            assertArrayEquals("answer $index", CharArray(6), password)
        }
    }

    @Test fun closesAfterNineMinutes() = runBlocking {
        gate.unlock("sample".toCharArray())
        now = AdminGate.OPEN_MS - 1
        assertTrue(gate.isOpen())
        now = AdminGate.OPEN_MS
        assertFalse(gate.isOpen())
    }

    @Test fun closeShutsAtOnce() = runBlocking {
        gate.unlock("sample".toCharArray())
        gate.close()
        assertFalse(gate.isOpen())
    }
}
