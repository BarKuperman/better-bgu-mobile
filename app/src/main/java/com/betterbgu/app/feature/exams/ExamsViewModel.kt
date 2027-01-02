package com.betterbgu.app.feature.exams

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.bgu4u.Bgu4uRepository
import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.GezerCourseDistributionTarget
import com.betterbgu.app.core.calendar.CalendarExportHelper
import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.exams.ExamMoedOption
import com.betterbgu.app.core.exams.ExamScheduleDetails
import com.betterbgu.app.core.exams.ExamSyncCoordinator
import com.betterbgu.app.core.exams.GezerExamPdfManager
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.core.exams.GezerRepository
import com.betterbgu.app.core.exams.MobittiExamMatchRules
import com.betterbgu.app.core.exams.SemesterGradeSummary
import com.betterbgu.app.core.mobitti.MobittiRepository
import com.betterbgu.app.core.network.gezer.GezerAuthException
import com.betterbgu.app.core.network.mobitti.MobittiAuthException
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ExamsTab {
    UPCOMING,
    GRADES,
}

data class ExamCardModel(
    val exam: ExamRecordEntity,
    val matchedCourse: CourseEntity?,
    val isDownloadingPdf: Boolean,
    val scheduleDetails: ExamScheduleDetails? = null,
)

data class UpcomingMonthGroup(
    val monthLabel: String,
    val items: List<ExamCardModel>,
)

data class ExamSittingModel(
    val exam: ExamRecordEntity,
    val isDownloadingPdf: Boolean,
    val bgu4uFallbackGradeText: String? = null,
)

data class CourseGradeCardModel(
    val groupKey: String,
    val semesterOrder: Int,
    val semesterTitle: String,
    val courseNumber: String,
    val courseName: String,
    val matchedCourse: CourseEntity?,
    val headlineGradeText: String?,
    val headlineGradeValue: Double?,
    val isHeadlineFromBgu4u: Boolean = false,
    val credits: Double? = null,
    val distributionTarget: GezerCourseDistributionTarget? = null,
    val sittings: List<ExamSittingModel>,
) {
    val canShowDistribution: Boolean get() = distributionTarget != null
}

data class ExamsUiState(
    val isInitialLoading: Boolean = true,
    val hasGezerId: Boolean = false,
    val isConnectingId: Boolean = false,
    val idInputError: String? = null,
    val isRefreshing: Boolean = false,
    val selectedTab: ExamsTab = ExamsTab.UPCOMING,
    val totalUpcomingCount: Int = 0,
    val selectedUpcomingMoeds: Set<String> = emptySet(),
    val upcomingMoedOptions: List<ExamMoedOption> = emptyList(),
    val upcomingExams: List<ExamCardModel> = emptyList(),
    val upcomingMonthGroups: List<UpcomingMonthGroup> = emptyList(),
    val semesterTitles: List<String> = emptyList(),
    val selectedSemesterTitle: String? = null,
    val showAllMoeds: Boolean = false,
    val gradeCourseGroups: List<CourseGradeCardModel> = emptyList(),
    val semesterSummary: SemesterGradeSummary? = null,
    val todayEpochDay: Long = GezerExamRules.todayEpochDay(),
    val lastSyncedAtMs: Long = 0L,
    val bgu4uLastSyncedAtMs: Long = 0L,
    val highlightedExamId: String? = null,
    val scrollToExamId: String? = null,
    val error: AppError? = null,
    val needsCredentialUpdate: Boolean = false,
    val snackbarEvent: AppSnackbarEvent? = null,
)

private data class ExamsLocalControls(
    val selectedTab: ExamsTab = ExamsTab.UPCOMING,
    val selectedUpcomingMoeds: Set<String> = emptySet(),
    val selectedSemesterTitle: String? = null,
    val hasExplicitSemesterSelection: Boolean = false,
    val showAllMoeds: Boolean = false,
    val highlightedExamId: String? = null,
    val scrollToExamId: String? = null,
    val isRefreshing: Boolean = false,
    val isConnectingId: Boolean = false,
    val idInputError: String? = null,
    val downloadingExamIds: Set<String> = emptySet(),
    val error: AppError? = null,
    val needsCredentialUpdate: Boolean = false,
    val todayEpochDay: Long = GezerExamRules.todayEpochDay(),
    val lastSessionSyncedAtMs: Long = 0L,
)

private data class ExamsSourcesSnapshot(
    val hasGezerId: Boolean,
    val exams: List<ExamRecordEntity>,
    val mobittiExams: List<MobittiExamEntity>,
    val moodleCourses: List<CourseEntity>,
    val bgu4uCourses: List<Bgu4uCourseRecordEntity>,
)

class ExamsViewModel(
    private val credentialStore: CredentialProvider,
    private val gezerRepository: GezerRepository,
    private val mobittiRepository: MobittiRepository,
    private val bgu4uRepository: Bgu4uRepository,
    private val moodleRepository: MoodleRepository,
    private val pdfManager: GezerExamPdfManager,
    private val examSyncCoordinator: ExamSyncCoordinator,
    initialHighlightSemester: String? = null,
    initialHighlightExamId: String? = null,
) : ViewModel() {

    private val controls = MutableStateFlow(
        if (!initialHighlightSemester.isNullOrBlank() && !initialHighlightExamId.isNullOrBlank()) {
            ExamsLocalControls(
                selectedTab = ExamsTab.GRADES,
                selectedSemesterTitle = initialHighlightSemester,
                hasExplicitSemesterSelection = true,
                highlightedExamId = initialHighlightExamId,
                scrollToExamId = initialHighlightExamId,
            )
        } else {
            ExamsLocalControls()
        },
    )
    private val snackbarEvent = MutableStateFlow<AppSnackbarEvent?>(null)
    private var hasAutoSyncedOnEnter = false
    private var bgu4uSoftSyncJob: Job? = null

    private val sourcesFlow = combine(
        credentialStore.hasGezerIdFlow,
        gezerRepository.observeExams(),
        mobittiRepository.observeExams(),
        moodleRepository.observeCourses(com.betterbgu.app.core.network.CourseClassification.ALL),
        bgu4uRepository.observeAllCourses(),
    ) { hasGezerId, exams, mobittiExams, moodleCourses, bgu4uCourses ->
        ExamsSourcesSnapshot(
            hasGezerId = hasGezerId,
            exams = exams,
            mobittiExams = mobittiExams,
            moodleCourses = moodleCourses,
            bgu4uCourses = bgu4uCourses,
        )
    }

    val uiState: StateFlow<ExamsUiState> = combine(
        sourcesFlow,
        controls,
        snackbarEvent,
        examSyncCoordinator.lastSessionSyncedAtMs,
        examSyncCoordinator.lastBgu4uSessionSyncedAtMs,
    ) { sources, ctrl, snackbar, coordinatorSyncedAtMs, coordinatorBgu4uSyncedAtMs ->
        val hasGezerId = sources.hasGezerId
        val exams = sources.exams
        val mobittiExams = sources.mobittiExams
        val moodleCourses = sources.moodleCourses
        val bgu4uCourses = sources.bgu4uCourses
        val effectiveSessionSyncedAtMs = maxOf(ctrl.lastSessionSyncedAtMs, coordinatorSyncedAtMs)

        val gezerUpcomingRaw = GezerExamRules.selectUpcomingScheduled(
            exams = exams,
            todayEpochDay = ctrl.todayEpochDay,
        )
        val mergedUpcomingAll = MobittiExamMatchRules.mergeUpcomingExams(
            gezerUpcoming = gezerUpcomingRaw,
            mobittiExams = mobittiExams,
            todayEpochDay = ctrl.todayEpochDay,
        )
        val upcomingMoedOptions = GezerExamRules.extractMoedOptions(mergedUpcomingAll.map { it.exam })
        val availableMoedSet = upcomingMoedOptions.map { it.moed }.toSet()
        val effectiveSelectedMoeds = ctrl.selectedUpcomingMoeds.intersect(availableMoedSet)
        val mergedUpcomingFiltered = if (effectiveSelectedMoeds.isEmpty()) {
            mergedUpcomingAll
        } else {
            val normalizedSelected = effectiveSelectedMoeds.map { GezerExamRules.normalizeMoedLabel(it) }.toSet()
            mergedUpcomingAll.filter { GezerExamRules.normalizeMoedLabel(it.exam.moed) in normalizedSelected }
        }

        val bgu4uFallbackExamIds = Bgu4uRules.collectGezerExamIdsWithBgu4uFallback(
            exams = exams,
            bgu4uCourses = bgu4uCourses,
        )

        val semesterTitles = exams
            .sortedBy { it.semesterOrder }
            .map { it.semesterTitle }
            .distinct()

        val effectiveSemester = if (ctrl.hasExplicitSemesterSelection) {
            ctrl.selectedSemesterTitle?.takeIf { it in semesterTitles }
        } else {
            GezerExamRules.defaultGradesSemesterTitle(
                exams = exams,
                bgu4uFallbackExamIds = bgu4uFallbackExamIds,
            )?.takeIf { it in semesterTitles }
        }

        val forceShowForHighlighted = ctrl.highlightedExamId != null &&
            exams.any {
                it.id == ctrl.highlightedExamId &&
                    it.gradeStatus != ExamGradeStatus.GRADED &&
                    it.id !in bgu4uFallbackExamIds
            }
        val effectiveShowAllMoeds = ctrl.showAllMoeds || forceShowForHighlighted

        val filteredGradesRaw = GezerExamRules.filterForGradesView(
            exams = exams,
            selectedSemesterTitle = effectiveSemester,
            showAllMoeds = effectiveShowAllMoeds,
            bgu4uFallbackExamIds = bgu4uFallbackExamIds,
        )
        val groupedGrades = GezerExamRules.groupGradesByCourse(filteredGradesRaw)

        val courseCache = HashMap<String, CourseEntity?>()
        fun resolveCourse(courseNumber: String, courseName: String): CourseEntity? {
            val key = "$courseNumber|$courseName"
            return courseCache.getOrPut(key) {
                GezerExamRules.matchMoodleCourse(
                    courseNumber = courseNumber,
                    courseName = courseName,
                    moodleCourses = moodleCourses,
                )
            }
        }

        val upcomingAllCards = mergedUpcomingAll.map { item ->
            ExamCardModel(
                exam = item.exam,
                matchedCourse = resolveCourse(item.exam.courseNumber, item.exam.courseName),
                isDownloadingPdf = item.exam.id in ctrl.downloadingExamIds,
                scheduleDetails = item.scheduleDetails,
            )
        }
        val upcomingFilteredCards = mergedUpcomingFiltered.map { item ->
            ExamCardModel(
                exam = item.exam,
                matchedCourse = resolveCourse(item.exam.courseNumber, item.exam.courseName),
                isDownloadingPdf = item.exam.id in ctrl.downloadingExamIds,
                scheduleDetails = item.scheduleDetails,
            )
        }
        val upcomingMonthGroups = LinkedHashMap<String, MutableList<ExamCardModel>>().apply {
            for (card in upcomingFilteredCards) {
                val monthLabel = card.exam.examDateEpochDay?.let {
                    GezerExamRules.formatHebrewMonthYear(it)
                } ?: ""
                getOrPut(monthLabel) { ArrayList() }.add(card)
            }
        }.map { (label, items) ->
            UpcomingMonthGroup(monthLabel = label, items = items)
        }

        val gradeCourseCards = groupedGrades.map { group ->
            val matchedBgu4u = Bgu4uRules.matchBgu4uRecordForGezerCourse(
                courseNumber = group.courseNumber,
                semesterTitle = group.semesterTitle,
                bgu4uCourses = bgu4uCourses,
            )
            val bgu4uFallback = if (group.headlineGradeText.isNullOrBlank()) {
                Bgu4uRules.resolveBgu4uCourseFallbackGrade(matchedBgu4u)
            } else {
                null
            }
            val headlineText = group.headlineGradeText?.takeIf { it.isNotBlank() } ?: bgu4uFallback?.gradeText
            val headlineValue = if (!group.headlineGradeText.isNullOrBlank()) {
                group.headlineGradeValue
            } else {
                bgu4uFallback?.gradeValue
            }
            val distributionTarget = Bgu4uRules.resolveGezerCourseDistributionTarget(
                semesterTitle = group.semesterTitle,
                courseNumber = group.courseNumber,
                sittings = group.sittings,
                matchedBgu4u = matchedBgu4u,
            )
            val credits = Bgu4uRules.resolveCreditsForGezerCourse(
                courseNumber = group.courseNumber,
                semesterTitle = group.semesterTitle,
                bgu4uCourses = bgu4uCourses,
            )
            CourseGradeCardModel(
                groupKey = group.groupKey,
                semesterOrder = group.semesterOrder,
                semesterTitle = group.semesterTitle,
                courseNumber = group.courseNumber,
                courseName = group.courseName,
                matchedCourse = resolveCourse(group.courseNumber, group.courseName),
                headlineGradeText = headlineText,
                headlineGradeValue = headlineValue,
                isHeadlineFromBgu4u = bgu4uFallback != null,
                credits = credits,
                distributionTarget = distributionTarget,
                sittings = group.sittings.map { sitting ->
                    ExamSittingModel(
                        exam = sitting,
                        isDownloadingPdf = sitting.id in ctrl.downloadingExamIds,
                        bgu4uFallbackGradeText = Bgu4uRules.resolveBgu4uSittingFallbackGrade(
                            exam = sitting,
                            record = matchedBgu4u,
                        ),
                    )
                },
            )
        }

        val summarySource = if (effectiveSemester != null) {
            exams.filter { it.semesterTitle == effectiveSemester }
        } else {
            exams
        }
        val summarySourceByCourse = summarySource.groupBy {
            "${it.semesterTitle}|${it.courseNumber.ifBlank { it.courseName }}"
        }
        val bgu4uFallbackFinalByKey = buildMap<String, Double> {
            for ((courseKey, rows) in summarySourceByCourse) {
                if (rows.any { !GezerExamRules.isMidtermMoed(it.moed) && it.finalGradeValue != null }) continue
                val first = rows.first()
                val matchedBgu4u = Bgu4uRules.matchBgu4uRecordForGezerCourse(
                    courseNumber = first.courseNumber,
                    semesterTitle = first.semesterTitle,
                    bgu4uCourses = bgu4uCourses,
                )
                val fallbackVal = Bgu4uRules.resolveBgu4uCourseFallbackGrade(matchedBgu4u)?.gradeValue
                if (fallbackVal != null) {
                    put(courseKey, fallbackVal)
                }
            }
        }
        val creditsByCourseKey = buildMap<String, Double> {
            for ((courseKey, rows) in summarySourceByCourse) {
                val first = rows.first()
                val credits = Bgu4uRules.resolveCreditsForGezerCourse(
                    courseNumber = first.courseNumber,
                    semesterTitle = first.semesterTitle,
                    bgu4uCourses = bgu4uCourses,
                )
                if (credits != null) {
                    put(courseKey, credits)
                }
            }
        }
        val summary = GezerExamRules.computeSemesterSummary(
            semesterTitle = effectiveSemester ?: "כל הסמסטרים",
            semesterExams = summarySource,
            bgu4uFallbackFinalGradesByCourseKey = bgu4uFallbackFinalByKey,
            creditsByCourseKey = creditsByCourseKey,
        ).takeIf { it.gradedCourseCount > 0 }

        val gezerSyncedAtMs = GezerExamRules.resolveLastSyncedAtMs(
            hasGezerId = hasGezerId,
            exams = exams,
            sessionSyncedAtMs = effectiveSessionSyncedAtMs,
        )
        val mobittiSyncedAtMs = mobittiExams.maxOfOrNull { it.lastSyncedAt } ?: 0L
        val combinedSyncedAtMs = maxOf(gezerSyncedAtMs, mobittiSyncedAtMs, effectiveSessionSyncedAtMs)

        ExamsUiState(
            isInitialLoading = false,
            hasGezerId = hasGezerId,
            isConnectingId = ctrl.isConnectingId,
            idInputError = ctrl.idInputError,
            isRefreshing = ctrl.isRefreshing || ctrl.isConnectingId,
            selectedTab = ctrl.selectedTab,
            totalUpcomingCount = upcomingAllCards.size,
            selectedUpcomingMoeds = effectiveSelectedMoeds,
            upcomingMoedOptions = upcomingMoedOptions,
            upcomingExams = upcomingAllCards,
            upcomingMonthGroups = upcomingMonthGroups,
            semesterTitles = semesterTitles,
            selectedSemesterTitle = effectiveSemester,
            showAllMoeds = ctrl.showAllMoeds,
            gradeCourseGroups = gradeCourseCards,
            semesterSummary = summary,
            todayEpochDay = ctrl.todayEpochDay,
            lastSyncedAtMs = combinedSyncedAtMs,
            bgu4uLastSyncedAtMs = maxOf(
                bgu4uCourses.maxOfOrNull { it.lastSyncedAt } ?: 0L,
                coordinatorBgu4uSyncedAtMs,
            ),
            highlightedExamId = ctrl.highlightedExamId,
            scrollToExamId = ctrl.scrollToExamId,
            error = ctrl.error,
            needsCredentialUpdate = ctrl.needsCredentialUpdate,
            snackbarEvent = snackbar,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ExamsUiState(),
    )

    fun onScreenVisible() {
        refreshClock()
        val state = uiState.value
        if (state.isInitialLoading) return
        if (controls.value.isConnectingId || controls.value.isRefreshing) return
        if (!hasAutoSyncedOnEnter) {
            hasAutoSyncedOnEnter = true
            val now = System.currentTimeMillis()
            val isStale = state.lastSyncedAtMs == 0L ||
                (now - state.lastSyncedAtMs) > STALE_THRESHOLD_MS
            val isBgu4uStale = state.hasGezerId && (
                state.bgu4uLastSyncedAtMs == 0L ||
                    (now - state.bgu4uLastSyncedAtMs) > BGU4U_STALE_THRESHOLD_MS
                )
            if (isStale) {
                refresh()
            } else if (isBgu4uStale) {
                refreshBgu4uSilently()
            }
        }
    }

    fun onGezerDisconnected() {
        hasAutoSyncedOnEnter = false
        bgu4uSoftSyncJob?.cancel()
        examSyncCoordinator.resetSessionState()
        if (controls.value.lastSessionSyncedAtMs != 0L) {
            controls.update { it.copy(lastSessionSyncedAtMs = 0L) }
        }
    }

    fun refreshClock() {
        val today = GezerExamRules.todayEpochDay()
        if (controls.value.todayEpochDay != today) {
            controls.update { it.copy(todayEpochDay = today) }
        }
    }

    fun selectTab(tab: ExamsTab) {
        controls.update {
            it.copy(
                selectedTab = tab,
                highlightedExamId = null,
                scrollToExamId = null,
            )
        }
    }

    fun openGezerExamFromBgu4u(semesterTitle: String, examId: String) {
        controls.update {
            it.copy(
                selectedTab = ExamsTab.GRADES,
                selectedSemesterTitle = semesterTitle,
                hasExplicitSemesterSelection = true,
                highlightedExamId = examId,
                scrollToExamId = examId,
            )
        }
    }

    fun consumeScrollToExam() {
        controls.update { it.copy(scrollToExamId = null) }
    }

    fun clearExamHighlight() {
        controls.update { it.copy(highlightedExamId = null) }
    }

    private fun refreshBgu4uSilently() {
        if (bgu4uSoftSyncJob?.isActive == true) return
        bgu4uSoftSyncJob = viewModelScope.launch {
            examSyncCoordinator.syncBgu4uSoft()
        }
    }

    fun toggleUpcomingMoed(moed: String?) {
        val allMoeds = uiState.value.upcomingMoedOptions.map { it.moed }.toSet()
        controls.update { ctrl ->
            val next = GezerExamRules.toggleUpcomingMoedFilter(
                currentSelected = ctrl.selectedUpcomingMoeds,
                toggledMoed = moed,
                allAvailableMoeds = allMoeds,
            )
            ctrl.copy(selectedUpcomingMoeds = next)
        }
    }

    fun selectSemester(semesterTitle: String?) {
        controls.update {
            it.copy(
                selectedSemesterTitle = semesterTitle,
                hasExplicitSemesterSelection = true,
            )
        }
    }

    fun toggleShowAllMoeds() {
        controls.update { it.copy(showAllMoeds = !it.showAllMoeds) }
    }

    fun clearIdInputError() {
        controls.update { it.copy(idInputError = null) }
    }

    fun dismissError() {
        controls.update { it.copy(error = null, needsCredentialUpdate = false) }
    }

    fun consumeSnackbar() {
        snackbarEvent.value = null
    }

    fun connectWithId(idNumber: String) {
        if (controls.value.isConnectingId) return
        val trimmed = idNumber.trim()
        if (trimmed.isEmpty()) {
            controls.update { it.copy(idInputError = "Please enter your ID or passport number.") }
            return
        }
        viewModelScope.launch {
            controls.update {
                it.copy(
                    isConnectingId = true,
                    idInputError = null,
                    error = null,
                    needsCredentialUpdate = false,
                )
            }
            val result = coroutineScope {
                val gezerDeferred = async {
                    gezerRepository.connectWithIdAndSync(candidateId = trimmed, includeHistory = true)
                }
                val mobittiDeferred = async { mobittiRepository.syncExams() }
                val gezerResult = gezerDeferred.await()
                mobittiDeferred.await()
                gezerResult
            }
            result.fold(
                onSuccess = { count ->
                    hasAutoSyncedOnEnter = true
                    val syncedAt = System.currentTimeMillis()
                    examSyncCoordinator.recordGezerConnectSuccess(syncedAt)
                    controls.update {
                        it.copy(
                            isConnectingId = false,
                            idInputError = null,
                            lastSessionSyncedAtMs = syncedAt,
                        )
                    }
                    snackbarEvent.value = AppSnackbarEvent(
                        message = if (count > 0) "Loaded $count exam records" else "Connected to BGU Gezer",
                    )
                    refreshBgu4uSilently()
                },
                onFailure = { error ->
                    controls.update {
                        it.copy(
                            isConnectingId = false,
                            idInputError = AppErrorMapper.message(
                                throwable = error,
                                fallback = "Could not sign in to BGU Gezer. Check your ID and password.",
                                source = ErrorSource.GEZER,
                            ),
                        )
                    }
                },
            )
        }
    }

    fun refresh() {
        if (controls.value.isRefreshing || controls.value.isConnectingId) return
        viewModelScope.launch {
            controls.update { it.copy(isRefreshing = true, error = null, needsCredentialUpdate = false) }
            val outcome = examSyncCoordinator.syncNow()
            if (outcome.hasGezerId) {
                val gezerResult = outcome.gezerResult
                val mobittiResult = outcome.mobittiResult
                if (gezerResult?.isSuccess == true || mobittiResult?.isSuccess == true) {
                    hasAutoSyncedOnEnter = true
                    val mobittiAuthError = mobittiResult?.exceptionOrNull() as? MobittiAuthException
                    val gezerFailure = gezerResult?.exceptionOrNull()
                    val syncedAt = outcome.syncedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                    if (gezerFailure != null) {
                        val mapped = AppErrorMapper.from(
                            throwable = gezerFailure,
                            fallback = "Could not refresh exams from BGU Gezer.",
                            source = ErrorSource.GEZER,
                            hasCachedData = uiState.value.lastSyncedAtMs > 0L,
                        )
                        controls.update {
                            it.copy(
                                isRefreshing = false,
                                lastSessionSyncedAtMs = syncedAt,
                                error = mapped,
                                needsCredentialUpdate = mapped.needsCredentialUpdate ||
                                    (gezerFailure as? GezerAuthException)?.isInvalidCredentials == true,
                            )
                        }
                    } else if (mobittiAuthError?.isInvalidCredentials == true) {
                        val mapped = AppErrorMapper.from(
                            throwable = mobittiAuthError,
                            fallback = "Could not sync exam rooms from MyBGU.",
                            source = ErrorSource.MOBITTI,
                            hasCachedData = true,
                        )
                        controls.update {
                            it.copy(
                                isRefreshing = false,
                                lastSessionSyncedAtMs = syncedAt,
                                error = mapped,
                                needsCredentialUpdate = true,
                            )
                        }
                    } else {
                        controls.update {
                            it.copy(
                                isRefreshing = false,
                                lastSessionSyncedAtMs = syncedAt,
                            )
                        }
                    }
                } else {
                    val err = gezerResult?.exceptionOrNull() ?: mobittiResult?.exceptionOrNull()
                    val hasCached = uiState.value.lastSyncedAtMs > 0L
                    val mapped = AppErrorMapper.from(
                        throwable = err,
                        fallback = "Could not refresh exams from BGU Gezer.",
                        source = ErrorSource.GEZER,
                        hasCachedData = hasCached,
                    )
                    controls.update {
                        it.copy(
                            isRefreshing = false,
                            error = mapped,
                            needsCredentialUpdate = mapped.needsCredentialUpdate ||
                                (err as? GezerAuthException)?.isInvalidCredentials == true ||
                                (err as? MobittiAuthException)?.isInvalidCredentials == true,
                        )
                    }
                }
            } else {
                val mobittiResult = outcome.mobittiResult ?: Result.failure(IllegalStateException("Missing sync result"))
                mobittiResult.fold(
                    onSuccess = {
                        hasAutoSyncedOnEnter = true
                        controls.update {
                            it.copy(
                                isRefreshing = false,
                                lastSessionSyncedAtMs = outcome.syncedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                            )
                        }
                    },
                    onFailure = { err ->
                        val hasCached = uiState.value.lastSyncedAtMs > 0L
                        val mapped = AppErrorMapper.from(
                            throwable = err,
                            fallback = "Could not refresh upcoming exams from MyBGU.",
                            source = ErrorSource.MOBITTI,
                            hasCachedData = hasCached,
                        )
                        controls.update {
                            it.copy(
                                isRefreshing = false,
                                error = mapped,
                                needsCredentialUpdate = mapped.needsCredentialUpdate ||
                                    (err as? MobittiAuthException)?.isInvalidCredentials == true,
                            )
                        }
                    },
                )
            }
        }
    }

    fun openOrDownloadPdf(
        activityContext: Context,
        exam: ExamRecordEntity,
        forceRedownload: Boolean = false,
    ) {
        if (exam.id in controls.value.downloadingExamIds) return
        viewModelScope.launch {
            if (forceRedownload) {
                snackbarEvent.value = AppSnackbarEvent(message = "מוריד מחברת בחינה מחדש...")
            }
            controls.update { it.copy(downloadingExamIds = it.downloadingExamIds + exam.id) }
            val result = pdfManager.downloadAndOpen(
                activityContext = activityContext,
                exam = exam,
                forceRedownload = forceRedownload,
            )
            controls.update { it.copy(downloadingExamIds = it.downloadingExamIds - exam.id) }
            result.onFailure { error ->
                val authErr = error as? GezerAuthException
                val mapped = AppErrorMapper.from(
                    throwable = error,
                    fallback = "Could not open exam scan PDF.",
                    source = ErrorSource.GEZER,
                )
                if (authErr?.isInvalidCredentials == true || mapped.needsCredentialUpdate) {
                    controls.update {
                        it.copy(
                            error = mapped,
                            needsCredentialUpdate = true,
                        )
                    }
                } else {
                    snackbarEvent.value = AppSnackbarEvent(message = mapped.message)
                }
            }
        }
    }

    fun addSingleExamToCalendar(
        activityContext: Context,
        exam: ExamRecordEntity,
        scheduleDetails: ExamScheduleDetails? = null,
    ) {
        CalendarExportHelper.openInsertExamEventIntent(activityContext, exam, scheduleDetails)
            .onFailure { error ->
                snackbarEvent.value = AppSnackbarEvent(
                    message = AppErrorMapper.message(
                        throwable = error,
                        fallback = "Could not open calendar app.",
                        source = ErrorSource.CALENDAR,
                    ),
                )
            }
    }

    fun exportSelectedExamsToCalendar(activityContext: Context, selectedMoeds: Set<String>) {
        val upcomingModels = uiState.value.upcomingExams
        val normalizedSelected = selectedMoeds.map { GezerExamRules.normalizeMoedLabel(it) }.toSet()
        val filtered = if (normalizedSelected.isEmpty()) {
            emptyList()
        } else {
            upcomingModels.filter { GezerExamRules.normalizeMoedLabel(it.exam.moed) in normalizedSelected }
        }
        if (filtered.isEmpty()) {
            snackbarEvent.value = AppSnackbarEvent(message = "Select at least one exam type to export.")
            return
        }
        viewModelScope.launch {
            CalendarExportHelper.exportAndShareScheduledExamsIcs(
                activityContext = activityContext,
                exams = filtered.map { it.exam to it.scheduleDetails },
            )
                .onSuccess { count ->
                    snackbarEvent.value = AppSnackbarEvent(
                        message = if (count == 1) "Exported 1 exam to calendar" else "Exported $count exams to calendar",
                    )
                }
                .onFailure { error ->
                    snackbarEvent.value = AppSnackbarEvent(
                        message = AppErrorMapper.message(
                            throwable = error,
                            fallback = "Could not export exams to calendar.",
                            source = ErrorSource.CALENDAR,
                        ),
                    )
                }
        }
    }

    class Factory(
        private val credentialStore: CredentialProvider,
        private val gezerRepository: GezerRepository,
        private val mobittiRepository: MobittiRepository,
        private val bgu4uRepository: Bgu4uRepository,
        private val moodleRepository: MoodleRepository,
        private val pdfManager: GezerExamPdfManager,
        private val examSyncCoordinator: ExamSyncCoordinator,
        private val initialHighlightSemester: String? = null,
        private val initialHighlightExamId: String? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ExamsViewModel(
                credentialStore = credentialStore,
                gezerRepository = gezerRepository,
                mobittiRepository = mobittiRepository,
                bgu4uRepository = bgu4uRepository,
                moodleRepository = moodleRepository,
                pdfManager = pdfManager,
                examSyncCoordinator = examSyncCoordinator,
                initialHighlightSemester = initialHighlightSemester,
                initialHighlightExamId = initialHighlightExamId,
            ) as T
        }
    }

    companion object {
        private const val STALE_THRESHOLD_MS = ExamSyncCoordinator.GEZER_MOBITTI_STALE_MS
        private const val BGU4U_STALE_THRESHOLD_MS = ExamSyncCoordinator.BGU4U_STALE_MS
    }
}
