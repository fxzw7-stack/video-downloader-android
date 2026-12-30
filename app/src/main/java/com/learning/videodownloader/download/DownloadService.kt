package com.learning.videodownloader.download

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.learning.videodownloader.MainActivity
import com.learning.videodownloader.VideoDownloaderApp
import com.learning.videodownloader.data.ActiveDownload
import com.learning.videodownloader.data.DownloadQuality
import com.learning.videodownloader.data.DownloadRecord
import com.learning.videodownloader.data.DownloadStage
import com.learning.videodownloader.data.DownloadStatus
import com.learning.videodownloader.util.FileUtils
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Foreground Service responsible for running yt-dlp downloads in the background.
 *
 * Key Android concepts demonstrated here:
 * - Foreground Service with `dataSync` type (Android 14+ requirement)
 * - Live Notification progress bar + Cancel PendingIntent action
 * - Cancelling a native child process by processId in `YoutubeDL`
 * - Sharing live download state to Compose UI via `StateFlow`
 */
class DownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val notificationIds = ConcurrentHashMap<String, Int>()
    private var nextNotificationId = 1001

    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_DOWNLOAD -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Video"
                val uploader = intent.getStringExtra(EXTRA_UPLOADER) ?: ""
                val thumbnail = intent.getStringExtra(EXTRA_THUMBNAIL)
                val qualityName = intent.getStringExtra(EXTRA_QUALITY) ?: DownloadQuality.HD_720.name
                val quality = runCatching { DownloadQuality.valueOf(qualityName) }
                    .getOrDefault(DownloadQuality.HD_720)

                val downloadId = UUID.randomUUID().toString()
                val notifId = nextNotificationId++
                notificationIds[downloadId] = notifId

                val active = ActiveDownload(
                    id = downloadId,
                    url = url,
                    title = title,
                    quality = quality,
                    progressPercent = 0,
                    statusLine = "Starting download..."
                )
                _activeDownloads.update { it + active }

                // Must call startForeground quickly after startForegroundService()
                val initialNotification = buildProgressNotification(
                    downloadId = downloadId,
                    title = title,
                    statusText = "Starting download...",
                    progress = -1
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        notifId,
                        initialNotification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(notifId, initialNotification)
                }

                serviceScope.launch {
                    runDownload(downloadId, notifId, url, title, uploader, thumbnail, quality)
                }
            }

            ACTION_CANCEL_DOWNLOAD -> {
                val downloadId = intent.getStringExtra(EXTRA_DOWNLOAD_ID)
                if (downloadId != null) {
                    cancelDownload(downloadId)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun runDownload(
        downloadId: String,
        notifId: Int,
        url: String,
        title: String,
        uploader: String,
        thumbnail: String?,
        quality: DownloadQuality
    ) {
        val outputDir = FileUtils.getDownloadDirectory(this)
        val historyStore = VideoDownloaderApp.instance.historyStore

        // Capture the final file path printed by yt-dlp via `--print after_move:filepath`.
        // IMPORTANT: `--print` enables quiet mode in yt-dlp, which hides progress/ETA lines
        // unless `--progress` and `--newline` are explicitly enabled.
        val request = YoutubeDLRequest(url).apply {
            addOption("-o", "${outputDir.absolutePath}/%(title).80s [%(id)s].%(ext)s")
            addOption("--no-playlist")
            addOption("--restrict-filenames")
            addOption("--progress")
            addOption("--newline")
            addOption("--print", "after_move:filepath")
            addOption("-f", quality.toFormatSelector())

            if (quality.isAudioOnly) {
                addOption("-x")
                addOption("--audio-format", "mp3")
                addOption("--audio-quality", "0")
            } else {
                addOption("--merge-output-format", "mp4")
            }
        }

        try {
            val response = YoutubeDL.getInstance().execute(
                request = request,
                processId = downloadId
            ) { progress, etaInSeconds, line ->
                if (cancelledIds.contains(downloadId)) return@execute

                val parsedPercent = if (progress > 0f) progress else extractPercent(line)
                val stage = detectStage(line, parsedPercent, quality.isAudioOnly)
                val speed = extractSpeed(line)
                val percent = when (stage) {
                    DownloadStage.DOWNLOADING -> parsedPercent.toInt().coerceIn(0, 100)
                    else -> -1 // Indeterminate bar for preparing / merging / converting / saving
                }
                val parsedEta = if (etaInSeconds > 0L) etaInSeconds else extractEtaSeconds(line)
                val eta = if (stage == DownloadStage.DOWNLOADING && parsedEta > 0L) {
                    parsedEta
                } else {
                    -1L
                }

                val statusText = buildString {
                    when (stage) {
                        DownloadStage.DOWNLOADING -> {
                            append("Downloading $percent%")
                            if (speed != null) append(" • $speed")
                            if (eta > 0) append(" • ETA ${FileUtils.formatDuration(eta)}")
                        }
                        else -> append(stage.label)
                    }
                }

                updateActiveState(
                    downloadId = downloadId,
                    stage = stage,
                    progress = percent,
                    etaSeconds = eta,
                    speedText = speed,
                    statusText = statusText
                )
                notificationManager.notify(
                    notifId,
                    buildProgressNotification(downloadId, title, statusText, percent)
                )
            }

            if (cancelledIds.contains(downloadId)) {
                historyStore.addOrUpdate(
                    DownloadRecord(
                        id = downloadId,
                        url = url,
                        title = title,
                        uploader = uploader,
                        thumbnailUrl = thumbnail,
                        quality = quality,
                        status = DownloadStatus.CANCELLED
                    )
                )
                showFinishedNotification(notifId + 10000, title, "Download cancelled", isError = false)
                return
            }

            updateActiveState(
                downloadId = downloadId,
                stage = DownloadStage.FINALIZING,
                progress = -1,
                etaSeconds = -1L,
                speedText = null,
                statusText = DownloadStage.FINALIZING.label
            )

            // Last non-blank line from `--print after_move:filepath` is the saved file path
            val savedPath = response.out
                .lineSequence()
                .map { it.trim() }
                .lastOrNull { it.isNotEmpty() && File(it).exists() }

            val savedFile = savedPath?.let { File(it) }
            if (savedFile != null) {
                FileUtils.scanFile(this, savedFile)
            }

            historyStore.addOrUpdate(
                DownloadRecord(
                    id = downloadId,
                    url = url,
                    title = savedFile?.nameWithoutExtension ?: title,
                    uploader = uploader,
                    thumbnailUrl = thumbnail,
                    quality = quality,
                    filePath = savedFile?.absolutePath,
                    fileSizeBytes = savedFile?.length() ?: 0L,
                    status = DownloadStatus.COMPLETED
                )
            )
            showFinishedNotification(notifId + 10000, title, "Download completed", isError = false)
        } catch (e: Exception) {
            if (cancelledIds.contains(downloadId)) {
                historyStore.addOrUpdate(
                    DownloadRecord(
                        id = downloadId,
                        url = url,
                        title = title,
                        uploader = uploader,
                        thumbnailUrl = thumbnail,
                        quality = quality,
                        status = DownloadStatus.CANCELLED
                    )
                )
                return
            }
            Log.e(TAG, "Download failed for $url", e)
            val errMsg = e.localizedMessage ?: "Unknown download error"
            historyStore.addOrUpdate(
                DownloadRecord(
                    id = downloadId,
                    url = url,
                    title = title,
                    uploader = uploader,
                    thumbnailUrl = thumbnail,
                    quality = quality,
                    status = DownloadStatus.FAILED,
                    errorMessage = errMsg
                )
            )
            showFinishedNotification(notifId + 10000, title, "Download failed", isError = true)
        } finally {
            cancelledIds.remove(downloadId)
            notificationIds.remove(downloadId)
            _activeDownloads.update { list -> list.filterNot { it.id == downloadId } }
            notificationManager.cancel(notifId)

            if (_activeDownloads.value.isEmpty()) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun cancelDownload(downloadId: String) {
        cancelledIds.add(downloadId)
        try {
            YoutubeDL.getInstance().destroyProcessById(downloadId)
        } catch (e: Exception) {
            Log.w(TAG, "Could not destroy process $downloadId", e)
        }
        updateActiveState(
            downloadId = downloadId,
            stage = DownloadStage.FINALIZING,
            progress = -1,
            etaSeconds = -1L,
            speedText = null,
            statusText = "Cancelling..."
        )
    }

    private fun updateActiveState(
        downloadId: String,
        stage: DownloadStage,
        progress: Int,
        etaSeconds: Long,
        speedText: String?,
        statusText: String
    ) {
        _activeDownloads.update { list ->
            list.map { item ->
                if (item.id == downloadId) {
                    item.copy(
                        stage = stage,
                        progressPercent = progress,
                        etaSeconds = etaSeconds,
                        speedText = speedText,
                        statusLine = statusText
                    )
                } else item
            }
        }
    }

    private fun detectStage(line: String, progress: Float, isAudioOnly: Boolean): DownloadStage {
        val lower = line.lowercase()
        return when {
            lower.contains("[extractaudio]") -> DownloadStage.CONVERTING
            lower.contains("[merger]") || lower.contains("merging formats") ->
                if (isAudioOnly) DownloadStage.CONVERTING else DownloadStage.MERGING
            lower.contains("[ffmpeg]") ->
                if (isAudioOnly) DownloadStage.CONVERTING else DownloadStage.MERGING
            lower.contains("[movefiles]") || lower.contains("after_move") -> DownloadStage.FINALIZING
            progress > 0f || lower.contains("[download]") && lower.contains("%") ->
                DownloadStage.DOWNLOADING
            else -> DownloadStage.PREPARING
        }
    }

    private fun extractSpeed(line: String): String? {
        val match = SPEED_REGEX.find(line) ?: return null
        return match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    private fun extractPercent(line: String): Float {
        val match = PERCENT_REGEX.find(line) ?: return -1f
        return match.groupValues.getOrNull(1)?.toFloatOrNull() ?: -1f
    }

    private fun extractEtaSeconds(line: String): Long {
        val match = ETA_REGEX.find(line) ?: return -1L
        val raw = match.groupValues.getOrNull(1) ?: return -1L
        val parts = raw.split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> -1L
        }
    }

    private fun buildProgressNotification(
        downloadId: String,
        title: String,
        statusText: String,
        progress: Int
    ) = NotificationCompat.Builder(this, VideoDownloaderApp.DOWNLOAD_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(title)
        .setContentText(statusText)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openAppPendingIntent())
        .setProgress(100, progress.coerceAtLeast(0), progress < 0)
        .addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Cancel",
            cancelPendingIntent(downloadId)
        )
        .build()

    private fun showFinishedNotification(
        notifId: Int,
        title: String,
        message: String,
        isError: Boolean
    ) {
        val icon = if (isError) {
            android.R.drawable.stat_notify_error
        } else {
            android.R.drawable.stat_sys_download_done
        }
        val notification = NotificationCompat.Builder(this, VideoDownloaderApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent())
            .build()
        notificationManager.notify(notifId, notification)
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelPendingIntent(downloadId: String): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_CANCEL_DOWNLOAD
            putExtra(EXTRA_DOWNLOAD_ID, downloadId)
        }
        return PendingIntent.getService(
            this,
            downloadId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "DownloadService"
        private val SPEED_REGEX = Regex("""at\s+([0-9.]+\s*[KMG]?i?B/s)""", RegexOption.IGNORE_CASE)
        private val PERCENT_REGEX = Regex("""\[download]\s+([0-9]+(?:\.[0-9]+)?)%""", RegexOption.IGNORE_CASE)
        private val ETA_REGEX = Regex("""ETA\s+([0-9]+:[0-9]{2}(?::[0-9]{2})?)""", RegexOption.IGNORE_CASE)

        const val ACTION_START_DOWNLOAD = "com.learning.videodownloader.START_DOWNLOAD"
        const val ACTION_CANCEL_DOWNLOAD = "com.learning.videodownloader.CANCEL_DOWNLOAD"

        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_UPLOADER = "extra_uploader"
        private const val EXTRA_THUMBNAIL = "extra_thumbnail"
        private const val EXTRA_QUALITY = "extra_quality"
        private const val EXTRA_DOWNLOAD_ID = "extra_download_id"

        private val _activeDownloads = MutableStateFlow<List<ActiveDownload>>(emptyList())
        val activeDownloads: StateFlow<List<ActiveDownload>> = _activeDownloads.asStateFlow()

        fun startDownload(
            context: Context,
            url: String,
            title: String,
            uploader: String,
            thumbnailUrl: String?,
            quality: DownloadQuality
        ) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START_DOWNLOAD
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_UPLOADER, uploader)
                putExtra(EXTRA_THUMBNAIL, thumbnailUrl)
                putExtra(EXTRA_QUALITY, quality.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun requestCancel(context: Context, downloadId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_CANCEL_DOWNLOAD
                putExtra(EXTRA_DOWNLOAD_ID, downloadId)
            }
            context.startService(intent)
        }
    }
}
