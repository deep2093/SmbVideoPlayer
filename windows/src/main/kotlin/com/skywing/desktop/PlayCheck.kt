package com.skywing.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the check before a video plays found (M4 item 4). */
internal sealed interface PlayCheck {
    /** Play [file] with [queue]. When the drive answered on another of its addresses, both use that address. */
    data class Ready(val file: File, val queue: List<File>) : PlayCheck

    /** The drive answered, or the file is on this PC, but the file isn't there. */
    data class Missing(val file: File) : PlayCheck

    /** No address of the network drive [drive] answered, so Windows was not asked for the file. */
    data class NoAnswer(val file: File, val drive: String) : PlayCheck

    /** The saved drive [drive] answered but the file can't be read: it signs in with a password SkyWing doesn't hold now. */
    data class SignIn(val file: File, val drive: String) : PlayCheck
}

/**
 * Checks a video before it plays. On a network drive (`\\host\share\…`, a long `\\?\UNC\…` path or a mapped drive
 * letter) the drive's SMB port is asked first, for at most 2.5 s per address and through its other addresses too
 * ([ShareHosts.resolve]). Windows is asked for the file only after the drive answers: on its own, Windows took about
 * 21 s to give up on an address that didn't answer. Blocking: call [check] off the screen thread.
 *
 * [needsSignIn] is asked only when a drive answered and the file still can't be read, with the drive's
 * `\\mainhost\share`: the saved drive's name when it signs in with a password SkyWing doesn't hold now (design 5.3),
 * else null. It must be a quick lookup, never a call to the drive.
 */
internal class VideoReach(
    private val mappedShare: (String) -> String? = NetworkPaths::uncOf,
    private val resolve: (String) -> String? = ShareHosts::resolve,
    private val exists: (File) -> Boolean = { it.isFile },
    private val needsSignIn: (shareRoot: String) -> String? = { null },
) {
    fun check(file: File, queue: List<File>): PlayCheck {
        val share = shareOf(file.path)
        val host = share?.let(ShareHosts::hostOf)
        // A file on this PC, or WebDAV (\\server@SSL\…), which isn't SMB: no SMB port to ask, so Windows checks it.
        if (share == null || host == null || '@' in host) return asGiven(file, queue, root = null)
        val main = ShareHosts.canonical(share)
        val mainHost = ShareHosts.hostOf(main) ?: host
        val root = rootOf(main)
        val answered = resolve(mainHost) ?: return PlayCheck.NoAnswer(file, driveName(file.path, root))
        if (answered.equals(host, ignoreCase = true)) return asGiven(file, queue, root)
        // The drive answered on another of its addresses: the video, and the rest of its queue on that drive, use it.
        fun moved(f: File): File {
            val kept = shareOf(f.path)?.let(ShareHosts::canonical) ?: return f
            return if (ShareHosts.hostOf(kept).equals(mainHost, ignoreCase = true)) File(ShareHosts.withHost(kept, answered)) else f
        }
        val video = moved(file)
        return if (exists(video)) PlayCheck.Ready(video, queue.map(::moved)) else unreadable(file, root)
    }

    /** [root] is the drive's `\\mainhost\share` when [file] is on a network drive that answered; null on this PC. */
    private fun asGiven(file: File, queue: List<File>, root: String?): PlayCheck =
        if (exists(file)) PlayCheck.Ready(file, queue) else unreadable(file, root)

    /** A file that can't be read: on a drive that needs signing in again that drive is named, else the file is missing. */
    private fun unreadable(file: File, root: String?): PlayCheck =
        root?.let(needsSignIn)?.let { PlayCheck.SignIn(file, it) } ?: PlayCheck.Missing(file)

    /** [path] as `\\host\share\…` when it is on a network drive; null for a file on this PC. */
    private fun shareOf(path: String): String? {
        val p = path.trim()
        return when {
            p.startsWith("""\\?\UNC\""", ignoreCase = true) -> """\\""" + p.substring(8)
            p.startsWith("""\\?\""") || p.startsWith("""\\.\""") -> mappedShare(p.substring(4))
            p.startsWith("""\\""") -> p
            else -> mappedShare(p)
        }
    }

    /** `\\host\share` of the network path [main]. */
    private fun rootOf(main: String): String = """\\""" + main.removePrefix("""\\""").split('\\').take(2).joinToString("\\")

    /** The drive as the user knows it: `\\host\share` ([root]), after its letter when the video is on a mapped one. */
    private fun driveName(path: String, root: String): String {
        val letter = path.trim().removePrefix("""\\?\""").takeIf { it.length >= 2 && it[1] == ':' }?.substring(0, 2)?.uppercase()
        return if (letter != null) "$letter ($root)" else root
    }
}

/**
 * Runs the check before a video plays off the screen thread (M4 item 4). Only the latest request is answered: a newer
 * video or Cancel drops an older answer, and that check is left to finish on its own (a blocked file check can't be
 * interrupted). A check that takes longer than [NOTICE_MS] shows [waiting], so a quick one never flashes a notice.
 * Call [start] and [cancel] on the screen thread; answers come on [scope]'s thread.
 */
internal class PlayChecks(
    private val scope: CoroutineScope,
    private val check: suspend (File, List<File>) -> PlayCheck = { file, queue ->
        withContext(Dispatchers.IO) { VideoReach().check(file, queue) }
    },
) {
    /** The video whose drive is being reached, while the notice shows; null otherwise. */
    var waiting by mutableStateOf<File?>(null)
        private set

    /** True while the latest request has no answer yet. */
    var pending = false
        private set

    private var latest = 0

    fun start(file: File, queue: List<File>, answer: (PlayCheck) -> Unit) {
        val request = ++latest
        waiting = null
        pending = true
        scope.launch {
            val notice = launch {
                delay(NOTICE_MS)
                if (request == latest) waiting = file
            }
            val found = try {
                check(file, queue)
            } finally {
                notice.cancel()
            }
            if (request != latest) return@launch
            waiting = null
            pending = false
            answer(found)
        }
    }

    /** Stops waiting: the notice closes and the answer, when it comes, is dropped. */
    fun cancel() {
        latest++
        waiting = null
        pending = false
    }

    companion object {
        const val NOTICE_MS = 400L
    }
}
