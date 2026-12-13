package com.deepak.videolibrary.server

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.skywing.api.SpriteIndex
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** The seek-bar stills from the server: sheets fetched once and kept within their limit (Phase 3B, D-108). */
class ServerStillsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var cache: File
    private val fetched = mutableListOf<HttpUrl>()
    private var index: ApiResult<SpriteIndex> = ApiResult.Ok(SpriteIndex(10_000, 8, 32, 18, 2, 2, 2))

    private val calls = object : StillsCalls {
        override suspend fun index(itemId: String): ApiResult<SpriteIndex> = index
        override fun sheetUrl(itemId: String, n: Int, version: Long): HttpUrl = "https://home.example.test/api/v1/items/$itemId/sprites/$n?v=$version".toHttpUrl()
    }

    /** A 2 × 2 sheet of 32 × 18 stills, written as the server would send it. */
    private val fetch: suspend (HttpUrl, File) -> Boolean = { url, file ->
        fetched += url
        val sheet = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        sheet.recycle()
        true
    }

    @Before fun open() {
        cache = File(context.cacheDir, "stills-test-${System.nanoTime()}").apply { mkdirs() }
    }

    @After fun close() {
        cache.deleteRecursively()
    }

    @Test fun sheetIsFetchedOnceAndCached() = runBlocking {
        val stills = ServerStills(calls, cache, fetch)
        val first = stills.stillAt("itm_1", 3, 0)
        assertNotNull(first)
        assertEquals(32, first!!.width)
        assertEquals(18, first.height)
        assertNotNull(stills.stillAt("itm_1", 3, 30_000))
        assertEquals(1, fetched.size)
        assertNotNull(stills.stillAt("itm_1", 3, 40_000))
        assertEquals("the second sheet is fetched for the fifth still", 2, fetched.size)
    }

    @Test fun cacheStaysUnderItsLimit() = runBlocking {
        val stills = ServerStills(calls, cache, fetch, maxBytes = 1)
        for (item in 1..4) stills.stillAt("itm_$item", 1, 0)
        val kept = File(cache, "server-stills").listFiles().orEmpty()
        assertTrue("at most the newest sheet is kept: ${kept.size}", kept.size <= 1)
    }

    @Test fun noAnswerGivesNull() = runBlocking {
        index = ApiResult.Unreachable
        assertNull(ServerStills(calls, cache, fetch).stillAt("itm_1", 3, 0))
        assertTrue(fetched.isEmpty())
    }
}
