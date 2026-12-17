package com.deepak.videolibrary.data

import com.deepak.videolibrary.server.pathKey
import com.deepak.videolibrary.smb.SmbConnection
import com.deepak.videolibrary.smb.SmbEntry
import com.deepak.videolibrary.smb.SmbProfile
import com.deepak.videolibrary.ui.PHONE_URI_PREFIX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Lists the drive's folders for the file explorer, the "choose from the drive" windows and whole-folder downloads: over
 * SMB, or from the saved library while the drive can't be reached (owner, 2026-12-17: away from home all of them timed
 * out while videos played through the server).
 */
class DriveListing(
    private val profile: () -> SmbProfile,
    private val reachable: suspend () -> Boolean,
    private val saved: suspend () -> SavedFolders,
) {
    private val _fromSaved = MutableStateFlow(false)

    /** The last listing came from the saved library, so it has folders and videos only. */
    val fromSaved: StateFlow<Boolean> = _fromSaved.asStateFlow()

    /** Runs [block] with the drive's folders, all of its lists over one connection. */
    suspend fun <T> read(block: suspend (DriveFolders) -> T): T = withContext(Dispatchers.IO) {
        val overSmb = reachable()
        _fromSaved.value = !overSmb
        if (overSmb) {
            SmbConnection(profile()).use { connection ->
                connection.open()
                block(DriveFolders(saved = false, connection::list))
            }
        } else {
            block(DriveFolders(saved = true, saved()::list))
        }
    }

    /** Every file beneath [path] with its size, at most [limit]; names starting with "." and linked folders are left out. */
    suspend fun filesBeneath(path: String, limit: Int): List<Pair<String, Long>> = read { folders ->
        val files = ArrayList<Pair<String, Long>>()
        val pending = ArrayDeque<Pair<String, Int>>()
        pending.add(path.trim('/') to 0)
        while (pending.isNotEmpty() && files.size < limit) {
            currentCoroutineContext().ensureActive()
            val (dir, depth) = pending.removeFirst()
            for (entry in folders.list(dir)) {
                if (entry.isReparsePoint || entry.name.startsWith('.')) continue
                val child = if (dir.isEmpty()) entry.name else "$dir/${entry.name}"
                if (entry.isDirectory) {
                    if (depth < 32) pending.add(child to depth + 1)
                } else {
                    files += child to entry.size
                    if (files.size >= limit) break
                }
            }
        }
        files
    }
}

/** The drive's folders during one [DriveListing.read]; [saved] when they come from the library. */
class DriveFolders(val saved: Boolean, private val lister: (String) -> List<SmbEntry>) {
    /** What lies directly in [path] (inside the share, forward slashes, "" for its top). */
    fun list(path: String): List<SmbEntry> = lister(path)
}

/** The drive as the library last saw it: the folders its videos are in, and the folders SkyWing Server told of. */
class SavedFolders(videos: List<VideoStamp>, serverFolders: List<String>) {
    private val inside: Map<String, List<SmbEntry>>

    init {
        val files = videos.filterNot { it.relativePath.startsWith(PHONE_URI_PREFIX) }
        val ofVideos = files.mapTo(HashSet()) { parentOf(it.relativePath) }.flatMapTo(LinkedHashSet()) { withParents(it) }
        // A folder its videos' rows spell in other letters keeps theirs: the player finds a video by its row's path.
        val known = ofVideos.mapTo(HashSet()) { pathKey(it) }
        val others = serverFolders.flatMapTo(LinkedHashSet()) { withParents(it.trim('/')) }.filterNot { pathKey(it) in known }
        val entries = (ofVideos + others).map { parentOf(it) to SmbEntry(name = nameOf(it), isDirectory = true, size = 0, modified = 0) } +
            files.map { parentOf(it.relativePath) to SmbEntry(name = nameOf(it.relativePath), isDirectory = false, size = it.size, modified = it.modified) }
        inside = entries.groupBy({ it.first }, { it.second })
    }

    fun list(path: String): List<SmbEntry> = inside[path.trim('/')].orEmpty()

    private fun nameOf(path: String) = path.substringAfterLast('/')
    private fun parentOf(path: String) = path.substringBeforeLast('/', "")

    /** [folder] and every folder above it, without the share's top. */
    private fun withParents(folder: String): Sequence<String> = generateSequence(folder) { parentOf(it) }.takeWhile { it.isNotEmpty() }
}
