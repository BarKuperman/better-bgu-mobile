package com.betterbgu.app.feature.announcements

import com.betterbgu.app.ui.theme.formatLastUpdated

data class CardAuthorTimestamp(
    val author: String,
    val timestamp: String,
) {
    val isBlank: Boolean get() = author.isBlank() && timestamp.isBlank()
}

object AnnouncementCardRules {
    fun resolveFooterMeta(
        authorName: String,
        createdText: String,
        latestReplyMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): CardAuthorTimestamp {
        val author = authorName.trim()
        val timestamp = if (latestReplyMs > 0L) {
            "Latest reply · ${formatLastUpdated(latestReplyMs, nowMs)}"
        } else {
            createdText.trim()
        }
        return CardAuthorTimestamp(author = author, timestamp = timestamp)
    }
}
