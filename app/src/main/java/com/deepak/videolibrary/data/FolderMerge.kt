package com.deepak.videolibrary.data

/*
 * "Merge into…" (owner, 2026-12-17): the folders and videos ticked in the app go into a folder of the Folders section.
 * The rules for what is added; what happens on the drive is the TransferWorker's.
 */

/** [paths] are ticked, [directories] of them are folders: what is taken, without what a ticked folder holds already. */
fun selectionMembers(paths: Set<String>, directories: Set<String>): FolderMembers {
    val folders = directories.filter { dir -> directories.none { dir.startsWith("$it/") } }.sorted()
    return FolderMembers(folders, (paths - directories).filter { file -> folders.none { file.startsWith("$it/") } }.sorted())
}

/** Both together, each once. What lies inside an added folder is shown with it, and a video whose folder is there already with that. */
operator fun FolderMembers.plus(more: FolderMembers): FolderMembers {
    fun String.isIn(dirs: List<String>) = dirs.any { it.isEmpty() || startsWith("$it/") }
    val all = (folders.filterNot { it.isIn(more.folders) } + more.folders).distinct()
    return FolderMembers(all, (files.filterNot { it.isIn(more.folders) } + more.files.filterNot { it.isIn(all) }).distinct())
}

private fun String.isInside(folder: String) = folder.isEmpty() && isNotEmpty() || startsWith("$folder/")

/**
 * These members after a list of ticks was changed from [was] to [now]: only what is different between the two goes in or
 * out. What another device changed while the list was open stays as it is by now (Phase 6C, D-204).
 */
fun FolderMembers.changed(was: FolderMembers, now: FolderMembers): FolderMembers {
    val added = (now.folders - was.folders.toSet()).sorted()
    val all = (folders - (was.folders - now.folders.toSet()).toSet() + added).distinct()
    // A video inside a chosen folder is shown with it.
    val kept = (files - (was.files - now.files.toSet()).toSet()).filterNot { file -> added.any(file::isInside) }
    val new = (now.files - was.files.toSet()).filterNot { file -> all.any(file::isInside) }.sorted()
    return FolderMembers(all, (kept + new).distinct())
}

/** These members without what goes over the limits. What was in the folder [before] always stays. */
fun FolderMembers.withinLimits(before: FolderMembers): FolderMembers {
    fun fitting(all: List<String>, had: List<String>, limit: Int): List<String> {
        val old = had.toHashSet()
        var room = limit - all.count { it in old }
        return all.filter { it in old || room-- > 0 }
    }
    return FolderMembers(fitting(folders, before.folders, MAX_FOLDERS), fitting(files, before.files, MAX_FILES))
}

/**
 * These members as one query after the other can take them (Android 10 and 11: 999 values in one): nearly always one part.
 * Each video is in one part only, so the parts' counts can be added up.
 */
fun FolderMembers.parts(): List<FolderMembers> {
    if (folders.size <= MAX_FOLDERS && files.size <= MAX_FILES) return listOf(this)
    val outer = folders.toHashSet()
    fun String.isShownWithAFolder() = isNotEmpty() && ("" in outer || indices.any { this[it] == '/' && substring(0, it) in outer })
    val folderParts = folders.filterNot { it.isShownWithAFolder() }.chunked(MAX_FOLDERS)
    val fileParts = files.filterNot { it.isShownWithAFolder() }.chunked(MAX_FILES)
    return List(maxOf(folderParts.size, fileParts.size, 1)) { FolderMembers(folderParts.getOrNull(it).orEmpty(), fileParts.getOrNull(it).orEmpty()) }
}

/** Where [path] is after [from] became [to] on the drive. */
fun movedPath(path: String, from: String, to: String): String =
    if (path == from || path.startsWith("$from/")) to + path.removePrefix(from) else path

/** "1 folder", "3 videos", "2 folders and 1 video". */
fun countLabel(members: FolderMembers): String {
    val folders = members.folders.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "folder" else "folders"}" }
    val videos = members.files.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "video" else "videos"}" }
    return listOfNotNull(folders, videos).joinToString(" and ")
}
