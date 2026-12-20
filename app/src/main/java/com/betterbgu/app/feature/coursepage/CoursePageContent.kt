package com.betterbgu.app.feature.coursepage

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.betterbgu.app.ui.theme.AppRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.network.CourseFileDownloadStatus
import com.betterbgu.app.core.network.HtmlBlock
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.feature.announcements.HtmlBlocksRenderer
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.formatLastUpdated

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoursePageContent(
    uiState: CoursePageUiState,
    onRefresh: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectFilter: (CoursePageFilter) -> Unit,
    onToggleSectionCollapsed: (String) -> Unit,
    onToggleCollapseAll: () -> Unit,
    onOpenPage: (cmId: Long) -> Unit,
    onOpenOrDownloadFile: (CourseFileEntity) -> Unit,
    onOpenFolder: (CoursePageModuleUi) -> Unit,
    onDismissFolderSheet: () -> Unit,
    onDownloadFolderAll: (List<CourseFileEntity>) -> Unit,
    onOpenAssignment: (assignId: Long) -> Unit,
    onJumpToAssignments: () -> Unit,
    onOpenQuiz: (quizId: Long) -> Unit,
    onJumpToQuizzes: () -> Unit,
    onJumpToAnnouncements: () -> Unit,
    onOpenForum: (forumId: Long) -> Unit,
    onJumpToForums: () -> Unit,
    onJumpToVideos: () -> Unit,
    onJumpToZoom: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val context = LocalContext.current
    val openExternal: (String) -> Unit = { url -> openCoursePageUrl(context, url) }

    val handleModuleTap: (CoursePageModuleUi) -> Unit = { item ->
        val entity = item.entity
        when {
            entity.modName == "page" -> onOpenPage(entity.cmId)
            entity.modName == "zoom" -> onJumpToZoom()
            entity.modName == "resource" && item.matchedFile != null -> onOpenOrDownloadFile(item.matchedFile)
            entity.modName == "folder" && item.folderFiles.isNotEmpty() -> onOpenFolder(item)
            entity.modName == "url" -> {
                val target = item.entity.destinationUrl?.takeIf { it.isNotBlank() } ?: entity.moduleViewUrl
                if (item.isVideoModule) onJumpToVideos() else openExternal(target)
            }
            item.isVideoModule -> onJumpToVideos()
            entity.modName == "assign" -> {
                val assignId = item.matchedAssignmentId
                if (assignId != null && assignId > 0L) {
                    onOpenAssignment(assignId)
                } else {
                    onJumpToAssignments()
                }
            }
            entity.modName == "quiz" -> {
                val quizId = item.matchedQuizId
                if (quizId != null && quizId > 0L) {
                    onOpenQuiz(quizId)
                } else {
                    onJumpToQuizzes()
                }
            }
            entity.modName == "forum" -> {
                when {
                    item.isNewsForum -> onJumpToAnnouncements()
                    item.matchedForumId != null && item.matchedForumId > 0L -> onOpenForum(item.matchedForumId)
                    else -> onJumpToForums()
                }
            }
            entity.moduleViewUrl.isNotBlank() -> openExternal(entity.moduleViewUrl)
        }
    }

    AppRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        if (uiState.isInitialLoading) {
            Box(modifier = Modifier.fillMaxSize())
        } else {
            ReadableWidthContainer(
                maxWidth = 860.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                if (!uiState.hasSyncedBefore && uiState.sections.isEmpty() && !uiState.isRefreshing) {
                    CoursePageEmptyState(
                        errorMessage = uiState.errorMessage,
                        onRefresh = onRefresh,
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!uiState.errorMessage.isNullOrBlank()) {
                            item(key = "course_page_error") {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = uiState.errorMessage.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = onDismissError,
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Clear,
                                                contentDescription = "Dismiss",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Search bar + Filter chips + 1-tap Collapse All / Expand All button
                        item(key = "course_page_controls") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = uiState.searchQuery,
                                    onValueChange = onSearchChange,
                                    placeholder = {
                                        Text(
                                            text = "Search sections, notes, pages, activities...",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Search, contentDescription = null)
                                    },
                                    trailingIcon = {
                                        if (uiState.searchQuery.isNotEmpty()) {
                                            IconButton(onClick = { onSearchChange("") }) {
                                                Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        CoursePageFilter.entries.forEach { mode ->
                                            FilterChip(
                                                selected = uiState.filter == mode,
                                                onClick = { onSelectFilter(mode) },
                                                label = { Text(mode.label, maxLines = 1) },
                                            )
                                        }
                                    }

                                    if (uiState.sections.isNotEmpty() && uiState.searchQuery.isBlank()) {
                                        TextButton(
                                            onClick = onToggleCollapseAll,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (uiState.allSectionsCollapsed) {
                                                    Icons.Outlined.UnfoldMore
                                                } else {
                                                    Icons.Outlined.UnfoldLess
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = if (uiState.allSectionsCollapsed) "Expand all" else "Collapse all",
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }

                                if (uiState.lastUpdatedMs > 0L) {
                                    Text(
                                        text = "Updated ${formatLastUpdated(uiState.lastUpdatedMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 2.dp),
                                    )
                                }
                            }
                        }

                        if (uiState.sections.isEmpty() && !uiState.isRefreshing) {
                            item(key = "course_page_filtered_empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 40.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.Article,
                                            contentDescription = null,
                                            modifier = Modifier.size(40.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        )
                                        Text(
                                            text = if (uiState.searchQuery.isNotBlank()) {
                                                "No matching sections or items"
                                            } else if (uiState.filter == CoursePageFilter.NOTES_AND_PAGES) {
                                                "No inline notes or text pages in this course"
                                            } else {
                                                "No visible course sections found"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        } else {
                            items(
                                items = uiState.sections,
                                key = { it.section.sectionKey },
                            ) { sectionUi ->
                                CoursePageSectionCard(
                                    sectionUi = sectionUi,
                                    onToggleSectionCollapsed = onToggleSectionCollapsed,
                                    onModuleTap = handleModuleTap,
                                    onLinkClick = openExternal,
                                )
                            }
                        }

                        item(key = "course_page_bottom_spacer") {
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                }
            }
        }
    }

    val folderSheet = uiState.activeFolderSheet
    if (folderSheet != null) {
        CoursePageFolderSheet(
            sheet = folderSheet,
            downloadingFileIds = uiState.downloadingFileIds,
            onFileClick = onOpenOrDownloadFile,
            onDownloadAll = { onDownloadFolderAll(folderSheet.files) },
            onOpenInMoodle = { openExternal(folderSheet.moduleViewUrl) },
            onDismiss = onDismissFolderSheet,
        )
    }
}

@Composable
private fun CoursePageSectionCard(
    sectionUi: CoursePageSectionUi,
    onToggleSectionCollapsed: (String) -> Unit,
    onModuleTap: (CoursePageModuleUi) -> Unit,
    onLinkClick: (String) -> Unit,
) {
    val summaryBlocks = remember(sectionUi.section.summaryHtml) {
        if (sectionUi.section.summaryHtml.isBlank()) {
            emptyList()
        } else {
            MoodleAnnouncementParsers.parseHtmlBlocks(
                html = sectionUi.section.summaryHtml,
                baseUrl = MoodleHttpClient.BASE_URL,
            )
        }
    }

    Surface(
        shape = com.betterbgu.app.ui.theme.StudyCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Section header with individual collapse/expand button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleSectionCollapsed(sectionUi.section.sectionKey) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BidiText(
                    text = sectionUi.section.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (sectionUi.visibleItemCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "${sectionUi.visibleItemCount}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Icon(
                    imageVector = if (sectionUi.isCollapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                    contentDescription = if (sectionUi.isCollapsed) "Expand section" else "Collapse section",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(
                visible = !sectionUi.isCollapsed,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (summaryBlocks.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        SelectionContainer {
                            HtmlBlocksRenderer(
                                blocks = summaryBlocks,
                                onLinkClick = onLinkClick,
                            )
                        }
                    }

                    sectionUi.entries.forEach { entry ->
                        when (entry) {
                            is CoursePageSectionEntry.ModuleEntry -> {
                                CoursePageModuleItem(
                                    item = entry.item,
                                    onTap = { onModuleTap(entry.item) },
                                    onLinkClick = onLinkClick,
                                )
                            }

                            is CoursePageSectionEntry.SubsectionEntry -> {
                                CoursePageSubsectionCard(
                                    subsectionUi = entry.subsection,
                                    onToggleCollapsed = { onToggleSectionCollapsed(entry.subsection.section.sectionKey) },
                                    onModuleTap = onModuleTap,
                                    onLinkClick = onLinkClick,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoursePageSubsectionCard(
    subsectionUi: CoursePageSubsectionUi,
    onToggleCollapsed: () -> Unit,
    onModuleTap: (CoursePageModuleUi) -> Unit,
    onLinkClick: (String) -> Unit,
) {
    val summaryBlocks = remember(subsectionUi.section.summaryHtml) {
        if (subsectionUi.section.summaryHtml.isBlank()) {
            emptyList()
        } else {
            MoodleAnnouncementParsers.parseHtmlBlocks(
                html = subsectionUi.section.summaryHtml,
                baseUrl = MoodleHttpClient.BASE_URL,
            )
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleCollapsed)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BidiText(
                    text = subsectionUi.section.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (subsectionUi.items.isNotEmpty()) {
                    Text(
                        text = "${subsectionUi.items.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (subsectionUi.isCollapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                    contentDescription = if (subsectionUi.isCollapsed) "Expand subsection" else "Collapse subsection",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            AnimatedVisibility(
                visible = !subsectionUi.isCollapsed,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (summaryBlocks.isNotEmpty()) {
                        SelectionContainer {
                            HtmlBlocksRenderer(
                                blocks = summaryBlocks,
                                onLinkClick = onLinkClick,
                            )
                        }
                    }
                    subsectionUi.items.forEach { item ->
                        CoursePageModuleItem(
                            item = item,
                            onTap = { onModuleTap(item) },
                            onLinkClick = onLinkClick,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoursePageModuleItem(
    item: CoursePageModuleUi,
    onTap: () -> Unit,
    onLinkClick: (String) -> Unit,
) {
    val entity = item.entity
    if (entity.modName == "label") {
        val blocks = remember(entity.descriptionHtml, entity.name) {
            val htmlSource = entity.descriptionHtml.ifBlank { "<p>${entity.name}</p>" }
            MoodleAnnouncementParsers.parseHtmlBlocks(
                html = htmlSource,
                baseUrl = MoodleHttpClient.BASE_URL,
            )
        }
        if (blocks.isEmpty()) return
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
                SelectionContainer {
                    HtmlBlocksRenderer(
                        blocks = blocks,
                        onLinkClick = onLinkClick,
                    )
                }
            }
        }
        return
    }

    val descBlocks = remember(entity.descriptionHtml) {
        if (entity.descriptionHtml.isBlank()) {
            emptyList()
        } else {
            MoodleAnnouncementParsers.parseHtmlBlocks(
                html = entity.descriptionHtml,
                baseUrl = MoodleHttpClient.BASE_URL,
            )
        }
    }

    val visual = moduleVisualStyle(item)
    val badgeText = when {
        item.matchedFile?.downloadStatus == CourseFileDownloadStatus.DOWNLOADED -> "Offline"
        entity.modName == "folder" && item.folderFiles.isNotEmpty() -> "${item.folderFiles.size} files"
        entity.modName == "page" && !entity.pageContentHtml.isNullOrBlank() -> "Offline"
        entity.modName == "page" -> "Page"
        entity.modName == "url" && !item.isVideoModule -> "Link"
        entity.modName == "quiz" -> "Quiz"
        entity.modName == "zoom" -> "Zoom"
        else -> null
    }

    Surface(
        onClick = onTap,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(visual.containerColor),
                    contentAlignment = Alignment.Center,
                ) {
                    if (item.isDownloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = visual.iconColor,
                        )
                    } else {
                        Icon(
                            imageVector = visual.icon,
                            contentDescription = null,
                            tint = visual.iconColor,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    BidiText(
                        text = entity.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = visual.typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (badgeText != null) {
                    val isOffline = badgeText == "Offline"
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isOffline) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (isOffline) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp),
                        )
                    }
                }

                Icon(
                    imageVector = if (visual.opensExternally) {
                        Icons.AutoMirrored.Outlined.OpenInNew
                    } else {
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
            }

            if (descBlocks.isNotEmpty()) {
                val hasTableBlock = descBlocks.any { it is HtmlBlock.Table }
                Box(modifier = Modifier.padding(start = if (hasTableBlock) 0.dp else 42.dp)) {
                    SelectionContainer {
                        HtmlBlocksRenderer(
                            blocks = descBlocks,
                            onLinkClick = onLinkClick,
                        )
                    }
                }
            }
        }
    }
}

private data class ModuleVisualStyle(
    val icon: ImageVector,
    val typeLabel: String,
    val containerColor: Color,
    val iconColor: Color,
    val opensExternally: Boolean,
)

@Composable
private fun moduleVisualStyle(item: CoursePageModuleUi): ModuleVisualStyle {
    val scheme = MaterialTheme.colorScheme
    return when {
        item.isVideoModule -> ModuleVisualStyle(
            icon = Icons.Outlined.VideoLibrary,
            typeLabel = "Video",
            containerColor = scheme.primaryContainer,
            iconColor = scheme.onPrimaryContainer,
            opensExternally = false,
        )
        item.entity.modName == "page" -> ModuleVisualStyle(
            icon = Icons.AutoMirrored.Outlined.Article,
            typeLabel = "Course Page",
            containerColor = scheme.tertiaryContainer,
            iconColor = scheme.onTertiaryContainer,
            opensExternally = false,
        )
        item.entity.modName == "book" -> ModuleVisualStyle(
            icon = Icons.AutoMirrored.Outlined.MenuBook,
            typeLabel = "Book",
            containerColor = scheme.tertiaryContainer,
            iconColor = scheme.onTertiaryContainer,
            opensExternally = true,
        )
        item.entity.modName == "resource" -> ModuleVisualStyle(
            icon = Icons.Outlined.Description,
            typeLabel = "File",
            containerColor = scheme.secondaryContainer,
            iconColor = scheme.onSecondaryContainer,
            opensExternally = item.matchedFile == null,
        )
        item.entity.modName == "folder" -> ModuleVisualStyle(
            icon = Icons.Outlined.Folder,
            typeLabel = "Folder",
            containerColor = scheme.secondaryContainer,
            iconColor = scheme.onSecondaryContainer,
            opensExternally = item.folderFiles.isEmpty(),
        )
        item.entity.modName == "url" -> ModuleVisualStyle(
            icon = Icons.Outlined.Link,
            typeLabel = "External Link",
            containerColor = scheme.surfaceContainerHighest,
            iconColor = scheme.primary,
            opensExternally = true,
        )
        item.entity.modName == "assign" -> ModuleVisualStyle(
            icon = Icons.AutoMirrored.Outlined.Assignment,
            typeLabel = "Assignment",
            containerColor = scheme.primaryContainer,
            iconColor = scheme.onPrimaryContainer,
            opensExternally = false,
        )
        item.entity.modName == "forum" && item.isNewsForum -> ModuleVisualStyle(
            icon = Icons.Outlined.Campaign,
            typeLabel = "Announcements",
            containerColor = scheme.primaryContainer,
            iconColor = scheme.onPrimaryContainer,
            opensExternally = false,
        )
        item.entity.modName == "forum" -> ModuleVisualStyle(
            icon = Icons.Outlined.Forum,
            typeLabel = "Forum",
            containerColor = scheme.secondaryContainer,
            iconColor = scheme.onSecondaryContainer,
            opensExternally = false,
        )
        item.entity.modName == "quiz" -> ModuleVisualStyle(
            icon = Icons.Outlined.Quiz,
            typeLabel = "Quiz",
            containerColor = scheme.tertiaryContainer,
            iconColor = scheme.onTertiaryContainer,
            opensExternally = false,
        )
        item.entity.modName == "zoom" -> ModuleVisualStyle(
            icon = Icons.Outlined.Videocam,
            typeLabel = "Zoom Meetings",
            containerColor = scheme.primaryContainer,
            iconColor = scheme.onPrimaryContainer,
            opensExternally = false,
        )
        else -> ModuleVisualStyle(
            icon = Icons.Outlined.Extension,
            typeLabel = item.entity.modName.replaceFirstChar { it.uppercaseChar() },
            containerColor = scheme.surfaceContainerHighest,
            iconColor = scheme.onSurfaceVariant,
            opensExternally = true,
        )
    }
}

@Composable
private fun CoursePageEmptyState(
    errorMessage: String?,
    onRefresh: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Article,
                contentDescription = null,
                modifier = Modifier.size(52.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "Load Course Page",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = errorMessage ?: "Sync sections, syllabus notes, links, and Moodle activities for this course.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Sync Course Page")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CoursePageFolderSheet(
    sheet: CoursePageFolderSheetUi,
    downloadingFileIds: Set<String>,
    onFileClick: (CourseFileEntity) -> Unit,
    onDownloadAll: () -> Unit,
    onOpenInMoodle: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                BidiText(
                    text = sheet.folderName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onDownloadAll) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save all offline")
                }
                if (sheet.moduleViewUrl.isNotBlank()) {
                    OutlinedButton(onClick = onOpenInMoodle) {
                        Icon(
                            Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Moodle")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((sheet.files.size.coerceAtMost(6) * 62).dp.coerceAtLeast(100.dp)),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(sheet.files, key = { it.id }) { file ->
                    val isBusy = file.id in downloadingFileIds ||
                        file.downloadStatus == CourseFileDownloadStatus.DOWNLOADING
                    val isOffline = file.downloadStatus == CourseFileDownloadStatus.DOWNLOADED &&
                        !file.localPath.isNullOrBlank()
                    Surface(
                        onClick = { onFileClick(file) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (isOffline) Icons.Outlined.DownloadDone else Icons.Outlined.Description,
                                contentDescription = null,
                                tint = if (isOffline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            BidiText(
                                text = file.filename,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun openCoursePageUrl(context: Context, url: String) {
    val clean = url.trim()
    if (clean.isBlank()) return
    val uri = Uri.parse(clean)
    val isWeb = clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)
    if (isWeb) {
        runCatching {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri)
        }.onFailure {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    } else {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
