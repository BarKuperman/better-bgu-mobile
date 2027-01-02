package com.betterbgu.app.feature.grades

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.bgu4u.Bgu4uRepository
import com.betterbgu.app.core.bgu4u.GezerCourseDistributionTarget
import com.betterbgu.app.core.calendar.CalendarExportHelper
import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.CourseGradeItemEntity
import com.betterbgu.app.core.database.CourseGradeSummaryEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.exams.CourseExamMatchRules
import com.betterbgu.app.core.exams.ExamScheduleDetails
import com.betterbgu.app.core.exams.ExamSyncCoordinator
import com.betterbgu.app.core.exams.ExamSyncOutcome
import com.betterbgu.app.core.exams.GezerExamPdfManager
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.core.exams.GezerRepository
import com.betterbgu.app.core.mobitti.MobittiRepository
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.network.gezer.GezerAuthException
import com.betterbgu.app.core.network.mobitti.MobittiAuthException
import com.betterbgu.app.core.repository.CourseSectionSyncRules
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.feature.exams.ExamCardModel
import com.betterbgu.app.feature.exams.ExamSittingModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CourseTotalHeroUi(
    val gradeFormatted: String,
    val rangeFormatted: String,
    val percentageFormatted: String,
    val letterGradeFormatted: String,
    val progressFraction: Float?,
    val gradedItemCount: Int,
    val totalItemCount: Int,
    val averageFormatted: String,
)

data class GradeCategoryGroupUi(
    val key: String,
    val title: String,
    val summaryRow: CourseGradeItemEntity?,
    val items: List<CourseGradeItemEntity>,
    val isExpanded: Boolean,
)

data class CourseExamsSectionUi(
    val hasGezerId: Boolean = false,
    val course: CourseEntity? = null,
    val todayEpochDay: Long = GezerExamRules.todayEpochDay(),
    val upcomingExams: List<ExamCardModel> = emptyList(),
    val pastSittings: List<ExamSittingModel> = emptyList(),
    val allMatchedGezerSittings: List<ExamRecordEntity> = emptyList(),
    val hasHiddenUnattemptedSittings: Boolean = false,
    val showAllSittings: Boolean = false,
    val semesterTitle: String? = null,
    val headlineGradeText: String? = null,
    val headlineGradeValue: Double? = null,
    val isHeadlineFromBgu4u: Boolean = false,
    val distributionTarget: GezerCourseDistributionTarget? = null,
    val lastSyncedAtMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val error: AppError? = null,
    val needsCredentialUpdate: Boolean = false,
) {
    val hasUpcoming: Boolean get() = upcomingExams.isNotEmpty()
    val hasPastOrGrade: Boolean
        get() = pastSittings.isNotEmpty() ||
            hasHiddenUnattemptedSittings ||
            !headlineGradeText.isNullOrBlank() ||
            distributionTarget != null
    val hasAnyExamData: Boolean get() = hasUpcoming || hasPastOrGrade
    val canShowDistribution: Boolean get() = distributionTarget != null
}

data class CourseGradesUiState(
    val isInitialLoading: Boolean = true,
    val courseTotal: CourseTotalHeroUi? = null,
    val categories: List<GradeCategoryGroupUi> = emptyList(),
    val expandedFeedbackIds: Set<String> = emptySet(),
    val hasMoodleGrades: Boolean = false,
    val exams: CourseExamsSectionUi = CourseExamsSectionUi(),
    val hasAnyData: Boolean = false,
    val isRefreshing: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val error: AppError? = null,
    val snackbarMessage: String? = null,
)

class CourseGradesViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
    private val credentialStore: CredentialProvider,
    private val gezerRepository: GezerRepository,
    private val mobittiRepository: MobittiRepository,
    private val bgu4uRepository: Bgu4uRepository,
    private val pdfManager: GezerExamPdfManager,
    private val examSyncCoordinator: ExamSyncCoordinator,
) : ViewModel() {

    private data class MutableUi(
        val collapsedCategoryKeys: Set<String> = emptySet(),
        val expandedFeedbackIds: Set<String> = emptySet(),
        val showAllSittings: Boolean = false,
        val downloadingExamIds: Set<String> = emptySet(),
        val todayEpochDay: Long = GezerExamRules.todayEpochDay(),
        val isRefreshingMoodle: Boolean = false,
        val isRefreshingExams: Boolean = false,
        val error: AppError? = null,
        val examsError: AppError? = null,
        val examsNeedsCredentialUpdate: Boolean = false,
        val snackbarMessage: String? = null,
    )

    private data class MoodleGradeSnapshot(
        val course: CourseEntity?,
        val items: List<CourseGradeItemEntity>,
        val summary: CourseGradeSummaryEntity?,
        val sectionSyncedAt: Long,
    )

    private data class ExamSourcesSnapshot(
        val hasGezerId: Boolean,
        val gezerExams: List<ExamRecordEntity>,
        val mobittiExams: List<MobittiExamEntity>,
        val bgu4uCourses: List<Bgu4uCourseRecordEntity>,
        val coordinatorExamSyncedAt: Long,
        val coordinatorBgu4uSyncedAt: Long,
    )

    private val _ui = MutableStateFlow(MutableUi())
    private var latestExamSyncMs: Long = 0L
    private var latestBgu4uSyncMs: Long = 0L

    private val moodleSnapshotFlow = combine(
        repository.observeCourse(courseId),
        repository.observeGradeItemsForCourse(courseId),
        repository.observeGradeSummaryForCourse(courseId),
        repository.observeSectionLastSyncedAt(courseId, "grades"),
    ) { course, items, summary, sectionSyncedAt ->
        MoodleGradeSnapshot(
            course = course,
            items = items,
            summary = summary,
            sectionSyncedAt = sectionSyncedAt,
        )
    }

    private val examSourcesFlow = combine(
        credentialStore.hasGezerIdFlow,
        gezerRepository.observeExams(),
        mobittiRepository.observeExams(),
        bgu4uRepository.observeAllCourses(),
        examSyncCoordinator.lastSessionSyncedAtMs,
        examSyncCoordinator.lastBgu4uSessionSyncedAtMs,
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        ExamSourcesSnapshot(
            hasGezerId = args[0] as Boolean,
            gezerExams = args[1] as List<ExamRecordEntity>,
            mobittiExams = args[2] as List<MobittiExamEntity>,
            bgu4uCourses = args[3] as List<Bgu4uCourseRecordEntity>,
            coordinatorExamSyncedAt = args[4] as Long,
            coordinatorBgu4uSyncedAt = args[5] as Long,
        )
    }

    val uiState: StateFlow<CourseGradesUiState> = combine(
        moodleSnapshotFlow,
        examSourcesFlow,
        _ui,
    ) { moodle, examSources, ui ->
        val items = moodle.items
        val summary = moodle.summary
        val visibleItems = items.filterNot { it.isHidden }
        val courseTotalRow = visibleItems.firstOrNull { it.itemType == "course" }
        val categoryRows = visibleItems.filter { it.itemType == "category" }
        val leafItems = visibleItems.filter { it.itemType != "course" && it.itemType != "category" }

        val gradedCount = leafItems.count { item ->
            item.gradeRaw != null ||
                (item.gradeFormatted.isNotBlank() && item.gradeFormatted != "-" && item.gradeFormatted != "–")
        }

        val hero = when {
            courseTotalRow != null -> {
                val pct = MoodleAssignmentsGradesParsers.extractNumericPercentage(
                    percentageFormatted = courseTotalRow.percentageFormatted,
                    gradeRaw = courseTotalRow.gradeRaw,
                    gradeMin = courseTotalRow.gradeMin,
                    gradeMax = courseTotalRow.gradeMax,
                )
                CourseTotalHeroUi(
                    gradeFormatted = courseTotalRow.gradeFormatted.ifBlank { "-" },
                    rangeFormatted = courseTotalRow.rangeFormatted,
                    percentageFormatted = courseTotalRow.percentageFormatted,
                    letterGradeFormatted = courseTotalRow.letterGradeFormatted,
                    progressFraction = pct?.div(100f),
                    gradedItemCount = gradedCount,
                    totalItemCount = leafItems.size,
                    averageFormatted = courseTotalRow.averageFormatted,
                )
            }
            summary != null && summary.gradeFormatted.isNotBlank() -> {
                val pct = MoodleAssignmentsGradesParsers.extractNumericPercentage(
                    percentageFormatted = summary.gradeFormatted,
                    gradeRaw = summary.rawGrade.toDoubleOrNull(),
                    gradeMin = 0.0,
                    gradeMax = 100.0,
                )
                CourseTotalHeroUi(
                    gradeFormatted = summary.gradeFormatted,
                    rangeFormatted = "",
                    percentageFormatted = "",
                    letterGradeFormatted = "",
                    progressFraction = pct?.div(100f),
                    gradedItemCount = gradedCount,
                    totalItemCount = leafItems.size,
                    averageFormatted = "",
                )
            }
            leafItems.isNotEmpty() -> {
                CourseTotalHeroUi(
                    gradeFormatted = "-",
                    rangeFormatted = "",
                    percentageFormatted = "",
                    letterGradeFormatted = "",
                    progressFraction = null,
                    gradedItemCount = gradedCount,
                    totalItemCount = leafItems.size,
                    averageFormatted = "",
                )
            }
            else -> null
        }

        val categoryById = categoryRows.filter { it.categoryId > 0L }.associateBy { it.categoryId }
        val categoryByName = categoryRows
            .filter { it.categoryName.isNotBlank() }
            .associateBy { it.categoryName }

        // Group leaf items preserving Moodle sortOrder
        val grouped = LinkedHashMap<String, MutableList<CourseGradeItemEntity>>()
        val groupTitles = LinkedHashMap<String, String>()
        val groupSummaries = LinkedHashMap<String, CourseGradeItemEntity?>()

        for (item in leafItems) {
            val matchedCatRow = when {
                item.categoryId > 0L && categoryById.containsKey(item.categoryId) -> categoryById[item.categoryId]
                item.categoryName.isNotBlank() && categoryByName.containsKey(item.categoryName) -> categoryByName[item.categoryName]
                else -> null
            }
            val groupKey = when {
                matchedCatRow != null && matchedCatRow.categoryId > 0L -> "cat_${matchedCatRow.categoryId}"
                item.categoryName.isNotBlank() -> "name_${item.categoryName}"
                else -> "course_items"
            }
            val groupTitle = matchedCatRow?.itemName?.takeIf { it.isNotBlank() }
                ?: item.categoryName.takeIf { it.isNotBlank() }
                ?: "Course Items"

            grouped.getOrPut(groupKey) { mutableListOf() }.add(item)
            groupTitles.putIfAbsent(groupKey, groupTitle)
            if (matchedCatRow != null) {
                groupSummaries.putIfAbsent(groupKey, matchedCatRow)
            }
        }

        // Also surface any category summary row that has a grade even if it has 0 visible child items
        for (catRow in categoryRows) {
            val key = if (catRow.categoryId > 0L) "cat_${catRow.categoryId}" else "name_${catRow.itemName}"
            if (!grouped.containsKey(key) && catRow.gradeFormatted.isNotBlank() && catRow.gradeFormatted != "-") {
                grouped[key] = mutableListOf()
                groupTitles[key] = catRow.itemName.ifBlank { "Category" }
                groupSummaries[key] = catRow
            }
        }

        val categories = grouped.entries.map { (key, list) ->
            GradeCategoryGroupUi(
                key = key,
                title = groupTitles[key] ?: "Course Items",
                summaryRow = groupSummaries[key],
                items = list,
                isExpanded = key !in ui.collapsedCategoryKeys,
            )
        }

        val course = moodle.course
        val examMatch = course?.let { c ->
            CourseExamMatchRules.matchCourseExams(
                course = c,
                allGezerExams = examSources.gezerExams,
                allMobittiExams = examSources.mobittiExams,
                allBgu4uCourses = examSources.bgu4uCourses,
                showAllSittings = ui.showAllSittings,
                todayEpochDay = ui.todayEpochDay,
            )
        }

        val gezerSyncedAtMs = GezerExamRules.resolveLastSyncedAtMs(
            hasGezerId = examSources.hasGezerId,
            exams = examSources.gezerExams,
            sessionSyncedAtMs = examSources.coordinatorExamSyncedAt,
        )
        val mobittiSyncedAtMs = examSources.mobittiExams.maxOfOrNull { it.lastSyncedAt } ?: 0L
        val examsLastSyncedAtMs = maxOf(gezerSyncedAtMs, mobittiSyncedAtMs, examSources.coordinatorExamSyncedAt)
        val bgu4uLastSyncedAtMs = maxOf(
            examSources.bgu4uCourses.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            examSources.coordinatorBgu4uSyncedAt,
        )
        latestExamSyncMs = examsLastSyncedAtMs
        latestBgu4uSyncMs = bgu4uLastSyncedAtMs

        val upcomingCards = examMatch?.upcomingExams.orEmpty().map { merged ->
            ExamCardModel(
                exam = merged.exam,
                matchedCourse = course,
                isDownloadingPdf = merged.exam.id in ui.downloadingExamIds,
                scheduleDetails = merged.scheduleDetails,
            )
        }
        val pastSittings = examMatch?.pastOrGradedSittings.orEmpty().map { sitting ->
            ExamSittingModel(
                exam = sitting,
                isDownloadingPdf = sitting.id in ui.downloadingExamIds,
                bgu4uFallbackGradeText = examMatch?.sittingBgu4uFallbacks?.get(sitting.id),
            )
        }
        val allMatchedSittingsForDistribution = buildList {
            examMatch?.pastOrGradedSittings?.let(::addAll)
            examMatch?.upcomingExams
                ?.filterNot { it.isMobittiOnly }
                ?.map { it.exam }
                ?.forEach { exam -> if (none { it.id == exam.id }) add(exam) }
        }

        val examsSection = CourseExamsSectionUi(
            hasGezerId = examSources.hasGezerId,
            course = course,
            todayEpochDay = ui.todayEpochDay,
            upcomingExams = upcomingCards,
            pastSittings = pastSittings,
            allMatchedGezerSittings = allMatchedSittingsForDistribution,
            hasHiddenUnattemptedSittings = examMatch?.hasHiddenUnattemptedSittings == true,
            showAllSittings = ui.showAllSittings,
            semesterTitle = examMatch?.semesterTitle,
            headlineGradeText = examMatch?.headlineGradeText,
            headlineGradeValue = examMatch?.headlineGradeValue,
            isHeadlineFromBgu4u = examMatch?.isHeadlineFromBgu4u == true,
            distributionTarget = examMatch?.distributionTarget,
            lastSyncedAtMs = examsLastSyncedAtMs,
            isRefreshing = ui.isRefreshingExams,
            error = ui.examsError,
            needsCredentialUpdate = ui.examsNeedsCredentialUpdate,
        )

        val moodleLastSynced = maxOf(
            items.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            summary?.lastSyncedAt ?: 0L,
            moodle.sectionSyncedAt,
        )
        val hasMoodleGrades = hero != null || categories.isNotEmpty()

        CourseGradesUiState(
            isInitialLoading = false,
            courseTotal = hero,
            categories = categories,
            expandedFeedbackIds = ui.expandedFeedbackIds,
            hasMoodleGrades = hasMoodleGrades,
            exams = examsSection,
            hasAnyData = hasMoodleGrades || examsSection.hasAnyExamData,
            isRefreshing = ui.isRefreshingMoodle || ui.isRefreshingExams,
            lastSyncedAtMs = maxOf(moodleLastSynced, examsLastSyncedAtMs),
            error = ui.error,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CourseGradesUiState(),
    )

    fun toggleCategory(key: String) {
        _ui.update { state ->
            val next = if (key in state.collapsedCategoryKeys) {
                state.collapsedCategoryKeys - key
            } else {
                state.collapsedCategoryKeys + key
            }
            state.copy(collapsedCategoryKeys = next)
        }
    }

    fun toggleFeedback(itemId: String) {
        _ui.update { state ->
            val next = if (itemId in state.expandedFeedbackIds) {
                state.expandedFeedbackIds - itemId
            } else {
                state.expandedFeedbackIds + itemId
            }
            state.copy(expandedFeedbackIds = next)
        }
    }

    fun toggleShowAllSittings() {
        _ui.update { it.copy(showAllSittings = !it.showAllSittings) }
    }

    fun refreshClock() {
        val today = GezerExamRules.todayEpochDay()
        if (_ui.value.todayEpochDay != today) {
            _ui.update { it.copy(todayEpochDay = today) }
        }
    }

    private var lastAutoRefreshAttemptMs: Long = 0L

    fun refreshIfStale() {
        refreshClock()
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshAttemptMs < 30_000L) return
        lastAutoRefreshAttemptMs = now

        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "grades")
            if (CourseSectionSyncRules.isStale(lastSynced, System.currentTimeMillis())) {
                refreshMoodleGrades(silent = true)
            }
        }
        viewModelScope.launch {
            refreshExamsIfStale()
        }
    }

    fun refresh() {
        if (_ui.value.isRefreshingMoodle || _ui.value.isRefreshingExams) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    isRefreshingMoodle = true,
                    isRefreshingExams = true,
                    error = null,
                    examsError = null,
                    examsNeedsCredentialUpdate = false,
                )
            }
            val (moodleResult, examOutcome) = coroutineScope {
                val moodleDeferred = async { repository.refreshCourseGrades(courseId) }
                val examsDeferred = async { examSyncCoordinator.syncNow() }
                moodleDeferred.await() to examsDeferred.await()
            }

            moodleResult.onSuccess { summary ->
                val suffix = if (summary.usedHtmlFallback) " (HTML fallback)" else ""
                _ui.update {
                    it.copy(
                        isRefreshingMoodle = false,
                        snackbarMessage = "Synced ${summary.itemCount} grade item(s)$suffix",
                    )
                }
            }.onFailure { err ->
                _ui.update {
                    it.copy(
                        isRefreshingMoodle = false,
                        error = AppErrorMapper.from(
                            throwable = err,
                            fallback = "Could not refresh grades.",
                            hasCachedData = uiState.value.hasMoodleGrades,
                        ),
                    )
                }
            }

            applyExamSyncOutcome(examOutcome, silent = false)
        }
    }

    private suspend fun refreshMoodleGrades(silent: Boolean) {
        if (_ui.value.isRefreshingMoodle) return
        _ui.update { it.copy(isRefreshingMoodle = true, error = null) }
        repository.refreshCourseGrades(courseId)
            .onSuccess { summary ->
                val suffix = if (summary.usedHtmlFallback) " (HTML fallback)" else ""
                _ui.update {
                    it.copy(
                        isRefreshingMoodle = false,
                        snackbarMessage = if (silent) it.snackbarMessage else "Synced ${summary.itemCount} grade item(s)$suffix",
                    )
                }
            }
            .onFailure { err ->
                _ui.update {
                    it.copy(
                        isRefreshingMoodle = false,
                        error = AppErrorMapper.from(
                            throwable = err,
                            fallback = "Could not refresh grades.",
                            hasCachedData = uiState.value.hasMoodleGrades,
                        ),
                    )
                }
            }
    }

    private suspend fun refreshExamsIfStale() {
        if (_ui.value.isRefreshingExams) return
        _ui.update { it.copy(isRefreshingExams = true) }
        val outcome = examSyncCoordinator.syncIfStale(
            lastKnownExamSyncMs = latestExamSyncMs,
            lastKnownBgu4uSyncMs = latestBgu4uSyncMs,
        )
        if (outcome == null) {
            _ui.update { it.copy(isRefreshingExams = false) }
            return
        }
        applyExamSyncOutcome(outcome, silent = true)
    }

    private fun applyExamSyncOutcome(outcome: ExamSyncOutcome, silent: Boolean) {
        if (outcome.gezerResult == null && outcome.mobittiResult == null) {
            // BGU4U-only soft refresh
            _ui.update { it.copy(isRefreshingExams = false) }
            return
        }
        val hasCachedExams = uiState.value.exams.lastSyncedAtMs > 0L || uiState.value.exams.hasAnyExamData
        if (outcome.hasGezerId) {
            val gezerFailure = outcome.gezerResult?.exceptionOrNull()
            val mobittiAuthError = outcome.mobittiResult?.exceptionOrNull() as? MobittiAuthException
            val combinedFailure = gezerFailure ?: outcome.mobittiResult?.exceptionOrNull()
            if (outcome.anyPrimarySucceeded) {
                if (gezerFailure != null && !silent) {
                    val mapped = AppErrorMapper.from(
                        throwable = gezerFailure,
                        fallback = "Could not refresh exams from BGU Gezer.",
                        source = ErrorSource.GEZER,
                        hasCachedData = hasCachedExams,
                    )
                    _ui.update {
                        it.copy(
                            isRefreshingExams = false,
                            examsError = mapped,
                            examsNeedsCredentialUpdate = mapped.needsCredentialUpdate ||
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
                    _ui.update {
                        it.copy(
                            isRefreshingExams = false,
                            examsError = mapped,
                            examsNeedsCredentialUpdate = true,
                        )
                    }
                } else {
                    _ui.update { it.copy(isRefreshingExams = false) }
                }
            } else if (!silent || (combinedFailure as? GezerAuthException)?.isInvalidCredentials == true) {
                val mapped = AppErrorMapper.from(
                    throwable = combinedFailure,
                    fallback = "Could not refresh exams from BGU Gezer.",
                    source = ErrorSource.GEZER,
                    hasCachedData = hasCachedExams,
                )
                _ui.update {
                    it.copy(
                        isRefreshingExams = false,
                        examsError = mapped,
                        examsNeedsCredentialUpdate = mapped.needsCredentialUpdate ||
                            (combinedFailure as? GezerAuthException)?.isInvalidCredentials == true ||
                            (combinedFailure as? MobittiAuthException)?.isInvalidCredentials == true,
                    )
                }
            } else {
                _ui.update { it.copy(isRefreshingExams = false) }
            }
        } else {
            val mobittiFailure = outcome.mobittiResult?.exceptionOrNull()
            if (mobittiFailure != null && (!silent || (mobittiFailure as? MobittiAuthException)?.isInvalidCredentials == true)) {
                val mapped = AppErrorMapper.from(
                    throwable = mobittiFailure,
                    fallback = "Could not refresh upcoming exams from MyBGU.",
                    source = ErrorSource.MOBITTI,
                    hasCachedData = hasCachedExams,
                )
                _ui.update {
                    it.copy(
                        isRefreshingExams = false,
                        examsError = mapped,
                        examsNeedsCredentialUpdate = mapped.needsCredentialUpdate ||
                            (mobittiFailure as? MobittiAuthException)?.isInvalidCredentials == true,
                    )
                }
            } else {
                _ui.update { it.copy(isRefreshingExams = false) }
            }
        }
    }

    fun openOrDownloadPdf(
        activityContext: Context,
        exam: ExamRecordEntity,
        forceRedownload: Boolean = false,
    ) {
        if (exam.id in _ui.value.downloadingExamIds) return
        viewModelScope.launch {
            if (forceRedownload) {
                _ui.update { it.copy(snackbarMessage = "מוריד מחברת בחינה מחדש...") }
            }
            _ui.update { it.copy(downloadingExamIds = it.downloadingExamIds + exam.id) }
            val result = pdfManager.downloadAndOpen(
                activityContext = activityContext,
                exam = exam,
                forceRedownload = forceRedownload,
            )
            _ui.update { it.copy(downloadingExamIds = it.downloadingExamIds - exam.id) }
            result.onFailure { error ->
                val authErr = error as? GezerAuthException
                val mapped = AppErrorMapper.from(
                    throwable = error,
                    fallback = "Could not open exam scan PDF.",
                    source = ErrorSource.GEZER,
                )
                if (authErr?.isInvalidCredentials == true || mapped.needsCredentialUpdate) {
                    _ui.update {
                        it.copy(
                            examsError = mapped,
                            examsNeedsCredentialUpdate = true,
                        )
                    }
                } else {
                    _ui.update { it.copy(snackbarMessage = mapped.message) }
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
                _ui.update {
                    it.copy(
                        snackbarMessage = AppErrorMapper.message(
                            throwable = error,
                            fallback = "Could not open calendar app.",
                            source = ErrorSource.CALENDAR,
                        ),
                    )
                }
            }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarMessage = null) }
    }

    fun dismissError() {
        _ui.update { it.copy(error = null) }
    }

    fun dismissExamsError() {
        _ui.update { it.copy(examsError = null, examsNeedsCredentialUpdate = false) }
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
        private val credentialStore: CredentialProvider,
        private val gezerRepository: GezerRepository,
        private val mobittiRepository: MobittiRepository,
        private val bgu4uRepository: Bgu4uRepository,
        private val pdfManager: GezerExamPdfManager,
        private val examSyncCoordinator: ExamSyncCoordinator,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseGradesViewModel(
                courseId = courseId,
                repository = repository,
                credentialStore = credentialStore,
                gezerRepository = gezerRepository,
                mobittiRepository = mobittiRepository,
                bgu4uRepository = bgu4uRepository,
                pdfManager = pdfManager,
                examSyncCoordinator = examSyncCoordinator,
            ) as T
        }
    }
}
