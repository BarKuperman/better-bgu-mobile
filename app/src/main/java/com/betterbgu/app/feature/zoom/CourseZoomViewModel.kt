package com.betterbgu.app.feature.zoom

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.CoursePageModuleEntity
import com.betterbgu.app.core.database.CoursePageSectionEntity
import com.betterbgu.app.core.database.ZoomMeetingEntity
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.network.MoodleZoomParsers
import com.betterbgu.app.core.network.ZoomMeetingState
import com.betterbgu.app.core.repository.CourseSectionSyncRules
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ZoomMeetingRowUi(
    val entity: ZoomMeetingEntity,
    val state: ZoomMeetingState,
    val timeRangeText: String,
    val durationText: String,
    val countdownText: String,
    val meetingIdDisplay: String?,
)

data class ZoomActivityGroupUi(
    val cmId: Long,
    val activityName: String,
    val activityUrl: String,
    val meetings: List<ZoomMeetingRowUi>,
)

data class DirectZoomLinkUi(
    val cmId: Long,
    val title: String,
    val sectionName: String,
    val url: String,
    val linkPreview: String,
    val descriptionPreview: String,
    val meetingIdDisplay: String?,
)

data class CourseZoomUiState(
    val isInitialLoading: Boolean = true,
    val courseName: String = "",
    val courseAccentColorHex: String? = null,
    val courseId: Long? = null,
    val scheduledGroups: List<ZoomActivityGroupUi> = emptyList(),
    val directLinks: List<DirectZoomLinkUi> = emptyList(),
    val totalScheduledVisible: Int = 0,
    val totalActiveScheduled: Int = 0,
    val hiddenPastCount: Int = 0,
    val totalDirectLinks: Int = 0,
    val hasZoomActivityModule: Boolean = false,
    val primaryZoomActivityUrl: String? = null,
    val searchQuery: String = "",
    val showPastMeetings: Boolean = false,
    val hasSyncedBefore: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
) {
    val totalUnfilteredItems: Int
        get() = totalActiveScheduled + hiddenPastCount + totalDirectLinks
}

class CourseZoomViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
) : ViewModel() {

    private data class CourseContextMeta(
        val course: CourseEntity?,
        val modules: List<CoursePageModuleEntity>,
        val sectionsByKey: Map<String, CoursePageSectionEntity>,
    )

    private data class LocalUi(
        val searchQuery: String = "",
        val showPastMeetings: Boolean = false,
        val isRefreshing: Boolean = false,
        val hasAttemptedSyncInSession: Boolean = false,
        val lastSessionSyncedAtMs: Long = 0L,
        val errorMessage: String? = null,
        val snackbarMessage: String? = null,
    )

    private val localUi = MutableStateFlow(LocalUi())
    private var lastAutoRefreshAttemptMs: Long = 0L

    private val courseContextFlow = combine(
        repository.observeCourse(courseId),
        repository.observeCoursePageModules(courseId),
        repository.observeCoursePageSections(courseId),
    ) { course, modules, sections ->
        CourseContextMeta(
            course = course,
            modules = modules,
            sectionsByKey = sections.associateBy { it.sectionKey },
        )
    }

    val uiState: StateFlow<CourseZoomUiState> = combine(
        repository.observeZoomMeetings(courseId),
        courseContextFlow,
        repository.observeSectionLastSyncedAt(courseId, "zoom"),
        localUi,
    ) { meetings, meta, sectionSyncedAt, ui ->
        val nowMs = System.currentTimeMillis()
        val query = ui.searchQuery.trim()

        val zoomActivityModules = meta.modules.filter {
            it.modName.equals("zoom", ignoreCase = true) && it.cmId > 0L
        }
        val primaryZoomUrl = zoomActivityModules.firstOrNull()?.let { mod ->
            mod.moduleViewUrl.takeIf { it.isNotBlank() }
                ?: "${MoodleHttpClient.BASE_URL}/mod/zoom/view.php?id=${mod.cmId}"
        } ?: meetings.firstOrNull()?.activityUrl?.takeIf { it.isNotBlank() }

        val mappedMeetings = meetings.map { entity ->
            val state = MoodleZoomParsers.classifyMeetingState(
                startTimeEpochMs = entity.startTimeEpochMs,
                durationMinutes = entity.durationMinutes,
                nowMs = nowMs,
            )
            ZoomMeetingRowUi(
                entity = entity,
                state = state,
                timeRangeText = MoodleZoomParsers.formatMeetingTimeRange(
                    startTimeEpochMs = entity.startTimeEpochMs,
                    durationMinutes = entity.durationMinutes,
                    fallbackText = entity.startTimeText,
                ),
                durationText = MoodleZoomParsers.formatDuration(entity.durationMinutes),
                countdownText = MoodleZoomParsers.formatMeetingCountdown(
                    startTimeEpochMs = entity.startTimeEpochMs,
                    durationMinutes = entity.durationMinutes,
                    nowMs = nowMs,
                ),
                meetingIdDisplay = MoodleZoomParsers.extractZoomMeetingId(entity.joinUrl),
            )
        }

        val pastCount = mappedMeetings.count { it.state == ZoomMeetingState.PAST }
        val activeCount = mappedMeetings.size - pastCount

        val visibleMeetings = mappedMeetings
            .filter { row ->
                if (!ui.showPastMeetings && row.state == ZoomMeetingState.PAST) return@filter false
                if (query.isEmpty()) return@filter true
                row.entity.topic.contains(query, ignoreCase = true) ||
                    row.entity.host.contains(query, ignoreCase = true) ||
                    row.entity.modeText.contains(query, ignoreCase = true) ||
                    row.entity.activityName.contains(query, ignoreCase = true) ||
                    row.entity.startTimeText.contains(query, ignoreCase = true)
            }
            .sortedWith(
                compareBy<ZoomMeetingRowUi>(
                    {
                        when (it.state) {
                            ZoomMeetingState.LIVE -> 0
                            ZoomMeetingState.STARTING_SOON -> 1
                            ZoomMeetingState.TODAY -> 2
                            ZoomMeetingState.UPCOMING -> 3
                            ZoomMeetingState.UNSCHEDULED -> 4
                            ZoomMeetingState.PAST -> 5
                        }
                    },
                    { if (it.entity.startTimeEpochMs > 0L) it.entity.startTimeEpochMs else Long.MAX_VALUE },
                    { it.entity.cmId },
                    { it.entity.sortOrder },
                ),
            )

        val groups = visibleMeetings
            .groupBy { it.entity.cmId }
            .map { (cmId, rows) ->
                val first = rows.first().entity
                ZoomActivityGroupUi(
                    cmId = cmId,
                    activityName = first.activityName.ifBlank { "Zoom Links" },
                    activityUrl = first.activityUrl.ifBlank {
                        "${MoodleHttpClient.BASE_URL}/mod/zoom/view.php?id=$cmId"
                    },
                    meetings = rows,
                )
            }

        val allDirectLinks = meta.modules
            .filter { mod ->
                MoodleZoomParsers.isDirectZoomCourseModule(
                    modName = mod.modName,
                    name = mod.name,
                    destinationUrl = mod.destinationUrl,
                    moduleViewUrl = mod.moduleViewUrl,
                )
            }
            .map { mod ->
                val targetUrl = mod.destinationUrl?.takeIf { it.isNotBlank() } ?: mod.moduleViewUrl
                val sectionName = meta.sectionsByKey[mod.sectionKey]?.name.orEmpty()
                val descPreview = if (mod.descriptionHtml.isNotBlank()) {
                    MoodleAnnouncementParsers.extractPlainPreview(mod.descriptionHtml, maxLength = 220)
                } else {
                    ""
                }
                DirectZoomLinkUi(
                    cmId = mod.cmId,
                    title = mod.name.ifBlank { "Zoom Link" },
                    sectionName = sectionName,
                    url = targetUrl,
                    linkPreview = MoodleZoomParsers.formatLinkPreview(targetUrl),
                    descriptionPreview = descPreview,
                    meetingIdDisplay = MoodleZoomParsers.extractZoomMeetingId(targetUrl),
                )
            }

        val visibleDirectLinks = if (query.isEmpty()) {
            allDirectLinks
        } else {
            allDirectLinks.filter { link ->
                link.title.contains(query, ignoreCase = true) ||
                    link.sectionName.contains(query, ignoreCase = true) ||
                    link.descriptionPreview.contains(query, ignoreCase = true) ||
                    link.linkPreview.contains(query, ignoreCase = true)
            }
        }

        val lastUpdated = maxOf(
            meetings.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            sectionSyncedAt,
            ui.lastSessionSyncedAtMs,
        )

        CourseZoomUiState(
            isInitialLoading = false,
            courseName = meta.course?.fullname.orEmpty(),
            courseAccentColorHex = meta.course?.accentColorHex,
            courseId = courseId,
            scheduledGroups = groups,
            directLinks = visibleDirectLinks,
            totalScheduledVisible = visibleMeetings.size,
            totalActiveScheduled = activeCount,
            hiddenPastCount = pastCount,
            totalDirectLinks = allDirectLinks.size,
            hasZoomActivityModule = zoomActivityModules.isNotEmpty(),
            primaryZoomActivityUrl = primaryZoomUrl,
            searchQuery = ui.searchQuery,
            showPastMeetings = ui.showPastMeetings,
            hasSyncedBefore = meetings.isNotEmpty() || sectionSyncedAt > 0L || ui.hasAttemptedSyncInSession,
            lastUpdatedMs = lastUpdated,
            isRefreshing = ui.isRefreshing,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CourseZoomUiState(),
    )

    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshAttemptMs < 30_000L) return
        lastAutoRefreshAttemptMs = now
        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "zoom")
            if (CourseSectionSyncRules.isStale(lastSynced, System.currentTimeMillis())) {
                performRefresh(forceCoursePage = false, silent = true)
            }
        }
    }

    fun refresh() {
        performRefresh(forceCoursePage = true, silent = false)
    }

    private fun performRefresh(forceCoursePage: Boolean, silent: Boolean) {
        if (localUi.value.isRefreshing) return
        viewModelScope.launch {
            localUi.update { it.copy(isRefreshing = true, errorMessage = null) }
            repository.refreshCourseZoomLinks(
                courseId = courseId,
                forceRefreshCoursePage = forceCoursePage,
            ).fold(
                onSuccess = { summary ->
                    val msg = if (silent) {
                        null
                    } else {
                        buildList {
                            if (summary.meetingsCount > 0) {
                                add("${summary.meetingsCount} meeting${if (summary.meetingsCount == 1) "" else "s"}")
                            }
                            if (summary.directLinksCount > 0) {
                                add("${summary.directLinksCount} course link${if (summary.directLinksCount == 1) "" else "s"}")
                            }
                        }.takeIf { it.isNotEmpty() }
                            ?.joinToString(" · ")
                            ?.let { "Synced $it" }
                            ?: "No Zoom links found in this course"
                    }
                    localUi.update {
                        it.copy(
                            isRefreshing = false,
                            hasAttemptedSyncInSession = true,
                            lastSessionSyncedAtMs = System.currentTimeMillis(),
                            snackbarMessage = msg ?: it.snackbarMessage,
                        )
                    }
                },
                onFailure = { err ->
                    val hasCached = uiState.value.scheduledGroups.isNotEmpty() || uiState.value.directLinks.isNotEmpty()
                    localUi.update {
                        it.copy(
                            isRefreshing = false,
                            hasAttemptedSyncInSession = true,
                            errorMessage = com.betterbgu.app.core.error.AppErrorMapper.message(
                                throwable = err,
                                fallback = "Could not load Zoom links.",
                                hasCachedData = hasCached,
                            ),
                        )
                    }
                },
            )
        }
    }

    fun onSearchQueryChange(query: String) {
        localUi.update { it.copy(searchQuery = query) }
    }

    fun toggleShowPastMeetings() {
        localUi.update { it.copy(showPastMeetings = !it.showPastMeetings) }
    }

    fun showSnackbar(message: String) {
        localUi.update { it.copy(snackbarMessage = message) }
    }

    fun dismissError() {
        localUi.update { it.copy(errorMessage = null) }
    }

    fun consumeSnackbar() {
        localUi.update { it.copy(snackbarMessage = null) }
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseZoomViewModel(
                courseId = courseId,
                repository = repository,
            ) as T
        }
    }
}
