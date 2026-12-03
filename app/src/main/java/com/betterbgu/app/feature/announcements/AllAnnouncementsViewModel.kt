package com.betterbgu.app.feature.announcements

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.AnnouncementEntity
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.notifications.AttachmentOpener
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

data class AllAnnouncementsUiState(
    val selectedFilter: AllAnnouncementsFilter = AllAnnouncementsFilter.ALL,
    val searchQuery: String = "",
    val announcements: List<AnnouncementEntity> = emptyList(),
    val totalUnreadCount: Int = 0,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
    val activeReaderAnnouncement: AnnouncementEntity? = null,
    val isLoadingDetail: Boolean = false,
    val openingAttachmentUrl: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AllAnnouncementsViewModel(
    private val repository: MoodleRepository,
    private val attachmentOpener: AttachmentOpener,
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(AllAnnouncementsFilter.ALL)
    private val searchQuery = MutableStateFlow("")
    private val isRefreshing = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val activeReaderId = MutableStateFlow<Long?>(null)
    private val isLoadingDetail = MutableStateFlow(false)
    private val openingAttachmentUrl = MutableStateFlow<String?>(null)

    private val sourceFlow = selectedFilter.flatMapLatest { filter ->
        when (filter) {
            AllAnnouncementsFilter.STARRED -> repository.observeStarredCourseAnnouncements()
            AllAnnouncementsFilter.ALL, AllAnnouncementsFilter.UNREAD -> repository.observeAllAnnouncements()
        }
    }

    private data class ReaderState(
        val activeId: Long?,
        val loadingDetail: Boolean,
        val openingAttachment: String?,
    )

    private data class TransientState(
        val filter: AllAnnouncementsFilter,
        val query: String,
        val refreshing: Boolean,
        val error: String?,
        val snackbar: String?,
    )

    private val readerFlow = combine(
        activeReaderId,
        isLoadingDetail,
        openingAttachmentUrl,
    ) { id, loading, opening -> ReaderState(id, loading, opening) }

    private val transientFlow = combine(
        selectedFilter,
        searchQuery,
        isRefreshing,
        errorMessage,
        snackbarMessage,
    ) { f, q, r, e, s -> TransientState(f, q, r, e, s) }

    val uiState: StateFlow<AllAnnouncementsUiState> = combine(
        sourceFlow,
        repository.observeTotalUnreadAnnouncements(),
        transientFlow,
        readerFlow,
    ) { items, totalUnread, ts, reader ->
        val q = ts.query.trim()
        val filtered = items.filter { item ->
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
        val activeItem = reader.activeId?.let { id -> items.firstOrNull { it.discussionId == id } }
        AllAnnouncementsUiState(
            selectedFilter = ts.filter,
            searchQuery = ts.query,
            announcements = filtered,
            totalUnreadCount = totalUnread,
            isRefreshing = ts.refreshing,
            errorMessage = ts.error,
            snackbarMessage = ts.snackbar,
            activeReaderAnnouncement = activeItem,
            isLoadingDetail = reader.loadingDetail,
            openingAttachmentUrl = reader.openingAttachment,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AllAnnouncementsUiState(),
    )

    init {
        refresh(forceAll = false)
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
            repository.refreshMultipleCoursesAnnouncements(
                scope = null,
                isBackgroundSync = false,
                forceAll = forceAll,
            ).onFailure { err ->
                errorMessage.value = err.message ?: "Offline — showing cached announcements"
            }
            isRefreshing.value = false
        }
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
            repository.markAllAnnouncementsRead()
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
        private val repository: MoodleRepository,
        private val attachmentOpener: AttachmentOpener,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AllAnnouncementsViewModel(repository, attachmentOpener) as T
        }
    }
}
