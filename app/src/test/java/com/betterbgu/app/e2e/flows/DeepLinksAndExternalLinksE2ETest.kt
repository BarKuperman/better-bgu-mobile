package com.betterbgu.app.e2e.flows

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.security.ExternalLinkOpener
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.ui.navigation.DeepLinkRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class DeepLinksAndExternalLinksE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun authenticatedDeepLinks_routeDirectlyToAssignmentQuizAndGrades() {
        e2e.seedAuthenticatedSession()
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
            e2e.appContainer.repository.refreshCourseAssignments(BguFixtures.COURSE_OS_ID).getOrThrow()
            e2e.appContainer.repository.refreshCourseQuizzes(BguFixtures.COURSE_OS_ID).getOrThrow()
        }

        var pendingDeepLink by mutableStateOf<DeepLinkRequest?>(
            DeepLinkRequest.OpenAssignmentDetail(BguFixtures.ASSIGN_1_ID),
        )
        composeRule.setContent {
            e2e.AppRoot(
                pendingDeepLink = pendingDeepLink,
                onDeepLinkConsumed = { pendingDeepLink = null },
            )
        }

        // 1. Assignment deep link lands directly on AssignmentDetailScreen
        composeRule.waitUntilText("Implement a multi-threaded scheduler in C.", substring = true)
            .assertIsDisplayed()
        composeRule.waitUntilCondition { pendingDeepLink == null }

        // 2. Quiz deep link lands directly on QuizDetailScreen
        composeRule.runOnUiThread {
            pendingDeepLink = DeepLinkRequest.OpenQuizDetail(BguFixtures.QUIZ_1_ID)
        }
        composeRule.waitUntilText("Quiz 1 - Virtual Memory", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("Review quiz covering paging and TLBs.", substring = true).assertIsDisplayed()

        // 3. Course Grades deep link lands directly on Grades section
        composeRule.runOnUiThread {
            pendingDeepLink = DeepLinkRequest.OpenCourseGrades(BguFixtures.COURSE_OS_ID)
        }
        composeRule.waitUntilText("95", substring = true).assertIsDisplayed()
    }

    @Test
    fun unauthenticatedDeepLink_isConsumedSafelyWithoutLeavingLoginScreen() {
        var consumed = false
        var pendingDeepLink by mutableStateOf<DeepLinkRequest?>(
            DeepLinkRequest.OpenAllAnnouncements,
        )
        composeRule.setContent {
            e2e.AppRoot(
                pendingDeepLink = pendingDeepLink,
                onDeepLinkConsumed = {
                    consumed = true
                    pendingDeepLink = null
                },
            )
        }

        composeRule.waitUntilText("Sign in to BGU Moodle").assertIsDisplayed()
        composeRule.waitUntilCondition { consumed && pendingDeepLink == null }
    }

    @Test
    fun externalLinkOpener_allowsHttpsAndZoomSchemes_andBlocksUnsafeSchemes() {
        val shadowApp = Shadows.shadowOf(e2e.application)

        // Allowed HTTPS URL launches activity intent
        assertTrue(ExternalLinkOpener.openWebUrl(e2e.application, "https://moodle.bgu.ac.il/moodle"))
        val httpsIntent = shadowApp.nextStartedActivity
        assertNotNull(httpsIntent)
        assertEquals(Intent.ACTION_VIEW, httpsIntent.action)
        assertEquals("https://moodle.bgu.ac.il/moodle", httpsIntent.dataString)

        // Allowed Zoom deep-link scheme launches activity intent
        assertTrue(ExternalLinkOpener.openZoomMeetingUrl(e2e.application, "zoommtg://bgu.zoom.us/join?confno=123456"))
        val zoomIntent = shadowApp.nextStartedActivity
        assertNotNull(zoomIntent)
        assertEquals("zoommtg://bgu.zoom.us/join?confno=123456", zoomIntent.dataString)

        // Disallowed schemes (javascript:, file:, USSD tel:*#06#) are strictly blocked
        assertFalse(ExternalLinkOpener.openContentLink(e2e.application, "javascript:alert(1)"))
        assertFalse(ExternalLinkOpener.openContentLink(e2e.application, "file:///etc/passwd"))
        assertFalse(ExternalLinkOpener.openContentLink(e2e.application, "tel:*#06#"))
        assertNull("Blocked URLs must never start an Activity", shadowApp.nextStartedActivity)
    }
}
