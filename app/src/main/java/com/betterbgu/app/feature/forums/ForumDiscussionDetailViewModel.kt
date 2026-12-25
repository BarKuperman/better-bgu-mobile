package com.betterbgu.app.feature.forums

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.ForumDiscussionEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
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
    val loadError: AppError? = null,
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
    private val loadError = MutableStateFlow<AppError?>(null)
    private val openingAttachmentUrl = MutableStateFlow<String?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ForumDiscussionDetailUiState> = combine(
        repository.observeForumDiscussion(discussionId),
        isLoadingDetail,
        loadError,
        openingAttachmentUrl,
        snackbarMessage,
    ) { discussion, loading, err, openingUrl, snackbar ->
        ForumDiscussionDetailUiState(
            discussion = discussion,
            isLoadingDetail = loading,
            loadError = err,
            openingAttachmentUrl = openingUrl,
            snackbarMessage = snackbar,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ForumDiscussionDetailUiState(isLoadingDetail = true),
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
            loadError.value = null
            repository.loadForumDiscussionDetail(
                discussionId = discussionId,
                forceRefresh = forceRefresh,
            ).onFailure { err ->
                val hasCached = uiState.value.discussion != null
                val mapped = AppErrorMapper.from(
                    throwable = err,
                    fallback = "Could not load replies.",
                    hasCachedData = hasCached,
                )
                if (!hasCached) {
                    loadError.value = mapped
                } else if (forceRefresh) {
                    snackbarMessage.value = mapped.message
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
            val enabled = settings.forumNotificationsEnabled && repository.hasWatchedForumsOrThreads()
            notificationScheduler.syncForumsSchedule(
                enabled = enabled,
                intervalMinutes = settings.forumCheckIntervalMinutes,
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
                snackbarMessage.value = AppErrorMapper.message(
                    throwable = err,
                    fallback = "Could not open attachment.",
                    source = ErrorSource.FILE,
                )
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
