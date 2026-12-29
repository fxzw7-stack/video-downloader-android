package com.learning.videodownloader.ui

import android.app.Application
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.learning.videodownloader.VideoDownloaderApp
import com.learning.videodownloader.data.ActiveDownload
import com.learning.videodownloader.data.DownloadQuality
import com.learning.videodownloader.data.DownloadRecord
import com.learning.videodownloader.data.HistoryFilter
import com.learning.videodownloader.data.VideoMetadata
import com.learning.videodownloader.download.DownloadService
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * UI state holder for the Download screen.
 */
data class DownloadScreenState(
    val urlInput: String = "",
    val isFetchingInfo: Boolean = false,
    val metadata: VideoMetadata? = null,
    val selectedQuality: DownloadQuality = DownloadQuality.HD_720,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val isUpdatingEngine: Boolean = false
)

/**
 * MVVM ViewModel connecting Jetpack Compose UI to yt-dlp, DownloadService, and HistoryStore.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VideoDownloaderApp
    private val historyStore = app.historyStore

    val engineReady: StateFlow<Boolean> = app.engineReady
    val engineError: StateFlow<String?> = app.engineError
    val activeDownloads: StateFlow<List<ActiveDownload>> = DownloadService.activeDownloads

    private val _historySearchQuery = MutableStateFlow("")
    val historySearchQuery: StateFlow<String> = _historySearchQuery.asStateFlow()

    private val _historyFilter = MutableStateFlow(HistoryFilter.ALL)
    val historyFilter: StateFlow<HistoryFilter> = _historyFilter.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val historyRecords: StateFlow<List<DownloadRecord>> = combine(
        _historySearchQuery,
        _historyFilter
    ) { query, filter -> query to filter }
        .flatMapLatest { (query, filter) ->
            historyStore.observeFiltered(query, filter)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun onHistorySearchChanged(query: String) {
        _historySearchQuery.value = query
    }

    fun onHistoryFilterSelected(filter: HistoryFilter) {
        _historyFilter.value = filter
    }

    private val _uiState = MutableStateFlow(DownloadScreenState())
    val uiState: StateFlow<DownloadScreenState> = _uiState.asStateFlow()

    // Holds a shared URL when the app cold-starts before yt-dlp finishes initializing
    private var pendingAutoFetchUrl: String? = null

    init {
        viewModelScope.launch {
            engineReady.collect { ready ->
                if (ready) {
                    val queuedUrl = pendingAutoFetchUrl
                    if (queuedUrl != null && _uiState.value.urlInput == queuedUrl) {
                        pendingAutoFetchUrl = null
                        fetchVideoInfo()
                    }
                }
            }
        }
    }

    /**
     * Called when a URL arrives via Android's Share Sheet (ACTION_SEND).
     */
    fun handleSharedUrl(url: String) {
        val cleaned = url.trim()
        if (cleaned.isEmpty()) return
        _uiState.update {
            it.copy(
                urlInput = cleaned,
                metadata = null,
                errorMessage = null,
                statusMessage = "Link received from Share Sheet"
            )
        }
        if (engineReady.value) {
            pendingAutoFetchUrl = null
            fetchVideoInfo()
        } else {
            pendingAutoFetchUrl = cleaned
        }
    }

    fun onUrlChanged(newUrl: String) {
        pendingAutoFetchUrl = null
        _uiState.update {
            it.copy(
                urlInput = newUrl,
                errorMessage = null,
                statusMessage = null
            )
        }
    }

    fun onQualitySelected(quality: DownloadQuality) {
        _uiState.update { it.copy(selectedQuality = quality) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun clearFetchedInfo() {
        _uiState.update { it.copy(metadata = null, errorMessage = null) }
    }

    /**
     * Fetches title, uploader, duration, and thumbnail using `YoutubeDL.getInfo(url)`.
     */
    fun fetchVideoInfo() {
        val rawUrl = _uiState.value.urlInput.trim()
        if (rawUrl.isEmpty() || !Patterns.WEB_URL.matcher(rawUrl).matches()) {
            _uiState.update { it.copy(errorMessage = "Please enter a valid video URL.") }
            return
        }
        if (!engineReady.value) {
            _uiState.update { it.copy(errorMessage = "Download engine is still initializing...") }
            return
        }

        _uiState.update {
            it.copy(
                isFetchingInfo = true,
                metadata = null,
                errorMessage = null,
                statusMessage = null
            )
        }

        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().getInfo(rawUrl)
                }
                val metadata = VideoMetadata(
                    url = rawUrl,
                    title = info.title ?: "Untitled Video",
                    uploader = info.uploader ?: info.extractor ?: "Unknown source",
                    durationSeconds = info.duration.toLong(),
                    thumbnailUrl = info.thumbnail
                )
                _uiState.update {
                    it.copy(isFetchingInfo = false, metadata = metadata)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isFetchingInfo = false,
                        errorMessage = e.localizedMessage
                            ?: "Could not fetch video info. Check the link and try again."
                    )
                }
            }
        }
    }

    /**
     * One-click Download flow:
     * 1. If metadata for this URL isn't loaded yet, fetch it first so the Preview Card appears.
     * 2. Immediately launch DownloadService so stage-aware progress + ETA appear inside the Preview Card.
     */
    fun startDownload() {
        val state = _uiState.value
        val targetUrl = state.urlInput.trim()
        if (targetUrl.isEmpty() || !Patterns.WEB_URL.matcher(targetUrl).matches()) {
            _uiState.update { it.copy(errorMessage = "Please enter a valid video URL.") }
            return
        }
        if (!engineReady.value) {
            _uiState.update { it.copy(errorMessage = "Download engine is still initializing...") }
            return
        }
        if (state.isFetchingInfo) return

        val existingMeta = state.metadata?.takeIf { it.url == targetUrl }
        if (existingMeta != null) {
            launchDownloadService(existingMeta, state.selectedQuality)
            return
        }

        _uiState.update {
            it.copy(
                isFetchingInfo = true,
                metadata = null,
                errorMessage = null,
                statusMessage = null
            )
        }

        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().getInfo(targetUrl)
                }
                val metadata = VideoMetadata(
                    url = targetUrl,
                    title = info.title ?: "Untitled Video",
                    uploader = info.uploader ?: info.extractor ?: "Unknown source",
                    durationSeconds = info.duration.toLong(),
                    thumbnailUrl = info.thumbnail
                )
                _uiState.update {
                    it.copy(isFetchingInfo = false, metadata = metadata)
                }
                launchDownloadService(metadata, _uiState.value.selectedQuality)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isFetchingInfo = false,
                        errorMessage = e.localizedMessage
                            ?: "Could not fetch video info. Check the link and try again."
                    )
                }
            }
        }
    }

    private fun launchDownloadService(metadata: VideoMetadata, quality: DownloadQuality) {
        DownloadService.startDownload(
            context = getApplication(),
            url = metadata.url,
            title = metadata.title,
            uploader = metadata.uploader,
            thumbnailUrl = metadata.thumbnailUrl,
            quality = quality
        )

        _uiState.update {
            it.copy(
                statusMessage = null,
                errorMessage = null
            )
        }
    }

    fun cancelDownload(downloadId: String) {
        DownloadService.requestCancel(getApplication(), downloadId)
    }

    /**
     * Updates the embedded yt-dlp Python script to the latest stable version.
     */
    fun updateYtDlp() {
        if (!engineReady.value || _uiState.value.isUpdatingEngine) return
        _uiState.update {
            it.copy(isUpdatingEngine = true, errorMessage = null, statusMessage = "Updating yt-dlp...")
        }
        viewModelScope.launch {
            try {
                val status = withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().updateYoutubeDL(
                        getApplication(),
                        YoutubeDL.UpdateChannel.STABLE
                    )
                }
                _uiState.update {
                    it.copy(
                        isUpdatingEngine = false,
                        statusMessage = "yt-dlp update status: ${status?.name ?: "UP_TO_DATE"}"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isUpdatingEngine = false,
                        errorMessage = "yt-dlp update failed: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    fun deleteHistoryItem(record: DownloadRecord, deleteFileFromDisk: Boolean) {
        if (deleteFileFromDisk && record.filePath != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    val file = File(record.filePath)
                    if (file.exists()) file.delete()
                }
            }
        }
        historyStore.remove(record.id)
    }

    fun clearAllHistory() {
        historyStore.clearAll()
    }
}
