package com.betterbgu.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.betterbgu.app.di.AppContainer
import com.betterbgu.app.feature.announcements.AllAnnouncementsScreen
import com.betterbgu.app.feature.announcements.AllAnnouncementsViewModel
import com.betterbgu.app.feature.announcements.AnnouncementsViewModel
import com.betterbgu.app.feature.auth.LoginScreen
import com.betterbgu.app.feature.auth.LoginViewModel
import com.betterbgu.app.feature.courses.CoursesScreen
import com.betterbgu.app.feature.courses.CoursesViewModel
import com.betterbgu.app.feature.downloads.DownloadsScreen
import com.betterbgu.app.feature.downloads.DownloadsViewModel
import com.betterbgu.app.feature.player.PlayerActivity
import com.betterbgu.app.feature.settings.ApiErrorLogsScreen
import com.betterbgu.app.feature.settings.SettingsScreen
import com.betterbgu.app.feature.settings.SettingsViewModel
import com.betterbgu.app.feature.videos.CourseVideosScreen
import com.betterbgu.app.feature.videos.CourseVideosViewModel

sealed interface DeepLinkRequest {
    data object OpenAllAnnouncements : DeepLinkRequest
    data class OpenCourseAnnouncements(
        val courseId: Long,
        val discussionId: Long = -1L,
    ) : DeepLinkRequest
}

private object Routes {
    const val COURSES = "courses"
    const val DOWNLOADS = "downloads"
    const val SETTINGS = "settings"
    const val ALL_ANNOUNCEMENTS = "all_announcements"
    const val API_ERROR_LOGS = "api_error_logs"
    const val COURSE_DETAIL = "course/{courseId}?tab={tab}&discussionId={discussionId}"

    fun courseDetail(
        courseId: Long,
        tab: Int = 0,
        discussionId: Long = -1L,
    ): String = "course/$courseId?tab=$tab&discussionId=$discussionId"
}

private enum class MainTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    COURSES(Routes.COURSES, "Courses", Icons.Filled.School, Icons.Outlined.School),
    DOWNLOADS(Routes.DOWNLOADS, "Downloads", Icons.Filled.DownloadForOffline, Icons.Outlined.DownloadForOffline),
    SETTINGS(Routes.SETTINGS, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings),
}

@Composable
fun AppNavHost(
    appContainer: AppContainer,
    pendingDeepLink: DeepLinkRequest? = null,
    onDeepLinkConsumed: () -> Unit = {},
) {
    var authResolved by remember { mutableStateOf(false) }
    var isAuthenticated by remember { mutableStateOf(false) }

    val hasCredentials by appContainer.credentialStore.hasCredentialsFlow
        .collectAsStateWithLifecycle(initialValue = null)

    LaunchedEffect(hasCredentials) {
        if (hasCredentials != null) {
            isAuthenticated = hasCredentials == true
            authResolved = true
        }
    }

    LaunchedEffect(Unit) {
        appContainer.authManager.sessionInvalidated.collect {
            isAuthenticated = false
        }
    }

    if (!authResolved) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (!isAuthenticated) {
        val loginViewModel: LoginViewModel = viewModel(
            factory = LoginViewModel.Factory(appContainer.authManager),
        )
        LoginScreen(
            viewModel = loginViewModel,
            onLoginSuccess = { isAuthenticated = true },
        )
        return
    }

    val navController = rememberNavController()
    val context = LocalContext.current
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val showBottomBar = MainTab.entries.any { tab ->
        currentDestination?.hierarchy?.any { it.route == tab.route } == true
    }

    LaunchedEffect(pendingDeepLink, isAuthenticated) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        if (!isAuthenticated) return@LaunchedEffect
        when (link) {
            DeepLinkRequest.OpenAllAnnouncements -> {
                navController.navigate(Routes.ALL_ANNOUNCEMENTS) { launchSingleTop = true }
            }
            is DeepLinkRequest.OpenCourseAnnouncements -> {
                navController.navigate(
                    Routes.courseDetail(
                        courseId = link.courseId,
                        tab = 1,
                        discussionId = link.discussionId,
                    ),
                ) { launchSingleTop = true }
            }
        }
        onDeepLinkConsumed()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    MainTab.entries.forEach { tab ->
                        val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label,
                                )
                            },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.COURSES,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            composable(Routes.COURSES) {
                val coursesVm: CoursesViewModel = viewModel(
                    factory = CoursesViewModel.Factory(
                        repository = appContainer.repository,
                        settingsRepository = appContainer.settingsRepository,
                    ),
                )
                CoursesScreen(
                    viewModel = coursesVm,
                    onOpenCourse = { courseId ->
                        navController.navigate(Routes.courseDetail(courseId))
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
                        navController.navigate(Routes.ALL_ANNOUNCEMENTS)
                    },
                )
            }

            composable(Routes.ALL_ANNOUNCEMENTS) {
                val allVm: AllAnnouncementsViewModel = viewModel(
                    factory = AllAnnouncementsViewModel.Factory(
                        repository = appContainer.repository,
                        attachmentOpener = appContainer.attachmentOpener,
                    ),
                )
                AllAnnouncementsScreen(
                    viewModel = allVm,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenCourse = { courseId ->
                        navController.navigate(Routes.courseDetail(courseId, tab = 0))
                    },
                )
            }

            composable(
                route = Routes.COURSE_DETAIL,
                arguments = listOf(
                    navArgument("courseId") { type = NavType.LongType },
                    navArgument("tab") {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                    navArgument("discussionId") {
                        type = NavType.LongType
                        defaultValue = -1L
                    },
                ),
            ) { backStackEntry ->
                val courseId = backStackEntry.arguments?.getLong("courseId") ?: return@composable
                val initialTab = backStackEntry.arguments?.getInt("tab") ?: 0
                val initialDiscussionId = backStackEntry.arguments?.getLong("discussionId")
                    ?.takeIf { it > 0L }

                val videosVm: CourseVideosViewModel = viewModel(
                    key = "course_videos_$courseId",
                    factory = CourseVideosViewModel.Factory(
                        courseId = courseId,
                        repository = appContainer.repository,
                        downloadCoordinator = appContainer.downloadCoordinator,
                        mediaStoreExporter = appContainer.mediaStoreExporter,
                    ),
                )
                val announcementsVm: AnnouncementsViewModel = viewModel(
                    key = "course_announcements_${courseId}_${initialDiscussionId ?: 0L}",
                    factory = AnnouncementsViewModel.Factory(
                        courseId = courseId,
                        initialDiscussionId = initialDiscussionId,
                        repository = appContainer.repository,
                        attachmentOpener = appContainer.attachmentOpener,
                    ),
                )
                CourseVideosScreen(
                    courseId = courseId,
                    viewModel = videosVm,
                    announcementsViewModel = announcementsVm,
                    initialTab = initialTab,
                    onNavigateBack = { navController.popBackStack() },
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
                )
            }

            composable(Routes.DOWNLOADS) {
                val downloadsVm: DownloadsViewModel = viewModel(
                    factory = DownloadsViewModel.Factory(
                        downloadCoordinator = appContainer.downloadCoordinator,
                        mediaStoreExporter = appContainer.mediaStoreExporter,
                    ),
                )
                DownloadsScreen(
                    viewModel = downloadsVm,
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

            composable(Routes.SETTINGS) {
                val settingsVm: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.Factory(
                        settingsRepository = appContainer.settingsRepository,
                        credentialStore = appContainer.credentialStore,
                        authManager = appContainer.authManager,
                        mobileClient = appContainer.mobileClient,
                        repository = appContainer.repository,
                        apiErrorLogger = appContainer.apiErrorLogger,
                        notificationScheduler = appContainer.announcementNotificationScheduler,
                    ),
                )
                SettingsScreen(
                    viewModel = settingsVm,
                    onOpenApiErrorLogs = { navController.navigate(Routes.API_ERROR_LOGS) },
                    onSignedOut = { isAuthenticated = false },
                )
            }

            composable(Routes.API_ERROR_LOGS) {
                val settingsVm: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.Factory(
                        settingsRepository = appContainer.settingsRepository,
                        credentialStore = appContainer.credentialStore,
                        authManager = appContainer.authManager,
                        mobileClient = appContainer.mobileClient,
                        repository = appContainer.repository,
                        apiErrorLogger = appContainer.apiErrorLogger,
                        notificationScheduler = appContainer.announcementNotificationScheduler,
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
}
