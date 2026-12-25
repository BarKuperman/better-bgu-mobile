package com.betterbgu.app.core.notifications

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// IDs and counters only. No post content, authors, course names or account information.
@Serializable
data class ForumSample(
    val forumId: Long,
    val discussions: Int,
    val tracked: Boolean?,
    val unread: Int?,
    val replyCounts: Map<Long, Int>,
    val pages: Int,
) {
    val hasTracking: Boolean get() = tracked == true && unread != null
}

@Serializable
data class PredictionTotals(
    val checks: Int = 0,
    val pages: Int = 0,
    val saved: Int = 0,
    val posts: Int = 0,
    val missedPosts: Int = 0,
    val replies: Int = 0,
    val missedReplies: Int = 0,
) {
    operator fun plus(b: PredictionTotals) = PredictionTotals(
        checks + b.checks, pages + b.pages, saved + b.saved,
        posts + b.posts, missedPosts + b.missedPosts,
        replies + b.replies, missedReplies + b.missedReplies,
    )
}

@Serializable
data class CoursePrediction(val last: ForumSample, val totals: PredictionTotals = PredictionTotals()) {
    fun compare(next: ForumSample): CoursePrediction {
        if (next.forumId != last.forumId) return CoursePrediction(next, totals)
        val fetch = next.discussions != last.discussions || next.hasTracking != last.hasTracking ||
            (next.hasTracking && next.unread != last.unread)
        var posts = 0
        var replies = 0
        for ((id, count) in next.replyCounts) {
            val old = last.replyCounts[id]
            if (old == null) posts++
            replies += (count - (old ?: 0)).coerceAtLeast(0)
        }
        val delta = PredictionTotals(
            checks = 1, pages = next.pages, saved = if (fetch) 0 else next.pages,
            posts = posts, missedPosts = if (fetch) 0 else posts,
            replies = replies, missedReplies = if (fetch) 0 else replies,
        )
        return CoursePrediction(next, totals + delta)
    }
}

@Serializable
data class AnnouncementAnalysis(
    val started: Long = 0,
    val batches: Int = 0,
    val courses: Map<Long, CoursePrediction> = emptyMap(),
) {
    fun record(time: Long, samples: Map<Long, ForumSample>): AnnouncementAnalysis {
        if (samples.isEmpty()) return this
        val updated = samples.mapValues { (id, sample) -> courses[id]?.compare(sample) ?: CoursePrediction(sample) }
        val comparable = samples.any { (id, sample) -> courses[id]?.last?.forumId == sample.forumId }
        return AnnouncementAnalysis(
            started.takeIf { it > 0 } ?: time,
            batches + if (comparable) 1 else 0,
            courses + updated,
        )
    }

    fun encode(): String = Json.encodeToString(this)

    companion object {
        fun decode(raw: String?): AnnouncementAnalysis = runCatching {
            Json.decodeFromString<AnnouncementAnalysis>(raw ?: "{}")
        }.getOrDefault(AnnouncementAnalysis())
    }
}
