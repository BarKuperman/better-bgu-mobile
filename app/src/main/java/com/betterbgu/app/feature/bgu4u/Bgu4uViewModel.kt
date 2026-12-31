package com.betterbgu.app.feature.bgu4u

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.bgu4u.Bgu4uRepository
import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.Bgu4uSemesterKey
import com.betterbgu.app.core.bgu4u.Bgu4uSemesterSummary
import com.betterbgu.app.core.bgu4u.Bgu4uSittingChip
import com.betterbgu.app.core.bgu4u.DistributionKind
import com.betterbgu.app.core.bgu4u.DistributionSharePayload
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
import com.betterbgu.app.core.network.bgu4u.Bgu4uParsers
import com.betterbgu.app.core.network.bgu4u.Bgu4uSittingType
import com.betterbgu.app.core.network.bgu4u.Bgu4uTranscriptReport
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.core.network.bgu4u.ParsedPage22ExamRow
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialStore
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

data class DistributionCohortOption(
    val id: String,
    val label: String,
    val sittingType: Bgu4uSittingType?,
    val midtermNumber: Int? = null,
) {
    val isAll: Boolean get() = sittingType == null
    val isMidterm: Boolean get() = sittingType == Bgu4uSittingType.MIDTERM
    val supportsFinalGrade: Boolean get() = !isMidterm
    val supportsExamGrade: Boolean get() = !isAll

    companion object {
        val ALL = DistributionCohortOption("ALL", "כללי", null)
        val MOED_A = DistributionCohortOption("MOED_A", "מועד א'", Bgu4uSittingType.MOED_A)
        val MOED_B = DistributionCohortOption("MOED_B", "מועד ב'", Bgu4uSittingType.MOED_B)
        val MOED_C = DistributionCohortOption("MOED_C", "מועד ג'", Bgu4uSittingType.MOED_C)
        val MOED_D = DistributionCohortOption("MOED_D", "מועד ד'", Bgu4uSittingType.MOED_D)

        fun midterm(number: Int?, label: String? = null): DistributionCohortOption {
            val resolvedLabel = label?.takeIf { it.isNotBlank() }
                ?: if (number != null) "בוחן $number" else "בוחן"
            return DistributionCohortOption(
                id = "MIDTERM_${number ?: 0}",
                label = resolvedLabel,
                sittingType = Bgu4uSittingType.MIDTERM,
                midtermNumber = number,
            )
        }
    }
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
    val sittingChips: List<Bgu4uSittingChip>,
    val matchedCourse: CourseEntity?,
    val matchedGezerExams: List<ExamRecordEntity>,
) {
    val canShowDistribution: Boolean
        get() = entity.year > 0 && entity.semester > 0 &&
            (status == Bgu4uGradeStatus.GRADED ||
                status == Bgu4uGradeStatus.FAILED ||
                moedGrades.isNotEmpty() ||
                matchedGezerExams.any { it.examGradeValue != null || it.finalGradeValue != null })
}

data class Bgu4uDistributionDisplay(
    val kind: DistributionKind,
    val source: DistributionSource,
    val displayTitle: String,
    val sourceSubtitle: String,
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
    val availableCohorts: List<DistributionCohortOption> = listOf(
        DistributionCohortOption.ALL,
        DistributionCohortOption.MOED_A,
        DistributionCohortOption.MOED_B,
    ),
    val cohort: DistributionCohortOption = DistributionCohortOption.ALL,
    val gradeType: DistributionGradeType = DistributionGradeType.FINAL,
    val isLoading: Boolean = false,
    val isOpeningPdf: Boolean = false,
    val isSharing: Boolean = false,
    val distribution: Bgu4uDistributionDisplay? = null,
    val previewStudentScore: Double? = null,
    val previewStudentScoreLabel: String? = null,
    val isUnavailable: Boolean = false,
    val errorMessage: String? = null,
) {
    val effectiveGradeType: DistributionGradeType
        get() = when {
            cohort.isAll -> DistributionGradeType.FINAL
            cohort.isMidterm -> DistributionGradeType.EXAM
            else -> gradeType
        }

    val activeTerm: Bgu4uDistributionTerm?
        get() = when (cohort.sittingType) {
            null -> Bgu4uDistributionTerm.ALL
            Bgu4uSittingType.MOED_A -> Bgu4uDistributionTerm.MOED_A
            Bgu4uSittingType.MOED_B -> Bgu4uDistributionTerm.MOED_B
            Bgu4uSittingType.MOED_C -> Bgu4uDistributionTerm.MOED_C
            Bgu4uSittingType.MOED_D -> Bgu4uDistributionTerm.MOED_D
            Bgu4uSittingType.MIDTERM, Bgu4uSittingType.OTHER -> null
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
    val gezerLastSyncedAtMs: Long = 0L,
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
    private val gezerRepository: GezerRepository,
) : ViewModel() {

    private val localControls = MutableStateFlow(Bgu4uLocalControls())
    private var syncJob: Job? = null
    private var gezerBackgroundSyncJob: Job? = null
    private var distributionJob: Job? = null
    private var sittingsDiscoveryJob: Job? = null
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
        val cardModels = data.bguCourses.map { record ->
            val matchedMoodle = Bgu4uRules.matchMoodleCourse(record.courseNumber8, data.moodleCourses)
            val matchedGezer = Bgu4uRules.matchGezerExamsForCourse(record, data.gezerExams)
            val status = runCatching { Bgu4uGradeStatus.valueOf(record.gradeStatus) }
                .getOrDefault(Bgu4uGradeStatus.PENDING)
            val moedGrades = Bgu4uRules.decodeMoedGrades(record.moedGradesJson)
            Bgu4uCourseCardModel(
                entity = record,
                displayTitle = Bgu4uRules.resolveDisplayTitle(record, matchedMoodle, matchedGezer),
                displayLecturer = Bgu4uRules.resolveDisplayLecturer(record),
                status = status,
                moedGrades = moedGrades,
                sittingChips = Bgu4uRules.buildCourseSittingChips(moedGrades, matchedGezer),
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
            gezerLastSyncedAtMs = data.gezerExams.maxOfOrNull { it.lastSyncedAt } ?: 0L,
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
        val now = System.currentTimeMillis()
        val isBgu4uStale = state.lastSyncedAtMs <= 0L || (now - state.lastSyncedAtMs) > STALE_SYNC_MS
        val isGezerStale = state.gezerLastSyncedAtMs <= 0L || (now - state.gezerLastSyncedAtMs) > STALE_SYNC_MS
        if (!hasAutoSyncedThisSession) {
            hasAutoSyncedThisSession = true
            if (state.totalCourseCount == 0 || isBgu4uStale) {
                refreshInternal(syncGezerToo = isGezerStale)
            } else if (isGezerStale) {
                refreshGezerSilently()
            }
        }
    }

    fun onDisconnected() {
        hasAutoSyncedThisSession = false
        syncJob?.cancel()
        gezerBackgroundSyncJob?.cancel()
        distributionJob?.cancel()
        sittingsDiscoveryJob?.cancel()
        localControls.value = Bgu4uLocalControls()
    }

    fun selectSemester(key: Bgu4uSemesterKey) {
        localControls.update { it.copy(selectedSemesterId = key.id) }
    }

    fun refresh() {
        refreshInternal(syncGezerToo = true)
    }

    private fun refreshInternal(syncGezerToo: Boolean) {
        if (!uiState.value.hasId) return
        if (syncJob?.isActive == true) return
        val hadError = localControls.value.error != null
        syncJob = viewModelScope.launch {
            localControls.update { it.copy(isRefreshing = true, error = null) }
            val result = coroutineScope {
                val bgu4uDeferred = async {
                    bgu4uRepository.syncTranscriptAndGrades(forceRelogin = hadError)
                }
                val gezerDeferred = if (syncGezerToo) {
                    async {
                        // Fail softly on Gezer so BGU4U transcript grades still succeed even if Gezer is down
                        gezerRepository.syncExams(includeHistory = true)
                    }
                } else {
                    null
                }
                val bgu4uResult = bgu4uDeferred.await()
                gezerDeferred?.await()
                bgu4uResult
            }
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

    private fun refreshGezerSilently() {
        if (gezerBackgroundSyncJob?.isActive == true) return
        gezerBackgroundSyncJob = viewModelScope.launch {
            gezerRepository.syncExams(includeHistory = true)
        }
    }

    fun openDistribution(course: Bgu4uCourseCardModel) {
        if (!course.canShowDistribution) return
        val cachedPage22 = bgu4uRepository.getCachedPage22Sittings(
            courseCode = course.entity.courseCode,
            year = course.entity.year,
            semester = course.entity.semester,
        ).orEmpty()
        val cohorts = buildAvailableCohorts(course, cachedPage22)
        val initialCohort = if (course.status == Bgu4uGradeStatus.PENDING) {
            cohorts.firstOrNull { it.isMidterm } ?: DistributionCohortOption.ALL
        } else {
            DistributionCohortOption.ALL
        }
        val initialType = if (initialCohort.isMidterm) DistributionGradeType.EXAM else DistributionGradeType.FINAL
        val draft = DistributionSheetUiState(
            course = course,
            availableCohorts = cohorts,
            cohort = initialCohort,
            gradeType = initialType,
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
        discoverPage22SittingsInBackground(course)
    }

    fun dismissDistribution() {
        distributionJob?.cancel()
        sittingsDiscoveryJob?.cancel()
        localControls.update { it.copy(distributionSheet = null) }
    }

    fun selectDistributionCohort(cohort: DistributionCohortOption) {
        val current = localControls.value.distributionSheet ?: return
        if (current.cohort.id == cohort.id) return
        val nextGradeType = when {
            cohort.isAll -> DistributionGradeType.FINAL
            cohort.isMidterm -> DistributionGradeType.EXAM
            current.cohort.isMidterm -> DistributionGradeType.FINAL
            else -> current.gradeType
        }
        val next = current.copy(
            cohort = cohort,
            gradeType = nextGradeType,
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
        if (current.cohort.isAll || current.cohort.isMidterm || current.gradeType == gradeType) return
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
        val term = sheet.activeTerm ?: return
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
                term = term,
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

    fun shareDistributionImage(activityContext: Context) {
        val sheet = localControls.value.distributionSheet ?: return
        val dist = sheet.distribution ?: return
        if (sheet.isSharing) return
        viewModelScope.launch {
            localControls.update {
                it.copy(distributionSheet = it.distributionSheet?.copy(isSharing = true))
            }
            val payload = DistributionSharePayload(
                courseTitle = sheet.course.displayTitle,
                courseCode = sheet.course.entity.courseCode,
                semesterLabel = Bgu4uRules.formatSemesterLabelHe(
                    sheet.course.entity.year,
                    sheet.course.entity.semester,
                ),
                displayTitle = dist.displayTitle,
                sourceSubtitle = dist.sourceSubtitle,
                isExamGrade = dist.kind.isExamGrade,
                buckets = dist.buckets,
                totalExaminees = dist.totalExaminees,
                mean = dist.mean,
                stdDev = dist.stdDev,
                passRatePercent = dist.passRatePercent,
                examDate = dist.examDate,
            )
            val result = bgu4uRepository.shareDistributionImage(activityContext, payload)
            result.fold(
                onSuccess = {
                    localControls.update {
                        it.copy(distributionSheet = it.distributionSheet?.copy(isSharing = false))
                    }
                },
                onFailure = { err ->
                    val mapped = AppErrorMapper.from(
                        throwable = err,
                        fallback = "לא ניתן לשתף את תמונת ההתפלגות.",
                        source = ErrorSource.GEZER,
                    )
                    localControls.update {
                        it.copy(
                            distributionSheet = it.distributionSheet?.copy(isSharing = false),
                            snackbarEvent = AppSnackbarEvent(message = mapped.message),
                        )
                    }
                },
            )
        }
    }

    fun shareRegistrarDistributionPdf(activityContext: Context) {
        val sheet = localControls.value.distributionSheet ?: return
        val term = sheet.activeTerm ?: return
        if (sheet.isSharing) return
        viewModelScope.launch {
            localControls.update {
                it.copy(distributionSheet = it.distributionSheet?.copy(isSharing = true))
            }
            val result = bgu4uRepository.shareRegistrarDistributionPdf(
                activityContext = activityContext,
                courseCode = sheet.course.entity.courseCode,
                year = sheet.course.entity.year,
                semester = sheet.course.entity.semester,
                term = term,
                title = "${sheet.course.displayTitle} — התפלגות ציונים (PDF)",
            )
            result.fold(
                onSuccess = {
                    localControls.update {
                        it.copy(distributionSheet = it.distributionSheet?.copy(isSharing = false))
                    }
                },
                onFailure = { err ->
                    val mapped = AppErrorMapper.from(
                        throwable = err,
                        fallback = "לא ניתן לשתף את דוח ההתפלגות הרשמי.",
                        source = ErrorSource.GEZER,
                    )
                    localControls.update {
                        it.copy(
                            distributionSheet = it.distributionSheet?.copy(isSharing = false),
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
                    val term = sheet.activeTerm ?: Bgu4uDistributionTerm.ALL
                    bgu4uRepository.fetchRegistrarDistribution(
                        courseCode = course.entity.courseCode,
                        year = course.entity.year,
                        semester = course.entity.semester,
                        term = term,
                        forceRefresh = forceRefresh,
                    )
                }
                DistributionGradeType.EXAM -> {
                    val sittingType = sheet.cohort.sittingType ?: Bgu4uSittingType.MOED_A
                    bgu4uRepository.fetchLecturerExamDistribution(
                        courseCode = course.entity.courseCode,
                        year = course.entity.year,
                        semester = course.entity.semester,
                        sittingType = sittingType,
                        midtermNumber = sheet.cohort.midtermNumber,
                        customLabelHe = sheet.cohort.label,
                        forceRefresh = forceRefresh,
                    )
                }
            }

            result.fold(
                onSuccess = { entity ->
                    val refreshedPage22 = bgu4uRepository.getCachedPage22Sittings(
                        courseCode = course.entity.courseCode,
                        year = course.entity.year,
                        semester = course.entity.semester,
                    ).orEmpty()
                    val updatedCohorts = buildAvailableCohorts(course, refreshedPage22)
                    val display = entity?.let { toDisplayModel(it, course, sheet) }
                    val (resolvedScore, resolvedLabel) = resolveMatchingStudentScore(course, sheet)
                    localControls.update {
                        it.copy(
                            distributionSheet = it.distributionSheet?.copy(
                                availableCohorts = updatedCohorts,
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

    private fun discoverPage22SittingsInBackground(course: Bgu4uCourseCardModel) {
        sittingsDiscoveryJob?.cancel()
        if (bgu4uRepository.getCachedPage22Sittings(course.entity.courseCode, course.entity.year, course.entity.semester) != null) {
            return
        }
        sittingsDiscoveryJob = viewModelScope.launch {
            bgu4uRepository.fetchPage22Sittings(
                courseCode = course.entity.courseCode,
                year = course.entity.year,
                semester = course.entity.semester,
            ).onSuccess { rows ->
                if (rows.isEmpty()) return@onSuccess
                val updatedCohorts = buildAvailableCohorts(course, rows)
                localControls.update { ctrl ->
                    val current = ctrl.distributionSheet
                    if (current != null && current.course.entity.id == course.entity.id) {
                        val (score, label) = resolveMatchingStudentScore(course, current)
                        ctrl.copy(
                            distributionSheet = current.copy(
                                availableCohorts = updatedCohorts,
                                previewStudentScore = score,
                                previewStudentScoreLabel = label,
                            ),
                        )
                    } else {
                        ctrl
                    }
                }
            }
        }
    }

    private fun buildAvailableCohorts(
        course: Bgu4uCourseCardModel,
        page22Rows: List<ParsedPage22ExamRow>,
    ): List<DistributionCohortOption> {
        val result = mutableListOf(
            DistributionCohortOption.ALL,
            DistributionCohortOption.MOED_A,
            DistributionCohortOption.MOED_B,
        )

        val classifiedGezer = course.matchedGezerExams.map { Bgu4uParsers.classifySittingLabel(it.moed) }

        val hasMoedC = course.moedGrades.any { it.moedNumber == 3 } ||
            classifiedGezer.any { it.type == Bgu4uSittingType.MOED_C } ||
            page22Rows.any { it.sittingType == Bgu4uSittingType.MOED_C }
        if (hasMoedC) {
            result.add(DistributionCohortOption.MOED_C)
        }

        val hasMoedD = course.moedGrades.any { it.moedNumber == 4 } ||
            classifiedGezer.any { it.type == Bgu4uSittingType.MOED_D } ||
            page22Rows.any { it.sittingType == Bgu4uSittingType.MOED_D }
        if (hasMoedD) {
            result.add(DistributionCohortOption.MOED_D)
        }

        val midterms = LinkedHashMap<Int, DistributionCohortOption>()
        for (item in classifiedGezer) {
            if (item.type == Bgu4uSittingType.MIDTERM) {
                val key = item.midtermNumber ?: 0
                midterms.putIfAbsent(key, DistributionCohortOption.midterm(item.midtermNumber, item.displayLabelHe))
            }
        }
        for (row in page22Rows) {
            if (row.sittingType == Bgu4uSittingType.MIDTERM) {
                val key = row.midtermNumber ?: 0
                val label = Bgu4uParsers.classifySittingLabel(row.moedLabel).displayLabelHe
                midterms.putIfAbsent(key, DistributionCohortOption.midterm(row.midtermNumber, label))
            }
        }
        midterms.entries
            .sortedBy { it.key }
            .forEach { result.add(it.value) }

        return result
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
            displayTitle = entity.displayTitle.ifBlank { kind.displayTitleHe },
            sourceSubtitle = entity.sourceSubtitle.ifBlank { kind.sourceSubtitleHe },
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
        val cohort = sheet.cohort
        return when (sheet.effectiveGradeType) {
            DistributionGradeType.FINAL -> when (cohort.sittingType) {
                null -> course.entity.numericGrade?.toDouble() to "הציון הסופי שלך"
                Bgu4uSittingType.MOED_A -> {
                    val gezerFinal = Bgu4uRules.findMatchingGezerExam(course.matchedGezerExams, Bgu4uSittingType.MOED_A)?.finalGradeValue
                    val moedA = course.moedGrades.firstOrNull { it.moedNumber == 1 }?.numericGrade?.toDouble()
                        ?: gezerFinal
                        ?: course.entity.numericGrade?.toDouble()
                    moedA to "סופי (מועד א')"
                }
                Bgu4uSittingType.MOED_B -> {
                    val gezerFinal = Bgu4uRules.findMatchingGezerExam(course.matchedGezerExams, Bgu4uSittingType.MOED_B)?.finalGradeValue
                    val moedB = course.moedGrades.firstOrNull { it.moedNumber == 2 }?.numericGrade?.toDouble()
                        ?: gezerFinal
                    moedB to "סופי (מועד ב')"
                }
                Bgu4uSittingType.MOED_C -> {
                    val gezerFinal = Bgu4uRules.findMatchingGezerExam(course.matchedGezerExams, Bgu4uSittingType.MOED_C)?.finalGradeValue
                    val moedC = course.moedGrades.firstOrNull { it.moedNumber == 3 }?.numericGrade?.toDouble()
                        ?: gezerFinal
                    moedC to "סופי (מועד ג')"
                }
                Bgu4uSittingType.MOED_D -> {
                    val gezerFinal = Bgu4uRules.findMatchingGezerExam(course.matchedGezerExams, Bgu4uSittingType.MOED_D)?.finalGradeValue
                    val moedD = course.moedGrades.firstOrNull { it.moedNumber == 4 }?.numericGrade?.toDouble()
                        ?: gezerFinal
                    moedD to "סופי (מועד ד')"
                }
                else -> null to null
            }
            DistributionGradeType.EXAM -> {
                val sittingType = cohort.sittingType ?: Bgu4uSittingType.MOED_A
                val gezerExam = Bgu4uRules.findMatchingGezerExam(
                    gezerExams = course.matchedGezerExams,
                    sittingType = sittingType,
                    midtermNumber = cohort.midtermNumber,
                )
                val page22Exam = bgu4uRepository.getCachedPage22SittingGrade(
                    courseCode = course.entity.courseCode,
                    year = course.entity.year,
                    semester = course.entity.semester,
                    sittingType = sittingType,
                    midtermNumber = cohort.midtermNumber,
                )
                val label = when (sittingType) {
                    Bgu4uSittingType.MIDTERM -> cohort.label
                    else -> "בחינה (${cohort.label})"
                }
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
