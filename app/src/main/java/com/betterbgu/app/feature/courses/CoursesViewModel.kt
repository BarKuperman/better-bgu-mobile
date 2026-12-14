package com.betterbgu.app.feature.courses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CoursesUiState(
    val isInitialLoading: Boolean = true,
    val selectedFilter: CourseClassification = CourseClassification.FAVOURITES,
    val searchQuery: String = "",
    val courses: List<CourseEntity> = emptyList(),
    val continueWatching: List<ContinueWatchingItem> = emptyList(),
    val totalUnreadAnnouncements: Int = 0,
    val urgentDeadlinesCount: Int = 0,
    val watchlistCount: Int = 0,
    val syncingCourseIds: Set<Long> = emptySet(),
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CoursesViewModel(
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(CourseClassification.FAVOURITES)
    private val searchQuery = MutableStateFlow("")
    private val isRefreshing = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val syncingCourseIds = MutableStateFlow<Set<Long>>(emptySet())
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private var userOverrodeFilter = false

    private val cachedCourses = selectedFilter.flatMapLatest { filter ->
        repository.observeCourses(filter)
    }

    private data class CoursesMeta(
        val unreadAnnouncements: Int,
        val urgentDeadlinesCount: Int,
        val watchlistCount: Int,
        val isRefreshing: Boolean,
        val errorMessage: String?,
        val syncingCourseIds: Set<Long>,
        val snackbarMessage: String?,
    )

    private val badgesFlow = combine(
        repository.observeTotalUnreadAnnouncements(),
        repository.observeUnreadWatchedForumCount(),
        repository.observeAllAssignments(),
        repository.observeAllQuizzes(),
        repository.observeWatchlistCount(),
    ) { annUnread, forumUnread, assignments, quizzes, watchlistCount ->
        val now = System.currentTimeMillis()
        val urgentAssignments = assignments.count { entity ->
            if (entity.isMuted) return@count false
            val state = com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers.classifyAssignmentState(
                submissionStatus = entity.submissionStatus,
                isGraded = entity.isGraded,
                gradeForDisplay = entity.gradeForDisplay,
                dueDateMs = entity.dueDateMs,
                extensionDueDateMs = entity.extensionDueDateMs,
                nowMs = now,
            )
            state == com.betterbgu.app.core.network.AssignmentDisplayState.OVERDUE ||
                state == com.betterbgu.app.core.network.AssignmentDisplayState.DUE_SOON
        }
        val urgentQuizzes = quizzes.count { entity ->
            if (entity.isMuted) return@count false
            val state = com.betterbgu.app.core.network.MoodleQuizParsers.classifyQuizState(
                hasInProgressAttempt = entity.hasInProgressAttempt,
                attemptCount = entity.attemptCount,
                maxAttempts = entity.maxAttempts,
                latestAttemptState = entity.latestAttemptState,
                bestGradeRaw = entity.bestGradeRaw,
                bestGradeFormatted = entity.bestGradeFormatted,
                timeOpenMs = entity.timeOpenMs,
                timeCloseMs = entity.timeCloseMs,
                nowMs = now,
            )
            state == com.betterbgu.app.core.network.QuizDisplayState.IN_PROGRESS ||
                state == com.betterbgu.app.core.network.QuizDisplayState.DUE_SOON
        }
        Triple(annUnread + forumUnread, urgentAssignments + urgentQuizzes, watchlistCount)
    }

    private val metaFlow = combine(
        badgesFlow,
        isRefreshing,
        errorMessage,
        syncingCourseIds,
        snackbarMessage,
    ) { (unread, urgentDeadlines, watchlistCount), refreshing, err, syncing, snack ->
        CoursesMeta(unread, urgentDeadlines, watchlistCount, refreshing, err, syncing, snack)
    }

    private val continueWatchingFlow = combine(
        repository.observeContinueWatching(),
        settingsRepository.settingsFlow
            .map { it.showContinueWatching to it.continueWatchingDismissedAtMs }
            .distinctUntilChanged(),
    ) { lectures, (showContinueWatching, dismissedAtMs) ->
        ContinueWatchingVisibilityRules.visibleLectures(
            lectures = lectures,
            showContinueWatching = showContinueWatching,
            dismissedAtMs = dismissedAtMs,
        )
    }

    val uiState: StateFlow<CoursesUiState> = combine(
        selectedFilter,
        searchQuery,
        cachedCourses,
        continueWatchingFlow,
        metaFlow,
    ) { filter, query, courses, continueWatching, meta ->
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            courses
        } else {
            courses.filter { course ->
                course.fullname.contains(trimmed, ignoreCase = true) ||
                    course.shortname.contains(trimmed, ignoreCase = true) ||
                    course.teachers.contains(trimmed, ignoreCase = true) ||
                    course.courseCategory.contains(trimmed, ignoreCase = true)
            }
        }
        CoursesUiState(
            isInitialLoading = false,
            selectedFilter = filter,
            searchQuery = query,
            courses = filtered,
            continueWatching = continueWatching,
            totalUnreadAnnouncements = meta.unreadAnnouncements,
            urgentDeadlinesCount = meta.urgentDeadlinesCount,
            watchlistCount = meta.watchlistCount,
            syncingCourseIds = meta.syncingCourseIds,
            isRefreshing = meta.isRefreshing,
            errorMessage = meta.errorMessage,
            snackbarMessage = meta.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CoursesUiState(),
    )

    private val syncedClassifications = mutableSetOf<CourseClassification>()

    init {
        viewModelScope.launch {
            settingsRepository.settingsFlow
                .map { it.defaultCourseFilter }
                .distinctUntilChanged()
                .collect { defaultFilter ->
                    if (!userOverrodeFilter) {
                        selectedFilter.value = defaultFilter
                        refresh(force = false)
                    }
                }
        }
    }

    fun selectFilter(filter: CourseClassification) {
        userOverrodeFilter = true
        if (selectedFilter.value == filter) return
        selectedFilter.value = filter
        if (filter !in syncedClassifications) {
            refresh(force = false)
        }
    }

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun refresh(force: Boolean = true) {
        val filter = selectedFilter.value
        if (isRefreshing.value && !force) return
        viewModelScope.launch {
            isRefreshing.value = true
            errorMessage.value = null
            repository.refreshCourses(filter).fold(
                onSuccess = {
                    syncedClassifications.add(filter)
                },
                onFailure = { err ->
                    errorMessage.value = err.message ?: "Offline — showing cached courses"
                },
            )
            isRefreshing.value = false
        }
    }

    fun refreshEverythingForCourse(course: CourseEntity) {
        if (course.id in syncingCourseIds.value) return
        viewModelScope.launch {
            syncingCourseIds.value = syncingCourseIds.value + course.id
            repository.refreshEverythingForCourse(course.id).fold(
                onSuccess = { summary ->
                    val label = course.shortname.ifBlank { course.fullname }.take(32)
                    val parts = buildList {
                        add("${summary.lecturesCount} videos")
                        add("${summary.filesCount} files")
                        if (summary.assignmentsCount > 0) {
                            add("${summary.assignmentsCount} assignments")
                        }
                        if (summary.gradesCount > 0) {
                            add("${summary.gradesCount} grades")
                        }
                        if (summary.forumsCount > 0) {
                            add("${summary.forumsCount} forum(s)")
                        }
                    }.joinToString(" · ")
                    val warn = if (summary.partialFailures > 0) " (partial)" else ""
                    snackbarMessage.value = "Synced $label: $parts$warn"
                },
                onFailure = { err ->
                    snackbarMessage.value = err.message ?: "Failed to sync ${course.fullname}"
                },
            )
            syncingCourseIds.value = syncingCourseIds.value - course.id
        }
    }

    fun dismissContinueWatching(latest: ContinueWatchingItem) {
        viewModelScope.launch {
            val watermark = ContinueWatchingVisibilityRules.dismissTimestamp(
                nowMs = System.currentTimeMillis(),
                latestUpdatedAtMs = latest.updatedAt,
            )
            settingsRepository.setContinueWatchingDismissedAtMs(watermark)
        }
    }

    fun setCourseAccentColor(courseId: Long, hex: String?) {
        viewModelScope.launch {
            repository.setCourseAccentColor(courseId, hex)
            snackbarMessage.value = if (hex == null) "Course accent reset to default" else "Course accent updated"
        }
    }

    fun dismissError() {
        errorMessage.value = null
    }

    fun consumeSnackbar() {
        snackbarMessage.value = null
    }

    class Factory(
        private val repository: MoodleRepository,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CoursesViewModel(repository, settingsRepository) as T
        }
    }
}
