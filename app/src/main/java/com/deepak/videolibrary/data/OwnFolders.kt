package com.deepak.videolibrary.data

import android.content.Context
import org.json.JSONArray

/**
 * A custom folder the user named and filled by hand: chosen drive folders (each with everything inside it) and
 * single files. Nothing on the drive changes.
 */
data class OwnFolder(
    val id: String,
    val name: String,
    val folders: List<String> = emptyList(),
    val files: List<String> = emptyList(),
    /** The Custom folder this one sits inside, or null for one on the Custom folders page. */
    val parentId: String? = null,
    /** Whether its single videos are shown grouped into name folders, or one by one. */
    val grouped: Boolean = true,
) {
    val isEmpty: Boolean get() = folders.isEmpty() && files.isEmpty()

    /** The library rule for everything shown in this folder. */
    fun members(): FolderMembers = FolderMembers(folders, files)
}

/** Drive folders (with their sub-folders) and single files, as share-relative paths. */
data class FolderMembers(val folders: List<String>, val files: List<String>)

/** Own folders of each server, kept in a small preferences file as JSON. */
class OwnFolderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("own_folders", Context.MODE_PRIVATE)

    @Synchronized
    fun load(key: String): List<OwnFolder> = decode(prefs.getString(key, null))

    @Synchronized
    fun save(key: String, folders: List<OwnFolder>) {
        prefs.edit().putString(key, encode(folders)).apply()
    }

    companion object {
        const val MAX_MEMBERS = 500

        internal fun encode(folders: List<OwnFolder>): String = JSONArray(folders.map { it.toJson() }).toString()
        internal fun decode(text: String?): List<OwnFolder> = OldFolderLists.customOf(text) { true }.orEmpty()
    }
}
