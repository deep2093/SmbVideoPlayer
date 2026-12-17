package com.deepak.videolibrary.server

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** The Videos banner's large pictures from the server (D-114 of the server): which, when, and how many are kept. */
class ServerLargePicturesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val asked = mutableListOf<HttpUrl>()

    /** What the server sends: a made-up picture is a text file that holds its width. */
    private var server: (File) -> Boolean = { it.writeText("1920"); true }
    private var away = false
    private var time = 0L

    /** Holds a download up after it has begun. */
    private var hold: CompletableDeferred<Unit>? = null

    private fun pictures(maxBytes: Long = 1_000) = ServerLargePictures(
        dir = File(tmp.root, "large"),
        urlFor = { want ->
            if (away) null else "https://home.example.test/${want.ownerKind}/${want.ownerId}/${want.slot}?v=${want.version}".toHttpUrl()
        },
        fetch = { url, into ->
            asked += url
            hold?.await()
            server(into)
        },
        widthOf = { it.readText().trim().toIntOrNull() ?: 0 },
        maxBytes = maxBytes,
        now = { time },
    )

    private fun small(name: String = "item-itm_a-thumb-7.jpg"): File = File(tmp.root, name).apply { writeText("480") }

    private fun kept(): List<String> = File(tmp.root, "large").list().orEmpty().sorted()

    @Test fun `the large version is asked for at the small one's address`() {
        val small = "https://home.example.test/api/v1/items/itm_a/thumb?v=7".toHttpUrl()
        assertEquals("https://home.example.test/api/v1/items/itm_a/thumb?v=7&size=large", largeUrl(small).toString())
    }

    @Test fun `a film's thumbnail and scene poster have a large version and no other picture does`() = runBlocking {
        val pictures = pictures()
        assertEquals("1920", pictures.of(small("item-itm_a-thumb-7.jpg")) { true }?.readText())
        assertNotNull(pictures.of(small("item-itm_b-c_d-poster-12.jpg")) { true })
        assertEquals(
            listOf("https://home.example.test/item/itm_a/thumb?v=7", "https://home.example.test/item/itm_b-c_d/poster?v=12"),
            asked.map { it.toString() },
        )
        asked.clear()
        val others = listOf(
            "item-itm_a-cover-3.jpg", "item-itm_a-frame-3.jpg", "item-itm_a-thumb-7_t.jpg", "item-itm_a-cover-3.gif",
            "folder-fld_a-poster-3.jpg", "name-nam_a-portrait-3.jpg", "42.jpg", "item-itm_a-thumb-7.strip8.jpg",
        )
        for (name in others) assertNull(name, pictures.of(small(name)) { true })
        assertTrue("nothing is asked for them", asked.isEmpty())
    }

    @Test fun `it is fetched once and kept, and a new version has its own`() = runBlocking {
        val pictures = pictures()
        val first = pictures.of(small()) { true }
        assertEquals(first, pictures.of(small()) { true })
        assertEquals(1, asked.size)
        assertNotNull(pictures.of(small("item-itm_a-thumb-8.jpg")) { true })
        assertEquals(2, asked.size)
        assertEquals("no part of a download is left", listOf("item-itm_a-thumb-7.jpg", "item-itm_a-thumb-8.jpg"), kept())
    }

    @Test fun `without a larger one the small picture stays and the server is left alone for a while`() = runBlocking {
        // A server with none answers 404; one before 0.5.3 does not know the question and sends the small picture.
        for (answer in listOf<(File) -> Boolean>({ false }, { it.writeText("480"); true }, { true })) {
            val pictures = pictures()
            asked.clear()
            server = answer
            repeat(3) { assertNull(pictures.of(small()) { true }) }
            assertEquals("asked once", 1, asked.size)
            assertEquals(emptyList<String>(), kept())
            // It may be made meanwhile: the first run over a library takes about an hour.
            server = { it.writeText("1920"); true }
            time += 10 * 60_000L
            assertNotNull(pictures.of(small()) { true })
            File(tmp.root, "large").deleteRecursively()
        }
    }

    @Test fun `a download that breaks off is tried again the next time`() = runBlocking {
        val pictures = pictures()
        server = { it.writeText("19"); throw IOException("made-up") }
        assertNull(pictures.of(small()) { true })
        assertEquals(emptyList<String>(), kept())
        server = { it.writeText("1920"); true }
        assertNotNull(pictures.of(small()) { true })
    }

    @Test fun `whatever goes wrong the small picture stays and the next time asks again`() = runBlocking {
        val pictures = pictures()
        server = { throw IllegalStateException("made-up: the phone's key store") }
        assertNull(pictures.of(small()) { true })
        server = { it.writeText("1920"); true }
        assertNotNull(pictures.of(small()) { true })
    }

    @Test fun `one that is kept shows while another is still coming`() = runBlocking {
        val pictures = pictures()
        val kept = pictures.of(small()) { true }
        hold = CompletableDeferred()
        val coming = async { pictures.of(small("item-itm_b-thumb-1.jpg")) { true } }
        while (asked.size < 2) delay(1)
        assertEquals(kept, withTimeoutOrNull(2_000) { pictures.of(small()) { true } })
        hold?.complete(Unit)
        assertNotNull(coming.await())
    }

    @Test fun `the network is looked at just before a download and never for a kept picture`() = runBlocking {
        val pictures = pictures()
        hold = CompletableDeferred()
        val first = async { pictures.of(small()) { true } }
        while (asked.isEmpty()) delay(1)
        var onWifi = true
        val second = async { pictures.of(small("item-itm_b-thumb-1.jpg")) { onWifi } }
        delay(50) // it waits for the first
        onWifi = false
        hold?.complete(Unit)
        assertNotNull(first.await())
        assertNull("the Wi-Fi went while it waited", second.await())
        assertEquals(1, asked.size)
        assertNotNull(pictures.of(small()) { error("not asked for a kept picture") })
    }

    @Test fun `an empty file that a power cut left is fetched again`() = runBlocking {
        val large = File(tmp.root, "large").apply { mkdirs() }
        File(large, "item-itm_a-thumb-7.jpg").createNewFile()
        assertEquals("1920", pictures().of(small()) { true }?.readText())
    }

    @Test fun `nothing is fetched while the server is away or the network is not for pictures but a kept one shows`() = runBlocking {
        val pictures = pictures()
        assertNull(pictures.of(small()) { false })
        away = true
        assertNull(pictures.of(small()) { true })
        assertTrue(asked.isEmpty())
        away = false
        val large = pictures.of(small()) { true }
        assertNotNull("being away counts as no answer", large)
        away = true
        assertEquals(large, pictures.of(small()) { false })
    }

    @Test fun `the least recently shown go once they take too much room`() = runBlocking {
        val pictures = pictures(maxBytes = 8) // two made-up pictures of 4 bytes
        fun large(n: Int) = File(tmp.root, "large/item-itm_$n-thumb-1.jpg")
        pictures.of(small("item-itm_1-thumb-1.jpg")) { true }
        pictures.of(small("item-itm_2-thumb-1.jpg")) { true }
        large(1).setLastModified(1_000)
        large(2).setLastModified(2_000)
        time = 3_000
        pictures.of(small("item-itm_1-thumb-1.jpg")) { true } // shown again
        time = 4_000
        pictures.of(small("item-itm_3-thumb-1.jpg")) { true }
        assertEquals(listOf("item-itm_1-thumb-1.jpg", "item-itm_3-thumb-1.jpg"), kept())
    }
}
