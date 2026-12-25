package com.betterbgu.app.feature.files

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.files.CourseFileManager
import com.betterbgu.app.core.network.CourseFileCategory
import com.betterbgu.app.core.network.CourseFileDownloadStatus
import com.betterbgu.app.core.network.CourseFileItemType
import com.betterbgu.app.core.network.MoodleCourseFilesParsers
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CourseFilesFilter(val label: String) {
    ALL("All"),
    OFFLINE("Offline"),
    PDF("PDF"),
    SLIDES("Slides"),
    FOLDERS("Folders"),
    LINKS("Links"),
}

sealed interface CourseFileRowItem {
    val stableKey: String

    data class SingleFile(
        val file: CourseFileEntity,
    ) : CourseFileRowItem {
        override val stableKey: String = "file_${file.id}"
    }

    data class FolderGroup(
        val folderKey: String,
        val moduleId: Long,
        val folderName: String,
        val moduleViewUrl: String,
        val allChildren: List<CourseFileEntity>,
        val visibleChildren: List<CourseFileEntity>,
        val isExpanded: Boolean,
    ) : CourseFileRowItem {
        override val stableKey: String = "folder_$folderKey"
        val offlineCount: Int
            get() = allChildren.count { it.downloadStatus == CourseFileDownloadStatus.DOWNLOADED }
        val totalSizeBytes: Long
            get() = allChildren.sumOf { it.fileSizeBytes }
    }
}

data class CourseFileSectionUi(
    val sectionKey: String,
    val sectionIndex: Int,
    val sectionName: String,
    val items: List<CourseFileRowItem>,
    val allDownloadableFiles: List<CourseFileEntity>,
    val isCollapsed: Boolean,
)

data class PendingMeteredBatch(
    val label: String,
    val files: List<CourseFileEntity>,
)

data class CourseFilesUiState(
    val isInitialLoading: Boolean = true,
    val sections: List<CourseFileSectionUi> = emptyList(),
    val allFilesCount: Int = 0,
    val downloadableCount: Int = 0,
    val offlineCount: Int = 0,
    val offlineTotalBytes: Long = 0L,
    val updatedCount: Int = 0,
    val hasSyncedBefore: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val searchQuery: String = "",
    val activeFilter: CourseFilesFilter = CourseFilesFilter.ALL,
    val progressById: Map<String, Float> = emptyMap(),
    val isSelectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val activeSheetFile: CourseFileEntity? = null,
    val pendingMeteredBatch: PendingMeteredBatch? = null,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
) {
    val allSectionsCollapsed: Boolean
        get() = sections.isNotEmpty() && sections.all { it.isCollapsed }
}

private data class FilesInteractionState(
    val isRefreshing: Boolean = false,
    val searchQuery: String = "",
    val activeFilter: CourseFilesFilter = CourseFilesFilter.ALL,
    val collapsedSections: Set<String> = emptySet(),
    val expandedFolders: Set<String> = emptySet(),
    val isSelectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val activeSheetFileId: String? = null,
    val pendingMeteredBatch: PendingMeteredBatch? = null,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
    val hasAttemptedSyncInSession: Boolean = false,
    val lastSessionSyncedAtMs: Long = 0L,
)

/**
 * ViewModel for the per-course Files & Slides tab.
 * Syncs ONLY when explicitly requested (pull-to-refresh, Refresh button, or "Load files from Moodle").
 */
class CourseFilesViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
    private val courseFileManager: CourseFileManager,
    private val downloadCoordinator: DownloadCoordinator,
) : ViewModel() {

    private val interaction = MutableStateFlow(FilesInteractionState())

    val uiState: StateFlow<CourseFilesUiState> = combine(
        repository.observeCourseFiles(courseId),
        courseFileManager.progressById,
        repository.observeSectionLastSyncedAt(courseId, "files"),
        interaction,
    ) { allFiles, progressMap, sectionSyncedAt, ui ->
        val downloadable = allFiles.filter { it.itemType != CourseFileItemType.URL }
        val offline = downloadable.filter { it.downloadStatus == CourseFileDownloadStatus.DOWNLOADED }
        val updated = offline.count { it.hasRemoteUpdate }
        val offlineBytes = offline.sumOf { it.fileSizeBytes }

        val query = ui.searchQuery.trim()
        val sections = buildSections(
            allFiles = allFiles,
            query = query,
            filter = ui.activeFilter,
            collapsedSections = ui.collapsedSections,
            expandedFolders = ui.expandedFolders,
        )

        val validIds = downloadable.mapTo(HashSet()) { it.id }
        val cleanedSelection = ui.selectedIds.intersect(validIds)
        val sheetFile = ui.activeSheetFileId?.let { targetId -> allFiles.firstOrNull { it.id == targetId } }
        val lastUpdated = maxOf(
            allFiles.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            sectionSyncedAt,
            ui.lastSessionSyncedAtMs,
        )

        CourseFilesUiState(
            isInitialLoading = false,
            sections = sections,
            allFilesCount = allFiles.size,
            downloadableCount = downloadable.size,
            offlineCount = offline.size,
            offlineTotalBytes = offlineBytes,
            updatedCount = updated,
            hasSyncedBefore = allFiles.isNotEmpty() || sectionSyncedAt > 0L || ui.hasAttemptedSyncInSession,
            lastUpdatedMs = lastUpdated,
            isRefreshing = ui.isRefreshing,
            searchQuery = ui.searchQuery,
            activeFilter = ui.activeFilter,
            progressById = progressMap,
            isSelectionMode = ui.isSelectionMode,
            selectedIds = cleanedSelection,
            activeSheetFile = sheetFile,
            pendingMeteredBatch = ui.pendingMeteredBatch,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CourseFilesUiState(),
    )

    private var lastAutoRefreshAttemptMs: Long = 0L

    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshAttemptMs < 30_000L) return
        lastAutoRefreshAttemptMs = now
        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "files")
            if (com.betterbgu.app.core.repository.CourseSectionSyncRules.isStale(lastSynced, System.currentTimeMillis())) {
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
            repository.refreshCourseFiles(courseId).fold(
                onSuccess = { summary ->
                    val msg = if (silent) {
                        null
                    } else {
                        when {
                            summary.totalCount == 0 -> "No files, folders, or links found in this course"
                            summary.updatedOfflineCount > 0 ->
                                "Synced ${summary.totalCount} items · ${summary.updatedOfflineCount} offline file(s) updated on Moodle"
                            summary.usedHtmlFallback ->
                                "Synced ${summary.totalCount} items (via web fallback)"
                            else -> "Synced ${summary.totalCount} course items"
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
                            errorMessage = AppErrorMapper.message(
                                throwable = err,
                                fallback = "Could not load course files.",
                                hasCachedData = uiState.value.sections.isNotEmpty(),
                            ),
                        )
                    }
                },
            )
        }
    }

    fun onSearchQueryChange(query: String) {
        interaction.update { it.copy(searchQuery = query) }
    }

    fun onFilterChange(filter: CourseFilesFilter) {
        interaction.update { it.copy(activeFilter = filter) }
    }

    fun toggleSectionCollapsed(sectionKey: String) {
        interaction.update { state ->
            val next = if (sectionKey in state.collapsedSections) {
                state.collapsedSections - sectionKey
            } else {
                state.collapsedSections + sectionKey
            }
            state.copy(collapsedSections = next)
        }
    }

    fun toggleCollapseAllSections() {
        val currentSections = uiState.value.sections
        if (currentSections.isEmpty()) return
        val collapseAll = !uiState.value.allSectionsCollapsed
        interaction.update { state ->
            state.copy(
                collapsedSections = if (collapseAll) {
                    currentSections.mapTo(HashSet()) { it.sectionKey }
                } else {
                    emptySet()
                },
            )
        }
    }

    fun toggleFolderExpanded(folderKey: String) {
        interaction.update { state ->
            val next = if (folderKey in state.expandedFolders) {
                state.expandedFolders - folderKey
            } else {
                state.expandedFolders + folderKey
            }
            state.copy(expandedFolders = next)
        }
    }

    fun enterSelectionMode(initialFileId: String? = null) {
        interaction.update { state ->
            val nextSelected = if (initialFileId != null) {
                state.selectedIds + initialFileId
            } else {
                state.selectedIds
            }
            state.copy(isSelectionMode = true, selectedIds = nextSelected)
        }
    }

    fun clearSelection() {
        interaction.update { it.copy(isSelectionMode = false, selectedIds = emptySet()) }
    }

    fun toggleFileSelected(fileId: String) {
        interaction.update { state ->
            val next = if (fileId in state.selectedIds) {
                state.selectedIds - fileId
            } else {
                state.selectedIds + fileId
            }
            state.copy(
                isSelectionMode = if (next.isEmpty()) false else true,
                selectedIds = next,
            )
        }
    }

    fun selectAllDownloadable() {
        val allIds = uiState.value.sections
            .flatMap { it.allDownloadableFiles }
            .mapTo(LinkedHashSet()) { it.id }
        if (allIds.isEmpty()) return
        interaction.update { it.copy(isSelectionMode = true, selectedIds = allIds) }
    }

    fun openFileSheet(fileId: String) {
        interaction.update { it.copy(activeSheetFileId = fileId) }
    }

    fun dismissFileSheet() {
        interaction.update { it.copy(activeSheetFileId = null) }
    }

    /**
     * Single-file tap: opens immediately if already offline and current; otherwise downloads immediately
     * (never prompts for Wi-Fi-only on single files) and opens right away.
     */
    fun onFilePrimaryClick(activityContext: Context, file: CourseFileEntity) {
        if (interaction.value.isSelectionMode && file.itemType != CourseFileItemType.URL) {
            toggleFileSelected(file.id)
            return
        }
        viewModelScope.launch {
            val localExists = courseFileManager.resolveExistingLocalFile(file) != null
            if (localExists && !file.hasRemoteUpdate) {
                courseFileManager.openLocalFile(activityContext, file).onFailure { err ->
                    showSnackbar(
                        AppErrorMapper.message(
                            throwable = err,
                            fallback = "Could not open file.",
                            source = ErrorSource.FILE,
                        ),
                    )
                }
            } else {
                courseFileManager.downloadFile(file).fold(
                    onSuccess = { downloaded ->
                        courseFileManager.openLocalFile(activityContext, downloaded).onFailure { err ->
                            val reason = AppErrorMapper.message(
                                throwable = err,
                                fallback = "Could not open file.",
                                source = ErrorSource.FILE,
                            )
                            showSnackbar("Saved offline, but $reason")
                        }
                    },
                    onFailure = { err ->
                        showSnackbar(
                            AppErrorMapper.message(
                                throwable = err,
                                fallback = "Could not download file.",
                                source = ErrorSource.FILE,
                            ),
                        )
                    },
                )
            }
        }
    }

    /**
     * Explicit single-file download/update button (always runs immediately without Wi-Fi prompt).
     */
    fun downloadSingleFile(file: CourseFileEntity) {
        viewModelScope.launch {
            courseFileManager.downloadFile(file).fold(
                onSuccess = { showSnackbar("Saved offline: ${file.filename}") },
                onFailure = { err ->
                    showSnackbar(
                        AppErrorMapper.message(
                            throwable = err,
                            fallback = "Could not download file.",
                            source = ErrorSource.FILE,
                        ),
                    )
                },
            )
        }
    }

    fun requestDownloadFolder(folder: CourseFileRowItem.FolderGroup) {
        val pending = folder.allChildren.filter { needsDownloadOrUpdate(it) }
        if (pending.isEmpty()) {
            showSnackbar("All files in \"${folder.folderName}\" are already saved offline")
            return
        }
        requestBatchDownload("folder \"${folder.folderName}\"", pending)
    }

    fun requestDownloadSection(section: CourseFileSectionUi) {
        val pending = section.allDownloadableFiles.filter { needsDownloadOrUpdate(it) }
        if (pending.isEmpty()) {
            showSnackbar("All files in \"${section.sectionName}\" are already saved offline")
            return
        }
        requestBatchDownload("section \"${section.sectionName}\"", pending)
    }

    fun requestDownloadAllCourseFiles() {
        val pending = uiState.value.sections
            .flatMap { it.allDownloadableFiles }
            .distinctBy { it.id }
            .filter { needsDownloadOrUpdate(it) }
        if (pending.isEmpty()) {
            showSnackbar("All files in this course are already saved offline")
            return
        }
        requestBatchDownload("all ${pending.size} course files", pending)
    }

    fun requestDownloadSelected() {
        val selected = interaction.value.selectedIds
        val targets = uiState.value.sections
            .flatMap { it.allDownloadableFiles }
            .distinctBy { it.id }
            .filter { it.id in selected && needsDownloadOrUpdate(it) }
        clearSelection()
        if (targets.isEmpty()) {
            showSnackbar("Selected files are already saved offline")
            return
        }
        requestBatchDownload("${targets.size} selected file(s)", targets)
    }

    fun removeSelectedOfflineCopies() {
        val selected = interaction.value.selectedIds
        val targets = uiState.value.sections
            .flatMap { it.allDownloadableFiles }
            .distinctBy { it.id }
            .filter { it.id in selected && it.downloadStatus == CourseFileDownloadStatus.DOWNLOADED }
        clearSelection()
        if (targets.isEmpty()) {
            showSnackbar("None of the selected files are saved offline")
            return
        }
        viewModelScope.launch {
            targets.forEach { courseFileManager.deleteOfflineCopy(it) }
            showSnackbar("Removed ${targets.size} offline copy(ies)")
        }
    }

    private fun requestBatchDownload(label: String, files: List<CourseFileEntity>) {
        viewModelScope.launch {
            if (downloadCoordinator.shouldPromptForMeteredData()) {
                interaction.update {
                    it.copy(pendingMeteredBatch = PendingMeteredBatch(label = label, files = files))
                }
            } else {
                executeBatchDownload(files)
            }
        }
    }

    fun confirmMeteredBatchDownload() {
        val batch = interaction.value.pendingMeteredBatch ?: return
        interaction.update { it.copy(pendingMeteredBatch = null) }
        viewModelScope.launch {
            executeBatchDownload(batch.files)
        }
    }

    fun dismissMeteredBatchPrompt() {
        interaction.update { it.copy(pendingMeteredBatch = null) }
    }

    private suspend fun executeBatchDownload(files: List<CourseFileEntity>) {
        showSnackbar("Downloading ${files.size} file(s)...")
        val (ok, failed) = courseFileManager.downloadBatch(files)
        val msg = when {
            failed == 0 -> "Saved $ok file(s) offline"
            ok == 0 -> "Failed to download $failed file(s)"
            else -> "Saved $ok file(s) offline ($failed failed)"
        }
        showSnackbar(msg)
    }

    fun shareFile(activityContext: Context, file: CourseFileEntity) {
        dismissFileSheet()
        viewModelScope.launch {
            val ready = ensureDownloadedForAction(file) ?: return@launch
            courseFileManager.shareLocalFile(activityContext, ready).onFailure { err ->
                showSnackbar(
                    AppErrorMapper.message(
                        throwable = err,
                        fallback = "Could not share file.",
                        source = ErrorSource.FILE,
                    ),
                )
            }
        }
    }

    fun saveFileToPublicDownloads(file: CourseFileEntity) {
        dismissFileSheet()
        viewModelScope.launch {
            val ready = ensureDownloadedForAction(file) ?: return@launch
            courseFileManager.exportToDownloads(ready).fold(
                onSuccess = { exported -> showSnackbar("Saved to ${exported.displayPath}") },
                onFailure = { err ->
                    showSnackbar(
                        AppErrorMapper.message(
                            throwable = err,
                            fallback = "Could not save file to Downloads.",
                            source = ErrorSource.FILE,
                        ),
                    )
                },
            )
        }
    }

    fun deleteOfflineCopy(file: CourseFileEntity) {
        dismissFileSheet()
        viewModelScope.launch {
            courseFileManager.deleteOfflineCopy(file)
            showSnackbar("Removed offline copy: ${file.filename}")
        }
    }

    fun dismissError() {
        interaction.update { it.copy(errorMessage = null) }
    }

    fun consumeSnackbar() {
        interaction.update { it.copy(snackbarMessage = null) }
    }

    private suspend fun ensureDownloadedForAction(file: CourseFileEntity): CourseFileEntity? {
        if (courseFileManager.resolveExistingLocalFile(file) != null) return file
        return courseFileManager.downloadFile(file).fold(
            onSuccess = { it },
            onFailure = { err ->
                showSnackbar(
                    AppErrorMapper.message(
                        throwable = err,
                        fallback = "Could not download file.",
                        source = ErrorSource.FILE,
                    ),
                )
                null
            },
        )
    }

    private fun needsDownloadOrUpdate(file: CourseFileEntity): Boolean {
        return file.downloadStatus != CourseFileDownloadStatus.DOWNLOADED ||
            file.hasRemoteUpdate ||
            courseFileManager.resolveExistingLocalFile(file) == null
    }

    private fun showSnackbar(message: String) {
        interaction.update { it.copy(snackbarMessage = message) }
    }

    private fun buildSections(
        allFiles: List<CourseFileEntity>,
        query: String,
        filter: CourseFilesFilter,
        collapsedSections: Set<String>,
        expandedFolders: Set<String>,
    ): List<CourseFileSectionUi> {
        if (allFiles.isEmpty()) return emptyList()

        val bySection = linkedMapOf<Pair<Int, String>, MutableList<CourseFileEntity>>()
        for (file in allFiles) {
            val key = file.sectionIndex to file.sectionName
            bySection.getOrPut(key) { mutableListOf() }.add(file)
        }

        val result = mutableListOf<CourseFileSectionUi>()
        for ((secPair, secFiles) in bySection) {
            val (secIdx, secName) = secPair
            val secKey = "${secIdx}_$secName"
            val rows = mutableListOf<CourseFileRowItem>()
            val processedFolderModules = mutableSetOf<Long>()

            for (file in secFiles) {
                if (file.itemType == CourseFileItemType.FOLDER_FILE) {
                    if (!processedFolderModules.add(file.moduleId)) continue
                    val folderChildren = secFiles.filter {
                        it.itemType == CourseFileItemType.FOLDER_FILE && it.moduleId == file.moduleId
                    }
                    val folderName = file.folderName?.takeIf { it.isNotBlank() } ?: "Folder"
                    val folderKey = "${secIdx}_${file.moduleId}"
                    val visibleChildren = folderChildren.filter { child ->
                        val filterOk = filter == CourseFilesFilter.FOLDERS || matchesFilter(child, filter)
                        val searchOk = matchesQuery(query, secName, folderName, child.moduleName, child.filename)
                        filterOk && searchOk
                    }
                    if (visibleChildren.isNotEmpty()) {
                        val isExpanded = folderKey in expandedFolders || query.isNotBlank()
                        rows += CourseFileRowItem.FolderGroup(
                            folderKey = folderKey,
                            moduleId = file.moduleId,
                            folderName = folderName,
                            moduleViewUrl = file.moduleViewUrl,
                            allChildren = folderChildren,
                            visibleChildren = visibleChildren,
                            isExpanded = isExpanded,
                        )
                    }
                } else {
                    if (filter == CourseFilesFilter.FOLDERS) continue
                    val filterOk = matchesFilter(file, filter)
                    val searchOk = matchesQuery(query, secName, file.moduleName, file.filename)
                    if (filterOk && searchOk) {
                        rows += CourseFileRowItem.SingleFile(file)
                    }
                }
            }

            if (rows.isNotEmpty()) {
                result += CourseFileSectionUi(
                    sectionKey = secKey,
                    sectionIndex = secIdx,
                    sectionName = secName,
                    items = rows,
                    allDownloadableFiles = secFiles.filter { it.itemType != CourseFileItemType.URL },
                    isCollapsed = secKey in collapsedSections && query.isBlank(),
                )
            }
        }
        return result
    }

    private fun matchesFilter(file: CourseFileEntity, filter: CourseFilesFilter): Boolean {
        val category = MoodleCourseFilesParsers.inferCategory(file.filename, file.mimeType, file.itemType)
        return when (filter) {
            CourseFilesFilter.ALL -> true
            CourseFilesFilter.OFFLINE -> file.downloadStatus == CourseFileDownloadStatus.DOWNLOADED
            CourseFilesFilter.PDF -> category == CourseFileCategory.PDF
            CourseFilesFilter.SLIDES -> category == CourseFileCategory.SLIDES
            CourseFilesFilter.FOLDERS -> file.itemType == CourseFileItemType.FOLDER_FILE
            CourseFilesFilter.LINKS -> file.itemType == CourseFileItemType.URL
        }
    }

    private fun matchesQuery(query: String, vararg fields: String): Boolean {
        if (query.isBlank()) return true
        return fields.any { it.contains(query, ignoreCase = true) }
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
        private val courseFileManager: CourseFileManager,
        private val downloadCoordinator: DownloadCoordinator,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseFilesViewModel(
                courseId = courseId,
                repository = repository,
                courseFileManager = courseFileManager,
                downloadCoordinator = downloadCoordinator,
            ) as T
        }
    }
}
