package com.deepak.videolibrary.server

import com.skywing.api.ResolveReply
import com.skywing.api.ResolveSample
import com.skywing.client.connect.ApiResult
import com.skywing.client.connect.LeaveResult
import com.skywing.client.connect.PairResult
import com.skywing.client.skywing.ImportSummary
import com.skywing.client.skywing.MappingProposal
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.PathMappingFinder
import com.skywing.client.skywing.ProgressSyncResult
import com.skywing.client.skywing.SyncResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where attaching a library stands. */
sealed interface AttachStep {
    data object EnterAddress : AttachStep
    data class Mapping(val proposal: MappingProposal) : AttachStep
    data object Syncing : AttachStep
    data class Done(val videos: Int, val imported: ImportSummary?, val history: ImportSummary? = null) : AttachStep
    /** Something stopped; **Try again** goes back to [back]. */
    data class Problem(val message: String, val back: AttachStep) : AttachStep
}

/**
 * Attaching a library to the server (doc 06 sections 3.1 and 9): pair with a one-time code, confirm how the paths map,
 * then the first sync (the library, the one-time hide import, the hides). Every step is a function, so the rules are
 * tested without a server.
 */
class AttachFlow(
    private val pairedNotAttached: () -> Boolean,
    private val pair: suspend (address: String, code: String, deviceName: String) -> PairResult,
    private val resolve: suspend (List<ResolveSample>) -> ApiResult<ResolveReply>,
    private val localVideos: suspend () -> List<Pair<String, Long>>,
    private val saveAttachment: suspend (PathMapping) -> Unit,
    private val syncAll: suspend () -> SyncRun,
    private val leave: suspend () -> LeaveResult,
    private val linkedVideos: suspend () -> Int,
) {
    private val current = MutableStateFlow<AttachStep>(AttachStep.EnterAddress)
    val step: StateFlow<AttachStep> = current.asStateFlow()

    private var samples: List<ResolveSample> = emptyList()
    private var reply = ResolveReply(emptyList())

    /** The address form, or straight to the mapping when this device is paired but the library is not attached. */
    suspend fun start() {
        if (pairedNotAttached()) propose() else current.value = AttachStep.EnterAddress
    }

    suspend fun pair(address: String, code: String, deviceName: String) {
        when (val result = pair.invoke(address.trim(), code.trim(), deviceName.trim())) {
            is PairResult.Paired -> propose()
            else -> current.value = AttachStep.Problem(pairMessage(result), AttachStep.EnterAddress)
        }
    }

    /** **Use this**: save the attachment, then the first sync. */
    suspend fun accept(mapping: PathMapping) {
        saveAttachment(mapping)
        firstSync()
    }

    /** **Cancel** at the mapping step: this device leaves the server, so no half-attached device stays there. */
    suspend fun cancel() {
        leave()
        current.value = AttachStep.EnterAddress
    }

    /** **Try again** on a problem. */
    suspend fun retry() {
        val problem = current.value as? AttachStep.Problem
        if (problem?.back == AttachStep.Syncing) firstSync() else start()
    }

    /** Samples that agree with [mapping]. */
    fun agreeing(mapping: PathMapping): Int = mappingCheck(mapping, samples, reply)

    fun askLine(ask: MappingProposal.Ask): String =
        "Only ${ask.bestGuess?.let(::agreeing) ?: 0} of ${ask.matched} sample videos agree. Check the folders below."

    /** After **Check**: "<n> of <matched> match". */
    fun checkLine(mapping: PathMapping): String = "${agreeing(mapping)} of ${matchedSamples(samples, reply)} match"

    private suspend fun propose() {
        samples = spreadSamples(localVideos())
        if (samples.isEmpty()) {
            current.value = AttachStep.Problem(NO_VIDEOS, AttachStep.EnterAddress)
            return
        }
        when (val answer = resolve(samples)) {
            is ApiResult.Ok -> {
                reply = answer.value
                current.value = AttachStep.Mapping(PathMappingFinder.propose(samples, reply))
            }
            else -> current.value = AttachStep.Problem(NO_ANSWER, AttachStep.EnterAddress)
        }
    }

    private suspend fun firstSync() {
        current.value = AttachStep.Syncing
        val run = syncAll()
        current.value = if (run.library is SyncResult.Synced && run.stopped == null) {
            AttachStep.Done(linkedVideos(), (run.imported as? ApiResult.Ok)?.value, (run.progress as? ProgressSyncResult.Synced)?.imported)
        } else {
            AttachStep.Problem(SYNC_STOPPED, AttachStep.Syncing)
        }
    }

    companion object {
        const val NO_VIDEOS = "Scan this library over the drive first, then attach it."
        const val NO_ANSWER = "The server didn't answer. Try again."
        const val SYNC_STOPPED = "Attached, but the first sync didn't finish. Try again, or it finishes on its own later."

        fun pairMessage(result: PairResult): String = when (result) {
            is PairResult.Paired -> ""
            PairResult.CodeInvalid -> "That code didn't work. Make a new one and try again."
            PairResult.NotAtHome -> "Pair at home, on the same network as the server."
            is PairResult.TooManyAttempts -> "Too many tries. Try again in ${minutes(result.retryAfterSeconds)} min."
            PairResult.ServerMismatch -> "That address answered as a different server."
            PairResult.Unreachable -> "The server didn't answer at that address."
            is PairResult.Other -> "Pairing didn't finish. Try again."
        }

        /** Whole minutes, rounded up, at least 1. */
        fun minutes(seconds: Long): Long = ((seconds + 59) / 60).coerceAtLeast(1)
    }
}

/** What the done screen says. */
fun doneLines(done: AttachStep.Done): List<String> = listOfNotNull(
    "Attached. ${done.videos} videos are on the server.",
    done.imported?.let { "Moved your hidden items to the server: ${it.applied} (${it.unmatched} couldn't be matched)." },
    done.history?.let(::historyLine),
)

/** What went up of this device's watch history (Phase 4B); null when there was none. */
fun historyLine(summary: ImportSummary): String? {
    val films = summary.applied + summary.skippedOlder
    if (films == 0) return null
    val left = if (summary.unmatched > 0) " (${summary.unmatched} couldn't be matched)" else ""
    return "Your watch history is on the server: $films ${if (films == 1) "film" else "films"}$left."
}
