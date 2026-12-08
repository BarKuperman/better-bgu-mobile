package com.betterbgu.app.feature.videos

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.database.LectureEntity
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.feature.coursehub.CourseSection
import com.betterbgu.app.feature.coursehub.CourseSidebar
import com.betterbgu.app.feature.courses.CourseAccentPickerDialog
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import com.betterbgu.app.ui.theme.AnimatedDetailPane
import com.betterbgu.app.ui.theme.AppMotion
import com.betterbgu.app.ui.theme.AppSnackbarEffect
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.DetailEmptyPlaceholder
import com.betterbgu.app.ui.theme.ListDetailPane
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import com.betterbgu.app.ui.theme.ReadableWidthContainer

/**
 * Dedicated full-height Course Section host for all 6 course sections
 * (Videos, Files, Assignments, Grades, Announcements, Forums).
 *
 * On Compact/Medium screens: renders a 1-tap TopAppBar section switcher.
 * On Expanded tablets (>= 840dp): renders the persistent collapsible `CourseSidebar` on the left,
 * adaptive multi-column lecture grids, and 2-pane Master–Detail for Assignments, Announcements,
 * and single-forum discussions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseVideosScreen(
    courseId: Long,
    section: CourseSection,
    hubViewModel: com.betterbgu.app.feature.coursehub.CourseHubViewModel,
    viewModel: CourseVideosViewModel,
    filesViewModel: com.betterbgu.app.feature.files.CourseFilesViewModel,
    assignmentsViewModel: com.betterbgu.app.feature.assignments.CourseAssignmentsViewModel,
    gradesViewModel: com.betterbgu.app.feature.grades.CourseGradesViewModel,
    announcementsViewModel: com.betterbgu.app.feature.announcements.AnnouncementsViewModel,
    forumsViewModel: com.betterbgu.app.feature.forums.CourseForumsViewModel,
    onNavigateBack: () -> Unit,
    onOpenCourseHub: () -> Unit,
    onPlayLecture: (lecture: LectureEntity, courseName: String) -> Unit,
    onOpenAssignment: (Long) -> Unit,
    onOpenAnnouncement: (Long) -> Unit,
    onOpenForum: (Long) -> Unit,
    onOpenForumDiscussion: (Long) -> Unit,
    assignmentDetailPane: (@Composable (Long) -> Unit)? = null,
    announcementDetailPane: (@Composable (Long) -> Unit)? = null,
    forumDiscussionDetailPane: (@Composable (Long) -> Unit)? = null,
) {
    val hubState by hubViewModel.uiState.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val filesState by filesViewModel.uiState.collectAsStateWithLifecycle()
    val assignmentsState by assignmentsViewModel.uiState.collectAsStateWithLifecycle()
    val gradesState by gradesViewModel.uiState.collectAsStateWithLifecycle()
    val announcementsState by announcementsViewModel.uiState.collectAsStateWithLifecycle()
    val forumsState by forumsViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val layoutInfo = LocalWindowLayoutInfo.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showSectionSwitcher by remember { mutableStateOf(false) }
    var showAccentPicker by remember { mutableStateOf(false) }

    val useWorkspace = layoutInfo.useCourseWorkspace
    val useTwoPane = layoutInfo.useTwoPane

    // Switch course sections in-place so the persistent CourseSidebar stays rock-solid
    // without triggering NavHost push/slide transitions or recreating section ViewModels.
    var activeSection by rememberSaveable(courseId, section) { mutableStateOf(section) }
    val selectSectionInPlace: (CourseSection) -> Unit = { target ->
        activeSection = target
    }

    var selectedAssignId by rememberSaveable(courseId) { mutableStateOf<Long?>(null) }
    var selectedAnnouncementId by rememberSaveable(courseId) { mutableStateOf<Long?>(null) }
    var selectedForumDiscussionId by rememberSaveable(courseId) { mutableStateOf<Long?>(null) }

    val isTwoPaneSection = when (activeSection) {
        CourseSection.ASSIGNMENTS -> assignmentDetailPane != null
        CourseSection.ANNOUNCEMENTS -> announcementDetailPane != null
        CourseSection.FORUMS -> forumsState.singleForum != null && forumDiscussionDetailPane != null
        else -> false
    }
    var manualSidebarCollapsed by rememberSaveable(courseId, activeSection.routeKey) { mutableStateOf<Boolean?>(null) }
    val autoCollapsed = AdaptiveLayoutRules.shouldAutoCollapseCourseSidebar(
        widthDp = layoutInfo.widthDp,
        isTwoPaneSection = isTwoPaneSection,
    )
    val isSidebarCollapsed = manualSidebarCollapsed ?: autoCollapsed
    val workspaceWidthDp = (layoutInfo.widthDp - if (useWorkspace) (if (isSidebarCollapsed) 72 else 260) else 0)
        .coerceAtLeast(360)

    LaunchedEffect(courseId, activeSection) {
        if (activeSection != CourseSection.VIDEOS && uiState.isSelectionMode) {
            viewModel.clearSelection()
        }
        if (activeSection != CourseSection.FILES && filesState.isSelectionMode) {
            filesViewModel.clearSelection()
        }
        when (activeSection) {
            CourseSection.VIDEOS -> viewModel.refreshIfStale()
            CourseSection.FILES -> filesViewModel.refreshIfStale()
            CourseSection.ASSIGNMENTS -> assignmentsViewModel.refreshIfStale()
            CourseSection.GRADES -> gradesViewModel.refreshIfStale()
            CourseSection.ANNOUNCEMENTS -> announcementsViewModel.refreshIfStale()
            CourseSection.FORUMS -> forumsViewModel.refreshIfStale()
        }
    }

    AppSnackbarEffect(hubState.snackbarMessage, hubViewModel::consumeSnackbar, snackbarHostState)
    AppSnackbarEffect(uiState.snackbarMessage, viewModel::consumeSnackbar, snackbarHostState)
    AppSnackbarEffect(filesState.snackbarMessage, filesViewModel::consumeSnackbar, snackbarHostState)
    AppSnackbarEffect(assignmentsState.snackbarEvent, assignmentsViewModel::consumeSnackbar, snackbarHostState)
    AppSnackbarEffect(gradesState.snackbarMessage, gradesViewModel::consumeSnackbar, snackbarHostState)
    AppSnackbarEffect(announcementsState.snackbarMessage, announcementsViewModel::consumeSnackbar, snackbarHostState)
    AppSnackbarEffect(forumsState.snackbarMessage, forumsViewModel::consumeSnackbar, snackbarHostState)

    val courseName = hubState.course?.fullname
        ?: uiState.course?.fullname
        ?: if (uiState.isInitialLoading) "" else "Course"
    val moodleCourseUrl = uiState.course?.viewUrl?.takeIf { it.isNotBlank() }
        ?: hubState.course?.viewUrl?.takeIf { it.isNotBlank() }
        ?: "${MoodleHttpClient.BASE_URL}/course/view.php?id=$courseId"
    val openInMoodleUrl = when (activeSection) {
        CourseSection.GRADES ->
            "${MoodleHttpClient.BASE_URL}/grade/report/user/index.php?id=$courseId"
        else -> moodleCourseUrl
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
    Row(modifier = Modifier.fillMaxSize()) {
        if (useWorkspace) {
            CourseSidebar(
                hubState = hubState,
                activeSection = activeSection,
                isCollapsed = isSidebarCollapsed,
                onToggleCollapsed = { manualSidebarCollapsed = !isSidebarCollapsed },
                onNavigateBack = onNavigateBack,
                onSelectSection = selectSectionInPlace,
                onOpenNextDueAssignment = { assignId ->
                    selectedAssignId = assignId
                    if (activeSection != CourseSection.ASSIGNMENTS) {
                        selectSectionInPlace(CourseSection.ASSIGNMENTS)
                    }
                },
                onOpenAccentPicker = { showAccentPicker = true },
                onRefreshAll = hubViewModel::refreshEverything,
                onOpenInMoodle = { openInMoodleCustomTab(context, openInMoodleUrl) },
            )
            VerticalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            )
        }

        Scaffold(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            snackbarHost = { AppSnackbarHost(snackbarHostState) },
            topBar = {
                if (activeSection == CourseSection.VIDEOS && uiState.isSelectionMode) {
                    TopAppBar(
                        title = { Text("${uiState.selectedLectureIds.size} selected") },
                        navigationIcon = {
                            IconButton(onClick = viewModel::clearSelection) {
                                Icon(Icons.Outlined.Close, contentDescription = "Cancel selection")
                            }
                        },
                        actions = {
                            TextButton(onClick = viewModel::selectAllUnwatched) {
                                Text("Unwatched")
                            }
                        },
                    )
                } else if (activeSection == CourseSection.FILES && filesState.isSelectionMode) {
                    TopAppBar(
                        title = { Text("${filesState.selectedIds.size} selected") },
                        navigationIcon = {
                            IconButton(onClick = filesViewModel::clearSelection) {
                                Icon(Icons.Outlined.Close, contentDescription = "Cancel selection")
                            }
                        },
                        actions = {
                            TextButton(onClick = filesViewModel::selectAllDownloadable) {
                                Text("Select all")
                            }
                            if (filesState.selectedIds.isNotEmpty()) {
                                TextButton(onClick = filesViewModel::removeSelectedOfflineCopies) {
                                    Text("Remove")
                                }
                            }
                        },
                    )
                } else {
                    TopAppBar(
                        title = {
                            if (useWorkspace) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = activeSection.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Text(
                                        text = activeSection.label,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            } else {
                                com.betterbgu.app.feature.coursehub.CourseSectionTopBarTitle(
                                    courseName = courseName,
                                    activeSection = activeSection,
                                    onOpenSwitcher = { showSectionSwitcher = true },
                                )
                            }
                        },
                        navigationIcon = {
                            if (!useWorkspace) {
                                IconButton(onClick = onNavigateBack) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                                }
                            }
                        },
                        actions = {
                            when (activeSection) {
                                CourseSection.VIDEOS -> {
                                    IconButton(onClick = { viewModel.selectAllUnwatched() }) {
                                        Icon(Icons.Outlined.SelectAll, contentDescription = "Select all unwatched")
                                    }
                                    if (useWorkspace) {
                                        IconButton(onClick = viewModel::refresh) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh lectures")
                                        }
                                    }
                                }
                                CourseSection.FILES -> {
                                    IconButton(onClick = filesViewModel::refresh) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh course files")
                                    }
                                    if (filesState.downloadableCount > 0) {
                                        IconButton(onClick = { filesViewModel.enterSelectionMode() }) {
                                            Icon(Icons.Outlined.SelectAll, contentDescription = "Select files")
                                        }
                                    }
                                }
                                CourseSection.ASSIGNMENTS -> {
                                    IconButton(onClick = assignmentsViewModel::refresh) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh assignments")
                                    }
                                }
                                CourseSection.GRADES -> {
                                    IconButton(onClick = gradesViewModel::refresh) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh grades")
                                    }
                                }
                                CourseSection.ANNOUNCEMENTS -> {
                                    IconButton(onClick = announcementsViewModel::refresh) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh announcements")
                                    }
                                }
                                CourseSection.FORUMS -> {
                                    IconButton(onClick = forumsViewModel::refresh) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh course forums")
                                    }
                                }
                            }
                            if (!useWorkspace) {
                                IconButton(onClick = { openInMoodleCustomTab(context, openInMoodleUrl) }) {
                                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                                }
                            }
                        },
                    )
                }
            },
            floatingActionButton = {
                if (activeSection == CourseSection.VIDEOS &&
                    uiState.isSelectionMode &&
                    uiState.selectedLectureIds.isNotEmpty()
                ) {
                    ExtendedFloatingActionButton(
                        onClick = viewModel::requestDownloadSelected,
                        icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                        text = { Text("Download (${uiState.selectedLectureIds.size})") },
                    )
                } else if (activeSection == CourseSection.FILES &&
                    filesState.isSelectionMode &&
                    filesState.selectedIds.isNotEmpty()
                ) {
                    ExtendedFloatingActionButton(
                        onClick = filesViewModel::requestDownloadSelected,
                        icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                        text = { Text("Download (${filesState.selectedIds.size})") },
                    )
                }
            },
        ) { innerPadding ->
            Crossfade(
                targetState = activeSection,
                animationSpec = tween(AppMotion.STANDARD_FADE_MS),
                label = "course_section_crossfade",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) { currentSection ->
                when (currentSection) {
                    CourseSection.FILES -> {
                        com.betterbgu.app.feature.files.CourseFilesTabContent(
                            uiState = filesState,
                            onRefresh = filesViewModel::refresh,
                            onSearchChange = filesViewModel::onSearchQueryChange,
                            onFilterChange = filesViewModel::onFilterChange,
                            onToggleSection = filesViewModel::toggleSectionCollapsed,
                            onToggleCollapseAllSections = filesViewModel::toggleCollapseAllSections,
                            onToggleFolder = filesViewModel::toggleFolderExpanded,
                            onFileClick = { file -> filesViewModel.onFilePrimaryClick(context, file) },
                            onFileLongClick = { file -> filesViewModel.enterSelectionMode(file.id) },
                            onDownloadSingle = filesViewModel::downloadSingleFile,
                            onDownloadFolder = filesViewModel::requestDownloadFolder,
                            onDownloadSection = filesViewModel::requestDownloadSection,
                            onDownloadAll = filesViewModel::requestDownloadAllCourseFiles,
                            onOpenSheet = filesViewModel::openFileSheet,
                            onDismissSheet = filesViewModel::dismissFileSheet,
                            onShareFile = { file -> filesViewModel.shareFile(context, file) },
                            onSaveToDownloads = filesViewModel::saveFileToPublicDownloads,
                            onDeleteOfflineCopy = filesViewModel::deleteOfflineCopy,
                            onConfirmMeteredBatch = filesViewModel::confirmMeteredBatchDownload,
                            onDismissMeteredBatch = filesViewModel::dismissMeteredBatchPrompt,
                            onDismissError = filesViewModel::dismissError,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    CourseSection.ASSIGNMENTS -> {
                        if (useTwoPane && assignmentDetailPane != null) {
                            val listWidth = AdaptiveLayoutRules.listPaneWidthDp(workspaceWidthDp).dp
                            ListDetailPane(
                                listWidth = listWidth,
                                modifier = Modifier.fillMaxSize(),
                                listPane = {
                                    com.betterbgu.app.feature.assignments.CourseAssignmentsContent(
                                        viewModel = assignmentsViewModel,
                                        onOpenAssignment = { assignId -> selectedAssignId = assignId },
                                        selectedAssignId = selectedAssignId,
                                    )
                                },
                                detailPane = {
                                    AnimatedDetailPane(targetKey = selectedAssignId) { activeId ->
                                        if (activeId != null) {
                                            assignmentDetailPane(activeId)
                                        } else {
                                            DetailEmptyPlaceholder(
                                                icon = Icons.AutoMirrored.Outlined.Assignment,
                                                title = "Select an assignment",
                                                subtitle = "Choose an assignment from the list to view instructions, files, grade, and submission status.",
                                            )
                                        }
                                    }
                                },
                            )
                        } else {
                            com.betterbgu.app.feature.assignments.CourseAssignmentsContent(
                                viewModel = assignmentsViewModel,
                                onOpenAssignment = onOpenAssignment,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    CourseSection.GRADES -> {
                        com.betterbgu.app.feature.grades.CourseGradesContent(
                            viewModel = gradesViewModel,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    CourseSection.ANNOUNCEMENTS -> {
                        if (useTwoPane && announcementDetailPane != null) {
                            val listWidth = AdaptiveLayoutRules.listPaneWidthDp(workspaceWidthDp).dp
                            ListDetailPane(
                                listWidth = listWidth,
                                modifier = Modifier.fillMaxSize(),
                                listPane = {
                                    com.betterbgu.app.feature.announcements.AnnouncementsTabContent(
                                        uiState = announcementsState,
                                        onRefresh = announcementsViewModel::refresh,
                                        onSearchChange = announcementsViewModel::onSearchQueryChange,
                                        onToggleUnreadOnly = announcementsViewModel::toggleUnreadOnly,
                                        onMarkAllRead = announcementsViewModel::markAllRead,
                                        onOpenAnnouncement = { discId -> selectedAnnouncementId = discId },
                                        onDismissError = announcementsViewModel::dismissError,
                                        selectedDiscussionId = selectedAnnouncementId,
                                    )
                                },
                                detailPane = {
                                    AnimatedDetailPane(targetKey = selectedAnnouncementId) { activeId ->
                                        if (activeId != null) {
                                            announcementDetailPane(activeId)
                                        } else {
                                            DetailEmptyPlaceholder(
                                                icon = Icons.Outlined.Campaign,
                                                title = "Select an announcement",
                                                subtitle = "Choose an announcement from the list to read its full message and attachments.",
                                            )
                                        }
                                    }
                                },
                            )
                        } else {
                            com.betterbgu.app.feature.announcements.AnnouncementsTabContent(
                                uiState = announcementsState,
                                onRefresh = announcementsViewModel::refresh,
                                onSearchChange = announcementsViewModel::onSearchQueryChange,
                                onToggleUnreadOnly = announcementsViewModel::toggleUnreadOnly,
                                onMarkAllRead = announcementsViewModel::markAllRead,
                                onOpenAnnouncement = onOpenAnnouncement,
                                onDismissError = announcementsViewModel::dismissError,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    CourseSection.FORUMS -> {
                        if (useTwoPane && forumsState.singleForum != null && forumDiscussionDetailPane != null) {
                            val listWidth = AdaptiveLayoutRules.listPaneWidthDp(workspaceWidthDp).dp
                            ListDetailPane(
                                listWidth = listWidth,
                                modifier = Modifier.fillMaxSize(),
                                listPane = {
                                    com.betterbgu.app.feature.forums.CourseForumsTabContent(
                                        uiState = forumsState,
                                        onRefresh = forumsViewModel::refresh,
                                        onSearchChange = forumsViewModel::onSearchQueryChange,
                                        onOpenForum = onOpenForum,
                                        onOpenDiscussion = { discId -> selectedForumDiscussionId = discId },
                                        onLoadMoreSingleForum = forumsViewModel::loadMoreSingleForum,
                                        onOpenNotifySheet = forumsViewModel::openNotifySheet,
                                        onDismissNotifySheet = forumsViewModel::dismissNotifySheet,
                                        onSetNotifyMode = forumsViewModel::setForumNotifyMode,
                                        onDismissError = forumsViewModel::dismissError,
                                        selectedDiscussionId = selectedForumDiscussionId,
                                    )
                                },
                                detailPane = {
                                    AnimatedDetailPane(targetKey = selectedForumDiscussionId) { activeId ->
                                        if (activeId != null) {
                                            forumDiscussionDetailPane(activeId)
                                        } else {
                                            DetailEmptyPlaceholder(
                                                icon = Icons.Outlined.Forum,
                                                title = "Select a discussion",
                                                subtitle = "Choose a thread from the list to read posts and replies.",
                                            )
                                        }
                                    }
                                },
                            )
                        } else {
                            ReadableWidthContainer(
                                maxWidth = 760.dp,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                com.betterbgu.app.feature.forums.CourseForumsTabContent(
                                    uiState = forumsState,
                                    onRefresh = forumsViewModel::refresh,
                                    onSearchChange = forumsViewModel::onSearchQueryChange,
                                    onOpenForum = onOpenForum,
                                    onOpenDiscussion = onOpenForumDiscussion,
                                    onLoadMoreSingleForum = forumsViewModel::loadMoreSingleForum,
                                    onOpenNotifySheet = forumsViewModel::openNotifySheet,
                                    onDismissNotifySheet = forumsViewModel::dismissNotifySheet,
                                    onSetNotifyMode = forumsViewModel::setForumNotifyMode,
                                    onDismissError = forumsViewModel::dismissError,
                                )
                            }
                        }
                    }

                    CourseSection.VIDEOS -> {
                        val videoColumns = AdaptiveLayoutRules.videoGridColumns(workspaceWidthDp)

                        PullToRefreshBox(
                            isRefreshing = uiState.isRefreshing,
                            onRefresh = viewModel::refresh,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(videoColumns),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 12.dp,
                                    bottom = 88.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (!uiState.errorMessage.isNullOrBlank()) {
                                    item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = uiState.errorMessage.orEmpty(),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                IconButton(
                                                    onClick = viewModel::dismissError,
                                                    modifier = Modifier.size(28.dp),
                                                ) {
                                                    Icon(Icons.Outlined.Clear, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }

                                item(key = "search_filters", span = { GridItemSpan(maxLineSpan) }) {
                                    CourseVideosFilterBar(
                                        uiState = uiState,
                                        onSearchChange = viewModel::onSearchQueryChange,
                                        onToggleWatchlistOnly = viewModel::toggleWatchlistOnly,
                                        onToggleUnwatched = viewModel::toggleUnwatchedOnly,
                                        onToggleDownloaded = viewModel::toggleDownloadedOnly,
                                        onSelectGroup = viewModel::selectGroup,
                                        onSelectLecturer = viewModel::selectLecturer,
                                        onToggleSort = viewModel::toggleSortOrder,
                                    )
                                }

                                if (!uiState.isInitialLoading && uiState.lectures.isEmpty() && !uiState.isRefreshing) {
                                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 48.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.VideoLibrary,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(44.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Text(
                                                    text = "No lecture videos found",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Text(
                                                    text = "Try clearing filters, pull to refresh, or open the course in Moodle.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    items(
                                        items = uiState.lectures,
                                        key = { it.lecture.id },
                                    ) { row ->
                                        LectureVideoCard(
                                            row = row,
                                            isSelectionMode = uiState.isSelectionMode,
                                            isSelected = row.lecture.id in uiState.selectedLectureIds,
                                            onClick = {
                                                if (uiState.isSelectionMode) {
                                                    viewModel.toggleSelection(row.lecture.id)
                                                } else {
                                                    onPlayLecture(row.lecture, courseName)
                                                }
                                            },
                                            onLongClick = { viewModel.enterSelectionMode(row.lecture.id) },
                                            onDownloadClick = { viewModel.requestDownloadSingle(row.lecture) },
                                            onToggleWatched = { viewModel.toggleWatched(row) },
                                            onToggleWatchlist = { viewModel.toggleWatchlist(row) },
                                            onExportClick = {
                                                row.completedPrimary?.let { viewModel.exportCompletedDownload(it) }
                                            },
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

    uiState.pendingPrompt?.let { prompt ->
        StreamPickerSheet(
            prompt = prompt,
            onSelectStreamChoice = viewModel::onStreamChoiceSelected,
            onMeteredDataDecision = viewModel::onMeteredDataDecision,
            onDismiss = viewModel::dismissPrompt,
        )
    }

    if (showSectionSwitcher) {
        com.betterbgu.app.feature.coursehub.CourseSectionSwitcherSheet(
            courseName = courseName,
            activeSection = activeSection,
            tiles = hubState.tiles,
            onSelectSection = { target ->
                showSectionSwitcher = false
                selectSectionInPlace(target)
            },
            onOpenCourseHub = onOpenCourseHub,
            onDismiss = { showSectionSwitcher = false },
        )
    }

    if (showAccentPicker) {
        CourseAccentPickerDialog(
            courseName = courseName,
            initialHex = hubState.course?.accentColorHex,
            onSave = { hex ->
                showAccentPicker = false
                hubViewModel.setAccentColor(hex)
            },
            onDismiss = { showAccentPicker = false },
        )
    }
}

@Composable
private fun CourseVideosFilterBar(
    uiState: CourseVideosUiState,
    onSearchChange: (String) -> Unit,
    onToggleWatchlistOnly: () -> Unit,
    onToggleUnwatched: () -> Unit,
    onToggleDownloaded: () -> Unit,
    onSelectGroup: (String?) -> Unit,
    onSelectLecturer: (String?) -> Unit,
    onToggleSort: () -> Unit,
) {
    var groupMenuExpanded by remember { mutableStateOf(false) }
    var lecturerMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchChange,
            placeholder = {
                Text(
                    text = "Search lectures...",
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
            FilterChip(
                selected = true,
                onClick = onToggleSort,
                leadingIcon = { Icon(Icons.Outlined.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = {
                    Text(if (uiState.sortOrder == LectureSortOrder.NEWEST_FIRST) "Newest" else "Oldest")
                },
            )
            FilterChip(
                selected = uiState.watchlistOnly,
                onClick = onToggleWatchlistOnly,
                label = { Text("Watchlist") },
            )
            FilterChip(
                selected = uiState.unwatchedOnly,
                onClick = onToggleUnwatched,
                label = { Text("Unwatched") },
            )
            FilterChip(
                selected = uiState.downloadedOnly,
                onClick = onToggleDownloaded,
                label = { Text("Downloaded") },
            )
            if (uiState.availableGroups.isNotEmpty()) {
                Box {
                    FilterChip(
                        selected = uiState.selectedGroup != null,
                        onClick = { groupMenuExpanded = true },
                        label = { Text(uiState.selectedGroup ?: "Group") },
                    )
                    DropdownMenu(
                        expanded = groupMenuExpanded,
                        onDismissRequest = { groupMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("All Groups") },
                            onClick = {
                                onSelectGroup(null)
                                groupMenuExpanded = false
                            },
                        )
                        uiState.availableGroups.forEach { group ->
                            DropdownMenuItem(
                                text = { BidiText(group) },
                                onClick = {
                                    onSelectGroup(group)
                                    groupMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }
            if (uiState.availableLecturers.isNotEmpty()) {
                Box {
                    FilterChip(
                        selected = uiState.selectedLecturer != null,
                        onClick = { lecturerMenuExpanded = true },
                        label = { Text(uiState.selectedLecturer ?: "Lecturer") },
                    )
                    DropdownMenu(
                        expanded = lecturerMenuExpanded,
                        onDismissRequest = { lecturerMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("All Lecturers") },
                            onClick = {
                                onSelectLecturer(null)
                                lecturerMenuExpanded = false
                            },
                        )
                        uiState.availableLecturers.forEach { lecturer ->
                            DropdownMenuItem(
                                text = { BidiText(lecturer) },
                                onClick = {
                                    onSelectLecturer(lecturer)
                                    lecturerMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LectureVideoCard(
    row: LectureRowItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onToggleWatched: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onExportClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val progress = row.progress
    val watchFraction = if (progress != null && progress.durationMs > 0L) {
        (progress.positionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                    contentDescription = if (isSelected) "Selected" else "Not selected",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Thumbnail with duration, dual badge, and progress bar
            val thumbContext = LocalContext.current
            Box(
                modifier = Modifier
                    .width(124.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Icon(
                    imageVector = Icons.Outlined.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.Center),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val thumbUrl = row.lecture.thumbnailUrl
                if (!thumbUrl.isNullOrBlank()) {
                    val thumbKey = "lecture_thumb_${row.lecture.id}"
                    val request = remember(thumbUrl, thumbKey) {
                        coil3.request.ImageRequest.Builder(thumbContext)
                            .data(thumbUrl)
                            .diskCacheKey(thumbKey)
                            .memoryCacheKey(thumbKey)
                            .diskCachePolicy(coil3.request.CachePolicy.ENABLED)
                            .memoryCachePolicy(coil3.request.CachePolicy.ENABLED)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (row.lecture.isDualStream) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Cameraswitch,
                                contentDescription = "Dual camera",
                                tint = Color.White,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = "DUAL",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }

                if (row.lecture.durationText.isNotBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp),
                    ) {
                        Text(
                            text = row.lecture.durationText,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }

                if (watchFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { if (row.isWatched) 1f else watchFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .align(Alignment.BottomCenter),
                    )
                }
            }

            // Metadata column
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BidiText(
                    text = row.lecture.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                val metaParts = listOf(row.lecture.lecturer, row.lecture.groupName)
                    .filter { it.isNotBlank() }
                if (metaParts.isNotEmpty()) {
                    BidiText(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (row.lecture.createdDateText.isNotBlank()) {
                        Text(
                            text = row.lecture.createdDateText.substringBefore(" "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (row.isWatched) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Watched",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    if (row.isDownloaded) {
                        Icon(
                            imageVector = Icons.Outlined.DownloadDone,
                            contentDescription = "Downloaded",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                row.activeDownload?.let { active ->
                    val statusLabel = when (active.status) {
                        DownloadStatus.PAUSED -> "Paused"
                        DownloadStatus.QUEUED -> "Queued"
                        else -> "${(active.progressFraction * 100).toInt()}%"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { active.progressFraction },
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (!isSelectionMode) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = onToggleWatchlist,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = if (row.isInWatchlist) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (row.isInWatchlist) "Remove from watchlist" else "Add to watchlist",
                            tint = if (row.isInWatchlist) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "Lecture actions", modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (row.isInWatchlist) "Remove from Watchlist" else "Add to Watchlist") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (row.isInWatchlist) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onToggleWatchlist()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (row.isWatched) "Mark unwatched" else "Mark watched") },
                                leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onToggleWatched()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (row.isDownloaded) "Download again / other stream" else "Download offline") },
                                leadingIcon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onDownloadClick()
                                },
                            )
                            if (row.completedPrimary != null) {
                                DropdownMenuItem(
                                    text = { Text("Export MP4 to Movies") },
                                    leadingIcon = { Icon(Icons.Outlined.FileUpload, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onExportClick()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun openInMoodleCustomTab(context: Context, url: String) {
    val uri = Uri.parse(url)
    runCatching {
        CustomTabsIntent.Builder()
            .setShowTitle(true)
            .build()
            .launchUrl(context, uri)
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        }
    }
}
