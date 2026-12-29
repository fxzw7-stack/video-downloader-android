package com.learning.videodownloader.data

import kotlinx.serialization.Serializable

/**
 * Preset quality/format options shown to the user before downloading.
 * Each option maps cleanly to a yt-dlp `-f` format selector string.
 */
@Serializable
enum class DownloadQuality(
    val label: String,
    val badge: String,
    val isAudioOnly: Boolean = false
) {
    BEST("Best Video", "BEST"),
    FHD_1080("1080p Full HD", "1080p"),
    HD_720("720p HD", "720p"),
    SD_480("480p SD", "480p"),
    LOW_360("360p Data Saver", "360p"),
    AUDIO_MP3("Audio Only (MP3)", "MP3", isAudioOnly = true);

    /**
     * Converts this preset to a yt-dlp format expression.
     * For video, we prefer MP4+M4A streams so Android plays them reliably.
     */
    fun toFormatSelector(): String = when (this) {
        BEST -> "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best"
        FHD_1080 -> "bestvideo[height<=1080][ext=mp4]+bestaudio[ext=m4a]/best[height<=1080]/best"
        HD_720 -> "bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/best[height<=720]/best"
        SD_480 -> "bestvideo[height<=480][ext=mp4]+bestaudio[ext=m4a]/best[height<=480]/best"
        LOW_360 -> "bestvideo[height<=360][ext=mp4]+bestaudio[ext=m4a]/best[height<=360]/best"
        AUDIO_MP3 -> "bestaudio/best"
    }
}

/**
 * Metadata fetched from a URL before starting the actual download.
 */
data class VideoMetadata(
    val url: String,
    val title: String,
    val uploader: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?
)

/**
 * Lifecycle status of a download history item.
 */
@Serializable
enum class DownloadStatus {
    COMPLETED,
    FAILED,
    CANCELLED
}

/**
 * Persisted record of a finished/failed/cancelled download.
 */
@Serializable
data class DownloadRecord(
    val id: String,
    val url: String,
    val title: String,
    val uploader: String,
    val thumbnailUrl: String? = null,
    val quality: DownloadQuality,
    val filePath: String? = null,
    val fileSizeBytes: Long = 0L,
    val status: DownloadStatus,
    val errorMessage: String? = null,
    val timestampMillis: Long = System.currentTimeMillis()
)

/**
 * User-friendly stage of an active download lifecycle.
 */
enum class DownloadStage(val label: String) {
    FETCHING("Fetching video info..."),
    PREPARING("Preparing download..."),
    DOWNLOADING("Downloading"),
    MERGING("Merging video & audio..."),
    CONVERTING("Converting to MP3..."),
    FINALIZING("Saving file...")
}

/**
 * Live state for an in-progress download rendered in the UI.
 */
data class ActiveDownload(
    val id: String,
    val url: String,
    val title: String,
    val quality: DownloadQuality,
    val stage: DownloadStage = DownloadStage.PREPARING,
    val progressPercent: Int = -1, // 0..100, or -1 if indeterminate
    val etaSeconds: Long = -1L,
    val speedText: String? = null,
    val statusLine: String = "Preparing download..."
)
