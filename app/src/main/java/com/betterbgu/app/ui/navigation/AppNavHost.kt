package com.betterbgu.app.ui.navigation

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.rememberCoroutineScope
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.files.CourseFileManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.navigation.NavHostController
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.security.AuthSessionState
import com.betterbgu.app.ui.theme.AppMotion
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.betterbgu.app.di.AppContainer
import com.betterbgu.app.feature.announcements.AllAnnouncementsScreen
import com.betterbgu.app.feature.announcements.AllAnnouncementsViewModel
import com.betterbgu.app.feature.announcements.AnnouncementDetailScreen
import com.betterbgu.app.feature.announcements.AnnouncementDetailViewModel
import com.betterbgu.app.feature.announcements.AnnouncementsViewModel
import com.betterbgu.app.feature.assignments.AssignmentDetailScreen
import com.betterbgu.app.feature.assignments.AssignmentDetailViewModel
import com.betterbgu.app.feature.assignments.CourseAssignmentsViewModel
import com.betterbgu.app.feature.auth.LoginScreen
import com.betterbgu.app.feature.auth.LoginViewModel
import com.betterbgu.app.feature.coursehub.CourseHubScreen
import com.betterbgu.app.feature.coursehub.CourseHubViewModel
import com.betterbgu.app.feature.coursehub.CourseSection
import com.betterbgu.app.feature.courses.CoursesScreen
import com.betterbgu.app.feature.courses.CoursesViewModel
import com.betterbgu.app.feature.downloads.DownloadsViewModel
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.feature.bgu4u.Bgu4uGradesScreen
import com.betterbgu.app.feature.bgu4u.Bgu4uViewModel
import com.betterbgu.app.feature.bgu4u.HistoricalDistributionSearchScreen
import com.betterbgu.app.feature.bgu4u.WhatIfCalculatorScreen
import com.betterbgu.app.feature.bgu4u.WhatIfCalculatorViewModel
import com.betterbgu.app.feature.exams.ExamsScreen
import com.betterbgu.app.feature.exams.ExamsViewModel
import com.betterbgu.app.feature.grades.CourseGradesViewModel
import com.betterbgu.app.feature.more.MoreScreen
import com.betterbgu.app.feature.overview.AcademicOverviewScreen
import com.betterbgu.app.feature.overview.AcademicOverviewViewModel
import com.betterbgu.app.feature.overview.DeadlineUrgencyRules
import com.betterbgu.app.feature.player.PlayerActivity
import com.betterbgu.app.feature.saved.SavedScreen
import com.betterbgu.app.feature.settings.ApiErrorLogsScreen
import com.betterbgu.app.feature.settings.SettingsScreen
import com.betterbgu.app.feature.settings.SettingsViewModel
import com.betterbgu.app.feature.videos.CourseVideosScreen
import com.betterbgu.app.feature.videos.CourseVideosViewModel
import com.betterbgu.app.feature.watchlist.WatchlistViewModel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

sealed interface DeepLinkRequest {
    data object OpenAllAnnouncements : DeepLinkRequest
    data object OpenWatchedForums : DeepLinkRequest
    data class OpenForumDiscussion(val discussionId: Long) : DeepLinkRequest
    data class OpenAssignmentDetail(val assignId: Long) : DeepLinkRequest
    data class OpenQuizDetail(val quizId: Long) : DeepLinkRequest
    data class OpenCourseAnnouncements(
        val courseId: Long,
        val discussionId: Long = -1L,
    ) : DeepLinkRequest
    data class OpenCourseGrades(val courseId: Long) : DeepLinkRequest
}

private object Routes {
    const val MAIN_TABS = "main_tabs"
    const val SETTINGS = "settings"
    const val EXAMS = "exams?highlightSemester={highlightSemester}&highlightExamId={highlightExamId}"
    const val BGU4U_GRADES = "bgu4u_grades"
    const val HISTORICAL_DISTRIBUTIONS = "historical_distributions"
    const val GPA_CALCULATOR = "gpa_calculator"
    const val ALL_ANNOUNCEMENTS = "all_announcements?tab={tab}"
    const val STORAGE_MANAGER = "storage_manager"
    const val API_ERROR_LOGS = "api_error_logs"
    const val COURSE_HUB = "course/{courseId}"
    const val COURSE_DETAILS = "course/{courseId}/details"
    const val COURSE_SECTION = "course/{courseId}/section/{section}"
    const val COURSE_PAGE_DETAIL = "course/{courseId}/page/{cmId}"
    const val ASSIGNMENT_DETAIL = "assignment/{assignId}?showCourseJump={showCourseJump}"
    const val QUIZ_DETAIL = "quiz/{quizId}?courseId={courseId}&showCourseJump={showCourseJump}"
    const val QUIZ_ATTEMPT_QUESTIONS = "quiz/{quizId}/attempt/{attemptId}?isReview={isReview}"
    const val ANNOUNCEMENT_DETAIL = "announcement/{discussionId}?showCourseJump={showCourseJump}"
    const val BGU_INBOX_DETAIL = "bgu_inbox/{messageId}"
    const val FORUM_DISCUSSIONS = "forum/{forumId}"
    const val FORUM_DISCUSSION_DETAIL = "forum_discussion/{discussionId}?showCourseJump={showCourseJump}"

    fun exams(highlightSemester: String? = null, highlightExamId: String? = null): String {
        if (highlightSemester.isNullOrBlank() || highlightExamId.isNullOrBlank()) return "exams"
        return "exams?highlightSemester=${android.net.Uri.encode(highlightSemester)}&highlightExamId=${android.net.Uri.encode(highlightExamId)}"
    }

    fun allAnnouncements(tab: Int = 0): String = "all_announcements?tab=$tab"

    fun courseHub(courseId: Long): String = "course/$courseId"

    fun courseDetails(courseId: Long): String = "course/$courseId/details"

    fun courseSection(courseId: Long, section: CourseSection): String =
        "course/$courseId/section/${section.routeKey}"

    fun coursePageDetail(courseId: Long, cmId: Long): String =
        "course/$courseId/page/$cmId"

    fun assignmentDetail(assignId: Long, showCourseJump: Boolean): String =
        "assignment/$assignId?showCourseJump=$showCourseJump"

    fun quizDetail(quizId: Long, courseId: Long = -1L, showCourseJump: Boolean = false): String =
        "quiz/$quizId?courseId=$courseId&showCourseJump=$showCourseJump"

    fun quizAttemptQuestions(quizId: Long, attemptId: Long, isReview: Boolean): String =
        "quiz/$quizId/attempt/$attemptId?isReview=$isReview"

    fun announcementDetail(discussionId: Long, showCourseJump: Boolean): String =
        "announcement/$discussionId?showCourseJump=$showCourseJump"

    fun bguInboxDetail(messageId: String): String =
        "bgu_inbox/${android.net.Uri.encode(messageId)}"

    fun forumDiscussions(forumId: Long): String = "forum/$forumId"

    fun forumDiscussionDetail(discussionId: Long, showCourseJump: Boolean): String =
        "forum_discussion/$discussionId?showCourseJump=$showCourseJump"
}

private fun MainTab.icon(selected: Boolean): ImageVector = when (this) {
    MainTab.COURSES -> if (selected) Icons.Filled.School else Icons.Outlined.School
    MainTab.CALENDAR -> if (selected) Icons.Filled.CalendarMonth else Icons.Outlined.CalendarMonth
    MainTab.SAVED -> if (selected) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
    MainTab.MORE -> if (selected) Icons.Filled.GridView else Icons.Outlined.GridView
}

@Composable
private fun MainTabIcon(
    tab: MainTab,
    selected: Boolean,
    urgentDeadlinesCount: Int,
) {
    if (tab == MainTab.CALENDAR && urgentDeadlinesCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ) {
                    Text(
                        text = if (urgentDeadlinesCount > 99) "99+" else urgentDeadlinesCount.toString(),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            },
        ) {
            Icon(imageVector = tab.icon(selected), contentDescription = tab.label)
        }
    } else {
        Icon(imageVector = tab.icon(selected), contentDescription = tab.label)
    }
}

@Composable
fun AppNavHost(
    appContainer: AppContainer,
    pendingDeepLink: DeepLinkRequest? = null,
    onDeepLinkConsumed: () -> Unit = {},
) {
    val authState by appContainer.authSessionController.sessionState.collectAsStateWithLifecycle()
    val authUiSessionVm: AuthUiSessionViewModel = viewModel()

    LaunchedEffect(authState) {
        authUiSessionVm.onAuthStateCommitted(authState)
    }

    LaunchedEffect(authState, pendingDeepLink) {
        if (authState is AuthSessionState.Unauthenticated && pendingDeepLink != null) {
            onDeepLinkConsumed()
        }
    }

    when (val state = authState) {
        AuthSessionState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        is AuthSessionState.Unauthenticated -> {
            key(state.loginSessionId) {
                val loginOwner = remember(state.loginSessionId) {
                    authUiSessionVm.loginStoreOwner(state.loginSessionId)
                }
                CompositionLocalProvider(LocalViewModelStoreOwner provides loginOwner) {
                    val loginViewModel: LoginViewModel = viewModel(
                        factory = LoginViewModel.Factory(
                            authManager = appContainer.authManager,
                            prefillPreviousUsername = state.expiredMessage != null,
                        ),
                    )
                    LoginScreen(
                        viewModel = loginViewModel,
                        sessionExpiredMessage = state.expiredMessage,
                    )
                }
            }
        }

        is AuthSessionState.Authenticated -> {
            key(state.sessionGeneration) {
                val authOwner = remember(state.sessionGeneration) {
                    authUiSessionVm.authenticatedStoreOwner(state.sessionGeneration)
                }
                CompositionLocalProvider(LocalViewModelStoreOwner provides authOwner) {
                    AuthenticatedNavHost(
                        appContainer = appContainer,
                        pendingDeepLink = pendingDeepLink,
                        onDeepLinkConsumed = onDeepLinkConsumed,
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedNavHost(
    appContainer: AppContainer,
    pendingDeepLink: DeepLinkRequest?,
    onDeepLinkConsumed: () -> Unit,
) {
    com.betterbgu.app.feature.updates.UpdateSheet()
    val navController = rememberNavController()
    val workspace = LocalWindowLayoutInfo.current.useCourseWorkspace
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pendingFiles = remember { mutableSetOf<String>() }
    val syncingCourses = remember { mutableSetOf<Long>() }
    val openLink: suspend (MoodleContentLink, Long?) -> Boolean = handler@{ link, courseId ->
        val source = navController.currentBackStackEntry
        val target = link.resolveTarget(appContainer, workspace, courseId) { id ->
            if (!syncingCourses.add(id)) return@handler true
            try {
                Toast.makeText(context, "Checking course files…", Toast.LENGTH_SHORT).show()
                val syncResult = appContainer.repository.refreshCourseFiles(id)
                if (syncResult.isFailure) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val msg = com.betterbgu.app.core.error.AppErrorMapper.message(
                        throwable = syncResult.exceptionOrNull(),
                        fallback = "Could not sync course files. Try again.",
                    )
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    return@handler true
                }
            } finally {
                syncingCourses.remove(id)
            }
        }
        if (source !== navController.currentBackStackEntry) return@handler true
        when (target) {
            null -> return@handler false
            is ContentTarget.Screen -> navController.navigate(target.route)
            is ContentTarget.Resource -> {
                val file = target.file
                val manager = appContainer.courseFileManager
                // Scrolling the tapped paragraph offscreen should not cancel the download.
                if (file.id !in manager.progressById.value && pendingFiles.add(file.id)) {
                    scope.launch {
                        try {
                            manager.openResource(context, file) { source === navController.currentBackStackEntry }
                        } finally {
                            pendingFiles.remove(file.id)
                        }
                    }
                }
            }
        }
        true
    }
    CompositionLocalProvider(LocalMoodleLinkHandler provides openLink) {
        AuthenticatedGraph(navController, appContainer, pendingDeepLink, onDeepLinkConsumed)
    }
}

internal val LocalMoodleLinkHandler = compositionLocalOf<suspend (MoodleContentLink, Long?) -> Boolean> {
    { _, _ -> false }
}

private suspend fun CourseFileManager.openResource(
    context: Context,
    file: CourseFileEntity,
    stillOnSource: () -> Boolean,
) {
    val ready = if (resolveExistingLocalFile(file) != null) {
        file
    } else {
        Toast.makeText(context, "Downloading file…", Toast.LENGTH_SHORT).show()
        downloadFile(file).getOrElse { err ->
            val msg = com.betterbgu.app.core.error.AppErrorMapper.message(
                throwable = err,
                fallback = "Could not download file.",
                source = com.betterbgu.app.core.error.ErrorSource.FILE,
            )
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            return
        }
    }
    if (stillOnSource()) {
        openLocalFile(context, ready).onFailure { err ->
            val msg = com.betterbgu.app.core.error.AppErrorMapper.message(
                throwable = err,
                fallback = "Saved offline, but could not open file.",
                source = com.betterbgu.app.core.error.ErrorSource.FILE,
            )
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }
}

private sealed interface ContentTarget {
    data class Screen(val route: String) : ContentTarget
    data class Resource(val file: CourseFileEntity) : ContentTarget
}

private suspend inline fun MoodleContentLink.resolveTarget(
    container: AppContainer,
    workspace: Boolean,
    courseId: Long?,
    syncFiles: (Long) -> Unit,
): ContentTarget? {
    val repository = container.repository
    val route = when (page) {
        MoodlePage.RESOURCE -> return resolveResourceLink(id, courseId, repository::getResourceByCmId, syncFiles)
            ?.let(ContentTarget::Resource)
        MoodlePage.ASSIGNMENT -> repository.getAssignmentIdByCmId(id)?.let {
            Routes.assignmentDetail(it, showCourseJump = true)
        }
        MoodlePage.QUIZ -> repository.getQuizByCmId(id)?.let {
            Routes.quizDetail(it.quizId, it.courseId, showCourseJump = true)
        }
        MoodlePage.COURSE -> repository.getCourse(id)?.let {
            if (workspace) Routes.courseSection(id, CourseSection.COURSE_PAGE) else Routes.courseHub(id)
        }
        MoodlePage.GRADES -> repository.getCourse(id)?.let {
            Routes.courseSection(id, CourseSection.GRADES)
        }
        MoodlePage.DISCUSSION -> when {
            repository.observeAnnouncement(id).first() != null -> Routes.announcementDetail(id, showCourseJump = true)
            repository.observeForumDiscussion(id).first() != null -> Routes.forumDiscussionDetail(id, showCourseJump = true)
            else -> null
        }
    }
    return route?.let(ContentTarget::Screen)
}

@Composable
private fun AuthenticatedGraph(
    navController: NavHostController,
    appContainer: AppContainer,
    pendingDeepLink: DeepLinkRequest?,
    onDeepLinkConsumed: () -> Unit,
) {
    val context = LocalContext.current
    val layoutInfo = LocalWindowLayoutInfo.current
    var allAnnouncementsTabSyncNonce by remember { mutableIntStateOf(0) }
    var requestedNotificationsTab by remember {
        mutableStateOf<com.betterbgu.app.feature.announcements.NotificationsHubTab?>(null)
    }

    fun openCourse(courseId: Long) {
        if (layoutInfo.useCourseWorkspace) {
            navController.navigate(Routes.courseSection(courseId, CourseSection.COURSE_PAGE))
        } else {
            navController.navigate(Routes.courseHub(courseId))
        }
    }

    LaunchedEffect(pendingDeepLink) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        when (link) {
            DeepLinkRequest.OpenAllAnnouncements -> {
                requestedNotificationsTab =
                    com.betterbgu.app.feature.announcements.NotificationsHubTab.ANNOUNCEMENTS
                allAnnouncementsTabSyncNonce++
                navController.navigate(Routes.allAnnouncements(tab = 0)) { launchSingleTop = true }
            }
            DeepLinkRequest.OpenWatchedForums -> {
                requestedNotificationsTab =
                    com.betterbgu.app.feature.announcements.NotificationsHubTab.WATCHED_FORUMS
                allAnnouncementsTabSyncNonce++
                navController.navigate(Routes.allAnnouncements(tab = 1)) { launchSingleTop = true }
            }
            is DeepLinkRequest.OpenForumDiscussion -> {
                navController.navigate(
                    Routes.forumDiscussionDetail(
                        discussionId = link.discussionId,
                        showCourseJump = true,
                    ),
                ) { launchSingleTop = true }
            }
            is DeepLinkRequest.OpenAssignmentDetail -> {
                navController.navigate(
                    Routes.assignmentDetail(
                        assignId = link.assignId,
                        showCourseJump = true,
                    ),
                ) { launchSingleTop = true }
            }
            is DeepLinkRequest.OpenQuizDetail -> {
                navController.navigate(
                    Routes.quizDetail(
                        quizId = link.quizId,
                        showCourseJump = true,
                    ),
                ) { launchSingleTop = true }
            }
            is DeepLinkRequest.OpenCourseAnnouncements -> {
                if (link.discussionId > 0L) {
                    navController.navigate(
                        Routes.announcementDetail(
                            discussionId = link.discussionId,
                            showCourseJump = true,
                        ),
                    ) { launchSingleTop = true }
                } else {
                    navController.navigate(Routes.courseSection(link.courseId, CourseSection.ANNOUNCEMENTS)) {
                        launchSingleTop = true
                    }
                }
            }
            is DeepLinkRequest.OpenCourseGrades -> {
                navController.navigate(Routes.courseSection(link.courseId, CourseSection.GRADES)) {
                    launchSingleTop = true
                }
            }
        }
        onDeepLinkConsumed()
    }

    val isTablet = !layoutInfo.isCompact
    val travelPx = with(LocalDensity.current) { AppMotion.travelDp(isTablet).roundToPx() }

    NavHost(
        navController = navController,
        startDestination = Routes.MAIN_TABS,
        // Material 3 Shared Axis X transitions with fixed dp travel over an opaque themed root canvas
        enterTransition = { AppMotion.screenEnter(travelPx) },
        exitTransition = { AppMotion.screenExit(travelPx) },
        popEnterTransition = { AppMotion.screenPopEnter(travelPx) },
        popExitTransition = { AppMotion.screenPopExit(travelPx, isTablet) },
        modifier = Modifier.fillMaxSize(),
    ) {
        composable(Routes.MAIN_TABS) {
            var selectedTab by rememberSaveable { mutableStateOf(MainTab.COURSES) }
            val saveableStateHolder = rememberSaveableStateHolder()
            val useRail = layoutInfo.useNavigationRail

            val urgentDeadlinesFlow = remember(appContainer) {
                combine(
                    appContainer.repository.observeAllAssignments(),
                    appContainer.repository.observeAllQuizzes(),
                ) { assignments, quizzes ->
                    DeadlineUrgencyRules.countUrgentDeadlines(
                        assignments = assignments,
                        quizzes = quizzes,
                        nowMs = System.currentTimeMillis(),
                    )
                }
            }
            val urgentDeadlinesCount by urgentDeadlinesFlow.collectAsStateWithLifecycle(initialValue = 0)

            val backTarget = MainTabNavigationRules.backTargetFromRootTab(selectedTab)
            BackHandler(enabled = backTarget != null) {
                backTarget?.let { selectedTab = it }
            }

            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (!useRail) {
                        NavigationBar {
                            MainTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { selectedTab = tab },
                                    icon = { MainTabIcon(tab, selected, urgentDeadlinesCount) },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding),
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxHeight(),
                        ) {
                            Spacer(modifier = Modifier.height(12.dp))
                            MainTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { selectedTab = tab },
                                    icon = { MainTabIcon(tab, selected, urgentDeadlinesCount) },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            NavigationRailItem(
                                selected = false,
                                onClick = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Settings,
                                        contentDescription = "Settings",
                                    )
                                },
                                label = {
                                    Text(
                                        text = "Settings",
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                },
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        VerticalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                    }

                    Crossfade(
                        targetState = selectedTab,
                        animationSpec = tween(AppMotion.STANDARD_FADE_MS),
                        label = "main_tab_crossfade",
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (useRail) {
                                    Modifier.consumeWindowInsets(
                                        WindowInsets.systemBars.only(WindowInsetsSides.Start),
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    ) { tab ->
                        saveableStateHolder.SaveableStateProvider(key = tab.name) {
                            when (tab) {
                                MainTab.COURSES -> {
                                    val coursesVm: CoursesViewModel = viewModel(
                                        factory = CoursesViewModel.Factory(
                                            repository = appContainer.repository,
                                            settingsRepository = appContainer.settingsRepository,
                                            mobittiRepository = appContainer.mobittiRepository,
                                        ),
                                    )
                                    if (selectedTab == MainTab.COURSES) {
                                        com.betterbgu.app.feature.updates.UpdateConsent()
                                    }
                                    CoursesScreen(
                                        viewModel = coursesVm,
                                        onOpenCourse = { courseId -> openCourse(courseId) },
                                        onOpenCourseDetails = { courseId ->
                                            navController.navigate(Routes.courseDetails(courseId))
                                        },
                                        onContinueWatchingClick = { item ->
                                            context.startActivity(
                                                PlayerActivity.createIntent(
                                                    context = context,
                                                    lectureId = item.lectureId,
                                                    courseId = item.courseId,
                                                    title = item.lectureTitle,
                                                    courseName = item.courseName,
                                                    isDualStream = item.isDualStream,
                                                    viewUrl = item.viewUrl,
                                                ),
                                            )
                                        },
                                        onOpenAllAnnouncements = {
                                            navController.navigate(Routes.allAnnouncements(tab = 0))
                                        },
                                        onOpenSettings = {
                                            navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                                        },
                                    )
                                }

                                MainTab.CALENDAR -> {
                                    val overviewVm: AcademicOverviewViewModel = viewModel(
                                        factory = AcademicOverviewViewModel.Factory(
                                            repository = appContainer.repository,
                                            settingsRepository = appContainer.settingsRepository,
                                            reminderScheduler = appContainer.assignmentReminderScheduler,
                                            gezerRepository = appContainer.gezerRepository,
                                            mobittiRepository = appContainer.mobittiRepository,
                                            examSyncCoordinator = appContainer.examSyncCoordinator,
                                        ),
                                    )
                                    AcademicOverviewScreen(
                                        viewModel = overviewVm,
                                        onOpenAssignment = { assignId ->
                                            navController.navigate(
                                                Routes.assignmentDetail(
                                                    assignId = assignId,
                                                    showCourseJump = true,
                                                ),
                                            )
                                        },
                                        onOpenQuiz = { quizId ->
                                            navController.navigate(
                                                Routes.quizDetail(
                                                    quizId = quizId,
                                                    showCourseJump = true,
                                                ),
                                            )
                                        },
                                        onOpenCourseGrades = { courseId ->
                                            navController.navigate(
                                                Routes.courseSection(courseId, CourseSection.GRADES),
                                            )
                                        },
                                        onOpenExamsScreen = { semesterTitle, examId ->
                                            navController.navigate(
                                                Routes.exams(
                                                    highlightSemester = semesterTitle,
                                                    highlightExamId = examId,
                                                ),
                                            ) { launchSingleTop = true }
                                        },
                                        assignmentDetailPane = { assignId ->
                                            EmbeddedAssignmentDetail(
                                                assignId = assignId,
                                                showCourseJump = true,
                                                appContainer = appContainer,
                                                onOpenCourse = { courseId -> openCourse(courseId) },
                                            )
                                        },
                                        quizDetailPane = { quizId ->
                                            EmbeddedQuizDetail(
                                                quizId = quizId,
                                                courseIdHint = -1L,
                                                showCourseJump = true,
                                                appContainer = appContainer,
                                                onOpenCourse = { courseId -> openCourse(courseId) },
                                                onOpenAttemptQuestions = { qId, attemptId, isReview ->
                                                    navController.navigate(
                                                        Routes.quizAttemptQuestions(qId, attemptId, isReview),
                                                    )
                                                },
                                            )
                                        },
                                    )
                                }

                                MainTab.SAVED -> {
                                    val watchlistVm: WatchlistViewModel = viewModel(
                                        factory = WatchlistViewModel.Factory(
                                            repository = appContainer.repository,
                                        ),
                                    )
                                    val downloadsVm: DownloadsViewModel = viewModel(
                                        factory = DownloadsViewModel.Factory(
                                            downloadCoordinator = appContainer.downloadCoordinator,
                                            mediaStoreExporter = appContainer.mediaStoreExporter,
                                            repository = appContainer.repository,
                                            courseFileManager = appContainer.courseFileManager,
                                        ),
                                    )
                                    SavedScreen(
                                        watchlistViewModel = watchlistVm,
                                        downloadsViewModel = downloadsVm,
                                        onPlayWatchlistVideo = { item ->
                                            context.startActivity(
                                                PlayerActivity.createIntent(
                                                    context = context,
                                                    lectureId = item.lectureId,
                                                    courseId = item.courseId,
                                                    title = item.lectureTitle,
                                                    courseName = item.courseName,
                                                    isDualStream = item.isDualStream,
                                                    viewUrl = item.viewUrl,
                                                ),
                                            )
                                        },
                                        onPlayDownload = { download ->
                                            context.startActivity(
                                                PlayerActivity.createIntent(
                                                    context = context,
                                                    lectureId = download.lectureId,
                                                    courseId = download.courseId,
                                                    title = download.title,
                                                    courseName = download.courseName,
                                                    isDualStream = false,
                                                ),
                                            )
                                        },
                                    )
                                }

                                MainTab.MORE -> {
                                    val activeCampus by appContainer.settingsRepository.activeHistoricalCampusFlow
                                        .collectAsStateWithLifecycle(initialValue = BguCampus.BEER_SHEVA)
                                    MoreScreen(
                                        activeCampus = activeCampus,
                                        onOpenExams = {
                                            navController.navigate(Routes.exams()) { launchSingleTop = true }
                                        },
                                        onOpenGrades = {
                                            navController.navigate(Routes.BGU4U_GRADES) { launchSingleTop = true }
                                        },
                                        onOpenHistoricalDistributions = {
                                            navController.navigate(Routes.HISTORICAL_DISTRIBUTIONS) {
                                                launchSingleTop = true
                                            }
                                        },
                                        onOpenWhatIfCalculator = {
                                            navController.navigate(Routes.GPA_CALCULATOR) {
                                                launchSingleTop = true
                                            }
                                        },
                                        onOpenSettings = {
                                            navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        composable(
            route = Routes.EXAMS,
            arguments = listOf(
                navArgument("highlightSemester") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("highlightExamId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val highlightSemester = backStackEntry.arguments?.getString("highlightSemester")
            val highlightExamId = backStackEntry.arguments?.getString("highlightExamId")
            val examsVm: ExamsViewModel = viewModel(
                factory = ExamsViewModel.Factory(
                    credentialStore = appContainer.credentialStore,
                    gezerRepository = appContainer.gezerRepository,
                    mobittiRepository = appContainer.mobittiRepository,
                    bgu4uRepository = appContainer.bgu4uRepository,
                    moodleRepository = appContainer.repository,
                    pdfManager = appContainer.gezerExamPdfManager,
                    examSyncCoordinator = appContainer.examSyncCoordinator,
                    initialHighlightSemester = highlightSemester,
                    initialHighlightExamId = highlightExamId,
                ),
            )
            val bgu4uVm: Bgu4uViewModel = viewModel(
                factory = Bgu4uViewModel.Factory(
                    credentialStore = appContainer.credentialStore,
                    bgu4uRepository = appContainer.bgu4uRepository,
                    moodleRepository = appContainer.repository,
                    gezerRepository = appContainer.gezerRepository,
                    settingsRepository = appContainer.settingsRepository,
                    catalogRepository = appContainer.bguCourseCatalogRepository,
                ),
            )
            ExamsScreen(
                viewModel = examsVm,
                bgu4uViewModel = bgu4uVm,
                onOpenCourse = { courseId -> openCourse(courseId) },
                onOpenSettings = {
                    navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(Routes.BGU4U_GRADES) {
            val bgu4uVm: Bgu4uViewModel = viewModel(
                factory = Bgu4uViewModel.Factory(
                    credentialStore = appContainer.credentialStore,
                    bgu4uRepository = appContainer.bgu4uRepository,
                    moodleRepository = appContainer.repository,
                    gezerRepository = appContainer.gezerRepository,
                    settingsRepository = appContainer.settingsRepository,
                    catalogRepository = appContainer.bguCourseCatalogRepository,
                ),
            )
            Bgu4uGradesScreen(
                viewModel = bgu4uVm,
                onOpenCourse = { courseId -> openCourse(courseId) },
                onOpenGezerExam = { semesterTitle, examId ->
                    navController.navigate(Routes.exams(semesterTitle, examId))
                },
                onOpenWhatIfCalculator = {
                    navController.navigate(Routes.GPA_CALCULATOR) { launchSingleTop = true }
                },
                onOpenSettings = {
                    navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(Routes.GPA_CALCULATOR) {
            val whatIfVm: WhatIfCalculatorViewModel = viewModel(
                factory = WhatIfCalculatorViewModel.Factory(
                    credentialStore = appContainer.credentialStore,
                    bgu4uRepository = appContainer.bgu4uRepository,
                    whatIfRepository = appContainer.whatIfRepository,
                    moodleRepository = appContainer.repository,
                    gezerRepository = appContainer.gezerRepository,
                    settingsRepository = appContainer.settingsRepository,
                    catalogRepository = appContainer.bguCourseCatalogRepository,
                ),
            )
            WhatIfCalculatorScreen(
                viewModel = whatIfVm,
                onOpenSettings = {
                    navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(Routes.HISTORICAL_DISTRIBUTIONS) {
            val bgu4uVm: Bgu4uViewModel = viewModel(
                factory = Bgu4uViewModel.Factory(
                    credentialStore = appContainer.credentialStore,
                    bgu4uRepository = appContainer.bgu4uRepository,
                    moodleRepository = appContainer.repository,
                    gezerRepository = appContainer.gezerRepository,
                    settingsRepository = appContainer.settingsRepository,
                    catalogRepository = appContainer.bguCourseCatalogRepository,
                ),
            )
            HistoricalDistributionSearchScreen(
                bgu4uViewModel = bgu4uVm,
                onNavigateBack = { navController.popBackStack() },
                onOpenSettings = {
                    navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                },
            )
        }

        composable(Routes.SETTINGS) {
            val settingsVm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    settingsRepository = appContainer.settingsRepository,
                    credentialStore = appContainer.credentialStore,
                    authManager = appContainer.authManager,
                    gezerRepository = appContainer.gezerRepository,
                    repository = appContainer.repository,
                    apiErrorLogger = appContainer.apiErrorLogger,
                    notificationScheduler = appContainer.announcementNotificationScheduler,
                    assignmentReminderScheduler = appContainer.assignmentReminderScheduler,
                    downloadCoordinator = appContainer.downloadCoordinator,
                    storageManager = appContainer.storageManager,
                    signOutCoordinator = appContainer.signOutCoordinator,
                ),
            )
            SettingsScreen(
                viewModel = settingsVm,
                onOpenStorageManager = { navController.navigate(Routes.STORAGE_MANAGER) },
                onOpenApiErrorLogs = { navController.navigate(Routes.API_ERROR_LOGS) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

            composable(
                route = Routes.ASSIGNMENT_DETAIL,
                arguments = listOf(
                    navArgument("assignId") { type = NavType.LongType },
                    navArgument("showCourseJump") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { backStackEntry ->
                val assignId = backStackEntry.arguments?.getLong("assignId") ?: return@composable
                val showCourseJump = backStackEntry.arguments?.getBoolean("showCourseJump") ?: false
                val detailVm: AssignmentDetailViewModel = viewModel(
                    key = "assignment_detail_$assignId",
                    factory = AssignmentDetailViewModel.Factory(
                        assignId = assignId,
                        repository = appContainer.repository,
                        attachmentOpener = appContainer.attachmentOpener,
                    ),
                )
                AssignmentDetailScreen(
                    viewModel = detailVm,
                    showCourseJump = showCourseJump,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenCourse = { courseId -> openCourse(courseId) },
                )
            }

            composable(
                route = Routes.QUIZ_DETAIL,
                arguments = listOf(
                    navArgument("quizId") { type = NavType.LongType },
                    navArgument("courseId") {
                        type = NavType.LongType
                        defaultValue = -1L
                    },
                    navArgument("showCourseJump") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { backStackEntry ->
                val quizId = backStackEntry.arguments?.getLong("quizId") ?: return@composable
                val courseIdHint = backStackEntry.arguments?.getLong("courseId") ?: -1L
                val showCourseJump = backStackEntry.arguments?.getBoolean("showCourseJump") ?: false
                val detailVm: com.betterbgu.app.feature.quizzes.QuizDetailViewModel = viewModel(
                    key = "quiz_detail_$quizId",
                    factory = com.betterbgu.app.feature.quizzes.QuizDetailViewModel.Factory(
                        quizId = quizId,
                        courseIdHint = courseIdHint,
                        repository = appContainer.repository,
                        attachmentOpener = appContainer.attachmentOpener,
                    ),
                )
                com.betterbgu.app.feature.quizzes.QuizDetailScreen(
                    viewModel = detailVm,
                    showCourseJump = showCourseJump,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenCourse = { courseId -> openCourse(courseId) },
                    onOpenAttemptQuestions = { qId, attemptId, isReview ->
                        navController.navigate(Routes.quizAttemptQuestions(qId, attemptId, isReview))
                    },
                )
            }

            composable(
                route = Routes.QUIZ_ATTEMPT_QUESTIONS,
                arguments = listOf(
                    navArgument("quizId") { type = NavType.LongType },
                    navArgument("attemptId") { type = NavType.LongType },
                    navArgument("isReview") {
                        type = NavType.BoolType
                        defaultValue = true
                    },
                ),
            ) { backStackEntry ->
                val quizId = backStackEntry.arguments?.getLong("quizId") ?: return@composable
                val attemptId = backStackEntry.arguments?.getLong("attemptId") ?: return@composable
                val isReview = backStackEntry.arguments?.getBoolean("isReview") ?: true
                val attemptVm: com.betterbgu.app.feature.quizzes.QuizAttemptQuestionsViewModel = viewModel(
                    key = "quiz_attempt_${quizId}_${attemptId}_$isReview",
                    factory = com.betterbgu.app.feature.quizzes.QuizAttemptQuestionsViewModel.Factory(
                        quizId = quizId,
                        attemptId = attemptId,
                        isReview = isReview,
                        repository = appContainer.repository,
                    ),
                )
                com.betterbgu.app.feature.quizzes.QuizAttemptQuestionsScreen(
                    viewModel = attemptVm,
                    onNavigateBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.ALL_ANNOUNCEMENTS,
                arguments = listOf(
                    navArgument("tab") {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                ),
            ) { backStackEntry ->
                val tabArg = backStackEntry.arguments?.getInt("tab") ?: 0
                val initialTab = when (tabArg) {
                    1 -> com.betterbgu.app.feature.announcements.NotificationsHubTab.WATCHED_FORUMS
                    2 -> com.betterbgu.app.feature.announcements.NotificationsHubTab.BGU_INBOX
                    else -> com.betterbgu.app.feature.announcements.NotificationsHubTab.ANNOUNCEMENTS
                }
                val allVm: AllAnnouncementsViewModel = viewModel(
                    key = "all_notifications_$tabArg",
                    factory = AllAnnouncementsViewModel.Factory(
                        repository = appContainer.repository,
                        mobittiRepository = appContainer.mobittiRepository,
                        initialTab = initialTab,
                    ),
                )
                LaunchedEffect(allAnnouncementsTabSyncNonce) {
                    val targetTab = requestedNotificationsTab ?: return@LaunchedEffect
                    if (allAnnouncementsTabSyncNonce > 0) {
                        allVm.selectTab(targetTab)
                        requestedNotificationsTab = null
                    }
                }
                AllAnnouncementsScreen(
                    viewModel = allVm,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenAnnouncement = { discussionId ->
                        navController.navigate(
                            Routes.announcementDetail(
                                discussionId = discussionId,
                                showCourseJump = true,
                            ),
                        )
                    },
                    onOpenForumDiscussion = { discussionId ->
                        navController.navigate(
                            Routes.forumDiscussionDetail(
                                discussionId = discussionId,
                                showCourseJump = true,
                            ),
                        )
                    },
                    onOpenBguInboxMessage = { messageId ->
                        navController.navigate(Routes.bguInboxDetail(messageId))
                    },
                    announcementDetailPane = { discussionId ->
                        EmbeddedAnnouncementDetail(
                            discussionId = discussionId,
                            showCourseJump = true,
                            appContainer = appContainer,
                            onOpenCourse = { courseId -> openCourse(courseId) },
                        )
                    },
                    forumDiscussionDetailPane = { discussionId ->
                        EmbeddedForumDiscussionDetail(
                            discussionId = discussionId,
                            showCourseJump = true,
                            appContainer = appContainer,
                            onOpenCourse = { courseId ->
                                navController.navigate(Routes.courseSection(courseId, CourseSection.FORUMS))
                            },
                        )
                    },
                    bguInboxDetailPane = { messageId ->
                        com.betterbgu.app.feature.announcements.BguInboxMessageDetailScreen(
                            messageId = messageId,
                            mobittiRepository = appContainer.mobittiRepository,
                            onNavigateBack = {},
                            isEmbedded = true,
                        )
                    },
                )
            }

            composable(
                route = Routes.BGU_INBOX_DETAIL,
                arguments = listOf(
                    navArgument("messageId") { type = NavType.StringType },
                ),
            ) { backStackEntry ->
                val messageId = backStackEntry.arguments?.getString("messageId") ?: return@composable
                com.betterbgu.app.feature.announcements.BguInboxMessageDetailScreen(
                    messageId = messageId,
                    mobittiRepository = appContainer.mobittiRepository,
                    onNavigateBack = { navController.popBackStack() },
                    isEmbedded = false,
                )
            }

            composable(
                route = Routes.ANNOUNCEMENT_DETAIL,
                arguments = listOf(
                    navArgument("discussionId") { type = NavType.LongType },
                    navArgument("showCourseJump") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { backStackEntry ->
                val discussionId = backStackEntry.arguments?.getLong("discussionId") ?: return@composable
                val showCourseJump = backStackEntry.arguments?.getBoolean("showCourseJump") ?: false
                val detailVm: AnnouncementDetailViewModel = viewModel(
                    key = "announcement_detail_$discussionId",
                    factory = AnnouncementDetailViewModel.Factory(
                        discussionId = discussionId,
                        repository = appContainer.repository,
                        attachmentOpener = appContainer.attachmentOpener,
                    ),
                )
                AnnouncementDetailScreen(
                    viewModel = detailVm,
                    showCourseJumpButton = showCourseJump,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenCourse = { courseId -> openCourse(courseId) },
                )
            }

            composable(
                route = Routes.FORUM_DISCUSSIONS,
                arguments = listOf(
                    navArgument("forumId") { type = NavType.LongType },
                ),
            ) { backStackEntry ->
                val forumId = backStackEntry.arguments?.getLong("forumId") ?: return@composable
                val forumVm: com.betterbgu.app.feature.forums.ForumDiscussionsViewModel = viewModel(
                    key = "forum_discussions_$forumId",
                    factory = com.betterbgu.app.feature.forums.ForumDiscussionsViewModel.Factory(
                        forumId = forumId,
                        repository = appContainer.repository,
                        settingsRepository = appContainer.settingsRepository,
                        notificationScheduler = appContainer.announcementNotificationScheduler,
                    ),
                )
                com.betterbgu.app.feature.forums.ForumDiscussionsScreen(
                    viewModel = forumVm,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenDiscussion = { discussionId ->
                        navController.navigate(
                            Routes.forumDiscussionDetail(
                                discussionId = discussionId,
                                showCourseJump = false,
                            ),
                        )
                    },
                    forumDiscussionDetailPane = { discussionId ->
                        EmbeddedForumDiscussionDetail(
                            discussionId = discussionId,
                            showCourseJump = false,
                            appContainer = appContainer,
                            onOpenCourse = { courseId ->
                                navController.navigate(Routes.courseSection(courseId, CourseSection.FORUMS))
                            },
                        )
                    },
                )
            }

            composable(
                route = Routes.FORUM_DISCUSSION_DETAIL,
                arguments = listOf(
                    navArgument("discussionId") { type = NavType.LongType },
                    navArgument("showCourseJump") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { backStackEntry ->
                val discussionId = backStackEntry.arguments?.getLong("discussionId") ?: return@composable
                val showCourseJump = backStackEntry.arguments?.getBoolean("showCourseJump") ?: false
                val detailVm: com.betterbgu.app.feature.forums.ForumDiscussionDetailViewModel = viewModel(
                    key = "forum_discussion_detail_$discussionId",
                    factory = com.betterbgu.app.feature.forums.ForumDiscussionDetailViewModel.Factory(
                        discussionId = discussionId,
                        repository = appContainer.repository,
                        attachmentOpener = appContainer.attachmentOpener,
                        settingsRepository = appContainer.settingsRepository,
                        notificationScheduler = appContainer.announcementNotificationScheduler,
                    ),
                )
                com.betterbgu.app.feature.forums.ForumDiscussionDetailScreen(
                    viewModel = detailVm,
                    showCourseJumpButton = showCourseJump,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenCourse = { courseId ->
                        navController.navigate(Routes.courseSection(courseId, CourseSection.FORUMS))
                    },
                )
            }

            composable(
                route = Routes.COURSE_HUB,
                arguments = listOf(
                    navArgument("courseId") { type = NavType.LongType },
                ),
            ) { backStackEntry ->
                val courseId = backStackEntry.arguments?.getLong("courseId") ?: return@composable
                val hubVm: CourseHubViewModel = viewModel(
                    key = "course_hub_$courseId",
                    factory = CourseHubViewModel.Factory(
                        courseId = courseId,
                        repository = appContainer.repository,
                        settingsRepository = appContainer.settingsRepository,
                        reminderScheduler = appContainer.assignmentReminderScheduler,
                        gezerRepository = appContainer.gezerRepository,
                        mobittiRepository = appContainer.mobittiRepository,
                        bgu4uRepository = appContainer.bgu4uRepository,
                        examSyncCoordinator = appContainer.examSyncCoordinator,
                    ),
                )
                CourseHubScreen(
                    courseId = courseId,
                    viewModel = hubVm,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenSection = { section ->
                        navController.navigate(Routes.courseSection(courseId, section))
                    },
                    onOpenAssignment = { assignId ->
                        navController.navigate(
                            Routes.assignmentDetail(
                                assignId = assignId,
                                showCourseJump = false,
                            ),
                        )
                    },
                    onOpenCourseDetails = {
                        navController.navigate(Routes.courseDetails(courseId))
                    },
                )
            }

            composable(
                route = Routes.COURSE_DETAILS,
                arguments = listOf(
                    navArgument("courseId") { type = NavType.LongType },
                ),
            ) { backStackEntry ->
                val courseId = backStackEntry.arguments?.getLong("courseId") ?: return@composable
                val detailsVm: com.betterbgu.app.feature.coursehub.CourseDetailsViewModel = viewModel(
                    key = "course_details_$courseId",
                    factory = com.betterbgu.app.feature.coursehub.CourseDetailsViewModel.Factory(
                        courseId = courseId,
                        repository = appContainer.repository,
                    ),
                )
                com.betterbgu.app.feature.coursehub.CourseDetailsScreen(
                    courseId = courseId,
                    viewModel = detailsVm,
                    onNavigateBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.COURSE_SECTION,
                arguments = listOf(
                    navArgument("courseId") { type = NavType.LongType },
                    navArgument("section") {
                        type = NavType.StringType
                        defaultValue = CourseSection.COURSE_PAGE.routeKey
                    },
                ),
            ) { backStackEntry ->
                val courseId = backStackEntry.arguments?.getLong("courseId") ?: return@composable
                val section = CourseSection.fromRouteKey(backStackEntry.arguments?.getString("section"))

                val hubVm: CourseHubViewModel = viewModel(
                    key = "course_hub_section_$courseId",
                    factory = CourseHubViewModel.Factory(
                        courseId = courseId,
                        repository = appContainer.repository,
                        settingsRepository = appContainer.settingsRepository,
                        reminderScheduler = appContainer.assignmentReminderScheduler,
                        gezerRepository = appContainer.gezerRepository,
                        mobittiRepository = appContainer.mobittiRepository,
                        bgu4uRepository = appContainer.bgu4uRepository,
                        examSyncCoordinator = appContainer.examSyncCoordinator,
                    ),
                )
                val hasCourseHubBelow =
                    navController.previousBackStackEntry?.destination?.route == Routes.COURSE_HUB
                val backAction = com.betterbgu.app.feature.coursehub.CourseHubRules.resolveCourseSectionBackAction(
                    useWorkspace = layoutInfo.useCourseWorkspace,
                    hasCourseHubBelow = hasCourseHubBelow,
                )
                val openCourseHub: () -> Unit = {
                    if (navController.previousBackStackEntry?.destination?.route == Routes.COURSE_HUB) {
                        navController.popBackStack()
                    } else {
                        navController.navigate(Routes.courseHub(courseId)) {
                            popUpTo(Routes.COURSE_SECTION) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
                val handleCourseSectionBack: () -> Unit = {
                    when (backAction) {
                        com.betterbgu.app.feature.coursehub.CourseSectionBackAction.POP_BACK_STACK -> {
                            navController.popBackStack()
                        }
                        com.betterbgu.app.feature.coursehub.CourseSectionBackAction.EXIT_PAST_COURSE_HUB -> {
                            navController.popBackStack(Routes.COURSE_HUB, inclusive = true)
                        }
                        com.betterbgu.app.feature.coursehub.CourseSectionBackAction.NAVIGATE_TO_COURSE_HUB -> {
                            openCourseHub()
                        }
                    }
                }
                androidx.activity.compose.BackHandler(
                    enabled = backAction != com.betterbgu.app.feature.coursehub.CourseSectionBackAction.POP_BACK_STACK,
                ) {
                    handleCourseSectionBack()
                }

                CourseVideosScreen(
                    courseId = courseId,
                    section = section,
                    hubViewModel = hubVm,
                    coursePageViewModelProvider = {
                        viewModel(
                            key = "course_page_$courseId",
                            factory = com.betterbgu.app.feature.coursepage.CoursePageViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                                courseFileManager = appContainer.courseFileManager,
                            ),
                        )
                    },
                    videosViewModelProvider = {
                        viewModel(
                            key = "course_videos_$courseId",
                            factory = CourseVideosViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                                downloadCoordinator = appContainer.downloadCoordinator,
                                mediaStoreExporter = appContainer.mediaStoreExporter,
                            ),
                        )
                    },
                    filesViewModelProvider = {
                        viewModel(
                            key = "course_files_$courseId",
                            factory = com.betterbgu.app.feature.files.CourseFilesViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                                courseFileManager = appContainer.courseFileManager,
                                downloadCoordinator = appContainer.downloadCoordinator,
                            ),
                        )
                    },
                    assignmentsViewModelProvider = {
                        viewModel(
                            key = "course_assignments_$courseId",
                            factory = CourseAssignmentsViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                                settingsRepository = appContainer.settingsRepository,
                                reminderScheduler = appContainer.assignmentReminderScheduler,
                            ),
                        )
                    },
                    quizzesViewModelProvider = {
                        viewModel(
                            key = "course_quizzes_$courseId",
                            factory = com.betterbgu.app.feature.quizzes.CourseQuizzesViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                                settingsRepository = appContainer.settingsRepository,
                                reminderScheduler = appContainer.assignmentReminderScheduler,
                            ),
                        )
                    },
                    gradesViewModelProvider = {
                        viewModel(
                            key = "course_grades_$courseId",
                            factory = CourseGradesViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                                credentialStore = appContainer.credentialStore,
                                gezerRepository = appContainer.gezerRepository,
                                mobittiRepository = appContainer.mobittiRepository,
                                bgu4uRepository = appContainer.bgu4uRepository,
                                pdfManager = appContainer.gezerExamPdfManager,
                                examSyncCoordinator = appContainer.examSyncCoordinator,
                            ),
                        )
                    },
                    bgu4uViewModelProvider = {
                        viewModel(
                            key = "course_bgu4u_$courseId",
                            factory = Bgu4uViewModel.Factory(
                                credentialStore = appContainer.credentialStore,
                                bgu4uRepository = appContainer.bgu4uRepository,
                                moodleRepository = appContainer.repository,
                                gezerRepository = appContainer.gezerRepository,
                                settingsRepository = appContainer.settingsRepository,
                                catalogRepository = appContainer.bguCourseCatalogRepository,
                            ),
                        )
                    },
                    announcementsViewModelProvider = {
                        viewModel(
                            key = "course_announcements_$courseId",
                            factory = AnnouncementsViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                            ),
                        )
                    },
                    forumsViewModelProvider = {
                        viewModel(
                            key = "course_forums_$courseId",
                            factory = com.betterbgu.app.feature.forums.CourseForumsViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                                settingsRepository = appContainer.settingsRepository,
                                notificationScheduler = appContainer.announcementNotificationScheduler,
                            ),
                        )
                    },
                    zoomViewModelProvider = {
                        viewModel(
                            key = "course_zoom_$courseId",
                            factory = com.betterbgu.app.feature.zoom.CourseZoomViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                            ),
                        )
                    },
                    syllabusViewModelProvider = {
                        viewModel(
                            key = "course_syllabus_$courseId",
                            factory = com.betterbgu.app.feature.syllabus.CourseSyllabusViewModel.Factory(
                                courseId = courseId,
                                repository = appContainer.repository,
                            ),
                        )
                    },
                    onNavigateBack = handleCourseSectionBack,
                    onOpenCourseHub = openCourseHub,
                    onOpenCourseDetails = {
                        navController.navigate(Routes.courseDetails(courseId))
                    },
                    onOpenCoursePageDetail = { cmId ->
                        navController.navigate(Routes.coursePageDetail(courseId, cmId))
                    },
                    onPlayLecture = { lecture, courseName ->
                        context.startActivity(
                            PlayerActivity.createIntent(
                                context = context,
                                lectureId = lecture.id,
                                courseId = lecture.courseId,
                                title = lecture.title,
                                courseName = courseName,
                                isDualStream = lecture.isDualStream,
                                viewUrl = lecture.viewUrl,
                            ),
                        )
                    },
                    onOpenAssignment = { assignId ->
                        navController.navigate(
                            Routes.assignmentDetail(
                                assignId = assignId,
                                showCourseJump = false,
                            ),
                        )
                    },
                    onOpenQuiz = { quizId ->
                        navController.navigate(
                            Routes.quizDetail(
                                quizId = quizId,
                                courseId = courseId,
                                showCourseJump = false,
                            ),
                        )
                    },
                    onOpenAnnouncement = { discussionId ->
                        navController.navigate(
                            Routes.announcementDetail(
                                discussionId = discussionId,
                                showCourseJump = false,
                            ),
                        )
                    },
                    onOpenForum = { forumId ->
                        navController.navigate(Routes.forumDiscussions(forumId))
                    },
                    onOpenForumDiscussion = { discussionId ->
                        navController.navigate(
                            Routes.forumDiscussionDetail(
                                discussionId = discussionId,
                                showCourseJump = false,
                            ),
                        )
                    },
                    onOpenExams = {
                        navController.navigate(Routes.exams()) { launchSingleTop = true }
                    },
                    onOpenGezerExam = { semesterTitle, examId ->
                        navController.navigate(
                            Routes.exams(
                                highlightSemester = semesterTitle,
                                highlightExamId = examId,
                            ),
                        )
                    },
                    onOpenSettings = {
                        navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                    },
                    assignmentDetailPane = { assignId ->
                        EmbeddedAssignmentDetail(
                            assignId = assignId,
                            showCourseJump = false,
                            appContainer = appContainer,
                            onOpenCourse = { cid -> openCourse(cid) },
                        )
                    },
                    quizDetailPane = { quizId ->
                        EmbeddedQuizDetail(
                            quizId = quizId,
                            courseIdHint = courseId,
                            showCourseJump = false,
                            appContainer = appContainer,
                            onOpenCourse = { cid -> openCourse(cid) },
                            onOpenAttemptQuestions = { qId, attemptId, isReview ->
                                navController.navigate(
                                    Routes.quizAttemptQuestions(qId, attemptId, isReview),
                                )
                            },
                        )
                    },
                    announcementDetailPane = { discussionId ->
                        EmbeddedAnnouncementDetail(
                            discussionId = discussionId,
                            showCourseJump = false,
                            appContainer = appContainer,
                            onOpenCourse = { cid -> openCourse(cid) },
                        )
                    },
                    forumDiscussionDetailPane = { discussionId ->
                        EmbeddedForumDiscussionDetail(
                            discussionId = discussionId,
                            showCourseJump = false,
                            appContainer = appContainer,
                            onOpenCourse = { cid ->
                                navController.navigate(Routes.courseSection(cid, CourseSection.FORUMS))
                            },
                        )
                    },
                )
            }

            composable(
                route = Routes.COURSE_PAGE_DETAIL,
                arguments = listOf(
                    navArgument("courseId") { type = NavType.LongType },
                    navArgument("cmId") { type = NavType.LongType },
                ),
            ) { backStackEntry ->
                val courseId = backStackEntry.arguments?.getLong("courseId") ?: return@composable
                val cmId = backStackEntry.arguments?.getLong("cmId") ?: return@composable
                val pageDetailVm: com.betterbgu.app.feature.coursepage.CoursePageDetailViewModel = viewModel(
                    key = "course_page_detail_${courseId}_$cmId",
                    factory = com.betterbgu.app.feature.coursepage.CoursePageDetailViewModel.Factory(
                        courseId = courseId,
                        cmId = cmId,
                        repository = appContainer.repository,
                    ),
                )
                com.betterbgu.app.feature.coursepage.CoursePageDetailScreen(
                    viewModel = pageDetailVm,
                    onNavigateBack = { navController.popBackStack() },
                )
            }

            composable(Routes.STORAGE_MANAGER) {
                val storageVm: com.betterbgu.app.feature.settings.StorageManagerViewModel = viewModel(
                    factory = com.betterbgu.app.feature.settings.StorageManagerViewModel.Factory(
                        repository = appContainer.repository,
                        downloadCoordinator = appContainer.downloadCoordinator,
                        storageManager = appContainer.storageManager,
                    ),
                )
                com.betterbgu.app.feature.settings.StorageManagerScreen(
                    viewModel = storageVm,
                    onNavigateBack = { navController.popBackStack() },
                )
            }

            composable(Routes.API_ERROR_LOGS) {
                val settingsVm: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.Factory(
                        settingsRepository = appContainer.settingsRepository,
                        credentialStore = appContainer.credentialStore,
                        authManager = appContainer.authManager,
                        gezerRepository = appContainer.gezerRepository,
                        repository = appContainer.repository,
                        apiErrorLogger = appContainer.apiErrorLogger,
                        notificationScheduler = appContainer.announcementNotificationScheduler,
                        assignmentReminderScheduler = appContainer.assignmentReminderScheduler,
                        downloadCoordinator = appContainer.downloadCoordinator,
                        storageManager = appContainer.storageManager,
                        signOutCoordinator = appContainer.signOutCoordinator,
                    ),
                )
                val uiState by settingsVm.uiState.collectAsStateWithLifecycle()
                ApiErrorLogsScreen(
                    logs = uiState.apiErrorLogs,
                    onClearAll = settingsVm::clearApiErrorLogs,
                    onNavigateBack = { navController.popBackStack() },
                )
            }
    }
}

@Composable
private fun EmbeddedAssignmentDetail(
    assignId: Long,
    showCourseJump: Boolean,
    appContainer: AppContainer,
    onOpenCourse: (Long) -> Unit,
) {
    key(assignId) {
        val detailVm: AssignmentDetailViewModel = viewModel(
            key = "embedded_assignment_$assignId",
            factory = AssignmentDetailViewModel.Factory(
                assignId = assignId,
                repository = appContainer.repository,
                attachmentOpener = appContainer.attachmentOpener,
            ),
        )
        AssignmentDetailScreen(
            viewModel = detailVm,
            showCourseJump = showCourseJump,
            onNavigateBack = {},
            onOpenCourse = onOpenCourse,
            isEmbedded = true,
        )
    }
}

@Composable
private fun EmbeddedAnnouncementDetail(
    discussionId: Long,
    showCourseJump: Boolean,
    appContainer: AppContainer,
    onOpenCourse: (Long) -> Unit,
) {
    key(discussionId) {
        val detailVm: AnnouncementDetailViewModel = viewModel(
            key = "embedded_announcement_$discussionId",
            factory = AnnouncementDetailViewModel.Factory(
                discussionId = discussionId,
                repository = appContainer.repository,
                attachmentOpener = appContainer.attachmentOpener,
            ),
        )
        AnnouncementDetailScreen(
            viewModel = detailVm,
            showCourseJumpButton = showCourseJump,
            onNavigateBack = {},
            onOpenCourse = onOpenCourse,
            isEmbedded = true,
        )
    }
}

@Composable
private fun EmbeddedForumDiscussionDetail(
    discussionId: Long,
    showCourseJump: Boolean,
    appContainer: AppContainer,
    onOpenCourse: (Long) -> Unit,
) {
    key(discussionId) {
        val detailVm: com.betterbgu.app.feature.forums.ForumDiscussionDetailViewModel = viewModel(
            key = "embedded_forum_discussion_$discussionId",
            factory = com.betterbgu.app.feature.forums.ForumDiscussionDetailViewModel.Factory(
                discussionId = discussionId,
                repository = appContainer.repository,
                attachmentOpener = appContainer.attachmentOpener,
                settingsRepository = appContainer.settingsRepository,
                notificationScheduler = appContainer.announcementNotificationScheduler,
            ),
        )
        com.betterbgu.app.feature.forums.ForumDiscussionDetailScreen(
            viewModel = detailVm,
            showCourseJumpButton = showCourseJump,
            onNavigateBack = {},
            onOpenCourse = onOpenCourse,
            isEmbedded = true,
        )
    }
}

@Composable
private fun EmbeddedQuizDetail(
    quizId: Long,
    courseIdHint: Long,
    showCourseJump: Boolean,
    appContainer: AppContainer,
    onOpenCourse: (Long) -> Unit,
    onOpenAttemptQuestions: (quizId: Long, attemptId: Long, isReview: Boolean) -> Unit,
) {
    key(quizId) {
        val detailVm: com.betterbgu.app.feature.quizzes.QuizDetailViewModel = viewModel(
            key = "embedded_quiz_$quizId",
            factory = com.betterbgu.app.feature.quizzes.QuizDetailViewModel.Factory(
                quizId = quizId,
                courseIdHint = courseIdHint,
                repository = appContainer.repository,
                attachmentOpener = appContainer.attachmentOpener,
            ),
        )
        com.betterbgu.app.feature.quizzes.QuizDetailScreen(
            viewModel = detailVm,
            showCourseJump = showCourseJump,
            onNavigateBack = {},
            onOpenCourse = onOpenCourse,
            onOpenAttemptQuestions = onOpenAttemptQuestions,
            isEmbedded = true,
        )
    }
}

