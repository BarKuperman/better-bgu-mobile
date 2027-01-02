package com.betterbgu.app.e2e.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilNodeExists
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.ui.theme.AppWidthClass
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class CourseWorkspaceAndContentE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun phoneCourseHub_navigatesSections_enforcesReadOnlyQuizReview_andReturnsToHub() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot(widthClass = AppWidthClass.COMPACT) }

        // Open Operating Systems course -> lands on CourseHub on Phone
        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Course Page").assertIsDisplayed()
        composeRule.waitUntilText("Next exam").assertIsDisplayed()
        composeRule.onNodeWithText("Assignments").assertIsDisplayed()
        composeRule.onNodeWithText("Quizzes").assertIsDisplayed()

        // 1. Course Page (including Moodle 4.5 delegated subsection) -> Back returns to CourseHub
        composeRule.onNodeWithText("Course Page").performClick()
        composeRule.waitUntilText("מבוא לקורס", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Quizzes").performScrollTo().assertIsDisplayed()

        // 2. Quizzes -> Quiz Detail -> Review Questions (strictly read-only, zero write/start calls)
        composeRule.onNodeWithText("Quizzes").performScrollTo().performClick()
        composeRule.waitUntilText("Quiz 1 - Virtual Memory", substring = true).performClick()
        composeRule.waitUntilText("Attempt #1", substring = true).assertIsDisplayed()

        composeRule.waitUntilNodeExists(
            hasText("Review Questions", substring = true) and hasClickAction(),
        ).performScrollTo().performClick()

        composeRule.waitUntilText("What does TLB stand for?", substring = true).assertIsDisplayed()
        assertFalse(
            "App must NEVER invoke Moodle quiz start/save/process write endpoints",
            e2e.moodleServer.hasAnyQuizWriteAttempt(),
        )

        // Back -> Quiz Detail -> Back -> Quizzes -> Back -> CourseHub
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Attempt #1", substring = true)
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Quiz 1 - Virtual Memory", substring = true)
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Grades & Exams").performScrollTo().assertIsDisplayed()

        // 3. Grades & Exams section shows upcoming exam (with Mobitti time/room) and Moodle grades
        composeRule.onNodeWithText("Grades & Exams").performScrollTo().performClick()
        composeRule.waitUntilText("Exams").assertIsDisplayed()
        composeRule.waitUntilText("09:00", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("חדר 201", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("Moodle Grades").assertIsDisplayed()
        composeRule.waitUntilText("Assignment 1 - Processes & Threads", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("95", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun courseHubAndGradesAndExams_syncsGezerAndShowsUpcomingAndPastGradesWithDistribution() {
        e2e.seedAuthenticatedSession(gezerId = BguFixtures.DEFAULT_GEZER_ID)
        composeRule.setContent { e2e.AppRoot(widthClass = AppWidthClass.COMPACT) }

        // Open Operating Systems -> Next exam banner appears on CourseHub with time & room
        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Next exam").assertIsDisplayed()
        composeRule.waitUntilText("09:00", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("חדר 201", substring = true).assertIsDisplayed()

        // Tap Next exam banner -> lands directly in Grades & Exams
        composeRule.onNodeWithText("Next exam").performClick()
        composeRule.waitUntilText("בחינה קרובה", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("05.02.2027", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("09:00", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("חדר 201", substring = true).assertIsDisplayed()

        // Navigate back to Courses -> All -> open Algorithms (has graded Gezer exam 91/94 + distribution)
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Course Page").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("All").performClick()
        composeRule.waitUntilText("Algorithms & Data Structures", substring = true).performClick()

        // Grades & Exams tile shows official final grade 94; opening it shows sitting + distribution button
        composeRule.waitUntilText("Final: 94", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Grades & Exams").performClick()
        composeRule.waitUntilText("ציוני בחינות").assertIsDisplayed()
        composeRule.waitUntilText("94", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("91", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("התפלגות").performClick()
        composeRule.waitUntilText("התפלגות לפי טווח ציונים", timeoutMs = 10_000L).assertIsDisplayed()

        // Shared 5-minute ExamSyncCoordinator TTL prevents duplicate Gezer syncs across courses
        val gezerLoginCalls = e2e.gezerServer.recordedCalls.count { it.path == "/meser/main.php" }
        org.junit.Assert.assertEquals(1, gezerLoginCalls)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun gradesAndExams_showsUnavailableStateWhenCourseHasNoMatchingExams() {
        e2e.moodleServer.coursesByUser[BguFixtures.DEFAULT_USERNAME] = listOf(
            BguFixtures.FakeCourse(
                id = 69999L,
                fullName = "999.1.9999 - Seminar With No Exams",
                shortName = "SEM-999",
                isFavourite = true,
                isInProgress = true,
            ),
        )
        e2e.seedAuthenticatedSession(gezerId = BguFixtures.DEFAULT_GEZER_ID)
        composeRule.setContent { e2e.AppRoot(widthClass = AppWidthClass.COMPACT) }

        composeRule.waitUntilText("Seminar With No Exams", substring = true).performClick()
        composeRule.waitUntilText("Grades & Exams").performScrollTo().performClick()

        composeRule.waitUntilText("Exams").assertIsDisplayed()
        composeRule.waitUntilText("No exams available for this course").assertIsDisplayed()
        composeRule.waitUntilText("All Exams").assertIsDisplayed()
        composeRule.waitUntilText("Moodle Grades").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tabletWorkspace_keepsSidebarStationaryAcrossSections_andBackExitsToCourses() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent {
            e2e.AppRoot(
                widthClass = AppWidthClass.EXPANDED,
                widthDp = 1280,
                heightDp = 800,
            )
        }

        // Tablet uses NavigationRail (including Settings item) and opens CourseWorkspace directly
        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()

        // CourseSidebar tabs and Course Page content appear simultaneously in workspace
        composeRule.waitUntilText("מבוא לקורס", substring = true).assertIsDisplayed()
        composeRule.waitUntilNodeExists(hasText("Announcements") and hasClickAction()).assertIsDisplayed()
        composeRule.waitUntilNodeExists(hasText("Assignments") and hasClickAction()).assertIsDisplayed()
        composeRule.waitUntilNodeExists(hasText("Files") and hasClickAction()).assertIsDisplayed()

        // Switch sections in-place via stationary sidebar
        composeRule.waitUntilNodeExists(hasText("Announcements") and hasClickAction()).performClick()
        composeRule.waitUntilText("ברוכים הבאים לסמסטר", substring = true).assertIsDisplayed()

        composeRule.waitUntilNodeExists(hasText("Files") and hasClickAction()).performClick()
        composeRule.waitUntilText("Syllabus 2026", substring = true).assertIsDisplayed()

        // Back from Tablet workspace exits directly to Courses (skips CourseHub per CourseHubRules)
        composeRule.onNodeWithContentDescription("Back to courses").performClick()
        composeRule.waitUntilText("Courses").assertIsDisplayed()
        composeRule.waitUntilText("Starred").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun announcements_andForums_loadBilingualContentFromMockServer() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot(widthClass = AppWidthClass.COMPACT) }

        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Announcements").performClick()

        // Announcement subject and author render from REST -> Room
        composeRule.waitUntilText("ברוכים הבאים לסמסטר", substring = true).performClick()
        composeRule.waitUntilText("פרופ׳ דנה כהן", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("שלום לכולם", substring = true).assertIsDisplayed()

        // Back to CourseHub and open Forums
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("ברוכים הבאים לסמסטר", substring = true)
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Forums").performClick()

        composeRule.waitUntilText("פורום שאלות ותשובות", substring = true).performClick()
        composeRule.waitUntilText("Question about Lab 1", substring = true).performClick()
        composeRule.waitUntilText("Yes, please guard shared state with a mutex.", substring = true)
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun phoneCourseHub_syllabusTabLoadsFiltersSwitchesLanguageAndUpdatesOnlyOnManualRefresh() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot(widthClass = AppWidthClass.COMPACT) }

        // Open Operating Systems course -> scroll to bottom Syllabus tile and open it
        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Syllabus").performScrollTo().performClick()

        // Verifies structured English content + Updated timestamp + manual refresh indicator
        composeRule.waitUntilText("Introduction to Data Communications", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("Updated ", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("Manual refresh").assertIsDisplayed()
        composeRule.waitUntilText("Prof. Y. OREN", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.waitUntilText("MR. N. DOLEV", substring = true).performScrollTo().assertIsDisplayed()

        // Filter staff to Group 2 -> Group 1 lecturer is hidden, Group 2 stays visible
        composeRule.waitUntilText("Group 2").performScrollTo().performClick()
        composeRule.waitUntilText("MR. N. DOLEV", substring = true).assertIsDisplayed()
        assertFalse(
            composeRule.onAllNodes(hasText("Prof. Y. OREN", substring = true)).fetchSemanticsNodes().isNotEmpty(),
        )

        // Switch language to Hebrew -> scroll hero back into view, tap עברית, verify free_text & bonus
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        composeRule.waitUntilText("עברית").performClick()
        composeRule.waitUntilText("מבוא לתקשורת נתונים", substring = true).assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("קורסי קדם", substring = true))
        composeRule.waitUntilText("קורסי קדם", substring = true).assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("בונוס", substring = true))
        composeRule.waitUntilText("בונוס", substring = true).assertIsDisplayed()

        // Back to CourseHub shows cached subtitle, and re-opening Syllabus triggers ZERO extra network calls
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("3.5 credits", substring = true).performScrollTo().assertIsDisplayed()

        val syllabusCallsBeforeReopen = e2e.moodleServer.recordedCalls.count {
            it.path.contains("syllabus_view.php") || it.path.contains("/course/view.php")
        }
        composeRule.onNodeWithText("Syllabus").performScrollTo().performClick()
        composeRule.waitUntilText("מבוא לתקשורת נתונים", substring = true).assertIsDisplayed()
        val syllabusCallsAfterReopen = e2e.moodleServer.recordedCalls.count {
            it.path.contains("syllabus_view.php") || it.path.contains("/course/view.php")
        }
        org.junit.Assert.assertEquals(
            "Re-opening a cached syllabus must NOT trigger automatic refresh",
            syllabusCallsBeforeReopen,
            syllabusCallsAfterReopen,
        )

        // Manual refresh via TopAppBar button fetches fresh server data
        e2e.moodleServer.syllabusHtmlOverride["${BguFixtures.SYLLABUS_OS_ID}:1"] =
            BguFixtures.hebrewSyllabusHtml(
                baseUrl = e2e.moodleServer.baseUrl,
                title = "מבוא לתקשורת נתונים - מעודכן",
            )
        composeRule.onNodeWithContentDescription("Refresh syllabus").performClick()
        composeRule.waitUntilText("מבוא לתקשורת נתונים - מעודכן", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun syllabusTab_showsNotPublishedStateAndParseErrorStateWithoutLosingCache() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot(widthClass = AppWidthClass.COMPACT) }

        // 1. Course without syllabus (Algorithms) -> wait for initial load, switch to All, open Algorithms
        composeRule.waitUntilText("מערכות הפעלה", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("All").performClick()
        composeRule.waitUntilText("Algorithms & Data Structures", substring = true).performClick()
        composeRule.waitUntilText("Syllabus").performScrollTo().performClick()
        composeRule.waitUntilText("No syllabus published").assertIsDisplayed()
        composeRule.waitUntilText("Last checked", substring = true).assertIsDisplayed()

        // Navigate back to Courses -> Starred -> open OS with malformed syllabus HTML -> shows parse error state
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Not published", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Starred").performClick()

        e2e.moodleServer.syllabusHtmlOverride["${BguFixtures.SYLLABUS_OS_ID}:2"] =
            "<html><body><div>Unparseable syllabus markup</div></body></html>"
        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Syllabus").performScrollTo().performClick()
        composeRule.waitUntilText("Couldn't read this course's syllabus format", substring = true).assertIsDisplayed()

        // Recover via Retry once server serves valid syllabus, then verify parse error on manual refresh preserves cache
        e2e.moodleServer.syllabusHtmlOverride.clear()
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.waitUntilText("Introduction to Data Communications", substring = true).assertIsDisplayed()

        e2e.moodleServer.syllabusHtmlOverride["${BguFixtures.SYLLABUS_OS_ID}:2"] =
            "<html><body><div>Corrupted refresh payload</div></body></html>"
        composeRule.onNodeWithContentDescription("Refresh syllabus").performClick()
        composeRule.waitUntilText("Couldn't read this course's syllabus format", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("Introduction to Data Communications", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tabletWorkspace_switchesToSyllabusFromStationarySidebar() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent {
            e2e.AppRoot(
                widthClass = AppWidthClass.EXPANDED,
                widthDp = 1280,
                heightDp = 800,
            )
        }

        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilNodeExists(hasText("Syllabus") and hasClickAction()).performScrollTo().performClick()
        composeRule.waitUntilText("Introduction to Data Communications", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("Updated ", substring = true).assertIsDisplayed()
    }
}
