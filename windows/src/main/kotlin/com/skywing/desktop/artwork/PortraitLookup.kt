package com.skywing.desktop.artwork

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.skywing.desktop.PerfMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** A folder a lookup may find a portrait for: its cover key and the name to search. */
internal data class LookupTarget(val key: String, val label: String)

/** The perf-log mark of one looked-up name ([LookupTiming]). */
internal const val PORTRAIT_LOOKUP_MARK = "portrait lookup"

/**
 * How long one looked-up name took, step by step (small batch, owner 2026-12-01: the Windows lookup is slower than
 * Android's). Measured before anything changes; written to the perf log (SKYWING_PERF_LOG) as times and sizes only,
 * never the name, the key or an address. A name already searched in this lookup costs no search and no pause.
 */
internal class LookupTiming {
    var searchMs = 0L
    var downloadMs = 0L
    var bytes = 0L
    var decodeMs = 0L
    var saveMs = 0L

    fun values(pauseMs: Long): Array<Pair<String, Number>> = arrayOf(
        "search_ms" to searchMs, "download_ms" to downloadMs, "kB" to bytes / 1024, "decode_ms" to decodeMs,
        "save_ms" to saveMs, "pause_ms" to pauseMs,
    )
}

/** Runs [block] and gives [record] how many milliseconds it took, even when it fails. */
private inline fun <T> timed(record: (Long) -> Unit, block: () -> T): T {
    val start = System.nanoTime()
    try {
        return block()
    } finally {
        record((System.nanoTime() - start) / 1_000_000)
    }
}

/**
 * Looks up performer portraits for folders, like the Android PortraitFetcher and its background worker. It only runs
 * when the user turned internet portraits on for that kind of folder and gave consent. A folder whose cover you chose,
 * or that already has a portrait, is never looked up again, so pictures are never overwritten.
 */
internal class PortraitLookup(private val repo: ArtworkRepository) {
    sealed class Outcome {
        object Applied : Outcome()
        object Ambiguous : Outcome()
        object NoMatch : Outcome()
        object Skipped : Outcome()
        object Suggested : Outcome()
        object ItemError : Outcome()
        data class Failed(val failure: ProviderFailure) : Outcome()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    /** What the last lookup did, shown in Settings. */
    var note by mutableStateOf(repo.preferences.lastNote)
        private set

    private fun say(text: String) {
        repo.preferences.lastNote = text
        note = text
    }

    /** (done, total) while a lookup runs, otherwise null. */
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** Starts a lookup over [targets] (built when it starts). [forced] (Look up portraits now) also retries earlier "no match" results. */
    fun start(forced: Boolean, targets: () -> List<LookupTarget>) {
        val s = repo.settings
        if (!s.enabled || !s.adultConsent) return
        if (!forced && !s.autoFetchOnScan) return
        if (forced) say("Looking up portraits…")
        if (job?.isActive == true && !forced) return
        job?.cancel()
        job = scope.launch {
            val since = System.currentTimeMillis()
            val list = targets().filter { wanted(it, forced, since) }.distinctBy { it.key }
            if (list.isEmpty()) {
                say("Last lookup: nothing new to look up. Folders that already have a portrait or a cover you chose are skipped.")
                return@launch
            }
            var applied = 0
            var unclear = 0
            val searchResults = object : LinkedHashMap<String, List<PerformerCandidate>>(128, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<PerformerCandidate>>?): Boolean = size > 128
            }
            progress = 0 to list.size
            try {
                for ((index, target) in list.withIndex()) {
                    val query = repo.settings.searchTerm(ArtworkKeys.scopeOf(target.key), target.label).lowercase(Locale.ROOT)
                    val uncached = query.isNotEmpty() && query !in searchResults
                    val timing = LookupTiming()
                    val outcome = try {
                        var result = autoFetch(target.key, target.label, searchResults, batch = true, timing = timing)
                        var retries = 0
                        while (result is Outcome.Failed && result.failure in setOf(ProviderFailure.NETWORK, ProviderFailure.RATE_LIMITED) && retries < 2) {
                            delay(if (result.failure == ProviderFailure.RATE_LIMITED) 60_000L * (retries + 1) else 10_000L * (retries + 1))
                            retries++
                            result = autoFetch(target.key, target.label, searchResults, batch = true, timing = timing)
                        }
                        result
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Outcome.ItemError
                    }
                    when (outcome) {
                        is Outcome.Failed -> {
                            say("Stopped: ${outcome.failure.message}")
                            return@launch
                        }
                        Outcome.Applied -> applied++
                        Outcome.Ambiguous, Outcome.Suggested -> unclear++
                        else -> Unit
                    }
                    progress = index + 1 to list.size
                    // Gentle pace: well under StashDB's rate limit.
                    if (uncached) delay(PACE_MS)
                    PerfMonitor.mark(PORTRAIT_LOOKUP_MARK, *timing.values(pauseMs = if (uncached) PACE_MS else 0L))
                }
                say("Last lookup: $applied applied" + if (unclear > 0) ", $unclear waiting in Review matches." else ".")
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { repo.flushLookupChanges() }
                progress = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** Stops the lookup and returns once it has ended, its last results saved (Reset pictures, closing SkyWing). */
    suspend fun stop() {
        job?.cancelAndJoin()
    }

    /** Folders with a manual cover or a portrait are never looked up; earlier results are only retried when forced. */
    private fun wanted(target: LookupTarget, forced: Boolean, since: Long): Boolean {
        if (!repo.settings.portraitLookupWanted(ArtworkKeys.scopeOf(target.key))) return false
        val row = repo.effectiveRow(target.key)
        if (row?.manual == true) return false
        if (row?.imageName != null) return false
        return row == null || (forced && row.updatedAt < since)
    }

    suspend fun autoFetch(
        key: String,
        label: String,
        searchResults: MutableMap<String, List<PerformerCandidate>>? = null,
        batch: Boolean = false,
        /** Filled with how long each step took (the perf log); null when nobody measures. */
        timing: LookupTiming? = null,
    ): Outcome {
        val settings = repo.settings
        val scope = ArtworkKeys.scopeOf(key)
        if (!settings.portraitLookupWanted(scope)) return Outcome.Skipped
        if (repo.row(key)?.manual == true) return Outcome.Skipped
        val query = settings.searchTerm(scope, label)
        if (query.isEmpty()) {
            repo.recordLookup(key, ArtworkOverride.STATUS_NO_MATCH, batch)
            return Outcome.NoMatch
        }
        val apiKey = repo.keys.get() ?: return Outcome.Failed(ProviderFailure.NO_KEY)
        val found = try {
            searchResults?.get(query.lowercase(Locale.ROOT))
                ?: timed({ timing?.searchMs = it }) { StashDb.search(query, apiKey, settings.customEndpoint.ifBlank { null }) }.also {
                    searchResults?.put(query.lowercase(Locale.ROOT), it)
                }
        } catch (e: ProviderException) {
            if (e.failure != ProviderFailure.BAD_RESPONSE) return Outcome.Failed(e.failure)
            repo.recordLookup(key, ArtworkOverride.STATUS_ERROR, batch)
            return Outcome.ItemError
        }
        if (settings.selectionFor(scope) == PortraitSelection.AUTOMATIC) {
            when (val result = AutoMatch.evaluate(query, found)) {
                is AutoMatch.Result.Match -> return apply(key, result.candidate, timing)
                AutoMatch.Result.Ambiguous -> {
                    repo.saveSuggestions(key, AutoMatch.ranked(query, found), batch)
                    return Outcome.Ambiguous
                }
                AutoMatch.Result.NoMatch -> Unit
            }
        }
        // Manual selection (or no confident match): keep what was found for the user to pick from, best first.
        val ranked = AutoMatch.ranked(query, found)
        repo.saveSuggestions(key, ranked, batch)
        return if (ranked.any { !it.imageUrl.isNullOrBlank() }) Outcome.Suggested else Outcome.NoMatch
    }

    /**
     * Search again… in Review suggestions: looks [key]'s person up under [name] and keeps what is found to pick from,
     * best first. When nothing with a photo is found the earlier suggestions stay.
     */
    suspend fun searchAgain(key: String, name: String): Outcome {
        val query = name.trim()
        if (query.isEmpty()) return Outcome.NoMatch
        val settings = repo.settings
        if (!settings.portraitLookupWanted(ArtworkKeys.scopeOf(key))) return Outcome.Skipped
        // A picture chosen by hand is never replaced (saveSuggestions would keep nothing).
        if (repo.row(key)?.manual == true) return Outcome.Skipped
        val apiKey = repo.keys.get() ?: return Outcome.Failed(ProviderFailure.NO_KEY)
        val found = try {
            StashDb.search(query, apiKey, settings.customEndpoint.ifBlank { null })
        } catch (e: ProviderException) {
            return Outcome.Failed(e.failure)
        }
        val ranked = AutoMatch.ranked(query, found)
        if (ranked.none { !it.imageUrl.isNullOrBlank() }) return Outcome.NoMatch
        repo.saveSuggestions(key, ranked)
        return Outcome.Suggested
    }

    /** Applies [candidate]'s photo to [key] (Review suggestions, or a confident automatic match). */
    suspend fun apply(key: String, candidate: PerformerCandidate, timing: LookupTiming? = null): Outcome {
        val url = candidate.imageUrl ?: return Outcome.ItemError.also { repo.recordLookup(key, ArtworkOverride.STATUS_ERROR) }
        val image = try {
            val bytes = timed({ timing?.downloadMs = it }) { ArtworkHttp.downloadBytes(url, EndpointPolicy.hostOf(repo.settings.customEndpoint)) }
            timing?.bytes = bytes.size.toLong()
            timed({ timing?.decodeMs = it }) { Pictures.decode(bytes) } ?: throw ProviderException(ProviderFailure.BAD_RESPONSE)
        } catch (e: ProviderException) {
            if (e.failure != ProviderFailure.BAD_RESPONSE) return Outcome.Failed(e.failure)
            repo.recordLookup(key, ArtworkOverride.STATUS_ERROR)
            return Outcome.ItemError
        }
        return try {
            timed({ timing?.saveMs = it }) {
                repo.saveImage(key, ArtworkMode.PORTRAIT, image, manual = false, candidate = candidate, focusY = 0.25f)
            }
            Outcome.Applied
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Outcome.ItemError
        } finally {
            image.close()
        }
    }

    private companion object {
        const val PACE_MS = 1_200L
    }
}
