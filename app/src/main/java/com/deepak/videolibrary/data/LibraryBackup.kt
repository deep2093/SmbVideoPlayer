package com.deepak.videolibrary.data

import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject

/** Portable organization/history, deliberately excluding credentials and remote file contents. */
class LibraryBackup(private val db: LibraryDatabase, private val libraryId: String, private val key: String, private val folders: FolderLists) {
    suspend fun export(): String = db.withTransaction {
        val dao = db.libraryState()
        JSONObject().put("format",1).put("libraryId",libraryId).apply {
            put("folders",JSONArray().apply { dao.manualFolders().forEach { put(it.name) } })
            put("assignments",JSONArray().apply { dao.legacyVideos().filter { it.customGroup != null }.forEach {
                put(JSONObject().put("path",it.relativePath).put("group",it.customGroup))
            } })
            put("collections",JSONArray().apply { dao.savedCollections(key).forEach {
                put(JSONObject().put("id",it.id).put("name",it.name).put("term",it.term).put("sourcePath",it.sourcePath ?: JSONObject.NULL).put("recursive",it.includeSubfolders))
            } })
            // New in Phase 6C, still format 1: an earlier version of the app reads everything else of such a file.
            put("virtualFolders",JSONArray(this@LibraryBackup.folders.virtualNow().map { it.toJson() }))
            put("customFolders",JSONArray(this@LibraryBackup.folders.customNow().map { it.toJson().put("grouped",it.grouped) }))
            put("hidden",JSONArray().apply { dao.savedHidden(key).forEach { put(JSONObject().put("kind",it.kind).put("target",it.target).put("label",it.label)) } })
            put("progress",JSONArray().apply { dao.savedProgress(key).forEach {
                put(JSONObject().put("path",it.path).put("position",it.positionMs).put("duration",it.durationMs).put("hidden",it.hidden).put("updated",it.updatedAt))
            } })
        }.toString(2)
    }

    /**
     * Brings back what [text] has, and gives how many films it names that the library doesn't have. A folder that is there
     * gets what it lacks, and one that is made new gets new ids: the server would take an old one for a deleted folder.
     * [foldersOnly] only adds: folders, and what a folder lacks. What was chosen since stays: a film's other name, what is
     * hidden or shown, a folder's subfolders; and the places in films.
     */
    suspend fun restore(text: String, foldersOnly: Boolean = false): Int {
        // The app's own copy of the folders is as large as the library makes it (Phase 6C).
        require(foldersOnly || text.length <= 10 * 1024 * 1024) { "Backup too large" }
        val root = JSONObject(text)
        require(root.getInt("format") == 1 && root.getString("libraryId") == libraryId) { "Choose a backup for this server, account and starting folder" }
        fun path(value: String): String {
            require(value.length <= 4096 && (value.isEmpty() || value.split('/').none { it == "." || it == ".." || it.isEmpty() }) && '\\' !in value)
            return value
        }
        fun name(value: String): String { require(value.isNotBlank() && value.length <= 512); return value }
        fun rows(field: String, action: (JSONObject) -> Unit) { val a = root.getJSONArray(field); require(a.length() <= 100000); for(i in 0 until a.length()) action(a.getJSONObject(i)) }
        // Validate before entering the transaction; failed input never partially restores data.
        rows("assignments") { path(it.getString("path")); name(it.getString("group")) }
        rows("collections") { name(it.getString("name")); if (!it.isNull("sourcePath")) path(it.getString("sourcePath")) }
        if (!foldersOnly) rows("progress") { path(it.getString("path")) }
        rows("hidden") { require(it.getString("kind") in setOf("FILE","DIRECTORY","GROUP","MATCH")) }
        fun <T> made(field: String, read: (JSONObject) -> T?): List<T> {
            if (!root.has(field)) return emptyList()
            val array = root.getJSONArray(field); require(array.length() <= 100000)
            return (0 until array.length()).map { requireNotNull(read(array.getJSONObject(it))) { "A folder without a name" } }
        }
        val virtual = made("virtualFolders", ::virtualSetOf)
        val custom = made("customFolders") { entry -> ownFolderOf(entry)?.copy(grouped = entry.optBoolean("grouped", true)) }
        for (set in virtual) { name(set.name); (set.folders + set.files).forEach(::path); (set.renames.keys + set.renames.values + set.hidden).forEach(::name) }
        for (own in custom) { name(own.name); (own.folders + own.files).forEach(::path) }
        return folders.change {
            val dao = db.libraryState()
            this.folders.changeVirtual { mine ->
                putBack(mine, virtual, VirtualSet::id, VirtualSet::parentId, VirtualSet::name, make = { set, id, parent -> set.copy(id = id, parentId = parent) }) { here, saved ->
                    if (foldersOnly) here.copy(folders = (here.folders + saved.folders).distinct(), files = (here.files + saved.files).distinct())
                    else here.copy(
                        folders = (here.folders + saved.folders).distinct(), files = (here.files + saved.files).distinct(),
                        renames = saved.renames.filterKeys { it !in here.renames }.let { here.renames + it }, hidden = here.hidden + saved.hidden,
                    )
                }
            }
            this.folders.changeCustom { mine ->
                putBack(mine, custom, OwnFolder::id, OwnFolder::parentId, OwnFolder::name, make = { own, id, parent -> own.copy(id = id, parentId = parent) }) { here, saved ->
                    here.copy(folders = (here.folders + saved.folders).distinct(), files = (here.files + saved.files).distinct())
                }
            }
            val folders = root.getJSONArray("folders"); require(folders.length() <= 100000)
            for(i in 0 until folders.length()) db.dao().createFolder(CustomFolderEntity(name(folders.getString(i))))
            val mappings = HashMap<String,String>(); val there = HashSet<String>()
            val collections = root.getJSONArray("collections")
            for(i in 0 until collections.length()) {
                val row = collections.getJSONObject(i)
                val saved = MatchFolderEntity(connectionKey=key,name=row.getString("name"),term=row.getString("term"),sourcePath=if(row.isNull("sourcePath"))null else row.getString("sourcePath"),includeSubfolders=row.getBoolean("recursive"))
                // Two of one name can be there (Phase 6C): the same one also looks for the same.
                val existing = dao.savedCollections(key).firstOrNull { it.copy(id=0,sharedId="") == saved.copy(sharedId="") }
                val id = existing?.id ?: dao.createMatch(saved)
                mappings[row.getLong("id").toString()] = id.toString()
                if (existing != null) there += id.toString()
            }
            var skipped = 0
            val assignments = root.getJSONArray("assignments")
            val filed = (0 until assignments.length()).map { assignments.getJSONObject(it) }.groupBy({ it.getString("group") },{ it.getString("path") })
            for((group,paths) in filed) {
                val here = paths.distinct().chunked(500).flatMap { db.dao().videosByPaths(it) }
                skipped += paths.size - here.size
                this.folders.file(here.filter { !foldersOnly || it.customGroup.isNullOrBlank() }.map { it.relativePath },group)
            }
            val hidden = root.getJSONArray("hidden")
            for(i in 0 until hidden.length()) {
                val row=hidden.getJSONObject(i); val kind=row.getString("kind")
                if(foldersOnly && kind != "MATCH") continue
                val target = if(kind=="MATCH") mappings[row.getString("target")] else row.getString("target")
                if(target != null && !(foldersOnly && target in there)) dao.hide(HiddenItem(key,kind,target,row.getString("label")))
            }
            if(foldersOnly) return@change skipped
            // Attached: a place the server has not taken yet is nowhere else, so it stays (Phase 4B).
            val progress = root.getJSONArray("progress")
            for(i in 0 until progress.length()) { val row=progress.getJSONObject(i)
                val here=dao.progress(key,row.getString("path"))
                if(here == null || !(here.saveUnsent || here.removalUnsent)) dao.putProgress(PlaybackStateEntity(key,row.getString("path"),row.getLong("position").coerceAtLeast(0),row.getLong("duration").coerceAtLeast(0),row.getBoolean("hidden"),row.getLong("updated")))
            }
            // The next sync sends what this brought; the newest place wins there, so an old backup only fills gaps.
            db.serverDao().forgetProgressCursor()
            skipped
        }
    }

    /**
     * The folders [mine] with those of [saved]: one of the same name in the same place gets what it lacks ([join]), any other
     * is made new ([make] gets its new id and the id of the folder around it), the outer ones first.
     */
    private fun <T> putBack(
        mine: List<T>, saved: List<T>, idOf: (T) -> String, parentOf: (T) -> String?, nameOf: (T) -> String,
        make: (T, String, String?) -> T, join: (T, T) -> T,
    ): List<T> {
        val result = mine.toMutableList()
        val ids = HashMap<String, String>() // a saved folder's id to the one it has here
        val used = HashSet<String>()
        val known = saved.mapTo(HashSet(), idOf)
        var waiting = saved.distinctBy(idOf)
        while (waiting.isNotEmpty()) {
            val (ready, later) = waiting.partition { folder -> parentOf(folder).let { it == null || it !in known || it in ids } }
            // Folders inside each other have no outer one: they come to the top.
            for (folder in ready.ifEmpty { waiting }) {
                val parent = ids[parentOf(folder)]
                val there = result.indexOfFirst { idOf(it) !in used && parentOf(it) == parent && nameOf(it).trim().equals(nameOf(folder).trim(), ignoreCase = true) }
                if (there >= 0) result[there] = join(result[there], folder) else result += make(folder, java.util.UUID.randomUUID().toString(), parent)
                val here = idOf(result[if (there >= 0) there else result.lastIndex])
                used += here
                ids[idOf(folder)] = here
            }
            waiting = if (ready.isEmpty()) emptyList() else later
        }
        return result
    }
}
