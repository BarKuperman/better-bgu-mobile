package com.betterbgu.app.feature.coursehub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.notifications.AssignmentReminderScheduler
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CourseSectionTileMeta(
    val section: CourseSection,
    val subtitle: String,
    val badgeText: String? = null,
    val isUrgentBadge: Boolean = false,
)

data class NextDueBannerUi(
    val assignId: Long,
    val name: String,
    val dueText: String,
    val countdownText: String,
    val state: AssignmentDisplayState,
)

data class CourseHubUiState(
    val course: CourseEntity? = null,
    val gradeSummaryText: String? = null,
    val nextDueAssignment: NextDueBannerUi? = null,
    val tiles: List<CourseSectionTileMeta> = CourseSection.entries.map {
        CourseSectionTileMeta(section = it, subtitle = "Not synced yet")
    },
    val lastSyncedAtMs: Long = 0L,
    val isRefreshingAll: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

class CourseHubViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val reminderScheduler: AssignmentReminderScheduler,
) : ViewModel() {

    private data class MutableUi(
        val isRefreshingAll: Boolean = false,
        val errorMessage: String? = null,
        val snackbarMessage: String? = null,
    )

    private data class VideosFilesMeta(
        val totalVideos: Int,
        val unwatchedVideos: Int,
        val totalFiles: Int,
        val offlineFiles: Int,
        val lastSyncedMs: Long,
    )

    private data class AssignGradesMeta(
        val assignments: List<AssignmentEntity>,
        val gradeSummaryText: String?,
        val gradedItemsCount: Int,
        val totalGradeItemsCount: Int,
        val lastSyncedMs: Long,
    )

    private data class CommsMeta(
        val totalAnnouncements: Int,
        val unreadAnnouncements: Int,
        val forumsCount: Int,
        val lastSyncedMs: Long,
    )

    private val _ui = MutableStateFlow(MutableUi())

    private val videosFilesFlow = combine(
        repository.observeLecturesForCourse(courseId),
        repository.observeWatchProgressForCourse(courseId),
        repository.observeCourseFiles(courseId),
    ) { lectures, progressList, files ->
        val completedIds = progressList.filter { it.isWatched }.map { it.lectureId }.toSet()
        val unwatched = lectures.count { it.id !in completedIds }
        val offline = files.count { !it.localPath.isNullOrBlank() }
        val synced = maxOf(
            lectures.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            files.maxOfOrNull { it.lastSyncedAt } ?: 0L,
        )
        VideosFilesMeta(
            totalVideos = lectures.size,
            unwatchedVideos = unwatched,
            totalFiles = files.size,
            offlineFiles = offline,
            lastSyncedMs = synced,
        )
    }

    private val assignGradesFlow = combine(
        repository.observeAssignmentsForCourse(courseId),
        repository.observeGradeItemsForCourse(courseId),
        repository.observeGradeSummaryForCourse(courseId),
    ) { assignments, gradeItems, gradeSummary ->
        val visibleGrades = gradeItems.filterNot { it.isHidden }
        val courseTotal = visibleGrades.firstOrNull { it.itemType == "course" }
        val leafItems = visibleGrades.filter { it.itemType != "course" && it.itemType != "category" }
        val gradedItems = leafItems.count { item ->
            item.gradeRaw != null ||
                (item.gradeFormatted.isNotBlank() && item.gradeFormatted != "-" && item.gradeFormatted != "–")
        }
        val summaryText = courseTotal?.gradeFormatted?.takeIf { it.isNotBlank() && it != "-" }
            ?: gradeSummary?.gradeFormatted?.takeIf { it.isNotBlank() && it != "-" }
        val synced = maxOf(
            assignments.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            gradeItems.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            gradeSummary?.lastSyncedAt ?: 0L,
        )
        AssignGradesMeta(
            assignments = assignments,
            gradeSummaryText = summaryText,
            gradedItemsCount = gradedItems,
            totalGradeItemsCount = leafItems.size,
            lastSyncedMs = synced,
        )
    }

    private val commsFlow = combine(
        repository.observeAnnouncementsForCourse(courseId),
        repository.observeUnreadAnnouncementsForCourse(courseId),
        repository.observeCourseForums(courseId),
    ) { announcements, unreadCount, forums ->
        val synced = maxOf(
            announcements.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            forums.maxOfOrNull { it.lastSyncedAt } ?: 0L,
        )
        CommsMeta(
            totalAnnouncements = announcements.size,
            unreadAnnouncements = unreadCount,
            forumsCount = forums.size,
            lastSyncedMs = synced,
        )
    }

    val uiState: StateFlow<CourseHubUiState> = combine(
        repository.observeCourse(courseId),
        videosFilesFlow,
        assignGradesFlow,
        commsFlow,
        _ui,
    ) { course, vf, ag, comms, ui ->
        val now = System.currentTimeMillis()
        val classifiedAssignments = ag.assignments.map { entity ->
            entity to MoodleAssignmentsGradesParsers.classifyAssignmentState(
                submissionStatus = entity.submissionStatus,
                isGraded = entity.isGraded,
                gradeForDisplay = entity.gradeForDisplay,
                dueDateMs = entity.dueDateMs,
                extensionDueDateMs = entity.extensionDueDateMs,
                nowMs = now,
            )
        }

        val overdueCount = classifiedAssignments.count { it.second == AssignmentDisplayState.OVERDUE }
        val dueSoonCount = classifiedAssignments.count { it.second == AssignmentDisplayState.DUE_SOON }
        val openCount = classifiedAssignments.count {
            it.second == AssignmentDisplayState.OVERDUE ||
                it.second == AssignmentDisplayState.DUE_SOON ||
                it.second == AssignmentDisplayState.UPCOMING ||
                it.second == AssignmentDisplayState.DRAFT
        }

        // Next due banner: prioritize earliest upcoming/due-soon unsubmitted assignment, else most recent overdue
        val nextDuePair = classifiedAssignments
            .filter { (entity, state) ->
                entity.effectiveDueDateMs > 0L &&
                    (state == AssignmentDisplayState.DUE_SOON ||
                        state == AssignmentDisplayState.UPCOMING ||
                        state == AssignmentDisplayState.DRAFT)
            }
            .minByOrNull { it.first.effectiveDueDateMs }
            ?: classifiedAssignments
                .filter { (entity, state) ->
                    entity.effectiveDueDateMs > 0L && state == AssignmentDisplayState.OVERDUE
                }
                .maxByOrNull { it.first.effectiveDueDateMs }

        val nextDueBanner = nextDuePair?.let { (entity, state) ->
            NextDueBannerUi(
                assignId = entity.assignId,
                name = entity.name,
                dueText = MoodleAssignmentsGradesParsers.formatDueDate(entity.effectiveDueDateMs),
                countdownText = MoodleAssignmentsGradesParsers.formatDueCountdown(
                    dueDateMs = entity.dueDateMs,
                    extensionDueDateMs = entity.extensionDueDateMs,
                    nowMs = now,
                ),
                state = state,
            )
        }

        val videosSubtitle = when {
            vf.totalVideos == 0 -> "Tap to browse"
            vf.unwatchedVideos > 0 -> "${vf.unwatchedVideos} unwatched · ${vf.totalVideos} total"
            else -> "${vf.totalVideos} watched"
        }

        val filesSubtitle = when {
            vf.totalFiles == 0 -> "Tap to browse"
            vf.offlineFiles > 0 -> "${vf.totalFiles} files · ${vf.offlineFiles} offline"
            else -> "${vf.totalFiles} files"
        }

        val assignSubtitle = when {
            ag.assignments.isEmpty() -> "Tap to sync"
            openCount > 0 -> "$openCount open · ${ag.assignments.size} total"
            else -> "${ag.assignments.size} completed"
        }
        val assignBadge = when {
            overdueCount > 0 -> "$overdueCount overdue"
            dueSoonCount > 0 -> "$dueSoonCount due soon"
            else -> null
        }

        val gradesSubtitle = when {
            ag.gradeSummaryText != null -> "Total: ${ag.gradeSummaryText}"
            ag.totalGradeItemsCount > 0 -> "${ag.gradedItemsCount}/${ag.totalGradeItemsCount} graded"
            else -> "Tap to sync"
        }

        val annSubtitle = when {
            comms.totalAnnouncements == 0 -> "Tap to browse"
            comms.unreadAnnouncements > 0 -> "${comms.unreadAnnouncements} unread"
            else -> "${comms.totalAnnouncements} posts"
        }

        val forumsSubtitle = when {
            comms.forumsCount == 0 -> "Tap to browse"
            comms.forumsCount == 1 -> "1 discussion forum"
            else -> "${comms.forumsCount} forums"
        }

        val tiles = listOf(
            CourseSectionTileMeta(
                section = CourseSection.VIDEOS,
                subtitle = videosSubtitle,
                badgeText = vf.unwatchedVideos.takeIf { it > 0 }?.let { if (it > 99) "99+" else "$it" },
            ),
            CourseSectionTileMeta(
                section = CourseSection.FILES,
                subtitle = filesSubtitle,
            ),
            CourseSectionTileMeta(
                section = CourseSection.ASSIGNMENTS,
                subtitle = assignSubtitle,
                badgeText = assignBadge,
                isUrgentBadge = overdueCount > 0 || dueSoonCount > 0,
            ),
            CourseSectionTileMeta(
                section = CourseSection.GRADES,
                subtitle = gradesSubtitle,
                badgeText = ag.gradeSummaryText,
            ),
            CourseSectionTileMeta(
                section = CourseSection.ANNOUNCEMENTS,
                subtitle = annSubtitle,
                badgeText = comms.unreadAnnouncements.takeIf { it > 0 }?.let { if (it > 99) "99+" else "$it" },
                isUrgentBadge = comms.unreadAnnouncements > 0,
            ),
            CourseSectionTileMeta(
                section = CourseSection.FORUMS,
                subtitle = forumsSubtitle,
            ),
        )

        CourseHubUiState(
            course = course,
            gradeSummaryText = ag.gradeSummaryText,
            nextDueAssignment = nextDueBanner,
            tiles = tiles,
            lastSyncedAtMs = maxOf(vf.lastSyncedMs, ag.lastSyncedMs, comms.lastSyncedMs),
            isRefreshingAll = ui.isRefreshingAll,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CourseHubUiState(),
    )

    fun refreshEverything() {
        if (_ui.value.isRefreshingAll) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshingAll = true, errorMessage = null) }
            repository.refreshEverythingForCourse(courseId).fold(
                onSuccess = { summary ->
                    if (settingsRepository.currentSettings().assignmentRemindersEnabled) {
                        reminderScheduler.triggerLocalCheckNow()
                    }
                    val parts = buildList {
                        add("${summary.lecturesCount} videos")
                        add("${summary.filesCount} files")
                        add("${summary.assignmentsCount} assignments")
                        if (summary.gradesCount > 0) add("${summary.gradesCount} grades")
                    }.joinToString(" · ")
                    val suffix = if (summary.partialFailures > 0) " (partial)" else ""
                    _ui.update {
                        it.copy(
                            isRefreshingAll = false,
                            snackbarMessage = "Synced $parts$suffix",
                        )
                    }
                },
                onFailure = { err ->
                    _ui.update {
                        it.copy(
                            isRefreshingAll = false,
                            errorMessage = err.message ?: "Failed to refresh course",
                        )
                    }
                },
            )
        }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarMessage = null) }
    }

    fun dismissError() {
        _ui.update { it.copy(errorMessage = null) }
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
        private val settingsRepository: SettingsRepository,
        private val reminderScheduler: AssignmentReminderScheduler,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseHubViewModel(courseId, repository, settingsRepository, reminderScheduler) as T
        }
    }
}
