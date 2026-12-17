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

/** Where [path] is after [from] became [to] on the drive. */
fun movedPath(path: String, from: String, to: String): String =
    if (path == from || path.startsWith("$from/")) to + path.removePrefix(from) else path

/** "1 folder", "3 videos", "2 folders and 1 video". */
fun countLabel(members: FolderMembers): String {
    val folders = members.folders.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "folder" else "folders"}" }
    val videos = members.files.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "video" else "videos"}" }
    return listOfNotNull(folders, videos).joinToString(" and ")
}
