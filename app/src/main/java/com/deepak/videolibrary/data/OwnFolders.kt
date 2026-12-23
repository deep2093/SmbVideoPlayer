package com.deepak.videolibrary.data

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
