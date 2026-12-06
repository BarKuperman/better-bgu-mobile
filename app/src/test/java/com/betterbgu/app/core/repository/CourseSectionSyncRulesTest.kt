package com.betterbgu.app.core.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseSectionSyncRulesTest {

    private val nowMs = 1_765_000_000_000L
    private val minMs = 60L * 1000L

    @Test
    fun neverSyncedIsAlwaysStale() {
        assertTrue(CourseSectionSyncRules.isStale(0L, nowMs))
    }

    @Test
    fun withinFiveMinutesIsFreshAndBeyondFiveMinutesIsStale() {
        assertFalse(CourseSectionSyncRules.isStale(nowMs - (2 * minMs), nowMs))
        assertFalse(CourseSectionSyncRules.isStale(nowMs - (5 * minMs), nowMs))
        assertTrue(CourseSectionSyncRules.isStale(nowMs - (5 * minMs) - 1L, nowMs))
    }
}
