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

    @Test fun repliesReopenOnceAndKeepTheOriginalReadPosition() {
        val item = parsed(1, "News").copy(replyCount = 9)
        val old = AnnouncementDiffRules.merge(emptyList(), listOf(item), "", 1, true).mergedEntities
        val fresh = item.copy(replyCount = 12, modifiedAtEpochMs = 5000)
        val updated = AnnouncementDiffRules.merge(old, listOf(fresh), "", 2, true).newlyNotifiable.single()
        assertFalse(updated.isRead)
        assertTrue(updated.replyAlert && updated.repliesStale)
        assertEquals("3 new replies · News", com.betterbgu.app.core.notifications.AnnouncementAlertRules.text(updated))
        assertEquals(9, updated.readReplyCount)
        assertEquals(5000L, updated.latestReplyMs)
        val posted = listOf(updated.copy(hasNotified = true))
        for (next in listOf(fresh, fresh.copy(modifiedAtEpochMs = 6000), fresh.copy(replyCount = 11))) {
            assertTrue(AnnouncementDiffRules.merge(posted, listOf(next), "", 3, true).newlyNotifiable.isEmpty())
        }
    }

    @Test fun firstPostAfterSuccessfulEmptySeedIsNew() {
        val result = AnnouncementDiffRules.merge(emptyList(), listOf(parsed(1, "First")), "", 1, true, false)
        assertEquals(1, result.newlyNotifiable.size)
    }

    @Test fun firstUnreadSurvivesDeletedReply() {
        val before = AnnouncementDiffRules.merge(
            emptyList(), listOf(parsed(1, "News").copy(replyCount = 9)), "", 1, true,
        ).mergedEntities.single()
        val replies = (1..12).map {
            com.betterbgu.app.core.network.AnnouncementReply(
                postId = it.toLong(), subject = "", authorName = "", bodyHtml = "",
                createdAtEpochMs = if (it <= 9) 1000 else 2000, isDeleted = it == 10,
            )
        }
        assertEquals(10, AnnouncementDiffRules.firstUnreadIndex(before, replies))
        assertEquals(9, AnnouncementDiffRules.firstUnreadIndex(before, replies.filterNot { it.isDeleted }))
        assertEquals(null, AnnouncementDiffRules.firstUnreadIndex(before, emptyList()))
    }
}
