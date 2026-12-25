package com.betterbgu.app.feature.announcements

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.AnnouncementEntity
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CourseAnnouncementsUiState(
    val isInitialLoading: Boolean = true,
    val announcements: List<AnnouncementEntity> = emptyList(),
    val unreadCount: Int = 0,
    val searchQuery: String = "",
    val unreadOnly: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

class AnnouncementsViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val unreadOnly = MutableStateFlow(false)
    private val isRefreshing = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)

    private data class FilterTransient(
        val query: String,
        val unreadOnly: Boolean,
        val refreshing: Boolean,
        val error: String?,
        val snackbar: String?,
    )

    private val filterTransientFlow = combine(
        searchQuery,
        unreadOnly,
        isRefreshing,
        errorMessage,
        snackbarMessage,
    ) { q, unread, refreshing, err, snack -> FilterTransient(q, unread, refreshing, err, snack) }

    val uiState: StateFlow<CourseAnnouncementsUiState> = combine(
        repository.observeAnnouncementsForCourse(courseId),
        repository.observeUnreadAnnouncementsForCourse(courseId),
        filterTransientFlow,
    ) { allItems, unreadCount, ft ->
        val q = ft.query.trim()
        val filtered = allItems.filter { item ->
            if (ft.unreadOnly && item.isRead) return@filter false
            if (q.isNotEmpty()) {
                val matches = item.subject.contains(q, ignoreCase = true) ||
                    item.authorName.contains(q, ignoreCase = true) ||
                    item.bodyPreview.contains(q, ignoreCase = true)
                if (!matches) return@filter false
            }
            true
        }
        CourseAnnouncementsUiState(
            isInitialLoading = false,
            announcements = filtered,
            unreadCount = unreadCount,
            searchQuery = ft.query,
            unreadOnly = ft.unreadOnly,
            isRefreshing = ft.refreshing,
            errorMessage = ft.error,
            snackbarMessage = ft.snackbar,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CourseAnnouncementsUiState(),
    )

    private var lastAutoRefreshAttemptMs: Long = 0L

    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshAttemptMs < 30_000L) return
        lastAutoRefreshAttemptMs = now
        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "announcements")
            if (com.betterbgu.app.core.repository.CourseSectionSyncRules.isStale(lastSynced, System.currentTimeMillis())) {
                refresh()
            }
        }
    }

    fun refresh() {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            errorMessage.value = null
            repository.refreshCourseAnnouncements(courseId, isBackgroundSync = false).onFailure { err ->
                errorMessage.value = com.betterbgu.app.core.error.AppErrorMapper.message(
                    throwable = err,
                    fallback = "Could not refresh announcements.",
                    hasCachedData = uiState.value.announcements.isNotEmpty(),
                )
            }
            isRefreshing.value = false
        }
    }

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun toggleUnreadOnly() {
        unreadOnly.value = !unreadOnly.value
    }

    fun markAllRead() {
        viewModelScope.launch {
            repository.markAllAnnouncementsReadForCourse(courseId)
            snackbarMessage.value = "All announcements marked as read"
        }
    }

    fun dismissError() {
        errorMessage.value = null
    }

    fun consumeSnackbar() {
        snackbarMessage.value = null
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AnnouncementsViewModel(courseId, repository) as T
        }
    }
}
