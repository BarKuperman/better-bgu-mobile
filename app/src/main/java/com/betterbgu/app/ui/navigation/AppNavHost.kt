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
import com.betterbgu.app.feature.auth.LoginScreen
import com.betterbgu.app.feature.auth.LoginViewModel
import com.betterbgu.app.feature.courses.CoursesScreen
import com.betterbgu.app.feature.courses.CoursesViewModel
import com.betterbgu.app.feature.downloads.DownloadsScreen
import com.betterbgu.app.feature.downloads.DownloadsViewModel
import com.betterbgu.app.feature.player.PlayerActivity
import com.betterbgu.app.feature.settings.SettingsScreen
import com.betterbgu.app.feature.settings.SettingsViewModel
import com.betterbgu.app.feature.videos.CourseVideosScreen
import com.betterbgu.app.feature.videos.CourseVideosViewModel

private object Routes {
    const val LOGIN = "login"
    const val COURSES = "courses"
    const val DOWNLOADS = "downloads"
    const val SETTINGS = "settings"
    const val COURSE_DETAIL = "course/{courseId}"

    fun courseDetail(courseId: Long): String = "course/$courseId"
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
                )
            }

            composable(
                route = Routes.COURSE_DETAIL,
                arguments = listOf(navArgument("courseId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val courseId = backStackEntry.arguments?.getLong("courseId") ?: return@composable
                val videosVm: CourseVideosViewModel = viewModel(
                    key = "course_videos_$courseId",
                    factory = CourseVideosViewModel.Factory(
                        courseId = courseId,
                        repository = appContainer.repository,
                        downloadCoordinator = appContainer.downloadCoordinator,
                        mediaStoreExporter = appContainer.mediaStoreExporter,
                    ),
                )
                CourseVideosScreen(
                    courseId = courseId,
                    viewModel = videosVm,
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
                        repository = appContainer.repository,
                    ),
                )
                SettingsScreen(
                    viewModel = settingsVm,
                    onSignedOut = { isAuthenticated = false },
                )
            }
        }
    }
}
