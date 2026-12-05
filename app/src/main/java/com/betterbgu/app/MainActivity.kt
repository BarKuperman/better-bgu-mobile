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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betterbgu.app.core.notifications.AnnouncementSyncWorker
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.ui.navigation.AppNavHost
import com.betterbgu.app.ui.navigation.DeepLinkRequest
import com.betterbgu.app.ui.theme.BetterBguTheme

class MainActivity : ComponentActivity() {

    private var pendingDeepLink by mutableStateOf<DeepLinkRequest?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Best-effort permission for download & announcement notifications on Android 13+ */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationsPermissionIfNeeded()
        handleDeepLinkIntent(intent)

        val appContainer = (application as BetterBguApplication).appContainer

        setContent {
            val settings by appContainer.settingsRepository.settingsFlow
                .collectAsStateWithLifecycle(initialValue = AppSettings())

            BetterBguTheme(settings = settings) {
                AppNavHost(
                    appContainer = appContainer,
                    pendingDeepLink = pendingDeepLink,
                    onDeepLinkConsumed = { pendingDeepLink = null },
                )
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
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
