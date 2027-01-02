package com.betterbgu.app.e2e.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.core.bgu4u.DistributionKind
import com.betterbgu.app.core.network.bgu4u.Bgu4uDistributionTerm
import com.betterbgu.app.e2e.fixtures.BguFixtures
import com.betterbgu.app.e2e.harness.E2EAppRule
import com.betterbgu.app.e2e.harness.waitUntilCondition
import com.betterbgu.app.e2e.harness.waitUntilContentDescription
import com.betterbgu.app.e2e.harness.waitUntilNodeExists
import com.betterbgu.app.e2e.harness.waitUntilText
import com.betterbgu.app.ui.theme.AppWidthClass
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class Bgu4uGradesAndDistributionsE2ETest {

    @get:Rule(order = 0)
    val e2e = E2EAppRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun moreHub_bgu4uGrades_distributionRefresh_andLazyMultiYearComparison() {
        e2e.seedAuthenticatedSession(gezerId = BguFixtures.DEFAULT_GEZER_ID)
        composeRule.setContent { e2e.AppRoot() }

        // 1. Open More root tab -> verify separated academic tools + Settings
        composeRule.waitUntilText("More").performClick()
        composeRule.waitUntilText("Exams").assertIsDisplayed()
        composeRule.waitUntilText("Grades").assertIsDisplayed()
        composeRule.waitUntilText("Historical Distributions").assertIsDisplayed()
        composeRule.waitUntilText("Settings").assertIsDisplayed()

        // 2. Open Grades (BGU4U) -> syncs transcript + renders GPA & courses
        composeRule.waitUntilNodeExists(hasText("Grades") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("90.25", substring = true, timeoutMs = 10_000L).assertIsDisplayed()
        composeRule.waitUntilText("אלגוריתמים", substring = true).assertIsDisplayed()

        val distCallsBeforeOpen = e2e.bgu4uServer.recordedCalls.count {
            it.path.startsWith("/reports/rwservlet") && it.body.contains("report=SCRR016w")
        }
        assertEquals("No distribution PDFs should be fetched before opening a distribution", 0, distCallsBeforeOpen)

        // 3. Open GradeDistributionSheet -> shows histogram, Updated caption, and stays lazy on Multi-Year
        val distButtons = composeRule.onAllNodesWithText("התפלגות")
        composeRule.waitUntilCondition { distButtons.fetchSemanticsNodes().isNotEmpty() }
        distButtons[0].performClick()

        composeRule.waitUntilText("התפלגות לפי טווח ציונים", timeoutMs = 10_000L).assertIsDisplayed()
        composeRule.waitUntilText("עודכן", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("השוואה רב-שנתית").assertIsDisplayed()

        val distCallsWhileCollapsed = e2e.bgu4uServer.recordedCalls.count {
            it.path.startsWith("/reports/rwservlet") && it.body.contains("report=SCRR016w")
        }
        assertEquals("Only the single active semester distribution should be fetched while collapsed", 1, distCallsWhileCollapsed)

        // 4. Tap manual Refresh button -> triggers fresh SCRR016w fetch
        composeRule.waitUntilContentDescription("רענן התפלגות").performClick()
        composeRule.waitUntilCondition(timeoutMs = 10_000L) {
            e2e.bgu4uServer.recordedCalls.count {
                it.path.startsWith("/reports/rwservlet") && it.body.contains("report=SCRR016w")
            } >= 2
        }

        // 5. Expand lazy Multi-Year Comparison -> sequentially loads historical terms & renders KPI strip
        composeRule.waitUntilText("השווה שנים").performClick()
        composeRule.waitUntilText("ממוצע מצטבר", timeoutMs = 10_000L).assertIsDisplayed()
        composeRule.waitUntilText("הסתר").assertIsDisplayed()

        // Strict cookie isolation: never leak Moodle or Gezer cookies to BGU4U
        assertTrue(
            "MoodleSession and PHPSESSID cookies must NEVER be sent to BGU4U",
            e2e.bgu4uServer.recordedCalls.none {
                it.cookieHeader?.contains("MoodleSession") == true ||
                    it.cookieHeader?.contains("PHPSESSID") == true
            },
        )
    }

    @Test
    fun gezerExams_displaysBgu4uFallbackGradeWithBadge_andOpensDistribution() {
        e2e.seedAuthenticatedSession(gezerId = BguFixtures.DEFAULT_GEZER_ID)
        runBlocking {
            e2e.appContainer.gezerRepository.syncExams(includeHistory = true).getOrThrow()
            e2e.appContainer.bgu4uRepository.syncTranscriptAndGrades().getOrThrow()
        }
        composeRule.setContent { e2e.AppRoot() }

        // Open More -> Exams -> Gezer tab
        composeRule.waitUntilText("More").performClick()
        composeRule.waitUntilNodeExists(hasText("Exams") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("Gezer").performClick()

        // Operating Systems (20212081) has NO grade on Gezer, but BGU4U has 86 -> must display with "מ-BGU4U"
        composeRule.waitUntilText("מערכות הפעלה", substring = true, timeoutMs = 10_000L).assertIsDisplayed()
        composeRule.waitUntilText("86", substring = true).assertIsDisplayed()
        composeRule.waitUntilText("מ-BGU4U").assertIsDisplayed()

        // Tap "התפלגות" button directly on a Gezer card -> opens GradeDistributionSheet in-place
        val distButtons = composeRule.onAllNodesWithText("התפלגות")
        composeRule.waitUntilCondition { distButtons.fetchSemanticsNodes().isNotEmpty() }
        distButtons[0].performClick()
        composeRule.waitUntilText("התפלגות לפי טווח ציונים", timeoutMs = 10_000L).assertIsDisplayed()
    }

    @Test
    fun historicalSearch_searchesBundledCatalog_andRespectsSettingsCampusSwitch() {
        e2e.seedAuthenticatedSession(gezerId = BguFixtures.DEFAULT_GEZER_ID)
        composeRule.setContent { e2e.AppRoot() }

        // 1. Open More -> Historical Distributions (defaults to Beer-Sheva)
        composeRule.waitUntilText("More").performClick()
        composeRule.waitUntilText("Grade histograms · Beer-Sheva").assertIsDisplayed()
        composeRule.waitUntilNodeExists(hasText("Historical Distributions") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)

        // Search bundled 2015-2027 Beer-Sheva catalog by migrated CS course code (232.1.3051)
        val searchField = composeRule.waitUntilNodeExists(hasSetTextAction(), timeoutMs = 10_000L)
        searchField.performTextInput("232.1.3051")
        composeRule.waitUntilText("232.1.3051", substring = true, timeoutMs = 10_000L).assertIsDisplayed()

        // Navigate back to More -> Settings -> Account & Security -> switch BGU Campus to Eilat
        composeRule.waitUntilContentDescription("Back").performClick()
        composeRule.waitUntilText("Settings").performClick()
        composeRule.waitUntilNodeExists(
            hasText(BguFixtures.DEFAULT_USERNAME, substring = true) and hasClickAction(),
        ).performSemanticsAction(SemanticsActions.OnClick)

        composeRule.waitUntilNodeExists(hasText("Eilat") and hasClickAction())
            .performScrollTo()
            .performClick()

        composeRule.waitUntilCondition {
            runBlocking { e2e.settingsRepository.currentSettings().bguCampusOverride == BguCampus.EILAT }
        }

        // Navigate back to More -> subtitle updates to Eilat
        composeRule.waitUntilContentDescription("Back").performClick()
        composeRule.waitUntilContentDescription("Back").performClick()
        composeRule.waitUntilText("Grade histograms · Eilat", timeoutMs = 10_000L).assertIsDisplayed()

        // Catalog CDN requests must NEVER carry Moodle/Gezer/BGU4U cookies
        assertTrue(
            "Catalog CDN client must be strictly cookie-free",
            e2e.bgu4uServer.recordedCalls
                .filter { it.path.startsWith("/catalog/") }
                .none { !it.cookieHeader.isNullOrBlank() },
        )
    }

    @Test
    fun bgu4uSync_autoInvalidatesCachedDistributionOnlyWhenCourseGradeChanges() = runBlocking {
        e2e.seedAuthenticatedSession(gezerId = BguFixtures.DEFAULT_GEZER_ID)
        val repo = e2e.appContainer.bgu4uRepository

        // Initial sync + fetch & cache distributions for both 202.1.2041 (2027-1) and 202.1.1011 (2026-2)
        repo.syncTranscriptAndGrades().getOrThrow()
        repo.fetchRegistrarDistribution("202.1.2041", 2027, 1, Bgu4uDistributionTerm.ALL).getOrThrow()
        repo.fetchRegistrarDistribution("202.1.1011", 2026, 2, Bgu4uDistributionTerm.ALL).getOrThrow()

        val algoKey = Bgu4uRules.buildDistributionCacheKey("202.1.2041", 2027, 1, DistributionKind.FINAL_ALL)
        val introKey = Bgu4uRules.buildDistributionCacheKey("202.1.1011", 2026, 2, DistributionKind.FINAL_ALL)
        assertNotNull(e2e.database.bgu4uDao().getDistribution(algoKey))
        assertNotNull(e2e.database.bgu4uDao().getDistribution(introKey))

        // Appeal changes Algorithms grade from 94 -> 97; Intro to CS stays 90
        e2e.bgu4uServer.algorithmsGrade = 97
        repo.syncTranscriptAndGrades().getOrThrow()

        // Algorithms cached distribution MUST be invalidated; unchanged Intro to CS MUST stay cached
        assertNull(
            "Changed course distribution must be invalidated on grade update",
            e2e.database.bgu4uDao().getDistribution(algoKey),
        )
        assertNotNull(
            "Unchanged course distribution must stay cached",
            e2e.database.bgu4uDao().getDistribution(introKey),
        )
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tabletGradeDistribution_rendersTwoPaneWorkspace_withLazySidePaneAndBandBreakdown() {
        e2e.seedAuthenticatedSession(gezerId = BguFixtures.DEFAULT_GEZER_ID)
        composeRule.setContent {
            e2e.AppRoot(
                widthClass = AppWidthClass.EXPANDED,
                widthDp = 1280,
                heightDp = 800,
            )
        }

        // Open More -> Grades on Expanded tablet
        composeRule.waitUntilText("More").performClick()
        composeRule.waitUntilNodeExists(hasText("Grades") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntilText("אלגוריתמים", substring = true, timeoutMs = 10_000L).assertIsDisplayed()

        // Open GradeDistributionSheet
        val distButtons = composeRule.onAllNodesWithText("התפלגות")
        composeRule.waitUntilCondition { distButtons.fetchSemanticsNodes().isNotEmpty() }
        distButtons[0].performClick()

        // Both Primary Pane (histogram + band breakdown) and Secondary Pane (lazy multi-year CTA) render simultaneously
        composeRule.waitUntilText("התפלגות לפי טווח ציונים", timeoutMs = 10_000L).assertIsDisplayed()
        composeRule.waitUntilText("חלוקה לפי קבוצות ציונים").assertIsDisplayed()
        composeRule.waitUntilText("השוואה רב-שנתית").assertIsDisplayed()
        composeRule.waitUntilText("השווה שנים").assertIsDisplayed()
        composeRule.waitUntilText("PDF רשמי").assertIsDisplayed()

        // Strict lazy-fetch invariant: still only 1 SCRR016w call before tapping "השווה שנים"
        val distCallsWhileLazy = e2e.bgu4uServer.recordedCalls.count {
            it.path.startsWith("/reports/rwservlet") && it.body.contains("report=SCRR016w")
        }
        assertEquals("Tablet side-pane must remain strictly lazy before user taps compare", 1, distCallsWhileLazy)

        // Expand Multi-Year Comparison side-by-side -> KPIs appear while histogram stays visible
        composeRule.waitUntilText("השווה שנים").performClick()
        composeRule.waitUntilText("ממוצע מצטבר", timeoutMs = 10_000L).assertIsDisplayed()
        composeRule.waitUntilText("התפלגות לפי טווח ציונים").assertIsDisplayed()
        composeRule.waitUntilText("הסתר").assertIsDisplayed()
    }
}
