package com.betterbgu.app.feature.courses

import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinueWatchingVisibilityRulesTest {

    private fun item(
        id: Long,
        positionMs: Long = 1_200_000L,
        durationMs: Long = 3_600_000L,
        updatedAt: Long = 1_000L,
    ) = ContinueWatchingItem(
        lectureId = id,
        courseId = 10L,
        lectureTitle = "Lecture $id",
        courseName = "Course",
        thumbnailUrl = null,
        durationText = "60:00",
        isDualStream = false,
        viewUrl = "",
        positionMs = positionMs,
        durationMs = durationMs,
        updatedAt = updatedAt,
    )

    @Test
    fun hiddenWhenDisabledInSettings() {
        val visible = ContinueWatchingVisibilityRules.visibleLectures(
            lectures = listOf(item(1L, updatedAt = 5_000L)),
            showContinueWatching = false,
            dismissedAtMs = 0L,
        )
        assertTrue(visible.isEmpty())
    }

    @Test
    fun hiddenAfterDismissUntilWatchedAgain() {
        val initial = item(1L, updatedAt = 1_000L)
        val dismissedAt = ContinueWatchingVisibilityRules.dismissTimestamp(nowMs = 2_000L, latestUpdatedAtMs = initial.updatedAt)

        // Immediately hidden after dismiss.
        assertTrue(
            ContinueWatchingVisibilityRules.visibleLectures(
                lectures = listOf(initial),
                showContinueWatching = true,
                dismissedAtMs = dismissedAt,
            ).isEmpty(),
        )

        // Re-watching the SAME video produces a newer updatedAt and brings it back.
        val rewatchedSame = initial.copy(positionMs = 1_500_000L, updatedAt = 3_000L)
        val returned = ContinueWatchingVisibilityRules.visibleLectures(
            lectures = listOf(rewatchedSame),
            showContinueWatching = true,
            dismissedAtMs = dismissedAt,
        )
        assertEquals(listOf(rewatchedSame), returned)
    }

    @Test
    fun dismissHandlesClockSkewWhereUpdatedAtExceedsNow() {
        val skewed = item(1L, updatedAt = 9_000L)
        val dismissedAt = ContinueWatchingVisibilityRules.dismissTimestamp(nowMs = 5_000L, latestUpdatedAtMs = skewed.updatedAt)
        assertEquals(9_000L, dismissedAt)
        assertTrue(
            ContinueWatchingVisibilityRules.visibleLectures(
                lectures = listOf(skewed),
                showContinueWatching = true,
                dismissedAtMs = dismissedAt,
            ).isEmpty(),
        )
    }

    @Test
    fun excludesCompletedOrNearlyFinishedVideos() {
        val finishedAtEnd = item(1L, positionMs = 3_600_000L, durationMs = 3_600_000L, updatedAt = 5_000L)
        val autoWatched = item(2L, positionMs = 3_300_000L, durationMs = 3_600_000L, updatedAt = 4_000L) // >90%
        val olderDismissed = item(3L, positionMs = 600_000L, durationMs = 3_600_000L, updatedAt = 1_000L)

        // Finishing a newer video does not resurface an older dismissed video.
        assertTrue(
            ContinueWatchingVisibilityRules.visibleLectures(
                lectures = listOf(finishedAtEnd, autoWatched, olderDismissed),
                showContinueWatching = true,
                dismissedAtMs = 2_000L,
            ).isEmpty(),
        )

        // When not dismissed, only the unfinished video appears.
        val visible = ContinueWatchingVisibilityRules.visibleLectures(
            lectures = listOf(finishedAtEnd, autoWatched, olderDismissed),
            showContinueWatching = true,
            dismissedAtMs = 0L,
        )
        assertEquals(listOf(olderDismissed), visible)
    }

    @Test
    fun legacyPinnedNotificationScopeMapsToStarred() {
        assertEquals(AnnouncementNotificationScope.STARRED, AnnouncementNotificationScope.fromStoredName("PINNED"))
        assertEquals(AnnouncementNotificationScope.STARRED, AnnouncementNotificationScope.fromStoredName("STARRED"))
        assertEquals(AnnouncementNotificationScope.IN_PROGRESS, AnnouncementNotificationScope.fromStoredName("IN_PROGRESS"))
        assertEquals(AnnouncementNotificationScope.STARRED, AnnouncementNotificationScope.fromStoredName(null))
        assertEquals(AnnouncementNotificationScope.STARRED, AnnouncementNotificationScope.fromStoredName("UNKNOWN"))
    }
}
