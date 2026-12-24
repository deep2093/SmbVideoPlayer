package com.deepak.videolibrary.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The folder lists as the app kept them in its preferences until Phase 6C (D-203). They are only read, once, by
 * [FolderLists.takeOver], and stay as they were as a last way back. A list is null when there is one and it can't be
 * read: that is not an empty one.
 */
open class OldFolderLists(context: Context, private val connectionKey: String) {
    private val app = context.applicationContext
    private fun text(name: String): String? = app.getSharedPreferences(name, Context.MODE_PRIVATE).getString(connectionKey, null)

    open fun virtual(): List<VirtualSet>? = virtualOf(text("virtual_sets"))

    open fun custom(): List<OwnFolder>? {
        val grouping = app.getSharedPreferences("own_folder_grouping", Context.MODE_PRIVATE)
        return customOf(text("own_folders")) { grouping.getBoolean(it, true) }
    }

    companion object {
        internal fun virtualOf(text: String?): List<VirtualSet>? = entries(text)?.mapNotNull(::virtualSetOf)

        /** [grouped] is each folder's own switch, by its id. */
        internal fun customOf(text: String?, grouped: (String) -> Boolean): List<OwnFolder>? =
            entries(text)?.mapNotNull(::ownFolderOf)?.map { it.copy(grouped = grouped(it.id)) }

        private fun entries(text: String?): List<JSONObject>? {
            if (text.isNullOrBlank()) return emptyList()
            return try {
                JSONArray(text).let { array -> (0 until array.length()).mapNotNull(array::optJSONObject) }
            } catch (e: JSONException) {
                null
            }
        }
    }
}

/** One folder as text: the way the preferences had it. */
internal fun VirtualSet.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("folders", JSONArray(folders))
    .put("renames", JSONObject().apply { renames.forEach { (k, v) -> put(k, v) } })
    .put("hidden", JSONArray(hidden.toList()))
    .put("files", JSONArray(files))
    .put("parent", parentId ?: JSONObject.NULL)

/** The folder [toJson] wrote, or null without an id or a name. */
internal fun virtualSetOf(entry: JSONObject): VirtualSet? {
    val renames = LinkedHashMap<String, String>()
    entry.optJSONObject("renames")?.let { r -> r.keys().forEach { k -> r.optString(k).takeIf { it.isNotBlank() }?.let { renames[k] = it } } }
    return VirtualSet(
        entry.text("id") ?: return null,
        entry.text("name") ?: return null,
        entry.paths("folders"), renames, entry.paths("hidden").toSet(),
        entry.paths("files").filter { it.isNotEmpty() },
        entry.text("parent")?.takeIf { it != "null" },
    )
}

/** As [VirtualSet.toJson]. The switch [OwnFolder.grouped] was never in here. */
internal fun OwnFolder.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("folders", JSONArray(folders))
    .put("files", JSONArray(files))
    .put("parent", parentId ?: JSONObject.NULL)

internal fun ownFolderOf(entry: JSONObject): OwnFolder? {
    return OwnFolder(
        entry.text("id") ?: return null,
        entry.text("name") ?: return null,
        entry.paths("folders"),
        entry.paths("files").filter { it.isNotEmpty() },
        entry.text("parent")?.takeIf { it != "null" },
    )
}

private fun JSONObject.text(field: String): String? = optString(field).takeIf { it.isNotBlank() }

/** A drive folder may be "" (the whole share); a file never is. */
private fun JSONObject.paths(field: String): List<String> =
    optJSONArray(field)?.let { array -> (0 until array.length()).map { array.optString(it).trim('/') }.distinct() }.orEmpty()
