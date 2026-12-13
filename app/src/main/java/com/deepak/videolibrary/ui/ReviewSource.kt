package com.deepak.videolibrary.ui

import com.deepak.videolibrary.data.VideoEntity

/** One suggestion in the review list while attached (Phase 3B, D-110); [pictureUrl] names the server's candidate picture. */
data class ReviewCandidate(
    val id: String,
    val title: String,
    val provider: String,
    val studio: String? = null,
    val performers: List<String> = emptyList(),
    val date: String? = null,
    val durationSeconds: Long? = null,
    val year: String? = null,
    val disambiguation: String? = null,
    val method: String? = null,
    val pictureUrl: String? = null,
)

/** One film, folder or name waiting for a person; [video] is the film in the library, when it is one. */
data class ReviewRow(
    val id: String,
    val group: String,
    val ownerKind: String,
    val ownerId: String,
    val label: String,
    val video: VideoEntity?,
    val candidates: List<ReviewCandidate>,
    val updatedAt: Long,
)

/** A page of rows; [next] null on the last one; [problem] the text to show when the page could not be read. */
data class ReviewRows(val rows: List<ReviewRow>, val next: String?, val problem: String? = null)

/** What "Search ThePornDB" found, with the text to show under the box. */
data class SearchAgainResult(val message: String, val candidates: List<ReviewCandidate>)

/** The review list of one group (`scene`, `portrait` or `movie`, as the kit names them) while attached. */
interface ReviewSource {
    val group: String

    suspend fun page(cursor: String?): ReviewRows

    /** Null when it worked, else the text to show. */
    suspend fun accept(row: ReviewRow, candidate: ReviewCandidate): String?

    suspend fun reject(row: ReviewRow, candidate: ReviewCandidate): String?

    suspend fun rejectAll(row: ReviewRow): String?

    /** Scenes only: "Search ThePornDB" for another title. */
    suspend fun searchAgain(row: ReviewRow, text: String): SearchAgainResult
}
