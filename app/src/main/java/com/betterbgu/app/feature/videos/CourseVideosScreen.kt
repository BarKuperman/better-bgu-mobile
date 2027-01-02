package com.betterbgu.app.feature.videos

import android.content.Context
import com.betterbgu.app.core.security.ExternalLinkOpener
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
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import com.betterbgu.app.ui.theme.AnimatedDetailPane
import com.betterbgu.app.ui.theme.AppMotion
import com.betterbgu.app.ui.theme.AppErrorBanner
import com.betterbgu.app.ui.theme.AppErrorState
import com.betterbgu.app.ui.theme.AppRefreshBox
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
    coursePageViewModelProvider: @Composable () -> com.betterbgu.app.feature.coursepage.CoursePageViewModel,
    videosViewModelProvider: @Composable () -> CourseVideosViewModel,
    filesViewModelProvider: @Composable () -> com.betterbgu.app.feature.files.CourseFilesViewModel,
    assignmentsViewModelProvider: @Composable () -> com.betterbgu.app.feature.assignments.CourseAssignmentsViewModel,
    quizzesViewModelProvider: @Composable () -> com.betterbgu.app.feature.quizzes.CourseQuizzesViewModel,
    gradesViewModelProvider: @Composable () -> com.betterbgu.app.feature.grades.CourseGradesViewModel,
    bgu4uViewModelProvider: @Composable () -> com.betterbgu.app.feature.bgu4u.Bgu4uViewModel,
    announcementsViewModelProvider: @Composable () -> com.betterbgu.app.feature.announcements.AnnouncementsViewModel,
    forumsViewModelProvider: @Composable () -> com.betterbgu.app.feature.forums.CourseForumsViewModel,
    zoomViewModelProvider: @Composable () -> com.betterbgu.app.feature.zoom.CourseZoomViewModel,
    syllabusViewModelProvider: @Composable () -> com.betterbgu.app.feature.syllabus.CourseSyllabusViewModel,
    onNavigateBack: () -> Unit,
    onOpenCourseHub: () -> Unit,
    onOpenCourseDetails: () -> Unit,
    onOpenCoursePageDetail: (Long) -> Unit,
    onPlayLecture: (lecture: LectureEntity, courseName: String) -> Unit,
    onOpenAssignment: (Long) -> Unit,
    onOpenQuiz: (Long) -> Unit,
    onOpenAnnouncement: (Long) -> Unit,
    onOpenForum: (Long) -> Unit,
    onOpenForumDiscussion: (Long) -> Unit,
    onOpenExams: () -> Unit = {},
    onOpenGezerExam: (semesterTitle: String, examId: String) -> Unit = { _, _ -> },
    onOpenSettings: () -> Unit = {},
    assignmentDetailPane: (@Composable (Long) -> Unit)? = null,
    quizDetailPane: (@Composable (Long) -> Unit)? = null,
    announcementDetailPane: (@Composable (Long) -> Unit)? = null,
    forumDiscussionDetailPane: (@Composable (Long) -> Unit)? = null,
) {
    // Only hubViewModel is collected at the workspace shell level so CourseSidebar stays
    // completely isolated from per-section state updates and unused sections aren't created.
    val hubState by hubViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val layoutInfo = LocalWindowLayoutInfo.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showSectionSwitcher by remember { mutableStateOf(false) }

    val useWorkspace = layoutInfo.useCourseWorkspace
    val useTwoPane = layoutInfo.useTwoPane

    var activeSection by rememberSaveable(courseId, section) { mutableStateOf(section) }
    var returnSectionAfterJump by rememberSaveable(courseId, section) { mutableStateOf<CourseSection?>(null) }
    val coursePageListState = rememberSaveable(courseId, saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
        androidx.compose.foundation.lazy.LazyListState()
    }
    val selectSectionInPlace: (CourseSection) -> Unit = { target ->
        returnSectionAfterJump = null
        activeSection = target
    }
    val jumpFromCoursePage: (CourseSection) -> Unit = { target ->
        returnSectionAfterJump = if (target != CourseSection.COURSE_PAGE) CourseSection.COURSE_PAGE else null
        activeSection = target
    }
    val inPlaceBackTarget = com.betterbgu.app.feature.coursehub.CourseHubRules.resolveInPlaceSectionBackTarget(
        activeSection = activeSection,
        returnSectionAfterJump = returnSectionAfterJump,
    )
    val handleSectionBack: () -> Unit = {
        if (inPlaceBackTarget != null) {
            returnSectionAfterJump = null
            activeSection = inPlaceBackTarget
        } else {
            onNavigateBack()
        }
    }
    androidx.activity.compose.BackHandler(enabled = inPlaceBackTarget != null) {
        handleSectionBack()
    }

    var selectedAssignId by rememberSaveable(courseId) { mutableStateOf<Long?>(null) }
    var selectedQuizId by rememberSaveable(courseId) { mutableStateOf<Long?>(null) }
    var selectedAnnouncementId by rememberSaveable(courseId) { mutableStateOf<Long?>(null) }
    var selectedForumDiscussionId by rememberSaveable(courseId) { mutableStateOf<Long?>(null) }
    var isSingleForumCourse by rememberSaveable(courseId) { mutableStateOf(false) }

    val isTwoPaneSection = when (activeSection) {
        CourseSection.ASSIGNMENTS -> assignmentDetailPane != null
        CourseSection.QUIZZES -> quizDetailPane != null
        CourseSection.ANNOUNCEMENTS -> announcementDetailPane != null
        CourseSection.FORUMS -> isSingleForumCourse && forumDiscussionDetailPane != null
        else -> false
    }
    var manualSidebarCollapsed by rememberSaveable(courseId, activeSection.routeKey) { mutableStateOf<Boolean?>(null) }
    val autoCollapsed = AdaptiveLayoutRules.shouldAutoCollapseCourseSidebar(
        widthDp = layoutInfo.widthDp,
        isTwoPaneSection = isTwoPaneSection,
    )
    val isSidebarCollapsed = manualSidebarCollapsed ?: autoCollapsed
    val workspaceWidthDp = AdaptiveLayoutRules.courseWorkspaceWidthDp(
        windowWidthDp = layoutInfo.widthDp,
        useWorkspace = useWorkspace,
        isSidebarCollapsed = isSidebarCollapsed,
    )
    val canShowTwoPane = useTwoPane && AdaptiveLayoutRules.canFitTwoPanes(workspaceWidthDp)
    var revealDetailNonce by remember { mutableIntStateOf(0) }
    var lastHandledRevealNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeSection, revealDetailNonce) {
        if (revealDetailNonce != lastHandledRevealNonce) {
            lastHandledRevealNonce = revealDetailNonce
            if (!canShowTwoPane) {
                manualSidebarCollapsed = null
            }
        }
    }

    LaunchedEffect(courseId, useWorkspace) {
        if (useWorkspace) {
            hubViewModel.refreshExamsIfStale()
        }
    }

    AppSnackbarEffect(hubState.snackbarMessage, hubViewModel::consumeSnackbar, snackbarHostState)

    val courseName = hubState.course?.fullname ?: if (hubState.isInitialLoading) "" else "Course"
    val moodleCourseUrl = hubState.course?.viewUrl?.takeIf { it.isNotBlank() }
        ?: "${MoodleHttpClient.BASE_URL}/course/view.php?id=$courseId"
    val openInMoodleUrl = when (activeSection) {
        CourseSection.GRADES ->
            "${MoodleHttpClient.BASE_URL}/grade/report/user/index.php?id=$courseId"
        CourseSection.SYLLABUS ->
            hubState.syllabusUrl?.takeIf { it.isNotBlank() } ?: moodleCourseUrl
        else -> moodleCourseUrl
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            if (useWorkspace) {
                CourseSidebar(
                    courseId = courseId,
                    hubState = hubState,
                    activeSection = activeSection,
                    isCollapsed = isSidebarCollapsed,
                    onToggleCollapsed = { manualSidebarCollapsed = !isSidebarCollapsed },
                    onNavigateBack = onNavigateBack,
                    onSelectSection = selectSectionInPlace,
                    onOpenNextDueAssignment = { assignId ->
                        if (AdaptiveLayoutRules.canOpenItemInTwoPaneWorkspace(
                                windowWidthDp = layoutInfo.widthDp,
                                useWorkspace = useWorkspace,
                                useTwoPane = useTwoPane,
                                hasDetailPane = assignmentDetailPane != null,
                            )
                        ) {
                            selectedAssignId = assignId
                            revealDetailNonce++
                            if (activeSection != CourseSection.ASSIGNMENTS) {
                                selectSectionInPlace(CourseSection.ASSIGNMENTS)
                            }
                        } else {
                            onOpenAssignment(assignId)
                        }
                    },
                    onOpenCourseDetails = onOpenCourseDetails,
                    onRefreshAll = hubViewModel::refreshEverything,
                    onOpenInMoodle = { openInMoodleCustomTab(context, openInMoodleUrl) },
                )
                VerticalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                )
            }

            Crossfade(
                targetState = activeSection,
                animationSpec = tween(AppMotion.STANDARD_FADE_MS),
                label = "course_section_crossfade",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) { currentSection ->
                when (currentSection) {
                    CourseSection.COURSE_PAGE -> {
                        val pageVm = coursePageViewModelProvider()
                        val pageState by pageVm.uiState.collectAsStateWithLifecycle()

                        LaunchedEffect(courseId) {
                            pageVm.refreshIfStale()
                        }
                        AppSnackbarEffect(pageState.snackbarMessage, pageVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                CourseSectionStandardTopBar(
                                    section = CourseSection.COURSE_PAGE,
                                    courseName = courseName,
                                    useWorkspace = useWorkspace,
                                    onNavigateBack = handleSectionBack,
                                    onOpenSwitcher = { showSectionSwitcher = true },
                                    onOpenInMoodle = { openInMoodleCustomTab(context, moodleCourseUrl) },
                                    actions = {
                                        IconButton(onClick = pageVm::refresh) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh course page")
                                        }
                                    },
                                )
                            },
                        ) { innerPadding ->
                            com.betterbgu.app.feature.coursepage.CoursePageContent(
                                uiState = pageState,
                                onRefresh = pageVm::refresh,
                                onSearchChange = pageVm::onSearchQueryChange,
                                onSelectFilter = pageVm::setFilter,
                                onToggleSectionCollapsed = pageVm::toggleSectionCollapsed,
                                onToggleCollapseAll = pageVm::toggleCollapseAll,
                                onOpenPage = onOpenCoursePageDetail,
                                onOpenOrDownloadFile = { file -> pageVm.openOrDownloadFile(context, file) },
                                onOpenFolder = pageVm::openFolderSheet,
                                onDismissFolderSheet = pageVm::dismissFolderSheet,
                                onDownloadFolderAll = pageVm::downloadFolderFiles,
                                onOpenAssignment = { assignId ->
                                    if (AdaptiveLayoutRules.canOpenItemInTwoPaneWorkspace(
                                            windowWidthDp = layoutInfo.widthDp,
                                            useWorkspace = useWorkspace,
                                            useTwoPane = useTwoPane,
                                            hasDetailPane = assignmentDetailPane != null,
                                        )
                                    ) {
                                        selectedAssignId = assignId
                                        revealDetailNonce++
                                        jumpFromCoursePage(CourseSection.ASSIGNMENTS)
                                    } else {
                                        onOpenAssignment(assignId)
                                    }
                                },
                                onJumpToAssignments = { jumpFromCoursePage(CourseSection.ASSIGNMENTS) },
                                onOpenQuiz = { quizId ->
                                    if (AdaptiveLayoutRules.canOpenItemInTwoPaneWorkspace(
                                            windowWidthDp = layoutInfo.widthDp,
                                            useWorkspace = useWorkspace,
                                            useTwoPane = useTwoPane,
                                            hasDetailPane = quizDetailPane != null,
                                        )
                                    ) {
                                        selectedQuizId = quizId
                                        revealDetailNonce++
                                        jumpFromCoursePage(CourseSection.QUIZZES)
                                    } else {
                                        onOpenQuiz(quizId)
                                    }
                                },
                                onJumpToQuizzes = { jumpFromCoursePage(CourseSection.QUIZZES) },
                                onJumpToAnnouncements = { jumpFromCoursePage(CourseSection.ANNOUNCEMENTS) },
                                onOpenForum = onOpenForum,
                                onJumpToForums = { jumpFromCoursePage(CourseSection.FORUMS) },
                                onJumpToVideos = { jumpFromCoursePage(CourseSection.VIDEOS) },
                                onJumpToZoom = { jumpFromCoursePage(CourseSection.ZOOM) },
                                onDismissError = pageVm::dismissError,
                                listState = coursePageListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
                            )
                        }
                    }

                    CourseSection.VIDEOS -> {
                        val videosVm = videosViewModelProvider()
                        val uiState by videosVm.uiState.collectAsStateWithLifecycle()
                        val resolvedCourseName = uiState.course?.fullname ?: courseName
                        val resolvedMoodleUrl = uiState.course?.viewUrl?.takeIf { it.isNotBlank() } ?: moodleCourseUrl
                        val videoColumns = AdaptiveLayoutRules.videoGridColumns(workspaceWidthDp)

                        LaunchedEffect(courseId) {
                            videosVm.refreshIfStale()
                        }
                        AppSnackbarEffect(uiState.snackbarMessage, videosVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                if (uiState.isSelectionMode) {
                                    TopAppBar(
                                        title = { Text("${uiState.selectedLectureIds.size} selected") },
                                        navigationIcon = {
                                            IconButton(onClick = videosVm::clearSelection) {
                                                Icon(Icons.Outlined.Close, contentDescription = "Cancel selection")
                                            }
                                        },
                                        actions = {
                                            TextButton(onClick = videosVm::selectAllUnwatched) {
                                                Text("Unwatched")
                                            }
                                        },
                                    )
                                } else {
                                    CourseSectionStandardTopBar(
                                        section = CourseSection.VIDEOS,
                                        courseName = resolvedCourseName,
                                        useWorkspace = useWorkspace,
                                        onNavigateBack = handleSectionBack,
                                        onOpenSwitcher = { showSectionSwitcher = true },
                                        onOpenInMoodle = { openInMoodleCustomTab(context, resolvedMoodleUrl) },
                                        actions = {
                                            IconButton(onClick = { videosVm.selectAllUnwatched() }) {
                                                Icon(Icons.Outlined.SelectAll, contentDescription = "Select all unwatched")
                                            }
                                            if (useWorkspace) {
                                                IconButton(onClick = videosVm::refresh) {
                                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh lectures")
                                                }
                                            }
                                        },
                                    )
                                }
                            },
                            floatingActionButton = {
                                if (uiState.isSelectionMode && uiState.selectedLectureIds.isNotEmpty()) {
                                    ExtendedFloatingActionButton(
                                        onClick = videosVm::requestDownloadSelected,
                                        icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                                        text = { Text("Download (${uiState.selectedLectureIds.size})") },
                                    )
                                }
                            },
                        ) { innerPadding ->
                            val pagesProgress = uiState.loadingMorePages
                            AppRefreshBox(
                                isRefreshing = uiState.isRefreshing || uiState.isBackgroundChecking,
                                onRefresh = videosVm::refresh,
                                progress = pagesProgress?.let { (loadedPages, totalPages) ->
                                    (loadedPages.toFloat() / totalPages.coerceAtLeast(1)).coerceIn(0f, 1f)
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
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
                                    val showFullEmptyError = !uiState.isInitialLoading &&
                                        !uiState.isRefreshing &&
                                        uiState.lectures.isEmpty() &&
                                        uiState.searchQuery.isBlank() &&
                                        !uiState.errorMessage.isNullOrBlank()

                                    if (!showFullEmptyError && !uiState.errorMessage.isNullOrBlank()) {
                                        item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                                            AppErrorBanner(
                                                message = uiState.errorMessage.orEmpty(),
                                                tone = if (uiState.lectures.isNotEmpty()) {
                                                    com.betterbgu.app.core.error.AppErrorTone.WARNING
                                                } else {
                                                    com.betterbgu.app.core.error.AppErrorTone.ERROR
                                                },
                                                onRetry = videosVm::refresh,
                                                onDismiss = videosVm::dismissError,
                                            )
                                        }
                                    }

                                    item(key = "search_filters", span = { GridItemSpan(maxLineSpan) }) {
                                        CourseVideosFilterBar(
                                            uiState = uiState,
                                            onSearchChange = videosVm::onSearchQueryChange,
                                            onToggleWatchlistOnly = videosVm::toggleWatchlistOnly,
                                            onToggleUnwatched = videosVm::toggleUnwatchedOnly,
                                            onToggleDownloaded = videosVm::toggleDownloadedOnly,
                                            onSelectGroup = videosVm::selectGroup,
                                            onSelectLecturer = videosVm::selectLecturer,
                                            onToggleSort = videosVm::toggleSortOrder,
                                        )
                                    }

                                    if (showFullEmptyError) {
                                        item(key = "empty_error", span = { GridItemSpan(maxLineSpan) }) {
                                            AppErrorState(
                                                message = uiState.errorMessage.orEmpty(),
                                                onRetry = videosVm::refresh,
                                            )
                                        }
                                    } else if (!uiState.isInitialLoading && uiState.lectures.isEmpty() && !uiState.isRefreshing && uiState.loadingMorePages == null) {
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
                                                        videosVm.toggleSelection(row.lecture.id)
                                                    } else {
                                                        onPlayLecture(row.lecture, resolvedCourseName)
                                                    }
                                                },
                                                onLongClick = { videosVm.enterSelectionMode(row.lecture.id) },
                                                onDownloadClick = { videosVm.requestDownloadSingle(row.lecture) },
                                                onToggleWatched = { videosVm.toggleWatched(row) },
                                                onToggleWatchlist = { videosVm.toggleWatchlist(row) },
                                                onRetryDownload = {
                                                    row.failedDownload?.let { videosVm.retryFailedDownload(it) }
                                                },
                                                onExportClick = {
                                                    row.completedPrimary?.let { videosVm.exportCompletedDownload(it) }
                                                },
                                            )
                                        }

                                        if (uiState.showLoadingMoreFooter) {
                                            uiState.loadingMorePages?.let { (loadedPages, totalPages) ->
                                                item(key = "loading_more_pages", span = { GridItemSpan(maxLineSpan) }) {
                                                    Surface(
                                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                        shape = RoundedCornerShape(12.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(top = 4.dp),
                                                    ) {
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                        ) {
                                                            CircularProgressIndicator(
                                                                modifier = Modifier.size(16.dp),
                                                                strokeWidth = 2.dp,
                                                            )
                                                            Text(
                                                                text = "Loading more videos ($loadedPages/$totalPages pages)…",
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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

                        uiState.pendingPrompt?.let { prompt ->
                            StreamPickerSheet(
                                prompt = prompt,
                                onSelectStreamChoice = videosVm::onStreamChoiceSelected,
                                onMeteredDataDecision = videosVm::onMeteredDataDecision,
                                onDismiss = videosVm::dismissPrompt,
                            )
                        }
                    }

                    CourseSection.FILES -> {
                        val filesVm = filesViewModelProvider()
                        val filesState by filesVm.uiState.collectAsStateWithLifecycle()

                        LaunchedEffect(courseId) {
                            filesVm.refreshIfStale()
                        }
                        AppSnackbarEffect(filesState.snackbarMessage, filesVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                if (filesState.isSelectionMode) {
                                    TopAppBar(
                                        title = { Text("${filesState.selectedIds.size} selected") },
                                        navigationIcon = {
                                            IconButton(onClick = filesVm::clearSelection) {
                                                Icon(Icons.Outlined.Close, contentDescription = "Cancel selection")
                                            }
                                        },
                                        actions = {
                                            TextButton(onClick = filesVm::selectAllDownloadable) {
                                                Text("Select all")
                                            }
                                            if (filesState.selectedIds.isNotEmpty()) {
                                                TextButton(onClick = filesVm::removeSelectedOfflineCopies) {
                                                    Text("Remove")
                                                }
                                            }
                                        },
                                    )
                                } else {
                                    CourseSectionStandardTopBar(
                                        section = CourseSection.FILES,
                                        courseName = courseName,
                                        useWorkspace = useWorkspace,
                                        onNavigateBack = handleSectionBack,
                                        onOpenSwitcher = { showSectionSwitcher = true },
                                        onOpenInMoodle = { openInMoodleCustomTab(context, moodleCourseUrl) },
                                        actions = {
                                            IconButton(onClick = filesVm::refresh) {
                                                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh course files")
                                            }
                                            if (filesState.downloadableCount > 0) {
                                                IconButton(onClick = { filesVm.enterSelectionMode() }) {
                                                    Icon(Icons.Outlined.SelectAll, contentDescription = "Select files")
                                                }
                                            }
                                        },
                                    )
                                }
                            },
                            floatingActionButton = {
                                if (filesState.isSelectionMode && filesState.selectedIds.isNotEmpty()) {
                                    ExtendedFloatingActionButton(
                                        onClick = filesVm::requestDownloadSelected,
                                        icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                                        text = { Text("Download (${filesState.selectedIds.size})") },
                                    )
                                }
                            },
                        ) { innerPadding ->
                            com.betterbgu.app.feature.files.CourseFilesTabContent(
                                uiState = filesState,
                                onRefresh = filesVm::refresh,
                                onSearchChange = filesVm::onSearchQueryChange,
                                onFilterChange = filesVm::onFilterChange,
                                onToggleSection = filesVm::toggleSectionCollapsed,
                                onToggleCollapseAllSections = filesVm::toggleCollapseAllSections,
                                onToggleFolder = filesVm::toggleFolderExpanded,
                                onFileClick = { file -> filesVm.onFilePrimaryClick(context, file) },
                                onFileLongClick = { file -> filesVm.enterSelectionMode(file.id) },
                                onDownloadSingle = filesVm::downloadSingleFile,
                                onDownloadFolder = filesVm::requestDownloadFolder,
                                onDownloadSection = filesVm::requestDownloadSection,
                                onDownloadAll = filesVm::requestDownloadAllCourseFiles,
                                onOpenSheet = filesVm::openFileSheet,
                                onDismissSheet = filesVm::dismissFileSheet,
                                onShareFile = { file -> filesVm.shareFile(context, file) },
                                onSaveToDownloads = filesVm::saveFileToPublicDownloads,
                                onDeleteOfflineCopy = filesVm::deleteOfflineCopy,
                                onConfirmMeteredBatch = filesVm::confirmMeteredBatchDownload,
                                onDismissMeteredBatch = filesVm::dismissMeteredBatchPrompt,
                                onDismissError = filesVm::dismissError,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
                            )
                        }
                    }

                    CourseSection.ASSIGNMENTS -> {
                        val assignmentsVm = assignmentsViewModelProvider()
                        val assignmentsState by assignmentsVm.uiState.collectAsStateWithLifecycle()

                        LaunchedEffect(courseId) {
                            assignmentsVm.refreshIfStale()
                        }
                        AppSnackbarEffect(assignmentsState.snackbarEvent, assignmentsVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                CourseSectionStandardTopBar(
                                    section = CourseSection.ASSIGNMENTS,
                                    courseName = courseName,
                                    useWorkspace = useWorkspace,
                                    onNavigateBack = handleSectionBack,
                                    onOpenSwitcher = { showSectionSwitcher = true },
                                    onOpenInMoodle = { openInMoodleCustomTab(context, moodleCourseUrl) },
                                    actions = {
                                        IconButton(onClick = assignmentsVm::refresh) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh assignments")
                                        }
                                    },
                                )
                            },
                        ) { innerPadding ->
                            if (canShowTwoPane && assignmentDetailPane != null) {
                                val listWidth = AdaptiveLayoutRules.listPaneWidthDp(workspaceWidthDp).dp
                                ListDetailPane(
                                    listWidth = listWidth,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                        .consumeWindowInsets(innerPadding),
                                    listPane = {
                                        com.betterbgu.app.feature.assignments.CourseAssignmentsContent(
                                            viewModel = assignmentsVm,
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
                                    viewModel = assignmentsVm,
                                    onOpenAssignment = onOpenAssignment,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding),
                                )
                            }
                        }
                    }

                    CourseSection.QUIZZES -> {
                        val quizzesVm = quizzesViewModelProvider()
                        val quizzesState by quizzesVm.uiState.collectAsStateWithLifecycle()

                        LaunchedEffect(courseId) {
                            quizzesVm.refreshIfStale()
                        }
                        AppSnackbarEffect(quizzesState.snackbarEvent, quizzesVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                CourseSectionStandardTopBar(
                                    section = CourseSection.QUIZZES,
                                    courseName = courseName,
                                    useWorkspace = useWorkspace,
                                    onNavigateBack = handleSectionBack,
                                    onOpenSwitcher = { showSectionSwitcher = true },
                                    onOpenInMoodle = { openInMoodleCustomTab(context, moodleCourseUrl) },
                                    actions = {
                                        IconButton(onClick = quizzesVm::refresh) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh quizzes")
                                        }
                                    },
                                )
                            },
                        ) { innerPadding ->
                            if (canShowTwoPane && quizDetailPane != null) {
                                val listWidth = AdaptiveLayoutRules.listPaneWidthDp(workspaceWidthDp).dp
                                ListDetailPane(
                                    listWidth = listWidth,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                        .consumeWindowInsets(innerPadding),
                                    listPane = {
                                        com.betterbgu.app.feature.quizzes.CourseQuizzesContent(
                                            viewModel = quizzesVm,
                                            onOpenQuiz = { quizId -> selectedQuizId = quizId },
                                            selectedQuizId = selectedQuizId,
                                        )
                                    },
                                    detailPane = {
                                        AnimatedDetailPane(targetKey = selectedQuizId) { activeId ->
                                            if (activeId != null) {
                                                quizDetailPane(activeId)
                                            } else {
                                                DetailEmptyPlaceholder(
                                                    icon = com.betterbgu.app.feature.coursehub.CourseSection.QUIZZES.icon,
                                                    title = "Select a quiz",
                                                    subtitle = "Choose a quiz from the list to view schedule, rules, attempts, and read-only questions.",
                                                )
                                            }
                                        }
                                    },
                                )
                            } else {
                                com.betterbgu.app.feature.quizzes.CourseQuizzesContent(
                                    viewModel = quizzesVm,
                                    onOpenQuiz = onOpenQuiz,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding),
                                )
                            }
                        }
                    }

                    CourseSection.GRADES -> {
                        val gradesVm = gradesViewModelProvider()
                        val bgu4uVm = bgu4uViewModelProvider()
                        val gradesState by gradesVm.uiState.collectAsStateWithLifecycle()
                        val bgu4uState by bgu4uVm.uiState.collectAsStateWithLifecycle()
                        val gradesMoodleUrl = "${MoodleHttpClient.BASE_URL}/grade/report/user/index.php?id=$courseId"

                        LaunchedEffect(courseId) {
                            gradesVm.refreshIfStale()
                        }
                        AppSnackbarEffect(gradesState.snackbarMessage, gradesVm::consumeSnackbar, snackbarHostState)
                        AppSnackbarEffect(bgu4uState.snackbarEvent, bgu4uVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                CourseSectionStandardTopBar(
                                    section = CourseSection.GRADES,
                                    courseName = courseName,
                                    useWorkspace = useWorkspace,
                                    onNavigateBack = handleSectionBack,
                                    onOpenSwitcher = { showSectionSwitcher = true },
                                    onOpenInMoodle = { openInMoodleCustomTab(context, gradesMoodleUrl) },
                                    actions = {
                                        IconButton(onClick = gradesVm::refresh) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh grades and exams")
                                        }
                                    },
                                )
                            },
                        ) { innerPadding ->
                            com.betterbgu.app.feature.grades.CourseGradesContent(
                                viewModel = gradesVm,
                                onOpenDistribution = { examsSection ->
                                    val target = examsSection.distributionTarget ?: return@CourseGradesContent
                                    bgu4uVm.openDistributionFromGezerCourse(
                                        target = target,
                                        displayTitle = examsSection.course?.fullname
                                            ?.takeIf { it.isNotBlank() }
                                            ?: courseName,
                                        matchedCourse = examsSection.course,
                                        sittings = examsSection.allMatchedGezerSittings,
                                    )
                                },
                                onConnectGezer = onOpenExams,
                                onOpenSettings = onOpenSettings,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
                            )
                        }

                        bgu4uState.distributionSheet?.let { distSheet ->
                            com.betterbgu.app.feature.bgu4u.GradeDistributionSheet(
                                state = distSheet,
                                onDismiss = bgu4uVm::dismissDistribution,
                                onSelectCohort = bgu4uVm::selectDistributionCohort,
                                onSelectGradeType = bgu4uVm::selectDistributionGradeType,
                                onSelectTerm = bgu4uVm::selectDistributionTerm,
                                onStepTerm = bgu4uVm::stepDistributionTerm,
                                onToggleMultiYearComparison = bgu4uVm::toggleMultiYearComparison,
                                onSelectMultiYearCohort = bgu4uVm::selectMultiYearCohort,
                                onSelectMultiYearSeason = bgu4uVm::selectMultiYearSeason,
                                onSelectMultiYearMetric = bgu4uVm::selectMultiYearMetric,
                                onLoadMoreMultiYearTerms = bgu4uVm::loadMoreMultiYearTerms,
                                onRefresh = bgu4uVm::refreshDistribution,
                                onRetry = bgu4uVm::retryDistribution,
                                onOpenOfficialPdf = { bgu4uVm.openRegistrarDistributionPdf(context) },
                                onShareImage = { bgu4uVm.shareDistributionImage(context) },
                                onShareOfficialPdf = { bgu4uVm.shareRegistrarDistributionPdf(context) },
                                onOpenGezerExam = { semesterTitle, examId ->
                                    bgu4uVm.dismissDistribution()
                                    onOpenGezerExam(semesterTitle, examId)
                                },
                            )
                        }
                    }

                    CourseSection.ANNOUNCEMENTS -> {
                        val announcementsVm = announcementsViewModelProvider()
                        val announcementsState by announcementsVm.uiState.collectAsStateWithLifecycle()

                        LaunchedEffect(courseId) {
                            announcementsVm.refreshIfStale()
                        }
                        AppSnackbarEffect(announcementsState.snackbarMessage, announcementsVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                CourseSectionStandardTopBar(
                                    section = CourseSection.ANNOUNCEMENTS,
                                    courseName = courseName,
                                    useWorkspace = useWorkspace,
                                    onNavigateBack = handleSectionBack,
                                    onOpenSwitcher = { showSectionSwitcher = true },
                                    onOpenInMoodle = { openInMoodleCustomTab(context, moodleCourseUrl) },
                                    actions = {
                                        IconButton(onClick = announcementsVm::refresh) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh announcements")
                                        }
                                    },
                                )
                            },
                        ) { innerPadding ->
                            if (canShowTwoPane && announcementDetailPane != null) {
                                val listWidth = AdaptiveLayoutRules.listPaneWidthDp(workspaceWidthDp).dp
                                ListDetailPane(
                                    listWidth = listWidth,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                        .consumeWindowInsets(innerPadding),
                                    listPane = {
                                        com.betterbgu.app.feature.announcements.AnnouncementsTabContent(
                                            uiState = announcementsState,
                                            onRefresh = announcementsVm::refresh,
                                            onSearchChange = announcementsVm::onSearchQueryChange,
                                            onToggleUnreadOnly = announcementsVm::toggleUnreadOnly,
                                            onMarkAllRead = announcementsVm::markAllRead,
                                            onOpenAnnouncement = { discId -> selectedAnnouncementId = discId },
                                            onDismissError = announcementsVm::dismissError,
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
                                    onRefresh = announcementsVm::refresh,
                                    onSearchChange = announcementsVm::onSearchQueryChange,
                                    onToggleUnreadOnly = announcementsVm::toggleUnreadOnly,
                                    onMarkAllRead = announcementsVm::markAllRead,
                                    onOpenAnnouncement = onOpenAnnouncement,
                                    onDismissError = announcementsVm::dismissError,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding),
                                )
                            }
                        }
                    }

                    CourseSection.FORUMS -> {
                        val forumsVm = forumsViewModelProvider()
                        val forumsState by forumsVm.uiState.collectAsStateWithLifecycle()

                        LaunchedEffect(courseId) {
                            forumsVm.refreshIfStale()
                        }
                        LaunchedEffect(forumsState.singleForum != null) {
                            isSingleForumCourse = forumsState.singleForum != null
                        }
                        AppSnackbarEffect(forumsState.snackbarMessage, forumsVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                CourseSectionStandardTopBar(
                                    section = CourseSection.FORUMS,
                                    courseName = courseName,
                                    useWorkspace = useWorkspace,
                                    onNavigateBack = handleSectionBack,
                                    onOpenSwitcher = { showSectionSwitcher = true },
                                    onOpenInMoodle = { openInMoodleCustomTab(context, moodleCourseUrl) },
                                    actions = {
                                        IconButton(onClick = forumsVm::refresh) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh course forums")
                                        }
                                    },
                                )
                            },
                        ) { innerPadding ->
                            if (canShowTwoPane && forumsState.singleForum != null && forumDiscussionDetailPane != null) {
                                val listWidth = AdaptiveLayoutRules.listPaneWidthDp(workspaceWidthDp).dp
                                ListDetailPane(
                                    listWidth = listWidth,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                        .consumeWindowInsets(innerPadding),
                                    listPane = {
                                        com.betterbgu.app.feature.forums.CourseForumsTabContent(
                                            uiState = forumsState,
                                            onRefresh = forumsVm::refresh,
                                            onSearchChange = forumsVm::onSearchQueryChange,
                                            onOpenForum = onOpenForum,
                                            onOpenDiscussion = { discId -> selectedForumDiscussionId = discId },
                                            onLoadMoreSingleForum = forumsVm::loadMoreSingleForum,
                                            onOpenNotifySheet = forumsVm::openNotifySheet,
                                            onDismissNotifySheet = forumsVm::dismissNotifySheet,
                                            onSetNotifyMode = forumsVm::setForumNotifyMode,
                                            onDismissError = forumsVm::dismissError,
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
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding),
                                ) {
                                    com.betterbgu.app.feature.forums.CourseForumsTabContent(
                                        uiState = forumsState,
                                        onRefresh = forumsVm::refresh,
                                        onSearchChange = forumsVm::onSearchQueryChange,
                                        onOpenForum = onOpenForum,
                                        onOpenDiscussion = onOpenForumDiscussion,
                                        onLoadMoreSingleForum = forumsVm::loadMoreSingleForum,
                                        onOpenNotifySheet = forumsVm::openNotifySheet,
                                        onDismissNotifySheet = forumsVm::dismissNotifySheet,
                                        onSetNotifyMode = forumsVm::setForumNotifyMode,
                                        onDismissError = forumsVm::dismissError,
                                    )
                                }
                            }
                        }
                    }

                    CourseSection.ZOOM -> {
                        val zoomVm = zoomViewModelProvider()
                        val zoomState by zoomVm.uiState.collectAsStateWithLifecycle()
                        val zoomMoodleUrl = zoomState.primaryZoomActivityUrl?.takeIf { it.isNotBlank() }
                            ?: moodleCourseUrl

                        LaunchedEffect(courseId) {
                            zoomVm.refreshIfStale()
                        }
                        AppSnackbarEffect(zoomState.snackbarMessage, zoomVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                CourseSectionStandardTopBar(
                                    section = CourseSection.ZOOM,
                                    courseName = courseName,
                                    useWorkspace = useWorkspace,
                                    onNavigateBack = handleSectionBack,
                                    onOpenSwitcher = { showSectionSwitcher = true },
                                    onOpenInMoodle = { openInMoodleCustomTab(context, zoomMoodleUrl) },
                                    actions = {
                                        IconButton(onClick = zoomVm::refresh) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Zoom links")
                                        }
                                    },
                                )
                            },
                        ) { innerPadding ->
                            com.betterbgu.app.feature.zoom.CourseZoomContent(
                                uiState = zoomState,
                                onRefresh = zoomVm::refresh,
                                onSearchChange = zoomVm::onSearchQueryChange,
                                onToggleShowPast = zoomVm::toggleShowPastMeetings,
                                onShowSnackbar = zoomVm::showSnackbar,
                                onDismissError = zoomVm::dismissError,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
                            )
                        }
                    }

                    CourseSection.SYLLABUS -> {
                        val syllabusVm = syllabusViewModelProvider()
                        val syllabusState by syllabusVm.uiState.collectAsStateWithLifecycle()
                        val syllabusMoodleUrl = syllabusState.syllabusUrl?.takeIf { it.isNotBlank() }
                            ?: moodleCourseUrl

                        LaunchedEffect(courseId) {
                            syllabusVm.loadIfNeverSynced()
                        }
                        AppSnackbarEffect(syllabusState.snackbarMessage, syllabusVm::consumeSnackbar, snackbarHostState)

                        Scaffold(
                            contentWindowInsets = com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets(),
                            snackbarHost = { AppSnackbarHost(snackbarHostState) },
                            topBar = {
                                CourseSectionStandardTopBar(
                                    section = CourseSection.SYLLABUS,
                                    courseName = courseName,
                                    useWorkspace = useWorkspace,
                                    onNavigateBack = handleSectionBack,
                                    onOpenSwitcher = { showSectionSwitcher = true },
                                    onOpenInMoodle = { openInMoodleCustomTab(context, syllabusMoodleUrl) },
                                    actions = {
                                        IconButton(
                                            onClick = syllabusVm::refresh,
                                            enabled = !syllabusState.isRefreshing && !syllabusState.isSwitchingLanguage,
                                        ) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh syllabus")
                                        }
                                    },
                                )
                            },
                        ) { innerPadding ->
                            com.betterbgu.app.feature.syllabus.CourseSyllabusContent(
                                uiState = syllabusState,
                                moodleFallbackUrl = moodleCourseUrl,
                                onRefresh = syllabusVm::refresh,
                                onSelectLanguage = syllabusVm::selectLanguage,
                                onSelectStaffGroup = syllabusVm::selectStaffGroup,
                                onShowSnackbar = syllabusVm::showSnackbar,
                                onDismissError = syllabusVm::dismissError,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
                            )
                        }
                    }
                }
            }
        }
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseSectionStandardTopBar(
    section: CourseSection,
    courseName: String,
    useWorkspace: Boolean,
    onNavigateBack: () -> Unit,
    onOpenSwitcher: () -> Unit,
    onOpenInMoodle: () -> Unit,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    TopAppBar(
        title = {
            if (useWorkspace) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = section.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = section.label,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                com.betterbgu.app.feature.coursehub.CourseSectionTopBarTitle(
                    courseName = courseName,
                    activeSection = section,
                    onOpenSwitcher = onOpenSwitcher,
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
            actions()
            if (!useWorkspace) {
                IconButton(onClick = onOpenInMoodle) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Moodle")
                }
            }
        },
    )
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
                        label = {
                            val selected = uiState.selectedGroup
                            if (selected != null) BidiText(selected) else Text("Group")
                        },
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
                        label = {
                            val selected = uiState.selectedLecturer
                            if (selected != null) BidiText(selected) else Text("Lecturer")
                        },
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
    onRetryDownload: () -> Unit,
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
        shape = com.betterbgu.app.ui.theme.StudyCardShape,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(com.betterbgu.app.ui.theme.StudyCardShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (isSelectionMode) {
                    Icon(
                        imageVector = if (isSelected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                        contentDescription = if (isSelected) "Selected" else "Not selected",
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BidiText(
                    text = row.lecture.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Thumbnail with duration, dual badge, and progress bar
                val thumbContext = LocalContext.current
                Box(
                    modifier = Modifier
                        .width(116.dp)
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
                                    maxLines = 1,
                                    softWrap = false,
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
                                maxLines = 1,
                                softWrap = false,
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
                    val metaParts = listOf(row.lecture.lecturer, row.lecture.groupName)
                        .filter { it.isNotBlank() }
                    if (metaParts.isNotEmpty()) {
                        BidiText(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                maxLines = 1,
                                softWrap = false,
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
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    } ?: row.failedDownload?.let { failed ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BidiText(
                                text = failed.errorMessage?.takeIf { it.isNotBlank() } ?: "Download failed",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onRetryDownload,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    text = "Retry",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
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
}

private fun openInMoodleCustomTab(context: Context, url: String) {
    ExternalLinkOpener.openWebUrl(context, url)
}
