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
}

/**
 * Checks a video before it plays. On a network drive (`\\host\share\…`, a long `\\?\UNC\…` path or a mapped drive
 * letter) the drive's SMB port is asked first, for at most 2.5 s per address and through its other addresses too
 * ([ShareHosts.resolve]). Windows is asked for the file only after the drive answers: on its own, Windows took about
 * 21 s to give up on an address that didn't answer. Blocking: call [check] off the screen thread.
 */
internal class VideoReach(
    private val mappedShare: (String) -> String? = NetworkPaths::uncOf,
    private val resolve: (String) -> String? = ShareHosts::resolve,
    private val exists: (File) -> Boolean = { it.isFile },
) {
    fun check(file: File, queue: List<File>): PlayCheck {
        val share = shareOf(file.path)
        val host = share?.let(ShareHosts::hostOf)
        // A file on this PC, or WebDAV (\\server@SSL\…), which isn't SMB: no SMB port to ask, so Windows checks it.
        if (share == null || host == null || '@' in host) return asGiven(file, queue)
        // Filed under the drive's main address and, for a share that moved (M4 item 5), its key; asked at its place.
        val main = ShareHosts.canonical(share)
        val place = ShareMoves.placeOf(main)
        val placeHost = ShareHosts.hostOf(place) ?: host
        val answered = resolve(placeHost)
            ?: return PlayCheck.NoAnswer(file, driveName(file.path, ShareMoves.placeOf(shareRoot(main))))
        // Where the video is read now: the place, under the address that answered.
        fun reached(f: File): File {
            val placed = shareOf(f.path)?.let(ShareHosts::canonical)?.let(ShareMoves::placeOf) ?: return f
            return if (ShareHosts.hostOf(placed).equals(placeHost, ignoreCase = true)) File(ShareHosts.withHost(placed, answered)) else f
        }
        val video = reached(file)
        if (video.path.equals(share, ignoreCase = true)) return asGiven(file, queue)
        // Another address answered, or the share moved: the video, and the rest of its queue on that drive, use it.
        return if (exists(video)) PlayCheck.Ready(video, queue.map(::reached)) else PlayCheck.Missing(file)
    }

    private fun asGiven(file: File, queue: List<File>): PlayCheck =
        if (exists(file)) PlayCheck.Ready(file, queue) else PlayCheck.Missing(file)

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

    /** `\\host\share` of a network path. */
    private fun shareRoot(path: String): String = """\\""" + path.removePrefix("""\\""").split('\\').take(2).joinToString("\\")

    /** The drive as the user knows it ([root]: its share, or a moved share's place), after its letter on a mapped one. */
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
