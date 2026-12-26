package com.betterbgu.app.e2e.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
        composeRule.onNodeWithText("Assignments").assertIsDisplayed()
        composeRule.onNodeWithText("Quizzes").assertIsDisplayed()

        // 1. Course Page (including Moodle 4.5 delegated subsection) -> Back returns to CourseHub
        composeRule.onNodeWithText("Course Page").performClick()
        composeRule.waitUntilText("מבוא לקורס", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Quizzes").assertIsDisplayed()

        // 2. Quizzes -> Quiz Detail -> Review Questions (strictly read-only, zero write/start calls)
        composeRule.onNodeWithText("Quizzes").performClick()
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
        composeRule.waitUntilText("Grades").assertIsDisplayed()

        // 3. Grades section loads graded assignment and total
        composeRule.onNodeWithText("Grades").performClick()
        composeRule.waitUntilText("Assignment 1 - Processes & Threads", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("95", substring = true).assertIsDisplayed()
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
}
