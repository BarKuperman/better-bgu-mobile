package com.betterbgu.app.feature.exams

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.calendar.CalendarExportHelper
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamRecordEntity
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
}

data class ExamCardModel(
    val exam: ExamRecordEntity,
    val matchedCourse: CourseEntity?,
    val isDownloadingPdf: Boolean,
)

data class ExamsUiState(
    val isInitialLoading: Boolean = true,
    val hasGezerId: Boolean = false,
    val isConnectingId: Boolean = false,
    val idInputError: String? = null,
    val isRefreshing: Boolean = false,
    val selectedTab: ExamsTab = ExamsTab.UPCOMING,
    val semesterTitles: List<String> = emptyList(),
    val selectedSemesterTitle: String? = null,
    val showAllMoeds: Boolean = false,
    val upcomingExams: List<ExamCardModel> = emptyList(),
    val gradeExams: List<ExamCardModel> = emptyList(),
    val upcomingMoedOptions: List<ExamMoedOption> = emptyList(),
    val semesterSummary: SemesterGradeSummary? = null,
    val lastSyncedAtMs: Long = 0L,
    val errorMessage: String? = null,
    val needsCredentialUpdate: Boolean = false,
    val snackbarEvent: AppSnackbarEvent? = null,
)

private data class ExamsLocalControls(
    val selectedTab: ExamsTab = ExamsTab.UPCOMING,
    val selectedSemesterTitle: String? = null,
    val showAllMoeds: Boolean = false,
    val isRefreshing: Boolean = false,
    val isConnectingId: Boolean = false,
    val idInputError: String? = null,
    val downloadingExamIds: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val needsCredentialUpdate: Boolean = false,
    val todayEpochDay: Long = GezerExamRules.todayEpochDay(),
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
        val upcomingRaw = GezerExamRules.selectUpcomingScheduled(
            exams = exams,
            todayEpochDay = ctrl.todayEpochDay,
        )
        val semesterTitles = exams
            .sortedBy { it.semesterOrder }
            .map { it.semesterTitle }
            .distinct()

        val effectiveSemester = ctrl.selectedSemesterTitle?.takeIf { it in semesterTitles }

        val filteredGradesRaw = GezerExamRules.filterForGradesView(
            exams = exams,
            selectedSemesterTitle = effectiveSemester,
            showAllMoeds = ctrl.showAllMoeds,
        )

        val courseCache = HashMap<String, CourseEntity?>()
        fun resolveCourse(exam: ExamRecordEntity): CourseEntity? {
            val key = "${exam.courseNumber}|${exam.courseName}"
            return courseCache.getOrPut(key) {
                GezerExamRules.matchMoodleCourse(
                    courseNumber = exam.courseNumber,
                    courseName = exam.courseName,
                    moodleCourses = moodleCourses,
                )
            }
        }

        val upcomingCards = upcomingRaw.map { exam ->
            ExamCardModel(
                exam = exam,
                matchedCourse = resolveCourse(exam),
                isDownloadingPdf = exam.id in ctrl.downloadingExamIds,
            )
        }

        val gradeCards = filteredGradesRaw.map { exam ->
            ExamCardModel(
                exam = exam,
                matchedCourse = resolveCourse(exam),
                isDownloadingPdf = exam.id in ctrl.downloadingExamIds,
            )
        }

        val summarySource = if (effectiveSemester != null) {
            exams.filter { it.semesterTitle == effectiveSemester }
        } else {
            exams
        }
        val summary = GezerExamRules.computeSemesterSummary(
            semesterTitle = effectiveSemester ?: "All semesters",
            semesterExams = summarySource,
        ).takeIf { it.gradedCourseCount > 0 }

        ExamsUiState(
            isInitialLoading = false,
            hasGezerId = hasGezerId,
            isConnectingId = ctrl.isConnectingId,
            idInputError = ctrl.idInputError,
            isRefreshing = ctrl.isRefreshing,
            selectedTab = ctrl.selectedTab,
            semesterTitles = semesterTitles,
            selectedSemesterTitle = effectiveSemester,
            showAllMoeds = ctrl.showAllMoeds,
            upcomingExams = upcomingCards,
            gradeExams = gradeCards,
            upcomingMoedOptions = GezerExamRules.extractMoedOptions(upcomingRaw),
            semesterSummary = summary,
            lastSyncedAtMs = exams.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            errorMessage = ctrl.errorMessage,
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
        if (!hasAutoSyncedOnEnter && !state.isInitialLoading && state.hasGezerId) {
            hasAutoSyncedOnEnter = true
            val isStale = state.lastSyncedAtMs == 0L ||
                (System.currentTimeMillis() - state.lastSyncedAtMs) > STALE_THRESHOLD_MS
            if (isStale) {
                refresh()
            }
        }
    }

    fun refreshClock() {
        val today = GezerExamRules.todayEpochDay()
        if (controls.value.todayEpochDay != today) {
            controls.update { it.copy(todayEpochDay = today) }
        }
    }

    fun selectTab(tab: ExamsTab) {
        controls.update { it.copy(selectedTab = tab) }
    }

    fun selectSemester(semesterTitle: String?) {
        controls.update { it.copy(selectedSemesterTitle = semesterTitle) }
    }

    fun toggleShowAllMoeds() {
        controls.update { it.copy(showAllMoeds = !it.showAllMoeds) }
    }

    fun clearIdInputError() {
        controls.update { it.copy(idInputError = null) }
    }

    fun dismissError() {
        controls.update { it.copy(errorMessage = null, needsCredentialUpdate = false) }
    }

    fun consumeSnackbar() {
        snackbarEvent.value = null
    }

    fun connectWithId(idNumber: String) {
        if (controls.value.isConnectingId) return
        val trimmed = idNumber.trim()
        if (trimmed.isEmpty()) {
            controls.update { it.copy(idInputError = "Please enter your BGU ID or passport number.") }
            return
        }
        viewModelScope.launch {
            controls.update {
                it.copy(
                    isConnectingId = true,
                    idInputError = null,
                    errorMessage = null,
                    needsCredentialUpdate = false,
                )
            }
            val result = gezerRepository.connectWithIdAndSync(candidateId = trimmed, includeHistory = true)
            result.fold(
                onSuccess = { count ->
                    hasAutoSyncedOnEnter = true
                    controls.update { it.copy(isConnectingId = false, idInputError = null) }
                    snackbarEvent.value = AppSnackbarEvent(
                        message = if (count > 0) "Loaded $count exam records" else "Connected to BGU Gezer",
                    )
                },
                onFailure = { error ->
                    controls.update {
                        it.copy(
                            isConnectingId = false,
                            idInputError = error.message?.takeIf { msg -> msg.isNotBlank() }
                                ?: "Could not sign in to BGU Gezer. Check your ID and BGU password.",
                        )
                    }
                },
            )
        }
    }

    fun refresh() {
        if (controls.value.isRefreshing || controls.value.isConnectingId) return
        viewModelScope.launch {
            controls.update { it.copy(isRefreshing = true, errorMessage = null, needsCredentialUpdate = false) }
            val result = gezerRepository.syncExams(includeHistory = true)
            result.fold(
                onSuccess = {
                    hasAutoSyncedOnEnter = true
                    controls.update { it.copy(isRefreshing = false) }
                },
                onFailure = { error ->
                    val authErr = error as? GezerAuthException
                    controls.update {
                        it.copy(
                            isRefreshing = false,
                            errorMessage = error.message?.takeIf { msg -> msg.isNotBlank() }
                                ?: "Could not refresh exams from BGU Gezer.",
                            needsCredentialUpdate = authErr?.isInvalidCredentials == true,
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
                if (authErr?.isInvalidCredentials == true) {
                    controls.update {
                        it.copy(
                            errorMessage = authErr.message,
                            needsCredentialUpdate = true,
                        )
                    }
                } else {
                    snackbarEvent.value = AppSnackbarEvent(
                        message = error.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Could not open exam scan PDF.",
                    )
                }
            }
        }
    }

    fun addSingleExamToCalendar(activityContext: Context, exam: ExamRecordEntity) {
        CalendarExportHelper.openInsertExamEventIntent(activityContext, exam)
            .onFailure { error ->
                snackbarEvent.value = AppSnackbarEvent(
                    message = error.message?.takeIf { msg -> msg.isNotBlank() }
                        ?: "Could not open calendar app.",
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
                        message = error.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Could not export exams to calendar.",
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
