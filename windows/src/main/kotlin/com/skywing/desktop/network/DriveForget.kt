package com.skywing.desktop.network

import com.skywing.desktop.NewVideoStore
import com.skywing.desktop.ShareHosts
import com.skywing.desktop.ThumbnailStore
import com.skywing.desktop.VideoLengthStore
import com.skywing.desktop.WindowsMediaIndex
import com.skywing.desktop.WindowsPlaybackHistoryStore
import com.skywing.desktop.WindowsShareProfileStore
import com.skywing.desktop.WindowsWatchedStore
import com.skywing.desktop.artwork.ArtworkKeys
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal sealed interface ForgetResult {
    /** The drive is forgotten; [videos] is how many library videos it had; [note] is why signing out failed, or null. */
    data class Done(val videos: Int, val note: String? = null) : ForgetResult

    /** A store could not be read now; nothing after it ran and the drive is still saved. */
    data class Stopped(val message: String) : ForgetResult
}

/**
 * Forgets everything SkyWing keeps about one network drive on this PC (design 5.4), for Replace and Remove. Nothing on
 * the drive is touched. Every part is safe to run again, and the saved drive goes last, so a job that stopped part-way
 * is finished by running it again. The lambdas reach the live app objects; the caller runs them on the right thread.
 */
internal class DriveForget(
    private val index: WindowsMediaIndex,
    private val history: WindowsPlaybackHistoryStore,
    private val watched: WindowsWatchedStore,
    private val news: NewVideoStore,
    private val lengths: VideoLengthStore,
    private val thumbnails: (Collection<String>) -> Int,
    private val artwork: suspend (String) -> Int,
    private val clearArtwork: suspend (Collection<String>) -> Unit,
    private val matchFolders: (String) -> List<String>,
    /** The live folders drop the drive; false when their store can't be read now. */
    private val folders: suspend (String) -> Boolean,
    /** The live library views drop the drive's pages. */
    private val views: suspend (String) -> Unit,
    private val profiles: WindowsShareProfileStore,
    /**
     * Cancels SkyWing's own connection; deletes the credentials SkyWing wrote unless [keepServerSignIn]. Runs before
     * the saved drive goes; what it throws becomes [ForgetResult.Done.note].
     */
    private val signOut: (root: String, keepServerSignIn: Boolean) -> Unit,
) {
    /** Why the drive can't be forgotten now (its video is playing), or null. */
    fun blockedBy(playing: File?, root: String, name: String): String? =
        if (playing != null && DrivePaths.isUnder(ShareHosts.canonical(playing.path), root)) "Stop the video from $name first." else null

    /** [nextHost] is the new drive's host when Replace is about to add one, so its server sign-in is kept. */
    suspend fun forget(root: String, name: String, nextHost: String? = null): ForgetResult = withContext(Dispatchers.IO) {
        val stopped = ForgetResult.Stopped("SkyWing couldn't finish forgetting $name. Try again.")
        // Keys come from the entries' paths and dates, so they are worked out before the entries go.
        val entries = index.load().filter { it.sourceType == "SMB" && DrivePaths.isUnder(it.path, root) }
        // An index that couldn't be opened reads as empty; going on would drop the saved drive and leave its data.
        if (index.notice == WindowsMediaIndex.UNREADABLE) return@withContext stopped
        val keys = entries.map { ThumbnailStore.keyOf(it.path, it.modified) }
        val matchIds = matchFolders(root)

        if (!folders(root)) return@withContext stopped
        views(root)
        artwork(root)
        clearArtwork(matchIds.map { ArtworkKeys.matchFolder(it) })
        thumbnails(keys)
        if (!lengths.forget(keys)) return@withContext stopped
        if (!news.forgetUnder(root)) return@withContext stopped
        if (!watched.forgetUnder(root)) return@withContext stopped
        if (!history.forgetUnder(root)) return@withContext stopped
        index.removeWhere { it.sourceType == "SMB" && DrivePaths.isUnder(it.path, root) }

        val all = profiles.load()
        val here = all.filter { DrivePaths.isUnder(it.primaryAddress, root) }
        val host = ShareHosts.hostOf(root)
        val keep = host != null && (
            nextHost.equals(host, ignoreCase = true) ||
                (all - here.toSet()).any { ShareHosts.hostOf(it.primaryAddress).equals(host, ignoreCase = true) }
            )
        // Signed out first, so if SkyWing stops here the drive is still listed and Remove finishes the job (design 5.4:
        // the saved drive goes last). A sign-out that fails doesn't keep the drive: it is the page's note (R19).
        val note = try {
            signOut(root, keep)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "SkyWing couldn't sign out of $name."
        }
        here.forEach { profiles.delete(it.name) }
        // The other addresses are only in memory: they follow the saved drives.
        val remaining = all - here.toSet()
        val sameServer = remaining.filter { ShareHosts.hostOf(it.primaryAddress).equals(host, ignoreCase = true) }
        if (sameServer.isEmpty()) {
            ShareHosts.register(root, "")
            if (host != null) ShareHosts.remember(host, host)
        } else if (host != null) {
            // The other addresses are kept per server, so the drives still saved on it put all theirs back together.
            registerServer(host, sameServer)
        }
        ForgetResult.Done(entries.size, note)
    }
}
