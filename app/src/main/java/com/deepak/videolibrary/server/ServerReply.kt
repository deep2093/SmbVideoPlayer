package com.deepak.videolibrary.server

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import com.skywing.api.Problem
import kotlinx.serialization.json.Json
import okhttp3.Response
import java.io.IOException

/**
 * What came back instead of a stream: the [status], the seconds after which to ask again, and the server's own word for it
 * ([code]; empty when that can't be read). Null as the [code]: the reply isn't one of the server's own errors.
 */
class ServerReply(val status: Int, val retryAfterS: Long? = null, val code: String? = null) {
    /**
     * The front door answered by itself, as the server behind it is starting again (D-173): that is no answer. The server's
     * own errors always come with their code; the kit tells them apart the same way.
     */
    val isFrontDoorOnly: Boolean get() = code == null && status in 502..504

    /** The server can't give it now and says so: it is stopping, or its drive isn't ready. Not: it is busy for others. */
    val isForNow: Boolean get() = code == "unavailable"
}

internal fun serverReply(status: Int, headers: Map<String, List<String>>, body: ByteArray): ServerReply {
    fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()?.trim()
    val isProblem = header("Content-Type").orEmpty().startsWith("application/problem+json", ignoreCase = true)
    val code = if (isProblem) runCatching { PROBLEM.decodeFromString(Problem.serializer(), body.decodeToString()).code }.getOrDefault("") else null
    return ServerReply(status, header("Retry-After")?.toLongOrNull(), code)
}

/**
 * Why no bytes of a film came: the server refused them, for good or for now, or only the front door answered, which is as if nobody
 * had (D-173).
 */
internal fun notServed(response: Response): IOException {
    val words = if (response.isSuccessful) ByteArray(0) else response.peekBody(PROBLEM_BYTES).bytes()
    val reply = serverReply(response.code, response.headers.toMultimap(), words)
    if (reply.isFrontDoorOnly) return IOException("The server is starting again")
    return NotFromServer(response.code, "Not served: ${response.code}", reply.isForNow)
}

private val PROBLEM = Json { ignoreUnknownKeys = true }
private const val PROBLEM_BYTES = 16_384L

/** The reply in an error of the player; null when nothing answered. */
@OptIn(UnstableApi::class)
fun Throwable.serverReply(): ServerReply? = generateSequence(this) { it.cause }
    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
    ?.let { serverReply(it.responseCode, it.headerFields, it.responseBody) }
