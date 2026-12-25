package com.betterbgu.app.feature.forums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseForumEntity
import com.betterbgu.app.core.database.ForumDiscussionEntity
import com.betterbgu.app.core.database.ForumNotifyMode
import com.betterbgu.app.core.notifications.AnnouncementNotificationScheduler
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ForumDiscussionsUiState(
    val isInitialLoading: Boolean = true,
    val forum: CourseForumEntity? = null,
    val discussions: List<ForumDiscussionEntity> = emptyList(),
    val searchQuery: String = "",
    val hasSyncedBefore: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val showNotifySheet: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

private data class ForumDiscussionsInteraction(
    val searchQuery: String = "",
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val currentPage: Int = 0,
    val hasMore: Boolean = false,
    val showNotifySheet: Boolean = false,
    val hasAttemptedSyncInSession: Boolean = false,
    val lastSessionSyncedAtMs: Long = 0L,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

/**
 * ViewModel for full-screen ForumDiscussionsScreen (used when opening a forum from a multi-forum course).
 * Manual-only sync (no auto-fetch in init), with search, smart reply refresh, and Load more pagination.
 */
class ForumDiscussionsViewModel(
    private val forumId: Long,
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val notificationScheduler: AnnouncementNotificationScheduler,
) : ViewModel() {

    private val interaction = MutableStateFlow(ForumDiscussionsInteraction())

    val uiState: StateFlow<ForumDiscussionsUiState> = combine(
        repository.observeForum(forumId),
        repository.observeForumDiscussions(forumId),
        interaction,
    ) { forum, discussions, ui ->
        val q = ui.searchQuery.trim()
        val filtered = if (q.isEmpty()) {
            discussions
        } else {
            discussions.filter { disc ->
                disc.subject.contains(q, ignoreCase = true) ||
                    disc.authorName.contains(q, ignoreCase = true) ||
                    disc.bodyPreview.contains(q, ignoreCase = true)
            }
        }
        val latestDiscussionSync = discussions.maxOfOrNull { it.lastSyncedAt } ?: 0L
        val lastUpdated = maxOf(latestDiscussionSync, ui.lastSessionSyncedAtMs)
        ForumDiscussionsUiState(
            isInitialLoading = false,
            forum = forum,
            discussions = filtered,
            searchQuery = ui.searchQuery,
            hasSyncedBefore = discussions.isNotEmpty() || ui.hasAttemptedSyncInSession,
            lastUpdatedMs = lastUpdated,
            isRefreshing = ui.isRefreshing,
            isLoadingMore = ui.isLoadingMore,
            hasMore = ui.hasMore && q.isEmpty(),
            showNotifySheet = ui.showNotifySheet,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ForumDiscussionsUiState(),
    )

    fun refresh() {
        if (interaction.value.isRefreshing) return
        viewModelScope.launch {
            interaction.update { it.copy(isRefreshing = true, errorMessage = null) }
            repository.refreshForumDiscussions(
                forumId = forumId,
                page = 0,
                perPage = MoodleRepository.FORUM_PAGE_SIZE,
                syncChangedReplies = true,
            ).fold(
                onSuccess = { summary ->
                    val replyNote = if (summary.refreshedReplyThreadsCount > 0) {
                        " · synced replies for ${summary.refreshedReplyThreadsCount} thread(s)"
                    } else {
                        ""
                    }
                    interaction.update {
                        it.copy(
                            isRefreshing = false,
                            hasAttemptedSyncInSession = true,
                            lastSessionSyncedAtMs = System.currentTimeMillis(),
                            currentPage = 0,
                            hasMore = summary.hasMore,
                            snackbarMessage = if (summary.loadedCount == 0) {
                                "No discussions in this forum yet"
                            } else {
                                "Synced ${summary.loadedCount} discussion(s)$replyNote"
                            },
                        )
                    }
                },
                onFailure = { err ->
                    interaction.update {
                        it.copy(
                            isRefreshing = false,
                            hasAttemptedSyncInSession = true,
                            errorMessage = com.betterbgu.app.core.error.AppErrorMapper.message(
                                throwable = err,
                                fallback = "Could not load forum discussions.",
                                hasCachedData = uiState.value.discussions.isNotEmpty(),
                            ),
                        )
                    }
                },
            )
        }
    }

    fun loadMore() {
        if (interaction.value.isLoadingMore || !interaction.value.hasMore) return
        val nextPage = interaction.value.currentPage + 1
        viewModelScope.launch {
            interaction.update { it.copy(isLoadingMore = true) }
            repository.refreshForumDiscussions(
                forumId = forumId,
                page = nextPage,
                perPage = MoodleRepository.FORUM_PAGE_SIZE,
            ).fold(
                onSuccess = { summary ->
                    interaction.update {
                        it.copy(
                            isLoadingMore = false,
                            currentPage = nextPage,
                            hasMore = summary.hasMore,
                        )
                    }
                },
                onFailure = { err ->
                    interaction.update {
                        it.copy(
                            isLoadingMore = false,
                            snackbarMessage = com.betterbgu.app.core.error.AppErrorMapper.message(
                                throwable = err,
                                fallback = "Could not load more discussions.",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun onSearchQueryChange(query: String) {
        interaction.update { it.copy(searchQuery = query) }
    }

    fun openNotifySheet() {
        interaction.update { it.copy(showNotifySheet = true) }
    }

    fun dismissNotifySheet() {
        interaction.update { it.copy(showNotifySheet = false) }
    }

    fun setNotifyMode(mode: String) {
        dismissNotifySheet()
        viewModelScope.launch {
            repository.setForumNotifyMode(forumId, mode)
            val settings = settingsRepository.currentSettings()
            val enabled = settings.forumNotificationsEnabled && repository.hasWatchedForumsOrThreads()
            notificationScheduler.syncForumsSchedule(
                enabled = enabled,
                intervalMinutes = settings.forumCheckIntervalMinutes,
            )
            val label = when (mode) {
                ForumNotifyMode.NEW_TOPICS -> "Notifying on new topics"
                ForumNotifyMode.TOPICS_AND_REPLIES -> "Notifying on new topics & replies"
                else -> "Forum notifications turned off"
            }
            interaction.update { it.copy(snackbarMessage = label) }
        }
    }

    fun dismissError() {
        interaction.update { it.copy(errorMessage = null) }
    }

    fun consumeSnackbar() {
        interaction.update { it.copy(snackbarMessage = null) }
    }

    class Factory(
        private val forumId: Long,
        private val repository: MoodleRepository,
        private val settingsRepository: SettingsRepository,
        private val notificationScheduler: AnnouncementNotificationScheduler,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ForumDiscussionsViewModel(
                forumId = forumId,
                repository = repository,
                settingsRepository = settingsRepository,
                notificationScheduler = notificationScheduler,
            ) as T
        }
    }
}
