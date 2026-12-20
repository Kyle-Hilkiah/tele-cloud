package com.telesync.wifi.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface UploadItemDao {
    // Filter the whole database before applying the display window.
    @Query("""
        SELECT * FROM upload_items
        WHERE status != 'SKIPPED' AND hiddenFromHistory = 0 AND (
            (:term != '' AND (instr(lower(displayName), lower(:term)) > 0
                OR instr(lower(folderName), lower(:term)) > 0))
            OR (:term = '' AND (
                (:tab = 0 AND status IN ('UPLOADING','QUEUED','PAUSED_WRONG_WIFI'))
                OR (:tab = 1 AND status = 'COMPLETED')
                OR (:tab = 2 AND status = 'FAILED')
            ))
        )
        ORDER BY CASE status WHEN 'UPLOADING' THEN 0 WHEN 'COMPLETED' THEN 2 ELSE 1 END,
            CASE WHEN status != 'COMPLETED' AND source = 'MANUAL' THEN 0 ELSE 1 END,
            COALESCE(completedAt, lastModified) DESC, id DESC LIMIT :limit
    """)
    fun browse(tab: Int, term: String, limit: Int): Flow<List<UploadItemEntity>>

    // ---------- Observed lists (limited so 10k+ item queues stay fast) ----------

    @Query(
        """
        SELECT * FROM upload_items
        WHERE status IN ('UPLOADING', 'QUEUED', 'PAUSED_WRONG_WIFI')
        ORDER BY CASE status WHEN 'UPLOADING' THEN 0 ELSE 1 END,
                 CASE source WHEN 'MANUAL' THEN 0 ELSE 1 END,
                 lastModified DESC, id DESC
        LIMIT 300
        """
    )
    fun observePending(): Flow<List<UploadItemEntity>>

    @Query(
        """
        SELECT * FROM upload_items
        WHERE status = 'COMPLETED' AND hiddenFromHistory = 0
        ORDER BY completedAt DESC, id DESC
        LIMIT 300
        """
    )
    fun observeCompleted(): Flow<List<UploadItemEntity>>

    @Query(
        """
        SELECT * FROM upload_items
        WHERE status = 'FAILED'
        ORDER BY lastModified DESC, id DESC
        LIMIT 300
        """
    )
    fun observeFailed(): Flow<List<UploadItemEntity>>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN status IN ('QUEUED', 'PAUSED_WRONG_WIFI') THEN 1 ELSE 0 END), 0) AS pending,
            COALESCE(SUM(CASE WHEN status = 'UPLOADING' THEN 1 ELSE 0 END), 0) AS uploading,
            COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END), 0) AS completed,
            COALESCE(SUM(CASE WHEN status = 'FAILED' THEN 1 ELSE 0 END), 0) AS failed,
            COALESCE(SUM(CASE WHEN status = 'SKIPPED' THEN 1 ELSE 0 END), 0) AS skipped,
            COALESCE(SUM(CASE WHEN status IN ('QUEUED', 'PAUSED_WRONG_WIFI', 'UPLOADING') THEN sizeBytes ELSE 0 END), 0) AS pendingBytes,
            COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN sizeBytes ELSE 0 END), 0) AS completedBytes
        FROM upload_items
        """
    )
    fun observeCounts(): Flow<QueueCounts>

    // ---------- Sync engine ----------

    /** Newest files first (like Google Photos), manual picks before folder files. */
    @Query(
        """
        SELECT id FROM upload_items
        WHERE status IN ('QUEUED', 'PAUSED_WRONG_WIFI')
        ORDER BY CASE source WHEN 'MANUAL' THEN 0 ELSE 1 END, lastModified DESC, id DESC
        """
    )
    suspend fun getPendingIds(): List<Long>

    @Query("SELECT * FROM upload_items WHERE id = :id")
    suspend fun getById(id: Long): UploadItemEntity?

    @Query("SELECT fingerprint FROM upload_items")
    suspend fun getAllFingerprints(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(item: UploadItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<UploadItemEntity>): List<Long>

    @Query("UPDATE upload_items SET status = 'UPLOADING', uploadedBytes = 0, errorMessage = NULL, attempts = attempts + 1 WHERE id = :id")
    suspend fun markUploading(id: Long)

    @Query("UPDATE upload_items SET uploadedBytes = :uploadedBytes WHERE id = :id AND status = 'UPLOADING'")
    suspend fun updateUploadedBytes(id: Long, uploadedBytes: Long)

    @Query("UPDATE upload_items SET status = 'COMPLETED', uploadedBytes = sizeBytes, telegramMessageId = :messageId, errorMessage = NULL, completedAt = :completedAt WHERE id = :id")
    suspend fun markCompleted(id: Long, messageId: Long, completedAt: Long = System.currentTimeMillis())

    @Query("UPDATE upload_items SET status = 'FAILED', uploadedBytes = 0, errorMessage = :errorMessage WHERE id = :id")
    suspend fun markFailed(id: Long, errorMessage: String)

    /** Put back in the queue without counting the attempt (the failure was not this file's fault). */
    @Query("UPDATE upload_items SET status = 'QUEUED', uploadedBytes = 0, errorMessage = :note, attempts = MAX(attempts - 1, 0) WHERE id = :id")
    suspend fun markQueued(id: Long, note: String?)

    @Query("UPDATE upload_items SET status = 'PAUSED_WRONG_WIFI', uploadedBytes = 0, errorMessage = :note, attempts = MAX(attempts - 1, 0) WHERE id = :id")
    suspend fun markPaused(id: Long, note: String?)

    @Query("UPDATE upload_items SET status = 'QUEUED', uploadedBytes = 0 WHERE status = 'UPLOADING'")
    suspend fun resetStuckUploads()

    @Query("UPDATE upload_items SET status = 'QUEUED', errorMessage = NULL, attempts = 0 WHERE status IN ('FAILED', 'PAUSED_WRONG_WIFI')")
    suspend fun requeueAllFailed()

    @Query("UPDATE upload_items SET status = 'QUEUED', errorMessage = NULL WHERE status = 'FAILED' AND attempts < :maxAttempts")
    suspend fun requeueRetryableFailed(maxAttempts: Int)

    // ---------- User actions ----------

    @Query("UPDATE upload_items SET status = 'SKIPPED', hiddenFromHistory = 1, uploadedBytes = 0 WHERE id = :id AND status != 'COMPLETED'")
    suspend fun skipItem(id: Long)

    @Query("UPDATE upload_items SET status = 'SKIPPED', hiddenFromHistory = 1, uploadedBytes = 0 WHERE id IN (:ids) AND status != 'COMPLETED'")
    suspend fun skipItems(ids: List<Long>): Int

    @Query("UPDATE upload_items SET status = 'QUEUED', hiddenFromHistory = 0, errorMessage = NULL, attempts = 0, source = 'MANUAL' WHERE id IN (:ids) AND status != 'COMPLETED'")
    suspend fun prioritizeItems(ids: List<Long>): Int

    @Query("UPDATE upload_items SET status = 'SKIPPED', hiddenFromHistory = 1, uploadedBytes = 0 WHERE status IN ('QUEUED', 'PAUSED_WRONG_WIFI', 'FAILED')")
    suspend fun skipAllPending(): Int

    @Query("UPDATE upload_items SET status = 'QUEUED', hiddenFromHistory = 0, errorMessage = NULL, attempts = 0 WHERE status = 'SKIPPED'")
    suspend fun restoreSkipped(): Int

    /** Hides uploaded items from the list but keeps them so they are never uploaded again. */
    @Query("UPDATE upload_items SET hiddenFromHistory = 1 WHERE status = 'COMPLETED'")
    suspend fun hideCompleted()
}

@Dao
interface WatchedFolderDao {
    @Query("SELECT * FROM watched_folders ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<WatchedFolderEntity>>

    @Query("SELECT * FROM watched_folders WHERE enabled = 1")
    suspend fun getEnabledFolders(): List<WatchedFolderEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(folder: WatchedFolderEntity): Long

    @Query("UPDATE watched_folders SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE watched_folders SET enabled = :enabled WHERE id IN (:ids)")
    suspend fun setEnabledForIds(ids: List<Long>, enabled: Boolean)

    @Query("UPDATE watched_folders SET includeSubfolders = :includeSubfolders WHERE id = :id")
    suspend fun setIncludeSubfolders(id: Long, includeSubfolders: Boolean)

    @Query("UPDATE watched_folders SET lastScannedAt = :timestamp WHERE id = :id")
    suspend fun updateLastScanned(id: Long, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM watched_folders WHERE id = :id")
    suspend fun deleteById(id: Long)
}
