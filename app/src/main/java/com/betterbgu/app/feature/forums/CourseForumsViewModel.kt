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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CourseForumsUiState(
    val isInitialLoading: Boolean = true,
    val forums: List<CourseForumEntity> = emptyList(),
    val singleForum: CourseForumEntity? = null,
    val singleForumDiscussions: List<ForumDiscussionEntity> = emptyList(),
    val singleForumHasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    val searchQuery: String = "",
    val hasSyncedBefore: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val activeNotifySheetForum: CourseForumEntity? = null,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

private data class CourseForumsInteraction(
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val singleForumPage: Int = 0,
    val singleForumHasMore: Boolean = false,
    val searchQuery: String = "",
    val activeNotifySheetForumId: Long? = null,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
    val hasAttemptedSyncInSession: Boolean = false,
    val lastSessionSyncedAtMs: Long = 0L,
)

/**
 * ViewModel for the per-course Forums tab (4th tab).
 * Manual-only sync (no auto-fetch in init); adapts automatically between multi-forum cards
 * and single-forum inline discussions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CourseForumsViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val notificationScheduler: AnnouncementNotificationScheduler,
) : ViewModel() {

    private val interaction = MutableStateFlow(CourseForumsInteraction())
    private val courseForumsFlow = repository.observeCourseForums(courseId)

    private val singleForumDiscussionsFlow = courseForumsFlow.flatMapLatest { forums ->
        if (forums.size == 1) {
            repository.observeForumDiscussions(forums.first().forumId)
        } else {
            flowOf(emptyList())
        }
    }

    val uiState: StateFlow<CourseForumsUiState> = combine(
        courseForumsFlow,
        singleForumDiscussionsFlow,
        repository.observeSectionLastSyncedAt(courseId, "forums"),
        interaction,
    ) { forums, singleDiscussions, sectionSyncedAt, ui ->
        val singleForum = forums.singleOrNull()
        val q = ui.searchQuery.trim()
        val filteredSingle = if (q.isEmpty()) {
            singleDiscussions
        } else {
            singleDiscussions.filter { disc ->
                disc.subject.contains(q, ignoreCase = true) ||
                    disc.authorName.contains(q, ignoreCase = true) ||
                    disc.bodyPreview.contains(q, ignoreCase = true)
            }
        }
        val sheetForum = ui.activeNotifySheetForumId?.let { id -> forums.firstOrNull { it.forumId == id } }
        val lastUpdated = maxOf(
            forums.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            singleDiscussions.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            sectionSyncedAt,
            ui.lastSessionSyncedAtMs,
        )

        CourseForumsUiState(
            isInitialLoading = false,
            forums = forums,
            singleForum = singleForum,
            singleForumDiscussions = filteredSingle,
            singleForumHasMore = ui.singleForumHasMore && q.isEmpty(),
            isLoadingMore = ui.isLoadingMore,
            searchQuery = ui.searchQuery,
            hasSyncedBefore = forums.isNotEmpty() || sectionSyncedAt > 0L || ui.hasAttemptedSyncInSession,
            lastUpdatedMs = lastUpdated,
            isRefreshing = ui.isRefreshing,
            activeNotifySheetForum = sheetForum,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CourseForumsUiState(),
    )

    private var lastAutoRefreshAttemptMs: Long = 0L

    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshAttemptMs < 30_000L) return
        lastAutoRefreshAttemptMs = now
        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "forums")
            if (com.betterbgu.app.core.repository.CourseSectionSyncRules.isStale(lastSynced, System.currentTimeMillis())) {
                performRefresh(silent = true)
            }
        }
    }

    fun refresh() {
        performRefresh(silent = false)
    }

    private fun performRefresh(silent: Boolean) {
        if (interaction.value.isRefreshing) return
        viewModelScope.launch {
            interaction.update { it.copy(isRefreshing = true, errorMessage = null) }
            repository.refreshCourseForums(courseId).fold(
                onSuccess = { summary ->
                    val msg = if (silent) {
                        null
                    } else {
                        when {
                            summary.forumCount == 0 -> "No discussion forums found in this course"
                            summary.usedHtmlFallback -> "Synced ${summary.forumCount} forum(s) (via web fallback)"
                            else -> "Synced ${summary.forumCount} forum(s)"
                        }
                    }
                    interaction.update {
                        it.copy(
                            isRefreshing = false,
                            hasAttemptedSyncInSession = true,
                            lastSessionSyncedAtMs = System.currentTimeMillis(),
                            singleForumPage = 0,
                            singleForumHasMore = summary.singleForumHasMore,
                            snackbarMessage = msg ?: it.snackbarMessage,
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
                                fallback = "Could not load course forums.",
                                hasCachedData = uiState.value.forums.isNotEmpty(),
                            ),
                        )
                    }
                },
            )
        }
    }

    fun loadMoreSingleForum() {
        val single = uiState.value.singleForum ?: return
        if (interaction.value.isLoadingMore || !interaction.value.singleForumHasMore) return
        val nextPage = interaction.value.singleForumPage + 1
        viewModelScope.launch {
            interaction.update { it.copy(isLoadingMore = true) }
            repository.refreshForumDiscussions(
                forumId = single.forumId,
                page = nextPage,
                perPage = MoodleRepository.FORUM_PAGE_SIZE,
            ).fold(
                onSuccess = { summary ->
                    interaction.update {
                        it.copy(
                            isLoadingMore = false,
                            singleForumPage = nextPage,
                            singleForumHasMore = summary.hasMore,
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

    fun openNotifySheet(forumId: Long) {
        interaction.update { it.copy(activeNotifySheetForumId = forumId) }
    }

    fun dismissNotifySheet() {
        interaction.update { it.copy(activeNotifySheetForumId = null) }
    }

    fun setForumNotifyMode(forumId: Long, mode: String) {
        dismissNotifySheet()
        viewModelScope.launch {
            repository.setForumNotifyMode(forumId, mode)
            syncWorkerSchedule()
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

    private suspend fun syncWorkerSchedule() {
        val settings = settingsRepository.currentSettings()
        val enabled = settings.forumNotificationsEnabled && repository.hasWatchedForumsOrThreads()
        notificationScheduler.syncForumsSchedule(
            enabled = enabled,
            intervalMinutes = settings.forumCheckIntervalMinutes,
        )
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
        private val settingsRepository: SettingsRepository,
        private val notificationScheduler: AnnouncementNotificationScheduler,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseForumsViewModel(
                courseId = courseId,
                repository = repository,
                settingsRepository = settingsRepository,
                notificationScheduler = notificationScheduler,
            ) as T
        }
    }
}
