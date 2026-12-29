package com.learning.videodownloader.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.learning.videodownloader.data.DownloadQuality
import com.learning.videodownloader.data.DownloadStatus

/**
 * Converts Kotlin enums to Strings (and back) so SQLite can store them cleanly.
 */
class DownloadTypeConverters {

    @TypeConverter
    fun fromQuality(value: DownloadQuality): String = value.name

    @TypeConverter
    fun toQuality(value: String): DownloadQuality =
        runCatching { DownloadQuality.valueOf(value) }.getOrDefault(DownloadQuality.HD_720)

    @TypeConverter
    fun fromStatus(value: DownloadStatus): String = value.name

    @TypeConverter
    fun toStatus(value: String): DownloadStatus =
        runCatching { DownloadStatus.valueOf(value) }.getOrDefault(DownloadStatus.FAILED)
}

/**
 * Singleton Room Database instance for the VideoDownloader app.
 */
@Database(
    entities = [DownloadEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(DownloadTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun downloadDao(): DownloadDao

    companion object {
        private const val DB_NAME = "video_downloader.db"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                ).build().also { INSTANCE = it }
            }
        }
    }
}
