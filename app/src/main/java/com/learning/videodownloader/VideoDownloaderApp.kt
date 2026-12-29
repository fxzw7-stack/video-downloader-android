package com.learning.videodownloader

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import com.learning.videodownloader.data.HistoryStore
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Custom Application class initialized before any Activity or Service.
 *
 * Here we:
 * 1. Create the NotificationChannel (required on Android 8.0 / API 26+).
 * 2. Initialize yt-dlp (YoutubeDL) and FFmpeg binaries on a background thread.
 * 3. Initialize our simple JSON-backed download history store.
 */
class VideoDownloaderApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var historyStore: HistoryStore
        private set

    private val _engineReady = MutableStateFlow(false)
    val engineReady: StateFlow<Boolean> = _engineReady.asStateFlow()

    private val _engineError = MutableStateFlow<String?>(null)
    val engineError: StateFlow<String?> = _engineError.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        instance = this
        historyStore = HistoryStore(this)
        createNotificationChannel()
        initDownloadEngine()
    }

    private fun initDownloadEngine() {
        appScope.launch {
            try {
                YoutubeDL.getInstance().init(this@VideoDownloaderApp)
                FFmpeg.getInstance().init(this@VideoDownloaderApp)
                _engineReady.value = true
                _engineError.value = null
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize yt-dlp / FFmpeg", e)
                _engineError.value = e.localizedMessage ?: "Failed to initialize download engine"
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                DOWNLOAD_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW // Low importance avoids repeated sound on progress updates
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "VideoDownloaderApp"
        const val DOWNLOAD_CHANNEL_ID = "video_download_channel"

        lateinit var instance: VideoDownloaderApp
            private set
    }
}
