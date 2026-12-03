package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.CourseForumEntity
import com.betterbgu.app.core.database.ForumDiscussionEntity
import com.betterbgu.app.core.database.ForumNotifyMode
import com.betterbgu.app.core.network.AnnouncementReply
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.network.ParsedAnnouncement
import com.betterbgu.app.core.network.ParsedForumInfo
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

sealed interface ForumNotificationEvent {
    val discussion: ForumDiscussionEntity

    data class NewTopic(
        override val discussion: ForumDiscussionEntity,
    ) : ForumNotificationEvent

    data class NewReplies(
        override val discussion: ForumDiscussionEntity,
        val newReplyDelta: Int,
    ) : ForumNotificationEvent
}

data class ForumDiscussionMergeOutput(
    val mergedEntities: List<ForumDiscussionEntity>,
    val events: List<ForumNotificationEvent>,
)

data class ThreadedForumReply(
    val reply: AnnouncementReply,
    val depth: Int,
    val replyingToAuthor: String?,
)

/**
 * Pure JVM sync, notification diff, and threaded reply tree rules for Moodle course forums.
 */
object ForumSyncRules {

    private val json = Json { ignoreUnknownKeys = true }
    const val MAX_VISUAL_THREAD_DEPTH = 3

    fun mergeForums(
        courseId: Long,
        courseName: String,
        remoteForums: List<ParsedForumInfo>,
        existingForums: List<CourseForumEntity>,
        nowMs: Long,
        baseUrl: String = MoodleHttpClient.BASE_URL,
    ): List<CourseForumEntity> {
        val normalizedBase = baseUrl.trimEnd('/')
        val existingById = existingForums.associateBy { it.forumId }
        val existingByCmId = existingForums.filter { it.cmId > 0L }.associateBy { it.cmId }

        return remoteForums.map { remote ->
            val prev = existingById[remote.forumId] ?: existingByCmId[remote.cmId]
            val forumUrl = if (remote.cmId > 0L) {
                "$normalizedBase/mod/forum/view.php?id=${remote.cmId}"
            } else {
                prev?.forumUrl.orEmpty()
            }
            CourseForumEntity(
                forumId = remote.forumId,
                courseId = courseId,
                courseName = courseName,
                cmId = remote.cmId,
                name = remote.name.ifBlank { "Forum" },
                type = remote.type.ifBlank { "general" },
                introPreview = remote.introPreview.ifBlank { prev?.introPreview.orEmpty() },
                forumUrl = forumUrl,
                numDiscussions = remote.numDiscussions.coerceAtLeast(0),
                timeModifiedSec = remote.timeModifiedSec,
                notifyMode = prev?.notifyMode ?: ForumNotifyMode.OFF,
                lastSyncedAt = nowMs,
            )
        }
    }

    fun mergeDiscussions(
        forum: CourseForumEntity,
        fetched: List<ParsedAnnouncement>,
        existing: List<ForumDiscussionEntity>,
        nowMs: Long,
        isBackgroundSync: Boolean,
        isSeedOnly: Boolean = false,
    ): ForumDiscussionMergeOutput {
        val existingById = existing.associateBy { it.discussionId }
        val isInitialSeed = existing.isEmpty() || isSeedOnly
        val merged = mutableListOf<ForumDiscussionEntity>()
        val events = mutableListOf<ForumNotificationEvent>()

        for (item in fetched) {
            val prev = existingById[item.discussionId]
            val bodyHtml = item.bodyHtml?.takeIf { it.isNotBlank() } ?: prev?.bodyHtml
            val bodyPreview = item.bodyPreview.ifBlank { prev?.bodyPreview.orEmpty() }
            val attachmentsJson = if (item.attachments.isNotEmpty()) {
                json.encodeToString(item.attachments)
            } else {
                prev?.attachmentsJson
            }

            // If replyCount grew, clear cached repliesJson so next open fetches fresh replies
            val repliesChanged = prev != null && (
                item.replyCount > prev.replyCount ||
                    item.modifiedAtEpochMs > prev.modifiedAtEpochMs
                )
            val repliesJson = if (repliesChanged) null else prev?.repliesJson
            val watchReplies = prev?.watchReplies ?: false

            val isBrandNewTopic = prev == null && !isInitialSeed
            val shouldNotifyTopic = isBackgroundSync &&
                isBrandNewTopic &&
                forum.notifyMode != ForumNotifyMode.OFF

            val prevBaselineReplies = prev?.lastNotifiedReplyCount ?: item.replyCount
            val replyDelta = (item.replyCount - prevBaselineReplies).coerceAtLeast(0)
            val hasNewReplies = prev != null &&
                !isInitialSeed &&
                (
                    replyDelta > 0 ||
                        (item.modifiedAtEpochMs > prev.lastNotifiedModifiedAtMs && item.replyCount > 0 && prev.lastNotifiedModifiedAtMs > 0L)
                    )
            val shouldNotifyReplies = isBackgroundSync &&
                hasNewReplies &&
                (forum.notifyMode == ForumNotifyMode.TOPICS_AND_REPLIES || watchReplies)

            val hasUnreadActivity = when {
                isInitialSeed -> prev?.hasUnreadActivity ?: false
                shouldNotifyTopic || shouldNotifyReplies -> true
                else -> prev?.hasUnreadActivity ?: false
            }

            val nextNotifiedReplies = when {
                isInitialSeed || shouldNotifyReplies || !isBackgroundSync -> item.replyCount
                else -> prev?.lastNotifiedReplyCount ?: item.replyCount
            }
            val nextNotifiedMod = when {
                isInitialSeed || shouldNotifyTopic || shouldNotifyReplies || !isBackgroundSync -> item.modifiedAtEpochMs
                else -> prev?.lastNotifiedModifiedAtMs ?: item.modifiedAtEpochMs
            }

            val entity = ForumDiscussionEntity(
                discussionId = item.discussionId,
                forumId = forum.forumId,
                forumCmId = forum.cmId,
                forumName = forum.name,
                courseId = forum.courseId,
                courseName = forum.courseName,
                subject = item.subject,
                authorName = item.authorName,
                authorAvatarUrl = item.authorAvatarUrl ?: prev?.authorAvatarUrl,
                createdText = item.createdText.ifBlank { prev?.createdText.orEmpty() },
                createdAtEpochMs = item.createdAtEpochMs.takeIf { it > 0L } ?: (prev?.createdAtEpochMs ?: 0L),
                modifiedAtEpochMs = item.modifiedAtEpochMs.takeIf { it > 0L } ?: (prev?.modifiedAtEpochMs ?: 0L),
                replyCount = item.replyCount,
                isPinned = item.isPinned,
                isLocked = item.isLocked,
                discussionUrl = item.discussionUrl.ifBlank { prev?.discussionUrl.orEmpty() },
                bodyHtml = bodyHtml,
                bodyPreview = bodyPreview,
                attachmentsJson = attachmentsJson,
                repliesJson = repliesJson,
                watchReplies = watchReplies,
                hasUnreadActivity = hasUnreadActivity,
                lastNotifiedReplyCount = nextNotifiedReplies,
                lastNotifiedModifiedAtMs = nextNotifiedMod,
                hasNotifiedTopic = true,
                lastSyncedAt = nowMs,
            )

            merged += entity
            if (shouldNotifyTopic) {
                events += ForumNotificationEvent.NewTopic(entity)
            } else if (shouldNotifyReplies) {
                events += ForumNotificationEvent.NewReplies(
                    discussion = entity,
                    newReplyDelta = replyDelta.coerceAtLeast(1),
                )
            }
        }

        return ForumDiscussionMergeOutput(
            mergedEntities = merged,
            events = events,
        )
    }

    /**
     * Builds a deterministic DFS reply list preserving Moodle's `parentPostId` nesting.
     * Visual indentation is capped at [MAX_VISUAL_THREAD_DEPTH] (3 levels) for mobile readability.
     */
    fun buildThreadedReplies(
        rootAuthorName: String,
        replies: List<AnnouncementReply>,
    ): List<ThreadedForumReply> {
        if (replies.isEmpty()) return emptyList()

        val byId = replies.associateBy { it.postId }
        val childrenByParent = linkedMapOf<Long, MutableList<AnnouncementReply>>()
        val topLevel = mutableListOf<AnnouncementReply>()

        val chronological = replies.sortedWith(compareBy<AnnouncementReply> { it.createdAtEpochMs }.thenBy { it.postId })
        for (reply in chronological) {
            val parent = reply.parentPostId
            if (parent <= 0L || parent !in byId || parent == reply.postId) {
                topLevel += reply
            } else {
                childrenByParent.getOrPut(parent) { mutableListOf() }.add(reply)
            }
        }

        val ordered = mutableListOf<ThreadedForumReply>()
        val visited = HashSet<Long>(replies.size)

        fun visit(reply: AnnouncementReply, depth: Int, parentAuthor: String?) {
            if (!visited.add(reply.postId)) return
            ordered += ThreadedForumReply(
                reply = reply,
                depth = depth.coerceAtMost(MAX_VISUAL_THREAD_DEPTH),
                replyingToAuthor = parentAuthor?.takeIf { it.isNotBlank() },
            )
            val children = childrenByParent[reply.postId].orEmpty()
            for (child in children) {
                visit(
                    reply = child,
                    depth = depth + 1,
                    parentAuthor = reply.authorName,
                )
            }
        }

        for (rootReply in topLevel) {
            visit(
                reply = rootReply,
                depth = 0,
                parentAuthor = rootAuthorName.takeIf { it.isNotBlank() },
            )
        }

        // Fallback safety for any cyclic/orphaned parent pointers
        for (reply in chronological) {
            if (reply.postId !in visited) {
                visit(reply, depth = 0, parentAuthor = byId[reply.parentPostId]?.authorName)
            }
        }

        return ordered
    }
}
