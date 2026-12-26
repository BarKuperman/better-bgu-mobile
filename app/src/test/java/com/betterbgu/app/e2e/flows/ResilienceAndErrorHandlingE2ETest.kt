package com.betterbgu.app.e2e.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicLong

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class ResilienceAndErrorHandlingE2ETest {

    private val fakeClockMs = AtomicLong(1_763_200_000_000L)

    @get:Rule(order = 0)
    val e2e = E2EAppRule(
        mobileWafCooldownMs = 15_000L,
        mobileClockMs = fakeClockMs::get,
    )

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun offlineLaunch_rendersCachedCoursesWithoutWiping_andShowsFriendlyErrorBanner() {
        e2e.seedAuthenticatedSession()
        runBlocking {
            e2e.database.courseDao().upsertAll(
                listOf(
                    CourseEntity(
                        id = BguFixtures.COURSE_OS_ID,
                        fullname = BguFixtures.COURSE_OS_NAME,
                        shortname = BguFixtures.COURSE_OS_SHORT,
                        courseCategory = "Computer Science",
                        viewUrl = "${e2e.moodleServer.baseUrl}/course/view.php?id=${BguFixtures.COURSE_OS_ID}",
                        courseImage = null,
                        isFavourite = true,
                        isInProgress = true,
                        startDate = 1730000000L,
                        endDate = 0L,
                        lastSyncedAt = System.currentTimeMillis(),
                    ),
                ),
            )
        }
        e2e.moodleServer.offline = true

        composeRule.setContent { e2e.AppRoot() }

        // Cached course renders immediately from Room
        composeRule.waitUntilText("מערכות הפעלה", substring = true).assertIsDisplayed()

        // Friendly AppErrorBanner appears with Retry button and zero raw exception/host leakage
        composeRule.waitUntilText("Retry", ignoreCase = true).assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodes(
                hasText("IOException", substring = true) or
                    hasText("127.0.0.1", substring = true) or
                    hasText("SocketException", substring = true),
            ).fetchSemanticsNodes().isEmpty(),
        )

        // Cached Room data was NOT wiped by the offline refresh failure
        val cachedAfterFailure = runBlocking { e2e.database.courseDao().observeStarredCourses().first() }
        assertEquals(1, cachedAfterFailure.size)
    }

    @Test
    fun akamaiWaf403_tripsCooldown_skipsHtmlFallback_andRecoversAfterCooldown() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot() }

        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Announcements").assertIsDisplayed()

        // Arm Akamai 403 WAF response before entering Announcements
        e2e.moodleServer.failNextWithAkamai403(count = 1)
        composeRule.onNodeWithText("Announcements").performClick()

        // Wait until WAF cooldown is tripped and logged in api_error_logs
        composeRule.waitUntilCondition { e2e.appContainer.mobileClient.isInWafCooldown() }
        composeRule.waitUntilCondition {
            runBlocking { e2e.database.apiErrorLogDao().observeLogs().first().isNotEmpty() }
        }

        // Mandatory invariant: MUST NOT fall back to HTML scraping after Akamai WAF 403
        val forumHtmlFallbackCalls = e2e.moodleServer.recordedCalls.count {
            it.path.startsWith("/moodle/mod/forum/view.php")
        }
        assertEquals(0, forumHtmlFallbackCalls)

        // Advance fake clock past 15s cooldown -> Retry recovers cleanly via REST
        fakeClockMs.addAndGet(20_000L)
        composeRule.waitUntilText("Retry", ignoreCase = true).performClick()
        composeRule.waitUntilText("ברוכים הבאים לסמסטר", substring = true).assertIsDisplayed()
    }

    @Test
    fun rest500NonWaf_fallsBackToBoostHtml_andLogsFallbackInRoom() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot() }

        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Announcements").assertIsDisplayed()

        // Simulate non-WAF HTTP 500 on REST forum discussions -> Boost HTML fallback should kick in
        e2e.moodleServer.failRestFunctionWith500("mod_forum_get_forum_discussions")
        composeRule.onNodeWithText("Announcements").performClick()

        // HTML fallback discussion renders seamlessly
        composeRule.waitUntilText("הודעה מגיבוי HTML", substring = true).assertIsDisplayed()

        // Verify fallback was recorded in Room api_error_logs with zero secret leaks
        val logs = runBlocking { e2e.database.apiErrorLogDao().observeLogs().first() }
        assertTrue(logs.any { it.usedFallback })
        assertTrue(logs.none { it.requestSummary.contains("SEED_TOKEN_") || it.errorMessage.contains("SEED_TOKEN_") })
    }
}
