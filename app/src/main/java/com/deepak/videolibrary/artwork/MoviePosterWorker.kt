package com.deepak.videolibrary.artwork

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.artwork.online.ArtworkHttp
import com.deepak.videolibrary.artwork.online.MovieCandidate
import com.deepak.videolibrary.artwork.online.ProviderException
import com.deepak.videolibrary.artwork.online.ProviderFailure
import com.deepak.videolibrary.artwork.online.ScenePosterSearch
import com.deepak.videolibrary.metadata.SceneMetadataClient
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.deepak.videolibrary.artwork.online.TpdbMovies
import com.deepak.videolibrary.data.LibraryQueries
import com.deepak.videolibrary.data.LibraryScope
import com.deepak.videolibrary.metadata.FolderCoverChoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Finds full movie posters on ThePornDB for the movie folders inside your Original folders (the subfolders of a folder you
 * added): first by the folder's own name, then (when that finds nothing certain) by the names of the video files inside it. Only an
 * unambiguous match is applied; folders with a cover you chose yourself are never touched. Reads only the app's own
 * index, never the drive.
 *
 * A run can be limited to one folder and everything below it ("scope", started from the folder's menu). The provider
 * you prefer in Settings is asked first and the other one only when the first finds nothing certain. "kind" is
 * "movie" (ThePornDB movie posters, StashDB scene pictures as the fallback) or "scene" (scene pictures only).
 */
class MoviePosterWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val started = System.currentTimeMillis()
        val services = ServiceLocator.get(applicationContext)
        if (inputData.getString("libraryId") != services.libraryId) return Result.failure()
        // While attached, SkyWing Server looks artwork up; the app's own look-ups stand aside (Phase 3B, D-110).
        if (!com.deepak.videolibrary.server.ownLookupsRun(attached = services.server != null)) return Result.success()
        val options = services.sceneMetadataPreferences.settings.value
        if (!options.enabled || !options.allowedOnlineLookup) return Result.success()
        val providers = options.sceneProviders().filter { services.providerKeys.get(it) != null }
        if (providers.isEmpty()) return Result.success()
        val scope = inputData.getString("scope").orEmpty().trim('/')
        val force = inputData.getBoolean("force", false)
        val kind = if (inputData.getString("kind") == KIND_SCENE) KIND_SCENE else KIND_MOVIE
        // Movie posters switched off: automatic runs stop; "Fetch posters" on a folder (force) still works.
        if (kind == KIND_MOVIE && !force && !options.moviePosters) return Result.success()
        val client = SceneMetadataClient(services.providerKeys)

        val saved = services.settings.load()
        val serverKey = saved.host.trim().lowercase(java.util.Locale.ROOT) + "/" + saved.share.trim().lowercase(java.util.Locale.ROOT)
        val roots = com.deepak.videolibrary.data.OriginalRootStore(services.artworkContext).load(serverKey)
        services.artwork.ensureLoaded()
        val movies = services.moviePosters
        fun wanted(identity: String): Boolean {
            if (force && movies.fileFor(identity) == null) movies.reset(identity)
            return services.artwork.effectiveRow(identity)?.manual != true &&
                movies.fileFor(identity) == null && !movies.checkedRecently(identity) &&
                !movies.hasReview(identity) && !movies.isRejected(identity)
        }
        val state = services.db.libraryState()
        val targets = ArrayList<Target>()
        // Original folders: the movie folders inside the folders you added (Settings > Automatic artwork > Movie posters).
        if (force || kind == KIND_SCENE || options.movieSections.contains(SceneMetadataSettings.SECTION_ORIGINAL)) {
            OriginalFolderPaths.movieFolders(roots, services.db.dao().allParentDirs())
                .filter { path -> OriginalFolderPaths.inScope(path, scope) }
                .filter { path -> wanted(ArtworkKeys.originalFolder(path)) }
                .forEach { path ->
                    targets += Target(ArtworkKeys.originalFolder(path), path.substringAfterLast('/'),
                        files = {
                            state.videoList(LibraryQueries.videos(LibraryScope(serverKey, directory = path, subtree = false)))
                                .ifEmpty { state.videoList(LibraryQueries.videos(LibraryScope(serverKey, directory = path, subtree = true))) }
                        },
                        all = { state.videoList(LibraryQueries.videos(LibraryScope(serverKey, directory = path, subtree = true))) },
                    )
                }
        }
        // Virtual and Custom folders (when chosen): the folders made from file names, by their names. A run for one
        // Original folder ("scope") leaves them alone.
        if (scope.isEmpty() && options.movieSections.contains(SceneMetadataSettings.SECTION_VIRTUAL)) {
            val rules = com.deepak.videolibrary.scan.GroupingPrefs.load(services.artworkContext, com.deepak.videolibrary.scan.GroupingPrefs.VIRTUAL)
            for (set in services.virtualSets.load(serverKey)) {
                if (set.isEmpty) continue
                val videos = state.videoList(LibraryQueries.videos(LibraryScope(serverKey, members = set.members())))
                com.deepak.videolibrary.data.VirtualGroups.build(set, videos, rules).forEach { group ->
                    val identity = ArtworkKeys.virtualSub(set.id, group.identity)
                    if (wanted(identity)) targets += Target(identity, group.title, { group.videos }, { group.videos })
                }
            }
        }
        if (scope.isEmpty() && options.movieSections.contains(SceneMetadataSettings.SECTION_CUSTOM)) {
            val rules = com.deepak.videolibrary.scan.GroupingPrefs.load(services.artworkContext, com.deepak.videolibrary.scan.GroupingPrefs.CUSTOM)
            for (own in com.deepak.videolibrary.data.OwnFolderStore(services.artworkContext).load(serverKey)) {
                if (own.files.isEmpty()) continue
                val videos = own.files.chunked(500).flatMap { services.db.dao().videosByPaths(it) }
                val ownKey = "own:${own.id}"
                if (wanted(ownKey)) targets += Target(ownKey, own.name, { videos }, { videos })
                com.deepak.videolibrary.data.groupByNames(videos, rules).forEach { (identity, groupVideos) ->
                    val key = ArtworkKeys.virtualFolder(identity)
                    if (wanted(key)) targets += Target(key, com.deepak.videolibrary.scan.VirtualNames.display(identity), { groupVideos }, { groupVideos })
                }
            }
        }
        if (targets.isEmpty()) return Result.success()

        val done = AtomicInteger(0)
        val stop = AtomicReference<ProviderFailure?>(null)
        val lanes = Semaphore(PARALLEL)
        setProgress(workDataOf("done" to 0, "total" to targets.size))
        for (batch in targets.chunked(BATCH_SIZE)) {
            if (stop.get() != null) break
            if (System.currentTimeMillis() - started >= RUN_BUDGET_MS) {
                continueLater(applicationContext, services.libraryId, scope, kind)
                return Result.success()
            }
            coroutineScope {
                batch.map { target ->
                    async {
                        lanes.withPermit {
                            if (stop.get() != null) return@withPermit
                            val identity = target.identity
                            try {
                                when (val found = findFor(target, providers, kind, client, services)) {
                                    is Found.Sure -> {
                                        val url = found.movie.posterUrl ?: throw ProviderException(ProviderFailure.BAD_RESPONSE)
                                        val image = ArtworkHttp.downloadImage(url, POSTER_WIDTH)
                                        try { movies.save(identity, image, found.movie.id, found.movie.title) } finally { image.recycle() }
                                    }
                                    // Not certain: kept for you to choose, or reject, in the review pop-up.
                                    is Found.Maybe -> movies.saveSuggestions(identity, target.name, found.movies)
                                    Found.None -> movies.markChecked(identity, error = false)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: ProviderException) {
                                when (e.failure) {
                                    // These affect every folder: stop now and try the run again later.
                                    ProviderFailure.RATE_LIMITED, ProviderFailure.UNAUTHORIZED, ProviderFailure.FORBIDDEN,
                                    ProviderFailure.NETWORK, ProviderFailure.NO_KEY -> stop.compareAndSet(null, e.failure)
                                    else -> movies.markChecked(identity, error = true)
                                }
                            } catch (_: Exception) {
                                movies.markChecked(identity, error = true)
                            }
                            done.incrementAndGet()
                            delay(PACE_MS)
                        }
                    }
                }.awaitAll()
            }
            setProgress(workDataOf("done" to done.get(), "total" to targets.size))
        }
        return when (stop.get()) {
            null -> Result.success()
            ProviderFailure.RATE_LIMITED, ProviderFailure.NETWORK -> Result.retry()
            else -> Result.failure()
        }
    }

    private sealed interface Found {
        class Sure(val movie: MovieCandidate) : Found
        class Maybe(val movies: List<MovieCandidate>) : Found
        object None : Found
    }

    /** The first confirmed scene (by file match) among [videos] that has a usable picture, as a poster candidate. */
    private fun confirmedScenePoster(videos: List<com.deepak.videolibrary.data.VideoEntity>, services: ServiceLocator): MovieCandidate? {
        // Part 1 of a split scene first; if no part 1 is confirmed, any confirmed file in the folder will do.
        for (video in com.deepak.videolibrary.metadata.PartOne.firstPartsFirst(videos.take(200)) { it.name }) {
            val record = services.sceneMetadataStore.get(video.relativePath)
            if (record?.status != "CONFIRMED") continue
            val json = runCatching { org.json.JSONObject(record.result ?: "") }.getOrNull() ?: continue
            val scene = json.optJSONObject("scene") ?: continue
            val images = scene.optJSONArray("images") ?: continue
            for (i in 0 until images.length()) {
                val url = images.optJSONObject(i)?.optString("url").orEmpty()
                if (!com.deepak.videolibrary.artwork.online.ImageUrlPolicy.isAllowed(url)) continue
                return MovieCandidate(
                    id = "scene:" + scene.optString("id"),
                    title = scene.optString("title").ifBlank { video.name },
                    year = null, site = null, posterUrl = url, previewUrl = url,
                )
            }
        }
        return null
    }

    /** Providers whose key was refused during this run: skipped for the rest of it (the other provider carries on). */
    private val refused = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private suspend fun searchFolder(provider: String, name: String, kind: String, apiKey: String, client: SceneMetadataClient): List<MovieCandidate> =
        if (provider == SceneMetadataSettings.TPDB && kind == KIND_MOVIE) TpdbMovies.search(apiKey, name, byFileName = false)
        else ScenePosterSearch.search(client, provider, name, asFileName = false)

    private suspend fun searchFile(provider: String, name: String, kind: String, apiKey: String, client: SceneMetadataClient): List<MovieCandidate> =
        if (provider == SceneMetadataSettings.TPDB && kind == KIND_MOVIE) TpdbMovies.search(apiKey, name, byFileName = true)
        else ScenePosterSearch.search(client, provider, name, asFileName = true)

    /**
     * For each provider in your order: the folder's name first, then up to [MAX_FILES] file names from the folder itself
     * (or below it, if it holds none). A certain match ends the search; otherwise the next provider is tried, and what
     * looked plausible is kept for review.
     */
    /** A folder to find a movie poster for: its artwork key, its name, its own videos and everything below it. */
    private class Target(
        val identity: String,
        val name: String,
        val files: suspend () -> List<com.deepak.videolibrary.data.VideoEntity>,
        val all: suspend () -> List<com.deepak.videolibrary.data.VideoEntity>,
    )

    private suspend fun findFor(target: Target, providers: List<String>, kind: String, client: SceneMetadataClient, services: ServiceLocator): Found {
        val folderName = target.name
        val files = target.files()
        // Scenes already confirmed for the videos in this folder (an exact match by the file itself) give the folder its
        // picture, the same one Change cover > Scene poster lists under "confirmed".
        val confirmed = confirmedScenePoster(target.all(), services)
        if (kind == KIND_SCENE) confirmed?.let { return Found.Sure(it) }
        var maybe = emptyList<MovieCandidate>()
        var answered = false
        for (provider in providers) {
            if (provider in refused) continue
            val apiKey = services.providerKeys.get(provider) ?: continue
            try {
                val byName = searchFolder(provider, folderName, kind, apiKey, client)
                answered = true
                TpdbMovies.confidentForFolder(folderName, byName)?.let { return Found.Sure(it) }
                if (maybe.isEmpty()) maybe = TpdbMovies.plausible(folderName, byName)
                for (video in files.take(MAX_FILES)) {
                    val parsed = searchFile(provider, video.name, kind, apiKey, client)
                    TpdbMovies.confidentForFile(video.name, parsed)?.let { return Found.Sure(it) }
                    if (maybe.isEmpty()) maybe = TpdbMovies.plausible(video.name, parsed, fileName = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                when (e.failure) {
                    ProviderFailure.UNAUTHORIZED, ProviderFailure.FORBIDDEN, ProviderFailure.NO_KEY -> refused += provider
                    // Slow down or offline: affects every folder, so the run stops and tries again later.
                    ProviderFailure.RATE_LIMITED, ProviderFailure.NETWORK -> throw e
                    // This provider could not answer for this folder: the other one still gets its turn.
                    else -> Unit
                }
            }
        }
        // No certain movie: a confirmed scene of this folder's own files is better than asking or leaving it empty.
        confirmed?.let { return Found.Sure(it) }
        if (!answered && providers.all { it in refused }) throw ProviderException(ProviderFailure.UNAUTHORIZED)
        return if (maybe.isNotEmpty()) Found.Maybe(maybe) else Found.None
    }

    companion object {
        private const val NAME = "movie_posters"
        const val KIND_MOVIE = "movie"
        const val KIND_SCENE = "scene"
        private const val PARALLEL = 2
        private const val BATCH_SIZE = 10
        private const val MAX_FILES = 3
        private const val PACE_MS = 400L
        private const val POSTER_WIDTH = 1000
        private val RUN_BUDGET_MS = TimeUnit.MINUTES.toMillis(8)

        fun workName(libraryId: String) = "$NAME:$libraryId"

        private fun request(libraryId: String, scope: String, force: Boolean, kind: String) = OneTimeWorkRequestBuilder<MoviePosterWorker>()
            .setInputData(workDataOf("libraryId" to libraryId, "scope" to scope, "force" to force, "kind" to kind))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
            .build()

        /** Starts a lookup, or queues one behind the lookup in progress. */
        fun enqueue(context: Context, libraryId: String, scope: String = "", force: Boolean = false, kind: String = KIND_MOVIE) {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(workName(libraryId), ExistingWorkPolicy.APPEND_OR_REPLACE, request(libraryId, scope, force, kind))
        }

        /** The rest of a run that ran out of time: the same folder and kind, without forcing again. */
        private fun continueLater(context: Context, libraryId: String, scope: String, kind: String) =
            enqueue(context, libraryId, scope, force = false, kind = kind)
    }
}
