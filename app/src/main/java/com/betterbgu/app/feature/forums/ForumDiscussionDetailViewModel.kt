package com.betterbgu.app.feature.forums

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.ForumDiscussionEntity
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.notifications.AnnouncementNotificationScheduler
import com.betterbgu.app.core.notifications.AttachmentOpener
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ForumDiscussionDetailUiState(
    val discussion: ForumDiscussionEntity? = null,
    val isLoadingDetail: Boolean = false,
    val openingAttachmentUrl: String? = null,
    val snackbarMessage: String? = null,
)

class ForumDiscussionDetailViewModel(
    private val discussionId: Long,
    private val repository: MoodleRepository,
    private val attachmentOpener: AttachmentOpener,
    private val settingsRepository: SettingsRepository,
    private val notificationScheduler: AnnouncementNotificationScheduler,
) : ViewModel() {

    private val isLoadingDetail = MutableStateFlow(false)
    private val openingAttachmentUrl = MutableStateFlow<String?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ForumDiscussionDetailUiState> = combine(
        repository.observeForumDiscussion(discussionId),
        isLoadingDetail,
        openingAttachmentUrl,
        snackbarMessage,
    ) { discussion, loading, openingUrl, snackbar ->
        ForumDiscussionDetailUiState(
            discussion = discussion,
            isLoadingDetail = loading,
            openingAttachmentUrl = openingUrl,
            snackbarMessage = snackbar,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ForumDiscussionDetailUiState(),
    )

    init {
        viewModelScope.launch {
            repository.markWatchedForumActivityRead(discussionId)
        }
        loadDetail(forceRefresh = false)
    }

    fun loadDetail(forceRefresh: Boolean = true) {
        if (isLoadingDetail.value) return
        viewModelScope.launch {
            isLoadingDetail.value = true
            repository.loadForumDiscussionDetail(
                discussionId = discussionId,
                forceRefresh = forceRefresh,
            ).onFailure { err ->
                if (forceRefresh) {
                    snackbarMessage.value = err.message ?: "Failed to refresh replies"
                }
            }
            isLoadingDetail.value = false
        }
    }

    fun toggleWatchThread() {
        val current = uiState.value.discussion ?: return
        val nextWatch = !current.watchReplies
        viewModelScope.launch {
            repository.setThreadWatchReplies(discussionId, nextWatch)
            val settings = settingsRepository.currentSettings()
            val enabled = settings.announcementNotificationsEnabled || repository.hasWatchedForumsOrThreads()
            notificationScheduler.syncSchedule(
                enabled = enabled,
                intervalMinutes = settings.announcementCheckIntervalMinutes,
            )
            snackbarMessage.value = if (nextWatch) {
                "Watching this thread for new replies"
            } else {
                "Stopped watching this thread"
            }
        }
    }

    fun openAttachment(activityContext: Context, attachment: AnnouncementAttachment) {
        viewModelScope.launch {
            openingAttachmentUrl.value = attachment.fileUrl
            attachmentOpener.downloadAndOpen(
                activityContext = activityContext,
                discussionId = discussionId,
                attachment = attachment,
            ).onFailure { err ->
                snackbarMessage.value = err.message ?: "Could not open attachment"
            }
            openingAttachmentUrl.value = null
        }
    }

    fun consumeSnackbar() {
        snackbarMessage.value = null
    }

    class Factory(
        private val discussionId: Long,
        private val repository: MoodleRepository,
        private val attachmentOpener: AttachmentOpener,
        private val settingsRepository: SettingsRepository,
        private val notificationScheduler: AnnouncementNotificationScheduler,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ForumDiscussionDetailViewModel(
                discussionId = discussionId,
                repository = repository,
                attachmentOpener = attachmentOpener,
                settingsRepository = settingsRepository,
                notificationScheduler = notificationScheduler,
            ) as T
        }
    }
}
