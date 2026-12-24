package com.deepak.videolibrary.artwork

import java.util.Locale

/**
 * The covers of folders that go: each is kept under the folder's name, and given to a folder of that name that is made
 * later, here or by another device (Phase 6C). Kinds: `vset` a Virtual folder, `own` and `match` the Custom folders.
 */
class FolderCovers(private val artwork: ArtworkRepository) {
    fun savedKey(kind: String, name: String) = "saved:$kind:" + name.trim().lowercase(Locale.ROOT)

    /**
     * Moves the cover of [key] (and of keys written as "[key]:…", a Virtual folder's subfolders) to [saved]. Where one is
     * kept already, as for two folders of one name, it stays where it is: moving it would delete its picture.
     */
    suspend fun keep(key: String, saved: String) {
        artwork.ensureLoaded()
        artwork.moveExact(artwork.keysStartingWith(key).map { it to saved + it.removePrefix(key) }.filterNot { (_, to) -> artwork.hasStoredData(to) })
    }

    /** Gives back covers kept by [keep]; true when there were any. */
    suspend fun giveBack(saved: String, key: String): Boolean {
        artwork.ensureLoaded()
        val pairs = artwork.keysStartingWith(saved).map { it to key + it.removePrefix(saved) }
        artwork.moveExact(pairs)
        return pairs.isNotEmpty()
    }

    /** Virtual folders that another device deleted or made, each its id here and its name. The server holds the Custom folders' covers itself. */
    suspend fun virtualFolders(gone: List<Pair<String, String>>, made: List<Pair<String, String>>) {
        for ((id, name) in gone) keep(ArtworkKeys.virtualSet(id), savedKey("vset", name))
        artwork.ensureLoaded()
        for ((id, name) in made) ArtworkKeys.virtualSet(id).let { key -> if (!artwork.hasStoredData(key)) giveBack(savedKey("vset", name), key) }
    }
}
