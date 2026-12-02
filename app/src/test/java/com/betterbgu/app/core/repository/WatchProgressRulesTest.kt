package com.betterbgu.app.core.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchProgressRulesTest {

    @Test
    fun `marks watched at or above 90 percent for any lecture`() {
        val duration = 8 * 60_000L // 8 min
        assertFalse(WatchProgressRules.shouldAutoMarkWatched((duration * 0.89).toLong(), duration))
        assertTrue(WatchProgressRules.shouldAutoMarkWatched((duration * 0.90).toLong(), duration))
    }

    @Test
    fun `marks watched when 5 minutes or less remain for lectures longer than 10 minutes`() {
        val oneHour = 60 * 60_000L
        assertFalse(WatchProgressRules.shouldAutoMarkWatched(53 * 60_000L, oneHour)) // 7 min left, 88.3%
        assertTrue(WatchProgressRules.shouldAutoMarkWatched(55 * 60_000L, oneHour)) // 5 min left

        val shortLecture = 9 * 60_000L // 9 min (< 10 min)
        assertFalse(WatchProgressRules.shouldAutoMarkWatched(4 * 60_000L, shortLecture)) // 5 min left, only 44%
    }
}
