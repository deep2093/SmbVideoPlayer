package com.deepak.videolibrary.downloads

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** One file to copy from the server to this device. */
@Entity(tableName = "downloads", indices = [Index(value = ["status", "id"])])
data class DownloadItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Which saved server/library the file belongs to. */
    val libraryId: String,
    /** Path inside the share (forward slashes). */
    val sourcePath: String,
    val name: String,
    /** Sub-folder under Download/SkyWing on the device ("" for the top level). */
    val targetFolder: String,
    /** Size in bytes; 0 until known. */
    val size: Long = 0,
    val bytesDone: Long = 0,
    val status: String = QUEUED,
    /** Why it failed, or why it waits and doesn't go on by itself. */
    val error: String? = null,
    /** The device file being written (content:// address), once created. */
    val uri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val fraction: Float get() = if (size > 0) (bytesDone.toDouble() / size).toFloat().coerceIn(0f, 1f) else 0f
    val active: Boolean get() = status == QUEUED || status == RUNNING
    val finished: Boolean get() = status == DONE || status == FAILED || status == CANCELLED

    companion object {
        const val QUEUED = "QUEUED"
        const val RUNNING = "RUNNING"
        const val DONE = "DONE"
        const val FAILED = "FAILED"
        const val CANCELLED = "CANCELLED"
    }
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY id DESC LIMIT 500")
    fun observeRecent(): Flow<List<DownloadItem>>

    @Query("SELECT * FROM downloads WHERE libraryId = :libraryId AND sourcePath = :sourcePath AND targetFolder = :targetFolder AND status = 'DONE' AND uri IS NOT NULL ORDER BY id DESC LIMIT 1")
    suspend fun completedAt(libraryId: String, sourcePath: String, targetFolder: String): DownloadItem?

    /**
     * The path in the library of the file on this phone with the number [mediaId] (Phase 4B). The record's address and the
     * one in the phone's video list differ, the number is the same; [size] too, as Android may give a deleted file's number
     * to another one.
     */
    @Query("SELECT sourcePath FROM downloads WHERE libraryId = :libraryId AND uri LIKE '%/' || :mediaId AND size = :size AND status = 'DONE' ORDER BY id DESC LIMIT 1")
    suspend fun sourceOf(libraryId: String, mediaId: String, size: Long): String?

    @Insert
    suspend fun insertAll(items: List<DownloadItem>): List<Long>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: Long): DownloadItem?

    @Query("SELECT status FROM downloads WHERE id = :id")
    suspend fun status(id: Long): String?

    /** The next one that waits behind the entry [after]; 0 for the first of all. */
    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' AND libraryId = :libraryId AND id > :after ORDER BY id LIMIT 1")
    suspend fun nextQueued(libraryId: String, after: Long): DownloadItem?

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'QUEUED' AND libraryId = :libraryId")
    suspend fun queuedCount(libraryId: String): Int

    /** At the start of a run: what the last one left half done, and what waited with a reason. */
    @Query("UPDATE downloads SET status = 'QUEUED', error = NULL WHERE status IN ('QUEUED', 'RUNNING') AND libraryId = :libraryId")
    suspend fun requeueInterrupted(libraryId: String)

    /** At the end of a run that nothing follows by itself: why the files that wait don't go on, one it had just taken included. */
    @Query("UPDATE downloads SET status = 'QUEUED', error = :reason WHERE status IN ('QUEUED', 'RUNNING') AND libraryId = :libraryId")
    suspend fun stoppedBecause(libraryId: String, reason: String)

    /** How the copying of a file ended; 0 when it was cancelled or taken off the list meanwhile, and stays so (D-172). */
    @Query("UPDATE downloads SET status = :status, error = :error WHERE id = :id AND status = 'RUNNING'")
    suspend fun settle(id: Long, status: String, error: String?): Int

    /** Only moves to RUNNING if nobody cancelled it in the meantime. */
    @Query("UPDATE downloads SET status = 'RUNNING', error = NULL WHERE id = :id AND status = 'QUEUED'")
    suspend fun markRunning(id: Long): Int

    @Query("UPDATE downloads SET size = :size, uri = :uri WHERE id = :id")
    suspend fun setTarget(id: Long, size: Long, uri: String?)

    @Query("UPDATE downloads SET bytesDone = :bytes WHERE id = :id")
    suspend fun setProgress(id: Long, bytes: Long)

    @Query("UPDATE downloads SET status = 'CANCELLED', error = NULL WHERE id IN (:ids) AND status IN ('QUEUED', 'RUNNING')")
    suspend fun cancel(ids: List<Long>)

    @Query("UPDATE downloads SET status = 'CANCELLED', error = NULL WHERE status IN ('QUEUED', 'RUNNING')")
    suspend fun cancelAll()

    @Query("SELECT * FROM downloads WHERE status = 'CANCELLED' AND uri IS NOT NULL")
    suspend fun cancelledWithFiles(): List<DownloadItem>

    @Query("UPDATE downloads SET uri = NULL, bytesDone = 0 WHERE id = :id AND status = 'CANCELLED'")
    suspend fun forgetFile(id: Long)

    @Query("UPDATE downloads SET status = 'QUEUED', error = NULL, bytesDone = 0, uri = NULL WHERE id = :id AND status IN ('FAILED', 'CANCELLED')")
    suspend fun retry(id: Long): Int

    @Query("DELETE FROM downloads WHERE id = :id AND status IN ('DONE', 'FAILED', 'CANCELLED')")
    suspend fun remove(id: Long)

    /** Removes completed downloads from the list (the files stay on the device). Failed and cancelled ones stay. */
    @Query("DELETE FROM downloads WHERE status = 'DONE'")
    suspend fun clearCompleted()
}

// The schema is exported (app/schemas) so a future change can ship a tested migration instead of crashing on update.
@Database(entities = [DownloadItem::class], version = 1, exportSchema = true)
abstract class DownloadDatabase : RoomDatabase() {
    abstract fun dao(): DownloadDao
}

/** The download queue is shared by all saved servers, so it lives in one small database of its own. */
object DownloadStore {
    @Volatile private var instance: DownloadDatabase? = null

    fun dao(context: Context): DownloadDao {
        instance?.let { return it.dao() }
        synchronized(this) {
            val db = instance ?: Room.databaseBuilder(context.applicationContext, DownloadDatabase::class.java, "downloads.db").build().also { instance = it }
            return db.dao()
        }
    }
}
