package com.deepak.videolibrary.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Which library of a share had its folders open last (Phase 6C). Another start folder or another user makes a new library
 * of the same share, and that one goes on with the folders of the last one. Until Phase 6C they were in one place for all
 * libraries of a share, the preferences, which stay as they were on the day of the update.
 */
class EarlierLibrary(context: Context, private val connectionKey: String, private val libraryId: String, private val database: (libraryId: String) -> File) {
    private val last = context.getSharedPreferences("folders_last_open", Context.MODE_PRIVATE)

    /** This library's folders are open now. */
    fun opened() {
        if (last.getString(connectionKey, null) != libraryId) last.edit().putString(connectionKey, libraryId).apply()
    }

    /** The folders of the library that had them open last, or null when there is none that has any of its own yet. */
    internal fun folders(person: String): List<UserFolder>? {
        val other = last.getString(connectionKey, null)?.takeIf { it != libraryId } ?: return null
        val file = database(other).takeIf { it.isFile } ?: return null
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db -> if (hasFolders(db, person)) read(db, person) else null }
    }

    private fun hasFolders(db: SQLiteDatabase, person: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE name='shared_state'", null).use { it.moveToFirst() } &&
            db.rawQuery("SELECT 1 FROM shared_state WHERE person=?", arrayOf(person)).use { it.moveToFirst() }

    private fun read(db: SQLiteDatabase, person: String): List<UserFolder> {
        val entries = db.rawQuery("SELECT folder, what, value, title FROM user_folder_entries ORDER BY place", null).use { row ->
            row.all { UserFolderEntryEntity(folder = getLong(0), what = getString(1), value = getString(2), title = getString(3)) }
        }.groupBy { it.folder }
        return db.rawQuery("SELECT place, kind, id, sharedId, parentSharedId, name, grouped FROM user_folders WHERE person=? ORDER BY place", arrayOf(person)).use { row ->
            row.all { UserFolderEntity(getLong(0), person, getString(1), getString(2), getString(3), getString(4), getString(5), getInt(6) != 0) }
        }.map { UserFolder(it, entries[it.place].orEmpty()) }
    }

    private fun <T> Cursor.all(read: Cursor.() -> T): List<T> = buildList { while (moveToNext()) add(read()) }
}
