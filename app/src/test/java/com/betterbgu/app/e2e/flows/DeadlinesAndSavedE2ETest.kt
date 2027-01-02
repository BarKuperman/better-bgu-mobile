package com.betterbgu.app.e2e.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.LectureEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.database.StreamRole
import com.betterbgu.app.core.database.WatchlistEntity
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilContentDescription
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.feature.overview.DeadlineCalendarRules
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class DeadlinesAndSavedE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun calendarTab_syncsAssignmentsAndQuizzes_andOpensAssignmentDetail() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot() }

        // Wait for initial course sync so Calendar knows enrolled courses
        composeRule.waitUntilText("מערכות הפעלה", substring = true)

        // Switch to Calendar tab on bottom NavigationBar and trigger sync
        composeRule.onNodeWithText("Calendar").performClick()
        composeRule.waitUntilContentDescription("Refresh calendar").performClick()

        // Upcoming assignment appears from MockWebServer -> Room
        composeRule.waitUntilText("Assignment 1 - Processes & Threads", substring = true).assertIsDisplayed()

        // Filter to Quizzes -> verifies Quiz 2 synced and type filtering works
        composeRule.onNodeWithText("Quizzes", substring = true).performClick()
        composeRule.waitUntilText("Quiz 2 - CPU Scheduling", substring = true).assertIsDisplayed()

        // Switch to Tasks and open assignment detail
        composeRule.onNodeWithText("Tasks", substring = true).performClick()
        composeRule.waitUntilText("Assignment 1 - Processes & Threads", substring = true).performClick()
        composeRule.waitUntilText("Implement a multi-threaded scheduler in C.", substring = true)
            .assertIsDisplayed()

        // Back returns cleanly to Calendar
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Assignment 1 - Processes & Threads", substring = true).assertIsDisplayed()
    }

    @Test
    fun calendarTab_displaysUpcomingExamsWithScheduleDetails_andNeverShowsMobitti() {
        e2e.seedAuthenticatedSession()
        val now = System.currentTimeMillis()
        val examDate = LocalDate.now(ZoneId.of("Asia/Jerusalem")).plusDays(3)
        runBlocking {
            e2e.database.examDao().upsertAll(
                listOf(
                    ExamRecordEntity(
                        id = "cal_exam_os_a",
                        semesterOrder = 0,
                        semesterTitle = "תשפ\"ז סמסטר א'",
                        courseNumber = "20213031",
                        courseName = "מערכות הפעלה",
                        groupNumber = "1",
                        examPeriod = "תום לימודים",
                        moed = "א'",
                        examDateText = "05.02.2027",
                        examDateEpochDay = examDate.toEpochDay(),
                        notebookStatus = ExamNotebookStatus.UPCOMING,
                        notebookStatusText = "",
                        scanInputName = null,
                        scanInputValue = null,
                        examGradeText = null,
                        examGradeValue = null,
                        finalGradeText = null,
                        finalGradeValue = null,
                        gradeStatus = ExamGradeStatus.PENDING,
                        gradeStatusText = "",
                        publishedAtText = "",
                        publishedAtEpochMs = 0L,
                        localPdfPath = null,
                        rowOrder = 0,
                        lastSyncedAt = now,
                    ),
                ),
            )
            e2e.database.mobittiDao().upsertAllExams(
                listOf(
                    MobittiExamEntity(
                        id = "mob_os_a",
                        externalId = "ext_1",
                        courseName = "מערכות הפעלה",
                        term = "א'",
                        examType = "בחינה",
                        dateText = "05.02.2027",
                        examDateEpochDay = examDate.toEpochDay(),
                        startTime = "09:00",
                        endTime = "12:00",
                        room = "אולם 101",
                        roomRaw = "34/101",
                        building = "בניין 34",
                        campus = "באר שבע",
                        lastUpdatedText = "",
                        registeredToExam = true,
                        lastSyncedAt = now,
                    ),
                ),
            )
        }

        composeRule.setContent { e2e.AppRoot() }
        composeRule.waitUntilText("מערכות הפעלה", substring = true)

        composeRule.onNodeWithText("Calendar").performClick()

        // Month view is active by default (toggle shows "Week") and exam appears with time & room
        composeRule.waitUntilText("Week").assertIsDisplayed()
        composeRule.waitUntilText("09:00–12:00", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("בניין 34", substring = true).assertIsDisplayed()

        // Tap the exam card to open the Exam Detail sheet
        composeRule.onNodeWithText("09:00–12:00", substring = true).performClick()
        composeRule.waitUntilText("Add to Calendar").assertIsDisplayed()

        // Verify "Mobitti" is never shown anywhere visible
        assertTrue(
            composeRule.onAllNodesWithText("Mobitti", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun calendarTab_horizontalSwipeSwitchesMonth() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot() }
        composeRule.waitUntilText("מערכות הפעלה", substring = true)

        composeRule.onNodeWithText("Calendar").performClick()

        val today = LocalDate.now(ZoneId.of("Asia/Jerusalem"))
        val currentMonthHeader = DeadlineCalendarRules.formatMonthHeader(YearMonth.from(today))
        val nextMonthHeader = DeadlineCalendarRules.formatMonthHeader(YearMonth.from(today).plusMonths(1))

        composeRule.waitUntilText(currentMonthHeader).assertIsDisplayed()
        composeRule.onNodeWithTag("calendar_pager").performTouchInput {
            swipeLeft()
        }
        composeRule.waitUntilText(nextMonthHeader).assertIsDisplayed()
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
