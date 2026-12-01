package com.skywing.desktop

/** What opening or adding a share leads to (M4 item 5). */
internal sealed interface OpenedShare {
    data object Nothing : OpenedShare

    data class Refuse(val message: String) : OpenedShare

    /** The opened share looks like [name], filed under [key]: offer it as that share's new place (spec 5.5). */
    data class Offer(val key: String, val name: String, val result: MatchResult) : OpenedShare

    /** The opened share is a library copy ([copyName]) of [name], filed under [key]: offer to join them (spec 5.5a). */
    data class Join(val key: String, val name: String, val copySourceId: String, val copyName: String, val result: MatchResult) : OpenedShare

    /** A join of the copy [copySourceId] to [name] stopped after its move was written: finish it (spec 5.5a). */
    data class FinishJoin(val key: String, val name: String, val copySourceId: String) : OpenedShare
}

/**
 * What Check in Change address found: the [line] to show, whether the new place was [reached] (Save needs it) and
 * whether the match [clears] the bar (else "Few videos match" shows).
 */
internal data class PlaceCheck(val line: String, val reached: Boolean, val clears: Boolean, val joins: String? = null)

/**
 * Decides what an opened share, or one about to be added to the library, leads to. [opened] and [beforeAdd] list a
 * few folders through `list` (blocking; call them off the UI thread). Nothing is written here.
 */
internal object ShareOffers {
    /** At most this many library shares are checked against one opened share (spec 5.5). */
    const val MAX_SHARES = 5

    private const val MIN_VIDEOS = 3

    /** A library share: its videos, filed under [root] (its key). */
    private class LibraryShare(val sourceId: String, val name: String, val root: String, val entries: List<WindowsMediaEntry>)

    /**
     * Why [root] can't be opened, or null when it can: it is the key of a share that moved, so a drive there now is
     * another drive (spec 5.7).
     */
    fun refusal(root: String, index: List<WindowsMediaEntry>): String? {
        val move = ShareMoves.moveOf(root) ?: return null
        return move.key + " is where " + nameOf(move.key, index) + " used to be; it now lives at " + move.place + "."
    }

    /** What opening [root] leads to; [index] is the library index. */
    fun opened(root: String, index: List<WindowsMediaEntry>, list: (String) -> List<Listed>?): OpenedShare {
        val shares = sharesOf(index)
        ShareMoves.keyOfPlace(root)?.let { key ->
            val copy = shares.firstOrNull { sameRoot(it.root, root) } ?: return OpenedShare.Nothing
            return OpenedShare.FinishJoin(key, nameOf(key, index), copy.sourceId)
        }
        val copy = shares.firstOrNull { sameRoot(it.root, root) }
        if (copy != null) {
            val (old, result) = best(root, shares.filter { it !== copy && ShareMoves.moveOf(it.root) == null }, list) ?: return OpenedShare.Nothing
            return OpenedShare.Join(old.root, old.name, copy.sourceId, copy.name, result)
        }
        val (old, result) = best(root, shares, list) ?: return OpenedShare.Nothing
        return OpenedShare.Offer(old.root, old.name, result)
    }

    /**
     * What adding [root] to the library as [name] leads to: an offer or a join when it is a library share's drive,
     * a refusal when it would cut a library share off from its history, else [OpenedShare.Nothing] (add it).
     */
    fun beforeAdd(root: String, name: String, index: List<WindowsMediaEntry>, list: (String) -> List<Listed>?): OpenedShare {
        refusal(root, index)?.let { return OpenedShare.Refuse(it) }
        ShareMoves.keyOfPlace(root)?.let { key ->
            val owner = nameOf(key, index)
            // Under its own name this rescans the moved share; under another, every video would be listed twice.
            return if (owner.equals(name.trim(), ignoreCase = true)) OpenedShare.Nothing
            else OpenedShare.Refuse(root.trim().trimEnd('\\', '/') + " is already in the library as " + owner + ".")
        }
        val found = opened(root, index, list)
        if (found is OpenedShare.Offer || found is OpenedShare.Join) return found
        val sourceId = "SMB:" + name.trim().lowercase()
        // A share opened at one of its own folders is the same share (Update library), not one elsewhere.
        val sameName = sharesOf(index).firstOrNull {
            it.sourceId.equals(sourceId, ignoreCase = true) && !sameRoot(it.root, root) && ShareMoves.restAfter(root, it.root) == null
        } ?: return OpenedShare.Nothing
        return OpenedShare.Refuse(
            "A share named " + sameName.name + " is already in the library at " + ShareMoves.placeOf(sameName.root) +
                ". Use another name, or Change address if it's the same drive.",
        )
    }

    /**
     * Check in Change address (spec 5.4), once [place] was reached: how many of a sample of [name]'s videos, filed
     * under [key] in [index], are at [place].
     */
    fun placeCheck(name: String, key: String, place: String, index: List<WindowsMediaEntry>, list: (String) -> List<Listed>?): PlaceCheck {
        val joins = copyAt(place, key, index)?.second
        val entries = index.filter { it.sourceType == "SMB" && ShareMoves.restAfter(it.path, key)?.isNotEmpty() == true }
        if (entries.size < MIN_VIDEOS) return PlaceCheck("$name has too few videos to compare.", reached = true, clears = false, joins = joins)
        val result = ShareMatch.check(entries, key, place, list)
        val line = if (result.found == 0) "None of $name's videos were found there." else "${result.found} of ${result.sampled} sample videos found there."
        return PlaceCheck(line, reached = true, clears = result.clears, joins = joins)
    }

    /** The library share (source id to name) whose root is [place], other than the one filed under [key]: Save joins it. */
    fun copyAt(place: String, key: String, index: List<WindowsMediaEntry>): Pair<String, String>? =
        sharesOf(index).firstOrNull { sameRoot(it.root, place) && !sameRoot(it.root, key) }?.let { it.sourceId to it.name }

    /**
     * The share among [candidates] that best clears the bar at [root]: up to [MAX_SHARES] are checked, the same share
     * name first, then the ones with the most videos. Declined pairs, moves that would be refused and shares with
     * fewer than 3 videos are skipped.
     */
    private fun best(root: String, candidates: List<LibraryShare>, list: (String) -> List<Listed>?): Pair<LibraryShare, MatchResult>? {
        val shareName = shareNameOf(root)
        return candidates
            .filter { !sameRoot(it.root, root) && it.entries.size >= MIN_VIDEOS }
            .filter { !ShareMoves.isDeclined(it.root, root) && ShareMoves.refusal(it.root, root) == null }
            .sortedWith(compareByDescending<LibraryShare> { shareNameOf(it.root).equals(shareName, ignoreCase = true) }.thenByDescending { it.entries.size })
            .take(MAX_SHARES)
            .map { it to ShareMatch.check(it.entries, it.root, root, list) }
            .filter { it.second.clears }
            .maxWithOrNull(compareBy<Pair<LibraryShare, MatchResult>>({ it.second.found.toDouble() / it.second.sampled }, { it.second.found }))
    }

    private fun sharesOf(index: List<WindowsMediaEntry>): List<LibraryShare> =
        index.filter { it.sourceType == "SMB" }.groupBy { it.sourceId }.mapNotNull { (sourceId, entries) ->
            LibrarySync.shareRootOf(entries.first().path)?.let { LibraryShare(sourceId, entries.first().sourceName, it, entries) }
        }

    /** The library name of the share filed under [key], or its share name when the index has none of its videos. */
    private fun nameOf(key: String, index: List<WindowsMediaEntry>): String =
        sharesOf(index).firstOrNull { sameRoot(it.root, key) }?.name ?: shareNameOf(key)

    private fun shareNameOf(root: String) = root.trim().trimEnd('\\', '/').substringAfterLast('\\')

    private fun sameRoot(a: String, b: String) = a.trim().trimEnd('\\', '/').equals(b.trim().trimEnd('\\', '/'), ignoreCase = true)
}
