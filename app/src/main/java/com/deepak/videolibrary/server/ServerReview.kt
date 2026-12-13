package com.deepak.videolibrary.server

import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.ui.ReviewCandidate
import com.deepak.videolibrary.ui.ReviewRow
import com.deepak.videolibrary.ui.ReviewRows
import com.deepak.videolibrary.ui.ReviewSource
import com.deepak.videolibrary.ui.SearchAgainResult
import com.skywing.api.ArtworkCandidate
import com.skywing.api.ArtworkChoiceResult
import com.skywing.api.ReviewAnswer
import com.skywing.api.ReviewPage
import com.skywing.api.ReviewSearch
import com.skywing.api.ReviewSearchResult
import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ArtworkReviewApi

/** The kit's review-list calls, so a test can stand in for the server. */
interface ReviewCalls {
    suspend fun page(group: String, cursor: String?, limit: Int): ApiResult<ReviewPage>

    suspend fun answer(id: String, answer: ReviewAnswer): ApiResult<ArtworkChoiceResult>

    suspend fun searchTitle(id: String, search: ReviewSearch): ApiResult<ReviewSearchResult>
}

/** [ReviewCalls] over the kit. */
class KitReviewCalls(private val api: ArtworkReviewApi) : ReviewCalls {
    override suspend fun page(group: String, cursor: String?, limit: Int) = api.page(group, cursor, limit)

    override suspend fun answer(id: String, answer: ReviewAnswer) = api.answer(id, answer)

    override suspend fun searchTitle(id: String, search: ReviewSearch) = api.searchTitle(id, search)
}

/**
 * The review list of [group] from SkyWing Server (D-110): entries become the dialogs' rows (the film from the library
 * by its server id, through [videos]; the provider's picture by the server's candidate id), and answers go back with
 * the time they were made.
 */
class ServerReview(
    private val calls: ReviewCalls,
    override val group: String,
    private val videos: suspend (List<String>) -> Map<String, VideoEntity>,
    private val clock: () -> Long = System::currentTimeMillis,
) : ReviewSource {
    override suspend fun page(cursor: String?): ReviewRows = when (val reply = calls.page(group, cursor, PAGE)) {
        is ApiResult.Ok -> {
            val entries = reply.value.entries
            val films = videos(entries.filter { it.ownerKind == "item" }.map { it.ownerId })
            ReviewRows(
                entries.map { entry ->
                    ReviewRow(
                        entry.id, entry.group, entry.ownerKind, entry.ownerId, entry.label,
                        films[entry.ownerId].takeIf { entry.ownerKind == "item" },
                        entry.suggestions.map(::candidateOf), entry.updatedAt,
                    )
                },
                reply.value.nextCursor,
            )
        }
        else -> ReviewRows(emptyList(), null, problemOf(reply))
    }

    override suspend fun accept(row: ReviewRow, candidate: ReviewCandidate): String? = answer(row, "accept", candidate.id)

    override suspend fun reject(row: ReviewRow, candidate: ReviewCandidate): String? = answer(row, "reject", candidate.id)

    override suspend fun rejectAll(row: ReviewRow): String? = answer(row, "rejectAll", null)

    override suspend fun searchAgain(row: ReviewRow, text: String): SearchAgainResult =
        when (val reply = calls.searchTitle(row.id, ReviewSearch(text))) {
            is ApiResult.Ok -> SearchAgainResult(reply.value.message, reply.value.suggestions.map(::candidateOf))
            else -> SearchAgainResult(problemOf(reply), emptyList())
        }

    private suspend fun answer(row: ReviewRow, action: String, candidateId: String?): String? =
        adminProblem(calls.answer(row.id, ReviewAnswer(action, clock(), candidateId)))

    private fun problemOf(result: ApiResult<*>): String = adminProblem(result) ?: "The server had a problem. Try again."

    private companion object {
        const val PAGE = 50

        fun candidateOf(candidate: ArtworkCandidate) = ReviewCandidate(
            id = candidate.id,
            title = candidate.title,
            provider = if (candidate.provider == "tpdb") "ThePornDB" else "StashDB",
            studio = candidate.details.studio,
            performers = candidate.details.performers,
            date = candidate.details.date,
            durationSeconds = candidate.details.duration,
            year = candidate.details.year,
            disambiguation = candidate.details.disambiguation,
            method = candidate.method,
            pictureUrl = if (candidate.pictures > 0) candidateUrl(candidate.id, 0, false) else null,
        )
    }
}

/** The bytes of [input], or null when it holds more than [max] (a phone photo for the review, final review I6). */
internal fun readAtMost(input: java.io.InputStream, max: Long): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return out.toByteArray()
        if (out.size() + n > max) return null
        out.write(buffer, 0, n)
    }
}
