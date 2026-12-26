package com.betterbgu.app.e2e.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilNodeExists
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.e2e.harness.waitUntilTextGone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class AuthAndCoursesE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun coldStartLogin_syncsCoursesIntoRoom_andSupportsFilterTabs() {
        composeRule.setContent { e2e.AppRoot() }

        composeRule.waitUntilText("Sign in to BGU Moodle").assertIsDisplayed()

        composeRule.onNode(hasSetTextAction() and hasText("BGU Username"))
            .performTextInput(BguFixtures.DEFAULT_USERNAME)
        composeRule.onNode(hasSetTextAction() and hasText("Password"))
            .performTextInput(BguFixtures.DEFAULT_PASSWORD)
        composeRule.onNodeWithText("Sign in to BGU Moodle").performClick()

        // Default filter is Starred -> Operating Systems (Hebrew/English) appears from Room + MockWebServer
        composeRule.waitUntilText("מערכות הפעלה", substring = true).assertIsDisplayed()

        // Switch to "In progress" -> non-starred Algorithms course appears too
        composeRule.onNodeWithText("In progress").performClick()
        composeRule.waitUntilText("Algorithms & Data Structures", substring = true).assertIsDisplayed()

        // Verify courses persisted in real in-memory Room DB
        val storedCourses = runBlocking { e2e.database.courseDao().observeAllCourses().first() }
        assertTrue(storedCourses.any { it.id == BguFixtures.COURSE_OS_ID })
        assertTrue(storedCourses.any { it.id == BguFixtures.COURSE_ALGO_ID })
        assertTrue(e2e.appContainer.cookieJar.hasCookie("MoodleSession"))
    }

    @Test
    fun wrongPassword_showsFriendlyError_andStaysOnLoginScreen() {
        composeRule.setContent { e2e.AppRoot() }

        composeRule.waitUntilText("Sign in to BGU Moodle")
        composeRule.onNode(hasSetTextAction() and hasText("BGU Username"))
            .performTextInput(BguFixtures.DEFAULT_USERNAME)
        composeRule.onNode(hasSetTextAction() and hasText("Password"))
            .performTextInput("definitely-wrong-password")
        composeRule.onNodeWithText("Sign in to BGU Moodle").performClick()

        // Friendly error shown and button re-enabled on LoginScreen
        composeRule.waitUntilText("Invalid", substring = true, ignoreCase = true).assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to BGU Moodle").assertIsEnabled()
        assertFalse(runBlocking { e2e.credentialProvider.hasCredentials() })
    }

    @Test
    fun sessionExpiry_recoversSilently_andPasswordInvalidationRedirectsToReauth() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot() }

        // Initial courses load cleanly
        composeRule.waitUntilText("מערכות הפעלה", substring = true).assertIsDisplayed()

        // 1. Transient session expiry -> silent re-login succeeds transparently
        composeRule.waitUntilNodeExists(hasContentDescription("Refresh courses") and isEnabled())
        e2e.moodleServer.expireNextAuthenticatedRequest = true
        val loginPostsBefore = e2e.moodleServer.recordedCalls.count {
            it.path == "/moodle/login/index.php" && it.method == "POST"
        }
        composeRule.onNodeWithContentDescription("Refresh courses").performClick()
        composeRule.waitUntilCondition {
            e2e.moodleServer.recordedCalls.count {
                it.path == "/moodle/login/index.php" && it.method == "POST"
            } > loginPostsBefore
        }
        composeRule.waitUntilNodeExists(hasContentDescription("Refresh courses") and isEnabled())
        composeRule.waitUntilText("מערכות הפעלה", substring = true).assertIsDisplayed()

        // 2. Server password changes + session expires -> transitions back to LoginScreen with prefilled username
        e2e.moodleServer.invalidatePassword(BguFixtures.DEFAULT_USERNAME, "brand_new_pass_999")
        composeRule.onNodeWithContentDescription("Refresh courses").performClick()

        composeRule.waitUntilText("Sign in to BGU Moodle").assertIsDisplayed()
        composeRule.waitUntilText(
            "Sign in with your updated password to keep your offline downloads and settings.",
            substring = true,
        ).assertIsDisplayed()
        composeRule.waitUntilNodeExists(hasSetTextAction() and hasText(BguFixtures.DEFAULT_USERNAME, substring = true))
    }

    @Test
    fun accountSwitch_wipesPreviousAccountRoomDataAndLoadsNewUserCourses() {
        e2e.seedAuthenticatedSession(
            username = BguFixtures.DEFAULT_USERNAME,
            password = BguFixtures.DEFAULT_PASSWORD,
        )
        composeRule.setContent { e2e.AppRoot() }

        // Verify student1 course is loaded and persisted in Room
        composeRule.waitUntilText("מערכות הפעלה", substring = true).assertIsDisplayed()
        composeRule.waitUntilNodeExists(hasContentDescription("Refresh courses") and isEnabled())
        assertEquals(
            1,
            runBlocking { e2e.database.courseDao().observeStarredCourses().first().size },
        )

        // Expire student1 password so app returns to LoginScreen while preserving lastAuthenticatedUsername
        e2e.moodleServer.invalidatePassword(BguFixtures.DEFAULT_USERNAME, "changed_password")
        composeRule.onNodeWithContentDescription("Refresh courses").performClick()
        composeRule.waitUntilText("Sign in to BGU Moodle").assertIsDisplayed()

        // Enter student2 credentials -> warning banner appears, then sign in cleans student1 data
        val usernameField = composeRule.onNode(hasSetTextAction() and hasText("BGU Username"))
        usernameField.performTextClearance()
        usernameField.performTextInput(BguFixtures.SECOND_USERNAME)

        composeRule.waitUntilText(
            "Signing in as a different account will clear the previous account's cached data",
            substring = true,
        ).assertIsDisplayed()

        composeRule.onNode(hasSetTextAction() and hasText("Password"))
            .performTextInput(BguFixtures.SECOND_PASSWORD)
        composeRule.onNodeWithText("Sign in to BGU Moodle").performClick()

        // Student 2's course appears, Student 1's course is gone from both UI and Room
        composeRule.waitUntilText("Linear Algebra for Student 2", substring = true).assertIsDisplayed()
        composeRule.waitUntilTextGone("מערכות הפעלה", substring = true)

        val coursesAfterSwitch = runBlocking { e2e.database.courseDao().observeAllCourses().first() }
        assertTrue(coursesAfterSwitch.none { it.id == BguFixtures.COURSE_OS_ID })
        assertTrue(coursesAfterSwitch.any { it.id == BguFixtures.COURSE_STUDENT2_ID })
    }
}
