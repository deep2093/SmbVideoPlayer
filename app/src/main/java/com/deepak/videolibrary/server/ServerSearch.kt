package com.deepak.videolibrary.server

import android.graphics.Bitmap
import com.deepak.videolibrary.artwork.ProviderIds
import com.deepak.videolibrary.artwork.online.MovieCandidate
import com.deepak.videolibrary.artwork.online.PerformerCandidate
import com.deepak.videolibrary.artwork.online.ProviderException
import com.deepak.videolibrary.artwork.online.ProviderFailure
import com.deepak.videolibrary.artwork.online.SearchOutcome
import com.deepak.videolibrary.ui.SceneCoverOption
import com.skywing.api.ArtworkCandidate
import com.skywing.api.ArtworkSearch
import com.skywing.api.ArtworkSearchResult
import com.skywing.api.ReviewEntry
import com.skywing.api.ReviewPage
import com.skywing.client.connect.Address
import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ArtworkReviewApi
import okhttp3.HttpUrl

/** The kit's search and review-list calls, so a test can stand in for the server. */
interface SearchCalls {
    suspend fun search(search: ArtworkSearch): ApiResult<ArtworkSearchResult>

    suspend fun page(group: String, cursor: String?, limit: Int): ApiResult<ReviewPage>

    fun pictureUrl(id: String, n: Int): HttpUrl?
}

/** [SearchCalls] over the kit, at the address in use ([via]). */
class ReviewSearchCalls(private val api: ArtworkReviewApi, private val via: () -> Address?) : SearchCalls {
    override suspend fun search(search: ArtworkSearch) = api.search(search)

    override suspend fun page(group: String, cursor: String?, limit: Int) = api.page(group, cursor, limit)

    override fun pictureUrl(id: String, n: Int): HttpUrl? = via()?.let { api.pictureUrl(id, n, it) }
}

/** A server candidate's picture as the app's candidate types carry it where they carry a URL from the device's own searches. */
data class CandidateRef(val id: String, val n: Int, val once: Boolean)

private const val CANDIDATE_SCHEME = "skywing-candidate:"

fun candidateUrl(id: String, n: Int, once: Boolean): String = "$CANDIDATE_SCHEME$id/$n" + if (once) "/once" else ""

/** The server candidate [url] names, or null for a web address. */
fun candidateRefOf(url: String): CandidateRef? {
    if (!url.startsWith(CANDIDATE_SCHEME)) return null
    val parts = url.removePrefix(CANDIDATE_SCHEME).split('/')
    val id = parts.getOrNull(0)?.takeIf { it.isNotEmpty() } ?: return null
    val n = parts.getOrNull(1)?.toIntOrNull() ?: return null
    return CandidateRef(id, n, parts.getOrNull(2) == "once")
}

/**
 * Change cover's searches and "Earlier suggestions" while attached (D-110): the server asks the providers with its own
 * keys and consents; the app sees candidates by the server's ids only. [picture] reads a candidate picture's bytes
 * through the kit's secure client.
 */
class ServerSearch(
    private val calls: SearchCalls,
    private val picture: suspend (HttpUrl) -> ByteArray?,
    private val decode: (ByteArray, Int) -> Bitmap? = ::decodeScaled,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val suggestions = HashMap<String, Pair<Long, List<ReviewEntry>>>()

    suspend fun performers(provider: String, text: String, page: Int, allowOnce: Boolean): SearchOutcome {
        val wire = ServerArtSettings.providerWire(provider)
        return when (val result = calls.search(ArtworkSearch("performer", wire, text, page, allowOnce))) {
            is ApiResult.Ok -> {
                val found = result.value
                if (found.candidates.isEmpty() && found.message != null) {
                    SearchOutcome.Failed(ProviderFailure.SERVER_ERROR, "${providerName(wire)}: ${found.message}")
                } else {
                    SearchOutcome.Found(found.candidates.map { it.asPerformer(provider, allowOnce) }, emptyList())
                }
            }
            else -> SearchOutcome.Failed(failureOf(result), textOf(result))
        }
    }

    /** ThePornDB movies; a failure is thrown with the text to show. */
    suspend fun movies(text: String, allowOnce: Boolean): List<MovieCandidate> =
        found("movie", text, allowOnce).map { candidate ->
            val url = candidateUrl(candidate.id, 0, allowOnce)
            MovieCandidate(candidate.id, candidate.title, candidate.details.year, candidate.details.site, url, url)
        }

    /** ThePornDB scenes, two pictures each at most; a failure is thrown with the text to show. */
    internal suspend fun scenes(text: String, allowOnce: Boolean): List<SceneCoverOption> =
        found("scene", text, allowOnce).flatMap { candidate ->
            (0 until candidate.pictures.coerceAtMost(SCENE_PICTURES)).map { n ->
                SceneCoverOption(candidate.title, text, providerName(candidate.provider), candidateUrl(candidate.id, n, allowOnce), null)
            }
        }

    /** A candidate's picture [n], at most 1,280 px wide; null when the server has none. */
    suspend fun candidatePicture(candidateId: String, n: Int, maxWidth: Int = MAX_PICTURE_WIDTH): Bitmap? {
        val url = calls.pictureUrl(candidateId, n) ?: return null
        val bytes = picture(url) ?: return null
        return decode(bytes, maxWidth.coerceAtMost(MAX_PICTURE_WIDTH))
    }

    /**
     * The suggestions the server holds for [owner] in [group] (`scene`, `portrait`, `movie`): the review list is read
     * once (at most 20 pages of 50) and kept for two minutes, the life of a Change cover dialog. A list that didn't come
     * whole isn't kept: what is there is shown, and the next look asks again.
     */
    suspend fun suggestionsFor(owner: ServerOwner, group: String): List<ArtworkCandidate> {
        val now = clock()
        val kept = suggestions[group]?.takeIf { now - it.first < KEEP_MS }?.second ?: run {
            val entries = mutableListOf<ReviewEntry>()
            var cursor: String? = null
            var isWhole = true
            for (i in 0 until MAX_PAGES) {
                val page = calls.page(group, cursor, PAGE) as? ApiResult.Ok
                if (page == null) {
                    isWhole = false
                    break
                }
                entries += page.value.entries
                cursor = page.value.nextCursor ?: break
            }
            entries.also { if (isWhole) suggestions[group] = now to it }
        }
        return kept.firstOrNull { it.ownerKind == owner.kind && it.ownerId == owner.id }?.suggestions.orEmpty()
    }

    /** "Earlier suggestions" of portraits for [owner], as the dialog's candidates. */
    suspend fun portraitSuggestions(owner: ServerOwner): List<PerformerCandidate> =
        suggestionsFor(owner, "portrait").map { it.asPerformer(ServerArtSettings.providerOf(it.provider), once = false) }

    /** "Earlier suggestions" of scenes for the film [owner] ([videoName]), two pictures each at most. */
    internal suspend fun sceneSuggestions(owner: ServerOwner, videoName: String): List<SceneCoverOption> =
        suggestionsFor(owner, "scene").flatMap { candidate ->
            (0 until candidate.pictures.coerceAtMost(SCENE_PICTURES)).map { n ->
                SceneCoverOption(candidate.title.ifBlank { videoName }, videoName, providerName(candidate.provider), candidateUrl(candidate.id, n, false), null)
            }
        }

    private suspend fun found(kind: String, text: String, allowOnce: Boolean): List<ArtworkCandidate> =
        when (val result = calls.search(ArtworkSearch(kind, "tpdb", text, 1, allowOnce))) {
            is ApiResult.Ok -> {
                val found = result.value
                if (found.candidates.isEmpty() && found.message != null) {
                    throw ProviderException(ProviderFailure.SERVER_ERROR, text = "ThePornDB: ${found.message}")
                }
                found.candidates
            }
            else -> throw ProviderException(failureOf(result), text = textOf(result))
        }

    private fun ArtworkCandidate.asPerformer(provider: String, once: Boolean) = PerformerCandidate(
        providerId = provider,
        providerName = providerName(this.provider),
        performerId = id,
        name = title,
        disambiguation = details.disambiguation,
        imageUrl = candidateUrl(id, 0, once),
        previewUrl = candidateUrl(id, 0, once),
        images = (0 until pictures.coerceAtLeast(1)).map { candidateUrl(id, it, once) },
    )

    private fun failureOf(result: ApiResult<*>): ProviderFailure = when {
        result is ApiResult.Refused && result.code == NO_KEY -> ProviderFailure.NO_KEY
        result is ApiResult.Refused && result.code == CONSENT -> ProviderFailure.BLOCKED_BY_SETTINGS
        result == ApiResult.Unreachable -> ProviderFailure.NETWORK
        else -> ProviderFailure.SERVER_ERROR
    }

    private fun textOf(result: ApiResult<*>): String = when {
        result is ApiResult.Refused && result.code == NO_KEY -> "Add the ThePornDB key in Settings > SkyWing Server first."
        result is ApiResult.Refused && result.code == CONSENT ->
            "Online look-ups are off on SkyWing Server. Tick \"Allow this one search\" to search just this once."
        else -> adminProblem(result) ?: "The server had a problem. Try again."
    }

    private fun providerName(wire: String) = if (wire == "tpdb" || wire == ProviderIds.TPDB) "ThePornDB" else "StashDB"

    private companion object {
        const val NO_KEY = "no_key"
        const val CONSENT = "consent_required"
        const val SCENE_PICTURES = 2
        const val MAX_PICTURE_WIDTH = 1280
        const val MAX_PAGES = 20
        const val PAGE = 50
        const val KEEP_MS = 120_000L
    }
}

/**
 * A scene picture for Change cover's search results: a server candidate's from the server, an allowed internet address
 * as before, else none (device check, 2026-12-14: while attached the previews showed "No image available").
 */
suspend fun <T> sceneImage(url: String?, server: suspend (String) -> T?, internet: suspend (String) -> T?): T? = when {
    url == null -> null
    candidateRefOf(url) != null -> server(url)
    com.deepak.videolibrary.artwork.online.ImageUrlPolicy.isAllowed(url) -> internet(url)
    else -> null
}
