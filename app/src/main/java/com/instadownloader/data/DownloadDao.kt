package com.instadownloader.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC, id DESC")
    abstract fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE shortcode = :shortcode")
    abstract suspend fun findByShortcode(shortcode: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insert(entity: DownloadEntity): Long

    @Update
    abstract suspend fun update(entity: DownloadEntity)

    /**
     * Inserts a QUEUED row, or resets the existing row of the same post to QUEUED (keeping its id, owner and
     * thumbnail). Its creation time is refreshed so it moves to the top of the history.
     */
    @Transaction
    open suspend fun upsertQueued(shortcode: String, sourceUrl: String, now: Long): Long {
        val existing = findByShortcode(shortcode)
        if (existing == null) {
            return insert(
                DownloadEntity(
                    shortcode = shortcode,
                    sourceUrl = sourceUrl,
                    status = DownloadStatus.QUEUED,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
        update(
            existing.copy(
                sourceUrl = sourceUrl,
                status = DownloadStatus.QUEUED,
                progress = null,
                errorType = null,
                fileUri = null,
                fileName = null,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return existing.id
    }

    @Query("UPDATE downloads SET status = :status, updatedAt = :now WHERE shortcode = :shortcode")
    abstract suspend fun updateStatus(shortcode: String, status: DownloadStatus, now: Long)

    @Query("UPDATE downloads SET progress = :progress, updatedAt = :now WHERE shortcode = :shortcode")
    abstract suspend fun updateProgress(shortcode: String, progress: Int?, now: Long)

    @Query(
        "UPDATE downloads SET owner = :owner, thumbnailUrl = :thumbnailUrl, updatedAt = :now " +
            "WHERE shortcode = :shortcode",
    )
    abstract suspend fun updateVideoInfo(shortcode: String, owner: String?, thumbnailUrl: String?, now: Long)

    @Query(
        "UPDATE downloads SET status = 'DONE', progress = 100, errorType = NULL, fileUri = :fileUri, " +
            "fileName = :fileName, updatedAt = :now WHERE shortcode = :shortcode",
    )
    abstract suspend fun markDone(shortcode: String, fileUri: String, fileName: String, now: Long)

    @Query(
        "UPDATE downloads SET status = 'FAILED', errorType = :errorType, progress = NULL, updatedAt = :now " +
            "WHERE shortcode = :shortcode",
    )
    abstract suspend fun markFailed(shortcode: String, errorType: ErrorType, now: Long)

    @Query("DELETE FROM downloads WHERE shortcode = :shortcode")
    abstract suspend fun delete(shortcode: String)
}
