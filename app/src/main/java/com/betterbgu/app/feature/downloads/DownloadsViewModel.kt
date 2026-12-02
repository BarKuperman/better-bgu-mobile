package com.betterbgu.app.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.download.MediaStoreExporter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DownloadsUiState(
    val activeQueue: List<DownloadEntity> = emptyList(),
    val completedByCourse: Map<String, List<DownloadEntity>> = emptyMap(),
    val totalOfflineBytes: Long = 0L,
    val snackbarMessage: String? = null,
    val meteredResumePromptKey: String? = null,
)

class DownloadsViewModel(
    private val downloadCoordinator: DownloadCoordinator,
    private val mediaStoreExporter: MediaStoreExporter,
) : ViewModel() {

    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val meteredResumePromptKey = MutableStateFlow<String?>(null)

    val uiState: StateFlow<DownloadsUiState> = combine(
        downloadCoordinator.observeActiveQueue(),
        downloadCoordinator.observeCompletedDownloads(),
        snackbarMessage,
        meteredResumePromptKey,
    ) { active, completed, snackbar, resumeKey ->
        val grouped = completed.groupBy { it.courseName.ifBlank { "Course #${it.courseId}" } }
        val totalBytes = completed.sumOf { it.totalBytes.coerceAtLeast(it.bytesDownloaded) }
        DownloadsUiState(
            activeQueue = active,
            completedByCourse = grouped,
            totalOfflineBytes = totalBytes,
            snackbarMessage = snackbar,
            meteredResumePromptKey = resumeKey,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DownloadsUiState(),
    )

    fun pause(downloadKey: String) {
        viewModelScope.launch {
            downloadCoordinator.pauseDownload(downloadKey)
        }
    }

    fun requestResumeOrRetry(downloadKey: String) {
        viewModelScope.launch {
            if (downloadCoordinator.shouldPromptForMeteredData()) {
                meteredResumePromptKey.value = downloadKey
            } else {
                downloadCoordinator.resumeDownload(downloadKey, allowMetered = true)
            }
        }
    }

    fun confirmMeteredResume(downloadNowAnyway: Boolean) {
        val key = meteredResumePromptKey.value ?: return
        meteredResumePromptKey.value = null
        viewModelScope.launch {
            downloadCoordinator.resumeDownload(key, allowMetered = downloadNowAnyway)
            if (!downloadNowAnyway) {
                snackbarMessage.value = "Queued — waiting for Wi-Fi"
            }
        }
    }

    fun dismissMeteredPrompt() {
        meteredResumePromptKey.value = null
    }

    fun cancel(downloadKey: String) {
        viewModelScope.launch {
            downloadCoordinator.cancelDownload(downloadKey)
            snackbarMessage.value = "Download canceled"
        }
    }

    fun deleteCompleted(downloadKey: String) {
        viewModelScope.launch {
            downloadCoordinator.deleteDownload(downloadKey)
            snackbarMessage.value = "Removed offline video"
        }
    }

    fun exportToMovies(download: DownloadEntity) {
        viewModelScope.launch {
            mediaStoreExporter.exportToPublicMovies(download).fold(
                onSuccess = { exported ->
                    snackbarMessage.value = "Exported to ${exported.displayPath}"
                },
                onFailure = { err ->
                    snackbarMessage.value = "Export failed: ${err.message}"
                },
            )
        }
    }

    fun consumeSnackbar() {
        snackbarMessage.value = null
    }

    class Factory(
        private val downloadCoordinator: DownloadCoordinator,
        private val mediaStoreExporter: MediaStoreExporter,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DownloadsViewModel(downloadCoordinator, mediaStoreExporter) as T
        }
    }
}
