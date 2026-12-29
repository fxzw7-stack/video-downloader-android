package com.learning.videodownloader

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Patterns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learning.videodownloader.ui.MainViewModel
import com.learning.videodownloader.ui.screens.DownloadScreen
import com.learning.videodownloader.ui.screens.HistoryScreen
import com.learning.videodownloader.ui.theme.VideoDownloaderTheme

class MainActivity : ComponentActivity() {

    private var pendingSharedUrl by mutableStateOf<String?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission result handled gracefully; downloads still run either way. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        handleShareIntent(intent)

        setContent {
            VideoDownloaderTheme {
                VideoDownloaderRoot(
                    sharedUrl = pendingSharedUrl,
                    onSharedUrlConsumed = { pendingSharedUrl = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.startsWith("text/") != true) return

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val matcher = Patterns.WEB_URL.matcher(sharedText)
        if (matcher.find()) {
            pendingSharedUrl = matcher.group()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoDownloaderRoot(
    sharedUrl: String? = null,
    onSharedUrlConsumed: () -> Unit = {},
    viewModel: MainViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val engineReady by viewModel.engineReady.collectAsState()
    val engineError by viewModel.engineError.collectAsState()
    val activeDownloads by viewModel.activeDownloads.collectAsState()
    val historyRecords by viewModel.historyRecords.collectAsState()
    val historySearchQuery by viewModel.historySearchQuery.collectAsState()
    val historyFilter by viewModel.historyFilter.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }

    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            selectedTab = 0
            viewModel.handleSharedUrl(sharedUrl)
            onSharedUrlConsumed()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(if (selectedTab == 0) "Video Downloader" else "Downloads")
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.updateYtDlp() },
                        enabled = engineReady && !uiState.isUpdatingEngine
                    ) {
                        if (uiState.isUpdatingEngine) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.SystemUpdateAlt,
                                contentDescription = "Update yt-dlp"
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.CloudDownload, contentDescription = null) },
                    label = { Text("Download") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (activeDownloads.isNotEmpty()) {
                                    Badge { Text("${activeDownloads.size}") }
                                }
                            }
                        ) {
                            Icon(Icons.Default.Folder, contentDescription = null)
                        }
                    },
                    label = { Text("History") }
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> DownloadScreen(
                state = uiState,
                engineReady = engineReady,
                engineError = engineError,
                activeDownloads = activeDownloads,
                onUrlChange = viewModel::onUrlChanged,
                onFetchInfo = viewModel::fetchVideoInfo,
                onQualitySelect = viewModel::onQualitySelected,
                onStartDownload = viewModel::startDownload,
                onCancelDownload = viewModel::cancelDownload,
                modifier = Modifier.padding(innerPadding)
            )

            1 -> HistoryScreen(
                activeDownloads = activeDownloads,
                records = historyRecords,
                searchQuery = historySearchQuery,
                selectedFilter = historyFilter,
                onSearchQueryChange = viewModel::onHistorySearchChanged,
                onFilterSelect = viewModel::onHistoryFilterSelected,
                onCancelDownload = viewModel::cancelDownload,
                onDeleteRecord = viewModel::deleteHistoryItem,
                onClearAll = viewModel::clearAllHistory,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}
