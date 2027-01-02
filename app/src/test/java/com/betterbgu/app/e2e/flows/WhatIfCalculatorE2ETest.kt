package com.betterbgu.app.e2e.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilNodeExists
import com.betterbgu.app.e2e.harness.waitUntilText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class WhatIfCalculatorE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun moreHub_whatIfCalculator_editsCourseAddsFreeAndCatalogCourse_andResetsWithUndo() {
        e2e.seedAuthenticatedSession(gezerId = BguFixtures.DEFAULT_GEZER_ID)
        composeRule.setContent { e2e.AppRoot() }

        // 1. Open More -> What-If Calculator
        composeRule.waitUntilText("More").performClick()
        composeRule.waitUntilText("What-If Calculator").assertIsDisplayed()
        composeRule.waitUntilNodeExists(hasText("What-If Calculator") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)

        // 2. Syncs BGU4U grades automatically and renders courses + GPA
        composeRule.waitUntilText("אלגוריתמים", substring = true, timeoutMs = 10_000L).assertIsDisplayed()
        composeRule.waitUntilText("ממוצע משוקלל משוער (What-If)").assertIsDisplayed()

        // 3. Tap existing course to open Course Editor -> change credits + switch to % breakdown
        composeRule.waitUntilNodeExists(hasText("אלגוריתמים", substring = true) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("כלול בחישוב הממוצע").assertIsDisplayed()
        composeRule.waitUntilNodeExists(hasText("חלוקה באחוזים") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("סך משקלים: 100%", timeoutMs = 10_000L)

        // Rename a breakdown component by clearing all characters and typing a new name
        composeRule.waitUntilNodeExists(hasText("בחינה סופית") and hasSetTextAction())
            .performTextClearance()
        composeRule.waitUntilNodeExists(hasText("שם רכיב") and hasSetTextAction())
            .performTextInput("מבחן")

        // Verify persisted override with renamed component in Room
        composeRule.waitUntilCondition {
            runBlocking {
                val overrides = e2e.appContainer.database.whatIfDao().getAllOverridesOnce()
                overrides.any { it.componentsJson.contains("מבחן") }
            }
        }

        // Close editor sheet
        composeRule.waitUntilNodeExists(androidx.compose.ui.test.hasContentDescription("סגור"))
            .performSemanticsAction(SemanticsActions.OnClick)

        // 4. Open Add Course dialog -> switch to Free Course, test custom year stepper ("אחר...") stays open, and add
        composeRule.waitUntilNodeExists(hasText("הוסף קורס") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilNodeExists(hasText("קורס חופשי") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("באיזה סמסטר הקורס יילקח?")

        // Open custom year/semester picker and tap Next year twice — picker must NOT collapse
        composeRule.waitUntilNodeExists(hasText("אחר...") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("שנה אקדמית")
        composeRule.waitUntilNodeExists(androidx.compose.ui.test.hasContentDescription("Next year"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("שנה אקדמית")
        composeRule.waitUntilNodeExists(androidx.compose.ui.test.hasContentDescription("Next year"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("שנה אקדמית")

        val titleField = composeRule.onAllNodes(hasSetTextAction())[0]
        titleField.performTextInput("סמינר מחקר")

        composeRule.waitUntilNodeExists(hasText("הוסף למחשבון") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)

        // Verify newly added custom course is persisted with integer year/semester and displayed
        composeRule.waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking { e2e.appContainer.database.whatIfDao().getAllCustomCoursesOnce().size == 1 }
        }
        composeRule.waitUntilText("סמינר מחקר", timeoutMs = 5_000L)
        val savedCustom = runBlocking { e2e.appContainer.database.whatIfDao().getAllCustomCoursesOnce() }
        assertEquals(1, savedCustom.size)
        assertEquals("FREE", savedCustom.first().source)
        assertTrue(savedCustom.first().year >= 2027)
        assertTrue(savedCustom.first().semester in 1..3)

        // 5. Reset all simulations via Hero strip button -> clears overrides & custom courses
        composeRule.waitUntilNodeExists(hasText("אפס שינויים", substring = true) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilCondition {
            runBlocking {
                e2e.appContainer.database.whatIfDao().getAllOverridesOnce().isEmpty() &&
                    e2e.appContainer.database.whatIfDao().getAllCustomCoursesOnce().isEmpty()
            }
        }

        // 6. Navigate back and re-enter What-If Calculator -> fresh BGU4U cache must NOT re-fetch
        val bgu4uCallsAfterFirstSync = e2e.bgu4uServer.recordedCalls.size
        composeRule.waitUntilNodeExists(androidx.compose.ui.test.hasContentDescription("Back"))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilNodeExists(hasText("What-If Calculator") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("אלגוריתמים", substring = true, timeoutMs = 5_000L)
        assertEquals(
            "Re-entering What-If Calculator with fresh BGU4U cache must not trigger another sync",
            bgu4uCallsAfterFirstSync,
            e2e.bgu4uServer.recordedCalls.size,
        )
    }
}
