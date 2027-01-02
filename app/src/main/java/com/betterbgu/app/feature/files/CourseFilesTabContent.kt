package com.betterbgu.app.feature.files

import android.content.Context
import com.betterbgu.app.core.security.ExternalLinkOpener
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.network.CourseFileCategory
import com.betterbgu.app.core.network.CourseFileDownloadStatus
import com.betterbgu.app.core.network.CourseFileItemType
import com.betterbgu.app.core.network.MoodleCourseFilesParsers
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseFilesTabContent(
    uiState: CourseFilesUiState,
    onRefresh: () -> Unit,
    onSearchChange: (String) -> Unit,
    onFilterChange: (CourseFilesFilter) -> Unit,
    onToggleSection: (String) -> Unit,
    onToggleCollapseAllSections: () -> Unit,
    onToggleFolder: (String) -> Unit,
    onFileClick: (CourseFileEntity) -> Unit,
    onFileLongClick: (CourseFileEntity) -> Unit,
    onDownloadSingle: (CourseFileEntity) -> Unit,
    onDownloadFolder: (CourseFileRowItem.FolderGroup) -> Unit,
    onDownloadSection: (CourseFileSectionUi) -> Unit,
    onDownloadAll: () -> Unit,
    onOpenSheet: (String) -> Unit,
    onDismissSheet: () -> Unit,
    onShareFile: (CourseFileEntity) -> Unit,
    onSaveToDownloads: (CourseFileEntity) -> Unit,
    onDeleteOfflineCopy: (CourseFileEntity) -> Unit,
    onConfirmMeteredBatch: () -> Unit,
    onDismissMeteredBatch: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    AppRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        if (uiState.isInitialLoading) {
            Box(modifier = Modifier.fillMaxSize())
        } else if (!uiState.hasSyncedBefore && uiState.allFilesCount == 0 && !uiState.isRefreshing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(52.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Course files not loaded yet",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Files only sync when you request it to save data and battery. Pull down or tap below to fetch PDFs, slides, folders, and links.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Load files from Moodle")
                    }
                }
            }
        } else {
            ReadableWidthContainer(
                modifier = Modifier.fillMaxSize(),
                maxWidth = 760.dp,
            ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 12.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!uiState.errorMessage.isNullOrBlank()) {
                    item(key = "files_error") {
                        AppErrorBanner(
                            message = uiState.errorMessage,
                            onRetry = onRefresh,
                            onDismiss = onDismissError,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }

                item(key = "files_controls") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (uiState.lastUpdatedMs > 0L) {
                            Text(
                                text = "Last updated: ${com.betterbgu.app.ui.theme.formatLastUpdated(uiState.lastUpdatedMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = onSearchChange,
                            placeholder = {
                                Text(
                                    text = "Search files & folders...",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = {
                                if (uiState.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { onSearchChange("") }) {
                                        Icon(Icons.Outlined.Clear, contentDescription = "Clear")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CourseFilesFilter.entries.forEach { filter ->
                                val label = if (filter == CourseFilesFilter.OFFLINE && uiState.offlineCount > 0) {
                                    "Offline (${uiState.offlineCount})"
                                } else {
                                    filter.label
                                }
                                FilterChip(
                                    selected = uiState.activeFilter == filter,
                                    onClick = { onFilterChange(filter) },
                                    label = { Text(label) },
                                )
                            }
                        }

                        if (uiState.downloadableCount > 0) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    val sizeLabel = if (uiState.offlineTotalBytes > 0L) {
                                        " · ${formatFileSize(uiState.offlineTotalBytes)}"
                                    } else {
                                        ""
                                    }
                                    val updatedLabel = if (uiState.updatedCount > 0) {
                                        " · ${uiState.updatedCount} updated"
                                    } else {
                                        ""
                                    }
                                    Text(
                                        text = "${uiState.offlineCount}/${uiState.downloadableCount} offline$sizeLabel$updatedLabel",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = onDownloadAll,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    ) {
                                        Text("Save all")
                                    }
                                }
                            }
                        }

                        if (uiState.sections.isNotEmpty() && uiState.searchQuery.isBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                val countLabel = if (uiState.sections.size == 1) {
                                    "1 group"
                                } else {
                                    "${uiState.sections.size} groups"
                                }
                                Text(
                                    text = countLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                TextButton(
                                    onClick = onToggleCollapseAllSections,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) {
                                    Icon(
                                        imageVector = if (uiState.allSectionsCollapsed) {
                                            Icons.Outlined.UnfoldMore
                                        } else {
                                            Icons.Outlined.UnfoldLess
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (uiState.allSectionsCollapsed) "Expand all" else "Collapse all")
                                }
                            }
                        }
                    }
                }

                if (uiState.sections.isEmpty() && !uiState.isRefreshing) {
                    item(key = "files_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (uiState.allFilesCount == 0) {
                                        "No files in this course"
                                    } else {
                                        "No matching files"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (uiState.allFilesCount == 0) {
                                        "Pull down to check Moodle again."
                                    } else {
                                        "Try clearing your search or choosing another filter."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    uiState.sections.forEach { section ->
                        item(key = "sec_${section.sectionKey}") {
                            SectionHeaderRow(
                                section = section,
                                onToggle = { onToggleSection(section.sectionKey) },
                                onDownloadSection = { onDownloadSection(section) },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                            )
                        }

                        if (!section.isCollapsed) {
                            items(
                                items = section.items,
                                key = { it.stableKey },
                            ) { row ->
                                when (row) {
                                    is CourseFileRowItem.SingleFile -> {
                                        CourseFileRowCard(
                                            file = row.file,
                                            progress = uiState.progressById[row.file.id],
                                            isSelectionMode = uiState.isSelectionMode,
                                            isSelected = row.file.id in uiState.selectedIds,
                                            nested = false,
                                            onClick = {
                                                if (row.file.itemType == CourseFileItemType.URL) {
                                                    openUrlInCustomTab(context, row.file.remoteUrl)
                                                } else {
                                                    onFileClick(row.file)
                                                }
                                            },
                                            onLongClick = { onFileLongClick(row.file) },
                                            onDownloadClick = { onDownloadSingle(row.file) },
                                            onMoreClick = { onOpenSheet(row.file.id) },
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    }

                                    is CourseFileRowItem.FolderGroup -> {
                                        CourseFolderCard(
                                            folder = row,
                                            progressById = uiState.progressById,
                                            isSelectionMode = uiState.isSelectionMode,
                                            selectedIds = uiState.selectedIds,
                                            onToggleExpand = { onToggleFolder(row.folderKey) },
                                            onDownloadFolder = { onDownloadFolder(row) },
                                            onFileClick = onFileClick,
                                            onFileLongClick = onFileLongClick,
                                            onDownloadSingle = onDownloadSingle,
                                            onOpenSheet = onOpenSheet,
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    uiState.activeSheetFile?.let { file ->
        CourseFileActionSheet(
            file = file,
            onDismiss = onDismissSheet,
            onOpen = {
                onDismissSheet()
                if (file.itemType == CourseFileItemType.URL) {
                    openUrlInCustomTab(context, file.remoteUrl)
                } else {
                    onFileClick(file)
                }
            },
            onDownload = {
                onDismissSheet()
                onDownloadSingle(file)
            },
            onShare = { onShareFile(file) },
            onSaveToDownloads = { onSaveToDownloads(file) },
            onOpenInMoodle = {
                onDismissSheet()
                openUrlInCustomTab(context, file.moduleViewUrl.ifBlank { file.remoteUrl })
            },
            onDeleteOffline = { onDeleteOfflineCopy(file) },
        )
    }

    uiState.pendingMeteredBatch?.let { batch ->
        AlertDialog(
            onDismissRequest = onDismissMeteredBatch,
            title = { Text("Wi-Fi-only downloads enabled") },
            text = {
                val totalBytes = batch.files.sumOf { it.fileSizeBytes }
                val sizeHint = if (totalBytes > 0L) " (${formatFileSize(totalBytes)})" else ""
                Text("You are on mobile data. Download ${batch.label}$sizeHint anyway?")
            },
            confirmButton = {
                TextButton(onClick = onConfirmMeteredBatch) {
                    Text("Download anyway")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissMeteredBatch) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SectionHeaderRow(
    section: CourseFileSectionUi,
    onToggle: () -> Unit,
    onDownloadSection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onToggle,
            color = Color.Transparent,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                Icon(
                    imageVector = if (section.isCollapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                    contentDescription = if (section.isCollapsed) "Expand section" else "Collapse section",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BidiText(
                    text = section.sectionName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (section.allDownloadableFiles.isNotEmpty()) {
            TextButton(
                onClick = onDownloadSection,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text("Save section", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun CourseFolderCard(
    folder: CourseFileRowItem.FolderGroup,
    progressById: Map<String, Float>,
    isSelectionMode: Boolean,
    selectedIds: Set<String>,
    onToggleExpand: () -> Unit,
    onDownloadFolder: () -> Unit,
    onFileClick: (CourseFileEntity) -> Unit,
    onFileLongClick: (CourseFileEntity) -> Unit,
    onDownloadSingle: (CourseFileEntity) -> Unit,
    onOpenSheet: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = com.betterbgu.app.ui.theme.StudyCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Surface(
                onClick = onToggleExpand,
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (folder.isExpanded) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                                contentDescription = "Folder",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        BidiText(
                            text = folder.folderName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val meta = buildString {
                            append("${folder.allChildren.size} file")
                            if (folder.allChildren.size != 1) append("s")
                            if (folder.totalSizeBytes > 0L) append(" · ${formatFileSize(folder.totalSizeBytes)}")
                            if (folder.offlineCount > 0) append(" · ${folder.offlineCount} offline")
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    IconButton(onClick = onDownloadFolder) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = "Download folder",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Icon(
                        imageVector = if (folder.isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (folder.isExpanded) "Collapse folder" else "Expand folder",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (folder.isExpanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    folder.visibleChildren.forEach { child ->
                        CourseFileRowCard(
                            file = child,
                            progress = progressById[child.id],
                            isSelectionMode = isSelectionMode,
                            isSelected = child.id in selectedIds,
                            nested = true,
                            onClick = { onFileClick(child) },
                            onLongClick = { onFileLongClick(child) },
                            onDownloadClick = { onDownloadSingle(child) },
                            onMoreClick = { onOpenSheet(child.id) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun CourseFileRowCard(
    file: CourseFileEntity,
    progress: Float?,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    nested: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = remember(file.filename, file.mimeType, file.itemType) {
        MoodleCourseFilesParsers.inferExtension(file.filename, file.mimeType, file.itemType)
    }
    val category = remember(file.filename, file.mimeType, file.itemType) {
        MoodleCourseFilesParsers.inferCategory(file.filename, file.mimeType, file.itemType)
    }
    val isDownloading = progress != null || file.downloadStatus == CourseFileDownloadStatus.DOWNLOADING
    val isDownloaded = file.downloadStatus == CourseFileDownloadStatus.DOWNLOADED && !file.localPath.isNullOrBlank()
    val isLink = file.itemType == CourseFileItemType.URL

    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        nested -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> MaterialTheme.colorScheme.surfaceContainer
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    if (!isLink) onLongClick()
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isSelectionMode && !isLink) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onClick() },
                    )
                } else {
                    FileExtensionBadge(ext = ext, category = category)
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    BidiText(
                        text = file.moduleName.ifBlank { file.filename },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    val meta = remember(file.fileSizeBytes, file.remoteModifiedAtMs, file.filename, isLink, ext) {
                        if (isLink) {
                            file.filename.ifBlank { "External URL" }
                        } else {
                            buildList {
                                add(ext)
                                if (file.fileSizeBytes > 0L) add(formatFileSize(file.fileSizeBytes))
                                if (file.remoteModifiedAtMs > 0L) add(formatShortDate(file.remoteModifiedAtMs))
                            }.joinToString(" · ")
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        BidiText(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        val isFailed = file.downloadStatus == CourseFileDownloadStatus.FAILED && !isDownloading && !isDownloaded
                        if (isFailed) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "Failed",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        } else if (file.hasRemoteUpdate) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "Updated",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        } else if (isDownloaded && !isDownloading) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        text = "Offline",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                if (!isSelectionMode) {
                    val isFailed = file.downloadStatus == CourseFileDownloadStatus.FAILED && !isDownloading && !isDownloaded
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!isLink && !isDownloading && (!isDownloaded || file.hasRemoteUpdate)) {
                            IconButton(
                                onClick = onDownloadClick,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = if (isFailed) Icons.Outlined.Refresh else Icons.Outlined.Download,
                                    contentDescription = when {
                                        isFailed -> "Retry download"
                                        file.hasRemoteUpdate -> "Update offline copy"
                                        else -> "Download offline"
                                    },
                                    tint = if (isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = onMoreClick,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = "More actions",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            if (isDownloading) {
                val pct = ((progress ?: 0.1f) * 100).toInt().coerceIn(1, 99)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    LinearProgressIndicator(
                        progress = { (progress ?: 0.1f).coerceIn(0.05f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "Downloading… $pct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
fun FileExtensionBadge(
    ext: String,
    category: CourseFileCategory,
    modifier: Modifier = Modifier,
) {
    val accentHex = when (category) {
        CourseFileCategory.PDF -> "#DC2626"
        CourseFileCategory.SLIDES -> "#D97706"
        CourseFileCategory.DOC -> "#2563EB"
        CourseFileCategory.CODE -> "#059669"
        CourseFileCategory.ARCHIVE -> "#7C3AED"
        CourseFileCategory.IMAGE -> "#DB2777"
        CourseFileCategory.LINK -> "#4F46E5"
        CourseFileCategory.OTHER -> null
    }
    val resolved = accentHex?.let { com.betterbgu.app.ui.theme.rememberCourseAccent(it) }
    val bg = resolved?.container ?: MaterialTheme.colorScheme.surfaceVariant
    val fg = resolved?.onContainer ?: MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        color = bg,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.defaultMinSize(minWidth = 42.dp, minHeight = 42.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            Text(
                text = ext.take(4),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseFileActionSheet(
    file: CourseFileEntity,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onSaveToDownloads: () -> Unit,
    onOpenInMoodle: () -> Unit,
    onDeleteOffline: () -> Unit,
) {
    val isLink = file.itemType == CourseFileItemType.URL
    val isOffline = file.downloadStatus == CourseFileDownloadStatus.DOWNLOADED && !file.localPath.isNullOrBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BidiText(
                text = file.moduleName.ifBlank { file.filename },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            val subtitle = buildList {
                if (file.filename.isNotBlank() && file.filename != file.moduleName) add(file.filename)
                if (file.fileSizeBytes > 0L) add(formatFileSize(file.fileSizeBytes))
                if (file.remoteModifiedAtMs > 0L) add(formatShortDate(file.remoteModifiedAtMs))
            }.joinToString(" · ")
            if (subtitle.isNotBlank()) {
                BidiText(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(4.dp))

            SheetActionItem(
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                label = if (isLink) "Open link in browser" else "Open file",
                onClick = onOpen,
            )

            if (!isLink) {
                if (!isOffline || file.hasRemoteUpdate) {
                    SheetActionItem(
                        icon = Icons.Outlined.CloudDownload,
                        label = if (file.hasRemoteUpdate) "Update offline copy" else "Download for offline access",
                        onClick = onDownload,
                    )
                }
                SheetActionItem(
                    icon = Icons.Outlined.Share,
                    label = "Share file",
                    onClick = onShare,
                )
                SheetActionItem(
                    icon = Icons.Outlined.FileDownload,
                    label = "Save copy to phone Downloads",
                    onClick = onSaveToDownloads,
                )
            }

            if (file.moduleViewUrl.isNotBlank()) {
                SheetActionItem(
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    label = "Open in Moodle",
                    onClick = onOpenInMoodle,
                )
            }

            if (!isLink && isOffline) {
                SheetActionItem(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "Delete offline copy",
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onDeleteOffline,
                )
            }
        }
    }
}

@Composable
private fun SheetActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = tint,
            )
        }
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatShortDate(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    val fmt = SimpleDateFormat("d MMM", Locale.US)
    return fmt.format(Date(epochMs))
}

fun openUrlInCustomTab(context: Context, url: String) {
    ExternalLinkOpener.openWebUrl(context, url)
}
