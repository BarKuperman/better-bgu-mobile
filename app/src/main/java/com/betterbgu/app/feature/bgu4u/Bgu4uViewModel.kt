package com.betterbgu.app.feature.bgu4u

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.bgu4u.Bgu4uRepository
import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.Bgu4uSemesterKey
import com.betterbgu.app.core.bgu4u.Bgu4uSemesterSummary
import com.betterbgu.app.core.bgu4u.DistributionKind
import com.betterbgu.app.core.bgu4u.DistributionSource
import com.betterbgu.app.core.bgu4u.StudentDistributionPosition
import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.Bgu4uGradeDistributionEntity
import com.betterbgu.app.core.database.Bgu4uTranscriptSummaryEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.exams.GezerRepository
import com.betterbgu.app.core.network.bgu4u.Bgu4uAuthException
import com.betterbgu.app.core.network.bgu4u.Bgu4uDistributionTerm
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import com.betterbgu.app.core.network.bgu4u.Bgu4uMoedGrade
import com.betterbgu.app.core.network.bgu4u.Bgu4uTranscriptReport
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialStore
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DistributionCohort {
    ALL,
    MOED_A,
    MOED_B,
}

enum class DistributionGradeType {
    FINAL,
    EXAM,
}

data class Bgu4uCourseCardModel(
    val entity: Bgu4uCourseRecordEntity,
    val displayTitle: String,
    val displayLecturer: String,
    val status: Bgu4uGradeStatus,
    val moedGrades: List<Bgu4uMoedGrade>,
    val matchedCourse: CourseEntity?,
    val matchedGezerExams: List<ExamRecordEntity>,
) {
    val canShowDistribution: Boolean
        get() = entity.year > 0 && entity.semester > 0 &&
            (status == Bgu4uGradeStatus.GRADED || status == Bgu4uGradeStatus.FAILED || moedGrades.isNotEmpty())
}

data class Bgu4uDistributionDisplay(
    val kind: DistributionKind,
    val source: DistributionSource,
    val buckets: List<GradeDistributionBucket>,
    val totalExaminees: Int,
    val mean: Double?,
    val stdDev: Double?,
    val passRatePercent: Double?,
    val examDate: String?,
    val dataDate: String?,
    val studentPosition: StudentDistributionPosition?,
    val studentScoreLabel: String?,
)

data class DistributionSheetUiState(
    val course: Bgu4uCourseCardModel,
    val cohort: DistributionCohort = DistributionCohort.ALL,
    val gradeType: DistributionGradeType = DistributionGradeType.FINAL,
    val isLoading: Boolean = false,
    val isOpeningPdf: Boolean = false,
    val distribution: Bgu4uDistributionDisplay? = null,
    val previewStudentScore: Double? = null,
    val previewStudentScoreLabel: String? = null,
    val isUnavailable: Boolean = false,
    val errorMessage: String? = null,
) {
    val effectiveGradeType: DistributionGradeType
        get() = if (cohort == DistributionCohort.ALL) DistributionGradeType.FINAL else gradeType

    val activeTerm: Bgu4uDistributionTerm
        get() = when (cohort) {
            DistributionCohort.ALL -> Bgu4uDistributionTerm.ALL
            DistributionCohort.MOED_A -> Bgu4uDistributionTerm.MOED_A
            DistributionCohort.MOED_B -> Bgu4uDistributionTerm.MOED_B
        }
}

data class Bgu4uUiState(
    val isInitialLoading: Boolean = true,
    val hasId: Boolean = false,
    val isRefreshing: Boolean = false,
    val isExportingTranscript: Boolean = false,
    val summary: Bgu4uTranscriptSummaryEntity? = null,
    val semesters: List<Bgu4uSemesterKey> = emptyList(),
    val selectedSemester: Bgu4uSemesterKey? = null,
    val selectedSemesterSummary: Bgu4uSemesterSummary? = null,
    val visibleCourses: List<Bgu4uCourseCardModel> = emptyList(),
    val totalCourseCount: Int = 0,
    val lastSyncedAtMs: Long = 0L,
    val error: AppError? = null,
    val needsCredentialUpdate: Boolean = false,
    val distributionSheet: DistributionSheetUiState? = null,
    val snackbarEvent: AppSnackbarEvent? = null,
)

private data class Bgu4uLocalControls(
    val selectedSemesterId: String? = null,
    val isRefreshing: Boolean = false,
    val isExportingTranscript: Boolean = false,
    val error: AppError? = null,
    val needsCredentialUpdate: Boolean = false,
    val distributionSheet: DistributionSheetUiState? = null,
    val snackbarEvent: AppSnackbarEvent? = null,
)

class Bgu4uViewModel(
    private val credentialStore: CredentialStore,
    private val bgu4uRepository: Bgu4uRepository,
    moodleRepository: MoodleRepository,
    gezerRepository: GezerRepository,
) : ViewModel() {

    private val localControls = MutableStateFlow(Bgu4uLocalControls())
    private var syncJob: Job? = null
    private var distributionJob: Job? = null
    private var hasAutoSyncedThisSession = false

    private val dataFlow = combine(
        credentialStore.hasGezerIdFlow,
        bgu4uRepository.observePrimarySummary(),
        bgu4uRepository.observeAllCourses(),
        moodleRepository.observeCourses(com.betterbgu.app.core.network.CourseClassification.ALL),
        gezerRepository.observeExams(),
    ) { hasId, summary, bguCourses, moodleCourses, gezerExams ->
        Bgu4uDataSnapshot(
            hasId = hasId,
            summary = summary,
            bguCourses = bguCourses,
            moodleCourses = moodleCourses,
            gezerExams = gezerExams,
        )
    }

    val uiState: StateFlow<Bgu4uUiState> = combine(
        dataFlow,
        localControls,
    ) { data, controls ->
        val gezerByCourse8 = data.gezerExams.groupBy { it.courseNumber.trim() }

        val cardModels = data.bguCourses.map { record ->
            val matchedMoodle = Bgu4uRules.matchMoodleCourse(record.courseNumber8, data.moodleCourses)
            val matchedGezer = gezerByCourse8[record.courseNumber8].orEmpty()
            val status = runCatching { Bgu4uGradeStatus.valueOf(record.gradeStatus) }
                .getOrDefault(Bgu4uGradeStatus.PENDING)
            Bgu4uCourseCardModel(
                entity = record,
                displayTitle = Bgu4uRules.resolveDisplayTitle(record, matchedMoodle, matchedGezer),
                displayLecturer = Bgu4uRules.resolveDisplayLecturer(record),
                status = status,
                moedGrades = Bgu4uRules.decodeMoedGrades(record.moedGradesJson),
                matchedCourse = matchedMoodle,
                matchedGezerExams = matchedGezer,
            )
        }

        // Group distinct semesters (newest academic year/semester first, exemptions last)
        val semesterKeys = cardModels
            .map { Bgu4uSemesterKey(it.entity.year, it.entity.semester) }
            .distinct()
            .sortedWith(
                compareByDescending<Bgu4uSemesterKey> { if (it.year == 0) Int.MIN_VALUE else it.year }
                    .thenByDescending { it.semester },
            )

        // Default to the latest semester that has at least one graded course, otherwise latest semester
        val defaultSemester = semesterKeys.firstOrNull { key ->
            key.year > 0 && cardModels.any {
                it.entity.year == key.year &&
                    it.entity.semester == key.semester &&
                    it.status == Bgu4uGradeStatus.GRADED
            }
        } ?: semesterKeys.firstOrNull()

        val selectedSemester = controls.selectedSemesterId
            ?.let { id -> semesterKeys.firstOrNull { it.id == id } }
            ?: defaultSemester

        val visibleCourses = if (selectedSemester != null) {
            cardModels.filter {
                it.entity.year == selectedSemester.year && it.entity.semester == selectedSemester.semester
            }
        } else {
            emptyList()
        }

        val semSummary = selectedSemester?.let { key ->
            Bgu4uRules.computeSemesterSummary(key, visibleCourses.map { it.entity })
        }

        Bgu4uUiState(
            isInitialLoading = false,
            hasId = data.hasId,
            isRefreshing = controls.isRefreshing,
            isExportingTranscript = controls.isExportingTranscript,
            summary = data.summary,
            semesters = semesterKeys,
            selectedSemester = selectedSemester,
            selectedSemesterSummary = semSummary,
            visibleCourses = visibleCourses,
            totalCourseCount = cardModels.size,
            lastSyncedAtMs = data.summary?.lastSyncedAt ?: 0L,
            error = controls.error,
            needsCredentialUpdate = controls.needsCredentialUpdate,
            distributionSheet = controls.distributionSheet,
            snackbarEvent = controls.snackbarEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = Bgu4uUiState(isInitialLoading = true),
    )

    fun onTabSelected() {
        val state = uiState.value
        if (!state.hasId || state.isInitialLoading) return
        val isStale = state.lastSyncedAtMs <= 0L ||
            (System.currentTimeMillis() - state.lastSyncedAtMs) > STALE_SYNC_MS
        if (!hasAutoSyncedThisSession && (state.totalCourseCount == 0 || isStale)) {
            hasAutoSyncedThisSession = true
            refresh()
        }
    }

    fun onDisconnected() {
        hasAutoSyncedThisSession = false
        syncJob?.cancel()
        distributionJob?.cancel()
        localControls.value = Bgu4uLocalControls()
    }

    fun selectSemester(key: Bgu4uSemesterKey) {
        localControls.update { it.copy(selectedSemesterId = key.id) }
    }

    fun refresh() {
        if (!uiState.value.hasId) return
        if (syncJob?.isActive == true) return
        val hadError = localControls.value.error != null
        syncJob = viewModelScope.launch {
            localControls.update { it.copy(isRefreshing = true, error = null) }
            val result = bgu4uRepository.syncTranscriptAndGrades(forceRelogin = hadError)
            result.fold(
                onSuccess = {
                    localControls.update {
                        it.copy(
                            isRefreshing = false,
                            error = null,
                            needsCredentialUpdate = false,
                        )
                    }
                },
                onFailure = { err ->
                    val mapped = AppErrorMapper.from(
                        throwable = err,
                        fallback = "Couldn't refresh BGU4U grades.",
                        source = ErrorSource.GEZER,
                        hasCachedData = uiState.value.totalCourseCount > 0,
                    )
                    val authErr = err as? Bgu4uAuthException
                    localControls.update {
                        it.copy(
                            isRefreshing = false,
                            error = mapped,
                            needsCredentialUpdate = authErr?.isInvalidCredentials == true || mapped.needsCredentialUpdate,
                        )
                    }
                },
            )
        }
    }

    fun openDistribution(course: Bgu4uCourseCardModel) {
        if (!course.canShowDistribution) return
        val draft = DistributionSheetUiState(
            course = course,
            cohort = DistributionCohort.ALL,
            gradeType = DistributionGradeType.FINAL,
            isLoading = true,
        )
        val (score, scoreLabel) = resolveMatchingStudentScore(course, draft)
        localControls.update {
            it.copy(
                distributionSheet = draft.copy(
                    previewStudentScore = score,
                    previewStudentScoreLabel = scoreLabel,
                ),
            )
        }
        loadActiveDistribution(forceRefresh = false)
    }

    fun dismissDistribution() {
        distributionJob?.cancel()
        localControls.update { it.copy(distributionSheet = null) }
    }

    fun selectDistributionCohort(cohort: DistributionCohort) {
        val current = localControls.value.distributionSheet ?: return
        if (current.cohort == cohort) return
        val next = current.copy(
            cohort = cohort,
            isLoading = true,
            isUnavailable = false,
            errorMessage = null,
        )
        val (score, scoreLabel) = resolveMatchingStudentScore(current.course, next)
        localControls.update {
            it.copy(
                distributionSheet = next.copy(
                    previewStudentScore = score,
                    previewStudentScoreLabel = scoreLabel,
                ),
            )
        }
        loadActiveDistribution(forceRefresh = false)
    }

    fun selectDistributionGradeType(gradeType: DistributionGradeType) {
        val current = localControls.value.distributionSheet ?: return
        if (current.cohort == DistributionCohort.ALL || current.gradeType == gradeType) return
        val next = current.copy(
            gradeType = gradeType,
            isLoading = true,
            isUnavailable = false,
            errorMessage = null,
        )
        val (score, scoreLabel) = resolveMatchingStudentScore(current.course, next)
        localControls.update {
            it.copy(
                distributionSheet = next.copy(
                    previewStudentScore = score,
                    previewStudentScoreLabel = scoreLabel,
                ),
            )
        }
        loadActiveDistribution(forceRefresh = false)
    }

    fun retryDistribution() {
        if (localControls.value.distributionSheet?.errorMessage != null) {
            bgu4uRepository.clearSession()
        }
        loadActiveDistribution(forceRefresh = true)
    }

    fun openRegistrarDistributionPdf(activityContext: Context) {
        val sheet = localControls.value.distributionSheet ?: return
        if (sheet.isOpeningPdf) return
        viewModelScope.launch {
            localControls.update {
                it.copy(distributionSheet = it.distributionSheet?.copy(isOpeningPdf = true))
            }
            val result = bgu4uRepository.openRegistrarDistributionPdf(
                activityContext = activityContext,
                courseCode = sheet.course.entity.courseCode,
                year = sheet.course.entity.year,
                semester = sheet.course.entity.semester,
                term = sheet.activeTerm,
            )
            result.fold(
                onSuccess = {
                    localControls.update {
                        it.copy(distributionSheet = it.distributionSheet?.copy(isOpeningPdf = false))
                    }
                },
                onFailure = { err ->
                    val mapped = AppErrorMapper.from(
                        throwable = err,
                        fallback = "לא ניתן לפתוח את דוח ההתפלגות הרשמי.",
                        source = ErrorSource.GEZER,
                    )
                    localControls.update {
                        it.copy(
                            distributionSheet = it.distributionSheet?.copy(isOpeningPdf = false),
                            snackbarEvent = AppSnackbarEvent(message = mapped.message),
                        )
                    }
                },
            )
        }
    }

    fun exportTranscriptPdf(
        activityContext: Context,
        report: Bgu4uTranscriptReport,
        includeMoeds: Boolean,
        share: Boolean,
    ) {
        if (localControls.value.isExportingTranscript) return
        viewModelScope.launch {
            localControls.update { it.copy(isExportingTranscript = true) }
            val result = bgu4uRepository.exportTranscriptPdf(
                activityContext = activityContext,
                report = report,
                includeMoeds = includeMoeds,
                share = share,
            )
            result.fold(
                onSuccess = {
                    localControls.update { it.copy(isExportingTranscript = false) }
                },
                onFailure = { err ->
                    val mapped = AppErrorMapper.from(
                        throwable = err,
                        fallback = "לא ניתן לפתוח את גיליון הציונים.",
                        source = ErrorSource.GEZER,
                    )
                    localControls.update {
                        it.copy(
                            isExportingTranscript = false,
                            snackbarEvent = AppSnackbarEvent(message = mapped.message),
                        )
                    }
                },
            )
        }
    }

    fun dismissError() {
        localControls.update { it.copy(error = null) }
    }

    fun consumeSnackbar() {
        localControls.update { it.copy(snackbarEvent = null) }
    }

    private fun loadActiveDistribution(forceRefresh: Boolean) {
        val sheet = localControls.value.distributionSheet ?: return
        distributionJob?.cancel()
        distributionJob = viewModelScope.launch {
            localControls.update {
                it.copy(
                    distributionSheet = it.distributionSheet?.copy(
                        isLoading = true,
                        isUnavailable = false,
                        errorMessage = null,
                    ),
                )
            }

            val course = sheet.course
            val result: Result<Bgu4uGradeDistributionEntity?> = when (sheet.effectiveGradeType) {
                DistributionGradeType.FINAL -> {
                    bgu4uRepository.fetchRegistrarDistribution(
                        courseCode = course.entity.courseCode,
                        year = course.entity.year,
                        semester = course.entity.semester,
                        term = sheet.activeTerm,
                        forceRefresh = forceRefresh,
                    )
                }
                DistributionGradeType.EXAM -> {
                    val moedNum = if (sheet.cohort == DistributionCohort.MOED_B) 2 else 1
                    bgu4uRepository.fetchLecturerExamDistribution(
                        courseCode = course.entity.courseCode,
                        year = course.entity.year,
                        semester = course.entity.semester,
                        moedNumber = moedNum,
                        forceRefresh = forceRefresh,
                    )
                }
            }

            result.fold(
                onSuccess = { entity ->
                    val display = entity?.let { toDisplayModel(it, course, sheet) }
                    val (resolvedScore, resolvedLabel) = resolveMatchingStudentScore(course, sheet)
                    localControls.update {
                        it.copy(
                            distributionSheet = it.distributionSheet?.copy(
                                isLoading = false,
                                distribution = display,
                                previewStudentScore = resolvedScore,
                                previewStudentScoreLabel = resolvedLabel,
                                isUnavailable = display == null,
                                errorMessage = null,
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    val mapped = AppErrorMapper.from(
                        throwable = err,
                        fallback = "לא ניתן לטעון את התפלגות הציונים.",
                        source = ErrorSource.GEZER,
                    )
                    localControls.update {
                        it.copy(
                            distributionSheet = it.distributionSheet?.copy(
                                isLoading = false,
                                distribution = null,
                                isUnavailable = false,
                                errorMessage = mapped.message,
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun toDisplayModel(
        entity: Bgu4uGradeDistributionEntity,
        course: Bgu4uCourseCardModel,
        sheet: DistributionSheetUiState,
    ): Bgu4uDistributionDisplay {
        val kind = runCatching { DistributionKind.valueOf(entity.kind) }
            .getOrDefault(DistributionKind.FINAL_ALL)
        val source = runCatching { DistributionSource.valueOf(entity.source) }
            .getOrDefault(DistributionSource.REGISTRAR_PDF)
        val buckets = Bgu4uRules.decodeBuckets(entity.bucketsJson)
        val passRate = Bgu4uRules.computePassRatePercent(buckets, entity.totalExaminees)

        val (studentScore, scoreLabel) = resolveMatchingStudentScore(course, sheet)
        val position = Bgu4uRules.computeStudentPosition(
            score = studentScore,
            buckets = buckets,
            totalExaminees = entity.totalExaminees,
            mean = entity.mean,
        )

        return Bgu4uDistributionDisplay(
            kind = kind,
            source = source,
            buckets = buckets,
            totalExaminees = entity.totalExaminees,
            mean = entity.mean,
            stdDev = entity.stdDev,
            passRatePercent = passRate,
            examDate = entity.examDate,
            dataDate = entity.dataDate,
            studentPosition = position,
            studentScoreLabel = scoreLabel,
        )
    }

    private fun resolveMatchingStudentScore(
        course: Bgu4uCourseCardModel,
        sheet: DistributionSheetUiState,
    ): Pair<Double?, String?> {
        return when (sheet.effectiveGradeType) {
            DistributionGradeType.FINAL -> when (sheet.cohort) {
                DistributionCohort.ALL -> course.entity.numericGrade?.toDouble() to "הציון הסופי שלך"
                DistributionCohort.MOED_A -> {
                    val moedA = course.moedGrades.firstOrNull { it.moedNumber == 1 }?.numericGrade?.toDouble()
                        ?: course.entity.numericGrade?.toDouble()
                    moedA to "סופי (מועד א')"
                }
                DistributionCohort.MOED_B -> {
                    val moedB = course.moedGrades.firstOrNull { it.moedNumber == 2 }?.numericGrade?.toDouble()
                    moedB to "סופי (מועד ב')"
                }
            }
            DistributionGradeType.EXAM -> {
                val moedNum = if (sheet.cohort == DistributionCohort.MOED_B) 2 else 1
                val targetMoedMarker = if (moedNum == 2) "ב" else "א"
                val gezerExam = course.matchedGezerExams.firstOrNull {
                    it.moed.contains(targetMoedMarker) && it.examGradeValue != null
                }
                val page22Exam = bgu4uRepository.getCachedPage22ExamGrade(
                    courseCode = course.entity.courseCode,
                    year = course.entity.year,
                    semester = course.entity.semester,
                    moedNumber = moedNum,
                )
                val label = if (moedNum == 2) "בחינה (מועד ב')" else "בחינה (מועד א')"
                (page22Exam ?: gezerExam?.examGradeValue) to label
            }
        }
    }

    private data class Bgu4uDataSnapshot(
        val hasId: Boolean,
        val summary: Bgu4uTranscriptSummaryEntity?,
        val bguCourses: List<Bgu4uCourseRecordEntity>,
        val moodleCourses: List<CourseEntity>,
        val gezerExams: List<ExamRecordEntity>,
    )

    class Factory(
        private val credentialStore: CredentialStore,
        private val bgu4uRepository: Bgu4uRepository,
        private val moodleRepository: MoodleRepository,
        private val gezerRepository: GezerRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return Bgu4uViewModel(
                credentialStore = credentialStore,
                bgu4uRepository = bgu4uRepository,
                moodleRepository = moodleRepository,
                gezerRepository = gezerRepository,
            ) as T
        }
    }

    companion object {
        private const val STALE_SYNC_MS = 15 * 60 * 1_000L
    }
}
