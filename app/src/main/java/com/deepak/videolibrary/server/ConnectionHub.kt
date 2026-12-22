package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState
import com.skywing.client.connect.ConnectionWatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One attached library's view of where its server is (D-083), around the kit's [ConnectionWatch]. Timed checks run only
 * while an activity is started; a play never waits for a check unless the state says Server and is over 30 s old.
 */
class ConnectionHub internal constructor(
    private val check: suspend () -> ConnectionState,
    private val report: () -> Unit,
    private val runTimed: suspend () -> Unit,
    watchState: StateFlow<ConnectionState?>,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val onServer: () -> Unit,
    private val nextPull: suspend () -> Unit,
) {
    constructor(watch: ConnectionWatch, scope: CoroutineScope, now: () -> Long, onServer: () -> Unit) :
        this(watch::checkNow, watch::reportUnreachable, watch::run, watch.state, scope, now, onServer, { delay(PULL_EVERY_MS) })

    /** The newest state; null until the first check. */
    val state: StateFlow<ConnectionState?> = watchState

    @Volatile private var checkedAt: Long? = null

    /** The server as the last film that came in showed it, and when. */
    @Volatile private var seen: Pair<Long, ConnectionState.Server>? = null
    private var timed: Job? = null
    private var pulls: Job? = null

    init {
        scope.launch {
            var usable = false
            watchState.collect { current ->
                if (current != null) checkedAt = now()
                val nowUsable = current.isUsableServer()
                if (nowUsable && !usable) onServer()
                usable = nowUsable
            }
        }
    }

    /**
     * In front: the timed checks, and the server's changes (new files, other devices' hides) pulled at once and every
     * [PULL_EVERY_MS], so nobody has to reopen the app to see them.
     */
    @Synchronized
    fun onForeground() {
        if (timed?.isActive != true) timed = scope.launch { runTimed() }
        if (pulls?.isActive != true) {
            pulls = scope.launch {
                while (true) {
                    if (state.value.isUsableServer()) onServer()
                    nextPull()
                }
            }
        }
        checkInBackground()
    }

    @Synchronized
    fun onBackground() {
        timed?.cancel()
        timed = null
        pulls?.cancel()
        pulls = null
    }

    fun onNetworkChanged() {
        seen = null
        checkInBackground()
    }

    /** Never waits unless the state is Server and over 30 s old; otherwise the current state, a check in the background. */
    suspend fun beforePlay(): ConnectionState? {
        shownByAFilm()?.let { return it }
        val current = state.value
        if (current is ConnectionState.Server && isOld()) return checkAndNote()
        if (current !is ConnectionState.Server) checkInBackground()
        return current
    }

    /**
     * Like [beforePlay] for a server-only library (Phase 4C, D-132), which has no drive to start on while a check runs:
     * unless the state is a fresh Server (or an app too old for it, which a check doesn't change), a check is waited for,
     * at most [waitMs] (one check takes up to about 5.5 s: home, then outside). Then the newest state, whatever it is.
     */
    suspend fun beforeServerOnlyPlay(waitMs: Long = SERVER_ONLY_WAIT_MS): ConnectionState? {
        shownByAFilm()?.let { return it }
        val current = state.value
        if (current is ConnectionState.Server && !isOld()) return current
        if (current is ConnectionState.AppTooOld) return current
        return withTimeoutOrNull(waitMs) { checkAndNote() } ?: state.value
    }

    /** Like [beforePlay] for a list of the drive's folders, but the very first check is waited for. */
    suspend fun beforeListing(): ConnectionState? = if (state.value == null) checkedState() else beforePlay()

    /** A check when the last one is over 30 s old (any state); for downloads and the sync job, which run in the background. */
    suspend fun checkedState(): ConnectionState {
        shownByAFilm()?.let { return it }
        val current = state.value
        return if (current == null || isOld()) checkAndNote() else current
    }

    /**
     * A film comes in from [via] just now, which is as good as a check. On a slow line full of the film a real one takes longer
     * than it may, and the server that sends the film would count as gone.
     */
    fun filmComesIn(via: Address) {
        seen = now() to ConnectionState.Server(via, serverTooOld = false)
    }

    /** The server, while a film showed within [FRESH_MS] that it is there; where a check found it counts more. */
    private fun shownByAFilm(): ConnectionState.Server? {
        val (_, server) = seen?.takeIf { (at, _) -> now() - at <= FRESH_MS } ?: return null
        // That the server can be had nearer by now, at home, a film from outside doesn't show.
        if (isOld()) checkInBackground()
        return state.value as? ConnectionState.Server ?: server
    }

    /** A server call or the player got no answer: the watch checks at once. */
    fun reportUnreachable() = report()

    /** A check now, whatever the last one's age: after a player error, so a server that has just gone is seen at once. */
    suspend fun checkedNow(): ConnectionState {
        seen = null
        return checkAndNote()
    }

    private fun isOld(): Boolean = checkedAt?.let { now() - it > FRESH_MS } ?: true

    private suspend fun checkAndNote(): ConnectionState = check().also { checkedAt = now() }

    private fun checkInBackground() {
        scope.launch { checkAndNote() }
    }

    companion object {
        /** How long a state counts as fresh for a play, a download or the sync job. */
        const val FRESH_MS = 30_000L

        /** The longest a server-only play waits for a check before saying the server can't be reached (Phase 4C). */
        const val SERVER_ONLY_WAIT_MS = 6_000L

        /** How often the app asks the server for changes while it is in front (new files, hides from other devices). */
        const val PULL_EVERY_MS = 60_000L
    }
}

/**
 * The only state that plays, downloads and syncs through the server. One older than the kit counts too: it goes on
 * working with what it has, and the kit's own syncs know what that is (owner, 2026-12-21; D-149).
 */
fun ConnectionState?.isUsableServer(): Boolean = this is ConnectionState.Server
