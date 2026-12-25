package com.betterbgu.app.feature.announcements

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnouncementCardRulesTest {

    @Test
    fun withoutRepliesKeepsAuthorAndCreatedTextSeparate() {
        val meta = AnnouncementCardRules.resolveFooterMeta(
            authorName = "  פרופ' יוסי כהן  ",
            createdText = "25-12-2026 14:30",
            latestReplyMs = 0L,
            nowMs = 1_766_670_000_000L,
        )

        assertEquals("פרופ' יוסי כהן", meta.author)
        assertEquals("25-12-2026 14:30", meta.timestamp)
        assertFalse(meta.isBlank)
    }

    @Test
    fun withRepliesKeepsAuthorInAuthorSlotAndLabelsReplyTimeInTimestampSlot() {
        val nowMs = 1_766_670_000_000L
        val replyMs = nowMs - 15 * 60_000L

        val hebrewMeta = AnnouncementCardRules.resolveFooterMeta(
            authorName = "דנה כהן",
            createdText = "20-12-2026 09:00",
            latestReplyMs = replyMs,
            nowMs = nowMs,
        )
        assertEquals("דנה כהן", hebrewMeta.author)
        assertEquals("Latest reply · 15m ago", hebrewMeta.timestamp)

        val englishMeta = AnnouncementCardRules.resolveFooterMeta(
            authorName = "John Doe",
            createdText = "20-12-2026 09:00",
            latestReplyMs = replyMs,
            nowMs = nowMs,
        )
        assertEquals("John Doe", englishMeta.author)
        assertEquals("Latest reply · 15m ago", englishMeta.timestamp)
    }

    @Test
    fun handlesBlankAuthorOrTimestampCleanly() {
        val onlyTimestamp = AnnouncementCardRules.resolveFooterMeta(
            authorName = "   ",
            createdText = "25-12-2026 14:30",
            latestReplyMs = 0L,
        )
        assertEquals("", onlyTimestamp.author)
        assertEquals("25-12-2026 14:30", onlyTimestamp.timestamp)
        assertFalse(onlyTimestamp.isBlank)

        val onlyAuthor = AnnouncementCardRules.resolveFooterMeta(
            authorName = "דנה כהן",
            createdText = "",
            latestReplyMs = 0L,
        )
        assertEquals("דנה כהן", onlyAuthor.author)
        assertEquals("", onlyAuthor.timestamp)
        assertFalse(onlyAuthor.isBlank)

        val bothBlank = AnnouncementCardRules.resolveFooterMeta(
            authorName = " ",
            createdText = " ",
            latestReplyMs = 0L,
        )
        assertTrue(bothBlank.isBlank)
    }
}
