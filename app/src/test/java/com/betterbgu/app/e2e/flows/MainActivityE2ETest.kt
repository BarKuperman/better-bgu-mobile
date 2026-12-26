package com.betterbgu.app.e2e.flows

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.MainActivity
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.notifications.AnnouncementSyncWorker
import com.betterbgu.app.core.notifications.AssignmentReminderWorker
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilText
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Exercises real [MainActivity] lifecycle (`onCreate`, `calculateWindowSizeClass`,
 * `handleDeepLinkIntent`, and `onNewIntent`) end-to-end under Robolectric.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class MainActivityE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Test
    fun coldLaunchUnauthenticated_rendersLoginScreenThroughRealMainActivity() {
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntilText("Sign in to BGU Moodle").assertIsDisplayed()
        }
    }

    @Test
    fun notificationIntentColdLaunchAndOnNewIntent_routeDirectlyToTargets() {
        e2e.seedAuthenticatedSession()
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
            e2e.appContainer.repository.refreshCourseAssignments(BguFixtures.COURSE_OS_ID).getOrThrow()
        }

        // 1. Cold launch MainActivity with assignment reminder notification Intent extra
        val assignIntent = Intent(e2e.application, MainActivity::class.java).apply {
            putExtra(AssignmentReminderWorker.EXTRA_OPEN_ASSIGNMENT_ID, BguFixtures.ASSIGN_1_ID)
        }
        ActivityScenario.launch<MainActivity>(assignIntent).use { scenario ->
            composeRule.waitUntilText("Implement a multi-threaded scheduler in C.", substring = true)
                .assertIsDisplayed()

            // 2. Deliver onNewIntent for course announcements tab while MainActivity is live
            val announcementsIntent = Intent(e2e.application, MainActivity::class.java).apply {
                putExtra(AnnouncementSyncWorker.EXTRA_OPEN_ANNOUNCEMENTS_TAB, true)
                putExtra(AnnouncementSyncWorker.EXTRA_OPEN_COURSE_ID, BguFixtures.COURSE_OS_ID)
            }
            scenario.onActivity { activity ->
                val onNewIntentMethod = MainActivity::class.java.getDeclaredMethod(
                    "onNewIntent",
                    Intent::class.java,
                )
                onNewIntentMethod.isAccessible = true
                onNewIntentMethod.invoke(activity, announcementsIntent)
            }

            composeRule.waitUntilText("ברוכים הבאים לסמסטר", substring = true).assertIsDisplayed()
        }
    }
}
