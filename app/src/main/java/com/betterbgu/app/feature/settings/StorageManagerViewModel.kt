package com.betterbgu.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.storage.AppStorageManager
import com.betterbgu.app.core.storage.CourseStorageUsage
import com.betterbgu.app.core.storage.StorageOverview
import com.betterbgu.app.core.storage.formatStorageBytes
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CourseDeleteScope {
    ALL,
    VIDEOS_ONLY,
    FILES_ONLY,
}

data class StorageManagerUiState(
    val isInitialLoading: Boolean = true,
    val overview: StorageOverview = StorageOverview(),
    val isCleaning: Boolean = false,
    val snackbarEvent: AppSnackbarEvent? = null,
)

class StorageManagerViewModel(
    private val repository: MoodleRepository,
    private val downloadCoordinator: DownloadCoordinator,
    private val storageManager: AppStorageManager,
) : ViewModel() {

    private data class MutableUi(
        val isCleaning: Boolean = false,
        val snackbarEvent: AppSnackbarEvent? = null,
        val refreshTick: Long = 0L,
    )

    private val _ui = MutableStateFlow(MutableUi())
    private var latestWatchedIds: Set<Long> = emptySet()

    private val sourcesFlow = combine(
        repository.observeCourses(CourseClassification.ALL),
        downloadCoordinator.observeAllDownloads(),
        repository.observeDownloadedCourseFiles(),
        repository.observeWatchedLectureIds(),
    ) { courses, downloads, downloadedFiles, watchedIds ->
        val watchedSet = watchedIds.toSet()
        latestWatchedIds = watchedSet
        StorageInputs(courses, downloads, downloadedFiles, watchedSet)
    }

    val uiState: StateFlow<StorageManagerUiState> = combine(
        sourcesFlow,
        _ui,
    ) { inputs, ui ->
        val overview = storageManager.measureOverview(
            courses = inputs.courses,
            downloads = inputs.downloads,
            downloadedFiles = inputs.downloadedFiles,
            watchedLectureIds = inputs.watchedIds,
        )
        StorageManagerUiState(
            isInitialLoading = false,
            overview = overview,
            isCleaning = ui.isCleaning,
            snackbarEvent = ui.snackbarEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = StorageManagerUiState(),
    )

    fun deleteCourseStorage(course: CourseStorageUsage, scope: CourseDeleteScope) {
        if (_ui.value.isCleaning) return
        viewModelScope.launch {
            _ui.update { it.copy(isCleaning = true) }
            val freedEstimate = when (scope) {
                CourseDeleteScope.ALL -> course.totalBytes
                CourseDeleteScope.VIDEOS_ONLY -> course.videoBytes
                CourseDeleteScope.FILES_ONLY -> course.fileBytes
            }
            when (scope) {
                CourseDeleteScope.ALL -> storageManager.deleteCourseAll(course.courseId)
                CourseDeleteScope.VIDEOS_ONLY -> storageManager.deleteCourseVideos(course.courseId)
                CourseDeleteScope.FILES_ONLY -> storageManager.deleteCourseFiles(course.courseId)
            }
            val label = when (scope) {
                CourseDeleteScope.ALL -> "Cleared ${formatStorageBytes(freedEstimate)} from ${course.courseName}"
                CourseDeleteScope.VIDEOS_ONLY -> "Deleted videos (${formatStorageBytes(freedEstimate)}) from ${course.courseName}"
                CourseDeleteScope.FILES_ONLY -> "Deleted offline files (${formatStorageBytes(freedEstimate)}) from ${course.courseName}"
            }
            _ui.update {
                it.copy(
                    isCleaning = false,
                    refreshTick = it.refreshTick + 1,
                    snackbarEvent = AppSnackbarEvent(label),
                )
            }
        }
    }

    fun deleteWatchedVideos() {
        if (_ui.value.isCleaning) return
        val bytesToFree = uiState.value.overview.watchedVideoBytes
        viewModelScope.launch {
            _ui.update { it.copy(isCleaning = true) }
            val removed = storageManager.deleteWatchedVideos(latestWatchedIds)
            val msg = if (removed > 0) {
                "Deleted $removed watched video(s) · Freed ${formatStorageBytes(bytesToFree)}"
            } else {
                "No watched offline videos found"
            }
            _ui.update {
                it.copy(
                    isCleaning = false,
                    refreshTick = it.refreshTick + 1,
                    snackbarEvent = AppSnackbarEvent(msg),
                )
            }
        }
    }

    fun deleteAllDownloads() {
        if (_ui.value.isCleaning) return
        val bytesToFree = uiState.value.overview.totalOfflineBytes
        viewModelScope.launch {
            _ui.update { it.copy(isCleaning = true) }
            val result = runCatching { storageManager.deleteAllOfflineDownloads() }
            val msg = result.fold(
                onSuccess = { "Deleted all offline downloads · Freed ${formatStorageBytes(bytesToFree)}" },
                onFailure = { err -> err.message ?: "Could not delete all offline downloads" },
            )
            _ui.update {
                it.copy(
                    isCleaning = false,
                    refreshTick = it.refreshTick + 1,
                    snackbarEvent = AppSnackbarEvent(msg),
                )
            }
        }
    }

    fun clearTemporaryCache() {
        if (_ui.value.isCleaning) return
        viewModelScope.launch {
            _ui.update { it.copy(isCleaning = true) }
            val freed = storageManager.clearTemporaryCache()
            val msg = if (freed > 0L) {
                "Cleared temporary cache · Freed ${formatStorageBytes(freed)}"
            } else {
                "Temporary cache is already empty"
            }
            _ui.update {
                it.copy(
                    isCleaning = false,
                    refreshTick = it.refreshTick + 1,
                    snackbarEvent = AppSnackbarEvent(msg),
                )
            }
        }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarEvent = null) }
    }

    private data class StorageInputs(
        val courses: List<com.betterbgu.app.core.database.CourseEntity>,
        val downloads: List<com.betterbgu.app.core.database.DownloadEntity>,
        val downloadedFiles: List<com.betterbgu.app.core.database.CourseFileEntity>,
        val watchedIds: Set<Long>,
    )

    class Factory(
        private val repository: MoodleRepository,
        private val downloadCoordinator: DownloadCoordinator,
        private val storageManager: AppStorageManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StorageManagerViewModel(
                repository = repository,
                downloadCoordinator = downloadCoordinator,
                storageManager = storageManager,
            ) as T
        }
    }
}
