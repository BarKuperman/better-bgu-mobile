package com.betterbgu.app.e2e.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.database.WatchProgressEntity
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilContentDescription
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.e2e.harness.waitUntilTextGone
import com.betterbgu.app.feature.player.PlayerActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class VideosAndContinueWatchingE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun videosList_launchesPlayerActivity_andWatchlistSyncsAcrossCourseAndSavedTab() {
        e2e.seedAuthenticatedSession()
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
        }

        composeRule.setContent { e2e.AppRoot() }

        // Open Course -> Videos tab (syncs blocks/video/videoslist.php HTML)
        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Videos").performClick()

        composeRule.waitUntilText("הרצאה 1 - מבוא למערכות הפעלה", substring = true).assertIsDisplayed()

        // Tap lecture row -> verifies real PlayerActivity intent with lecture & course extras
        composeRule.onNodeWithText("הרצאה 1 - מבוא למערכות הפעלה", substring = true).performClick()

        val shadowApp = Shadows.shadowOf(e2e.application)
        composeRule.waitUntilCondition { shadowApp.peekNextStartedActivity() != null }
        val playerIntent = shadowApp.nextStartedActivity
        assertNotNull(playerIntent)
        assertEquals(PlayerActivity::class.java.name, playerIntent.component?.className)
        assertEquals(55001L, playerIntent.getLongExtra("extra_lecture_id", -1L))
        assertEquals(BguFixtures.COURSE_OS_ID, playerIntent.getLongExtra("extra_course_id", -1L))
        assertEquals("הרצאה 1 - מבוא למערכות הפעלה", playerIntent.getStringExtra("extra_title"))

        // Add lecture to Watchlist -> persists in Room
        composeRule.waitUntilContentDescription("Add to watchlist").performClick()
        composeRule.waitUntilCondition {
            runBlocking { e2e.database.watchlistDao().observeAllItems().first().any { it.lectureId == 55001L } }
        }

        // Navigate back to Courses root -> switch to Saved tab -> verify Watchlist item displays
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Announcements").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Saved").performClick()

        composeRule.waitUntilText("הרצאה 1 - מבוא למערכות הפעלה", substring = true).assertIsDisplayed()

        // Remove from Watchlist on Saved tab -> disappears from UI and Room
        composeRule.waitUntilContentDescription("Remove from watchlist").performClick()
        composeRule.waitUntilTextGone("הרצאה 1 - מבוא למערכות הפעלה", substring = true)
        assertTrue(
            runBlocking { e2e.database.watchlistDao().observeAllItems().first().isEmpty() },
        )
    }

    @Test
    fun continueWatchingBanner_rendersForInProgressLecture_andDismissPersistsWatermark() {
        e2e.seedAuthenticatedSession()
        val nowMs = System.currentTimeMillis()
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
            e2e.appContainer.repository.refreshCourseLectures(BguFixtures.COURSE_OS_ID).getOrThrow()
            // Seed partial watch progress (20 minutes into a 75-minute lecture -> ~27%, eligible for Continue Watching)
            e2e.database.watchProgressDao().upsert(
                WatchProgressEntity(
                    lectureId = 55001L,
                    courseId = BguFixtures.COURSE_OS_ID,
                    positionMs = 20L * 60_000L,
                    durationMs = 75L * 60_000L,
                    isWatched = false,
                    updatedAt = nowMs,
                ),
            )
        }

        composeRule.setContent { e2e.AppRoot() }

        // Continue Watching banner displays the in-progress lecture on CoursesScreen
        composeRule.waitUntilText("CONTINUE WATCHING").assertIsDisplayed()
        composeRule.waitUntilText("הרצאה 1 - מבוא למערכות הפעלה", substring = true).assertIsDisplayed()

        // Dismiss the banner -> hides banner and persists dismiss watermark in settings
        composeRule.waitUntilContentDescription("Dismiss continue watching").performClick()
        composeRule.waitUntilTextGone("CONTINUE WATCHING")

        val dismissedWatermark = runBlocking {
            e2e.appContainer.settingsRepository.settingsFlow.first().continueWatchingDismissedAtMs
        }
        assertTrue(
            "Expected continueWatchingDismissedAtMs >= $nowMs, got $dismissedWatermark",
            dismissedWatermark >= nowMs,
        )
    }
}
