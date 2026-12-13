package com.deepak.videolibrary.server

import com.deepak.videolibrary.data.VideoEntity
import com.skywing.api.ArtworkCandidate
import com.skywing.api.ArtworkChoiceResult
import com.skywing.api.ArtworkEntry
import com.skywing.api.CandidateDetails
import com.skywing.api.ReviewAnswer
import com.skywing.api.ReviewCounts
import com.skywing.api.ReviewEntry
import com.skywing.api.ReviewPage
import com.skywing.api.ReviewSearch
import com.skywing.api.ReviewSearchResult
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The review list while attached comes from SkyWing Server (Phase 3B, D-110). */
class ServerReviewTest {
    private val asked = mutableListOf<String>()
    private val answers = mutableListOf<Pair<String, ReviewAnswer>>()
    private val searches = mutableListOf<Pair<String, ReviewSearch>>()
    private var answerReply: ApiResult<ArtworkChoiceResult> = ApiResult.Ok(ArtworkChoiceResult(true, ArtworkEntry("item", "itm_1", changeSeq = 1)))
    private var searchReply: ApiResult<ReviewSearchResult> = ApiResult.Ok(ReviewSearchResult("Found 1 scene."))
    private val film = VideoEntity(
        id = 7, relativePath = "Films/a.mkv", name = "a.mkv", parentDir = "Films", size = 1, modified = 1, groupKey = "a",
        lastSeenSession = 1, addedAt = 1, serverId = "itm_1",
    )
    private val candidate = ArtworkCandidate(
        "cand_1", "tpdb", "Sample scene", 2, method = "phash",
        details = CandidateDetails(studio = "Sample studio", performers = listOf("Sample performer"), date = "2020-01-02", duration = 1_800),
    )
    private val entry = ReviewEntry("rev_1", "scene", "item", "itm_1", "a.mkv", listOf(candidate), 5)

    private val calls = object : ReviewCalls {
        override suspend fun page(group: String, cursor: String?, limit: Int): ApiResult<ReviewPage> {
            asked += group
            return ApiResult.Ok(ReviewPage(listOf(entry), "next", ReviewCounts(scenes = 1)))
        }
        override suspend fun answer(id: String, answer: ReviewAnswer) = answerReply.also { answers += id to answer }
        override suspend fun searchTitle(id: String, search: ReviewSearch) = searchReply.also { searches += id to search }
    }

    private fun review(group: String = "scene") = ServerReview(calls, group, videos = { ids -> if ("itm_1" in ids) mapOf("itm_1" to film) else emptyMap() }, clock = { 42 })

    @Test fun entriesBecomeRowsWithTheirDetails() = runBlocking {
        val rows = review().page(null)
        assertEquals("next", rows.next)
        val row = rows.rows.single()
        assertEquals(film, row.video)
        assertEquals("a.mkv", row.label)
        val shown = row.candidates.single()
        assertEquals("Sample studio", shown.studio)
        assertEquals(listOf("Sample performer"), shown.performers)
        assertEquals("2020-01-02", shown.date)
        assertEquals(1_800L, shown.durationSeconds)
        assertEquals("phash", shown.method)
        assertEquals(CandidateRef("cand_1", 0, false), candidateRefOf(shown.pictureUrl!!))
    }

    @Test fun acceptSendsTheCandidateAndTime() = runBlocking {
        val review = review()
        val row = review.page(null).rows.single()
        assertNull(review.accept(row, row.candidates.single()))
        assertNull(review.reject(row, row.candidates.single()))
        assertEquals(
            listOf("rev_1" to ReviewAnswer("accept", 42, "cand_1"), "rev_1" to ReviewAnswer("reject", 42, "cand_1")),
            answers,
        )
    }

    @Test fun rejectAllNeedsNoCandidate() = runBlocking {
        val review = review()
        assertNull(review.rejectAll(review.page(null).rows.single()))
        assertEquals(ReviewAnswer("rejectAll", 42, null), answers.single().second)
    }

    @Test fun searchAgainShowsTheServersMessage() = runBlocking {
        val review = review()
        searchReply = ApiResult.Ok(ReviewSearchResult("Found 1 scene.", listOf(candidate)))
        val found = review.searchAgain(review.page(null).rows.single(), "Sample")
        assertEquals("Found 1 scene.", found.message)
        assertEquals(listOf("cand_1"), found.candidates.map { it.id })
        assertEquals("rev_1" to ReviewSearch("Sample"), searches.single())
    }

    @Test fun unreachableGivesTheDialogsFailureText() = runBlocking {
        val review = review()
        val row = review.page(null).rows.single()
        answerReply = ApiResult.Unreachable
        assertEquals("The server didn't answer. Try again.", review.accept(row, row.candidates.single()))
        searchReply = ApiResult.Unreachable
        assertEquals("The server didn't answer. Try again.", review.searchAgain(row, "Sample").message)
    }

    @Test fun groupsUseTheKitsNames() = runBlocking {
        review("scene").page(null)
        review("portrait").page(null)
        review("movie").page(null)
        assertEquals(listOf("scene", "portrait", "movie"), asked)
    }
}
