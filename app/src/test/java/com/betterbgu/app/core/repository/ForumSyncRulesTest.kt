package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.CourseForumEntity
import com.betterbgu.app.core.database.ForumDiscussionEntity
import com.betterbgu.app.core.database.ForumNotifyMode
import com.betterbgu.app.core.network.AnnouncementReply
import com.betterbgu.app.core.network.ParsedAnnouncement
import com.betterbgu.app.core.network.ParsedForumInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumSyncRulesTest {

    @Test
    fun `mergeForums preserves local notifyMode across refreshes`() {
        val existing = listOf(
            CourseForumEntity(
                forumId = 201L,
                courseId = 68800L,
                courseName = "Algorithms",
                cmId = 5001L,
                name = "Q&A Forum",
                type = "general",
                introPreview = "Ask questions",
                forumUrl = "https://moodle.bgu.ac.il/moodle/mod/forum/view.php?id=5001",
                numDiscussions = 5,
                timeModifiedSec = 1000L,
                notifyMode = ForumNotifyMode.TOPICS_AND_REPLIES,
                lastSyncedAt = 1000L,
            ),
        )
        val remote = listOf(
            ParsedForumInfo(
                forumId = 201L,
                cmId = 5001L,
                courseId = 68800L,
                name = "Q&A Forum Updated",
                type = "general",
                numDiscussions = 8,
                timeModifiedSec = 2000L,
                introPreview = "Ask homework questions",
            ),
            ParsedForumInfo(
                forumId = 202L,
                cmId = 5002L,
                courseId = 68800L,
                name = "Lab Forum",
                type = "qanda",
                numDiscussions = 2,
                timeModifiedSec = 2500L,
            ),
        )

        val merged = ForumSyncRules.mergeForums(
            courseId = 68800L,
            courseName = "Algorithms",
            remoteForums = remote,
            existingForums = existing,
            nowMs = 9_000L,
        )

        assertEquals(2, merged.size)
        assertEquals(ForumNotifyMode.TOPICS_AND_REPLIES, merged[0].notifyMode)
        assertEquals(8, merged[0].numDiscussions)
        assertEquals(ForumNotifyMode.OFF, merged[1].notifyMode)
    }

    @Test
    fun `mergeDiscussions suppresses spam on initial seed and emits NewTopic and NewReplies on background sync`() {
        val forum = CourseForumEntity(
            forumId = 201L,
            courseId = 68800L,
            courseName = "Algorithms",
            cmId = 5001L,
            name = "Q&A Forum",
            type = "general",
            introPreview = "",
            forumUrl = "",
            numDiscussions = 2,
            timeModifiedSec = 1000L,
            notifyMode = ForumNotifyMode.TOPICS_AND_REPLIES,
            lastSyncedAt = 1000L,
        )

        val disc1 = sampleParsedDiscussion(id = 10L, subject = "HW1 Q3", replyCount = 1, modifiedMs = 10_000L)
        val seedOut = ForumSyncRules.mergeDiscussions(
            forum = forum,
            fetched = listOf(disc1),
            existing = emptyList(),
            nowMs = 15_000L,
            isBackgroundSync = true,
        )
        assertTrue("Initial seed must not emit notifications", seedOut.events.isEmpty())
        assertFalse(seedOut.mergedEntities[0].hasUnreadActivity)

        // Next background sync: disc1 gets 2 new replies, disc2 is brand new
        val disc1Updated = disc1.copy(replyCount = 3, modifiedAtEpochMs = 20_000L)
        val disc2New = sampleParsedDiscussion(id = 11L, subject = "Exam room?", replyCount = 0, modifiedMs = 21_000L)
        val syncOut = ForumSyncRules.mergeDiscussions(
            forum = forum,
            fetched = listOf(disc1Updated, disc2New),
            existing = seedOut.mergedEntities,
            nowMs = 25_000L,
            isBackgroundSync = true,
        )

        assertEquals(2, syncOut.events.size)
        val replyEvent = syncOut.events.filterIsInstance<ForumNotificationEvent.NewReplies>().single()
        assertEquals(10L, replyEvent.discussion.discussionId)
        assertEquals(2, replyEvent.newReplyDelta)
        assertTrue(replyEvent.discussion.hasUnreadActivity)

        val topicEvent = syncOut.events.filterIsInstance<ForumNotificationEvent.NewTopic>().single()
        assertEquals(11L, topicEvent.discussion.discussionId)
        assertTrue(topicEvent.discussion.hasUnreadActivity)
    }

    @Test
    fun `mergeDiscussions respects NEW_TOPICS mode by skipping reply notifications unless thread is watched`() {
        val forum = CourseForumEntity(
            forumId = 201L,
            courseId = 68800L,
            courseName = "Algorithms",
            cmId = 5001L,
            name = "Q&A Forum",
            type = "general",
            introPreview = "",
            forumUrl = "",
            numDiscussions = 2,
            timeModifiedSec = 1000L,
            notifyMode = ForumNotifyMode.NEW_TOPICS,
            lastSyncedAt = 1000L,
        )

        val existing = listOf(
            sampleEntity(id = 10L, replyCount = 1, watchReplies = false),
            sampleEntity(id = 11L, replyCount = 1, watchReplies = true),
        )
        val fetched = listOf(
            sampleParsedDiscussion(id = 10L, subject = "Unwatched", replyCount = 4, modifiedMs = 50_000L),
            sampleParsedDiscussion(id = 11L, subject = "Watched", replyCount = 2, modifiedMs = 51_000L),
        )

        val out = ForumSyncRules.mergeDiscussions(
            forum = forum,
            fetched = fetched,
            existing = existing,
            nowMs = 60_000L,
            isBackgroundSync = true,
        )

        assertEquals(1, out.events.size)
        val ev = out.events.single() as ForumNotificationEvent.NewReplies
        assertEquals(11L, ev.discussion.discussionId)
        assertEquals(1, ev.newReplyDelta)
    }

    @Test
    fun `buildThreadedReplies orders nested parentid tree in DFS order and caps visual depth at 3`() {
        val replies = listOf(
            AnnouncementReply(postId = 2L, subject = "Re", authorName = "TA Alice", createdAtEpochMs = 100L, bodyHtml = "<p>A</p>", parentPostId = 1L),
            AnnouncementReply(postId = 3L, subject = "Re", authorName = "Student Bob", createdAtEpochMs = 200L, bodyHtml = "<p>B</p>", parentPostId = 2L),
            AnnouncementReply(postId = 4L, subject = "Re", authorName = "TA Alice", createdAtEpochMs = 300L, bodyHtml = "<p>C</p>", parentPostId = 3L),
            AnnouncementReply(postId = 5L, subject = "Re", authorName = "Student Dan", createdAtEpochMs = 400L, bodyHtml = "<p>D</p>", parentPostId = 4L),
            AnnouncementReply(postId = 6L, subject = "Re", authorName = "Student Eve", createdAtEpochMs = 500L, bodyHtml = "<p>E</p>", parentPostId = 5L),
            AnnouncementReply(postId = 7L, subject = "Re", authorName = "Prof Z", createdAtEpochMs = 150L, bodyHtml = "<p>Z</p>", parentPostId = 1L),
        )

        val threaded = ForumSyncRules.buildThreadedReplies(rootAuthorName = "Original Poster", replies = replies)

        assertEquals(listOf(2L, 3L, 4L, 5L, 6L, 7L), threaded.map { it.reply.postId })
        assertEquals(listOf(0, 1, 2, 3, 3, 0), threaded.map { it.depth })
        assertEquals("Original Poster", threaded[0].replyingToAuthor)
        assertEquals("TA Alice", threaded[1].replyingToAuthor)
        assertEquals("Student Bob", threaded[2].replyingToAuthor)
        assertEquals("TA Alice", threaded[3].replyingToAuthor)
        assertEquals("Student Dan", threaded[4].replyingToAuthor)
        assertEquals("Original Poster", threaded[5].replyingToAuthor)
    }

    private fun sampleParsedDiscussion(
        id: Long,
        subject: String,
        replyCount: Int,
        modifiedMs: Long,
    ): ParsedAnnouncement = ParsedAnnouncement(
        discussionId = id,
        courseId = 68800L,
        forumId = 201L,
        forumCmId = 5001L,
        subject = subject,
        authorName = "Student",
        authorAvatarUrl = null,
        createdAtEpochMs = 1_000L,
        modifiedAtEpochMs = modifiedMs,
        createdText = "01-12-2025 10:00",
        replyCount = replyCount,
        isPinned = false,
        isLocked = false,
        discussionUrl = "https://moodle.bgu.ac.il/moodle/mod/forum/discuss.php?d=$id",
        bodyHtml = "<p>Body</p>",
        bodyPreview = "Body",
        attachments = emptyList(),
    )

    private fun sampleEntity(
        id: Long,
        replyCount: Int,
        watchReplies: Boolean,
    ): ForumDiscussionEntity = ForumDiscussionEntity(
        discussionId = id,
        forumId = 201L,
        forumCmId = 5001L,
        forumName = "Q&A Forum",
        courseId = 68800L,
        courseName = "Algorithms",
        subject = "Thread $id",
        authorName = "Student",
        authorAvatarUrl = null,
        createdText = "01-12-2025 10:00",
        createdAtEpochMs = 1_000L,
        modifiedAtEpochMs = 10_000L,
        replyCount = replyCount,
        isPinned = false,
        isLocked = false,
        discussionUrl = "https://moodle.bgu.ac.il/moodle/mod/forum/discuss.php?d=$id",
        bodyHtml = "<p>Body</p>",
        bodyPreview = "Body",
        attachmentsJson = null,
        repliesJson = null,
        watchReplies = watchReplies,
        hasUnreadActivity = false,
        lastNotifiedReplyCount = replyCount,
        lastNotifiedModifiedAtMs = 10_000L,
        hasNotifiedTopic = true,
        lastSyncedAt = 10_000L,
    )
}
