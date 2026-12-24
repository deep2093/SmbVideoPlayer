package com.deepak.videolibrary.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** The one person whose folders these are, until there are profiles (D-208). */
const val ME = "me"

/** How many drive folders and single videos a person can put into one folder, and what one query reads. */
const val MAX_FOLDERS = 100
const val MAX_FILES = 500

/** A Virtual folder, or a Custom folder filled by hand (D-203). */
@Entity(
    tableName = "user_folders",
    indices = [Index(value = ["person", "kind", "id"], unique = true), Index(value = ["person", "sharedId"], unique = true)],
)
data class UserFolderEntity(
    /** In the order they were made. */
    @PrimaryKey(autoGenerate = true) val place: Long = 0,
    val person: String,
    /** [VIRTUAL] or [CUSTOM]. */
    val kind: String,
    /** This device's own id: its covers, its order and the shape of its card go by it. */
    val id: String,
    /** The id all the person's devices have for it. */
    val sharedId: String,
    val parentSharedId: String?,
    val name: String,
    val grouped: Boolean,
)

/** One thing in a folder, a row each: a folder can hold thousands of films. */
@Entity(tableName = "user_folder_entries", indices = [Index(value = ["folder", "what", "value"], unique = true)])
data class UserFolderEntryEntity(
    /** In the order they were put in. */
    @PrimaryKey(autoGenerate = true) val place: Long = 0,
    /** Its folder's [UserFolderEntity.place]. */
    val folder: Long,
    /** [FOLDER], [FILE], [TITLE] or [OUT]. */
    val what: String,
    val value: String,
    val title: String? = null,
)

/** What the server has not been told yet, oldest first. */
@Entity(tableName = "shared_queue")
data class SharedQueueEntity(
    @PrimaryKey(autoGenerate = true) val number: Long = 0,
    val person: String,
    val edits: String,
)

/**
 * A film's name that waits. [fromServer]: the film isn't here yet, and [film] is its item id; a null [name] is "not filed
 * any more". Else the film was filed here and the server doesn't know it yet, and [film] is its path.
 */
@Entity(tableName = "waiting_filings", primaryKeys = ["person", "fromServer", "film"])
data class WaitingFilingEntity(
    val person: String,
    val fromServer: Boolean,
    val film: String,
    val name: String?,
    val at: Long,
)

/** The row is there once the lists came over from the preferences; [cursor] is how far this device has the server's. */
@Entity(tableName = "shared_state")
data class SharedStateEntity(@PrimaryKey val person: String, val cursor: String?)

/** A folder with everything in it. */
internal data class UserFolder(
    @Embedded val folder: UserFolderEntity,
    @Relation(parentColumn = "place", entityColumn = "folder") val entries: List<UserFolderEntryEntity>,
)

/** The kinds, in the kit's words. */
internal const val VIRTUAL = "virtual"
internal const val CUSTOM = "custom"

/** A Custom folder made of a rule; it lives in `match_folders`. */
internal const val MATCH = "match"

/** What an entry is: a drive folder, a single film, a renamed subfolder, one taken out. */
internal const val FOLDER = "folder"
internal const val FILE = "file"
internal const val TITLE = "title"
internal const val OUT = "out"

@Dao
internal abstract class UserFolderDao {
    @Transaction
    @Query("SELECT * FROM user_folders WHERE person=:person ORDER BY place")
    abstract suspend fun all(person: String): List<UserFolder>

    @Transaction
    @Query("SELECT * FROM user_folders WHERE person=:person ORDER BY place")
    abstract fun watch(person: String): Flow<List<UserFolder>>

    @Insert abstract suspend fun add(folder: UserFolderEntity): Long
    @Insert abstract suspend fun addEntries(entries: List<UserFolderEntryEntity>)
    @Update abstract suspend fun update(folder: UserFolderEntity)
    @Update abstract suspend fun updateEntries(entries: List<UserFolderEntryEntity>)
    @Delete abstract suspend fun removeEntries(entries: List<UserFolderEntryEntity>)

    /** The folder with everything in it. */
    @Transaction open suspend fun remove(folder: UserFolder) {
        removeEntriesOf(folder.folder.place)
        removeFolder(folder.folder.place)
    }
    @Query("DELETE FROM user_folder_entries WHERE folder=:place") protected abstract suspend fun removeEntriesOf(place: Long)
    @Query("DELETE FROM user_folders WHERE place=:place") protected abstract suspend fun removeFolder(place: Long)

    @Query("SELECT * FROM shared_state WHERE person=:person")
    abstract suspend fun state(person: String): SharedStateEntity?
    @Insert abstract suspend fun putState(state: SharedStateEntity)
    @Query("UPDATE shared_state SET cursor=:cursor WHERE person=:person")
    abstract suspend fun setCursor(person: String, cursor: String?)

    @Query("SELECT number FROM shared_queue WHERE person=:person ORDER BY number")
    abstract suspend fun queue(person: String): List<Long>
    @Query("SELECT edits FROM shared_queue WHERE number=:number")
    abstract suspend fun queuedEdits(number: Long): String?
    @Query("SELECT COUNT(*) FROM shared_queue WHERE person=:person")
    abstract suspend fun queued(person: String): Int
    /** The number of the newest entry, and how many up to a number wait still. */
    @Query("SELECT MAX(number) FROM shared_queue WHERE person=:person")
    abstract suspend fun lastQueued(person: String): Long?
    @Query("SELECT COUNT(*) FROM shared_queue WHERE person=:person AND number<=:last")
    abstract suspend fun queuedUpTo(person: String, last: Long): Int
    @Insert abstract suspend fun enqueue(entry: SharedQueueEntity)
    @Query("UPDATE shared_queue SET edits=:edits WHERE number=:number")
    abstract suspend fun setQueued(number: Long, edits: String)
    @Query("DELETE FROM shared_queue WHERE number=:number")
    abstract suspend fun removeQueued(number: Long)

    @Query("SELECT * FROM waiting_filings WHERE person=:person ORDER BY at")
    abstract suspend fun waitingFilings(person: String): List<WaitingFilingEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putWaiting(filings: List<WaitingFilingEntity>)
    @Delete abstract suspend fun removeWaiting(filings: List<WaitingFilingEntity>)

    @Query("UPDATE videos SET customGroup=:name WHERE relativePath=:path")
    abstract suspend fun setFilmsName(path: String, name: String?)
    @Update abstract suspend fun updateMatch(folder: MatchFolderEntity)
    @Query("UPDATE match_folders SET sharedId=:sharedId WHERE id=:id")
    abstract suspend fun setMatchSharedId(id: Long, sharedId: String)
}
