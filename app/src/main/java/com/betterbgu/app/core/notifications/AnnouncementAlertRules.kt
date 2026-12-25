package com.betterbgu.app.core.notifications

import com.betterbgu.app.core.database.AnnouncementEntity

object AnnouncementAlertRules {
    fun text(item: AnnouncementEntity): String {
        if (!item.replyAlert) return listOf(item.subject, item.bodyPreview).filter { it.isNotBlank() }.joinToString("\n")
        val count = (item.replyCount - item.readReplyCount).coerceAtLeast(1)
        val label = if (count == 1) "1 new reply" else "$count new replies"
        return "$label · ${item.subject}"
    }
}
