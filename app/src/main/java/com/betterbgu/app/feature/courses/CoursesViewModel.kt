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
    val selectedFilter: CourseClassification = CourseClassification.FAVOURITES,
    val searchQuery: String = "",
    val courses: List<CourseEntity> = emptyList(),
    val continueWatching: List<ContinueWatchingItem> = emptyList(),
    val totalUnreadAnnouncements: Int = 0,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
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
    private var userOverrodeFilter = false

    private val cachedCourses = selectedFilter.flatMapLatest { filter ->
        repository.observeCourses(filter)
    }

    private data class CoursesMeta(
        val unreadAnnouncements: Int,
        val isRefreshing: Boolean,
        val errorMessage: String?,
    )

    private val totalUnreadFlow = combine(
        repository.observeTotalUnreadAnnouncements(),
        repository.observeUnreadWatchedForumCount(),
    ) { annUnread, forumUnread -> annUnread + forumUnread }

    private val metaFlow = combine(
        totalUnreadFlow,
        isRefreshing,
        errorMessage,
    ) { unread, refreshing, err -> CoursesMeta(unread, refreshing, err) }

    val uiState: StateFlow<CoursesUiState> = combine(
        selectedFilter,
        searchQuery,
        cachedCourses,
        repository.observeContinueWatching(),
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
            selectedFilter = filter,
            searchQuery = query,
            courses = filtered,
            continueWatching = continueWatching,
            totalUnreadAnnouncements = meta.unreadAnnouncements,
            isRefreshing = meta.isRefreshing,
            errorMessage = meta.errorMessage,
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

    fun togglePin(courseId: Long) {
        viewModelScope.launch {
            repository.togglePinCourse(courseId)
        }
    }

    fun refresh(force: Boolean = true) {
        val target = selectedFilter.value
        if (!force && target in syncedClassifications) return
        viewModelScope.launch {
            isRefreshing.value = true
            errorMessage.value = null
            repository.refreshCourses(target).fold(
                onSuccess = {
                    syncedClassifications.add(target)
                },
                onFailure = { err ->
                    errorMessage.value = err.message ?: "Offline — showing cached courses"
                },
            )
            isRefreshing.value = false
        }
    }

    fun dismissError() {
        errorMessage.value = null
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
