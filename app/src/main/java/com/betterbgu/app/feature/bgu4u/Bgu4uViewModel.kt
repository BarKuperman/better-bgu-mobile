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
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.core.bgu4u.BguCampusCatalog
import com.betterbgu.app.core.bgu4u.BguCatalogDepartmentOption
import com.betterbgu.app.core.bgu4u.BguCatalogSearchHit
import com.betterbgu.app.core.bgu4u.BguCatalogTerm
import com.betterbgu.app.core.bgu4u.BguCourseCatalogRepository
import com.betterbgu.app.core.bgu4u.BguCourseCatalogRules
import com.betterbgu.app.core.bgu4u.DistributionCohortOption
import com.betterbgu.app.core.bgu4u.DistributionKind
import com.betterbgu.app.core.bgu4u.DistributionSharePayload
import com.betterbgu.app.core.bgu4u.DistributionSource
import com.betterbgu.app.core.bgu4u.GezerCourseDistributionTarget
import com.betterbgu.app.core.bgu4u.GradeBandShares
import com.betterbgu.app.core.bgu4u.MultiYearAggregateSummary
import com.betterbgu.app.core.bgu4u.MultiYearRowMetrics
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
import com.betterbgu.app.core.network.bgu4u.Bgu4uSittingType
import com.betterbgu.app.core.network.bgu4u.Bgu4uTranscriptReport
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.core.network.bgu4u.ParsedPage22ExamRow
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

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
    val fetchedAtMs: Long = 0L,
    val studentPosition: StudentDistributionPosition?,
    val studentScoreLabel: String?,
)

enum class MultiYearTrendMetric(val labelHe: String) {
    MEAN("ממוצע"),
    PASS_RATE("עוברים"),
    HIGH_90("90+"),
    FAIL_RATE("נכשלים"),
}

data class MultiYearComparisonRow(
    val term: BguCatalogTerm,
    val resolvedCourseCode: String = "",
    val mean: Double? = null,
    val stdDev: Double? = null,
    val passRatePercent: Double? = null,
    val totalExaminees: Int? = null,
    val buckets: List<GradeDistributionBucket> = emptyList(),
    val bands: GradeBandShares? = null,
    val isLoading: Boolean = false,
    val isUnavailable: Boolean = false,
)

data class MultiYearComparisonUiState(
    val isExpanded: Boolean = false,
    val isLoading: Boolean = false,
    val selectedCohort: Bgu4uDistributionTerm = Bgu4uDistributionTerm.ALL,
    val availableSeasons: List<Int> = emptyList(),
    val selectedSeason: Int? = null,
    val selectedMetric: MultiYearTrendMetric = MultiYearTrendMetric.MEAN,
    val batchLimit: Int = 5,
    val totalMatchingTerms: Int = 0,
    val rows: List<MultiYearComparisonRow> = emptyList(),
    val summary: MultiYearAggregateSummary? = null,
    val errorMessage: String? = null,
)

data class DistributionSheetUiState(
    val courseCode: String,
    val primaryCourseCode: String = courseCode,
    val linkedCodes: List<String> = listOf(courseCode),
    val termCourseCodes: Map<BguCatalogTerm, String> = emptyMap(),
    val displayTitle: String,
    val departmentNameHe: String? = null,
    val campus: BguCampus = BguCampus.BEER_SHEVA,
    val year: Int,
    val semester: Int,
    val offeredTerms: List<BguCatalogTerm> = emptyList(),
    val enrolledCourse: Bgu4uCourseCardModel? = null,
    val knownEnrolledCourses: List<Bgu4uCourseCardModel> = emptyList(),
    val enrolledTerms: List<BguCatalogTerm> = emptyList(),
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
    val multiYearComparison: MultiYearComparisonUiState = MultiYearComparisonUiState(),
) {
    val activeCatalogTerm: BguCatalogTerm get() = BguCatalogTerm(year = year, semester = semester)

    fun resolveCodeForTerm(term: BguCatalogTerm): String {
        termCourseCodes[term]?.let { return it }
        if (linkedCodes.size <= 1) return primaryCourseCode
        val ownEarliest = offeredTerms.lastOrNull { (termCourseCodes[it] ?: primaryCourseCode) == primaryCourseCode }
        return if (ownEarliest != null && term < ownEarliest) {
            linkedCodes.last()
        } else {
            primaryCourseCode
        }
    }

    val isEnrolledSitting: Boolean get() = enrolledCourse != null

    val effectiveGradeType: DistributionGradeType
        get() = when {
            enrolledCourse == null -> DistributionGradeType.FINAL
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

    val matchedGezerExam: ExamRecordEntity?
        get() = enrolledCourse?.let {
            Bgu4uRules.findGezerExamForDistributionCohort(it.matchedGezerExams, cohort)
        }
}

data class HistoricalSearchUiState(
    val isOpen: Boolean = false,
    val campus: BguCampus = BguCampus.BEER_SHEVA,
    val isLoadingCatalog: Boolean = false,
    val catalogCourseCount: Int = 0,
    val catalogYearRange: String? = null,
    val query: String = "",
    val selectedDepartmentCode: String? = null,
    val topDepartments: List<BguCatalogDepartmentOption> = emptyList(),
    val recentCourses: List<BguCatalogSearchHit> = emptyList(),
    val enrolledCoursesOnCampus: List<Bgu4uCourseCardModel> = emptyList(),
    val searchResults: List<BguCatalogSearchHit> = emptyList(),
    val directCodeCandidate: String? = null,
    val catalogError: String? = null,
)

data class Bgu4uUiState(
    val isInitialLoading: Boolean = true,
    val hasId: Boolean = false,
    val isConnectingId: Boolean = false,
    val idInputError: String? = null,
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
    val historicalSearch: HistoricalSearchUiState = HistoricalSearchUiState(),
    val snackbarEvent: AppSnackbarEvent? = null,
)

private data class HistoricalLocalControls(
    val isOpen: Boolean = false,
    val isLoadingCatalog: Boolean = false,
    val catalog: BguCampusCatalog? = null,
    val query: String = "",
    val selectedDepartmentCode: String? = null,
    val searchResults: List<BguCatalogSearchHit> = emptyList(),
    val directCodeCandidate: String? = null,
    val catalogError: String? = null,
)

private data class Bgu4uLocalControls(
    val selectedSemesterId: String? = null,
    val isConnectingId: Boolean = false,
    val idInputError: String? = null,
    val isRefreshing: Boolean = false,
    val isExportingTranscript: Boolean = false,
    val error: AppError? = null,
    val needsCredentialUpdate: Boolean = false,
    val distributionSheet: DistributionSheetUiState? = null,
    val historical: HistoricalLocalControls = HistoricalLocalControls(),
    val snackbarEvent: AppSnackbarEvent? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class Bgu4uViewModel(
    private val credentialStore: CredentialProvider,
    private val bgu4uRepository: Bgu4uRepository,
    moodleRepository: MoodleRepository,
    private val gezerRepository: GezerRepository,
    private val settingsRepository: SettingsRepository,
    private val catalogRepository: BguCourseCatalogRepository,
) : ViewModel() {

    private val localControls = MutableStateFlow(Bgu4uLocalControls())
    private var syncJob: Job? = null
    private var gezerBackgroundSyncJob: Job? = null
    private var distributionJob: Job? = null
    private var sittingsDiscoveryJob: Job? = null
    private var multiYearComparisonJob: Job? = null
    private var catalogLoadJob: Job? = null
    private var catalogRefreshJob: Job? = null
    private var searchJob: Job? = null
    private var hasAutoSyncedThisSession = false

    @Volatile
    private var latestCardModels: List<Bgu4uCourseCardModel> = emptyList()

    @Volatile
    private var latestDetectedStudentCampus: BguCampus? = null

    @Volatile
    private var latestActiveSearchCampus: BguCampus = BguCampus.BEER_SHEVA

    private val campusPrefsFlow = combine(
        settingsRepository.activeHistoricalCampusFlow,
        settingsRepository.detectedBgu4uCampusFlow,
        settingsRepository.activeHistoricalCampusFlow.flatMapLatest { campus ->
            settingsRepository.observeHistoricalRecents(campus)
        },
    ) { activeCampus, detectedCampus, recents ->
        CampusPrefsSnapshot(
            activeSearchCampus = activeCampus,
            detectedStudentCampus = detectedCampus,
            recents = recents,
        )
    }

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
        campusPrefsFlow,
        localControls,
    ) { data, campusPrefs, controls ->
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
        latestCardModels = cardModels
        latestDetectedStudentCampus = campusPrefs.detectedStudentCampus
        latestActiveSearchCampus = campusPrefs.activeSearchCampus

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

        // Build strictly single-campus Historical Search UI state
        val hist = controls.historical
        val activeCatalog = hist.catalog?.takeIf { it.campus == campusPrefs.activeSearchCampus }
        val recentHits = if (activeCatalog != null) {
            campusPrefs.recents.mapNotNull { code ->
                activeCatalog.coursesByCode[code]?.let { course ->
                    BguCatalogSearchHit(
                        course = course,
                        departmentNameHe = activeCatalog.departments[course.departmentCode],
                        matchedAlias = null,
                        matchedPreviousCode = course.previousCodes.firstOrNull(),
                        activeYearRangeHe = BguCourseCatalogRules.formatActiveYearRangeHe(course.terms),
                    )
                }
            }.distinctBy { it.course.courseCode }
        } else {
            emptyList()
        }

        // Only surface the student's own courses in Historical Search when browsing THEIR campus
        // (never combine Beer-Sheva enrolled courses into Eilat search or vice versa).
        val effectiveStudentCampus = campusPrefs.detectedStudentCampus ?: campusPrefs.activeSearchCampus
        val enrolledOnActiveCampus = if (campusPrefs.activeSearchCampus == effectiveStudentCampus) {
            cardModels
                .filter { it.entity.year > 0 && it.entity.semester > 0 }
                .distinctBy { it.entity.courseCode }
                .take(12)
        } else {
            emptyList()
        }

        val catalogRange = activeCatalog?.takeIf { it.minYear > 0 && it.maxYear > 0 }?.let {
            "${it.minYear}–${it.maxYear}"
        }

        val historicalUi = HistoricalSearchUiState(
            isOpen = hist.isOpen,
            campus = campusPrefs.activeSearchCampus,
            isLoadingCatalog = hist.isLoadingCatalog || (hist.isOpen && activeCatalog == null && hist.catalogError == null),
            catalogCourseCount = activeCatalog?.courses?.size ?: 0,
            catalogYearRange = catalogRange,
            query = hist.query,
            selectedDepartmentCode = hist.selectedDepartmentCode,
            topDepartments = activeCatalog?.topDepartments?.take(16).orEmpty(),
            recentCourses = recentHits,
            enrolledCoursesOnCampus = enrolledOnActiveCampus,
            searchResults = if (activeCatalog != null) hist.searchResults else emptyList(),
            directCodeCandidate = hist.directCodeCandidate,
            catalogError = hist.catalogError,
        )

        Bgu4uUiState(
            isInitialLoading = false,
            hasId = data.hasId,
            isConnectingId = controls.isConnectingId,
            idInputError = controls.idInputError,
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
            historicalSearch = historicalUi,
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
        multiYearComparisonJob?.cancel()
        catalogLoadJob?.cancel()
        catalogRefreshJob?.cancel()
        searchJob?.cancel()
        localControls.value = Bgu4uLocalControls()
    }

    fun selectSemester(key: Bgu4uSemesterKey) {
        localControls.update { it.copy(selectedSemesterId = key.id) }
    }

    fun clearIdInputError() {
        localControls.update { it.copy(idInputError = null) }
    }

    fun connectWithId(idNumber: String) {
        if (localControls.value.isConnectingId) return
        val trimmed = idNumber.trim()
        if (trimmed.isEmpty()) {
            localControls.update { it.copy(idInputError = "Please enter your ID or passport number.") }
            return
        }
        viewModelScope.launch {
            localControls.update {
                it.copy(
                    isConnectingId = true,
                    idInputError = null,
                    error = null,
                    needsCredentialUpdate = false,
                )
            }
            val result = gezerRepository.connectWithIdAndSync(candidateId = trimmed, includeHistory = true)
            result.fold(
                onSuccess = {
                    hasAutoSyncedThisSession = true
                    localControls.update { it.copy(isConnectingId = false, idInputError = null) }
                    refreshInternal(syncGezerToo = false)
                },
                onFailure = { error ->
                    localControls.update {
                        it.copy(
                            isConnectingId = false,
                            idInputError = AppErrorMapper.message(
                                throwable = error,
                                fallback = "Could not sign in with your ID. Check your ID and password.",
                                source = ErrorSource.GEZER,
                            ),
                        )
                    }
                },
            )
        }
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

    // ---- Historical Grade Distribution Search (strictly single-campus) ----

    fun openHistoricalSearch() {
        val campus = latestActiveSearchCampus
        val campusChanged = localControls.value.historical.catalog?.campus != campus
        localControls.update {
            it.copy(
                historical = it.historical.copy(
                    isOpen = true,
                    selectedDepartmentCode = if (campusChanged) null else it.historical.selectedDepartmentCode,
                    catalog = if (campusChanged) null else it.historical.catalog,
                    searchResults = if (campusChanged) emptyList() else it.historical.searchResults,
                    catalogError = null,
                ),
            )
        }
        loadCatalogForCampus(campus, triggerCdnCheck = true)
    }

    fun dismissHistoricalSearch() {
        searchJob?.cancel()
        localControls.update {
            it.copy(
                historical = it.historical.copy(
                    isOpen = false,
                ),
            )
        }
    }

    fun selectHistoricalCampus(campus: BguCampus) {
        if (latestActiveSearchCampus == campus && localControls.value.historical.catalog?.campus == campus) {
            return
        }
        latestActiveSearchCampus = campus
        searchJob?.cancel()
        localControls.update {
            it.copy(
                historical = it.historical.copy(
                    selectedDepartmentCode = null,
                    catalog = null,
                    searchResults = emptyList(),
                    isLoadingCatalog = true,
                    catalogError = null,
                ),
            )
        }
        viewModelScope.launch {
            settingsRepository.setSelectedHistoricalCampus(campus)
        }
        loadCatalogForCampus(campus, triggerCdnCheck = true)
    }

    fun updateHistoricalQuery(query: String) {
        localControls.update {
            it.copy(historical = it.historical.copy(query = query))
        }
        runCatalogSearch()
    }

    fun selectHistoricalDepartment(departmentCode: String?) {
        localControls.update {
            val next = if (it.historical.selectedDepartmentCode == departmentCode) null else departmentCode
            it.copy(historical = it.historical.copy(selectedDepartmentCode = next))
        }
        runCatalogSearch()
    }

    fun clearHistoricalRecents() {
        val campus = latestActiveSearchCampus
        viewModelScope.launch {
            settingsRepository.clearHistoricalRecents(campus)
        }
    }

    fun openHistoricalCatalogCourse(hit: BguCatalogSearchHit) {
        val campus = latestActiveSearchCampus
        val course = hit.course
        viewModelScope.launch {
            settingsRepository.recordHistoricalRecent(campus, course.courseCode)
        }

        val matchingEnrolled = findEnrolledCoursesForCodesOnCampus(course.allCodes, campus)
        val latestPublished = currentLikelyPublishedTerm()
        val initialTerm = matchingEnrolled
            .firstOrNull { it.canShowDistribution }
            ?.let { BguCatalogTerm(it.entity.year, it.entity.semester) }
            ?: BguCourseCatalogRules.resolveDefaultHistoricalTerm(
                offeredTerms = course.terms,
                latestLikelyPublished = latestPublished,
            )

        openDistributionForTarget(
            primaryCourseCode = course.courseCode,
            linkedCodes = course.allCodes,
            termCourseCodes = course.termCourseCodes,
            displayTitle = course.nameHe,
            departmentNameHe = hit.departmentNameHe,
            campus = campus,
            year = initialTerm.year,
            semester = initialTerm.semester,
            offeredTerms = mergeTermsWithEnrolled(course.terms, matchingEnrolled),
        )
    }

    /**
     * Opens Historical Grade Distribution for any enrolled course shown in Historical Search's
     * "Your Courses" list — including currently ongoing/ungraded courses (e.g. `232.1.2081`,
     * `232.1.3051`) by resolving their unified catalog lineage (including predecessor `202.*`
     * terms) and defaulting straight to the latest published historical semester when the
     * enrolled semester does not have grades yet.
     */
    fun openHistoricalEnrolledCourse(course: Bgu4uCourseCardModel) {
        val campus = latestActiveSearchCampus
        val cachedCatalog = localControls.value.historical.catalog?.takeIf { it.campus == campus }
        val catalogEntry = cachedCatalog?.coursesByCode?.get(course.entity.courseCode)

        val primaryCode = catalogEntry?.courseCode ?: course.entity.courseCode
        val linkedCodes = catalogEntry?.allCodes ?: listOf(course.entity.courseCode)
        val termCourseCodes = catalogEntry?.termCourseCodes.orEmpty()
        val matchingEnrolled = findEnrolledCoursesForCodesOnCampus(linkedCodes, campus)
        val mergedTerms = mergeTermsWithEnrolled(catalogEntry?.terms.orEmpty(), matchingEnrolled)
        val deptName = catalogEntry?.let { cachedCatalog.departments[it.departmentCode] }

        val targetTerm = if (course.canShowDistribution) {
            BguCatalogTerm(course.entity.year, course.entity.semester)
        } else {
            BguCourseCatalogRules.resolveDefaultHistoricalTerm(
                offeredTerms = mergedTerms,
                latestLikelyPublished = currentLikelyPublishedTerm(),
            )
        }

        openDistributionForTarget(
            primaryCourseCode = primaryCode,
            linkedCodes = linkedCodes,
            termCourseCodes = termCourseCodes,
            displayTitle = catalogEntry?.nameHe ?: course.displayTitle,
            departmentNameHe = deptName,
            campus = campus,
            year = targetTerm.year,
            semester = targetTerm.semester,
            offeredTerms = mergedTerms,
            explicitEnrolledCourse = course.takeIf {
                it.entity.year == targetTerm.year && it.entity.semester == targetTerm.semester
            },
        )
    }

    fun openHistoricalDirectCode(courseCode: String) {
        val normalized = BguCourseCatalogRules.normalizeDirectCourseCode(courseCode) ?: return
        val campus = latestActiveSearchCampus
        val catalog = localControls.value.historical.catalog?.takeIf { it.campus == campus }
        val existing = catalog?.coursesByCode?.get(normalized)
        if (existing != null) {
            openHistoricalCatalogCourse(
                BguCatalogSearchHit(
                    course = existing,
                    departmentNameHe = catalog.departments[existing.departmentCode],
                    matchedAlias = null,
                    matchedPreviousCode = existing.previousCodes.firstOrNull(),
                    activeYearRangeHe = BguCourseCatalogRules.formatActiveYearRangeHe(existing.terms),
                ),
            )
            return
        }

        val matchingEnrolled = findEnrolledCoursesForCodesOnCampus(listOf(normalized), campus)
        val latestPublished = currentLikelyPublishedTerm()
        val initialTerm = matchingEnrolled
            .firstOrNull { it.canShowDistribution }
            ?.let { BguCatalogTerm(it.entity.year, it.entity.semester) }
            ?: latestPublished
        val deptCode = normalized.substringBefore('.')
        val deptName = catalog?.departments?.get(deptCode)

        openDistributionForTarget(
            primaryCourseCode = normalized,
            linkedCodes = listOf(normalized),
            termCourseCodes = emptyMap(),
            displayTitle = matchingEnrolled.firstOrNull()?.displayTitle ?: "קורס $normalized",
            departmentNameHe = deptName,
            campus = campus,
            year = initialTerm.year,
            semester = initialTerm.semester,
            offeredTerms = mergeTermsWithEnrolled(emptyList(), matchingEnrolled),
        )
    }

    private fun loadCatalogForCampus(campus: BguCampus, triggerCdnCheck: Boolean) {
        catalogLoadJob?.cancel()
        catalogLoadJob = viewModelScope.launch {
            localControls.update {
                it.copy(
                    historical = it.historical.copy(
                        isLoadingCatalog = true,
                        catalogError = null,
                    ),
                )
            }
            val result = runCatching { catalogRepository.loadCatalog(campus) }
            result.fold(
                onSuccess = { loaded ->
                    if (latestActiveSearchCampus != campus) return@fold
                    localControls.update {
                        it.copy(
                            historical = it.historical.copy(
                                isLoadingCatalog = false,
                                catalog = loaded,
                                catalogError = null,
                            ),
                        )
                    }
                    runCatalogSearch()
                    if (triggerCdnCheck) {
                        scheduleLazyCdnRefresh(campus)
                    }
                },
                onFailure = { err ->
                    if (latestActiveSearchCampus != campus) return@fold
                    localControls.update {
                        it.copy(
                            historical = it.historical.copy(
                                isLoadingCatalog = false,
                                catalogError = err.message ?: "לא ניתן לטעון את קטלוג הקורסים.",
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun scheduleLazyCdnRefresh(campus: BguCampus) {
        catalogRefreshJob?.cancel()
        catalogRefreshJob = viewModelScope.launch {
            val updated = catalogRepository.refreshCatalogIfStale(campus)
            if (updated != null && latestActiveSearchCampus == campus) {
                localControls.update {
                    it.copy(
                        historical = it.historical.copy(catalog = updated),
                    )
                }
                runCatalogSearch()
            }
        }
    }

    private fun runCatalogSearch() {
        searchJob?.cancel()
        val hist = localControls.value.historical
        val catalog = hist.catalog ?: return
        val query = hist.query
        val dept = hist.selectedDepartmentCode
        searchJob = viewModelScope.launch {
            val (hits, directCode) = withContext(Dispatchers.Default) {
                val results = BguCourseCatalogRules.search(
                    catalog = catalog,
                    query = query,
                    departmentCode = dept,
                    limit = 60,
                )
                val normalized = BguCourseCatalogRules.normalizeDirectCourseCode(query)
                val candidate = normalized?.takeIf { code ->
                    results.none { it.course.courseCode == code || code in it.course.previousCodes }
                }
                results to candidate
            }
            localControls.update {
                if (it.historical.query != query || it.historical.selectedDepartmentCode != dept || it.historical.catalog?.campus != catalog.campus) {
                    it
                } else {
                    it.copy(
                        historical = it.historical.copy(
                            searchResults = hits,
                            directCodeCandidate = directCode,
                        ),
                    )
                }
            }
        }
    }

    // ---- Unified Grade Distribution Sheet (Enrolled + Historical + Term Switcher) ----

    /**
     * Opens the unified Grade Distribution Sheet directly from a Gezer course card.
     * Reuses the matching [Bgu4uCourseCardModel] when available, or constructs a Gezer-backed
     * enrolled course model so midterms (`בוחן`), Page 22/35 lecturer distributions, Registrar
     * PDFs, and personal score highlighting work even before BGU4U transcript sync finishes.
     */
    fun openDistributionFromGezerCourse(
        target: GezerCourseDistributionTarget,
        displayTitle: String,
        matchedCourse: CourseEntity?,
        sittings: List<ExamRecordEntity>,
    ) {
        val targetNumber8 = Bgu4uRules.toCourseNumber8(target.courseCode)
        val matched = latestCardModels.firstOrNull {
            it.entity.year == target.year &&
                it.entity.semester == target.semester &&
                (it.entity.courseCode == target.courseCode || it.entity.courseNumber8 == targetNumber8)
        }
        if (matched != null && matched.canShowDistribution) {
            openDistribution(matched)
            return
        }

        val latestFinal = sittings
            .filter { it.finalGradeValue != null }
            .maxWithOrNull(
                compareBy<ExamRecordEntity> { it.examDateEpochDay ?: Long.MIN_VALUE }
                    .thenBy { it.publishedAtEpochMs },
            )
            ?.finalGradeValue
        val status = if (latestFinal != null) Bgu4uGradeStatus.GRADED else Bgu4uGradeStatus.PENDING
        val syntheticEntity = Bgu4uCourseRecordEntity(
            id = Bgu4uRules.buildCourseRecordId(target.year, target.semester, target.courseCode, rowIndex = 0),
            degreeCode = "1",
            year = target.year,
            semester = target.semester,
            rowOrder = 0,
            courseCode = target.courseCode,
            courseNumber8 = targetNumber8,
            groupNumber = sittings.firstOrNull()?.groupNumber.orEmpty(),
            titleHe = displayTitle,
            titleEn = displayTitle,
            lecturerHe = null,
            lecturerEn = "",
            courseType = "",
            gradeRaw = latestFinal?.let { kotlin.math.round(it).toInt().toString() } ?: "",
            numericGrade = latestFinal?.let { kotlin.math.round(it).toInt() },
            gradeStatus = status.name,
            credits = 0.0,
            hours = 0.0,
            moedGradesJson = "[]",
            lastSyncedAt = 0L,
        )
        val syntheticModel = Bgu4uCourseCardModel(
            entity = syntheticEntity,
            displayTitle = displayTitle,
            displayLecturer = "",
            status = status,
            moedGrades = emptyList(),
            sittingChips = Bgu4uRules.buildCourseSittingChips(emptyList(), sittings),
            matchedCourse = matchedCourse,
            matchedGezerExams = sittings,
        )
        if (syntheticModel.canShowDistribution) {
            openDistribution(syntheticModel)
        }
    }

    fun openDistribution(course: Bgu4uCourseCardModel) {
        if (!course.canShowDistribution) return
        val campus = latestActiveSearchCampus
        val cachedCatalog = localControls.value.historical.catalog?.takeIf { it.campus == campus }
        val catalogEntry = cachedCatalog?.coursesByCode?.get(course.entity.courseCode)
        val primaryCode = catalogEntry?.courseCode ?: course.entity.courseCode
        val linkedCodes = catalogEntry?.allCodes ?: listOf(course.entity.courseCode)
        val termCourseCodes = catalogEntry?.termCourseCodes.orEmpty()
        val matchingEnrolled = findEnrolledCoursesForCodesOnCampus(linkedCodes, campus)
        val initialOffered = mergeTermsWithEnrolled(catalogEntry?.terms.orEmpty(), matchingEnrolled)

        openDistributionForTarget(
            primaryCourseCode = primaryCode,
            linkedCodes = linkedCodes,
            termCourseCodes = termCourseCodes,
            displayTitle = course.displayTitle,
            departmentNameHe = catalogEntry?.let { cachedCatalog.departments[it.departmentCode] },
            campus = campus,
            year = course.entity.year,
            semester = course.entity.semester,
            offeredTerms = initialOffered,
            explicitEnrolledCourse = course,
        )

        // Hydrate catalog offered-terms, lineage links, & department metadata asynchronously
        // (for smooth ‹/› stepping across prior years & 202<->232 renumberings!) without delaying chart load.
        if (catalogEntry == null) {
            viewModelScope.launch {
                val loaded = runCatching { catalogRepository.loadCatalog(campus) }.getOrNull() ?: return@launch
                val entry = loaded.coursesByCode[course.entity.courseCode] ?: return@launch
                val allEnrolled = findEnrolledCoursesForCodesOnCampus(entry.allCodes, campus)
                val mergedTerms = mergeTermsWithEnrolled(entry.terms, allEnrolled)
                val deptName = loaded.departments[entry.departmentCode]
                localControls.update { ctrl ->
                    val sheet = ctrl.distributionSheet
                    if (sheet != null &&
                        (sheet.courseCode == course.entity.courseCode || course.entity.courseCode in sheet.linkedCodes) &&
                        sheet.campus == campus
                    ) {
                        val combinedEnrolled = (sheet.knownEnrolledCourses + allEnrolled)
                            .distinctBy { it.entity.id }
                        val latestPublished = currentLikelyPublishedTerm()
                        val updatedSeasons = BguCourseCatalogRules.availableComparisonSeasons(
                            offeredTerms = mergedTerms,
                            latestLikelyPublished = latestPublished,
                            activeTerm = sheet.activeCatalogTerm,
                        )
                        val updatedComparison = if (!sheet.multiYearComparison.isExpanded && sheet.multiYearComparison.rows.isEmpty()) {
                            sheet.multiYearComparison.copy(
                                availableSeasons = updatedSeasons,
                                selectedSeason = BguCourseCatalogRules.resolveDefaultComparisonSeason(
                                    offeredTerms = mergedTerms,
                                    activeTerm = sheet.activeCatalogTerm,
                                    latestLikelyPublished = latestPublished,
                                ),
                            )
                        } else {
                            sheet.multiYearComparison.copy(availableSeasons = updatedSeasons)
                        }
                        ctrl.copy(
                            distributionSheet = sheet.copy(
                                primaryCourseCode = entry.courseCode,
                                linkedCodes = entry.allCodes,
                                termCourseCodes = entry.termCourseCodes,
                                offeredTerms = mergedTerms,
                                knownEnrolledCourses = combinedEnrolled,
                                enrolledTerms = combinedEnrolled
                                    .map { BguCatalogTerm(it.entity.year, it.entity.semester) }
                                    .distinct()
                                    .sortedDescending(),
                                departmentNameHe = sheet.departmentNameHe ?: deptName,
                                multiYearComparison = updatedComparison,
                            ),
                        )
                    } else {
                        ctrl
                    }
                }
            }
        }
    }

    private fun openDistributionForTarget(
        primaryCourseCode: String,
        linkedCodes: List<String>,
        termCourseCodes: Map<BguCatalogTerm, String>,
        displayTitle: String,
        departmentNameHe: String?,
        campus: BguCampus,
        year: Int,
        semester: Int,
        offeredTerms: List<BguCatalogTerm>,
        explicitEnrolledCourse: Bgu4uCourseCardModel? = null,
    ) {
        multiYearComparisonJob?.cancel()
        val activeTerm = BguCatalogTerm(year = year, semester = semester)
        val effectiveCode = explicitEnrolledCourse?.entity?.courseCode
            ?: termCourseCodes[activeTerm]
            ?: run {
                val ownEarliest = offeredTerms.lastOrNull { (termCourseCodes[it] ?: primaryCourseCode) == primaryCourseCode }
                if (linkedCodes.size > 1 && ownEarliest != null && activeTerm < ownEarliest) {
                    linkedCodes.last()
                } else {
                    primaryCourseCode
                }
            }

        val matchingEnrolledList = buildList {
            if (explicitEnrolledCourse != null) add(explicitEnrolledCourse)
            addAll(findEnrolledCoursesForCodesOnCampus(linkedCodes, campus))
        }.distinctBy { it.entity.id }
        val enrolledForTerm = matchingEnrolledList.firstOrNull {
            it.entity.year == year && it.entity.semester == semester
        }
        val enrolledTerms = matchingEnrolledList
            .map { BguCatalogTerm(it.entity.year, it.entity.semester) }
            .distinct()
            .sortedDescending()

        val cohorts = if (enrolledForTerm != null) {
            val cachedPage22 = bgu4uRepository.getCachedPage22Sittings(
                courseCode = effectiveCode,
                year = year,
                semester = semester,
                institution = campus.institutionCode,
            ).orEmpty()
            buildAvailableCohorts(enrolledForTerm, cachedPage22)
        } else {
            REGISTRAR_DEFAULT_COHORTS
        }

        val initialCohort = if (enrolledForTerm != null) {
            Bgu4uRules.resolveInitialCohort(enrolledForTerm.status, cohorts)
        } else {
            DistributionCohortOption.ALL
        }
        val initialType = if (
            enrolledForTerm != null &&
            (initialCohort.isMidterm || (enrolledForTerm.status == Bgu4uGradeStatus.PENDING && !initialCohort.isAll))
        ) {
            DistributionGradeType.EXAM
        } else {
            DistributionGradeType.FINAL
        }

        val latestPublished = currentLikelyPublishedTerm()
        val initialSeasons = BguCourseCatalogRules.availableComparisonSeasons(
            offeredTerms = offeredTerms,
            latestLikelyPublished = latestPublished,
            activeTerm = activeTerm,
        )
        val initialDefaultSeason = BguCourseCatalogRules.resolveDefaultComparisonSeason(
            offeredTerms = offeredTerms,
            activeTerm = activeTerm,
            latestLikelyPublished = latestPublished,
        )

        val draft = DistributionSheetUiState(
            courseCode = effectiveCode,
            primaryCourseCode = primaryCourseCode,
            linkedCodes = linkedCodes,
            termCourseCodes = termCourseCodes,
            displayTitle = displayTitle,
            departmentNameHe = departmentNameHe,
            campus = campus,
            year = year,
            semester = semester,
            offeredTerms = offeredTerms,
            enrolledCourse = enrolledForTerm,
            knownEnrolledCourses = matchingEnrolledList,
            enrolledTerms = enrolledTerms,
            availableCohorts = cohorts,
            cohort = initialCohort,
            gradeType = initialType,
            isLoading = true,
            multiYearComparison = MultiYearComparisonUiState(
                isExpanded = false,
                availableSeasons = initialSeasons,
                selectedSeason = initialDefaultSeason,
                batchLimit = MULTI_YEAR_MAX_TERMS,
            ),
        )
        val (score, scoreLabel) = resolveMatchingStudentScore(draft)
        localControls.update {
            it.copy(
                distributionSheet = draft.copy(
                    previewStudentScore = score,
                    previewStudentScoreLabel = scoreLabel,
                ),
            )
        }
        loadActiveDistribution(forceRefresh = false)
        if (enrolledForTerm != null) {
            discoverPage22SittingsInBackground(enrolledForTerm, campus)
        } else {
            sittingsDiscoveryJob?.cancel()
        }
    }

    fun selectDistributionTerm(year: Int, semester: Int) {
        val current = localControls.value.distributionSheet ?: return
        if (current.year == year && current.semester == semester) return
        val nextTerm = BguCatalogTerm(year = year, semester = semester)
        val matchingEnrolledList = (current.knownEnrolledCourses +
            findEnrolledCoursesForCodesOnCampus(current.linkedCodes, current.campus))
            .distinctBy { it.entity.id }
        val enrolledForTerm = matchingEnrolledList.firstOrNull {
            it.entity.year == year && it.entity.semester == semester
        }
        val nextCourseCode = enrolledForTerm?.entity?.courseCode ?: current.resolveCodeForTerm(nextTerm)

        val cohorts = if (enrolledForTerm != null) {
            val cachedPage22 = bgu4uRepository.getCachedPage22Sittings(
                courseCode = nextCourseCode,
                year = year,
                semester = semester,
                institution = current.campus.institutionCode,
            ).orEmpty()
            buildAvailableCohorts(enrolledForTerm, cachedPage22)
        } else {
            REGISTRAR_DEFAULT_COHORTS
        }
        val (nextCohort, nextGradeType) = resolveCohortAndGradeTypeForTermSwitch(
            enrolledForTerm = enrolledForTerm,
            cohorts = cohorts,
            previousCohort = current.cohort,
            previousGradeType = current.gradeType,
        )

        val nextComparison = if (!current.multiYearComparison.isExpanded && current.multiYearComparison.rows.isEmpty()) {
            val latestPublished = currentLikelyPublishedTerm()
            current.multiYearComparison.copy(
                availableSeasons = BguCourseCatalogRules.availableComparisonSeasons(
                    offeredTerms = current.offeredTerms,
                    latestLikelyPublished = latestPublished,
                    activeTerm = nextTerm,
                ),
                selectedSeason = BguCourseCatalogRules.resolveDefaultComparisonSeason(
                    offeredTerms = current.offeredTerms,
                    activeTerm = nextTerm,
                    latestLikelyPublished = latestPublished,
                ),
            )
        } else {
            current.multiYearComparison
        }

        val next = current.copy(
            courseCode = nextCourseCode,
            year = year,
            semester = semester,
            enrolledCourse = enrolledForTerm,
            knownEnrolledCourses = matchingEnrolledList,
            enrolledTerms = matchingEnrolledList
                .map { BguCatalogTerm(it.entity.year, it.entity.semester) }
                .distinct()
                .sortedDescending(),
            availableCohorts = cohorts,
            cohort = nextCohort,
            gradeType = nextGradeType,
            isLoading = true,
            isUnavailable = false,
            errorMessage = null,
            multiYearComparison = nextComparison,
        )
        val (score, scoreLabel) = resolveMatchingStudentScore(next)
        localControls.update {
            it.copy(
                distributionSheet = next.copy(
                    previewStudentScore = score,
                    previewStudentScoreLabel = scoreLabel,
                ),
            )
        }
        loadActiveDistribution(forceRefresh = false)
        if (enrolledForTerm != null) {
            discoverPage22SittingsInBackground(enrolledForTerm, current.campus)
        } else {
            sittingsDiscoveryJob?.cancel()
        }
    }

    fun stepDistributionTerm(delta: Int) {
        val current = localControls.value.distributionSheet ?: return
        val maxYear = maxOf(
            current.offeredTerms.firstOrNull()?.year ?: 0,
            currentLikelyPublishedTerm().year + 1,
        )
        val nextTerm = BguCourseCatalogRules.stepTerm(
            current = current.activeCatalogTerm,
            delta = delta,
            offeredTerms = current.offeredTerms,
            minYear = MIN_PICKER_YEAR,
            maxYear = maxYear,
        ) ?: return
        selectDistributionTerm(nextTerm.year, nextTerm.semester)
    }

    fun toggleMultiYearComparison() {
        val sheet = localControls.value.distributionSheet ?: return
        val existing = sheet.multiYearComparison
        if (existing.isExpanded) {
            multiYearComparisonJob?.cancel()
            localControls.update {
                it.copy(
                    distributionSheet = it.distributionSheet?.copy(
                        multiYearComparison = existing.copy(isExpanded = false, isLoading = false),
                    ),
                )
            }
            return
        }

        // Reuse already-loaded rows for this course if available
        if (existing.rows.isNotEmpty() && existing.rows.none { it.isLoading }) {
            localControls.update {
                it.copy(
                    distributionSheet = it.distributionSheet?.copy(
                        multiYearComparison = existing.copy(isExpanded = true),
                    ),
                )
            }
            return
        }

        val latestPublished = currentLikelyPublishedTerm()
        val seasons = BguCourseCatalogRules.availableComparisonSeasons(
            offeredTerms = sheet.offeredTerms,
            latestLikelyPublished = latestPublished,
            activeTerm = sheet.activeCatalogTerm,
        )
        val defaultSeason = if (existing.rows.isEmpty()) {
            BguCourseCatalogRules.resolveDefaultComparisonSeason(
                offeredTerms = sheet.offeredTerms,
                activeTerm = sheet.activeCatalogTerm,
                latestLikelyPublished = latestPublished,
            )
        } else {
            existing.selectedSeason
        }
        loadMultiYearComparisonRows(
            sheet = sheet,
            selectedCohort = existing.selectedCohort,
            selectedSeason = defaultSeason,
            availableSeasons = seasons,
            selectedMetric = existing.selectedMetric,
            batchLimit = existing.batchLimit.coerceAtLeast(MULTI_YEAR_MAX_TERMS),
            preserveLoadedRows = existing.rows,
        )
    }

    fun selectMultiYearCohort(cohort: Bgu4uDistributionTerm) {
        val sheet = localControls.value.distributionSheet ?: return
        val existing = sheet.multiYearComparison
        if (!existing.isExpanded || existing.selectedCohort == cohort) return
        loadMultiYearComparisonRows(
            sheet = sheet,
            selectedCohort = cohort,
            selectedSeason = existing.selectedSeason,
            availableSeasons = existing.availableSeasons,
            selectedMetric = existing.selectedMetric,
            batchLimit = existing.batchLimit,
            preserveLoadedRows = emptyList(),
        )
    }

    fun selectMultiYearSeason(season: Int?) {
        val sheet = localControls.value.distributionSheet ?: return
        val existing = sheet.multiYearComparison
        if (!existing.isExpanded || existing.selectedSeason == season) return
        loadMultiYearComparisonRows(
            sheet = sheet,
            selectedCohort = existing.selectedCohort,
            selectedSeason = season,
            availableSeasons = existing.availableSeasons,
            selectedMetric = existing.selectedMetric,
            batchLimit = MULTI_YEAR_MAX_TERMS,
            preserveLoadedRows = existing.rows,
        )
    }

    fun selectMultiYearMetric(metric: MultiYearTrendMetric) {
        localControls.update { ctrl ->
            val sheet = ctrl.distributionSheet ?: return@update ctrl
            if (sheet.multiYearComparison.selectedMetric == metric) return@update ctrl
            ctrl.copy(
                distributionSheet = sheet.copy(
                    multiYearComparison = sheet.multiYearComparison.copy(selectedMetric = metric),
                ),
            )
        }
    }

    fun loadMoreMultiYearTerms() {
        val sheet = localControls.value.distributionSheet ?: return
        val existing = sheet.multiYearComparison
        if (!existing.isExpanded || existing.isLoading) return
        if (existing.rows.size >= existing.totalMatchingTerms) return
        loadMultiYearComparisonRows(
            sheet = sheet,
            selectedCohort = existing.selectedCohort,
            selectedSeason = existing.selectedSeason,
            availableSeasons = existing.availableSeasons,
            selectedMetric = existing.selectedMetric,
            batchLimit = existing.batchLimit + MULTI_YEAR_MAX_TERMS,
            preserveLoadedRows = existing.rows,
        )
    }

    private fun loadMultiYearComparisonRows(
        sheet: DistributionSheetUiState,
        selectedCohort: Bgu4uDistributionTerm,
        selectedSeason: Int?,
        availableSeasons: List<Int>,
        selectedMetric: MultiYearTrendMetric,
        batchLimit: Int,
        preserveLoadedRows: List<MultiYearComparisonRow>,
    ) {
        val selection = BguCourseCatalogRules.selectMultiYearComparisonTermsWithTotal(
            offeredTerms = sheet.offeredTerms,
            activeTerm = sheet.activeCatalogTerm,
            latestLikelyPublished = currentLikelyPublishedTerm(),
            seasonFilter = selectedSeason,
            maxTerms = batchLimit,
        )
        val preservedByTerm = preserveLoadedRows
            .filter { !it.isLoading }
            .associateBy { it.term }

        val initialRows = selection.terms.map { term ->
            preservedByTerm[term] ?: MultiYearComparisonRow(
                term = term,
                resolvedCourseCode = sheet.resolveCodeForTerm(term),
                isLoading = true,
            )
        }
        val anyPending = initialRows.any { it.isLoading }
        val initialSummary = computeMultiYearSummaryFromRows(
            rows = initialRows,
            showSeasonInsight = selectedSeason == null && !anyPending,
        )

        localControls.update {
            it.copy(
                distributionSheet = it.distributionSheet?.copy(
                    multiYearComparison = MultiYearComparisonUiState(
                        isExpanded = true,
                        isLoading = anyPending,
                        selectedCohort = selectedCohort,
                        availableSeasons = availableSeasons,
                        selectedSeason = selectedSeason,
                        selectedMetric = selectedMetric,
                        batchLimit = batchLimit,
                        totalMatchingTerms = selection.totalMatchingCount,
                        rows = initialRows,
                        summary = initialSummary,
                        errorMessage = null,
                    ),
                ),
            )
        }

        multiYearComparisonJob?.cancel()
        if (!anyPending) return

        val primaryCode = sheet.primaryCourseCode
        val campus = sheet.campus
        val snapshotSheet = sheet
        multiYearComparisonJob = viewModelScope.launch {
            val rows = initialRows.toMutableList()
            val pendingIndices = rows.indices.filter { rows[it].isLoading }
            for ((stepIdx, rowIdx) in pendingIndices.withIndex()) {
                val term = rows[rowIdx].term
                val termCode = snapshotSheet.resolveCodeForTerm(term)
                val startedMs = System.currentTimeMillis()
                val res = bgu4uRepository.fetchRegistrarDistribution(
                    courseCode = termCode,
                    year = term.year,
                    semester = term.semester,
                    term = selectedCohort,
                    institution = campus.institutionCode,
                    allowLecturerFallback = false,
                    forceRefresh = false,
                )
                val elapsedMs = System.currentTimeMillis() - startedMs
                val updatedRow = res.fold(
                    onSuccess = { entity ->
                        if (entity == null) {
                            MultiYearComparisonRow(
                                term = term,
                                resolvedCourseCode = termCode,
                                isUnavailable = true,
                            )
                        } else {
                            val buckets = Bgu4uRules.decodeBuckets(entity.bucketsJson)
                            MultiYearComparisonRow(
                                term = term,
                                resolvedCourseCode = termCode,
                                mean = entity.mean,
                                stdDev = entity.stdDev,
                                passRatePercent = Bgu4uRules.computePassRatePercent(buckets, entity.totalExaminees),
                                totalExaminees = entity.totalExaminees,
                                buckets = buckets,
                                bands = Bgu4uRules.computeGradeBandShares(buckets, entity.totalExaminees),
                            )
                        }
                    },
                    onFailure = {
                        MultiYearComparisonRow(
                            term = term,
                            resolvedCourseCode = termCode,
                            isUnavailable = true,
                        )
                    },
                )
                rows[rowIdx] = updatedRow
                val finished = stepIdx == pendingIndices.lastIndex
                val updatedSummary = computeMultiYearSummaryFromRows(
                    rows = rows,
                    showSeasonInsight = selectedSeason == null && finished,
                )
                localControls.update { ctrl ->
                    val currentSheet = ctrl.distributionSheet
                    if (currentSheet != null &&
                        currentSheet.primaryCourseCode == primaryCode &&
                        currentSheet.campus == campus &&
                        currentSheet.multiYearComparison.selectedCohort == selectedCohort &&
                        currentSheet.multiYearComparison.selectedSeason == selectedSeason
                    ) {
                        ctrl.copy(
                            distributionSheet = currentSheet.copy(
                                multiYearComparison = currentSheet.multiYearComparison.copy(
                                    isLoading = !finished,
                                    rows = rows.toList(),
                                    summary = updatedSummary,
                                ),
                            ),
                        )
                    } else {
                        ctrl
                    }
                }
                // Only pace real network calls; Room cache hits return almost instantaneously
                if (!finished && elapsedMs >= 25L) {
                    delay(MULTI_YEAR_PACING_MS)
                }
            }
        }
    }

    private fun computeMultiYearSummaryFromRows(
        rows: List<MultiYearComparisonRow>,
        showSeasonInsight: Boolean,
    ): MultiYearAggregateSummary? {
        val loadedMetrics = rows.mapNotNull { row ->
            if (row.isLoading || row.isUnavailable) return@mapNotNull null
            if (row.mean == null && row.buckets.isEmpty()) return@mapNotNull null
            MultiYearRowMetrics(
                semester = row.term.semester,
                mean = row.mean,
                totalExaminees = row.totalExaminees ?: 0,
                buckets = row.buckets,
            )
        }
        return Bgu4uRules.computeMultiYearSummary(
            rows = loadedMetrics,
            showSeasonInsight = showSeasonInsight,
        )
    }

    fun dismissDistribution() {
        distributionJob?.cancel()
        sittingsDiscoveryJob?.cancel()
        multiYearComparisonJob?.cancel()
        localControls.update { it.copy(distributionSheet = null) }
    }

    fun selectDistributionCohort(cohort: DistributionCohortOption) {
        val current = localControls.value.distributionSheet ?: return
        if (current.cohort.id == cohort.id) return
        val nextGradeType = when {
            !current.isEnrolledSitting -> DistributionGradeType.FINAL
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
        val (score, scoreLabel) = resolveMatchingStudentScore(next)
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
        if (!current.isEnrolledSitting || current.cohort.isAll || current.cohort.isMidterm || current.gradeType == gradeType) {
            return
        }
        val next = current.copy(
            gradeType = gradeType,
            isLoading = true,
            isUnavailable = false,
            errorMessage = null,
        )
        val (score, scoreLabel) = resolveMatchingStudentScore(next)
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

    fun refreshDistribution() {
        val sheet = localControls.value.distributionSheet ?: return
        if (sheet.isLoading) return
        loadActiveDistribution(forceRefresh = true)
        sheet.enrolledCourse?.let { enrolled ->
            discoverPage22SittingsInBackground(enrolled, sheet.campus, forceRefresh = true)
        }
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
                courseCode = sheet.courseCode,
                year = sheet.year,
                semester = sheet.semester,
                term = term,
                institution = sheet.campus.institutionCode,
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
            val yearFormat = settingsRepository.currentSettings().academicYearFormat
            val semLabel = buildString {
                append(Bgu4uRules.formatSemesterLabelHe(sheet.year, sheet.semester, yearFormat))
                if (sheet.campus == BguCampus.EILAT) {
                    append(" · קמפוס אילת")
                }
            }
            val payload = DistributionSharePayload(
                courseTitle = sheet.displayTitle,
                courseCode = sheet.courseCode,
                semesterLabel = semLabel,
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
                courseCode = sheet.courseCode,
                year = sheet.year,
                semester = sheet.semester,
                term = term,
                title = "${sheet.displayTitle} — התפלגות ציונים (PDF)",
                institution = sheet.campus.institutionCode,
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

            val result: Result<Bgu4uGradeDistributionEntity?> = when (sheet.effectiveGradeType) {
                DistributionGradeType.FINAL -> {
                    val term = sheet.activeTerm ?: Bgu4uDistributionTerm.ALL
                    bgu4uRepository.fetchRegistrarDistribution(
                        courseCode = sheet.courseCode,
                        year = sheet.year,
                        semester = sheet.semester,
                        term = term,
                        institution = sheet.campus.institutionCode,
                        allowLecturerFallback = sheet.isEnrolledSitting,
                        forceRefresh = forceRefresh,
                    )
                }
                DistributionGradeType.EXAM -> {
                    val sittingType = sheet.cohort.sittingType ?: Bgu4uSittingType.MOED_A
                    bgu4uRepository.fetchLecturerExamDistribution(
                        courseCode = sheet.courseCode,
                        year = sheet.year,
                        semester = sheet.semester,
                        sittingType = sittingType,
                        midtermNumber = sheet.cohort.midtermNumber,
                        customLabelHe = sheet.cohort.label,
                        institution = sheet.campus.institutionCode,
                        forceRefresh = forceRefresh,
                    )
                }
            }

            result.fold(
                onSuccess = { entity ->
                    val updatedCohorts = if (sheet.enrolledCourse != null) {
                        val refreshedPage22 = bgu4uRepository.getCachedPage22Sittings(
                            courseCode = sheet.courseCode,
                            year = sheet.year,
                            semester = sheet.semester,
                            institution = sheet.campus.institutionCode,
                        ).orEmpty()
                        buildAvailableCohorts(sheet.enrolledCourse, refreshedPage22)
                    } else {
                        REGISTRAR_DEFAULT_COHORTS
                    }
                    val display = entity?.let { toDisplayModel(it, sheet) }
                    val (resolvedScore, resolvedLabel) = resolveMatchingStudentScore(sheet)
                    localControls.update {
                        val current = it.distributionSheet ?: return@update it
                        if (current.courseCode != sheet.courseCode ||
                            current.year != sheet.year ||
                            current.semester != sheet.semester ||
                            current.campus != sheet.campus
                        ) {
                            return@update it
                        }
                        val activeCohort = current.cohort.takeIf { c ->
                            updatedCohorts.any { opt -> opt.id == c.id }
                        } ?: updatedCohorts.firstOrNull() ?: DistributionCohortOption.ALL
                        it.copy(
                            distributionSheet = current.copy(
                                availableCohorts = updatedCohorts,
                                cohort = activeCohort,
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

    private fun discoverPage22SittingsInBackground(
        course: Bgu4uCourseCardModel,
        campus: BguCampus,
        forceRefresh: Boolean = false,
    ) {
        sittingsDiscoveryJob?.cancel()
        if (!forceRefresh && bgu4uRepository.getCachedPage22Sittings(
                courseCode = course.entity.courseCode,
                year = course.entity.year,
                semester = course.entity.semester,
                institution = campus.institutionCode,
            ) != null
        ) {
            return
        }
        sittingsDiscoveryJob = viewModelScope.launch {
            bgu4uRepository.fetchPage22Sittings(
                courseCode = course.entity.courseCode,
                year = course.entity.year,
                semester = course.entity.semester,
                institution = campus.institutionCode,
                forceRefresh = forceRefresh,
            ).onSuccess { rows ->
                if (rows.isEmpty()) return@onSuccess
                val updatedCohorts = buildAvailableCohorts(course, rows)
                localControls.update { ctrl ->
                    val current = ctrl.distributionSheet
                    if (current != null &&
                        current.enrolledCourse?.entity?.id == course.entity.id &&
                        current.year == course.entity.year &&
                        current.semester == course.entity.semester &&
                        current.campus == campus
                    ) {
                        val (score, label) = resolveMatchingStudentScore(current)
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

    private fun findEnrolledCoursesForCodesOnCampus(
        courseCodes: Collection<String>,
        campus: BguCampus,
    ): List<Bgu4uCourseCardModel> {
        val studentCampus = latestDetectedStudentCampus
        if (studentCampus != null && campus != studentCampus) return emptyList()
        val codeSet = courseCodes.toSet()
        return latestCardModels.filter {
            it.entity.courseCode in codeSet && it.entity.year > 0 && it.entity.semester > 0
        }
    }

    private fun mergeTermsWithEnrolled(
        catalogTerms: List<BguCatalogTerm>,
        enrolledCourses: List<Bgu4uCourseCardModel>,
    ): List<BguCatalogTerm> {
        val merged = LinkedHashSet<BguCatalogTerm>(catalogTerms.size + enrolledCourses.size)
        merged.addAll(catalogTerms)
        for (c in enrolledCourses) {
            if (c.entity.year > 0 && c.entity.semester > 0) {
                merged.add(BguCatalogTerm(c.entity.year, c.entity.semester))
            }
        }
        return merged.sortedDescending()
    }

    private fun currentLikelyPublishedTerm(): BguCatalogTerm {
        val today = LocalDate.now(ZoneId.of("Asia/Jerusalem"))
        return BguCourseCatalogRules.latestLikelyPublishedTerm(
            calendarYear = today.year,
            calendarMonth1To12 = today.monthValue,
        )
    }

    private fun buildAvailableCohorts(
        course: Bgu4uCourseCardModel,
        page22Rows: List<ParsedPage22ExamRow>,
    ): List<DistributionCohortOption> = Bgu4uRules.buildAvailableCohorts(
        status = course.status,
        moedGrades = course.moedGrades,
        matchedGezerExams = course.matchedGezerExams,
        page22Rows = page22Rows,
    )

    private fun toDisplayModel(
        entity: Bgu4uGradeDistributionEntity,
        sheet: DistributionSheetUiState,
    ): Bgu4uDistributionDisplay {
        val kind = runCatching { DistributionKind.valueOf(entity.kind) }
            .getOrDefault(DistributionKind.FINAL_ALL)
        val source = runCatching { DistributionSource.valueOf(entity.source) }
            .getOrDefault(DistributionSource.REGISTRAR_PDF)
        val buckets = Bgu4uRules.decodeBuckets(entity.bucketsJson)
        val passRate = Bgu4uRules.computePassRatePercent(buckets, entity.totalExaminees)

        val (studentScore, scoreLabel) = resolveMatchingStudentScore(sheet)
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
            fetchedAtMs = entity.fetchedAt,
            studentPosition = position,
            studentScoreLabel = scoreLabel,
        )
    }

    private fun resolveMatchingStudentScore(
        sheet: DistributionSheetUiState,
    ): Pair<Double?, String?> {
        val course = sheet.enrolledCourse ?: return null to null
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
                    institution = sheet.campus.institutionCode,
                )
                val label = when (sittingType) {
                    Bgu4uSittingType.MIDTERM -> cohort.label
                    else -> "בחינה (${cohort.label})"
                }
                (page22Exam ?: gezerExam?.examGradeValue) to label
            }
        }
    }

    private data class CampusPrefsSnapshot(
        val activeSearchCampus: BguCampus,
        val detectedStudentCampus: BguCampus?,
        val recents: List<String>,
    )

    private data class Bgu4uDataSnapshot(
        val hasId: Boolean,
        val summary: Bgu4uTranscriptSummaryEntity?,
        val bguCourses: List<Bgu4uCourseRecordEntity>,
        val moodleCourses: List<CourseEntity>,
        val gezerExams: List<ExamRecordEntity>,
    )

    class Factory(
        private val credentialStore: CredentialProvider,
        private val bgu4uRepository: Bgu4uRepository,
        private val moodleRepository: MoodleRepository,
        private val gezerRepository: GezerRepository,
        private val settingsRepository: SettingsRepository,
        private val catalogRepository: BguCourseCatalogRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return Bgu4uViewModel(
                credentialStore = credentialStore,
                bgu4uRepository = bgu4uRepository,
                moodleRepository = moodleRepository,
                gezerRepository = gezerRepository,
                settingsRepository = settingsRepository,
                catalogRepository = catalogRepository,
            ) as T
        }
    }

    companion object {
        private const val STALE_SYNC_MS = 15 * 60 * 1_000L
        private const val MIN_PICKER_YEAR = 1998
        private const val MULTI_YEAR_MAX_TERMS = 5
        private const val MULTI_YEAR_PACING_MS = 150L
        private val REGISTRAR_DEFAULT_COHORTS = listOf(
            DistributionCohortOption.ALL,
            DistributionCohortOption.MOED_A,
            DistributionCohortOption.MOED_B,
        )

        /**
         * Resolves the active cohort & grade type when switching semesters inside
         * [GradeDistributionSheet]:
         * - Switching to a non-enrolled historical term uses Registrar `FINAL` (`ALL` if the
         *   previous cohort was a midterm or not present in Registrar defaults).
         * - Returning to an enrolled ongoing (`PENDING`) sitting (e.g. a course with only `בוחן 1`
         *   graded so far) restores its active sitting via [Bgu4uRules.resolveInitialCohort] and
         *   switches to `EXAM` instead of getting stuck on unavailable `ALL`/`FINAL`.
         */
        internal fun resolveCohortAndGradeTypeForTermSwitch(
            enrolledForTerm: Bgu4uCourseCardModel?,
            cohorts: List<DistributionCohortOption>,
            previousCohort: DistributionCohortOption,
            previousGradeType: DistributionGradeType,
        ): Pair<DistributionCohortOption, DistributionGradeType> {
            if (enrolledForTerm == null) {
                val nextCohort = previousCohort.takeIf { prev -> cohorts.any { it.id == prev.id } }
                    ?: cohorts.firstOrNull()
                    ?: DistributionCohortOption.ALL
                return nextCohort to DistributionGradeType.FINAL
            }

            val nextCohort = when {
                enrolledForTerm.status == Bgu4uGradeStatus.PENDING ->
                    Bgu4uRules.resolveInitialCohort(enrolledForTerm.status, cohorts)
                cohorts.any { it.id == previousCohort.id } -> previousCohort
                else -> Bgu4uRules.resolveInitialCohort(enrolledForTerm.status, cohorts)
            }
            val nextGradeType = when {
                nextCohort.isAll -> DistributionGradeType.FINAL
                nextCohort.isMidterm -> DistributionGradeType.EXAM
                enrolledForTerm.status == Bgu4uGradeStatus.PENDING -> DistributionGradeType.EXAM
                previousCohort.isMidterm -> DistributionGradeType.FINAL
                else -> previousGradeType
            }
            return nextCohort to nextGradeType
        }
    }
}
