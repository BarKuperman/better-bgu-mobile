package com.betterbgu.app.core.notifications

/**
 * Pure JVM rules for custom background check intervals and Quiet Hours (Mute at Night 00:00–06:00).
 */
object BackgroundSyncScheduleRules {
    const val MIN_INTERVAL_MINUTES: Long = 15L
    const val MAX_INTERVAL_MINUTES: Long = 7L * 24L * 60L // 7 days
    const val QUIET_HOURS_START: Int = 0
    const val QUIET_HOURS_END: Int = 6

    fun clampIntervalMinutes(minutes: Long): Long {
        return minutes.coerceIn(MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES)
    }

    /**
     * Returns true when [hourOfDay] (0..23 local time) falls inside [startHour, endHour).
     * Default quiet hours are 00:00 through 05:59 (resumes at 06:00).
     */
    fun isWithinQuietHours(
        hourOfDay: Int,
        startHour: Int = QUIET_HOURS_START,
        endHour: Int = QUIET_HOURS_END,
    ): Boolean {
        val h = hourOfDay.coerceIn(0, 23)
        return if (startHour <= endHour) {
            h in startHour until endHour
        } else {
            h >= startHour || h < endHour
        }
    }

    fun formatIntervalLabel(minutes: Long): String {
        val clamped = clampIntervalMinutes(minutes)
        if (clamped < 60L) return "$clamped min"
        val days = clamped / (24L * 60L)
        val remAfterDays = clamped % (24L * 60L)
        val hours = remAfterDays / 60L
        val mins = remAfterDays % 60L
        return buildString {
            if (days > 0L) append(if (days == 1L) "1 day" else "$days days")
            if (hours > 0L) {
                if (isNotEmpty()) append(' ')
                append("${hours}h")
            }
            if (mins > 0L) {
                if (isNotEmpty()) append(' ')
                append("${mins}m")
            }
        }
    }
}
