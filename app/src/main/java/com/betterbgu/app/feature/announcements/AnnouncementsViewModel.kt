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

data class CourseAnnouncementsUiState(
    val announcements: List<AnnouncementEntity> = emptyList(),
    val unreadCount: Int = 0,
    val searchQuery: String = "",
    val unreadOnly: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
    val activeReaderId: Long? = null,
    val activeReaderAnnouncement: AnnouncementEntity? = null,
    val isLoadingDetail: Boolean = false,
    val openingAttachmentUrl: String? = null,
)

class AnnouncementsViewModel(
    private val courseId: Long,
    private val initialDiscussionId: Long?,
    private val repository: MoodleRepository,
    private val attachmentOpener: AttachmentOpener,
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val unreadOnly = MutableStateFlow(false)
    private val isRefreshing = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val activeReaderId = MutableStateFlow<Long?>(initialDiscussionId)
    private val isLoadingDetail = MutableStateFlow(false)
    private val openingAttachmentUrl = MutableStateFlow<String?>(null)

    private data class ReaderState(
        val activeId: Long?,
        val loadingDetail: Boolean,
        val openingAttachment: String?,
    )

    private data class FilterTransient(
        val query: String,
        val unreadOnly: Boolean,
        val refreshing: Boolean,
        val error: String?,
        val snackbar: String?,
    )

    private val readerFlow = combine(
        activeReaderId,
        isLoadingDetail,
        openingAttachmentUrl,
    ) { id, loading, opening -> ReaderState(id, loading, opening) }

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
        readerFlow,
    ) { allItems, unreadCount, ft, reader ->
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
        val activeItem = reader.activeId?.let { id -> allItems.firstOrNull { it.discussionId == id } }
        CourseAnnouncementsUiState(
            announcements = filtered,
            unreadCount = unreadCount,
            searchQuery = ft.query,
            unreadOnly = ft.unreadOnly,
            isRefreshing = ft.refreshing,
            errorMessage = ft.error,
            snackbarMessage = ft.snackbar,
            activeReaderId = reader.activeId,
            activeReaderAnnouncement = activeItem,
            isLoadingDetail = reader.loadingDetail,
            openingAttachmentUrl = reader.openingAttachment,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CourseAnnouncementsUiState(),
    )

    init {
        refresh()
        if (initialDiscussionId != null && initialDiscussionId > 0L) {
            openAnnouncement(initialDiscussionId)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            isRefreshing.value = true
            errorMessage.value = null
            repository.refreshCourseAnnouncements(courseId, isBackgroundSync = false).onFailure { err ->
                errorMessage.value = err.message ?: "Offline — showing cached announcements"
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

    fun openAnnouncement(discussionId: Long) {
        activeReaderId.value = discussionId
        viewModelScope.launch {
            repository.markAnnouncementRead(discussionId)
            isLoadingDetail.value = true
            repository.loadAnnouncementDetailIfNeeded(discussionId).onFailure { err ->
                snackbarMessage.value = err.message ?: "Could not load full announcement"
            }
            isLoadingDetail.value = false
        }
    }

    fun closeReader() {
        activeReaderId.value = null
    }

    fun markAllRead() {
        viewModelScope.launch {
            repository.markAllAnnouncementsReadForCourse(courseId)
            snackbarMessage.value = "All announcements marked as read"
        }
    }

    fun openAttachment(activityContext: Context, discussionId: Long, attachment: AnnouncementAttachment) {
        if (openingAttachmentUrl.value != null) return
        viewModelScope.launch {
            openingAttachmentUrl.value = attachment.fileUrl
            attachmentOpener.downloadAndOpen(activityContext, discussionId, attachment).onFailure { err ->
                snackbarMessage.value = "Failed to open attachment: ${err.message}"
            }
            openingAttachmentUrl.value = null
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
        private val initialDiscussionId: Long?,
        private val repository: MoodleRepository,
        private val attachmentOpener: AttachmentOpener,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AnnouncementsViewModel(courseId, initialDiscussionId, repository, attachmentOpener) as T
        }
    }
}
