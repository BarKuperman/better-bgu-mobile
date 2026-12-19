package com.betterbgu.app.feature.courses

import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.repository.WatchProgressRules

/**
 * Pure-JVM visibility rules for the Courses screen Continue Watching banner.
 */
object ContinueWatchingVisibilityRules {

    /**
     * Filters and decides whether the Continue Watching banner should be shown.
     *
     * Rules:
     * - Returns empty when [showContinueWatching] is disabled in Settings.
     * - Excludes completed/finished lectures (defense in depth alongside the DAO filter).
     * - Stays hidden after dismissal until the user watches any unfinished lecture again
     *   (`latest.updatedAt > dismissedAtMs`, including re-watching the same lecture).
     */
    fun visibleLectures(
        lectures: List<ContinueWatchingItem>,
        showContinueWatching: Boolean,
        dismissedAtMs: Long,
    ): List<ContinueWatchingItem> {
        if (!showContinueWatching) return emptyList()
        val unfinished = lectures
            .filterNot { isFinished(it) }
            .sortedByDescending { it.updatedAt }
        val latest = unfinished.firstOrNull() ?: return emptyList()
        if (latest.updatedAt <= dismissedAtMs) return emptyList()
        return unfinished
    }

    /**
     * Computes the dismissal watermark so dismissing immediately hides [latestUpdatedAtMs]
     * even under minor clock skew.
     */
    fun dismissTimestamp(nowMs: Long, latestUpdatedAtMs: Long): Long =
        maxOf(nowMs, latestUpdatedAtMs)

    fun isFinished(item: ContinueWatchingItem): Boolean {
        if (item.durationMs > 0L && item.positionMs >= item.durationMs) return true
        return WatchProgressRules.shouldAutoMarkWatched(item.positionMs, item.durationMs)
    }
}
