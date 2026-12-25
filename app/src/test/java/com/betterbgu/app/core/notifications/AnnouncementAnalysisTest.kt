package com.betterbgu.app.core.notifications

import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import org.junit.Assert.*
import org.junit.Test

class AnnouncementAnalysisTest {
    private val base = ForumSample(1, 1, true, 0, mapOf(7L to 1), 1)

    @Test fun baselineAndRestartDoNotScoreOldActivity() {
        val report = AnnouncementAnalysis().record(1, mapOf(4L to base))
        assertEquals(report, AnnouncementAnalysis.decode(report.encode()))
        assertEquals(0, report.batches)
        assertEquals(report, report.record(2, emptyMap()))
        assertEquals(AnnouncementAnalysis(), AnnouncementAnalysis.decode(null))
    }

    @Test fun flatMetadataMissesRepliesButDoesNotChangeRealCounts() {
        val initial = CoursePrediction(base)
        val next = base.copy(replyCounts = mapOf(7L to 4))
        val missed = initial.compare(next)
        assertEquals(PredictionTotals(1, 1, 1, 0, 0, 3, 3), missed.totals)
        assertEquals(3, missed.compare(next).totals.missedReplies)
        assertEquals(0, initial.compare(next.copy(unread = 1)).totals.missedReplies)
    }

    @Test fun sharedLookupCountsOncePerRun() {
        val report = AnnouncementAnalysis().record(1, mapOf(1L to base, 2L to base))
            .record(2, mapOf(1L to base, 2L to base.copy(discussions = 2, replyCounts = mapOf(7L to 1, 8L to 0))))
        assertEquals(1, report.batches)
        assertEquals(1, report.courses.getValue(2).totals.posts)
        assertEquals(0, report.courses.getValue(2).totals.saved)
        assertEquals(1, report.courses.getValue(1).totals.saved)
    }

    @Test fun missingUnreadIsDifferentFromZero() {
        val forums = MoodleAnnouncementParsers.parseForumsByCoursesJson(
            """[{"id":1,"course":1,"cmid":3,"istracked":true,"unreadpostscount":0},
                {"id":2,"course":2,"cmid":4,"istracked":false}]""",
        )
        assertEquals(0, forums.first().unreadPosts)
        assertEquals(true, forums.first().tracked)
        assertNull(forums.last().unreadPosts)
        assertEquals(false, forums.last().tracked)
    }
}
