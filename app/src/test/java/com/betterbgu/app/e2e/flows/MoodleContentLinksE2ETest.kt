package com.betterbgu.app.e2e.flows

import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.performLinkClick
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class MoodleContentLinksE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(effectContext = Dispatchers.Main)

    @Test
    fun announcementRichTextLinks_routeAssignmentLocally_andAutoSyncMissingResourceFile() {
        e2e.seedAuthenticatedSession()
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
            // Sync assignments so the embedded assignment link resolves in Room,
            // but intentionally leave course_files EMPTY to verify single-course missing-resource sync.
            e2e.appContainer.repository.refreshCourseAssignments(BguFixtures.COURSE_OS_ID).getOrThrow()
        }
        assertTrue(
            "course_files should start empty before tapping resource link",
            runBlocking { e2e.database.courseFileDao().getByCourseOnce(BguFixtures.COURSE_OS_ID).isEmpty() },
        )

        composeRule.setContent { e2e.AppRoot() }

        // Open Course -> Announcements -> Welcome announcement (has 2 MoodleContentLinks)
        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Announcements").performClick()
        composeRule.waitUntilText("ברוכים הבאים לסמסטר", substring = true).performClick()
        composeRule.waitUntilText("תרגיל 1", substring = true).assertIsDisplayed()

        // 1. Click embedded assignment link ("תרגיל 1") -> navigates directly to AssignmentDetailScreen
        composeRule.onNodeWithText("תרגיל 1", substring = true)
            .performLinkClick("mod/assign/view.php?id=${BguFixtures.ASSIGN_1_CMID}")
        composeRule.waitUntilText("Implement a multi-threaded scheduler in C.", substring = true)
            .assertIsDisplayed()

        // Navigate back to AnnouncementDetailScreen
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("סילבוס הקורס", substring = true).assertIsDisplayed()

        // 2. Click embedded resource link ("סילבוס הקורס") when course_files is empty ->
        // triggers single-course refreshCourseFiles, downloads via CourseFileManager preserving
        // sanitized filename "Syllabus 2026.pdf", and fires ACTION_VIEW intent.
        composeRule.onNodeWithText("סילבוס הקורס", substring = true)
            .performLinkClick("mod/resource/view.php?id=${BguFixtures.RESOURCE_SYLLABUS_CMID}")

        composeRule.waitUntilCondition(timeoutMs = 10_000L) {
            runBlocking {
                e2e.database.courseFileDao()
                    .getByCourseOnce(BguFixtures.COURSE_OS_ID)
                    .any { !it.localPath.isNullOrBlank() }
            }
        }

        val syncedFile = runBlocking {
            e2e.database.courseFileDao()
                .getByCourseOnce(BguFixtures.COURSE_OS_ID)
                .first { it.moduleId == BguFixtures.RESOURCE_SYLLABUS_CMID }
        }
        val localFile = File(syncedFile.localPath!!)
        assertTrue("Downloaded resource file must exist on disk", localFile.isFile)
        assertEquals("Preserved sanitized uploaded filename", "Syllabus 2026.pdf", localFile.name)

        // Verify viewer intent was launched for the downloaded PDF
        val shadowApp = Shadows.shadowOf(e2e.application)
        composeRule.waitUntilCondition { shadowApp.peekNextStartedActivity() != null }
        val openIntent = shadowApp.nextStartedActivity
        assertNotNull(openIntent)
        assertEquals(Intent.ACTION_VIEW, openIntent.action)

        // Confirm only the source course's files were synced (no fan-out to other courses)
        val contentsCalls = e2e.moodleServer.recordedCalls.filter {
            it.wsFunction == "core_course_get_contents"
        }
        assertTrue(contentsCalls.isNotEmpty())
        assertTrue(contentsCalls.all { it.body.contains("courseid=${BguFixtures.COURSE_OS_ID}") })
    }
}
