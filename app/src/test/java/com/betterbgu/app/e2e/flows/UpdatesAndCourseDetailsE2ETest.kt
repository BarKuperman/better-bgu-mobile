package com.betterbgu.app.e2e.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.update.AppUpdateManager
import com.betterbgu.app.core.update.GitHubReleaseClient
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilContentDescription
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.e2e.harness.waitUntilTextGone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class UpdatesAndCourseDetailsE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun inAppUpdates_consentPrompt_checksGitHub_dismissesCard_andOpensReleaseNotesSheetFromSettings() {
        e2e.seedAuthenticatedSession()
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
        }

        val githubServer = MockWebServer()
        githubServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return if (path.startsWith("/releases")) {
                    MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody(
                            """
                            [
                              {
                                "tag_name": "v9.9.9",
                                "draft": false,
                                "prerelease": false,
                                "published_at": "2026-12-26T10:00:00Z",
                                "body": "## Highlights\n- Added emulator-free E2E test coverage.",
                                "assets": [
                                  {"id": 1001, "name": "better-bgu-v9.9.9.apk", "size": 204800},
                                  {"id": 1002, "name": "better-bgu-v9.9.9.apk.sha256", "size": 96}
                                ]
                              }
                            ]
                            """.trimIndent(),
                        )
                } else {
                    MockResponse().setResponseCode(404)
                }
            }
        }
        githubServer.start()

        val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var savedPrefsJson: String? = null
        val updatesDir = File(e2e.application.filesDir, "test_updates_${System.nanoTime()}")
        try {
            val manager = AppUpdateManager(
                scope = updateScope,
                installed = "1.0.0",
                directory = updatesDir,
                read = { savedPrefsJson },
                write = { savedPrefsJson = it },
                verify = { _, _, _ -> },
                client = GitHubReleaseClient(base = githubServer.url("/releases").toString().trimEnd('/')),
            )
            manager.enterForeground()

            composeRule.setContent {
                e2e.AppRoot(
                    appUpdates = manager,
                    canAskForUpdates = true,
                )
            }

            // 1. One-time consent dialog appears on Courses
            composeRule.waitUntilText("Stay up to date").assertIsDisplayed()
            composeRule.onNodeWithText("Enable").performClick()

            // 2. Opting in triggers the GitHub check -> update card displays on Courses
            composeRule.waitUntilText("Better BGU v9.9.9 is available", timeoutMs = 10_000L)
                .assertIsDisplayed()

            // 3. Dismiss card for this version -> card disappears and stays dismissed
            composeRule.waitUntilContentDescription("Dismiss this version").performClick()
            composeRule.waitUntilTextGone("Better BGU v9.9.9 is available")
            assertEquals("v9.9.9", manager.state.value.prefs.dismissed)

            // 4. Settings -> Storage & Diagnostics still surfaces the update & opens release notes sheet
            composeRule.waitUntilContentDescription("Settings").performClick()
            composeRule.waitUntilTextGone("Starred")
            composeRule.waitUntilText("Storage & Diagnostics")
                .performSemanticsAction(SemanticsActions.OnClick)

            composeRule.waitUntilText("View update · v9.9.9")
                .performSemanticsAction(SemanticsActions.OnClick)

            composeRule.waitUntilText("Better BGU v9.9.9").assertIsDisplayed()
            composeRule.waitUntilText("Added emulator-free E2E test coverage.", substring = true)
                .assertIsDisplayed()
        } finally {
            updateScope.cancel()
            githubServer.shutdown()
            updatesDir.deleteRecursively()
        }
    }

    @Test
    fun courseDetailsScreen_customAccentColorAndIcon_persistToRoom() {
        e2e.seedAuthenticatedSession()
        runBlocking {
            e2e.appContainer.repository.refreshCourses(CourseClassification.FAVOURITES).getOrThrow()
        }

        composeRule.setContent { e2e.AppRoot() }

        // Open Course -> Course details & appearance
        composeRule.waitUntilText("מערכות הפעלה", substring = true).performClick()
        composeRule.waitUntilContentDescription("Course details & appearance").performClick()
        composeRule.waitUntilText("Information").assertIsDisplayed()

        // Scroll to Color section -> pick "Blue" (#2563EB) -> persists to Room
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasContentDescription("Blue"))
        composeRule.waitUntilContentDescription("Blue").performClick()

        composeRule.waitUntilCondition {
            runBlocking {
                e2e.database.courseDao().getCourseById(BguFixtures.COURSE_OS_ID)?.accentColorHex == "#2563EB"
            }
        }
        composeRule.waitUntilContentDescription("Blue selected").assertIsDisplayed()

        // Scroll to Logo section -> select "Security" icon -> persists to Room
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasContentDescription("Security"))
        composeRule.waitUntilContentDescription("Security").performClick()

        composeRule.waitUntilCondition {
            runBlocking {
                e2e.database.courseDao().getCourseById(BguFixtures.COURSE_OS_ID)?.iconKey == "security"
            }
        }

        val updated = runBlocking { e2e.database.courseDao().getCourseById(BguFixtures.COURSE_OS_ID) }
        assertNotNull(updated)
        assertEquals("#2563EB", updated!!.accentColorHex)
        assertEquals("security", updated.iconKey)

        // Reset icon back to Auto and verify Room clears iconKey
        composeRule.waitUntilText("Reset to Auto").performClick()
        composeRule.waitUntilCondition {
            runBlocking {
                e2e.database.courseDao().getCourseById(BguFixtures.COURSE_OS_ID)?.iconKey == null
            }
        }
    }
}
