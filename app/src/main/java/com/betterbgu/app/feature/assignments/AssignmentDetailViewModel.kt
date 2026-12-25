package com.betterbgu.app.feature.assignments

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.notifications.AttachmentOpener
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AssignmentDetailUiState(
    val assignment: AssignmentEntity? = null,
    val isRefreshing: Boolean = false,
    val loadError: AppError? = null,
    val openingAttachmentUrl: String? = null,
    val snackbarEvent: AppSnackbarEvent? = null,
)

class AssignmentDetailViewModel(
    private val assignId: Long,
    private val repository: MoodleRepository,
    private val attachmentOpener: AttachmentOpener,
) : ViewModel() {

    private data class MutableUi(
        val isRefreshing: Boolean = false,
        val loadError: AppError? = null,
        val openingAttachmentUrl: String? = null,
        val snackbarEvent: AppSnackbarEvent? = null,
    )

    private val _ui = MutableStateFlow(MutableUi())

    val uiState: StateFlow<AssignmentDetailUiState> = combine(
        repository.observeAssignment(assignId),
        _ui,
    ) { entity, ui ->
        AssignmentDetailUiState(
            assignment = entity,
            isRefreshing = ui.isRefreshing,
            loadError = ui.loadError,
            openingAttachmentUrl = ui.openingAttachmentUrl,
            snackbarEvent = ui.snackbarEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AssignmentDetailUiState(),
    )

    init {
        refreshIfNeeded()
    }

    private fun refreshIfNeeded() {
        viewModelScope.launch {
            val current = uiState.value.assignment
            if (current == null || current.statusSyncedAt <= 0L) {
                refresh()
            }
        }
    }

    fun refresh() {
        if (_ui.value.isRefreshing) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshing = true, loadError = null) }
            repository.refreshAssignmentDetail(assignId)
                .onSuccess {
                    _ui.update { it.copy(isRefreshing = false, loadError = null) }
                }
                .onFailure { err ->
                    val hasCached = uiState.value.assignment != null
                    val mapped = AppErrorMapper.from(
                        throwable = err,
                        fallback = "Could not refresh assignment status.",
                        hasCachedData = hasCached,
                    )
                    _ui.update {
                        it.copy(
                            isRefreshing = false,
                            loadError = if (hasCached) null else mapped,
                            snackbarEvent = if (hasCached) AppSnackbarEvent(mapped.message) else null,
                        )
                    }
                }
        }
    }

    fun openAttachment(activityContext: Context, attachment: AnnouncementAttachment) {
        viewModelScope.launch {
            _ui.update { it.copy(openingAttachmentUrl = attachment.fileUrl) }
            attachmentOpener.downloadAndOpen(
                activityContext = activityContext,
                discussionId = assignId,
                attachment = attachment,
            ).onFailure { err ->
                _ui.update {
                    it.copy(
                        snackbarEvent = AppSnackbarEvent(
                            AppErrorMapper.message(
                                throwable = err,
                                fallback = "Could not open attachment.",
                                source = ErrorSource.FILE,
                            ),
                        ),
                    )
                }
            }
            _ui.update { it.copy(openingAttachmentUrl = null) }
        }
    }

    fun toggleMute() {
        val current = uiState.value.assignment ?: return
        val previousMuted = current.isMuted
        val nextMuted = !previousMuted
        viewModelScope.launch {
            repository.setAssignmentMuted(current.assignId, nextMuted)
            _ui.update {
                it.copy(
                    snackbarEvent = AppSnackbarEvent(
                        message = if (nextMuted) "Assignment muted" else "Assignment unmuted",
                        actionLabel = "Undo",
                        onAction = {
                            viewModelScope.launch {
                                repository.setAssignmentMuted(current.assignId, previousMuted)
                            }
                        },
                    ),
                )
            }
        }
    }

    fun addToCalendar(activityContext: Context) {
        val current = uiState.value.assignment ?: return
        com.betterbgu.app.core.calendar.CalendarExportHelper.openInsertEventIntent(
            activityContext = activityContext,
            assignment = current,
        ).onFailure { err ->
            _ui.update {
                it.copy(
                    snackbarEvent = AppSnackbarEvent(
                        AppErrorMapper.message(
                            throwable = err,
                            fallback = "Could not open calendar app.",
                            source = ErrorSource.CALENDAR,
                        ),
                    ),
                )
            }
        }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarEvent = null) }
    }

    class Factory(
        private val assignId: Long,
        private val repository: MoodleRepository,
        private val attachmentOpener: AttachmentOpener,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AssignmentDetailViewModel(assignId, repository, attachmentOpener) as T
        }
    }
}
