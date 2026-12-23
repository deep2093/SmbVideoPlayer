package com.deepak.videolibrary.server

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.skywing.api.SpriteIndex
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
import java.util.concurrent.CopyOnWriteArrayList

/** The seek-bar stills from the server: sheets fetched once and kept within their limit (Phase 3B, D-108). */
class ServerStillsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var cache: File
    private val fetched = CopyOnWriteArrayList<HttpUrl>()
    private var asked = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** What the line does before a sheet comes. */
    @Volatile private var line: suspend (HttpUrl) -> Unit = {}
    private var index: ApiResult<SpriteIndex> = ApiResult.Ok(SpriteIndex(10_000, 8, 32, 18, 2, 2, 2))

    private val calls = object : StillsCalls {
        override suspend fun index(itemId: String): ApiResult<SpriteIndex> = index.also { asked++ }
        override fun sheetUrl(itemId: String, n: Int, version: Long): HttpUrl = "https://home.example.test/api/v1/items/$itemId/sprites/$n?v=$version".toHttpUrl()
    }

    /** A 2 × 2 sheet of 32 × 18 stills, written as the server would send it. */
    private val fetch: suspend (HttpUrl, File) -> Boolean = { url, file ->
        fetched += url
        line(url)
        val sheet = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        sheet.recycle()
        true
    }

    @Before fun open() {
        cache = File(context.cacheDir, "stills-test-${System.nanoTime()}").apply { mkdirs() }
    }

    @After fun close() {
        scope.cancel()
        cache.deleteRecursively()
    }

    @Test fun sheetIsFetchedOnceAndCached() = runBlocking {
        val stills = ServerStills(calls, cache, fetch, scope)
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
        val stills = ServerStills(calls, cache, fetch, scope, maxBytes = 1)
        for (item in 1..4) stills.stillAt("itm_$item", 1, 0)
        val kept = File(cache, "server-stills").listFiles().orEmpty()
        assertTrue("at most the newest sheet is kept: ${kept.size}", kept.size <= 1)
    }

    @Test fun noAnswerGivesNull() = runBlocking {
        index = ApiResult.Unreachable
        val stills = ServerStills(calls, cache, fetch, scope)
        assertNull(stills.stillAt("itm_1", 3, 0))
        assertTrue(fetched.isEmpty())
        index = ApiResult.Ok(SpriteIndex(10_000, 8, 32, 18, 2, 2, 2))
        assertNotNull("the next place asks again", stills.stillAt("itm_1", 3, 10_000))
    }

    /** D-176: a film that has none is asked for once, not at every place of the finger. */
    @Test fun aFilmWithoutStillsIsAskedOnce() = runBlocking {
        index = ApiResult.NotFound
        val stills = ServerStills(calls, cache, fetch, scope)
        assertNull(stills.stillAt("itm_1", 3, 0))
        assertNull(stills.stillAt("itm_1", 3, 10_000))
        assertEquals(1, asked)
        index = ApiResult.Ok(SpriteIndex(10_000, 8, 32, 18, 2, 2, 2))
        assertNotNull("the server has made them meanwhile: another version", stills.stillAt("itm_1", 4, 0))
    }

    /** D-176: the line is slow, and the finger goes on to a place in another sheet. */
    @Test fun aSlowSheetDoesNotHoldUpTheNextPlace() = runBlocking {
        val began = CompletableDeferred<Unit>()
        val ended = CompletableDeferred<Unit>()
        line = { url ->
            if (url.encodedPath.endsWith("/0")) {
                began.complete(Unit)
                try { awaitCancellation() } finally { ended.complete(Unit) }
            }
        }
        val stills = ServerStills(calls, cache, fetch, scope)
        val first = async(Dispatchers.Default) { stills.stillAt("itm_1", 3, 0) }
        withTimeout(5_000) { began.await() }
        assertNotNull(withTimeout(5_000) { stills.stillAt("itm_1", 3, 40_000) })
        withTimeout(5_000) { ended.await() }
        assertNull("nobody looks there any more", withTimeout(5_000) { first.await() })
    }

    /** The first download of a sheet is still ending when the finger is back at it: they don't get into each other's way. */
    @Test fun backAtASheetItIsFetchedAnew() = runBlocking {
        val began = CompletableDeferred<Unit>()
        line = { url ->
            if (url.encodedPath.endsWith("/0") && began.complete(Unit)) withContext(NonCancellable) { delay(1_000) }
        }
        val stills = ServerStills(calls, cache, fetch, scope)
        val first = async(Dispatchers.Default) { stills.stillAt("itm_1", 3, 0) }
        withTimeout(5_000) { began.await() }
        assertNotNull(withTimeout(900) { stills.stillAt("itm_1", 3, 40_000) })
        assertNotNull(withTimeout(5_000) { stills.stillAt("itm_1", 3, 10_000) })
        first.await()
        delay(1_200)
        assertNotNull(stills.stillAt("itm_1", 3, 20_000))
        assertEquals("no half sheets are left", listOf("itm_1-3-0.jpg", "itm_1-3-1.jpg"), File(cache, "server-stills").list().orEmpty().sorted())
    }

    @Test fun manyPlacesOnOneSheetAreOneDownload() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        line = { gate.await() }
        val stills = ServerStills(calls, cache, fetch, scope)
        val places = (0..3).map { async(start = CoroutineStart.UNDISPATCHED) { stills.stillAt("itm_1", 3, it * 10_000L) } }
        delay(200)
        gate.complete(Unit)
        val pictures = withTimeout(5_000) { places.awaitAll() }
        assertEquals(1, fetched.size)
        assertNotNull("the newest place has its picture", pictures.last())
        assertEquals("the places before it are over", 1, pictures.count { it != null })
    }
}
