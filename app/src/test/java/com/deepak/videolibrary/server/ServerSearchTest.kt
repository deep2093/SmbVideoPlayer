package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ProviderIds
import com.deepak.videolibrary.artwork.online.PerformerProvider
import com.deepak.videolibrary.artwork.online.ProviderException
import com.deepak.videolibrary.artwork.online.SearchOutcome
import com.skywing.api.ArtworkCandidate
import com.skywing.api.ArtworkSearch
import com.skywing.api.ArtworkSearchResult
import com.skywing.api.CandidateDetails
import com.skywing.api.ReviewCounts
import com.skywing.api.ReviewEntry
import com.skywing.api.ReviewPage
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Change cover's searches while attached go to SkyWing Server (Phase 3B, D-110). */
class ServerSearchTest {
    private val sent = mutableListOf<ArtworkSearch>()
    private var reply: ApiResult<ArtworkSearchResult> = ApiResult.Ok(ArtworkSearchResult(emptyList()))
    private val pages = mutableListOf<Pair<String, String?>>()
    private var pageReplies: (String?) -> ApiResult<ReviewPage> = { ApiResult.Ok(ReviewPage(emptyList(), null, ReviewCounts())) }

    private val calls = object : SearchCalls {
        override suspend fun search(search: ArtworkSearch): ApiResult<ArtworkSearchResult> = reply.also { sent += search }
        override suspend fun page(group: String, cursor: String?, limit: Int): ApiResult<ReviewPage> {
            pages += group to cursor
            return pageReplies(cursor)
        }
        override fun pictureUrl(id: String, n: Int): HttpUrl = "https://home.example.test/api/v1/artwork/candidates/$id/picture/$n".toHttpUrl()
    }
    private val search = ServerSearch(calls, picture = { null })

    private fun candidate(id: String, pictures: Int = 2) =
        ArtworkCandidate(id, "tpdb", "Sample $id", pictures, details = CandidateDetails(year = "2020", site = "Sample site"))

    @Test fun allowOnceIsSentOnlyWhenTicked() = runBlocking {
        search.performers(ProviderIds.TPDB, "Sample", 1, allowOnce = false)
        search.performers(ProviderIds.STASH_DB, "Sample", 1, allowOnce = true)
        assertEquals(listOf(false, true), sent.map { it.allowOnce })
        assertEquals(listOf("tpdb", "stashdb"), sent.map { it.provider })
        assertEquals("performer", sent.first().kind)
    }

    @Test fun providerFailureMessageIsShownAsToday() = runBlocking {
        reply = ApiResult.Ok(ArtworkSearchResult(emptyList(), message = "The provider's rate limit was reached."))
        val outcome = search.performers(ProviderIds.TPDB, "Sample", 1, allowOnce = false)
        assertEquals("ThePornDB: The provider's rate limit was reached.", (outcome as SearchOutcome.Failed).text)
        val failure = assertThrows(ProviderException::class.java) { runBlocking { search.movies("Sample", allowOnce = false) } }
        assertEquals("ThePornDB: The provider's rate limit was reached.", failure.text)
    }

    @Test fun consentRequiredShowsTheAllowState() = runBlocking {
        reply = ApiResult.Refused("consent_required")
        val outcome = search.performers(ProviderIds.TPDB, "Sample", 1, allowOnce = false) as SearchOutcome.Failed
        assertTrue(outcome.text.contains("Allow this one search"))
        reply = ApiResult.Refused("no_key")
        val noKey = assertThrows(ProviderException::class.java) { runBlocking { search.scenes("Sample", allowOnce = false) } }
        assertEquals("Add the ThePornDB key in Settings > SkyWing Server first.", noKey.text)
    }

    @Test fun candidatesKeepTheirServerIds() = runBlocking {
        reply = ApiResult.Ok(ArtworkSearchResult(listOf(candidate("cand_1", pictures = 3))))
        val found = (search.performers(ProviderIds.TPDB, "Sample", 1, allowOnce = true) as SearchOutcome.Found).candidates.single()
        assertEquals("cand_1", found.performerId)
        assertEquals(CandidateRef("cand_1", 0, once = true), candidateRefOf(found.imageUrl!!))
        assertEquals(3, found.images.size)
        val movie = search.movies("Sample", allowOnce = false).single()
        assertEquals(CandidateRef("cand_1", 0, once = false), candidateRefOf(movie.posterUrl!!))
        assertEquals("2020", movie.year)
        val scenes = search.scenes("Sample", allowOnce = false)
        assertEquals(listOf(0, 1), scenes.map { candidateRefOf(it.imageUrl!!)!!.n })
        assertFalse(candidateRefOf("https://elsewhere.example.test/a.jpg") != null)
    }

    @Test fun pagingAsksTenAtATime() = runBlocking {
        search.performers(ProviderIds.TPDB, "Sample", 3, allowOnce = false)
        assertEquals(3, sent.single().page)
        assertEquals(10, PerformerProvider.PAGE_SIZE)
    }

    @Test fun suggestionsForFindsTheOwnersEntryAndPagesOnce() = runBlocking {
        val mine = ReviewEntry("rev_2", "portrait", "name", "nam_1", "Group", listOf(candidate("cand_9")), 5)
        pageReplies = { cursor ->
            when (cursor) {
                null -> ApiResult.Ok(ReviewPage(listOf(ReviewEntry("rev_1", "portrait", "folder", "fld_1", "Set", listOf(candidate("cand_1")), 6)), "c2", ReviewCounts()))
                else -> ApiResult.Ok(ReviewPage(listOf(mine), null, ReviewCounts()))
            }
        }
        assertEquals(listOf("cand_9"), search.suggestionsFor(ServerOwner("name", "nam_1"), "portrait").map { it.id })
        assertEquals(listOf("cand_1"), search.suggestionsFor(ServerOwner("folder", "fld_1"), "portrait").map { it.id })
        assertEquals(listOf("portrait" to null, "portrait" to "c2"), pages)
        assertTrue(search.suggestionsFor(ServerOwner("item", "itm_1"), "portrait").isEmpty())
        assertEquals(2, pages.size)
    }

    private val first = ReviewEntry("rev_1", "portrait", "folder", "fld_1", "Set", listOf(candidate("cand_1")), 6)
    private val second = ReviewEntry("rev_2", "portrait", "name", "nam_1", "Group", listOf(candidate("cand_9")), 5)

    /** A list the server didn't give is asked for again the next time, not kept as an empty one. */
    @Test fun suggestionsThatDidNotComeAreAskedForAgain() = runBlocking {
        pageReplies = { ApiResult.Unreachable }
        assertTrue(search.suggestionsFor(ServerOwner("folder", "fld_1"), "portrait").isEmpty())
        pageReplies = { ApiResult.Ok(ReviewPage(listOf(first), null, ReviewCounts())) }
        assertEquals(listOf("cand_1"), search.suggestionsFor(ServerOwner("folder", "fld_1"), "portrait").map { it.id })
    }

    /** What did come is shown, and the rest is asked for the next time. */
    @Test fun suggestionsThatCameInPartAreShownAndAskedForAgain() = runBlocking {
        pageReplies = { cursor -> if (cursor == null) ApiResult.Ok(ReviewPage(listOf(first), "c2", ReviewCounts())) else ApiResult.Unreachable }
        assertEquals(listOf("cand_1"), search.suggestionsFor(ServerOwner("folder", "fld_1"), "portrait").map { it.id })
        pageReplies = { cursor -> ApiResult.Ok(if (cursor == null) ReviewPage(listOf(first), "c2", ReviewCounts()) else ReviewPage(listOf(second), null, ReviewCounts())) }
        assertEquals(listOf("cand_9"), search.suggestionsFor(ServerOwner("name", "nam_1"), "portrait").map { it.id })
    }
}
