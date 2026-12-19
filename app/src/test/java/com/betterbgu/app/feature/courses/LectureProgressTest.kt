package com.betterbgu.app.feature.courses

import org.junit.Assert.assertEquals
import org.junit.Test

class LectureProgressTest {
    @Test
    fun unknownDurationDoesNotShowInventedTimeOrProgress() {
        assertEquals(LectureProgress(null, "Resume"), LectureProgress.from(40_000, 0))
        assertEquals(LectureProgress(null, "Resume"), LectureProgress.from(40_000, -1))
    }

    @Test
    fun remainingTimeRoundsUpAndOmitsZeroUnits() {
        assertEquals(LectureProgress(0.5f, "28 min left"), LectureProgress.from(1_680_000, 3_360_000))
        assertEquals("1 min left", LectureProgress.from(29_999, 30_000).label)
        assertEquals("1h left", LectureProgress.from(1_000, 3_601_000).label)
        assertEquals("1h 1m left", LectureProgress.from(1_000, 3_601_001).label)
    }

    @Test
    fun stalePositionsStayWithinTheProgressRange() {
        assertEquals(LectureProgress(0f, "2 min left"), LectureProgress.from(-1, 120_000))
        assertEquals(LectureProgress(1f, "Resume"), LectureProgress.from(130_000, 120_000))
    }
}
