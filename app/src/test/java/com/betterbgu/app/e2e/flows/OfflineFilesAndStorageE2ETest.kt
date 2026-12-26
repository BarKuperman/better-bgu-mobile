package com.betterbgu.app.e2e.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilContentDescription
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.e2e.harness.waitUntilTextGone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class OfflineFilesAndStorageE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun courseFiles_downloadPreservesSanitizedName_andStorageManagerDeletesAllOfflineFiles() {
        e2e.seedAuthenticatedSession()
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
        }

        composeRule.setContent { e2e.AppRoot() }

        // Open Course -> Files tab
        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilText("Files").performClick()
        composeRule.waitUntilText("Syllabus 2026", substring = true).assertIsDisplayed()

        // Tap Download offline button on Course Syllabus (filename: Syllabus 2026.pdf)
        composeRule.waitUntilContentDescription("Download offline").performClick()

        // Wait until file is persisted to disk and Room localPath is populated
        composeRule.waitUntilCondition(timeoutMs = 10_000L) {
            runBlocking {
                e2e.database.courseFileDao()
                    .getByCourseOnce(BguFixtures.COURSE_OS_ID)
                    .any { !it.localPath.isNullOrBlank() }
            }
        }

        val downloadedEntity = runBlocking {
            e2e.database.courseFileDao()
                .getByCourseOnce(BguFixtures.COURSE_OS_ID)
                .first { it.moduleId == BguFixtures.RESOURCE_SYLLABUS_CMID }
        }
        val localFile = File(downloadedEntity.localPath!!)
        assertTrue("Offline PDF should exist on disk", localFile.isFile)
        assertEquals("Syllabus 2026.pdf", localFile.name)
        assertTrue("Offline PDF should be non-empty", localFile.length() > 0L)

        // Navigate back to Courses -> Settings -> Storage & Diagnostics -> Storage & Offline Data
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilText("Announcements").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntilContentDescription("Settings").performClick()
        composeRule.waitUntilTextGone("Starred")

        composeRule.waitUntilText("Storage & Diagnostics")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("Manage")
            .performSemanticsAction(SemanticsActions.OnClick)

        // StorageManagerScreen shows the course's offline download and the Delete All button
        composeRule.waitUntilText("Storage & Offline Data").assertIsDisplayed()
        composeRule.waitUntilText("Delete All Offline Downloads", substring = true)
            .performClick()

        // Confirm dialog -> Delete All
        composeRule.waitUntilText("Delete all offline downloads?").assertIsDisplayed()
        composeRule.onNodeWithText("Delete All").performClick()

        // Verify disk file is removed, Room localPath cleared, and empty-downloads state shown
        composeRule.waitUntilText("No offline course downloads").assertIsDisplayed()
        composeRule.waitUntilCondition {
            !localFile.exists() && runBlocking {
                e2e.database.courseFileDao()
                    .getByCourseOnce(BguFixtures.COURSE_OS_ID)
                    .all { it.localPath.isNullOrBlank() }
            }
        }
        assertFalse("Offline file must be deleted from disk", localFile.exists())
    }
}
