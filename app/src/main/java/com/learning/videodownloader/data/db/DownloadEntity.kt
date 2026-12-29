package com.learning.videodownloader.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.learning.videodownloader.data.DownloadQuality
import com.learning.videodownloader.data.DownloadRecord
import com.learning.videodownloader.data.DownloadStatus

/**
 * Room Entity representing a row in the `downloads` SQLite table.
 *
 * Notice how Room keeps the database schema separate from the UI model
 * (`DownloadRecord`) via simple mapper functions below.
 */
@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey
    val id: String,
    val url: String,
    val title: String,
    val uploader: String,
    val thumbnailUrl: String?,
    val quality: DownloadQuality,
    val filePath: String?,
    val fileSizeBytes: Long,
    val status: DownloadStatus,
    val errorMessage: String?,
    val timestampMillis: Long
)

fun DownloadEntity.toRecord(): DownloadRecord = DownloadRecord(
    id = id,
    url = url,
    title = title,
    uploader = uploader,
    thumbnailUrl = thumbnailUrl,
    quality = quality,
    filePath = filePath,
    fileSizeBytes = fileSizeBytes,
    status = status,
    errorMessage = errorMessage,
    timestampMillis = timestampMillis
)

fun DownloadRecord.toEntity(): DownloadEntity = DownloadEntity(
    id = id,
    url = url,
    title = title,
    uploader = uploader,
    thumbnailUrl = thumbnailUrl,
    quality = quality,
    filePath = filePath,
    fileSizeBytes = fileSizeBytes,
    status = status,
    errorMessage = errorMessage,
    timestampMillis = timestampMillis
)
