package com.betterbgu.app.feature.courses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.mobitti.MobittiRepository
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
import kotlinx.coroutines.flow.flowOf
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
    val syncingCourseIds: Set<Long> = emptySet(),
    val isRefreshing: Boolean = false,
    val error: AppError? = null,
    val snackbarMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CoursesViewModel(
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val mobittiRepository: MobittiRepository? = null,
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(CourseClassification.FAVOURITES)
    private val searchQuery = MutableStateFlow("")
    private val isRefreshing = MutableStateFlow(false)
    private val error = MutableStateFlow<AppError?>(null)
    private val syncingCourseIds = MutableStateFlow<Set<Long>>(emptySet())
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private var userOverrodeFilter = false

    private val cachedCourses = selectedFilter.flatMapLatest { filter ->
        repository.observeCourses(filter)
    }

    private data class CoursesMeta(
        val unreadAnnouncements: Int,
        val isRefreshing: Boolean,
        val error: AppError?,
        val syncingCourseIds: Set<Long>,
        val snackbarMessage: String?,
    )

    private val unreadUpdatesFlow = combine(
        repository.observeTotalUnreadAnnouncements(),
        repository.observeUnreadWatchedForumCount(),
        mobittiRepository?.observeUnreadPrivateMessagesCount() ?: flowOf(0),
    ) { annUnread, forumUnread, bguInboxUnread ->
        annUnread + forumUnread + bguInboxUnread
    }

    private val metaFlow = combine(
        unreadUpdatesFlow,
        isRefreshing,
        error,
        syncingCourseIds,
        snackbarMessage,
    ) { unread, refreshing, err, syncing, snack ->
        CoursesMeta(unread, refreshing, err, syncing, snack)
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
            syncingCourseIds = meta.syncingCourseIds,
            isRefreshing = meta.isRefreshing,
            error = meta.error,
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
            error.value = null
            repository.refreshCourses(filter).fold(
                onSuccess = {
                    syncedClassifications.add(filter)
                },
                onFailure = { err ->
                    error.value = AppErrorMapper.from(
                        throwable = err,
                        fallback = "Could not refresh courses.",
                        hasCachedData = uiState.value.courses.isNotEmpty(),
                    )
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
                    snackbarMessage.value = AppErrorMapper.message(
                        throwable = err,
                        fallback = "Could not sync ${course.fullname}.",
                    )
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

    fun dismissError() {
        error.value = null
    }

    fun consumeSnackbar() {
        snackbarMessage.value = null
    }

    class Factory(
        private val repository: MoodleRepository,
        private val settingsRepository: SettingsRepository,
        private val mobittiRepository: MobittiRepository? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CoursesViewModel(repository, settingsRepository, mobittiRepository) as T
        }
    }
}
