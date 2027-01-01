package com.betterbgu.app.e2e.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilContentDescription
import com.betterbgu.app.e2e.harness.waitUntilNodeExists
import com.betterbgu.app.e2e.harness.waitUntilText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class GezerExamsE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun gezerExams_validatesId_syncsWindows1255_downloadsPdf_andIsolatesCookies() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot() }

        // Open More -> Exams without saved ID: Upcoming tab immediately loads Mobitti hours & rooms!
        composeRule.waitUntilText("More").performClick()
        composeRule.waitUntilNodeExists(hasText("Exams") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)

        composeRule.waitUntilText("מערכות הפעלה", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("09:00", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("בנין 34", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("חדר 201", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("טרם נקבע מקום", substring = true).assertIsDisplayed()

        // Switch to Gezer tab without saved ID -> shows ID onboarding form
        composeRule.waitUntilText("Gezer").performClick()
        composeRule.waitUntilText("Connect & Load Exams").assertIsDisplayed()

        // 1. Invalid ID -> displays validation error and stays on setup form
        val idField = composeRule.onNode(
            hasSetTextAction() and hasText("Israeli ID / Passport", substring = true),
        )
        idField.performTextInput("000000000")
        composeRule.onNodeWithText("Connect & Load Exams").performClick()

        composeRule.waitUntilText("Connect & Load Exams").assertIsDisplayed()
        composeRule.waitUntilCondition {
            e2e.gezerServer.recordedCalls.any { it.path == "/meser/main.php" && it.body.contains("id=000000000") }
        }
        assertTrue(runBlocking { e2e.credentialProvider.getGezerId() == null })

        // 2. Valid ID -> connects via windows-1255, syncs upcoming & grades into Room
        idField.performTextClearance()
        idField.performTextInput(BguFixtures.DEFAULT_GEZER_ID)
        composeRule.onNodeWithText("Connect & Load Exams").performClick()

        // Graded exam + download PDF button appear right on the Gezer tab
        composeRule.waitUntilText("אלגוריתמים", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("94", substring = true).assertIsDisplayed()

        // Switch back to Upcoming -> Gezer + Mobitti merged exam still shows time & room cleanly
        composeRule.waitUntilText("Upcoming", substring = true).performClick()
        composeRule.waitUntilText("מערכות הפעלה", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("09:00", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("בנין 34", substring = true).assertIsDisplayed()

        // Switch back to Gezer tab for PDF scan test
        composeRule.waitUntilText("Gezer").performClick()
        composeRule.waitUntilText("אלגוריתמים", substring = true).assertIsDisplayed()

        // 3. Tap scanned exam PDF -> 2-step tiflink.php -> exam.php, strips leading whitespace before %PDF-
        composeRule.waitUntilContentDescription("הורד מחברת בחינה").performClick()

        // Wait until PDF is downloaded and cached path is saved in Room
        composeRule.waitUntilCondition(timeoutMs = 10_000L) {
            runBlocking {
                e2e.database.examDao().observeAll().first().any { !it.localPdfPath.isNullOrBlank() }
            }
        }
        val cachedExam = runBlocking {
            e2e.database.examDao().observeAll().first().firstOrNull { !it.localPdfPath.isNullOrBlank() }
        }
        assertNotNull(cachedExam)
        val pdfFile = File(cachedExam!!.localPdfPath!!)
        assertTrue("Downloaded exam PDF must exist on disk", pdfFile.isFile)
        val header = pdfFile.readBytes().copyOfRange(0, 5).toString(Charsets.US_ASCII)
        assertEquals("Leading BGU PHP whitespace must be stripped before %PDF-", "%PDF-", header)

        // Button icon updates to cached/open state
        composeRule.waitUntilContentDescription("פתח מחברת בחינה").assertIsDisplayed()

        // 4. Security invariant: strict cookie isolation between Moodle, Gezer, and BGU4U
        assertTrue(
            "MoodleSession cookie must NEVER be sent to Gezer",
            e2e.gezerServer.recordedCalls.none { it.cookieHeader?.contains("MoodleSession") == true },
        )
        assertTrue(
            "Gezer PHPSESSID cookie must NEVER be sent to Moodle",
            e2e.moodleServer.recordedCalls.none { it.cookieHeader?.contains("PHPSESSID") == true },
        )
        assertTrue(
            "MoodleSession and PHPSESSID cookies must NEVER be sent to BGU4U",
            e2e.bgu4uServer.recordedCalls.none {
                it.cookieHeader?.contains("MoodleSession") == true ||
                    it.cookieHeader?.contains("PHPSESSID") == true
            },
        )
        assertTrue(
            "Moodle, Gezer, and BGU4U cookies must NEVER be sent to Mobitti",
            e2e.mobittiServer.recordedCalls.none { !it.cookieHeader.isNullOrBlank() },
        )
    }
}
