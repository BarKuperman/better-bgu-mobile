package com.betterbgu.app.feature.videos

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.FileUpload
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.betterbgu.app.ui.theme.AppSnackbarHost
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.showReplacingSnackbar

/**
 * Dedicated full-height Course Section host for all 6 course sections
 * (Videos, Files, Assignments, Grades, Announcements, Forums) with a 1-tap TopAppBar section switcher.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseVideosScreen(
    courseId: Long,
    section: com.betterbgu.app.feature.coursehub.CourseSection,
    hubViewModel: com.betterbgu.app.feature.coursehub.CourseHubViewModel,
    viewModel: CourseVideosViewModel,
    filesViewModel: com.betterbgu.app.feature.files.CourseFilesViewModel,
    assignmentsViewModel: com.betterbgu.app.feature.assignments.CourseAssignmentsViewModel,
    gradesViewModel: com.betterbgu.app.feature.grades.CourseGradesViewModel,
    announcementsViewModel: com.betterbgu.app.feature.announcements.AnnouncementsViewModel,
    forumsViewModel: com.betterbgu.app.feature.forums.CourseForumsViewModel,
    onNavigateBack: () -> Unit,
    onSelectSection: (com.betterbgu.app.feature.coursehub.CourseSection) -> Unit,
    onOpenCourseHub: () -> Unit,
    onPlayLecture: (lecture: LectureEntity, courseName: String) -> Unit,
    onOpenAssignment: (Long) -> Unit,
    onOpenAnnouncement: (Long) -> Unit,
    onOpenForum: (Long) -> Unit,
    onOpenForumDiscussion: (Long) -> Unit,
) {
    val hubState by hubViewModel.uiState.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val filesState by filesViewModel.uiState.collectAsStateWithLifecycle()
    val assignmentsState by assignmentsViewModel.uiState.collectAsStateWithLifecycle()
    val gradesState by gradesViewModel.uiState.collectAsStateWithLifecycle()
    val announcementsState by announcementsViewModel.uiState.collectAsStateWithLifecycle()
    val forumsState by forumsViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showSectionSwitcher by remember { mutableStateOf(false) }

    LaunchedEffect(courseId, section) {
        if (section != com.betterbgu.app.feature.coursehub.CourseSection.VIDEOS && uiState.isSelectionMode) {
            viewModel.clearSelection()
        }
        if (section != com.betterbgu.app.feature.coursehub.CourseSection.FILES && filesState.isSelectionMode) {
            filesViewModel.clearSelection()
        }
        when (section) {
            com.betterbgu.app.feature.coursehub.CourseSection.VIDEOS -> viewModel.refreshIfStale()
            com.betterbgu.app.feature.coursehub.CourseSection.FILES -> filesViewModel.refreshIfStale()
            com.betterbgu.app.feature.coursehub.CourseSection.ASSIGNMENTS -> assignmentsViewModel.refreshIfStale()
            com.betterbgu.app.feature.coursehub.CourseSection.GRADES -> gradesViewModel.refreshIfStale()
            com.betterbgu.app.feature.coursehub.CourseSection.ANNOUNCEMENTS -> announcementsViewModel.refreshIfStale()
            com.betterbgu.app.feature.coursehub.CourseSection.FORUMS -> forumsViewModel.refreshIfStale()
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            viewModel.consumeSnackbar()
            snackbarHostState.showReplacingSnackbar(msg)
        }
    }

    LaunchedEffect(filesState.snackbarMessage) {
        val msg = filesState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            filesViewModel.consumeSnackbar()
            snackbarHostState.showReplacingSnackbar(msg)
        }
    }

    LaunchedEffect(assignmentsState.snackbarEvent?.id) {
        val event = assignmentsState.snackbarEvent
        if (event != null) {
            assignmentsViewModel.consumeSnackbar()
            snackbarHostState.showReplacingSnackbar(event)
        }
    }

    LaunchedEffect(gradesState.snackbarMessage) {
        val msg = gradesState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            gradesViewModel.consumeSnackbar()
            snackbarHostState.showReplacingSnackbar(msg)
        }
    }

    LaunchedEffect(announcementsState.snackbarMessage) {
        val msg = announcementsState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            announcementsViewModel.consumeSnackbar()
            snackbarHostState.showReplacingSnackbar(msg)
        }
    }

    LaunchedEffect(forumsState.snackbarMessage) {
        val msg = forumsState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            forumsViewModel.consumeSnackbar()
            snackbarHostState.showReplacingSnackbar(msg)
        }
    }

    val courseName = hubState.course?.fullname
        ?: uiState.course?.fullname
        ?: if (uiState.isInitialLoading) "" else "Course"
    val moodleCourseUrl = uiState.course?.viewUrl?.takeIf { it.isNotBlank() }
        ?: hubState.course?.viewUrl?.takeIf { it.isNotBlank() }
        ?: "${MoodleHttpClient.BASE_URL}/course/view.php?id=$courseId"
    val openInMoodleUrl = when (section) {
        com.betterbgu.app.feature.coursehub.CourseSection.GRADES ->
            "${MoodleHttpClient.BASE_URL}/grade/report/user/index.php?id=$courseId"
        else -> moodleCourseUrl
    }

    Scaffold(
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            if (section == com.betterbgu.app.feature.coursehub.CourseSection.VIDEOS && uiState.isSelectionMode) {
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
            } else if (section == com.betterbgu.app.feature.coursehub.CourseSection.FILES && filesState.isSelectionMode) {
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
                        com.betterbgu.app.feature.coursehub.CourseSectionTopBarTitle(
                            courseName = courseName,
                            activeSection = section,
                            onOpenSwitcher = { showSectionSwitcher = true },
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        when (section) {
                            com.betterbgu.app.feature.coursehub.CourseSection.VIDEOS -> {
                                IconButton(onClick = { viewModel.selectAllUnwatched() }) {
                                    Icon(Icons.Outlined.SelectAll, contentDescription = "Select all unwatched")
                                }
                            }
                            com.betterbgu.app.feature.coursehub.CourseSection.FILES -> {
                                IconButton(onClick = filesViewModel::refresh) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh course files")
                                }
                                if (filesState.downloadableCount > 0) {
                                    IconButton(onClick = { filesViewModel.enterSelectionMode() }) {
                                        Icon(Icons.Outlined.SelectAll, contentDescription = "Select files")
                                    }
                                }
                            }
                            com.betterbgu.app.feature.coursehub.CourseSection.ASSIGNMENTS -> {
                                IconButton(onClick = assignmentsViewModel::refresh) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh assignments")
                                }
                            }
                            com.betterbgu.app.feature.coursehub.CourseSection.GRADES -> {
                                IconButton(onClick = gradesViewModel::refresh) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh grades")
                                }
                            }
                            com.betterbgu.app.feature.coursehub.CourseSection.ANNOUNCEMENTS -> {
                                IconButton(onClick = announcementsViewModel::refresh) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh announcements")
                                }
                            }
                            com.betterbgu.app.feature.coursehub.CourseSection.FORUMS -> {
                                IconButton(onClick = forumsViewModel::refresh) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh course forums")
                                }
                            }
                        }
                        IconButton(onClick = { openInMoodleCustomTab(context, openInMoodleUrl) }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (section == com.betterbgu.app.feature.coursehub.CourseSection.VIDEOS &&
                uiState.isSelectionMode &&
                uiState.selectedLectureIds.isNotEmpty()
            ) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::requestDownloadSelected,
                    icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                    text = { Text("Download (${uiState.selectedLectureIds.size})") },
                )
            } else if (section == com.betterbgu.app.feature.coursehub.CourseSection.FILES &&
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
        when (section) {
            com.betterbgu.app.feature.coursehub.CourseSection.FILES -> {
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
                    modifier = Modifier.padding(innerPadding),
                )
                return@Scaffold
            }

            com.betterbgu.app.feature.coursehub.CourseSection.ASSIGNMENTS -> {
                com.betterbgu.app.feature.assignments.CourseAssignmentsContent(
                    viewModel = assignmentsViewModel,
                    onOpenAssignment = onOpenAssignment,
                    modifier = Modifier.padding(innerPadding),
                )
                return@Scaffold
            }

            com.betterbgu.app.feature.coursehub.CourseSection.GRADES -> {
                com.betterbgu.app.feature.grades.CourseGradesContent(
                    viewModel = gradesViewModel,
                    modifier = Modifier.padding(innerPadding),
                )
                return@Scaffold
            }

            com.betterbgu.app.feature.coursehub.CourseSection.ANNOUNCEMENTS -> {
                com.betterbgu.app.feature.announcements.AnnouncementsTabContent(
                    uiState = announcementsState,
                    onRefresh = announcementsViewModel::refresh,
                    onSearchChange = announcementsViewModel::onSearchQueryChange,
                    onToggleUnreadOnly = announcementsViewModel::toggleUnreadOnly,
                    onMarkAllRead = announcementsViewModel::markAllRead,
                    onOpenAnnouncement = onOpenAnnouncement,
                    onDismissError = announcementsViewModel::dismissError,
                    modifier = Modifier.padding(innerPadding),
                )
                return@Scaffold
            }

            com.betterbgu.app.feature.coursehub.CourseSection.FORUMS -> {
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
                    modifier = Modifier.padding(innerPadding),
                )
                return@Scaffold
            }

            com.betterbgu.app.feature.coursehub.CourseSection.VIDEOS -> Unit
        }

        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 12.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!uiState.errorMessage.isNullOrBlank()) {
                    item(key = "error") {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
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

                item(key = "search_filters") {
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
                    item(key = "empty") {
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
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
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
            activeSection = section,
            tiles = hubState.tiles,
            onSelectSection = onSelectSection,
            onOpenCourseHub = onOpenCourseHub,
            onDismiss = { showSectionSwitcher = false },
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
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
