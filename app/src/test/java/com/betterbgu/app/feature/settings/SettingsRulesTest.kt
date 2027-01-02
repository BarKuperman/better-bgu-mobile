package com.betterbgu.app.feature.settings

import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.settings.AcademicYearFormat
import com.betterbgu.app.core.settings.AppAccentColor
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.core.settings.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRulesTest {

    @Test
    fun `supportsTwoPane enables on Expanded widths and enforces minimum pane width`() {
        assertFalse(SettingsRules.supportsTwoPane(390))
        assertFalse(SettingsRules.supportsTwoPane(600))
        assertFalse(SettingsRules.supportsTwoPane(839))
        assertTrue(SettingsRules.supportsTwoPane(840))
        assertTrue(SettingsRules.supportsTwoPane(1200))
    }

    @Test
    fun `masterPaneWidthDp stays within 320-360dp while leaving at least 320dp for detail`() {
        val at840 = SettingsRules.masterPaneWidthDp(840)
        assertTrue("Expected 320..360 at 840dp, got $at840", at840 in 320..360)
        assertTrue(840 - at840 - 1 >= 320)

        val at1280 = SettingsRules.masterPaneWidthDp(1280)
        assertEquals(360, at1280)
    }

    @Test
    fun `resolveBackAction returns to hub only on single-pane detail view`() {
        assertEquals(
            SettingsBackAction.RETURN_TO_HUB,
            SettingsRules.resolveBackAction(useTwoPane = false, isViewingPhoneDetail = true),
        )
        assertEquals(
            SettingsBackAction.EXIT_SETTINGS,
            SettingsRules.resolveBackAction(useTwoPane = false, isViewingPhoneDetail = false),
        )
        assertEquals(
            SettingsBackAction.EXIT_SETTINGS,
            SettingsRules.resolveBackAction(useTwoPane = true, isViewingPhoneDetail = true),
        )
    }

    @Test
    fun `deriveMonogram handles dotted usernames, plain usernames, and blanks`() {
        assertEquals("BK", SettingsRules.deriveMonogram("bar.kuperman"))
        assertEquals("KU", SettingsRules.deriveMonogram("kuperman"))
        assertEquals("A", SettingsRules.deriveMonogram("a"))
        assertEquals("BG", SettingsRules.deriveMonogram(null))
        assertEquals("BG", SettingsRules.deriveMonogram("   "))
    }

    @Test
    fun `formatPlaybackSpeed strips trailing zero cleanly`() {
        assertEquals("1×", SettingsRules.formatPlaybackSpeed(1.0f))
        assertEquals("1.25×", SettingsRules.formatPlaybackSpeed(1.25f))
        assertEquals("1.5×", SettingsRules.formatPlaybackSpeed(1.5f))
        assertEquals("2×", SettingsRules.formatPlaybackSpeed(2.0f))
    }

    @Test
    fun `categorySummary produces accurate live summaries across all five categories`() {
        val settings = AppSettings(
            themeMode = ThemeMode.DARK,
            amoledDark = true,
            dynamicColor = false,
            accentColor = AppAccentColor.BGU_ORANGE,
            defaultCourseFilter = CourseClassification.FAVOURITES,
            defaultPlaybackSpeed = 1.5f,
            captionsDefault = true,
            wifiOnlyDownloads = true,
            announcementNotificationsEnabled = true,
            forumNotificationsEnabled = true,
            gradeNotificationsEnabled = false,
            assignmentRemindersEnabled = true,
            quietHoursEnabled = true,
        )

        assertEquals(
            "Dark · BGU Orange · AMOLED",
            SettingsRules.categorySummary(
                category = SettingsCategory.APPEARANCE,
                settings = settings,
                username = "kuperman",
                hasGezerId = true,
                totalOfflineBytes = 10L * 1024L * 1024L,
                totalCacheBytes = 2L * 1024L * 1024L,
                supportsDynamicColor = true,
            ),
        )
        assertEquals(
            "3 active · Quiet 00:00–06:00",
            SettingsRules.categorySummary(
                category = SettingsCategory.NOTIFICATIONS,
                settings = settings,
                username = "kuperman",
                hasGezerId = true,
                totalOfflineBytes = 0L,
                totalCacheBytes = 0L,
                supportsDynamicColor = true,
            ),
        )
        assertEquals(
            "Starred · 1.5× · Captions on · Names hidden",
            SettingsRules.categorySummary(
                category = SettingsCategory.STUDY,
                settings = settings,
                username = "kuperman",
                hasGezerId = true,
                totalOfflineBytes = 0L,
                totalCacheBytes = 0L,
                supportsDynamicColor = true,
            ),
        )
        assertEquals(
            "No offline downloads · Wi-Fi only · App updates",
            SettingsRules.categorySummary(
                category = SettingsCategory.STORAGE,
                settings = settings,
                username = "kuperman",
                hasGezerId = true,
                totalOfflineBytes = 0L,
                totalCacheBytes = 0L,
                supportsDynamicColor = true,
            ),
        )
        assertEquals(
            "kuperman · ID connected · Beer-Sheva",
            SettingsRules.categorySummary(
                category = SettingsCategory.ACCOUNT,
                settings = settings,
                username = "kuperman",
                hasGezerId = true,
                totalOfflineBytes = 0L,
                totalCacheBytes = 0L,
                supportsDynamicColor = true,
            ),
        )
    }

    @Test
    fun `computeStorageBarFractions handles empty and multi-segment data`() {
        val empty = SettingsRules.computeStorageBarFractions(0L, 0L, 0L)
        assertFalse(empty.hasAnyData)

        val breakdown = SettingsRules.computeStorageBarFractions(
            videoBytes = 60L,
            fileBytes = 30L,
            cacheBytes = 10L,
        )
        assertTrue(breakdown.hasAnyData)
        assertEquals(0.6f, breakdown.videoFraction, 0.001f)
        assertEquals(0.3f, breakdown.fileFraction, 0.001f)
        assertEquals(0.1f, breakdown.cacheFraction, 0.001f)
    }

    @Test
    fun `categorySummary includes 2025 in Appearance when Gregorian academic year format is selected`() {
        val gregorian = AppSettings(
            themeMode = ThemeMode.LIGHT,
            accentColor = AppAccentColor.BLUE,
            academicYearFormat = AcademicYearFormat.GREGORIAN,
        )
        assertEquals(
            "Light · Blue · 2025",
            SettingsRules.categorySummary(
                category = SettingsCategory.APPEARANCE,
                settings = gregorian,
                username = "kuperman",
                hasGezerId = false,
                totalOfflineBytes = 0L,
                totalCacheBytes = 0L,
                supportsDynamicColor = true,
            ),
        )
    }
}
