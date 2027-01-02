package com.betterbgu.app.feature.coursehub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.bgu4u.Bgu4uRepository
import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.CourseSyllabusEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.database.QuizEntity
import com.betterbgu.app.core.database.ZoomMeetingEntity
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.exams.CourseExamMatchRules
import com.betterbgu.app.core.exams.ExamSyncCoordinator
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.core.exams.GezerRepository
import com.betterbgu.app.core.exams.MobittiExamMatchRules
import com.betterbgu.app.core.mobitti.MobittiRepository
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.network.MoodleQuizParsers
import com.betterbgu.app.core.network.MoodleZoomParsers
import com.betterbgu.app.core.network.QuizDisplayState
import com.betterbgu.app.core.network.ZoomMeetingState
import com.betterbgu.app.core.notifications.AssignmentReminderScheduler
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

data class NextExamBannerUi(
    val examId: String,
    val moedLabel: String,
    val dateText: String,
    val countdownText: String,
    val timeRange: String?,
    val locationText: String?,
    val isSoon: Boolean,
)

data class CourseHubUiState(
    val isInitialLoading: Boolean = true,
    val course: CourseEntity? = null,
    val nextDueAssignment: NextDueBannerUi? = null,
    val nextExam: NextExamBannerUi? = null,
    val tiles: List<CourseSectionTileMeta> = CourseSection.entries.map {
        CourseSectionTileMeta(section = it, subtitle = "")
    },
    val lastSyncedAtMs: Long = 0L,
    val syllabusUrl: String? = null,
    val isRefreshingAll: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

class CourseHubViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val reminderScheduler: AssignmentReminderScheduler,
    private val gezerRepository: GezerRepository,
    private val mobittiRepository: MobittiRepository,
    private val bgu4uRepository: Bgu4uRepository,
    private val examSyncCoordinator: ExamSyncCoordinator,
) : ViewModel() {

    private data class MutableUi(
        val isRefreshingAll: Boolean = false,
        val errorMessage: String? = null,
        val snackbarMessage: String? = null,
    )

    private data class ExamSourcesMeta(
        val gezerExams: List<ExamRecordEntity>,
        val mobittiExams: List<MobittiExamEntity>,
        val bgu4uCourses: List<Bgu4uCourseRecordEntity>,
        val lastExamSyncMs: Long,
        val lastBgu4uSyncMs: Long,
    )

    private data class HubCoreMeta(
        val course: CourseEntity?,
        val vf: VideosFilesMeta,
        val ag: AssignGradesMeta,
        val comms: CommsMeta,
    )

    private data class VideosFilesMeta(
        val totalVideos: Int,
        val watchlistVideos: Int,
        val totalFiles: Int,
        val offlineFiles: Int,
        val coursePageSections: Int,
        val coursePageNotes: Int,
        val hasZoomActivityModule: Boolean,
        val directZoomLinksCount: Int,
        val lastSyncedMs: Long,
    )

    private data class AssignGradesMeta(
        val assignments: List<AssignmentEntity>,
        val quizzes: List<QuizEntity>,
        val gradeSummaryText: String?,
        val gradedItemsCount: Int,
        val totalGradeItemsCount: Int,
        val lastSyncedMs: Long,
    )

    private data class CommsMeta(
        val totalAnnouncements: Int,
        val unreadAnnouncements: Int,
        val forumsCount: Int,
        val zoomMeetings: List<ZoomMeetingEntity>,
        val syllabus: CourseSyllabusEntity?,
        val lastSyncedMs: Long,
    )

    private val _ui = MutableStateFlow(MutableUi())

    private val videosFilesFlow = combine(
        repository.observeLecturesForCourse(courseId),
        repository.observeCourseWatchlistIds(courseId),
        repository.observeCourseFiles(courseId),
        repository.observeCoursePageSections(courseId),
        repository.observeCoursePageModules(courseId),
    ) { lectures, watchlistIds, files, pageSections, pageModules ->
        val lectureIdSet = lectures.map { it.id }.toSet()
        val watchlistCount = watchlistIds.count { it in lectureIdSet }
        val offline = files.count { !it.localPath.isNullOrBlank() }
        val topLevelSections = pageSections.count { it.parentSectionKey == null }
        val notesAndPages = pageModules.count {
            com.betterbgu.app.core.network.CoursePageSyncRules.isNoteOrPageModule(it.modName)
        }
        val hasZoomModule = pageModules.any { it.modName.equals("zoom", ignoreCase = true) && it.cmId > 0L }
        val directZoomLinks = pageModules.count { mod ->
            MoodleZoomParsers.isDirectZoomCourseModule(
                modName = mod.modName,
                name = mod.name,
                destinationUrl = mod.destinationUrl,
                moduleViewUrl = mod.moduleViewUrl,
            )
        }
        val synced = maxOf(
            lectures.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            files.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            pageSections.maxOfOrNull { it.lastSyncedAt } ?: 0L,
        )
        VideosFilesMeta(
            totalVideos = lectures.size,
            watchlistVideos = watchlistCount,
            totalFiles = files.size,
            offlineFiles = offline,
            coursePageSections = topLevelSections,
            coursePageNotes = notesAndPages,
            hasZoomActivityModule = hasZoomModule,
            directZoomLinksCount = directZoomLinks,
            lastSyncedMs = synced,
        )
    }

    private val assignGradesFlow = combine(
        repository.observeAssignmentsForCourse(courseId),
        repository.observeQuizzesForCourse(courseId),
        repository.observeGradeItemsForCourse(courseId),
        repository.observeGradeSummaryForCourse(courseId),
    ) { assignments, quizzes, gradeItems, gradeSummary ->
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
            quizzes.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            gradeItems.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            gradeSummary?.lastSyncedAt ?: 0L,
        )
        AssignGradesMeta(
            assignments = assignments,
            quizzes = quizzes,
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
        repository.observeZoomMeetings(courseId),
        repository.observeCourseSyllabus(courseId),
    ) { announcements, unreadCount, forums, zoomMeetings, syllabus ->
        val synced = maxOf(
            announcements.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            forums.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            zoomMeetings.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            syllabus?.lastSyncedAt ?: 0L,
        )
        CommsMeta(
            totalAnnouncements = announcements.size,
            unreadAnnouncements = unreadCount,
            forumsCount = forums.size,
            zoomMeetings = zoomMeetings,
            syllabus = syllabus,
            lastSyncedMs = synced,
        )
    }

    private val examSourcesFlow = combine(
        gezerRepository.observeExams(),
        mobittiRepository.observeExams(),
        bgu4uRepository.observeAllCourses(),
        examSyncCoordinator.lastSessionSyncedAtMs,
        examSyncCoordinator.lastBgu4uSessionSyncedAtMs,
    ) { gezerExams, mobittiExams, bgu4uCourses, sessionExamSyncMs, sessionBgu4uSyncMs ->
        val examSync = maxOf(
            gezerExams.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            mobittiExams.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            sessionExamSyncMs,
        )
        val bgu4uSync = maxOf(
            bgu4uCourses.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            sessionBgu4uSyncMs,
        )
        ExamSourcesMeta(
            gezerExams = gezerExams,
            mobittiExams = mobittiExams,
            bgu4uCourses = bgu4uCourses,
            lastExamSyncMs = examSync,
            lastBgu4uSyncMs = bgu4uSync,
        )
    }

    private val hubCoreFlow = combine(
        repository.observeCourse(courseId),
        videosFilesFlow,
        assignGradesFlow,
        commsFlow,
    ) { course, vf, ag, comms ->
        HubCoreMeta(course = course, vf = vf, ag = ag, comms = comms)
    }

    private var latestExamSyncMs: Long = 0L
    private var latestBgu4uSyncMs: Long = 0L
    private var hasAutoSyncedExamsOnEnter: Boolean = false

    val uiState: StateFlow<CourseHubUiState> = combine(
        hubCoreFlow,
        examSourcesFlow,
        _ui,
    ) { core, examSources, ui ->
        latestExamSyncMs = examSources.lastExamSyncMs
        latestBgu4uSyncMs = examSources.lastBgu4uSyncMs
        val course = core.course
        val vf = core.vf
        val ag = core.ag
        val comms = core.comms
        val now = System.currentTimeMillis()
        val todayEpochDay = GezerExamRules.todayEpochDay(now)
        val examMatch = course?.let { c ->
            CourseExamMatchRules.matchCourseExams(
                course = c,
                allGezerExams = examSources.gezerExams,
                allMobittiExams = examSources.mobittiExams,
                allBgu4uCourses = examSources.bgu4uCourses,
                showAllSittings = false,
                todayEpochDay = todayEpochDay,
            )
        }
        val nextExamBanner = examMatch?.upcomingExams?.firstOrNull()?.let { merged ->
            val epochDay = merged.exam.examDateEpochDay
            val daysUntil = epochDay?.let { it - todayEpochDay }
            NextExamBannerUi(
                examId = merged.exam.id,
                moedLabel = GezerExamRules.formatMoedDisplay(merged.exam.moed),
                dateText = merged.exam.examDateText,
                countdownText = epochDay?.let { GezerExamRules.formatCountdownLabel(it, todayEpochDay) }.orEmpty(),
                timeRange = MobittiExamMatchRules.formatTimeRange(merged.scheduleDetails),
                locationText = MobittiExamMatchRules.formatLocationDisplay(merged.scheduleDetails),
                isSoon = daysUntil != null && daysUntil <= 14L,
            )
        }
        val activeAssignments = ag.assignments.filterNot { it.isMuted }
        val classifiedAssignments = activeAssignments.map { entity ->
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

        // Next due banner: excludes muted assignments AND assignments overdue by > 7 days
        val nextDuePair = CourseHubRules.selectAtAGlanceNextDue(ag.assignments, now)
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
            vf.watchlistVideos > 0 -> "${vf.watchlistVideos} in watchlist · ${vf.totalVideos} videos"
            else -> "${vf.totalVideos} videos"
        }

        val filesSubtitle = when {
            vf.totalFiles == 0 -> "Tap to browse"
            vf.offlineFiles > 0 -> "${vf.totalFiles} files · ${vf.offlineFiles} offline"
            else -> "${vf.totalFiles} files"
        }

        val assignSubtitle = when {
            activeAssignments.isEmpty() && ag.assignments.isEmpty() -> "Tap to sync"
            activeAssignments.isEmpty() -> "All muted"
            openCount > 0 -> "$openCount open · ${activeAssignments.size} total"
            else -> "${activeAssignments.size} completed"
        }
        val assignBadge = when {
            overdueCount > 0 -> "$overdueCount overdue"
            dueSoonCount > 0 -> "$dueSoonCount due soon"
            else -> null
        }

        val officialFinal = examMatch?.headlineGradeText?.takeIf { it.isNotBlank() }
        val nextExamDay = examMatch?.upcomingExams?.firstOrNull()?.exam?.examDateEpochDay
        val nextExamDaysUntil = nextExamDay?.let { it - todayEpochDay }
        val gradesSubtitle = when {
            officialFinal != null && nextExamBanner != null ->
                "Final: $officialFinal · Next: ${nextExamBanner.dateText}"
            officialFinal != null -> "Final: $officialFinal"
            nextExamBanner != null ->
                "Next: ${nextExamBanner.moedLabel} · ${nextExamBanner.dateText}"
            ag.gradeSummaryText != null -> "Total: ${ag.gradeSummaryText}"
            ag.totalGradeItemsCount > 0 -> "${ag.gradedItemsCount}/${ag.totalGradeItemsCount} graded"
            else -> "Tap to sync"
        }
        val gradesBadge = when {
            officialFinal != null -> CourseHubRules.formatCompactGradeBadge(officialFinal)
            nextExamDay != null && nextExamDaysUntil != null && nextExamDaysUntil <= 14L ->
                GezerExamRules.formatCountdownLabel(nextExamDay, todayEpochDay)
            else -> CourseHubRules.formatCompactGradeBadge(ag.gradeSummaryText)
        }
        val gradesUrgentBadge = officialFinal == null &&
            nextExamDaysUntil != null && nextExamDaysUntil in 0L..3L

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

        val coursePageSubtitle = when {
            vf.coursePageSections == 0 -> "Syllabus, notes, links & activities"
            vf.coursePageNotes > 0 -> "${vf.coursePageSections} sections · ${vf.coursePageNotes} notes/pages"
            else -> "${vf.coursePageSections} sections"
        }

        val activeQuizzes = ag.quizzes.filterNot { it.isMuted }
        val classifiedQuizzes = activeQuizzes.map { entity ->
            entity to MoodleQuizParsers.classifyQuizState(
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
        }
        val quizInProgressCount = classifiedQuizzes.count { it.second == QuizDisplayState.IN_PROGRESS }
        val quizDueSoonCount = classifiedQuizzes.count { it.second == QuizDisplayState.DUE_SOON }
        val quizOpenCount = classifiedQuizzes.count {
            it.second == QuizDisplayState.IN_PROGRESS ||
                it.second == QuizDisplayState.DUE_SOON ||
                it.second == QuizDisplayState.UPCOMING ||
                it.second == QuizDisplayState.OPEN
        }
        val quizzesSubtitle = when {
            activeQuizzes.isEmpty() && ag.quizzes.isEmpty() -> "Tap to sync"
            activeQuizzes.isEmpty() -> "All muted"
            quizInProgressCount > 0 -> "$quizInProgressCount in progress · ${activeQuizzes.size} total"
            quizOpenCount > 0 -> "$quizOpenCount open · ${activeQuizzes.size} total"
            else -> "${activeQuizzes.size} quiz${if (activeQuizzes.size == 1) "" else "zes"}"
        }
        val quizzesBadge = when {
            quizInProgressCount > 0 -> "In progress"
            quizDueSoonCount > 0 -> "$quizDueSoonCount due soon"
            else -> null
        }

        val zoomStates = comms.zoomMeetings.map { entity ->
            MoodleZoomParsers.classifyMeetingState(
                startTimeEpochMs = entity.startTimeEpochMs,
                durationMinutes = entity.durationMinutes,
                nowMs = now,
            )
        }
        val zoomLiveCount = zoomStates.count { it == ZoomMeetingState.LIVE }
        val zoomStartingSoonCount = zoomStates.count { it == ZoomMeetingState.STARTING_SOON }
        val zoomTodayCount = zoomStates.count { it == ZoomMeetingState.TODAY }
        val zoomActiveCount = zoomStates.count { it != ZoomMeetingState.PAST }
        val zoomSubtitle = when {
            zoomActiveCount > 0 && vf.directZoomLinksCount > 0 ->
                "$zoomActiveCount upcoming · ${vf.directZoomLinksCount} course link${if (vf.directZoomLinksCount == 1) "" else "s"}"
            zoomActiveCount > 0 -> "$zoomActiveCount upcoming"
            vf.directZoomLinksCount > 0 ->
                "${vf.directZoomLinksCount} course link${if (vf.directZoomLinksCount == 1) "" else "s"}"
            vf.hasZoomActivityModule -> "Tap to load meetings"
            else -> "Tap to browse"
        }
        val zoomBadge = when {
            zoomLiveCount > 0 -> "Live"
            zoomStartingSoonCount > 0 -> "Soon"
            zoomTodayCount > 0 -> "Today"
            else -> null
        }

        val tiles = listOf(
            CourseSectionTileMeta(
                section = CourseSection.COURSE_PAGE,
                subtitle = coursePageSubtitle,
            ),
            CourseSectionTileMeta(
                section = CourseSection.VIDEOS,
                subtitle = videosSubtitle,
                badgeText = vf.watchlistVideos.takeIf { it > 0 }?.let { if (it > 99) "99+" else "$it" },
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
                section = CourseSection.QUIZZES,
                subtitle = quizzesSubtitle,
                badgeText = quizzesBadge,
                isUrgentBadge = quizInProgressCount > 0 || quizDueSoonCount > 0,
            ),
            CourseSectionTileMeta(
                section = CourseSection.GRADES,
                subtitle = gradesSubtitle,
                badgeText = gradesBadge,
                isUrgentBadge = gradesUrgentBadge,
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
            CourseSectionTileMeta(
                section = CourseSection.ZOOM,
                subtitle = zoomSubtitle,
                badgeText = zoomBadge,
                isUrgentBadge = zoomLiveCount > 0 || zoomStartingSoonCount > 0,
            ),
            CourseSectionTileMeta(
                section = CourseSection.SYLLABUS,
                subtitle = com.betterbgu.app.feature.syllabus.SyllabusRules.formatCourseHubSubtitle(comms.syllabus),
            ),
        )

        CourseHubUiState(
            isInitialLoading = false,
            course = course,
            nextDueAssignment = nextDueBanner,
            nextExam = nextExamBanner,
            tiles = tiles,
            lastSyncedAtMs = maxOf(vf.lastSyncedMs, ag.lastSyncedMs, comms.lastSyncedMs),
            syllabusUrl = comms.syllabus?.syllabusUrl,
            isRefreshingAll = ui.isRefreshingAll,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CourseHubUiState(
            isInitialLoading = true,
            course = repository.getCachedCourseSnapshot(courseId),
        ),
    )

    fun refreshExamsIfStale() {
        if (hasAutoSyncedExamsOnEnter) return
        hasAutoSyncedExamsOnEnter = true
        viewModelScope.launch {
            examSyncCoordinator.syncIfStale(
                lastKnownExamSyncMs = latestExamSyncMs,
                lastKnownBgu4uSyncMs = latestBgu4uSyncMs,
            )
        }
    }

    fun refreshEverything() {
        if (_ui.value.isRefreshingAll) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshingAll = true, errorMessage = null) }
            val moodleResult = coroutineScope {
                val moodleDeferred = async { repository.refreshEverythingForCourse(courseId) }
                val examsDeferred = async { runCatching { examSyncCoordinator.syncNow() } }
                val res = moodleDeferred.await()
                examsDeferred.await()
                res
            }
            moodleResult.fold(
                onSuccess = { summary ->
                    if (settingsRepository.currentSettings().assignmentRemindersEnabled) {
                        reminderScheduler.triggerLocalCheckNow()
                    }
                    val parts = buildList {
                        add("${summary.lecturesCount} videos")
                        add("${summary.filesCount} files")
                        add("${summary.assignmentsCount} assignments")
                        if (summary.quizzesCount > 0) add("${summary.quizzesCount} quizzes")
                        if (summary.gradesCount > 0) add("${summary.gradesCount} grades")
                        if (summary.zoomMeetingsCount > 0) add("${summary.zoomMeetingsCount} Zoom")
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
                            errorMessage = AppErrorMapper.message(
                                throwable = err,
                                fallback = "Could not refresh course.",
                                hasCachedData = uiState.value.lastSyncedAtMs > 0L,
                            ),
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
        private val gezerRepository: GezerRepository,
        private val mobittiRepository: MobittiRepository,
        private val bgu4uRepository: Bgu4uRepository,
        private val examSyncCoordinator: ExamSyncCoordinator,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseHubViewModel(
                courseId = courseId,
                repository = repository,
                settingsRepository = settingsRepository,
                reminderScheduler = reminderScheduler,
                gezerRepository = gezerRepository,
                mobittiRepository = mobittiRepository,
                bgu4uRepository = bgu4uRepository,
                examSyncCoordinator = examSyncCoordinator,
            ) as T
        }
    }
}
