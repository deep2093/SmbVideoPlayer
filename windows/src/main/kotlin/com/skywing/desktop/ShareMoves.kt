package com.skywing.desktop

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.nio.file.Path

/** A share filed under [key] (its first `\\host\share`) that lives at [place] now (M4 item 5). */
internal data class ShareMove(val key: String, val place: String, val since: Long)

/** Every move, and the offers the owner said no to (key to place). */
internal data class ShareMoveState(
    val moves: List<ShareMove> = emptyList(),
    val declined: List<Pair<String, String>> = emptyList(),
)

/** `share-moves.json` in the library folder. Reset everything removes it with the rest of the library. */
internal class ShareMoveStore(path: Path = libraryFile("share-moves.json")) {
    private val file = JsonFile(path)

    /** The saved state. A missing file means no moves; so does a broken one, which [JsonFile] moves aside. */
    fun load(): ShareMoveState = read() ?: ShareMoveState().also {
        System.err.println("The list of moved drives can't be read now; no moves are used until it can")
    }

    /** The saved state, or null when the file can't be read now. */
    fun read(): ShareMoveState? = synchronized(file.lock) {
        when (val read = file.read()) {
            is JsonFile.Read.Found -> runCatching { stateOf(read.root) }.getOrElse {
                System.err.println("The list of moved drives could not be read; no moves are used")
                ShareMoveState()
            }
            JsonFile.Read.Missing -> ShareMoveState()
            JsonFile.Read.Locked -> null
        }
    }

    /** Writes [state] whole. A file that can't be read now is never written over. */
    fun save(state: ShareMoveState): Unit = synchronized(file.lock) {
        check(file.read() != JsonFile.Read.Locked) { "The list of moved drives can't be read now. Try again." }
        file.write(rootOf(state))
    }

    private fun stateOf(root: JsonObject) = ShareMoveState(
        moves = root.getAsJsonArray("moves")?.map { it.asJsonObject }?.map {
            ShareMove(it.get("key").asString, it.get("place").asString, it.get("since")?.asLong ?: 0L)
        }.orEmpty(),
        declined = root.getAsJsonArray("declined")?.map { it.asJsonObject }?.map {
            it.get("key").asString to it.get("place").asString
        }.orEmpty(),
    )

    private fun rootOf(state: ShareMoveState) = JsonObject().apply {
        addProperty("version", 1)
        add("moves", JsonArray().apply {
            state.moves.forEach { move ->
                add(JsonObject().apply {
                    addProperty("key", move.key)
                    addProperty("place", move.place)
                    addProperty("since", move.since)
                })
            }
        })
        add("declined", JsonArray().apply {
            state.declined.forEach { (key, place) ->
                add(JsonObject().apply {
                    addProperty("key", key)
                    addProperty("place", place)
                })
            }
        })
    }
}

/**
 * Where moved shares live now (M4 item 5). The library keeps filing a moved share under its key; a path is reached at
 * the place ([placeOf]) and a path read from the place is filed under the key ([keyOf]). Roots compare without case
 * and a trailing `\`, on whole path parts only; when two roots fit, the longer one wins. The state is replaced whole
 * ([use]), so readers on any thread see one state or the next.
 */
internal object ShareMoves {
    @Volatile
    private var current = ShareMoveState()

    fun use(state: ShareMoveState) {
        current = state
    }

    fun state(): ShareMoveState = current

    /** [path] at the place of the share it is filed under; unchanged when that share didn't move. */
    fun placeOf(path: String): String {
        val (move, rest) = longest(path) { it.key } ?: return path
        return move.place + rest
    }

    /** [path] read at a place, filed under its key; unchanged when it isn't under a place. */
    fun keyOf(path: String): String {
        val (move, rest) = longest(path) { it.place } ?: return path
        return move.key + rest
    }

    fun moveOf(key: String): ShareMove? = current.moves.firstOrNull { same(it.key, key) }

    /** The key whose place is exactly [root], or null. */
    fun keyOfPlace(root: String): String? = current.moves.firstOrNull { same(it.place, root) }?.key

    /** Why [key] can't move to [place], or null when it can. A key's own move never stands in its way. */
    fun refusal(key: String, place: String): String? {
        val others = current.moves.filterNot { same(it.key, key) }
        others.firstOrNull { same(it.place, place) }?.let {
            return clean(place) + " is already where " + it.key + " lives now."
        }
        others.firstOrNull { restAfter(key, it.place) != null }?.let {
            return clean(key) + " is inside " + it.place + ", where " + it.key + " lives now."
        }
        return null
    }

    /** The state with [key] moved to [place] (a place equal to the key removes the move). Callers use and save it. */
    fun moved(key: String, place: String, now: Long): ShareMoveState {
        val others = current.moves.filterNot { same(it.key, key) }
        val next = if (same(key, place)) others else others + ShareMove(clean(key), clean(place), now)
        return current.copy(moves = next)
    }

    fun isDeclined(key: String, place: String): Boolean = current.declined.any { same(it.first, key) && same(it.second, place) }

    /** The state with the offer of [place] for [key] declined. Callers use and save it. */
    fun declining(key: String, place: String): ShareMoveState =
        if (isDeclined(key, place)) current else current.copy(declined = current.declined + (clean(key) to clean(place)))

    /** True when [path] is exactly the place of a move whose key isn't [exceptKey]. */
    fun isOtherPlace(path: String, exceptKey: String): Boolean =
        current.moves.any { !same(it.key, exceptKey) && same(it.place, path) }

    private fun longest(path: String, root: (ShareMove) -> String): Pair<ShareMove, String>? =
        current.moves.mapNotNull { move -> restAfter(path, root(move))?.let { move to it } }
            .maxByOrNull { root(it.first).length }

    /** What follows [root] in [path] ("" or "\…"), or null when [path] isn't [root] or under it. */
    fun restAfter(path: String, root: String): String? {
        val r = clean(root)
        val p = path.trim()
        if (r.isEmpty() || !p.regionMatches(0, r, 0, r.length, ignoreCase = true)) return null
        if (p.length == r.length) return ""
        return if (p[r.length] == '\\') p.substring(r.length) else null
    }

    private fun same(a: String, b: String) = clean(a).equals(clean(b), ignoreCase = true)

    private fun clean(root: String) = root.trim().trimEnd('\\', '/')
}
