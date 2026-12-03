package com.betterbgu.app.core.repository

import com.betterbgu.app.core.network.ParsedAnnouncement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnouncementDiffTest {

    private fun parsed(id: Long, subject: String, bodyHtml: String? = "<p>$subject</p>") = ParsedAnnouncement(
        discussionId = id,
        courseId = 68800L,
        forumId = 101L,
        forumCmId = 5001L,
        subject = subject,
        authorName = "Prof A",
        authorAvatarUrl = null,
        createdAtEpochMs = id * 1000L,
        modifiedAtEpochMs = id * 1000L,
        createdText = "01-12-2025 10:00",
        replyCount = 0,
        isPinned = false,
        isLocked = false,
        discussionUrl = "https://moodle.bgu.ac.il/moodle/mod/forum/discuss.php?d=$id",
        bodyHtml = bodyHtml,
        bodyPreview = subject,
        attachments = emptyList(),
    )

    @Test
    fun `initial sync seeds existing posts with hasNotified true to prevent notification flood`() {
        val result = AnnouncementDiffRules.merge(
            existing = emptyList(),
            fetched = listOf(parsed(1L, "Old 1"), parsed(2L, "Old 2")),
            courseName = "Data Comm",
            nowMs = 10_000L,
            isBackgroundSync = true,
        )

        assertEquals(2, result.mergedEntities.size)
        assertTrue("Initial seed must not spam notifications", result.newlyNotifiable.isEmpty())
        assertTrue(result.mergedEntities.all { it.hasNotified && it.isRead })
    }

    @Test
    fun `subsequent sync flags only newly arrived discussions and preserves local read state and cached body`() {
        val initial = AnnouncementDiffRules.merge(
            existing = emptyList(),
            fetched = listOf(parsed(1L, "Post 1", "<p>Cached body 1</p>")),
            courseName = "Data Comm",
            nowMs = 10_000L,
            isBackgroundSync = true,
        ).mergedEntities

        // Next sync has existing post 1 (with null body as from HTML fallback) + brand new post 2
        val second = AnnouncementDiffRules.merge(
            existing = initial,
            fetched = listOf(
                parsed(1L, "Post 1", bodyHtml = null),
                parsed(2L, "Brand New Exam Notice", "<p>Tomorrow at 9am</p>"),
            ),
            courseName = "Data Comm",
            nowMs = 20_000L,
            isBackgroundSync = true,
        )

        assertEquals(2, second.mergedEntities.size)
        assertEquals(1, second.newlyNotifiable.size)
        assertEquals(2L, second.newlyNotifiable[0].discussionId)
        assertFalse(second.newlyNotifiable[0].isRead)
        assertFalse(second.newlyNotifiable[0].hasNotified)

        val preservedFirst = second.mergedEntities.first { it.discussionId == 1L }
        assertTrue(preservedFirst.isRead)
        assertTrue(preservedFirst.hasNotified)
        assertEquals("<p>Cached body 1</p>", preservedFirst.bodyHtml)
    }
}
