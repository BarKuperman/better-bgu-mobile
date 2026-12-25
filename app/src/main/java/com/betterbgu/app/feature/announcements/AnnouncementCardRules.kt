package com.betterbgu.app.feature.announcements

import com.betterbgu.app.core.network.MoodleAnnouncementParsers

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
    ): CardAuthorTimestamp {
        val author = authorName.trim()
        val timestamp = if (latestReplyMs > 0L) {
            val formatted = MoodleAnnouncementParsers.formatEpochMs(latestReplyMs)
            if (formatted.isNotBlank()) "Latest reply · $formatted" else createdText.trim()
        } else {
            createdText.trim()
        }
        return CardAuthorTimestamp(author = author, timestamp = timestamp)
    }
}
