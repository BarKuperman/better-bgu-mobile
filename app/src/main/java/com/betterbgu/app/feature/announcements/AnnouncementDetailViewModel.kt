package com.betterbgu.app.feature.announcements

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.AnnouncementEntity
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.notifications.AttachmentOpener
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AnnouncementDetailUiState(
    val announcement: AnnouncementEntity? = null,
    val isLoadingDetail: Boolean = true,
    val unreadBeforeOpen: AnnouncementEntity? = null,
    val openingAttachmentUrl: String? = null,
    val snackbarMessage: String? = null,
)

class AnnouncementDetailViewModel(
    private val discussionId: Long,
    private val repository: MoodleRepository,
    private val attachmentOpener: AttachmentOpener,
) : ViewModel() {

    private val isLoadingDetail = MutableStateFlow(true)
    private var unreadBeforeOpen: AnnouncementEntity? = null
    private val openingAttachmentUrl = MutableStateFlow<String?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AnnouncementDetailUiState> = combine(
        repository.observeAnnouncement(discussionId),
        isLoadingDetail,
        openingAttachmentUrl,
        snackbarMessage,
    ) { item, loading, opening, snack ->
        AnnouncementDetailUiState(
            announcement = item,
            unreadBeforeOpen = unreadBeforeOpen,
            isLoadingDetail = loading,
            openingAttachmentUrl = opening,
            snackbarMessage = snack,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AnnouncementDetailUiState(isLoadingDetail = true),
    )

    init {
        loadDetail(opening = true)
    }

    fun loadDetail() = loadDetail(opening = false)

    private fun loadDetail(opening: Boolean) {
        viewModelScope.launch {
            if (opening) {
                unreadBeforeOpen = repository.openAnnouncement(discussionId)?.takeIf { !it.isRead && it.replyAlert }
            }
            isLoadingDetail.value = true
            repository.loadAnnouncementDetailIfNeeded(discussionId).onFailure { err ->
                snackbarMessage.value = err.message ?: "Could not load full announcement"
            }
            isLoadingDetail.value = false
        }
    }

    fun openAttachment(activityContext: Context, attachment: AnnouncementAttachment) {
        if (openingAttachmentUrl.value != null) return
        viewModelScope.launch {
            openingAttachmentUrl.value = attachment.fileUrl
            attachmentOpener.downloadAndOpen(activityContext, discussionId, attachment).onFailure { err ->
                snackbarMessage.value = "Failed to open attachment: ${err.message}"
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
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AnnouncementDetailViewModel(discussionId, repository, attachmentOpener) as T
        }
    }
}
