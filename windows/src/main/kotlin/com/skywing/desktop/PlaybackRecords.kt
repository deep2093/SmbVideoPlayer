package com.skywing.desktop

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import java.io.File

/**
 * The three things playing a video changes: the resume list, the watched marks and the new marks. Every write raises
 * [revision] so the library marks are read again. A write that fails reaches the caller and raises nothing.
 */
internal class PlaybackRecords(
    val history: WindowsPlaybackHistoryStore,
    val watched: WindowsWatchedStore,
    val newVideos: NewVideoStore,
) {
    private val revisionState = mutableIntStateOf(0)
    val revision: State<Int> get() = revisionState

    /** Saves where the video is; the resume record first, so a failed watched mark never loses it. */
    fun save(file: File, position: Double, duration: Double) {
        history.saveProgress(file, position, duration)
        if (finishedAt(position, duration)) watched.mark(file)
        bump()
    }

    /**
     * Marks watched the videos an older rule (the last 30 s) left in the history past 90%, and drops their records, as
     * playing one to 90% does now (review fix, owner's yes 2026-12-01). A record goes only once its mark is saved.
     */
    fun settleFinished() {
        val finished = history.finishedPaths()
        if (finished.isEmpty()) return
        watched.mark(finished.map(::File))
        val marked = watched.load()
        history.dropFinished { markKey(File(it).absolutePath) in marked }
        bump()
    }

    fun started(file: File) {
        newVideos.played(file.absolutePath)
        bump()
    }

    fun rename(old: String, new: String) {
        history.renamePath(old, new)
        watched.renamePath(old, new)
        newVideos.renamePath(old, new)
        bump()
    }

    /** Takes [files] out of Continue watching; Resume keeps where they stopped. */
    fun hideFromContinue(files: Collection<File>) {
        if (files.isEmpty()) return
        history.hide(files)
        bump()
    }

    /** Undo after [hideFromContinue]: [files] are back in Continue watching where they stopped. */
    fun showInContinue(files: Collection<File>) {
        if (files.isEmpty()) return
        history.show(files)
        bump()
    }

    /** Forgets everything about [files] (deleted videos): where they stopped, the watched marks and the new marks. */
    fun forget(files: Collection<File>) {
        if (files.isEmpty()) return
        history.forget(files)
        watched.unmark(files)
        newVideos.forget(files.map { it.absolutePath })
        bump()
    }

    fun setWatched(file: File, watched: Boolean) = setWatched(listOf(file), watched)

    /** Marks [files] watched or not: each store is read and written once, and the revision goes up once. */
    fun setWatched(files: Collection<File>, watched: Boolean) {
        if (files.isEmpty()) return
        if (watched) {
            this.watched.mark(files)
        } else {
            this.watched.unmark(files)
            history.forget(files)
        }
        bump()
    }

    fun openedActor(key: String) {
        newVideos.openedActor(key)
        bump()
    }

    fun arrived(paths: List<String>) {
        newVideos.add(paths)
        bump()
    }

    private fun bump() {
        revisionState.intValue++
    }
}

/** What the library pages mark on a video: watched to the end, or new. Keys are as the stores write them. */
internal data class LibraryMarks(
    val watched: Set<String> = emptySet(),
    val news: NewMarks = NewMarks(emptyMap(), emptyMap()),
) {
    fun isWatched(e: WindowsMediaEntry) = markKey(e.path) in watched

    fun isNew(e: WindowsMediaEntry, now: Long) = news.isNew(markKey(e.path), now)

    /** How many of [videos] are new and arrived after the actor page [key] was last opened. */
    fun newSince(key: String, videos: Collection<WindowsMediaEntry>, now: Long) = news.newSince(key, videos.map { markKey(it.path) }, now)
}
