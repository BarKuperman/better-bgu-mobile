package com.betterbgu.app.core.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundSyncScheduleRulesTest {

    @Test
    fun quietHoursMatchesMidnightThroughFiveFiftyNine() {
        assertFalse(BackgroundSyncScheduleRules.isWithinQuietHours(23))
        assertTrue(BackgroundSyncScheduleRules.isWithinQuietHours(0))
        assertTrue(BackgroundSyncScheduleRules.isWithinQuietHours(3))
        assertTrue(BackgroundSyncScheduleRules.isWithinQuietHours(5))
        assertFalse(BackgroundSyncScheduleRules.isWithinQuietHours(6))
        assertFalse(BackgroundSyncScheduleRules.isWithinQuietHours(12))
    }

    @Test
    fun clampsCustomIntervalsToValidRange() {
        assertEquals(15L, BackgroundSyncScheduleRules.clampIntervalMinutes(1L))
        assertEquals(15L, BackgroundSyncScheduleRules.clampIntervalMinutes(15L))
        assertEquals(95L, BackgroundSyncScheduleRules.clampIntervalMinutes(95L))
        assertEquals(10_080L, BackgroundSyncScheduleRules.clampIntervalMinutes(50_000L))
    }

    @Test
    fun formatsIntervalLabelsCleanly() {
        assertEquals("15 min", BackgroundSyncScheduleRules.formatIntervalLabel(15L))
        assertEquals("45 min", BackgroundSyncScheduleRules.formatIntervalLabel(45L))
        assertEquals("1h", BackgroundSyncScheduleRules.formatIntervalLabel(60L))
        assertEquals("1h 30m", BackgroundSyncScheduleRules.formatIntervalLabel(90L))
        assertEquals("1 day", BackgroundSyncScheduleRules.formatIntervalLabel(1440L))
        assertEquals("2 days 3h", BackgroundSyncScheduleRules.formatIntervalLabel(2 * 1440L + 180L))
    }
}
