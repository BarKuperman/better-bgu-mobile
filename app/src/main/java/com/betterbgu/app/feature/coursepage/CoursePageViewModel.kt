package com.betterbgu.app.feature.coursepage

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.database.CoursePageModuleEntity
import com.betterbgu.app.core.database.CoursePageSectionEntity
import com.betterbgu.app.core.files.CourseFileManager
import com.betterbgu.app.core.network.CourseFileDownloadStatus
import com.betterbgu.app.core.network.CoursePageSyncRules
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.repository.CourseSectionSyncRules
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CoursePageFilter(val label: String) {
    ALL("All"),
    NOTES_AND_PAGES("Notes & Pages"),
}

data class CoursePageModuleUi(
    val entity: CoursePageModuleEntity,
    val matchedFile: CourseFileEntity? = null,
    val folderFiles: List<CourseFileEntity> = emptyList(),
    val matchedAssignmentId: Long? = null,
    val matchedQuizId: Long? = null,
    val matchedForumId: Long? = null,
    val isNewsForum: Boolean = false,
    val isVideoModule: Boolean = false,
    val isDownloading: Boolean = false,
)

data class CoursePageSubsectionUi(
    val section: CoursePageSectionEntity,
    val items: List<CoursePageModuleUi>,
    val isCollapsed: Boolean,
)

sealed interface CoursePageSectionEntry {
    data class ModuleEntry(val item: CoursePageModuleUi) : CoursePageSectionEntry
    data class SubsectionEntry(val subsection: CoursePageSubsectionUi) : CoursePageSectionEntry
}

data class CoursePageSectionUi(
    val section: CoursePageSectionEntity,
    val entries: List<CoursePageSectionEntry>,
    val visibleItemCount: Int,
    val isCollapsed: Boolean,
)

data class CoursePageFolderSheetUi(
    val folderCmId: Long,
    val folderName: String,
    val moduleViewUrl: String,
    val files: List<CourseFileEntity>,
)

data class CoursePageUiState(
    val isInitialLoading: Boolean = true,
    val sections: List<CoursePageSectionUi> = emptyList(),
    val totalTopLevelSections: Int = 0,
    val allSectionsCollapsed: Boolean = false,
    val filter: CoursePageFilter = CoursePageFilter.ALL,
    val searchQuery: String = "",
    val hasSyncedBefore: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val activeFolderSheet: CoursePageFolderSheetUi? = null,
    val downloadingFileIds: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

class CoursePageViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
    private val courseFileManager: CourseFileManager,
) : ViewModel() {

    private data class InteractionState(
        val filter: CoursePageFilter = CoursePageFilter.ALL,
        val searchQuery: String = "",
        val collapsedSectionKeys: Set<String> = emptySet(),
        val activeFolderCmId: Long? = null,
        val activeFolderName: String = "",
        val activeFolderViewUrl: String = "",
        val downloadingFileIds: Set<String> = emptySet(),
        val isRefreshing: Boolean = false,
        val hasAttemptedSyncInSession: Boolean = false,
        val lastSessionSyncedAtMs: Long = 0L,
        val errorMessage: String? = null,
        val snackbarMessage: String? = null,
    )

    private data class CrossSectionLinks(
        val newsForumCmId: Long?,
        val newsForumId: Long?,
        val filesByCmId: Map<Long, List<CourseFileEntity>>,
        val assignmentIdByCmId: Map<Long, Long>,
        val assignmentIdByInstance: Map<Long, Long>,
        val quizIdByCmId: Map<Long, Long>,
        val quizIdByInstance: Map<Long, Long>,
        val forumIdByCmId: Map<Long, Long>,
        val forumIdByInstance: Map<Long, Long>,
    )

    private val interaction = MutableStateFlow(InteractionState())

    private val crossLinksFlow = combine(
        repository.observeCourse(courseId),
        repository.observeCourseFiles(courseId),
        repository.observeAssignmentsForCourse(courseId),
        repository.observeQuizzesForCourse(courseId),
        repository.observeCourseForums(courseId),
    ) { course, files, assignments, quizzes, forums ->
        CrossSectionLinks(
            newsForumCmId = course?.announcementsForumCmId,
            newsForumId = course?.announcementsForumId,
            filesByCmId = files.groupBy { it.moduleId },
            assignmentIdByCmId = assignments.filter { it.cmId > 0L }.associate { it.cmId to it.assignId },
            assignmentIdByInstance = assignments.associate { it.assignId to it.assignId },
            quizIdByCmId = quizzes.filter { it.cmId > 0L }.associate { it.cmId to it.quizId },
            quizIdByInstance = quizzes.associate { it.quizId to it.quizId },
            forumIdByCmId = forums.filter { it.cmId > 0L }.associate { it.cmId to it.forumId },
            forumIdByInstance = forums.associate { it.forumId to it.forumId },
        )
    }

    val uiState: StateFlow<CoursePageUiState> = combine(
        repository.observeCoursePageSections(courseId),
        repository.observeCoursePageModules(courseId),
        crossLinksFlow,
        repository.observeSectionLastSyncedAt(courseId, "course_page"),
        interaction,
    ) { sections, modules, links, sectionSyncedAt, ui ->
        val query = ui.searchQuery.trim()
        val modulesBySection = modules.groupBy { it.sectionKey }
        val subsectionsByKey = sections
            .filter { it.parentSectionKey != null }
            .associateBy { it.sectionKey }

        fun toModuleUi(entity: CoursePageModuleEntity): CoursePageModuleUi {
            val matchedFiles = links.filesByCmId[entity.cmId].orEmpty()
            val singleFile = if (entity.modName == "resource") matchedFiles.firstOrNull() else null
            val folderFiles = if (entity.modName == "folder") matchedFiles else emptyList()
            val assignId = if (entity.modName == "assign") {
                links.assignmentIdByCmId[entity.cmId]
                    ?: links.assignmentIdByInstance[entity.instanceId]
            } else {
                null
            }
            val quizId = if (entity.modName == "quiz") {
                links.quizIdByCmId[entity.cmId]
                    ?: links.quizIdByInstance[entity.instanceId]
                    ?: entity.instanceId.takeIf { it > 0L }
                    ?: entity.cmId.takeIf { it > 0L }
            } else {
                null
            }
            val isNews = entity.modName == "forum" && (
                (links.newsForumCmId != null && links.newsForumCmId == entity.cmId) ||
                    (links.newsForumId != null && links.newsForumId == entity.instanceId) ||
                    entity.name.contains("announcement", ignoreCase = true) ||
                    entity.name.contains("הודעות")
                )
            val forumId = if (entity.modName == "forum" && !isNews) {
                links.forumIdByCmId[entity.cmId]
                    ?: links.forumIdByInstance[entity.instanceId]
            } else {
                null
            }
            val isBusy = (singleFile?.id in ui.downloadingFileIds) ||
                (singleFile?.downloadStatus == CourseFileDownloadStatus.DOWNLOADING)
            return CoursePageModuleUi(
                entity = entity,
                matchedFile = singleFile,
                folderFiles = folderFiles,
                matchedAssignmentId = assignId,
                matchedQuizId = quizId,
                matchedForumId = forumId,
                isNewsForum = isNews,
                isVideoModule = CoursePageSyncRules.isVideoModule(
                    modName = entity.modName,
                    url = entity.moduleViewUrl,
                    destinationUrl = entity.destinationUrl,
                ),
                isDownloading = isBusy,
            )
        }

        fun matchesFilterAndQuery(entity: CoursePageModuleEntity): Boolean {
            if (ui.filter == CoursePageFilter.NOTES_AND_PAGES && !CoursePageSyncRules.isNoteOrPageModule(entity.modName)) {
                return false
            }
            if (query.isEmpty()) return true
            if (entity.name.contains(query, ignoreCase = true)) return true
            if (entity.descriptionHtml.isNotBlank()) {
                val plain = MoodleAnnouncementParsers.extractPlainPreview(entity.descriptionHtml, maxLength = 500)
                if (plain.contains(query, ignoreCase = true)) return true
            }
            return false
        }

        fun sectionMatchesQuery(sec: CoursePageSectionEntity): Boolean {
            if (query.isEmpty()) return true
            if (sec.name.contains(query, ignoreCase = true)) return true
            if (sec.summaryHtml.isNotBlank()) {
                val plain = MoodleAnnouncementParsers.extractPlainPreview(sec.summaryHtml, maxLength = 500)
                if (plain.contains(query, ignoreCase = true)) return true
            }
            return false
        }

        val topLevelSections = sections.filter { it.parentSectionKey == null }
        val builtSections = mutableListOf<CoursePageSectionUi>()

        for (sec in topLevelSections) {
            val secTextMatches = sectionMatchesQuery(sec)
            val rawChildren = modulesBySection[sec.sectionKey].orEmpty()
            val entries = mutableListOf<CoursePageSectionEntry>()
            val consumedSubKeys = mutableSetOf<String>()
            var visibleCount = 0

            for (child in rawChildren) {
                if (child.modName == "subsection") {
                    val subSection = subsectionsByKey[child.moduleViewUrl] ?: continue
                    consumedSubKeys += subSection.sectionKey
                    val subModules = modulesBySection[subSection.sectionKey].orEmpty()
                    val subItems = subModules
                        .filter { it.modName != "subsection" }
                        .filter { matchesFilterAndQuery(it) || (query.isNotEmpty() && sectionMatchesQuery(subSection) && (ui.filter == CoursePageFilter.ALL || CoursePageSyncRules.isNoteOrPageModule(it.modName))) }
                        .map(::toModuleUi)
                    val keepSubSummary = subSection.summaryHtml.isNotBlank() && sectionMatchesQuery(subSection)
                    if (subItems.isNotEmpty() || keepSubSummary) {
                        visibleCount += subItems.size
                        entries += CoursePageSectionEntry.SubsectionEntry(
                            CoursePageSubsectionUi(
                                section = subSection,
                                items = subItems,
                                isCollapsed = subSection.sectionKey in ui.collapsedSectionKeys && query.isEmpty(),
                            ),
                        )
                    }
                } else {
                    if (matchesFilterAndQuery(child)) {
                        visibleCount++
                        entries += CoursePageSectionEntry.ModuleEntry(toModuleUi(child))
                    }
                }
            }

            // Fallback: any delegated subsections linked via parentSectionKey without an anchor
            val unanchoredSubs = sections.filter {
                it.parentSectionKey == sec.sectionKey && it.sectionKey !in consumedSubKeys
            }
            for (subSection in unanchoredSubs) {
                val subItems = modulesBySection[subSection.sectionKey].orEmpty()
                    .filter { it.modName != "subsection" && matchesFilterAndQuery(it) }
                    .map(::toModuleUi)
                val keepSubSummary = subSection.summaryHtml.isNotBlank() && sectionMatchesQuery(subSection)
                if (subItems.isNotEmpty() || keepSubSummary) {
                    visibleCount += subItems.size
                    entries += CoursePageSectionEntry.SubsectionEntry(
                        CoursePageSubsectionUi(
                            section = subSection,
                            items = subItems,
                            isCollapsed = subSection.sectionKey in ui.collapsedSectionKeys && query.isEmpty(),
                        ),
                    )
                }
            }

            val hasSummary = sec.summaryHtml.isNotBlank() && secTextMatches
            val includeSection = when {
                entries.isNotEmpty() -> true
                hasSummary -> true
                query.isEmpty() && ui.filter == CoursePageFilter.ALL && sec.sectionNumber == 0 -> true
                else -> false
            }

            if (includeSection) {
                builtSections += CoursePageSectionUi(
                    section = sec,
                    entries = entries,
                    visibleItemCount = visibleCount,
                    isCollapsed = sec.sectionKey in ui.collapsedSectionKeys && query.isEmpty(),
                )
            }
        }

        val allCollapsed = builtSections.isNotEmpty() && builtSections.all { it.isCollapsed }
        val activeFolderSheet = ui.activeFolderCmId?.let { cmId ->
            CoursePageFolderSheetUi(
                folderCmId = cmId,
                folderName = ui.activeFolderName,
                moduleViewUrl = ui.activeFolderViewUrl,
                files = links.filesByCmId[cmId].orEmpty(),
            )
        }
        val lastUpdated = maxOf(
            sections.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            modules.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            sectionSyncedAt,
            ui.lastSessionSyncedAtMs,
        )

        CoursePageUiState(
            isInitialLoading = false,
            sections = builtSections,
            totalTopLevelSections = topLevelSections.size,
            allSectionsCollapsed = allCollapsed,
            filter = ui.filter,
            searchQuery = ui.searchQuery,
            hasSyncedBefore = sections.isNotEmpty() || sectionSyncedAt > 0L || ui.hasAttemptedSyncInSession,
            lastUpdatedMs = lastUpdated,
            isRefreshing = ui.isRefreshing,
            activeFolderSheet = activeFolderSheet,
            downloadingFileIds = ui.downloadingFileIds,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CoursePageUiState(),
    )

    private var lastAutoRefreshAttemptMs: Long = 0L

    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshAttemptMs < 30_000L) return
        lastAutoRefreshAttemptMs = now
        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "course_page")
            if (CourseSectionSyncRules.isStale(lastSynced, System.currentTimeMillis())) {
                performRefresh(silent = true)
            }
        }
    }

    fun refresh() {
        performRefresh(silent = false)
    }

    private fun performRefresh(silent: Boolean) {
        if (interaction.value.isRefreshing) return
        viewModelScope.launch {
            interaction.update { it.copy(isRefreshing = true, errorMessage = null) }
            repository.refreshCoursePageAndFiles(courseId).fold(
                onSuccess = { summary ->
                    val msg = if (silent) {
                        null
                    } else {
                        when {
                            summary.sectionCount == 0 && summary.moduleCount == 0 -> "No course page content found"
                            summary.usedHtmlFallback -> "Synced ${summary.sectionCount} sections (via web fallback)"
                            else -> "Synced ${summary.sectionCount} sections"
                        }
                    }
                    interaction.update {
                        it.copy(
                            isRefreshing = false,
                            hasAttemptedSyncInSession = true,
                            lastSessionSyncedAtMs = System.currentTimeMillis(),
                            snackbarMessage = msg ?: it.snackbarMessage,
                        )
                    }
                },
                onFailure = { err ->
                    interaction.update {
                        it.copy(
                            isRefreshing = false,
                            hasAttemptedSyncInSession = true,
                            errorMessage = com.betterbgu.app.core.error.AppErrorMapper.message(
                                throwable = err,
                                fallback = "Could not load course page.",
                                hasCachedData = uiState.value.sections.isNotEmpty(),
                            ),
                        )
                    }
                },
            )
        }
    }

    fun setFilter(filter: CoursePageFilter) {
        interaction.update { it.copy(filter = filter) }
    }

    fun onSearchQueryChange(query: String) {
        interaction.update { it.copy(searchQuery = query) }
    }

    fun toggleSectionCollapsed(sectionKey: String) {
        interaction.update { state ->
            val updated = if (sectionKey in state.collapsedSectionKeys) {
                state.collapsedSectionKeys - sectionKey
            } else {
                state.collapsedSectionKeys + sectionKey
            }
            state.copy(collapsedSectionKeys = updated)
        }
    }

    fun toggleCollapseAll() {
        val currentSections = uiState.value.sections
        if (currentSections.isEmpty()) return
        val shouldExpandAll = currentSections.all { it.isCollapsed }
        val allKeys = buildSet {
            for (sec in currentSections) {
                add(sec.section.sectionKey)
                for (entry in sec.entries) {
                    if (entry is CoursePageSectionEntry.SubsectionEntry) {
                        add(entry.subsection.section.sectionKey)
                    }
                }
            }
        }
        interaction.update { state ->
            state.copy(
                collapsedSectionKeys = if (shouldExpandAll) emptySet() else allKeys,
            )
        }
    }

    fun openFolderSheet(module: CoursePageModuleUi) {
        interaction.update {
            it.copy(
                activeFolderCmId = module.entity.cmId,
                activeFolderName = module.entity.name,
                activeFolderViewUrl = module.entity.moduleViewUrl,
            )
        }
    }

    fun dismissFolderSheet() {
        interaction.update { it.copy(activeFolderCmId = null) }
    }

    fun openOrDownloadFile(activityContext: Context, file: CourseFileEntity) {
        viewModelScope.launch {
            val isDownloaded = file.downloadStatus == CourseFileDownloadStatus.DOWNLOADED &&
                courseFileManager.resolveExistingLocalFile(file) != null

            val readyFile = if (isDownloaded) {
                file
            } else {
                interaction.update { it.copy(downloadingFileIds = it.downloadingFileIds + file.id) }
                val dlResult = courseFileManager.downloadFile(file)
                interaction.update { it.copy(downloadingFileIds = it.downloadingFileIds - file.id) }
                dlResult.fold(
                    onSuccess = { it },
                    onFailure = { err ->
                        interaction.update {
                            it.copy(
                                snackbarMessage = com.betterbgu.app.core.error.AppErrorMapper.message(
                                    throwable = err,
                                    fallback = "Could not download ${file.filename}.",
                                    source = com.betterbgu.app.core.error.ErrorSource.FILE,
                                ),
                            )
                        }
                        return@launch
                    },
                )
            }

            courseFileManager.openLocalFile(activityContext, readyFile).onFailure { err ->
                interaction.update {
                    it.copy(
                        snackbarMessage = com.betterbgu.app.core.error.AppErrorMapper.message(
                            throwable = err,
                            fallback = "Could not open ${readyFile.filename}.",
                            source = com.betterbgu.app.core.error.ErrorSource.FILE,
                        ),
                    )
                }
            }
        }
    }

    fun downloadFolderFiles(files: List<CourseFileEntity>) {
        val pending = files.filter {
            it.downloadStatus != CourseFileDownloadStatus.DOWNLOADED ||
                courseFileManager.resolveExistingLocalFile(it) == null
        }
        if (pending.isEmpty()) {
            interaction.update { it.copy(snackbarMessage = "All files in this folder are already saved offline") }
            return
        }
        viewModelScope.launch {
            val ids = pending.map { it.id }.toSet()
            interaction.update { it.copy(downloadingFileIds = it.downloadingFileIds + ids) }
            val (ok, fail) = courseFileManager.downloadBatch(pending)
            interaction.update {
                it.copy(
                    downloadingFileIds = it.downloadingFileIds - ids,
                    snackbarMessage = if (fail == 0) {
                        "Saved $ok file(s) offline"
                    } else {
                        "Saved $ok file(s), $fail failed"
                    },
                )
            }
        }
    }

    fun dismissError() {
        interaction.update { it.copy(errorMessage = null) }
    }

    fun consumeSnackbar() {
        interaction.update { it.copy(snackbarMessage = null) }
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
        private val courseFileManager: CourseFileManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CoursePageViewModel(
                courseId = courseId,
                repository = repository,
                courseFileManager = courseFileManager,
            ) as T
        }
    }
}
