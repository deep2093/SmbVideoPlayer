package com.skywing.desktop

/**
 * What Change address, the offer and the join do (M4 item 5): write a move and point the saved share at its place,
 * join a copy added again under a new name to its old share, and remember a "no". The library update after a join
 * (spec 5.5a step 4) is started by the caller.
 */
internal class ShareMoveActions(
    private val moves: ShareMoveStore = ShareMoveStore(),
    private val index: WindowsMediaIndex,
    private val history: WindowsPlaybackHistoryStore = WindowsPlaybackHistoryStore(),
    private val watched: WindowsWatchedStore = WindowsWatchedStore(),
    private val profiles: WindowsShareProfileStore = WindowsShareProfileStore(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    /**
     * Moves the share filed under [key] to [place]. Returns null when done, or why it can't move; a refused move writes
     * nothing. The saved share at the key, or at its old place, now points at [place]: its other addresses are kept
     * when the server is the same and emptied when it isn't. A share without one gets one named [name].
     */
    fun move(key: String, place: String, name: String): String? = synchronized(ShareMoves) {
        if (!useSaved()) return "The list of moved drives can't be read now. Try again."
        ShareMoves.refusal(key, place)?.let { return it }
        val oldPlace = ShareMoves.moveOf(key)?.place
        val next = ShareMoves.moved(key, place, now())
        try {
            moves.save(next)
        } catch (e: IllegalStateException) {
            return e.message ?: "The list of moved drives can't be written now. Try again."
        }
        ShareMoves.use(next)
        val all = profiles.load()
        val saved = all.firstOrNull { sameRoot(it.primaryAddress, key) || (oldPlace != null && sameRoot(it.primaryAddress, oldPlace)) }
        // Other addresses belong to a server: a share moved onto a server another saved share is on takes that one's,
        // so registering it doesn't wipe them (ShareHosts keeps one list per server).
        val serverOthers = all.firstOrNull { it != saved && sameHost(it.primaryAddress, place) }?.alternateAddress.orEmpty()
        val pointed = when {
            saved == null -> WindowsShareProfile(name, place.trim(), serverOthers)
            sameHost(saved.primaryAddress, place) -> saved.copy(primaryAddress = place.trim())
            else -> saved.copy(primaryAddress = place.trim(), alternateAddress = serverOthers)
        }
        try {
            profiles.save(pointed)
        } catch (e: IllegalArgumentException) {
            // The move stands (its videos are reached at the place); only the saved share couldn't be kept.
            return e.message ?: "The saved share couldn't be kept."
        }
        ShareHosts.register(pointed.primaryAddress, pointed.alternateAddress)
        return null
    }

    /**
     * Joins the copy at [copyRoot] (library source [copySourceId]) to the old share filed under [key] (spec 5.5a steps
     * 1–3): the move, then the copy's history and watched marks, then its index entries and saved share. Each step is
     * safe to run again, so a join stopped part-way finishes when it runs again.
     */
    fun join(key: String, name: String, copyRoot: String, copySourceId: String): String? {
        val done = ShareMoves.moveOf(key)?.let { sameRoot(it.place, copyRoot) } == true
        if (!done) move(key, copyRoot, name)?.let { return it }
        val copyName = copySourceId.removePrefix("SMB:")
        // The copy stays until its history and marks are carried over; opening it again finishes the join.
        if (!history.carryOver(copyRoot, key) || !watched.carryOver(copyRoot, key)) {
            return "The history of $copyName can't be read now, so it was kept. Open it again later to finish joining."
        }
        index.removeWhere { it.sourceId.equals(copySourceId, ignoreCase = true) }
        profiles.load()
            .filter { it.name.equals(copyName, ignoreCase = true) && !it.name.equals(name, ignoreCase = true) && sameRoot(it.primaryAddress, copyRoot) }
            .forEach { profiles.delete(it.name) }
        return null
    }

    /**
     * Remembers that the owner said no to [place] for [key], so it isn't offered again. When the list can't be written
     * now, the "no" still holds until SkyWing closes.
     */
    fun decline(key: String, place: String): Unit = synchronized(ShareMoves) {
        val saved = useSaved()
        val next = ShareMoves.declining(key, place)
        try {
            // Never written over a list this session couldn't read.
            if (saved) moves.save(next) else error("unreadable")
        } catch (_: Exception) {
            System.err.println("A declined drive offer could not be saved; it holds until SkyWing closes")
        }
        ShareMoves.use(next)
    }

    /**
     * Uses the moves as saved now, so a write starts from them, not from what was read at start (the file may have
     * been unreadable then). "No"s kept only in memory stay. False when the file can't be read now.
     */
    private fun useSaved(): Boolean {
        val saved = moves.read() ?: return false
        val unsaved = ShareMoves.state().declined.filterNot { (key, place) ->
            saved.declined.any { it.first.equals(key, ignoreCase = true) && it.second.equals(place, ignoreCase = true) }
        }
        ShareMoves.use(saved.copy(declined = saved.declined + unsaved))
        return true
    }

    private fun sameRoot(a: String, b: String) = a.trim().trimEnd('\\', '/').equals(b.trim().trimEnd('\\', '/'), ignoreCase = true)

    private fun sameHost(a: String, b: String) = ShareHosts.hostOf(a)?.equals(ShareHosts.hostOf(b), ignoreCase = true) == true
}
