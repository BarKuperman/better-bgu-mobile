package com.betterbgu.app.feature.downloads

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.download.MediaStoreExporter
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.files.CourseFileManager
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DownloadsSectionTab {
    VIDEOS,
    FILES,
}

data class DownloadsUiState(
    val isInitialLoading: Boolean = true,
    val selectedTab: DownloadsSectionTab = DownloadsSectionTab.VIDEOS,
    val activeQueue: List<DownloadEntity> = emptyList(),
    val completedByCourse: Map<String, List<DownloadEntity>> = emptyMap(),
    val offlineFilesByCourse: Map<String, List<CourseFileEntity>> = emptyMap(),
    val totalVideoOfflineBytes: Long = 0L,
    val totalFileOfflineBytes: Long = 0L,
    val totalOfflineBytes: Long = 0L,
    val offlineFileCount: Int = 0,
    val activeFileSheet: CourseFileEntity? = null,
    val snackbarMessage: String? = null,
    val meteredResumePromptKey: String? = null,
)

class DownloadsViewModel(
    private val downloadCoordinator: DownloadCoordinator,
    private val mediaStoreExporter: MediaStoreExporter,
    private val repository: MoodleRepository,
    private val courseFileManager: CourseFileManager,
) : ViewModel() {

    private val selectedTab = MutableStateFlow(DownloadsSectionTab.VIDEOS)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val meteredResumePromptKey = MutableStateFlow<String?>(null)
    private val activeFileSheetId = MutableStateFlow<String?>(null)

    private val videoFlows = combine(
        downloadCoordinator.observeActiveQueue(),
        downloadCoordinator.observeCompletedDownloads(),
    ) { active, completed -> active to completed }

    private val uiInteraction = combine(
        selectedTab,
        snackbarMessage,
        meteredResumePromptKey,
        activeFileSheetId,
    ) { tab, snackbar, resumeKey, sheetId ->
        Quad(tab, snackbar, resumeKey, sheetId)
    }

    val uiState: StateFlow<DownloadsUiState> = combine(
        videoFlows,
        repository.observeDownloadedCourseFiles(),
        uiInteraction,
    ) { (active, completed), offlineFiles, (tab, snackbar, resumeKey, sheetId) ->
        val groupedVideos = completed.groupBy { it.courseName.ifBlank { "Course #${it.courseId}" } }
        val groupedFiles = offlineFiles.groupBy { it.courseName.ifBlank { "Course #${it.courseId}" } }
        val videoBytes = completed.sumOf { it.totalBytes.coerceAtLeast(it.bytesDownloaded) }
        val fileBytes = offlineFiles.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
        val sheetEntity = sheetId?.let { id -> offlineFiles.firstOrNull { it.id == id } }

        DownloadsUiState(
            isInitialLoading = false,
            selectedTab = tab,
            activeQueue = active,
            completedByCourse = groupedVideos,
            offlineFilesByCourse = groupedFiles,
            totalVideoOfflineBytes = videoBytes,
            totalFileOfflineBytes = fileBytes,
            totalOfflineBytes = videoBytes + fileBytes,
            offlineFileCount = offlineFiles.size,
            activeFileSheet = sheetEntity,
            snackbarMessage = snackbar,
            meteredResumePromptKey = resumeKey,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DownloadsUiState(),
    )

    fun selectTab(tab: DownloadsSectionTab) {
        selectedTab.value = tab
    }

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
                    snackbarMessage.value = AppErrorMapper.message(
                        throwable = err,
                        fallback = "Could not export video.",
                        source = ErrorSource.FILE,
                    )
                },
            )
        }
    }

    fun openFileSheet(fileId: String) {
        activeFileSheetId.value = fileId
    }

    fun dismissFileSheet() {
        activeFileSheetId.value = null
    }

    fun openOfflineFile(activityContext: Context, file: CourseFileEntity) {
        activeFileSheetId.value = null
        viewModelScope.launch {
            courseFileManager.openLocalFile(activityContext, file).onFailure { err ->
                snackbarMessage.value = AppErrorMapper.message(
                    throwable = err,
                    fallback = "Could not open file.",
                    source = ErrorSource.FILE,
                )
            }
        }
    }

    fun shareOfflineFile(activityContext: Context, file: CourseFileEntity) {
        activeFileSheetId.value = null
        viewModelScope.launch {
            courseFileManager.shareLocalFile(activityContext, file).onFailure { err ->
                snackbarMessage.value = AppErrorMapper.message(
                    throwable = err,
                    fallback = "Could not share file.",
                    source = ErrorSource.FILE,
                )
            }
        }
    }

    fun exportOfflineFileToDownloads(file: CourseFileEntity) {
        activeFileSheetId.value = null
        viewModelScope.launch {
            courseFileManager.exportToDownloads(file).fold(
                onSuccess = { exported -> snackbarMessage.value = "Saved to ${exported.displayPath}" },
                onFailure = { err ->
                    snackbarMessage.value = AppErrorMapper.message(
                        throwable = err,
                        fallback = "Could not save file to Downloads.",
                        source = ErrorSource.FILE,
                    )
                },
            )
        }
    }

    fun deleteOfflineFile(file: CourseFileEntity) {
        activeFileSheetId.value = null
        viewModelScope.launch {
            courseFileManager.deleteOfflineCopy(file)
            snackbarMessage.value = "Removed offline copy: ${file.filename}"
        }
    }

    fun consumeSnackbar() {
        snackbarMessage.value = null
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    class Factory(
        private val downloadCoordinator: DownloadCoordinator,
        private val mediaStoreExporter: MediaStoreExporter,
        private val repository: MoodleRepository,
        private val courseFileManager: CourseFileManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DownloadsViewModel(
                downloadCoordinator = downloadCoordinator,
                mediaStoreExporter = mediaStoreExporter,
                repository = repository,
                courseFileManager = courseFileManager,
            ) as T
        }
    }
}
