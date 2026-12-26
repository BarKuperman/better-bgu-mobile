package com.betterbgu.app.e2e.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkManager
import com.betterbgu.app.BuildConfig
import com.betterbgu.app.core.notifications.AnnouncementSyncWorker
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilNodeExists
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.e2e.harness.waitUntilTextGone
import com.betterbgu.app.ui.theme.AppWidthClass
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class SettingsAndAdaptiveUiE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun phoneSettings_navigatesCategoryHub_persistsPreferences_reconcilesWorkManager_andEnforcesIdLabel() {
        e2e.seedAuthenticatedSession(gezerId = BguFixtures.DEFAULT_GEZER_ID)
        composeRule.setContent { e2e.AppRoot(widthClass = AppWidthClass.COMPACT) }

        composeRule.waitUntilText("מערכות הפעלה", substring = true)
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.waitUntilTextGone("Starred")

        // Category Hub renders Account Hero Card (username) + primary categories + version footer
        composeRule.waitUntilText(BguFixtures.DEFAULT_USERNAME, substring = true).assertIsDisplayed()
        composeRule.waitUntilText("Appearance").assertIsDisplayed()
        composeRule.onNodeWithText("Notifications & Alerts").assertIsDisplayed()
        composeRule.onNodeWithText("Storage & Diagnostics").assertIsDisplayed()
        composeRule.waitUntilText(
            BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V"),
            substring = true,
        )

        // 1. Appearance -> toggle Pure Black AMOLED -> persists in SettingsRepository
        composeRule.waitUntilNodeExists(hasText("Appearance") and hasClickAction())
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitUntilText("Theme & Color", ignoreCase = true)
        composeRule.waitForIdle()
        composeRule.waitUntilNodeExists(hasText("Pure Black AMOLED") and hasClickAction())
            .performScrollTo()
            .performClick()
        composeRule.waitUntilCondition {
            runBlocking { e2e.settingsRepository.currentSettings().amoledDark }
        }
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 2. Notifications & Alerts -> enable Course Announcements switch -> WorkManager periodic work enqueued
        composeRule.waitUntilNodeExists(hasText("Notifications & Alerts") and hasClickAction())
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitUntilText("Course Announcements")
        composeRule.waitForIdle()
        // Toggle Course Announcements Switch (index 0 is Quiet Hours, index 1 is Course Announcements)
        composeRule.waitUntilCondition {
            composeRule.onAllNodes(isToggleable() and androidx.compose.ui.test.isOff())
                .fetchSemanticsNodes().size >= 2
        }
        composeRule.onAllNodes(isToggleable() and androidx.compose.ui.test.isOff())[1]
            .performScrollTo()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitUntilCondition {
            runBlocking { e2e.settingsRepository.currentSettings().announcementNotificationsEnabled }
        }
        composeRule.waitUntilCondition {
            WorkManager.getInstance(e2e.application)
                .getWorkInfosForUniqueWork(AnnouncementSyncWorker.WORK_NAME)
                .get()
                .isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 3. Account & Security (via Account Hero Card) -> enforces "ID" label (never "BGU ID")
        composeRule.waitUntilNodeExists(
            hasText(BguFixtures.DEFAULT_USERNAME, substring = true) and hasClickAction(),
        ).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitUntilText("Credentials", ignoreCase = true).assertIsDisplayed()
        composeRule.waitUntilText("ID").assertIsDisplayed()
        composeRule.waitUntilText("Connected").assertIsDisplayed()
        assertTrue(
            "Government ID must always be labeled 'ID', never 'BGU ID'",
            composeRule.onAllNodes(hasText("BGU ID", substring = true, ignoreCase = true))
                .fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tabletSettings_usesTwoPaneListDetailLayout_andSwitchesDetailInPlace() {
        e2e.seedAuthenticatedSession()
        composeRule.setContent {
            e2e.AppRoot(
                widthClass = AppWidthClass.EXPANDED,
                widthDp = 1280,
                heightDp = 800,
            )
        }

        // Open Settings from Tablet NavigationRail
        composeRule.waitUntilText("Settings").performClick()

        // 2-pane layout shows both category list and default detail pane simultaneously
        composeRule.waitUntilNodeExists(hasText("Appearance") and hasClickAction()).assertIsDisplayed()
        composeRule.waitUntilText("Theme & Color", ignoreCase = true).assertIsDisplayed()
        composeRule.waitUntilText(BguFixtures.DEFAULT_USERNAME, substring = true).assertIsDisplayed()

        // Selecting Account Hero Card updates right detail pane while keeping category list visible
        composeRule.waitUntilText(BguFixtures.DEFAULT_USERNAME, substring = true).performClick()
        composeRule.waitUntilText("Credentials", ignoreCase = true).assertIsDisplayed()
        composeRule.waitUntilNodeExists(hasText("Appearance") and hasClickAction()).assertIsDisplayed()
    }
}
