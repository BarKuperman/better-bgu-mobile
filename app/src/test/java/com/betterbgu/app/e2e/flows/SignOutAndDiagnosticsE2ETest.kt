package com.betterbgu.app.e2e.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class SignOutAndDiagnosticsE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun errorLogsScreen_displaysRecordedFailure_andRedactsAllSecretsFromUi() {
        e2e.seedAuthenticatedSession(
            username = "student1",
            password = "SUPER_SECRET_PASSWORD_999",
        )
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
            // Force a real Moodle REST 500 error so MoodleApiClient logs it through LogRedactor into ApiErrorLogDao
            e2e.moodleServer.failRestFunctionWith500("core_course_get_contents")
            e2e.appContainer.repository.refreshCourseFiles(BguFixtures.COURSE_OS_ID)
        }

        val logsBefore = runBlocking { e2e.database.apiErrorLogDao().observeLogs().first() }
        assertTrue("Expected at least one recorded API error log", logsBefore.isNotEmpty())

        composeRule.setContent { e2e.AppRoot() }

        // Courses -> Settings -> Storage & Diagnostics -> Error Logs
        composeRule.waitUntilContentDescription("Settings").performClick()
        composeRule.waitUntilTextGone("Starred")
        composeRule.waitUntilText("Storage & Diagnostics")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("Error Logs")
            .performSemanticsAction(SemanticsActions.OnClick)

        composeRule.waitUntilText("Error Logs").assertIsDisplayed()
        composeRule.waitUntilText("core_course_get_contents", substring = true).performClick()
        composeRule.waitUntilText("HTTP 500", substring = true).assertIsDisplayed()

        // Walk the entire merged + unmerged semantics tree and verify zero raw secrets leak into UI
        val allVisibleText = composeRule.onAllNodes(isRoot().not(), useUnmergedTree = true)
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
            .flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            }
            .joinToString("\n")
        assertFalse("Raw wstoken must never appear in Error Logs UI", allVisibleText.contains("SEED_TOKEN_student1"))
        assertFalse("Raw password must never appear in Error Logs UI", allVisibleText.contains("SUPER_SECRET_PASSWORD_999"))
        assertFalse("Raw MoodleSession must never appear in Error Logs UI", allVisibleText.contains("seed_session_student1"))

        // Clear all logs from the top bar -> transitions to empty state and clears Room
        composeRule.waitUntilContentDescription("Clear all logs").performClick()
        composeRule.waitUntilText("No recorded errors").assertIsDisplayed()
        assertTrue(runBlocking { e2e.database.apiErrorLogDao().observeLogs().first().isEmpty() })
    }

    @Test
    fun settingsSignOut_clearsRoomCredentialsAndCookies_andReturnsToLoginScreen() {
        e2e.seedAuthenticatedSession()
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
        }
        assertTrue(
            "Precondition: courses cached in Room before sign-out",
            runBlocking { e2e.database.courseDao().getAllCoursesOnce().isNotEmpty() },
        )

        composeRule.setContent { e2e.AppRoot() }

        // Open Settings -> Account Hero Card ("student1") -> Sign Out
        composeRule.waitUntilContentDescription("Settings").performClick()
        composeRule.waitUntilTextGone("Starred")
        composeRule.waitUntilText("student1")
            .performSemanticsAction(SemanticsActions.OnClick)

        composeRule.waitUntilText("Sign Out")
            .performSemanticsAction(SemanticsActions.OnClick)

        // Confirm destructive Sign Out dialog
        composeRule.waitUntilText("Sign out of Better BGU?").assertIsDisplayed()
        // Both the card behind the dialog and the dialog confirm button say "Sign Out"; click the dialog button (last)
        val signOutNodes = composeRule.onAllNodesWithText("Sign Out")
        signOutNodes[signOutNodes.fetchSemanticsNodes().lastIndex].performClick()

        // Returns to LoginScreen and wipes Room, credentials, and Moodle cookies
        composeRule.waitUntilText("Sign in to BGU Moodle", timeoutMs = 10_000L).assertIsDisplayed()
        composeRule.waitUntilCondition {
            runBlocking {
                !e2e.credentialProvider.hasCredentials() &&
                    e2e.database.courseDao().getAllCoursesOnce().isEmpty()
            }
        }
        assertFalse(
            "Credentials must be cleared on sign-out",
            runBlocking { e2e.credentialProvider.hasCredentials() },
        )
        val remainingCookies = e2e.appContainer.cookieJar.loadForRequest(e2e.moodleServer.baseUrl.toHttpUrl())
        assertTrue("Moodle cookies must be cleared on sign-out", remainingCookies.isEmpty())
    }
}
