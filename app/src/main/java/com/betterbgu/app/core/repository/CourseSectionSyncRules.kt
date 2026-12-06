package com.betterbgu.app.core.repository

/**
 * Pure JVM staleness rules for auto-refreshing course sections on open.
 */
object CourseSectionSyncRules {
    const val STALE_THRESHOLD_MS: Long = 5L * 60L * 1000L

    fun syncKey(courseId: Long, sectionKey: String): String = "$courseId:$sectionKey"

    fun isStale(
        lastSyncedAtMs: Long,
        nowMs: Long,
        thresholdMs: Long = STALE_THRESHOLD_MS,
    ): Boolean {
        if (lastSyncedAtMs <= 0L) return true
        return (nowMs - lastSyncedAtMs) > thresholdMs
    }
}
