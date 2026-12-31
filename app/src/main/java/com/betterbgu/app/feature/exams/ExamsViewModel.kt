package com.betterbgu.app.feature.exams

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.calendar.CalendarExportHelper
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.exams.ExamMoedOption
import com.betterbgu.app.core.exams.GezerExamPdfManager
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.core.exams.GezerRepository
import com.betterbgu.app.core.exams.SemesterGradeSummary
import com.betterbgu.app.core.network.gezer.GezerAuthException
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialStore
import com.betterbgu.app.ui.theme.AppSnackbarEvent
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
    BGU4U,
}

data class ExamCardModel(
    val exam: ExamRecordEntity,
    val matchedCourse: CourseEntity?,
    val isDownloadingPdf: Boolean,
)

data class UpcomingMonthGroup(
    val monthLabel: String,
    val items: List<ExamCardModel>,
)

data class ExamSittingModel(
    val exam: ExamRecordEntity,
    val isDownloadingPdf: Boolean,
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
    val sittings: List<ExamSittingModel>,
)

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
    val highlightedExamId: String? = null,
    val scrollToExamId: String? = null,
    val returnToBgu4uOnBack: Boolean = false,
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
    val returnToBgu4uOnBack: Boolean = false,
    val isRefreshing: Boolean = false,
    val isConnectingId: Boolean = false,
    val idInputError: String? = null,
    val downloadingExamIds: Set<String> = emptySet(),
    val error: AppError? = null,
    val needsCredentialUpdate: Boolean = false,
    val todayEpochDay: Long = GezerExamRules.todayEpochDay(),
    val lastSessionSyncedAtMs: Long = 0L,
)

class ExamsViewModel(
    private val credentialStore: CredentialStore,
    private val gezerRepository: GezerRepository,
    private val moodleRepository: MoodleRepository,
    private val pdfManager: GezerExamPdfManager,
) : ViewModel() {

    private val controls = MutableStateFlow(ExamsLocalControls())
    private val snackbarEvent = MutableStateFlow<AppSnackbarEvent?>(null)
    private var hasAutoSyncedOnEnter = false

    val uiState: StateFlow<ExamsUiState> = combine(
        credentialStore.hasGezerIdFlow,
        gezerRepository.observeExams(),
        moodleRepository.observeCourses(com.betterbgu.app.core.network.CourseClassification.ALL),
        controls,
        snackbarEvent,
    ) { hasGezerId, exams, moodleCourses, ctrl, snackbar ->
        val upcomingAllRaw = GezerExamRules.selectUpcomingScheduled(
            exams = exams,
            todayEpochDay = ctrl.todayEpochDay,
        )
        val upcomingMoedOptions = GezerExamRules.extractMoedOptions(upcomingAllRaw)
        val availableMoedSet = upcomingMoedOptions.map { it.moed }.toSet()
        val effectiveSelectedMoeds = ctrl.selectedUpcomingMoeds.intersect(availableMoedSet)
        val upcomingFilteredRaw = GezerExamRules.filterUpcomingForDisplay(
            upcomingExams = upcomingAllRaw,
            selectedMoeds = effectiveSelectedMoeds,
        )

        val semesterTitles = exams
            .sortedBy { it.semesterOrder }
            .map { it.semesterTitle }
            .distinct()

        val effectiveSemester = if (ctrl.hasExplicitSemesterSelection) {
            ctrl.selectedSemesterTitle?.takeIf { it in semesterTitles }
        } else {
            GezerExamRules.defaultGradesSemesterTitle(exams)?.takeIf { it in semesterTitles }
        }

        val forceShowForHighlighted = ctrl.highlightedExamId != null &&
            exams.any { it.id == ctrl.highlightedExamId && it.gradeStatus != com.betterbgu.app.core.database.ExamGradeStatus.GRADED }
        val effectiveShowAllMoeds = ctrl.showAllMoeds || forceShowForHighlighted

        val filteredGradesRaw = GezerExamRules.filterForGradesView(
            exams = exams,
            selectedSemesterTitle = effectiveSemester,
            showAllMoeds = effectiveShowAllMoeds,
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

        val upcomingAllCards = upcomingAllRaw.map { exam ->
            ExamCardModel(
                exam = exam,
                matchedCourse = resolveCourse(exam.courseNumber, exam.courseName),
                isDownloadingPdf = exam.id in ctrl.downloadingExamIds,
            )
        }
        val upcomingFilteredCards = upcomingFilteredRaw.map { exam ->
            ExamCardModel(
                exam = exam,
                matchedCourse = resolveCourse(exam.courseNumber, exam.courseName),
                isDownloadingPdf = exam.id in ctrl.downloadingExamIds,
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
            CourseGradeCardModel(
                groupKey = group.groupKey,
                semesterOrder = group.semesterOrder,
                semesterTitle = group.semesterTitle,
                courseNumber = group.courseNumber,
                courseName = group.courseName,
                matchedCourse = resolveCourse(group.courseNumber, group.courseName),
                headlineGradeText = group.headlineGradeText,
                headlineGradeValue = group.headlineGradeValue,
                sittings = group.sittings.map { sitting ->
                    ExamSittingModel(
                        exam = sitting,
                        isDownloadingPdf = sitting.id in ctrl.downloadingExamIds,
                    )
                },
            )
        }

        val summarySource = if (effectiveSemester != null) {
            exams.filter { it.semesterTitle == effectiveSemester }
        } else {
            exams
        }
        val summary = GezerExamRules.computeSemesterSummary(
            semesterTitle = effectiveSemester ?: "כל הסמסטרים",
            semesterExams = summarySource,
        ).takeIf { it.gradedCourseCount > 0 }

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
            lastSyncedAtMs = GezerExamRules.resolveLastSyncedAtMs(
                hasGezerId = hasGezerId,
                exams = exams,
                sessionSyncedAtMs = ctrl.lastSessionSyncedAtMs,
            ),
            highlightedExamId = ctrl.highlightedExamId,
            scrollToExamId = ctrl.scrollToExamId,
            returnToBgu4uOnBack = ctrl.returnToBgu4uOnBack,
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
        if (state.isInitialLoading || !state.hasGezerId) return
        if (controls.value.isConnectingId || controls.value.isRefreshing) return
        if (!hasAutoSyncedOnEnter) {
            hasAutoSyncedOnEnter = true
            val isStale = state.lastSyncedAtMs == 0L ||
                (System.currentTimeMillis() - state.lastSyncedAtMs) > STALE_THRESHOLD_MS
            if (isStale) {
                refresh()
            }
        }
    }

    fun onGezerDisconnected() {
        hasAutoSyncedOnEnter = false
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
                returnToBgu4uOnBack = false,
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
                returnToBgu4uOnBack = true,
            )
        }
    }

    fun consumeScrollToExam() {
        controls.update { it.copy(scrollToExamId = null) }
    }

    fun clearExamHighlight() {
        controls.update { it.copy(highlightedExamId = null) }
    }

    fun returnToBgu4uFromGezer() {
        controls.update {
            it.copy(
                selectedTab = ExamsTab.BGU4U,
                returnToBgu4uOnBack = false,
                highlightedExamId = null,
                scrollToExamId = null,
            )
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
            val result = gezerRepository.connectWithIdAndSync(candidateId = trimmed, includeHistory = true)
            result.fold(
                onSuccess = { count ->
                    hasAutoSyncedOnEnter = true
                    controls.update {
                        it.copy(
                            isConnectingId = false,
                            idInputError = null,
                            lastSessionSyncedAtMs = System.currentTimeMillis(),
                        )
                    }
                    snackbarEvent.value = AppSnackbarEvent(
                        message = if (count > 0) "Loaded $count exam records" else "Connected to BGU Gezer",
                    )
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
            val result = gezerRepository.syncExams(includeHistory = true)
            result.fold(
                onSuccess = {
                    hasAutoSyncedOnEnter = true
                    controls.update {
                        it.copy(
                            isRefreshing = false,
                            lastSessionSyncedAtMs = System.currentTimeMillis(),
                        )
                    }
                },
                onFailure = { err ->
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
                                (err as? GezerAuthException)?.isInvalidCredentials == true,
                        )
                    }
                },
            )
        }
    }

    fun openOrDownloadPdf(activityContext: Context, exam: ExamRecordEntity) {
        if (exam.id in controls.value.downloadingExamIds) return
        viewModelScope.launch {
            controls.update { it.copy(downloadingExamIds = it.downloadingExamIds + exam.id) }
            val result = pdfManager.downloadAndOpen(activityContext = activityContext, exam = exam)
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

    fun addSingleExamToCalendar(activityContext: Context, exam: ExamRecordEntity) {
        CalendarExportHelper.openInsertExamEventIntent(activityContext, exam)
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
        val upcomingExams = uiState.value.upcomingExams.map { it.exam }
        val filtered = GezerExamRules.filterUpcomingBySelectedMoeds(
            upcomingExams = upcomingExams,
            selectedMoeds = selectedMoeds,
        )
        if (filtered.isEmpty()) {
            snackbarEvent.value = AppSnackbarEvent(message = "Select at least one exam type to export.")
            return
        }
        viewModelScope.launch {
            CalendarExportHelper.exportAndShareExamsIcs(activityContext, filtered)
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
        private val credentialStore: CredentialStore,
        private val gezerRepository: GezerRepository,
        private val moodleRepository: MoodleRepository,
        private val pdfManager: GezerExamPdfManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ExamsViewModel(
                credentialStore = credentialStore,
                gezerRepository = gezerRepository,
                moodleRepository = moodleRepository,
                pdfManager = pdfManager,
            ) as T
        }
    }

    companion object {
        private const val STALE_THRESHOLD_MS = 5L * 60L * 1000L
    }
}
