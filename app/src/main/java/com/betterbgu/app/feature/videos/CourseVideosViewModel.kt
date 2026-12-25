package com.betterbgu.app.feature.videos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.database.LectureEntity
import com.betterbgu.app.core.database.WatchProgressEntity
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.download.DualStreamDownloadChoice
import com.betterbgu.app.core.download.MediaStoreExporter
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LectureSortOrder {
    NEWEST_FIRST,
    OLDEST_FIRST,
}

data class LectureRowItem(
    val lecture: LectureEntity,
    val progress: WatchProgressEntity?,
    val downloads: List<DownloadEntity>,
    val isInWatchlist: Boolean = false,
) {
    val isWatched: Boolean get() = progress?.isWatched == true
    val isDownloaded: Boolean get() = downloads.any { it.status == DownloadStatus.COMPLETED }
    val activeDownload: DownloadEntity?
        get() = downloads.firstOrNull {
            it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.PAUSED
        }
    val failedDownload: DownloadEntity?
        get() = downloads.firstOrNull { it.status == DownloadStatus.FAILED }
    val completedPrimary: DownloadEntity?
        get() = downloads.firstOrNull { it.status == DownloadStatus.COMPLETED }
}

sealed interface PendingDownloadPrompt {
    data class StreamChoice(
        val lectures: List<LectureEntity>,
        val hasDualStream: Boolean,
    ) : PendingDownloadPrompt

    data class MeteredDataWarning(
        val lectures: List<LectureEntity>,
        val streamChoice: DualStreamDownloadChoice,
    ) : PendingDownloadPrompt
}

data class CourseVideosUiState(
    val isInitialLoading: Boolean = true,
    val course: CourseEntity? = null,
    val lectures: List<LectureRowItem> = emptyList(),
    val availableGroups: List<String> = emptyList(),
    val availableLecturers: List<String> = emptyList(),
    val searchQuery: String = "",
    val unwatchedOnly: Boolean = false,
    val watchlistOnly: Boolean = false,
    val downloadedOnly: Boolean = false,
    val selectedGroup: String? = null,
    val selectedLecturer: String? = null,
    val sortOrder: LectureSortOrder = LectureSortOrder.NEWEST_FIRST,
    val isSelectionMode: Boolean = false,
    val selectedLectureIds: Set<Long> = emptySet(),
    val isRefreshing: Boolean = false,
    val isBackgroundChecking: Boolean = false,
    val loadingMorePages: Pair<Int, Int>? = null,
    val showLoadingMoreFooter: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
    val pendingPrompt: PendingDownloadPrompt? = null,
)

class CourseVideosViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
    private val downloadCoordinator: DownloadCoordinator,
    private val mediaStoreExporter: MediaStoreExporter,
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val unwatchedOnly = MutableStateFlow(false)
    private val watchlistOnly = MutableStateFlow(false)
    private val downloadedOnly = MutableStateFlow(false)
    private val selectedGroup = MutableStateFlow<String?>(null)
    private val selectedLecturer = MutableStateFlow<String?>(null)
    private val sortOrder = MutableStateFlow(LectureSortOrder.NEWEST_FIRST)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val selectionMode = MutableStateFlow(false)
    private val isRefreshing = MutableStateFlow(false)
    private val isBackgroundChecking = MutableStateFlow(false)
    private val loadingMorePages = MutableStateFlow<Pair<Int, Int>?>(null)
    private val showLoadingMoreFooter = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val pendingPrompt = MutableStateFlow<PendingDownloadPrompt?>(null)
    private var lastAutoRefreshAttemptMs: Long = 0L

    private data class FilterState(
        val query: String,
        val unwatchedOnly: Boolean,
        val watchlistOnly: Boolean,
        val downloadedOnly: Boolean,
        val group: String?,
        val lecturer: String?,
        val sort: LectureSortOrder,
    )

    private val filterFlow = combine(
        searchQuery,
        unwatchedOnly,
        watchlistOnly,
        downloadedOnly,
        selectedGroup,
    ) { query, unwatched, watchlist, downloaded, group ->
        FilterState(query, unwatched, watchlist, downloaded, group, null, LectureSortOrder.NEWEST_FIRST)
    }.combine(selectedLecturer) { state, lecturer ->
        state.copy(lecturer = lecturer)
    }.combine(sortOrder) { state, sort ->
        state.copy(sort = sort)
    }

    private val selectionFlow = combine(selectionMode, selectedIds) { mode, ids -> mode to ids }
    private val loadingStateFlow = combine(
        isRefreshing,
        isBackgroundChecking,
        loadingMorePages,
        showLoadingMoreFooter,
    ) { refreshing, checking, pages, showFooter ->
        LoadingUiState(refreshing, checking, pages, showFooter)
    }
    private val transientFlow = combine(
        loadingStateFlow,
        errorMessage,
        snackbarMessage,
        pendingPrompt,
    ) { loading, e, s, p ->
        TransientState(
            isRefreshing = loading.isRefreshing,
            isBackgroundChecking = loading.isBackgroundChecking,
            loadingMorePages = loading.loadingMorePages,
            showLoadingMoreFooter = loading.showLoadingMoreFooter,
            errorMessage = e,
            snackbarMessage = s,
            pendingPrompt = p,
        )
    }

    private data class LoadingUiState(
        val isRefreshing: Boolean,
        val isBackgroundChecking: Boolean,
        val loadingMorePages: Pair<Int, Int>?,
        val showLoadingMoreFooter: Boolean,
    )

    private data class TransientState(
        val isRefreshing: Boolean,
        val isBackgroundChecking: Boolean,
        val loadingMorePages: Pair<Int, Int>?,
        val showLoadingMoreFooter: Boolean,
        val errorMessage: String?,
        val snackbarMessage: String?,
        val pendingPrompt: PendingDownloadPrompt?,
    )

    private val dataFlow = combine(
        repository.observeCourse(courseId),
        repository.observeLecturesForCourse(courseId),
        repository.observeWatchProgressForCourse(courseId),
        downloadCoordinator.observeDownloadsForCourse(courseId),
        repository.observeCourseWatchlistIds(courseId),
    ) { course, lectures, progressList, downloads, watchlistIds ->
        val progressByLecture = progressList.associateBy { it.lectureId }
        val downloadsByLecture = downloads.groupBy { it.lectureId }
        val watchlistSet = watchlistIds.toSet()
        val rows = lectures.map { lecture ->
            LectureRowItem(
                lecture = lecture,
                progress = progressByLecture[lecture.id],
                downloads = downloadsByLecture[lecture.id].orEmpty(),
                isInWatchlist = lecture.id in watchlistSet,
            )
        }
        course to rows
    }

    val uiState: StateFlow<CourseVideosUiState> = combine(
        dataFlow,
        filterFlow,
        selectionFlow,
        transientFlow,
    ) { (course, allRows), filters, (inSelection, ids), transient ->
        val groups = allRows.map { it.lecture.groupName }.filter { it.isNotBlank() }.distinct().sorted()
        val lecturers = allRows.map { it.lecture.lecturer }.filter { it.isNotBlank() }.distinct().sorted()

        val sorted = LectureListFilter.apply(
            rows = allRows,
            query = filters.query,
            unwatchedOnly = filters.unwatchedOnly,
            watchlistOnly = filters.watchlistOnly,
            downloadedOnly = filters.downloadedOnly,
            selectedGroup = filters.group,
            selectedLecturer = filters.lecturer,
            sortOrder = filters.sort,
        )

        CourseVideosUiState(
            isInitialLoading = false,
            course = course,
            lectures = sorted,
            availableGroups = groups,
            availableLecturers = lecturers,
            searchQuery = filters.query,
            unwatchedOnly = filters.unwatchedOnly,
            watchlistOnly = filters.watchlistOnly,
            downloadedOnly = filters.downloadedOnly,
            selectedGroup = filters.group,
            selectedLecturer = filters.lecturer,
            sortOrder = filters.sort,
            isSelectionMode = inSelection,
            selectedLectureIds = ids,
            isRefreshing = transient.isRefreshing,
            isBackgroundChecking = transient.isBackgroundChecking,
            loadingMorePages = transient.loadingMorePages,
            showLoadingMoreFooter = transient.showLoadingMoreFooter,
            errorMessage = transient.errorMessage,
            snackbarMessage = transient.snackbarMessage,
            pendingPrompt = transient.pendingPrompt,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CourseVideosUiState(),
    )

    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshAttemptMs < 30_000L) return
        lastAutoRefreshAttemptMs = now
        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "videos")
            if (com.betterbgu.app.core.repository.CourseSectionSyncRules.isStale(lastSynced, System.currentTimeMillis())) {
                refreshInternal(isManualFullRefresh = false)
            }
        }
    }

    fun refresh() {
        refreshInternal(isManualFullRefresh = true)
    }

    private val refreshCoordinator = VideoRefreshCoordinator(
        scope = viewModelScope,
        isRefreshing = isRefreshing,
        isBackgroundChecking = isBackgroundChecking,
        loadingMorePages = loadingMorePages,
        showLoadingMoreFooter = showLoadingMoreFooter,
        errorMessage = errorMessage,
        hasCachedLectures = { repository.hasCachedLectures(courseId) },
        refreshLectures = { incrementalIfCached, onPageProgress ->
            repository.refreshCourseLectures(
                courseId = courseId,
                incrementalIfCached = incrementalIfCached,
                onPageProgress = onPageProgress,
            )
        },
    )

    private fun refreshInternal(isManualFullRefresh: Boolean) {
        refreshCoordinator.startRefresh(isManualFullRefresh)
    }

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun toggleUnwatchedOnly() {
        unwatchedOnly.value = !unwatchedOnly.value
    }

    fun toggleWatchlistOnly() {
        watchlistOnly.value = !watchlistOnly.value
    }

    fun toggleDownloadedOnly() {
        downloadedOnly.value = !downloadedOnly.value
    }

    fun selectGroup(group: String?) {
        selectedGroup.value = group
    }

    fun selectLecturer(lecturer: String?) {
        selectedLecturer.value = lecturer
    }

    fun toggleSortOrder() {
        sortOrder.value = if (sortOrder.value == LectureSortOrder.NEWEST_FIRST) {
            LectureSortOrder.OLDEST_FIRST
        } else {
            LectureSortOrder.NEWEST_FIRST
        }
    }

    fun enterSelectionMode(initialLectureId: Long? = null) {
        selectionMode.value = true
        if (initialLectureId != null) {
            selectedIds.value = selectedIds.value + initialLectureId
        }
    }

    fun toggleSelection(lectureId: Long) {
        val next = if (lectureId in selectedIds.value) {
            selectedIds.value - lectureId
        } else {
            selectedIds.value + lectureId
        }
        selectedIds.value = next
        if (next.isEmpty()) {
            selectionMode.value = false
        }
    }

    fun selectAllUnwatched() {
        val unwatchedIds = uiState.value.lectures
            .filter { !it.isWatched }
            .map { it.lecture.id }
            .toSet()
        if (unwatchedIds.isEmpty()) {
            snackbarMessage.value = "All visible lectures are already watched"
            return
        }
        selectionMode.value = true
        selectedIds.value = unwatchedIds
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
        selectionMode.value = false
    }

    fun toggleWatched(row: LectureRowItem) {
        viewModelScope.launch {
            repository.setLectureWatched(
                lectureId = row.lecture.id,
                courseId = row.lecture.courseId,
                watched = !row.isWatched,
            )
        }
    }

    fun toggleWatchlist(row: LectureRowItem) {
        viewModelScope.launch {
            val added = repository.toggleWatchlist(
                lectureId = row.lecture.id,
                courseId = row.lecture.courseId,
            )
            snackbarMessage.value = if (added) {
                "Added to Watchlist"
            } else {
                "Removed from Watchlist"
            }
        }
    }

    fun requestDownloadSingle(lecture: LectureEntity) {
        requestDownloadLectures(listOf(lecture))
    }

    fun requestDownloadSelected() {
        val selected = uiState.value.lectures
            .filter { it.lecture.id in selectedIds.value }
            .map { it.lecture }
        if (selected.isEmpty()) return
        requestDownloadLectures(selected)
    }

    private fun requestDownloadLectures(lectures: List<LectureEntity>) {
        val hasDual = lectures.any { it.isDualStream }
        if (hasDual) {
            pendingPrompt.value = PendingDownloadPrompt.StreamChoice(
                lectures = lectures,
                hasDualStream = true,
            )
        } else {
            proceedWithStreamChoice(lectures, DualStreamDownloadChoice.PRIMARY_ONLY)
        }
    }

    fun onStreamChoiceSelected(choice: DualStreamDownloadChoice) {
        val prompt = pendingPrompt.value as? PendingDownloadPrompt.StreamChoice ?: return
        pendingPrompt.value = null
        proceedWithStreamChoice(prompt.lectures, choice)
    }

    private fun proceedWithStreamChoice(
        lectures: List<LectureEntity>,
        choice: DualStreamDownloadChoice,
    ) {
        viewModelScope.launch {
            if (downloadCoordinator.shouldPromptForMeteredData()) {
                pendingPrompt.value = PendingDownloadPrompt.MeteredDataWarning(
                    lectures = lectures,
                    streamChoice = choice,
                )
            } else {
                enqueueNow(lectures, choice, allowMetered = true)
            }
        }
    }

    fun onMeteredDataDecision(downloadNowAnyway: Boolean) {
        val prompt = pendingPrompt.value as? PendingDownloadPrompt.MeteredDataWarning ?: return
        pendingPrompt.value = null
        viewModelScope.launch {
            enqueueNow(
                lectures = prompt.lectures,
                choice = prompt.streamChoice,
                allowMetered = downloadNowAnyway,
            )
        }
    }

    private suspend fun enqueueNow(
        lectures: List<LectureEntity>,
        choice: DualStreamDownloadChoice,
        allowMetered: Boolean,
    ) {
        val courseName = uiState.value.course?.fullname ?: "Course $courseId"
        downloadCoordinator.enqueueBulk(
            lectures = lectures,
            courseName = courseName,
            streamChoice = choice,
            allowMetered = allowMetered,
        )
        clearSelection()
        snackbarMessage.value = if (allowMetered) {
            if (lectures.size == 1) "Download queued" else "Queued ${lectures.size} lectures for download"
        } else {
            if (lectures.size == 1) "Queued (waiting for Wi-Fi)" else "Queued ${lectures.size} lectures (waiting for Wi-Fi)"
        }
    }

    fun dismissPrompt() {
        pendingPrompt.value = null
    }

    fun retryFailedDownload(download: DownloadEntity) {
        viewModelScope.launch {
            downloadCoordinator.resumeDownload(download.downloadKey)
            snackbarMessage.value = "Retrying download…"
        }
    }

    fun exportCompletedDownload(download: DownloadEntity) {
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

    fun consumeSnackbar() {
        snackbarMessage.value = null
    }

    fun dismissError() {
        errorMessage.value = null
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
        private val downloadCoordinator: DownloadCoordinator,
        private val mediaStoreExporter: MediaStoreExporter,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseVideosViewModel(courseId, repository, downloadCoordinator, mediaStoreExporter) as T
        }
    }
}

object LectureListFilter {
    fun apply(
        rows: List<LectureRowItem>,
        query: String = "",
        unwatchedOnly: Boolean = false,
        watchlistOnly: Boolean = false,
        downloadedOnly: Boolean = false,
        selectedGroup: String? = null,
        selectedLecturer: String? = null,
        sortOrder: LectureSortOrder = LectureSortOrder.NEWEST_FIRST,
    ): List<LectureRowItem> {
        val q = query.trim()
        val filtered = rows.filter { row ->
            if (unwatchedOnly && row.isWatched) return@filter false
            if (watchlistOnly && !row.isInWatchlist) return@filter false
            if (downloadedOnly && !row.isDownloaded) return@filter false
            if (selectedGroup != null && row.lecture.groupName != selectedGroup) return@filter false
            if (selectedLecturer != null && row.lecture.lecturer != selectedLecturer) return@filter false
            if (q.isNotEmpty()) {
                val matches = row.lecture.title.contains(q, ignoreCase = true) ||
                    row.lecture.lecturer.contains(q, ignoreCase = true) ||
                    row.lecture.groupName.contains(q, ignoreCase = true) ||
                    row.lecture.createdDateText.contains(q, ignoreCase = true)
                if (!matches) return@filter false
            }
            true
        }

        return when (sortOrder) {
            LectureSortOrder.NEWEST_FIRST -> filtered.sortedWith(
                compareByDescending<LectureRowItem> { it.lecture.createdAtEpochMs }
                    .thenBy { it.lecture.orderIndex },
            )
            LectureSortOrder.OLDEST_FIRST -> filtered.sortedWith(
                compareBy<LectureRowItem> {
                    if (it.lecture.createdAtEpochMs > 0L) it.lecture.createdAtEpochMs else Long.MAX_VALUE
                }.thenByDescending { it.lecture.orderIndex },
            )
        }
    }

    fun unwatchedIds(rows: List<LectureRowItem>): Set<Long> {
        return rows.filter { !it.isWatched }.map { it.lecture.id }.toSet()
    }
}

/**
 * Pure-JVM coordinator for [CourseVideosViewModel] lecture refreshes:
 * - Enforces single-flight execution via [activeJob] assigned before coroutine start (no TOCTOU race).
 * - Sets [isRefreshing] synchronously on manual refresh so `AppRefreshBox` never misses the pull gesture.
 * - Supersedes an active automatic incremental check when the user triggers a manual full refresh.
 * - Always clears loading flags in `finally` for the active generation and never surfaces `CancellationException`.
 */
internal class VideoRefreshCoordinator(
    private val scope: CoroutineScope,
    private val isRefreshing: MutableStateFlow<Boolean>,
    private val isBackgroundChecking: MutableStateFlow<Boolean>,
    private val loadingMorePages: MutableStateFlow<Pair<Int, Int>?>,
    private val showLoadingMoreFooter: MutableStateFlow<Boolean>,
    private val errorMessage: MutableStateFlow<String?>,
    private val hasCachedLectures: suspend () -> Boolean,
    private val refreshLectures: suspend (incrementalIfCached: Boolean, onPageProgress: (Int, Int) -> Unit) -> Result<*>,
) {
    private var activeJob: Job? = null
    private var activeIsManual: Boolean = false
    private var activeGeneration: Long = 0L

    fun startRefresh(isManualFullRefresh: Boolean): Boolean {
        val currentJob = activeJob
        var supersededAutoJob: Job? = null
        if (currentJob?.isActive == true) {
            if (!isManualFullRefresh || activeIsManual) {
                return false
            }
            supersededAutoJob = currentJob
            currentJob.cancel()
        }

        val generation = ++activeGeneration
        activeIsManual = isManualFullRefresh

        if (isManualFullRefresh) {
            isRefreshing.value = true
            isBackgroundChecking.value = false
        } else {
            isRefreshing.value = false
            isBackgroundChecking.value = true
        }
        loadingMorePages.value = null
        showLoadingMoreFooter.value = false
        errorMessage.value = null

        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                supersededAutoJob?.join()
                val hasCached = hasCachedLectures()
                val useSubtleAutoCheck = !isManualFullRefresh && hasCached
                val showFooterOnMultiPage = !hasCached

                if (activeGeneration == generation) {
                    isRefreshing.value = !useSubtleAutoCheck
                    isBackgroundChecking.value = useSubtleAutoCheck
                }

                val result = refreshLectures(!isManualFullRefresh) { loadedPages, totalPages ->
                    if (activeGeneration != generation) return@refreshLectures
                    if (totalPages > 1 && loadedPages < totalPages) {
                        isRefreshing.value = false
                        if (!useSubtleAutoCheck) {
                            loadingMorePages.value = loadedPages to totalPages
                            showLoadingMoreFooter.value = showFooterOnMultiPage
                        }
                    } else {
                        loadingMorePages.value = null
                        showLoadingMoreFooter.value = false
                    }
                }
                result.onFailure { err ->
                    if (err is CancellationException) throw err
                    if (activeGeneration == generation) {
                        errorMessage.value = AppErrorMapper.message(
                            throwable = err,
                            fallback = "Could not refresh lectures.",
                            hasCachedData = hasCached,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (activeGeneration == generation) {
                    errorMessage.value = AppErrorMapper.message(
                        throwable = e,
                        fallback = "Could not refresh lectures.",
                    )
                }
            } finally {
                if (activeGeneration == generation) {
                    isRefreshing.value = false
                    isBackgroundChecking.value = false
                    loadingMorePages.value = null
                    showLoadingMoreFooter.value = false
                    activeJob = null
                    activeIsManual = false
                }
            }
        }
        activeJob = job
        job.start()
        return true
    }

    internal suspend fun joinActiveForTest() {
        activeJob?.join()
    }
}


