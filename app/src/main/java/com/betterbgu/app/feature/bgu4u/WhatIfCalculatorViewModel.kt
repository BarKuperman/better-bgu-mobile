package com.betterbgu.app.feature.bgu4u

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.bgu4u.Bgu4uRepository
import com.betterbgu.app.core.bgu4u.Bgu4uSemesterKey
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.core.bgu4u.BguCampusCatalog
import com.betterbgu.app.core.bgu4u.BguCatalogDepartmentOption
import com.betterbgu.app.core.bgu4u.BguCatalogSearchHit
import com.betterbgu.app.core.bgu4u.BguCourseCatalogRepository
import com.betterbgu.app.core.bgu4u.BguCourseCatalogRules
import com.betterbgu.app.core.bgu4u.WhatIfCalculatorRules
import com.betterbgu.app.core.bgu4u.WhatIfCourseItem
import com.betterbgu.app.core.bgu4u.WhatIfCourseSource
import com.betterbgu.app.core.bgu4u.WhatIfGradeComponent
import com.betterbgu.app.core.bgu4u.WhatIfRepository
import com.betterbgu.app.core.bgu4u.WhatIfSemesterMetrics
import com.betterbgu.app.core.bgu4u.WhatIfSummaryMetrics
import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.Bgu4uTranscriptSummaryEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.WhatIfCourseOverrideEntity
import com.betterbgu.app.core.database.WhatIfCustomCourseEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.exams.GezerRepository
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.network.bgu4u.Bgu4uAuthException
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class WhatIfCatalogPickerState(
    val campus: BguCampus = BguCampus.BEER_SHEVA,
    val isLoading: Boolean = false,
    val catalogCourseCount: Int = 0,
    val catalogYearRange: String? = null,
    val query: String = "",
    val selectedDepartmentCode: String? = null,
    val topDepartments: List<BguCatalogDepartmentOption> = emptyList(),
    val results: List<BguCatalogSearchHit> = emptyList(),
    val errorMessage: String? = null,
)

data class WhatIfCalculatorUiState(
    val isInitialLoading: Boolean = true,
    val hasId: Boolean = false,
    val isRefreshing: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val summary: WhatIfSummaryMetrics = WhatIfSummaryMetrics(
        baselineGpa = null,
        baselineCredits = 0.0,
        officialGpa = null,
        officialCredits = null,
        simulatedGpa = null,
        simulatedCredits = 0.0,
        gpaDelta = null,
        creditsDelta = 0.0,
        modifiedCount = 0,
        customCount = 0,
    ),
    val degreeTitle: String? = null,
    val semesters: List<Bgu4uSemesterKey> = emptyList(),
    val selectedSemester: Bgu4uSemesterKey? = null, // null = All semesters ("הכל")
    val selectedSemesterMetrics: WhatIfSemesterMetrics? = null,
    val allItems: List<WhatIfCourseItem> = emptyList(),
    val visibleItems: List<WhatIfCourseItem> = emptyList(),
    val suggestedSemesters: List<Bgu4uSemesterKey> = emptyList(),
    val selectedCourseId: String? = null,
    val isAddSheetOpen: Boolean = false,
    val catalogPicker: WhatIfCatalogPickerState = WhatIfCatalogPickerState(),
    val error: AppError? = null,
    val needsCredentialUpdate: Boolean = false,
    val idBannerDismissed: Boolean = false,
    val snackbarEvent: AppSnackbarEvent? = null,
) {
    val selectedCourse: WhatIfCourseItem?
        get() = selectedCourseId?.let { id -> allItems.firstOrNull { it.id == id } }
}

private data class WhatIfLocalUiControls(
    val isRefreshing: Boolean = false,
    val selectedSemester: Bgu4uSemesterKey? = null,
    val selectedCourseId: String? = null,
    val isAddSheetOpen: Boolean = false,
    val error: AppError? = null,
    val needsCredentialUpdate: Boolean = false,
    val idBannerDismissed: Boolean = false,
    val snackbarEvent: AppSnackbarEvent? = null,
)

private data class WhatIfCatalogLocalState(
    val campus: BguCampus = BguCampus.BEER_SHEVA,
    val catalog: BguCampusCatalog? = null,
    val isLoading: Boolean = false,
    val query: String = "",
    val selectedDepartmentCode: String? = null,
    val errorMessage: String? = null,
)

private data class WhatIfDbSnapshot(
    val summary: Bgu4uTranscriptSummaryEntity?,
    val bgu4uRecords: List<Bgu4uCourseRecordEntity>,
    val overrides: List<WhatIfCourseOverrideEntity>,
    val customCourses: List<WhatIfCustomCourseEntity>,
    val moodleCourses: List<CourseEntity>,
    val gezerExams: List<ExamRecordEntity>,
)

class WhatIfCalculatorViewModel(
    private val credentialStore: CredentialProvider,
    private val bgu4uRepository: Bgu4uRepository,
    private val whatIfRepository: WhatIfRepository,
    private val moodleRepository: MoodleRepository,
    private val gezerRepository: GezerRepository,
    private val settingsRepository: SettingsRepository,
    private val catalogRepository: BguCourseCatalogRepository,
    private val todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.of("Asia/Jerusalem")) },
) : ViewModel() {

    private val localControls = MutableStateFlow(WhatIfLocalUiControls())
    private val catalogLocal = MutableStateFlow(WhatIfCatalogLocalState())
    private val latestRecords = MutableStateFlow<List<Bgu4uCourseRecordEntity>>(emptyList())
    private val latestOverrides = MutableStateFlow<List<WhatIfCourseOverrideEntity>>(emptyList())
    private val latestCustomCourses = MutableStateFlow<List<WhatIfCustomCourseEntity>>(emptyList())

    private var activeSyncJob: Job? = null
    private var activeCatalogLoadJob: Job? = null
    private var catalogRefreshJob: Job? = null
    private var hasAutoSyncedThisSession = false

    private val dbSnapshotFlow = combine(
        combine(
            bgu4uRepository.observePrimarySummary(),
            bgu4uRepository.observeAllCourses(),
            whatIfRepository.observeAllOverrides(),
        ) { summary, records, overrides -> Triple(summary, records, overrides) },
        combine(
            whatIfRepository.observeAllCustomCourses(),
            moodleRepository.observeCourses(CourseClassification.ALL),
            gezerRepository.observeExams(),
        ) { customs, moodle, gezer -> Triple(customs, moodle, gezer) },
    ) { left, right ->
        latestRecords.value = left.second
        latestOverrides.value = left.third
        latestCustomCourses.value = right.first
        WhatIfDbSnapshot(
            summary = left.first,
            bgu4uRecords = left.second,
            overrides = left.third,
            customCourses = right.first,
            moodleCourses = right.second,
            gezerExams = right.third,
        )
    }

    val uiState: StateFlow<WhatIfCalculatorUiState> = combine(
        dbSnapshotFlow,
        credentialStore.hasGezerIdFlow,
        localControls,
        catalogLocal,
        settingsRepository.activeHistoricalCampusFlow,
    ) { snapshot, hasId, controls, catState, activeCampus ->
        val computation = WhatIfCalculatorRules.compute(
            summary = snapshot.summary,
            bgu4uRecords = snapshot.bgu4uRecords,
            overrides = snapshot.overrides,
            customCourses = snapshot.customCourses,
            moodleCourses = snapshot.moodleCourses,
            gezerExams = snapshot.gezerExams,
        )

        val selectedSemester = controls.selectedSemester?.takeIf { it in computation.semesters }
        val visibleItems = if (selectedSemester == null) {
            computation.items
        } else {
            computation.items.filter { it.semesterKey == selectedSemester }
        }
        val semesterMetrics = selectedSemester?.let {
            WhatIfCalculatorRules.computeSemesterMetrics(it, computation.items)
        }

        val today = todayProvider()
        val suggestedSemesters = WhatIfCalculatorRules.buildSuggestedSemesters(
            existingSemesters = computation.semesters,
            calendarYear = today.year,
            calendarMonth1To12 = today.monthValue,
        )

        val lastSynced = maxOf(
            snapshot.summary?.lastSyncedAt ?: 0L,
            snapshot.bgu4uRecords.maxOfOrNull { it.lastSyncedAt } ?: 0L,
        )

        val catalog = catState.catalog?.takeIf { it.campus == activeCampus }
        val searchHits = if (catalog != null) {
            BguCourseCatalogRules.search(
                catalog = catalog,
                query = catState.query,
                departmentCode = catState.selectedDepartmentCode,
                limit = 40,
            )
        } else {
            emptyList()
        }
        val yearRange = catalog?.let {
            val lo = com.betterbgu.app.core.bgu4u.Bgu4uRules.formatHebrewAcademicYear(it.minYear)
            val hi = com.betterbgu.app.core.bgu4u.Bgu4uRules.formatHebrewAcademicYear(it.maxYear)
            if (lo != null && hi != null) "$lo–$hi" else "${it.minYear}–${it.maxYear}"
        }

        WhatIfCalculatorUiState(
            isInitialLoading = false,
            hasId = hasId,
            isRefreshing = controls.isRefreshing,
            lastSyncedAtMs = lastSynced,
            summary = computation.summary,
            degreeTitle = snapshot.summary?.degreeTitleHe?.takeIf { it.isNotBlank() }
                ?: snapshot.summary?.degreeTitleEn,
            semesters = computation.semesters,
            selectedSemester = selectedSemester,
            selectedSemesterMetrics = semesterMetrics,
            allItems = computation.items,
            visibleItems = visibleItems,
            suggestedSemesters = suggestedSemesters,
            selectedCourseId = controls.selectedCourseId?.takeIf { id ->
                computation.items.any { it.id == id }
            },
            isAddSheetOpen = controls.isAddSheetOpen,
            catalogPicker = WhatIfCatalogPickerState(
                campus = activeCampus,
                isLoading = catState.isLoading || (controls.isAddSheetOpen && catalog == null && catState.errorMessage == null),
                catalogCourseCount = catalog?.courses?.size ?: 0,
                catalogYearRange = yearRange,
                query = catState.query,
                selectedDepartmentCode = catState.selectedDepartmentCode,
                topDepartments = catalog?.topDepartments?.take(12).orEmpty(),
                results = searchHits,
                errorMessage = catState.errorMessage,
            ),
            error = controls.error,
            needsCredentialUpdate = controls.needsCredentialUpdate,
            idBannerDismissed = controls.idBannerDismissed,
            snackbarEvent = controls.snackbarEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = WhatIfCalculatorUiState(),
    )

    init {
        viewModelScope.launch {
            settingsRepository.activeHistoricalCampusFlow.collect { campus ->
                if (catalogLocal.value.campus != campus) {
                    catalogLocal.update {
                        it.copy(
                            campus = campus,
                            catalog = null,
                            selectedDepartmentCode = null,
                            errorMessage = null,
                        )
                    }
                    if (localControls.value.isAddSheetOpen) {
                        ensureCatalogLoaded(campus)
                    }
                }
            }
        }
    }

    fun onScreenOpened() {
        val current = uiState.value
        if (!current.hasId || current.isInitialLoading) return
        if (hasAutoSyncedThisSession) return
        hasAutoSyncedThisSession = true
        val hasCachedBgu4u = current.allItems.any { it.source == WhatIfCourseSource.BGU4U }
        val isStale = current.lastSyncedAtMs <= 0L ||
            (System.currentTimeMillis() - current.lastSyncedAtMs) > STALE_SYNC_MS
        if ((!hasCachedBgu4u || isStale) && !current.isRefreshing) {
            refresh(forceRelogin = false)
        }
    }

    fun refresh(forceRelogin: Boolean = false) {
        if (activeSyncJob?.isActive == true) return
        activeSyncJob = viewModelScope.launch {
            val nowHasId = !credentialStore.getGezerId().isNullOrBlank()
            if (!nowHasId) return@launch
            localControls.update {
                it.copy(isRefreshing = true, error = null, needsCredentialUpdate = false)
            }
            val result = coroutineScope {
                val bgu4uDeferred = async {
                    bgu4uRepository.syncTranscriptAndGrades(forceRelogin = forceRelogin)
                }
                val gezerDeferred = async {
                    gezerRepository.syncExams(includeHistory = true)
                }
                gezerDeferred.await()
                bgu4uDeferred.await()
            }
            result.fold(
                onSuccess = {
                    localControls.update {
                        it.copy(isRefreshing = false, error = null, needsCredentialUpdate = false)
                    }
                },
                onFailure = { err ->
                    val mapped = AppErrorMapper.from(
                        throwable = err,
                        fallback = "Couldn't refresh BGU4U grades.",
                        source = ErrorSource.GEZER,
                        hasCachedData = uiState.value.allItems.isNotEmpty(),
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

    fun selectSemester(semester: Bgu4uSemesterKey?) {
        localControls.update { it.copy(selectedSemester = semester) }
    }

    fun selectCourse(courseId: String?) {
        localControls.update { it.copy(selectedCourseId = courseId, isAddSheetOpen = false) }
    }

    fun openAddCourseSheet() {
        localControls.update { it.copy(isAddSheetOpen = true) }
        ensureCatalogLoaded(catalogLocal.value.campus)
    }

    fun dismissAddCourseSheet() {
        localControls.update { it.copy(isAddSheetOpen = false) }
    }

    fun updateCatalogQuery(query: String) {
        catalogLocal.update { it.copy(query = query) }
    }

    fun selectCatalogDepartment(deptCode: String?) {
        catalogLocal.update { cur ->
            val next = if (cur.selectedDepartmentCode == deptCode) null else deptCode
            cur.copy(selectedDepartmentCode = next)
        }
    }

    fun dismissError() {
        localControls.update { it.copy(error = null) }
    }

    fun dismissIdBanner() {
        localControls.update { it.copy(idBannerDismissed = true) }
    }

    fun consumeSnackbar() {
        localControls.update { it.copy(snackbarEvent = null) }
    }

    // --- Editing BGU4U & Custom Courses ---

    fun updateCourseCredits(courseId: String, credits: Double) {
        val clamped = credits.coerceIn(0.0, 30.0)
        mutateCourse(courseId) { item ->
            saveCourseMutation(
                item = item,
                directGrade = item.directGrade,
                credits = clamped,
                isIncluded = item.isIncluded,
                useBreakdown = item.useBreakdown,
                components = item.components,
                title = item.title,
                year = item.year,
                semester = item.semester,
            )
        }
    }

    fun updateCourseDirectGrade(courseId: String, grade: Int?) {
        val clamped = grade?.coerceIn(0, 100)
        mutateCourse(courseId) { item ->
            saveCourseMutation(
                item = item,
                directGrade = clamped,
                credits = item.credits,
                isIncluded = item.isIncluded,
                useBreakdown = false,
                components = item.components,
                title = item.title,
                year = item.year,
                semester = item.semester,
            )
        }
    }

    fun updateCourseIncluded(courseId: String, included: Boolean) {
        mutateCourse(courseId) { item ->
            saveCourseMutation(
                item = item,
                directGrade = item.directGrade,
                credits = item.credits,
                isIncluded = included,
                useBreakdown = item.useBreakdown,
                components = item.components,
                title = item.title,
                year = item.year,
                semester = item.semester,
            )
        }
    }

    fun setCourseUseBreakdown(courseId: String, useBreakdown: Boolean) {
        mutateCourse(courseId) { item ->
            val nextComponents = if (useBreakdown && item.components.isEmpty()) {
                WhatIfCalculatorRules.defaultBreakdownComponents(item.directGrade)
            } else {
                item.components
            }
            saveCourseMutation(
                item = item,
                directGrade = item.directGrade,
                credits = item.credits,
                isIncluded = item.isIncluded,
                useBreakdown = useBreakdown,
                components = nextComponents,
                title = item.title,
                year = item.year,
                semester = item.semester,
            )
        }
    }

    fun updateCourseComponents(courseId: String, components: List<WhatIfGradeComponent>) {
        mutateCourse(courseId) { item ->
            saveCourseMutation(
                item = item,
                directGrade = item.directGrade,
                credits = item.credits,
                isIncluded = item.isIncluded,
                useBreakdown = true,
                components = components,
                title = item.title,
                year = item.year,
                semester = item.semester,
            )
        }
    }

    fun updateCustomCourseMeta(
        courseId: String,
        title: String? = null,
        year: Int? = null,
        semester: Int? = null,
    ) {
        mutateCourse(courseId) { item ->
            if (item.source == WhatIfCourseSource.BGU4U) return@mutateCourse
            saveCourseMutation(
                item = item,
                directGrade = item.directGrade,
                credits = item.credits,
                isIncluded = item.isIncluded,
                useBreakdown = item.useBreakdown,
                components = item.components,
                title = title?.trim()?.takeIf { it.isNotEmpty() } ?: item.title,
                year = year ?: item.year,
                semester = semester ?: item.semester,
            )
        }
    }

    fun revertBgu4uCourse(courseId: String) {
        val prevOverride = latestOverrides.value.firstOrNull { it.bgu4uRecordId == courseId }
        viewModelScope.launch {
            whatIfRepository.deleteOverride(courseId)
            if (prevOverride != null) {
                localControls.update {
                    it.copy(
                        snackbarEvent = AppSnackbarEvent(
                            message = "Course reverted to BGU4U grade",
                            actionLabel = "Undo",
                            onAction = {
                                viewModelScope.launch {
                                    whatIfRepository.saveOverride(prevOverride)
                                }
                            },
                        ),
                    )
                }
            }
        }
    }

    fun addCustomCourse(
        source: WhatIfCourseSource,
        courseCode: String,
        title: String,
        year: Int,
        semester: Int,
        credits: Double,
        initialGrade: Int?,
        openBreakdownAfterAdd: Boolean = false,
    ) {
        val cleanTitle = title.trim().ifEmpty { "קורס חדש" }
        val cleanCredits = credits.coerceIn(0.0, 30.0)
        val cleanGrade = initialGrade?.coerceIn(0, 100)
        val now = System.currentTimeMillis()
        val id = "whatif_${UUID.randomUUID()}"
        val initialComponents = if (openBreakdownAfterAdd) {
            WhatIfCalculatorRules.defaultBreakdownComponents(cleanGrade)
        } else {
            emptyList()
        }
        val entity = WhatIfCustomCourseEntity(
            id = id,
            source = source.name,
            courseCode = courseCode.trim(),
            title = cleanTitle,
            year = year,
            semester = semester.coerceIn(1, 3),
            credits = cleanCredits,
            directGrade = cleanGrade,
            isIncluded = true,
            useBreakdown = openBreakdownAfterAdd,
            componentsJson = WhatIfCalculatorRules.encodeComponents(initialComponents),
            createdAt = now,
            updatedAt = now,
        )
        viewModelScope.launch {
            whatIfRepository.saveCustomCourse(entity)
            localControls.update { cur ->
                cur.copy(
                    isAddSheetOpen = false,
                    selectedCourseId = if (openBreakdownAfterAdd) id else cur.selectedCourseId,
                    selectedSemester = if (cur.selectedSemester != null &&
                        cur.selectedSemester != Bgu4uSemesterKey(year, semester.coerceIn(1, 3))
                    ) {
                        null
                    } else {
                        cur.selectedSemester
                    },
                    snackbarEvent = AppSnackbarEvent(
                        message = "Added \"$cleanTitle\"",
                        actionLabel = "Undo",
                        onAction = {
                            viewModelScope.launch {
                                whatIfRepository.deleteCustomCourse(id)
                            }
                        },
                    ),
                )
            }
        }
    }

    fun deleteCustomCourse(courseId: String) {
        val prev = latestCustomCourses.value.firstOrNull { it.id == courseId } ?: return
        viewModelScope.launch {
            whatIfRepository.deleteCustomCourse(courseId)
            localControls.update { cur ->
                cur.copy(
                    selectedCourseId = if (cur.selectedCourseId == courseId) null else cur.selectedCourseId,
                    snackbarEvent = AppSnackbarEvent(
                        message = "Removed \"${prev.title}\"",
                        actionLabel = "Undo",
                        onAction = {
                            viewModelScope.launch {
                                whatIfRepository.saveCustomCourse(prev)
                            }
                        },
                    ),
                )
            }
        }
    }

    fun resetAllSimulations() {
        viewModelScope.launch {
            val snapshot = whatIfRepository.resetAllReturningSnapshot()
            if (snapshot.overrides.isEmpty() && snapshot.customCourses.isEmpty()) return@launch
            localControls.update { cur ->
                cur.copy(
                    selectedCourseId = cur.selectedCourseId?.takeIf { id ->
                        snapshot.customCourses.none { it.id == id }
                    },
                    snackbarEvent = AppSnackbarEvent(
                        message = "Reset all What-If changes",
                        actionLabel = "Undo",
                        onAction = {
                            viewModelScope.launch {
                                whatIfRepository.restoreSnapshot(snapshot)
                            }
                        },
                    ),
                )
            }
        }
    }

    private fun mutateCourse(
        courseId: String,
        block: suspend (WhatIfCourseItem) -> Unit,
    ) {
        val item = uiState.value.allItems.firstOrNull { it.id == courseId } ?: return
        viewModelScope.launch {
            block(item)
        }
    }

    private suspend fun saveCourseMutation(
        item: WhatIfCourseItem,
        directGrade: Int?,
        credits: Double,
        isIncluded: Boolean,
        useBreakdown: Boolean,
        components: List<WhatIfGradeComponent>,
        title: String,
        year: Int,
        semester: Int,
    ) {
        val now = System.currentTimeMillis()
        val encodedComponents = WhatIfCalculatorRules.encodeComponents(components)
        if (item.source == WhatIfCourseSource.BGU4U) {
            val original = latestRecords.value.firstOrNull { it.id == item.id }
            val overrideEntity = WhatIfCourseOverrideEntity(
                bgu4uRecordId = item.id,
                overrideGrade = directGrade,
                overrideCredits = credits,
                isIncluded = isIncluded,
                useBreakdown = useBreakdown,
                componentsJson = encodedComponents,
                updatedAt = now,
            )
            if (original != null && WhatIfCalculatorRules.isOverrideNoOp(overrideEntity, original)) {
                whatIfRepository.deleteOverride(item.id)
            } else {
                whatIfRepository.saveOverride(overrideEntity)
            }
        } else {
            val existing = latestCustomCourses.value.firstOrNull { it.id == item.id }
            val updated = WhatIfCustomCourseEntity(
                id = item.id,
                source = item.source.name,
                courseCode = item.courseCode,
                title = title,
                year = year,
                semester = semester.coerceIn(1, 3),
                credits = credits,
                directGrade = directGrade,
                isIncluded = isIncluded,
                useBreakdown = useBreakdown,
                componentsJson = encodedComponents,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            )
            whatIfRepository.saveCustomCourse(updated)
        }
    }

    private fun ensureCatalogLoaded(campus: BguCampus) {
        if (catalogLocal.value.catalog?.campus == campus) return
        activeCatalogLoadJob?.cancel()
        activeCatalogLoadJob = viewModelScope.launch {
            catalogLocal.update { it.copy(campus = campus, isLoading = true, errorMessage = null) }
            runCatching {
                withContext(Dispatchers.IO) { catalogRepository.loadCatalog(campus) }
            }.fold(
                onSuccess = { loaded ->
                    catalogLocal.update {
                        it.copy(
                            campus = campus,
                            catalog = loaded,
                            isLoading = false,
                            errorMessage = null,
                        )
                    }
                    // Silent lazy CDN refresh if stale (strictly same campus)
                    catalogRefreshJob?.cancel()
                    catalogRefreshJob = viewModelScope.launch {
                        val refreshed = runCatching {
                            catalogRepository.refreshCatalogIfStale(campus)
                        }.getOrNull()
                        if (refreshed != null && catalogLocal.value.campus == campus) {
                            catalogLocal.update { it.copy(catalog = refreshed) }
                        }
                    }
                },
                onFailure = {
                    catalogLocal.update {
                        it.copy(
                            campus = campus,
                            isLoading = false,
                            errorMessage = "לא ניתן לטעון את קטלוג הקורסים כרגע.",
                        )
                    }
                },
            )
        }
    }

    class Factory(
        private val credentialStore: CredentialProvider,
        private val bgu4uRepository: Bgu4uRepository,
        private val whatIfRepository: WhatIfRepository,
        private val moodleRepository: MoodleRepository,
        private val gezerRepository: GezerRepository,
        private val settingsRepository: SettingsRepository,
        private val catalogRepository: BguCourseCatalogRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return WhatIfCalculatorViewModel(
                credentialStore = credentialStore,
                bgu4uRepository = bgu4uRepository,
                whatIfRepository = whatIfRepository,
                moodleRepository = moodleRepository,
                gezerRepository = gezerRepository,
                settingsRepository = settingsRepository,
                catalogRepository = catalogRepository,
            ) as T
        }
    }

    companion object {
        private const val STALE_SYNC_MS = 15 * 60 * 1_000L
    }
}
