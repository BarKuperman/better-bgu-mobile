package com.betterbgu.app.feature.announcements

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.AnnouncementEntity
import com.betterbgu.app.core.database.ForumDiscussionEntity
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AllAnnouncementsFilter {
    ALL,
    STARRED,
    UNREAD,
}

enum class NotificationsHubTab {
    ANNOUNCEMENTS,
    WATCHED_FORUMS,
}

data class AllAnnouncementsUiState(
    val isInitialLoading: Boolean = true,
    val selectedTab: NotificationsHubTab = NotificationsHubTab.ANNOUNCEMENTS,
    val selectedFilter: AllAnnouncementsFilter = AllAnnouncementsFilter.ALL,
    val searchQuery: String = "",
    val announcements: List<AnnouncementEntity> = emptyList(),
    val watchedForumItems: List<ForumDiscussionEntity> = emptyList(),
    val totalUnreadCount: Int = 0,
    val unreadWatchedForumsCount: Int = 0,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
) {
    val combinedUnreadCount: Int get() = totalUnreadCount + unreadWatchedForumsCount
}

@OptIn(ExperimentalCoroutinesApi::class)
class AllAnnouncementsViewModel(
    private val repository: MoodleRepository,
    initialTab: NotificationsHubTab = NotificationsHubTab.ANNOUNCEMENTS,
) : ViewModel() {

    private val selectedTab = MutableStateFlow(initialTab)
    private val selectedFilter = MutableStateFlow(AllAnnouncementsFilter.ALL)
    private val searchQuery = MutableStateFlow("")
    private val isRefreshing = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)

    private val sourceFlow = selectedFilter.flatMapLatest { filter ->
        when (filter) {
            AllAnnouncementsFilter.STARRED -> repository.observeStarredCourseAnnouncements()
            AllAnnouncementsFilter.ALL, AllAnnouncementsFilter.UNREAD -> repository.observeAllAnnouncements()
        }
    }

    private data class TransientState(
        val tab: NotificationsHubTab,
        val filter: AllAnnouncementsFilter,
        val query: String,
        val refreshing: Boolean,
        val error: String?,
        val snackbar: String?,
    )

    private val transientFlow = combine(
        selectedTab,
        selectedFilter,
        searchQuery,
        isRefreshing,
        combine(errorMessage, snackbarMessage) { e, s -> e to s },
    ) { tab, f, q, r, (e, s) -> TransientState(tab, f, q, r, e, s) }

    private val forumHubFlow = combine(
        repository.observeWatchedForumActivity(),
        repository.observeUnreadWatchedForumCount(),
    ) { items, unread -> items to unread }

    val uiState: StateFlow<AllAnnouncementsUiState> = combine(
        sourceFlow,
        repository.observeTotalUnreadAnnouncements(),
        forumHubFlow,
        transientFlow,
    ) { items, totalUnread, (watchedItems, unreadWatched), ts ->
        val q = ts.query.trim()
        val filteredAnnouncements = items.filter { item ->
            if (ts.filter == AllAnnouncementsFilter.UNREAD && item.isRead) return@filter false
            if (q.isNotEmpty()) {
                val matches = item.subject.contains(q, ignoreCase = true) ||
                    item.courseName.contains(q, ignoreCase = true) ||
                    item.authorName.contains(q, ignoreCase = true) ||
                    item.bodyPreview.contains(q, ignoreCase = true)
                if (!matches) return@filter false
            }
            true
        }
        val filteredWatchedForums = if (q.isEmpty()) {
            watchedItems
        } else {
            watchedItems.filter { item ->
                item.subject.contains(q, ignoreCase = true) ||
                    item.courseName.contains(q, ignoreCase = true) ||
                    item.forumName.contains(q, ignoreCase = true) ||
                    item.authorName.contains(q, ignoreCase = true) ||
                    item.bodyPreview.contains(q, ignoreCase = true)
            }
        }
        AllAnnouncementsUiState(
            isInitialLoading = false,
            selectedTab = ts.tab,
            selectedFilter = ts.filter,
            searchQuery = ts.query,
            announcements = filteredAnnouncements,
            watchedForumItems = filteredWatchedForums,
            totalUnreadCount = totalUnread,
            unreadWatchedForumsCount = unreadWatched,
            isRefreshing = ts.refreshing,
            errorMessage = ts.error,
            snackbarMessage = ts.snackbar,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AllAnnouncementsUiState(selectedTab = initialTab),
    )

    init {
        if (initialTab == NotificationsHubTab.ANNOUNCEMENTS) {
            refresh(forceAll = false)
        }
    }

    fun selectTab(tab: NotificationsHubTab) {
        selectedTab.value = tab
    }

    fun selectFilter(filter: AllAnnouncementsFilter) {
        selectedFilter.value = filter
    }

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun refresh(forceAll: Boolean = true) {
        viewModelScope.launch {
            isRefreshing.value = true
            errorMessage.value = null
            if (selectedTab.value == NotificationsHubTab.WATCHED_FORUMS) {
                repository.refreshWatchedForumsAndThreads(isBackgroundSync = true)
                    .onFailure { err ->
                        errorMessage.value = com.betterbgu.app.core.error.AppErrorMapper.message(
                            throwable = err,
                            fallback = "Could not refresh watched forum updates.",
                            hasCachedData = uiState.value.watchedForumItems.isNotEmpty(),
                        )
                    }
            } else {
                repository.refreshMultipleCoursesAnnouncements(
                    scope = null,
                    isBackgroundSync = false,
                    forceAll = forceAll,
                ).onFailure { err ->
                    errorMessage.value = com.betterbgu.app.core.error.AppErrorMapper.message(
                        throwable = err,
                        fallback = "Could not refresh announcements.",
                        hasCachedData = uiState.value.announcements.isNotEmpty(),
                    )
                }
            }
            isRefreshing.value = false
        }
    }

    fun markAllRead() {
        viewModelScope.launch {
            if (selectedTab.value == NotificationsHubTab.WATCHED_FORUMS) {
                repository.markAllWatchedForumActivityRead()
                snackbarMessage.value = "All watched forum updates marked as read"
            } else {
                repository.markAllAnnouncementsRead()
                snackbarMessage.value = "All announcements marked as read"
            }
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
        private val initialTab: NotificationsHubTab = NotificationsHubTab.ANNOUNCEMENTS,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AllAnnouncementsViewModel(repository, initialTab) as T
        }
    }
}
