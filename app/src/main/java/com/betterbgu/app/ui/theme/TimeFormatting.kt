package com.betterbgu.app.ui.theme

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun formatLastUpdated(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (epochMs <= 0L) return "Never updated"
    val diffMs = (nowMs - epochMs).coerceAtLeast(0L)
    if (diffMs < 60_000L) return "Just now"
    val mins = diffMs / 60_000L
    if (mins < 60L) return "${mins}m ago"

    val targetCal = Calendar.getInstance().apply { timeInMillis = epochMs }
    val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }
    val timeFmt = SimpleDateFormat("HH:mm", Locale.US)

    val sameYear = targetCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR)
    val dayDiff = nowCal.get(Calendar.DAY_OF_YEAR) - targetCal.get(Calendar.DAY_OF_YEAR)

    return when {
        sameYear && dayDiff == 0 -> "Today, ${timeFmt.format(Date(epochMs))}"
        sameYear && dayDiff == 1 -> "Yesterday, ${timeFmt.format(Date(epochMs))}"
        else -> SimpleDateFormat("d MMM, HH:mm", Locale.US).format(Date(epochMs))
    }
}
