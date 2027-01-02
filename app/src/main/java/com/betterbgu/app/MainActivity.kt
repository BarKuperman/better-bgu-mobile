package com.betterbgu.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.database.DatabaseLoadErrorRules
import com.betterbgu.app.core.database.DatabaseLoadState
import com.betterbgu.app.core.notifications.AnnouncementSyncWorker
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.feature.updates.LocalCanAskForUpdates
import com.betterbgu.app.feature.updates.LocalUpdates
import com.betterbgu.app.ui.navigation.AppNavHost
import com.betterbgu.app.ui.navigation.DeepLinkRequest
import com.betterbgu.app.ui.theme.AppWidthClass
import com.betterbgu.app.ui.theme.AppWindowLayoutInfo
import com.betterbgu.app.ui.theme.BetterBguTheme
import com.betterbgu.app.ui.theme.DatabaseErrorScreen
import com.betterbgu.app.ui.theme.LocalWindowLayoutInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var requestingNotifications by mutableStateOf(false)
    private var pendingDeepLink by mutableStateOf<DeepLinkRequest?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { requestingNotifications = false }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationsPermissionIfNeeded()
        handleDeepLinkIntent(intent)

        val app = application as BetterBguApplication

        setContent {
            var containerVersion by remember { mutableIntStateOf(0) }
            var retryNonce by remember { mutableIntStateOf(0) }
            var dbLoadState by remember { mutableStateOf<DatabaseLoadState>(DatabaseLoadState.Loading) }
            var isResettingDatabase by remember { mutableStateOf(false) }
            var resetErrorMessage by remember { mutableStateOf<String?>(null) }
            val coroutineScope = rememberCoroutineScope()

            val appContainer = remember(containerVersion) { app.appContainer }
            val settings by appContainer.settingsRepository.settingsFlow
                .collectAsStateWithLifecycle(initialValue = AppSettings())
            val windowSizeClass = calculateWindowSizeClass(this)

            LaunchedEffect(containerVersion, retryNonce) {
                dbLoadState = DatabaseLoadState.Loading
                resetErrorMessage = null
                val result = appContainer.checkDatabaseHealth()
                dbLoadState = result.fold(
                    onSuccess = { DatabaseLoadState.Ready },
                    onFailure = { err -> DatabaseLoadState.Failed(DatabaseLoadErrorRules.classify(err)) },
                )
            }

            BetterBguTheme(settings = settings) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val widthDp = maxWidth.value.toInt().coerceAtLeast(1)
                        val heightDp = maxHeight.value.toInt().coerceAtLeast(1)
                        val widthClass = when (windowSizeClass.widthSizeClass) {
                            WindowWidthSizeClass.Expanded -> AppWidthClass.EXPANDED
                            WindowWidthSizeClass.Medium -> AppWidthClass.MEDIUM
                            else -> AppWidthClass.COMPACT
                        }
                        val layoutInfo = AppWindowLayoutInfo(
                            widthClass = widthClass,
                            widthDp = widthDp,
                            heightDp = heightDp,
                        )
                        CompositionLocalProvider(
                            LocalWindowLayoutInfo provides layoutInfo,
                            LocalUpdates provides if (BuildConfig.DEBUG) null else appContainer.appUpdates,
                            LocalCanAskForUpdates provides (!requestingNotifications && pendingDeepLink == null),
                        ) {
                            when (val state = dbLoadState) {
                                DatabaseLoadState.Loading -> Unit
                                is DatabaseLoadState.Failed -> {
                                    DatabaseErrorScreen(
                                        error = state.error,
                                        isResetting = isResettingDatabase,
                                        resetErrorMessage = resetErrorMessage,
                                        onRetry = {
                                            if (!isResettingDatabase) {
                                                retryNonce++
                                            }
                                        },
                                        onResetDatabase = {
                                            if (isResettingDatabase) return@DatabaseErrorScreen
                                            isResettingDatabase = true
                                            resetErrorMessage = null
                                            val previousUpdates = if (BuildConfig.DEBUG) null else appContainer.appUpdates
                                            coroutineScope.launch {
                                                val resetResult = withContext(Dispatchers.IO) {
                                                    app.resetDatabaseAndRecreateContainer()
                                                }
                                                isResettingDatabase = false
                                                resetResult.fold(
                                                    onSuccess = {
                                                        app.rebindProcessLifecycleObservers(previousUpdates)
                                                        containerVersion++
                                                    },
                                                    onFailure = { err ->
                                                        resetErrorMessage = DatabaseLoadErrorRules.classify(err).message
                                                    },
                                                )
                                            }
                                        },
                                    )
                                }
                                DatabaseLoadState.Ready -> {
                                    key(containerVersion) {
                                        AppNavHost(
                                            appContainer = appContainer,
                                            pendingDeepLink = pendingDeepLink,
                                            onDeepLinkConsumed = { pendingDeepLink = null },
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        if (intent == null) return
        when {
            intent.getLongExtra(
                com.betterbgu.app.core.notifications.AssignmentReminderWorker.EXTRA_OPEN_ASSIGNMENT_ID,
                -1L,
            ) > 0L -> {
                val assignId = intent.getLongExtra(
                    com.betterbgu.app.core.notifications.AssignmentReminderWorker.EXTRA_OPEN_ASSIGNMENT_ID,
                    -1L,
                )
                pendingDeepLink = DeepLinkRequest.OpenAssignmentDetail(assignId)
            }
            intent.getLongExtra(
                com.betterbgu.app.core.notifications.AssignmentReminderWorker.EXTRA_OPEN_QUIZ_ID,
                -1L,
            ) > 0L -> {
                val quizId = intent.getLongExtra(
                    com.betterbgu.app.core.notifications.AssignmentReminderWorker.EXTRA_OPEN_QUIZ_ID,
                    -1L,
                )
                pendingDeepLink = DeepLinkRequest.OpenQuizDetail(quizId)
            }
            intent.getBooleanExtra(AnnouncementSyncWorker.EXTRA_OPEN_WATCHED_FORUMS, false) -> {
                pendingDeepLink = DeepLinkRequest.OpenWatchedForums
            }
            intent.getLongExtra(AnnouncementSyncWorker.EXTRA_OPEN_FORUM_DISCUSSION_ID, -1L) > 0L -> {
                val discussionId = intent.getLongExtra(AnnouncementSyncWorker.EXTRA_OPEN_FORUM_DISCUSSION_ID, -1L)
                pendingDeepLink = DeepLinkRequest.OpenForumDiscussion(discussionId)
            }
            intent.getBooleanExtra(AnnouncementSyncWorker.EXTRA_OPEN_ALL_ANNOUNCEMENTS, false) -> {
                pendingDeepLink = DeepLinkRequest.OpenAllAnnouncements
            }
            intent.getLongExtra(AnnouncementSyncWorker.EXTRA_OPEN_GRADES_COURSE_ID, -1L) > 0L -> {
                val courseId = intent.getLongExtra(AnnouncementSyncWorker.EXTRA_OPEN_GRADES_COURSE_ID, -1L)
                pendingDeepLink = DeepLinkRequest.OpenCourseGrades(courseId)
            }
            intent.getBooleanExtra(AnnouncementSyncWorker.EXTRA_OPEN_ANNOUNCEMENTS_TAB, false) -> {
                val courseId = intent.getLongExtra(AnnouncementSyncWorker.EXTRA_OPEN_COURSE_ID, -1L)
                val discussionId = intent.getLongExtra(AnnouncementSyncWorker.EXTRA_OPEN_DISCUSSION_ID, -1L)
                if (courseId > 0L) {
                    pendingDeepLink = DeepLinkRequest.OpenCourseAnnouncements(courseId, discussionId)
                }
            }
        }
    }

    private fun requestNotificationsPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestingNotifications = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
