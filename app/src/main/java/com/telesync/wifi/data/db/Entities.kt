package com.telesync.wifi.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class UploadStatus {
    QUEUED,
    UPLOADING,
    COMPLETED,
    FAILED,
    PAUSED_WRONG_WIFI,
    /** User chose not to back up this file. Kept so folder scans never re-queue it. */
    SKIPPED
}

enum class UploadSource {
    AUTO_FOLDER,
    MANUAL
}

@Entity(
    tableName = "upload_items",
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["status"])
    ]
)
data class UploadItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModified: Long,
    /** Deduplication key: "$displayName|$sizeBytes|$lastModified" (same file is never uploaded twice). */
    val fingerprint: String,
    val source: UploadSource,
    val folderName: String? = null,
    val status: UploadStatus = UploadStatus.QUEUED,
    val uploadedBytes: Long = 0L,
    val telegramMessageId: Long? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0,
    @ColumnInfo(defaultValue = "0") val hiddenFromHistory: Boolean = false
)

@Entity(
    tableName = "watched_folders",
    indices = [Index(value = ["treeUriString"], unique = true)]
)
data class WatchedFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val treeUriString: String,
    val displayName: String,
    val includeSubfolders: Boolean = true,
    val enabled: Boolean = true,
    val addedAt: Long = System.currentTimeMillis(),
    val lastScannedAt: Long? = null
)

/** Aggregated counters for the dashboard. */
data class QueueCounts(
    val pending: Int = 0,
    val uploading: Int = 0,
    val completed: Int = 0,
    val failed: Int = 0,
    val skipped: Int = 0,
    val pendingBytes: Long = 0L,
    val completedBytes: Long = 0L
)
