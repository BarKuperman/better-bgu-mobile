package com.betterbgu.app.feature.quizzes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.QuizEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.network.MoodleQuizParsers
import com.betterbgu.app.core.network.QuizDisplayState
import com.betterbgu.app.core.notifications.AssignmentReminderScheduler
import com.betterbgu.app.core.repository.CourseSectionSyncRules
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class QuizFilter(val label: String) {
    ALL("All"),
    OPEN("Open"),
    IN_PROGRESS("In Progress"),
    COMPLETED("Completed"),
    CLOSED("Closed"),
    MUTED("Muted"),
}

data class QuizRowUi(
    val entity: QuizEntity,
    val state: QuizDisplayState,
    val closeText: String,
    val countdownText: String,
    val timeLimitText: String,
    val attemptsText: String,
    val courseAccentColorHex: String? = null,
)

data class CourseQuizzesUiState(
    val isInitialLoading: Boolean = true,
    val items: List<QuizRowUi> = emptyList(),
    val filter: QuizFilter = QuizFilter.ALL,
    val counts: Map<QuizFilter, Int> = emptyMap(),
    val lastSyncedAtMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val error: AppError? = null,
    val snackbarEvent: AppSnackbarEvent? = null,
)

class CourseQuizzesViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val reminderScheduler: AssignmentReminderScheduler,
) : ViewModel() {

    private data class MutableUi(
        val filter: QuizFilter = QuizFilter.ALL,
        val isRefreshing: Boolean = false,
        val error: AppError? = null,
        val snackbarEvent: AppSnackbarEvent? = null,
    )

    private val _ui = MutableStateFlow(MutableUi())
    private var autoRefreshTriggered = false

    val uiState: StateFlow<CourseQuizzesUiState> = combine(
        repository.observeQuizzesForCourse(courseId),
        repository.observeCourse(courseId),
        repository.observeSectionLastSyncedAt(courseId, "quizzes"),
        _ui,
    ) { quizzes, course, sectionSyncedAt, ui ->
        val now = System.currentTimeMillis()
        val accentHex = course?.accentColorHex
        val mapped = quizzes.map { entity ->
            val state = MoodleQuizParsers.classifyQuizState(
                hasInProgressAttempt = entity.hasInProgressAttempt,
                attemptCount = entity.attemptCount,
                maxAttempts = entity.maxAttempts,
                latestAttemptState = entity.latestAttemptState,
                bestGradeRaw = entity.bestGradeRaw,
                bestGradeFormatted = entity.bestGradeFormatted,
                timeOpenMs = entity.timeOpenMs,
                timeCloseMs = entity.timeCloseMs,
                nowMs = now,
            )
            QuizRowUi(
                entity = entity,
                state = state,
                closeText = MoodleAssignmentsGradesParsers.formatDueDate(entity.timeCloseMs),
                countdownText = MoodleQuizParsers.formatCloseCountdown(entity.timeCloseMs, now),
                timeLimitText = MoodleQuizParsers.formatTimeLimit(entity.timeLimitSec),
                attemptsText = MoodleQuizParsers.formatAttemptsSummary(entity.attemptCount, entity.maxAttempts),
                courseAccentColorHex = accentHex,
            )
        }

        val active = mapped.filterNot { it.entity.isMuted }
        val muted = mapped.filter { it.entity.isMuted }
        val openItems = active.filter {
            it.state == QuizDisplayState.DUE_SOON ||
                it.state == QuizDisplayState.UPCOMING ||
                it.state == QuizDisplayState.OPEN ||
                it.state == QuizDisplayState.NOT_YET_OPEN
        }
        val inProgressItems = active.filter { it.state == QuizDisplayState.IN_PROGRESS }
        val completedItems = active.filter {
            it.state == QuizDisplayState.COMPLETED || it.state == QuizDisplayState.GRADED
        }
        val closedItems = active.filter { it.state == QuizDisplayState.CLOSED }

        val counts = mapOf(
            QuizFilter.ALL to active.size,
            QuizFilter.OPEN to openItems.size,
            QuizFilter.IN_PROGRESS to inProgressItems.size,
            QuizFilter.COMPLETED to completedItems.size,
            QuizFilter.CLOSED to closedItems.size,
            QuizFilter.MUTED to muted.size,
        )

        val visible = when (ui.filter) {
            QuizFilter.ALL -> active
            QuizFilter.OPEN -> openItems
            QuizFilter.IN_PROGRESS -> inProgressItems
            QuizFilter.COMPLETED -> completedItems
            QuizFilter.CLOSED -> closedItems
            QuizFilter.MUTED -> muted
        }.sortedWith(
            compareBy<QuizRowUi>(
                {
                    when (it.state) {
                        QuizDisplayState.IN_PROGRESS -> 0
                        QuizDisplayState.DUE_SOON -> 1
                        QuizDisplayState.UPCOMING -> 2
                        QuizDisplayState.OPEN -> 3
                        QuizDisplayState.NOT_YET_OPEN -> 4
                        QuizDisplayState.GRADED, QuizDisplayState.COMPLETED -> 5
                        QuizDisplayState.CLOSED -> 6
                    }
                },
                { if (it.entity.timeCloseMs > 0L) it.entity.timeCloseMs else Long.MAX_VALUE },
                { it.entity.quizId },
            ),
        )

        CourseQuizzesUiState(
            isInitialLoading = false,
            items = visible,
            filter = ui.filter,
            counts = counts,
            lastSyncedAtMs = maxOf(sectionSyncedAt, quizzes.maxOfOrNull { it.lastSyncedAt } ?: 0L),
            isRefreshing = ui.isRefreshing,
            error = ui.error,
            snackbarEvent = ui.snackbarEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CourseQuizzesUiState(),
    )

    fun setFilter(filter: QuizFilter) {
        _ui.update { it.copy(filter = filter) }
    }

    fun toggleMute(entity: QuizEntity) {
        val nextMuted = !entity.isMuted
        viewModelScope.launch {
            repository.setQuizMuted(entity.quizId, nextMuted)
            _ui.update {
                it.copy(
                    snackbarEvent = AppSnackbarEvent(
                        message = if (nextMuted) "Muted \"${entity.name}\"" else "Unmuted \"${entity.name}\"",
                        actionLabel = "Undo",
                        onAction = {
                            viewModelScope.launch {
                                repository.setQuizMuted(entity.quizId, !nextMuted)
                            }
                        },
                    ),
                )
            }
        }
    }

    fun refreshIfStale() {
        if (autoRefreshTriggered) return
        autoRefreshTriggered = true
        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "quizzes")
            if (CourseSectionSyncRules.isStale(lastSynced, System.currentTimeMillis())) {
                refresh()
            }
        }
    }

    fun refresh() {
        if (_ui.value.isRefreshing) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshing = true, error = null) }
            repository.refreshCourseQuizzes(courseId = courseId, refreshStatuses = true)
                .onSuccess { summary ->
                    if (settingsRepository.currentSettings().assignmentRemindersEnabled) {
                        reminderScheduler.triggerLocalCheckNow()
                    }
                    _ui.update {
                        it.copy(
                            isRefreshing = false,
                            snackbarEvent = AppSnackbarEvent(
                                if (summary.totalCount == 0) {
                                    "No quizzes found in this course"
                                } else {
                                    "Synced ${summary.totalCount} quiz${if (summary.totalCount == 1) "" else "zes"}"
                                },
                            ),
                        )
                    }
                }
                .onFailure { err ->
                    val hasCached = (uiState.value.counts[QuizFilter.ALL] ?: 0) > 0 ||
                        (uiState.value.counts[QuizFilter.MUTED] ?: 0) > 0
                    _ui.update {
                        it.copy(
                            isRefreshing = false,
                            error = AppErrorMapper.from(
                                throwable = err,
                                fallback = "Could not refresh quizzes.",
                                hasCachedData = hasCached,
                            ),
                        )
                    }
                }
        }
    }

    fun dismissError() {
        _ui.update { it.copy(error = null) }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarEvent = null) }
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
        private val settingsRepository: SettingsRepository,
        private val reminderScheduler: AssignmentReminderScheduler,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseQuizzesViewModel(
                courseId = courseId,
                repository = repository,
                settingsRepository = settingsRepository,
                reminderScheduler = reminderScheduler,
            ) as T
        }
    }
}
