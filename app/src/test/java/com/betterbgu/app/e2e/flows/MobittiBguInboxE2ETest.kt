package com.betterbgu.app.e2e.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilContentDescription
import com.betterbgu.app.e2e.harness.waitUntilText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class MobittiBguInboxE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun bguInbox_fetchesOnlyPrivateMessages_rendersHtmlDetail_andMarksReadLocallyOnly() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent { e2e.AppRoot() }

        // Open Notifications hub from Courses bell button
        composeRule.waitUntilContentDescription("Announcements and forums").performClick()

        // All 3 tabs fit on screen simultaneously without horizontal overflow
        composeRule.waitUntilText("Announcements").assertIsDisplayed()
        composeRule.waitUntilText("Forums").assertIsDisplayed()
        composeRule.waitUntilText("BGU Inbox").assertIsDisplayed()

        // Switch to 3rd tab: BGU Inbox
        composeRule.onNodeWithText("BGU Inbox").performClick()

        // Private message from FakeMobittiServer renders cleanly in Hebrew
        composeRule.waitUntilText("שיבוץ חדרי בחינה סמסטר א׳", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("מדור בחינות", substring = true).assertIsDisplayed()

        // Verify strict private-only protocol & cookie isolation
        val msgCalls = e2e.mobittiServer.recordedCalls.filter {
            it.path == "/servlet/MobittiController/1.0/mobitti/getClientMessages"
        }
        assertTrue("Expected getClientMessages call", msgCalls.isNotEmpty())
        assertTrue(
            "Every getClientMessages call must send moduleId=646 & onlyInFeed=false",
            msgCalls.all {
                it.body.contains("moduleId=646") &&
                    it.body.contains("onlyInFeed=false") &&
                    !it.body.contains("onlyInFeed=true")
            },
        )
        assertTrue(
            "Moodle/Gezer/BGU4U cookies must NEVER leak to Mobitti",
            e2e.mobittiServer.recordedCalls.none { !it.cookieHeader.isNullOrBlank() },
        )

        // Unread count in Room starts at 1
        assertEquals(
            1,
            runBlocking { e2e.appContainer.mobittiRepository.observeUnreadPrivateMessagesCount().first() },
        )

        // Open message detail -> renders HTML content natively and marks read locally in Room
        composeRule.onNodeWithText("שיבוץ חדרי בחינה סמסטר א׳", substring = true).performClick()
        composeRule.waitUntilText("חדרי הבחינה עבור מועד א׳ פורסמו במערכת.", substring = true).assertIsDisplayed()

        composeRule.waitUntilCondition {
            runBlocking { e2e.appContainer.mobittiRepository.observeUnreadPrivateMessagesCount().first() == 0 }
        }

        // Strictly read-only toward Mobitti: never calls markUserMessageAsRead or deleteUserMessage
        assertTrue(
            "Local-only read tracking must never call remote Mobitti write endpoints",
            e2e.mobittiServer.recordedCalls.none {
                it.path.contains("markUserMessageAsRead") || it.path.contains("deleteUserMessage")
            },
        )

        // Re-syncing preserves local isRead = true even though server still returns readByUser = false
        runBlocking {
            val res = e2e.appContainer.mobittiRepository.syncPrivateMessages()
            assertTrue(res.isSuccess)
            assertEquals(
                0,
                e2e.appContainer.mobittiRepository.observeUnreadPrivateMessagesCount().first(),
            )
        }
    }
}
