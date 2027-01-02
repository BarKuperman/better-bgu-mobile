package com.betterbgu.app.e2e.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.database.LectureEntity
import com.betterbgu.app.core.database.StreamRole
import com.betterbgu.app.core.database.WatchlistEntity
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilText
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class DeadlinesAndSavedE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun deadlinesTab_syncsAssignmentsAndQuizzes_andOpensAssignmentDetail() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot() }

        // Wait for initial course sync so Deadlines knows enrolled courses
        composeRule.waitUntilText("מערכות הפעלה", substring = true)

        // Switch to Deadlines tab on bottom NavigationBar and trigger deadlines sync
        composeRule.onNodeWithText("Deadlines").performClick()
        composeRule.waitUntilText("Sync deadlines").performClick()

        // Upcoming assignment appears from MockWebServer -> Room
        composeRule.waitUntilText("Assignment 1 - Processes & Threads", substring = true).assertIsDisplayed()

        // Filter to Quizzes -> verifies Quiz 2 synced and type filtering works
        composeRule.onNodeWithText("Quizzes").performClick()
        composeRule.waitUntilText("Quiz 2 - CPU Scheduling", substring = true).assertIsDisplayed()

        // Switch back to Assignments and open assignment detail
        composeRule.onNodeWithText("Assignments").performClick()
        composeRule.waitUntilText("Assignment 1 - Processes & Threads", substring = true).performClick()
        composeRule.waitUntilText("Implement a multi-threaded scheduler in C.", substring = true)
            .assertIsDisplayed()

        // Back returns cleanly to Deadlines
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Assignment 1 - Processes & Threads", substring = true).assertIsDisplayed()
    }

    @Test
    fun savedTab_displaysPersistedWatchlistLectureFromRoom() {
        e2e.seedAuthenticatedSession()
        val now = System.currentTimeMillis()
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
                        lastSyncedAt = now,
                    ),
                ),
            )
            e2e.database.lectureDao().upsertAll(
                listOf(
                    LectureEntity(
                        id = 55001L,
                        courseId = BguFixtures.COURSE_OS_ID,
                        title = "הרצאה 1 - מבוא למערכות הפעלה",
                        groupName = "הרצאות",
                        durationText = "01:15:00",
                        durationSeconds = 4500L,
                        lecturer = "פרופ׳ דנה כהן",
                        createdDateText = "12/11/2026",
                        createdAtEpochMs = now,
                        thumbnailUrl = null,
                        viewUrl = "${e2e.moodleServer.baseUrl}/local/bguvideos/viewvideo.php?id=55001",
                        isDualStream = false,
                        orderIndex = 0,
                        lastSyncedAt = now,
                    ),
                ),
            )
            e2e.database.watchlistDao().upsert(
                WatchlistEntity(
                    lectureId = 55001L,
                    courseId = BguFixtures.COURSE_OS_ID,
                    addedAtMs = now,
                ),
            )
        }

        composeRule.setContent { e2e.AppRoot() }
        composeRule.waitUntilText("מערכות הפעלה", substring = true)

        composeRule.onNodeWithText("Saved").performClick()
        composeRule.waitUntilText("הרצאה 1 - מבוא למערכות הפעלה", substring = true).assertIsDisplayed()
    }

    @Test
    fun savedTab_showsFullLongVideoNames_inWatchlistAndDownloads() {
        e2e.seedAuthenticatedSession()
        val now = System.currentTimeMillis()
        val longTitle = "הרצאה 14 - אלגוריתמים בגרפים - מסלולים קצרים ביותר וזרימה מקסימלית ברשתות (חלק ב׳ סיכום למבחן)"
        val offlineVideoFile = java.io.File(e2e.application.filesDir, "test_55099.mp4").apply {
            writeBytes(ByteArray(16))
        }
        try {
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
                            lastSyncedAt = now,
                        ),
                    ),
                )
                e2e.database.lectureDao().upsertAll(
                    listOf(
                        LectureEntity(
                            id = 55099L,
                            courseId = BguFixtures.COURSE_OS_ID,
                            title = longTitle,
                            groupName = "הרצאות",
                            durationText = "01:30:00",
                            durationSeconds = 5400L,
                            lecturer = "פרופ׳ דנה כהן",
                            createdDateText = "12/11/2026",
                            createdAtEpochMs = now,
                            thumbnailUrl = null,
                            viewUrl = "${e2e.moodleServer.baseUrl}/local/bguvideos/viewvideo.php?id=55099",
                            isDualStream = false,
                            orderIndex = 0,
                            lastSyncedAt = now,
                        ),
                    ),
                )
                e2e.database.watchlistDao().upsert(
                    WatchlistEntity(
                        lectureId = 55099L,
                        courseId = BguFixtures.COURSE_OS_ID,
                        addedAtMs = now,
                    ),
                )
                e2e.database.downloadDao().upsert(
                    DownloadEntity(
                        downloadKey = "55099_primary",
                        lectureId = 55099L,
                        courseId = BguFixtures.COURSE_OS_ID,
                        courseName = BguFixtures.COURSE_OS_NAME,
                        title = longTitle,
                        streamRole = StreamRole.PRIMARY,
                        sourceUrl = "${e2e.moodleServer.baseUrl}/video/55099.mp4",
                        localFilePath = offlineVideoFile.absolutePath,
                        subtitlePathsJson = null,
                        status = DownloadStatus.COMPLETED,
                        bytesDownloaded = 250_000_000L,
                        totalBytes = 250_000_000L,
                        allowMetered = false,
                        errorMessage = null,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            }

            composeRule.setContent { e2e.AppRoot() }
            composeRule.waitUntilText("מערכות הפעלה", substring = true)

            composeRule.onNodeWithText("Saved").performClick()
            // Full long title renders in Watchlist without truncation
            composeRule.waitUntilText(longTitle).assertIsDisplayed()

            // Switch to Downloads -> full long title renders in Offline Library without truncation
            composeRule.onNodeWithText("Downloads (1)").performClick()
            composeRule.waitUntilText(longTitle).assertIsDisplayed()
        } finally {
            offlineVideoFile.delete()
        }
    }
}
