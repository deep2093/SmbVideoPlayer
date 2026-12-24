package com.deepak.videolibrary.player

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.internal.connection.RealCall
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A server made up for the tests of Phase 5D, without a network: the film in assets/stretches (also as next.mkv) and its copies, as
 * fast, as late or as busy as a test wants them. Each copy is the same with any sound; [asked] says with which it was asked for.
 */
class FakeFilms {
    val asked = CopyOnWriteArrayList<String>()
    val calls = ConcurrentHashMap<String, Call>()
    val sent = ConcurrentHashMap<String, Long>()
    val bytesPerSecond = ConcurrentHashMap<String, Int>()

    /** No more than so many bytes of it are sent until this is taken out again: then every machine has the same part of a film loaded. */
    val atMost = ConcurrentHashMap<String, Long>()
    val lateMs = ConcurrentHashMap<String, Long>()
    val busy = CopyOnWriteArrayList<String>()
    val broken = CopyOnWriteArrayList<String>()

    /** How often only the front door answers first, as the server behind it is starting again. */
    val restarts = ConcurrentHashMap<String, Int>()

    /** Over whose connections each of them was asked for last: those of [client], or others. */
    val connections = ConcurrentHashMap<String, ConnectionPool>()
    private val files = ConcurrentHashMap<String, ByteArray>()

    val client = OkHttpClient.Builder().addInterceptor(::answer).build()

    private fun asset(name: String) = InstrumentationRegistry.getInstrumentation().context.assets.open("stretches/$name").use { it.readBytes() }

    /** The film with its first sound only: the player leaves out what it doesn't know, and the others get a codec it never heard of. */
    fun withOneSound() {
        val film = asset("film.mkv")
        val text = String(film, Charsets.ISO_8859_1)
        for (at in listOf(text.indexOf("A_AAC", text.indexOf("A_AAC") + 1), text.indexOf("A_AC3"))) film[at] = 'X'.code.toByte()
        files["film.mkv"] = film
    }

    /** A film like it with two subtitles, "mot 0" to "mot 35" and "word 0" to "word 35". Its file turns on the first one by itself; of that only [every] so many words. */
    fun withItsOwnSubtitle(every: Int = 1) {
        val film = asset("own-subtitle.mkv")
        val text = String(film, Charsets.ISO_8859_1)
        // Four bytes before each word stands whose it is. The player leaves out what belongs to nobody.
        for (word in 0..35) if (word % every > 0) film[text.indexOf("mot $word") - 4] = 0x8F.toByte()
        files["film.mkv"] = film
    }

    /** The same, written in blocks of a second: most of them have no key frame, and a word's place in the index leads to those as well. */
    fun withItsOwnSubtitleInShortBlocks() {
        files["film.mkv"] = asset("short-blocks.mkv")
    }

    /** The same, and its index leads to its subtitles, and to no more than the first [pictures] key frames: the others belong to a track that isn't there. */
    fun withAnIndexOfItsSubtitles(pictures: Int = 0) {
        val film = asset("short-blocks.mkv")
        val text = String(film, Charsets.ISO_8859_1)
        val ofThePicture = "\u00F7\u0081\u0001"
        var at = text.indexOf(ofThePicture, text.lastIndexOf(INDEX))
        check(at > 0)
        var entry = 0
        while (at > 0) {
            if (entry++ >= pictures) film[at + 2] = 9
            at = text.indexOf(ofThePicture, at + 1)
        }
        files["film.mkv"] = film
    }

    /** The same without an index. The player leaves out what it doesn't know. */
    fun withoutAnIndex() {
        val film = asset("short-blocks.mkv")
        val text = String(film, Charsets.ISO_8859_1)
        var at = text.indexOf(INDEX)
        while (at > 0) {
            film[at + 3] = 0x6A
            at = text.indexOf(INDEX, at + 1)
        }
        files["film.mkv"] = film
    }

    /** The same with its index before its tracks. The blocks after them stay where they are. */
    fun withItsIndexBeforeItsTracks() {
        val film = asset("index-in-front.mkv")
        val text = String(film, Charsets.ISO_8859_1)
        val blocks = text.indexOf("\u001F\u0043\u00B6\u0075\u0001").let { if (it > 0) it else text.indexOf("\u001F\u0043\u00B6\u0075", text.lastIndexOf(INDEX)) }
        val index = text.lastIndexOf(INDEX, blocks)
        val tracks = text.lastIndexOf("\u0016\u0054\u00AE\u006B", index)
        files["film.mkv"] = film.copyOfRange(0, tracks) + film.copyOfRange(index, blocks) + film.copyOfRange(tracks, index) + film.copyOfRange(blocks, film.size)
    }

    /** The same, with its last word half a second after its last picture. */
    fun withASubtitleAfterItsEnd() {
        val film = asset("own-subtitle.mkv")
        // Two bytes for its time, one for its flags, and the word.
        val word = String(film, Charsets.ISO_8859_1).indexOf("mot 35")
        val ms = (film[word - 3].toInt() and 0xFF shl 8 or (film[word - 2].toInt() and 0xFF)) + 1_400
        film[word - 3] = (ms shr 8).toByte()
        film[word - 2] = ms.toByte()
        files["film.mkv"] = film
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val path = chain.request().url.encodedPath.removePrefix("/")
        val name = path.replace(Regex("audio/\\d+/"), "")
        asked += path
        calls[name] = chain.call()
        connections[name] = (chain.call() as RealCall).client.connectionPool
        val until = SystemClock.elapsedRealtime() + (lateMs[name] ?: 0)
        while (SystemClock.elapsedRealtime() < until) {
            if (chain.call().isCanceled()) throw IOException("Canceled")
            Thread.sleep(10)
        }
        val answer = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_2)
        val left = restarts[name] ?: 0
        if (left > 0) {
            restarts[name] = left - 1
            return answer.code(502).message("").body(ByteArray(0).toResponseBody()).build()
        }
        if (name in broken) return answer.problem(502, "unreadable")
        if (name in busy) return answer.header("Retry-After", "15").problem(503, "conversion_busy")
        val file = files.getOrPut(name) { asset(name.replace("next.mkv", "film.mkv")) }
        val from = chain.request().header("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
        return answer.code(if (from > 0) 206 else 200).message("")
            .body(Sent(chain.call(), name, file, from).buffer().asResponseBody(null, (file.size - from).toLong())).build()
    }

    /** An error of the server's own. */
    private fun Response.Builder.problem(status: Int, code: String): Response =
        code(status).message("").header("Content-Type", "application/problem+json")
            .body("""{"title":"Sample","status":$status,"code":"$code"}""".toResponseBody("application/problem+json".toMediaType())).build()

    private companion object {
        /** What an MKV file calls its index (Cues). */
        const val INDEX = "\u001C\u0053\u00BB\u006B"
    }

    private inner class Sent(private val call: Call, private val name: String, private val file: ByteArray, private var at: Int) : Source {
        override fun read(sink: Buffer, byteCount: Long): Long {
            while ((sent[name] ?: 0) >= (atMost[name] ?: Long.MAX_VALUE) && !call.isCanceled()) Thread.sleep(10)
            if (call.isCanceled()) throw IOException("Canceled")
            if (at >= file.size) return -1
            val count = minOf(2_048, byteCount.toInt(), file.size - at)
            bytesPerSecond[name]?.let { Thread.sleep(count * 1_000L / it) }
            if (call.isCanceled()) throw IOException("Canceled")
            sink.write(file, at, count)
            at += count
            sent.merge(name, count.toLong(), Long::plus)
            return count.toLong()
        }
        override fun timeout() = Timeout.NONE
        override fun close() = Unit
    }
}
