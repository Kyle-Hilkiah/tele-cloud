package com.telesync.wifi.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class Converters {
    @TypeConverter
    fun fromUploadStatus(value: UploadStatus): String = value.name

    @TypeConverter
    fun toUploadStatus(value: String): UploadStatus =
        runCatching { UploadStatus.valueOf(value) }.getOrDefault(UploadStatus.QUEUED)

    @TypeConverter
    fun fromUploadSource(value: UploadSource): String = value.name

    @TypeConverter
    fun toUploadSource(value: String): UploadSource =
        runCatching { UploadSource.valueOf(value) }.getOrDefault(UploadSource.AUTO_FOLDER)
}

@Database(
    entities = [UploadItemEntity::class, WatchedFolderEntity::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun uploadItemDao(): UploadItemDao
    abstract fun watchedFolderDao(): WatchedFolderDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * v1 -> v2:
         *  - adds attempts + hiddenFromHistory columns
         *  - switches fingerprints to "name|size|lastModified" so the same file added through two
         *    different folders (system picker vs. quick folder) is never uploaded twice
         *  - re-queues items that failed because of the old "Chat not found" bug
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE upload_items ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE upload_items ADD COLUMN hiddenFromHistory INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE OR IGNORE upload_items SET fingerprint = displayName || '|' || sizeBytes || '|' || lastModified")
                db.execSQL("UPDATE upload_items SET status = 'QUEUED', errorMessage = NULL, uploadedBytes = 0 WHERE status IN ('FAILED', 'UPLOADING')")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "telesync_wifi.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
