package com.betterbgu.app.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URI
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class MoodleRestError(
    val errorCode: String,
    val message: String,
    val exception: String? = null,
) {
    val isTokenError: Boolean
        get() = errorCode.equals("invalidtoken", ignoreCase = true) ||
            errorCode.equals("accessexception", ignoreCase = true) ||
            errorCode.equals("wsaccessuserdeleted", ignoreCase = true) ||
            errorCode.equals("wsaccessusersuspended", ignoreCase = true)
}

data class ParsedForumInfo(
    val forumId: Long,
    val cmId: Long,
    val courseId: Long,
    val name: String,
    val type: String,
    val numDiscussions: Int,
    val timeModifiedSec: Long,
    val introHtml: String = "",
    val introPreview: String = "",
) {
    val isNewsForum: Boolean get() = type.equals("news", ignoreCase = true)
}

@Serializable
data class AnnouncementAttachment(
    val filename: String,
    val fileSize: Long = 0L,
    val fileUrl: String,
    val mimeType: String = "",
)

@Serializable
data class AnnouncementReply(
    val postId: Long,
    val subject: String,
    val authorName: String,
    val authorAvatarUrl: String? = null,
    val createdAtEpochMs: Long = 0L,
    val createdText: String = "",
    val bodyHtml: String,
    val attachments: List<AnnouncementAttachment> = emptyList(),
    val parentPostId: Long = 0L,
    val isPrivateReply: Boolean = false,
    val isDeleted: Boolean = false,
)

data class ParsedAnnouncement(
    val discussionId: Long,
    val courseId: Long,
    val forumId: Long,
    val forumCmId: Long,
    val subject: String,
    val authorName: String,
    val authorAvatarUrl: String?,
    val createdAtEpochMs: Long,
    val modifiedAtEpochMs: Long,
    val createdText: String,
    val replyCount: Int,
    val isPinned: Boolean,
    val isLocked: Boolean,
    val discussionUrl: String,
    val bodyHtml: String?,
    val bodyPreview: String,
    val attachments: List<AnnouncementAttachment>,
)

data class ParsedForumDiscussionsPage(
    val discussions: List<ParsedAnnouncement>,
    val warningsCount: Int = 0,
)

data class ParsedDiscussionDetail(
    val bodyHtml: String?,
    val bodyPreview: String,
    val attachments: List<AnnouncementAttachment>,
    val replies: List<AnnouncementReply>,
)

sealed interface HtmlInlineSpan {
    data class Plain(val text: String) : HtmlInlineSpan
    data class Bold(val text: String) : HtmlInlineSpan
    data class Italic(val text: String) : HtmlInlineSpan
    data class Code(val text: String) : HtmlInlineSpan
    data class Link(val text: String, val url: String) : HtmlInlineSpan
}

sealed interface HtmlBlock {
    data class Heading(val level: Int, val spans: List<HtmlInlineSpan>) : HtmlBlock
    data class Paragraph(val spans: List<HtmlInlineSpan>) : HtmlBlock
    data class BulletItem(val prefix: String, val spans: List<HtmlInlineSpan>) : HtmlBlock
    data class Image(val url: String, val alt: String = "") : HtmlBlock
    data class Table(
        val rows: List<List<List<HtmlInlineSpan>>>,
        val hasHeaderRow: Boolean,
    ) : HtmlBlock
    data object Divider : HtmlBlock
}

/**
 * Pure Kotlin parsers for Moodle Mobile REST API (`mod_forum_*`) JSON responses,
 * HTML fallback (`course/view.php`, `mod/forum/view.php`, `mod/forum/discuss.php`),
 * and safe HTML-to-block rendering. Zero Android dependencies.
 */
object MoodleAnnouncementParsers {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val displayDateFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm", Locale.US)
    private val bguZoneId: ZoneId = runCatching { ZoneId.of("Asia/Jerusalem") }.getOrElse { ZoneId.of("UTC") }

    private val htmlDateFormatters = listOf(
        DateTimeFormatter.ofPattern("dd/MM/yyyy, HH:mm", Locale.US),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.US),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm", Locale.US),
        DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, h:mm a", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.ENGLISH),
    )

    private val announcementTitleHints = listOf(
        "announcements",
        "announcement",
        "הודעות",
        "פורום הודעות",
        "news forum",
        "חדשות",
    )

    fun parseMobileTokenResponse(rawJson: String): Pair<String?, MoodleRestError?> {
        val obj = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null to MoodleRestError("invalidjson", "Non-JSON response from login/token.php")
        val token = obj["token"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        if (token != null) return token to null

        val errCode = obj["errorcode"]?.jsonPrimitive?.contentOrNull ?: "token_error"
        val errMsg = obj["error"]?.jsonPrimitive?.contentOrNull
            ?: obj["message"]?.jsonPrimitive?.contentOrNull
            ?: "Failed to acquire Moodle mobile token"
        return null to MoodleRestError(errorCode = errCode, message = errMsg)
    }

    fun parseRestException(rawJson: String): MoodleRestError? {
        val element = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return null
        val obj = element as? JsonObject ?: return null
        val errorCode = obj["errorcode"]?.jsonPrimitive?.contentOrNull
        val exception = obj["exception"]?.jsonPrimitive?.contentOrNull
        val message = obj["message"]?.jsonPrimitive?.contentOrNull
            ?: obj["error"]?.jsonPrimitive?.contentOrNull
        if (errorCode == null && exception == null && obj["error"] == null) return null
        return MoodleRestError(
            errorCode = errorCode ?: "moodle_error",
            message = message ?: "Moodle REST API error",
            exception = exception,
        )
    }

    fun parseForumsByCoursesJson(rawJson: String): List<ParsedForumInfo> {
        val array = json.parseToJsonElement(rawJson).jsonArray
        return array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val forumId = obj["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val courseId = obj["course"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val cmId = obj["cmid"]?.jsonPrimitive?.longOrNull ?: 0L
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val type = obj["type"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val numDiscussions = obj["numdiscussions"]?.jsonPrimitive?.intOrNull ?: 0
            val timeModified = obj["timemodified"]?.jsonPrimitive?.longOrNull ?: 0L
            val introHtml = obj["intro"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val introPreview = extractPlainPreview(introHtml, maxLength = 160)
            ParsedForumInfo(
                forumId = forumId,
                cmId = cmId,
                courseId = courseId,
                name = name,
                type = type,
                numDiscussions = numDiscussions,
                timeModifiedSec = timeModified,
                introHtml = introHtml,
                introPreview = introPreview,
            )
        }
    }

    fun parseForumDiscussionsJson(
        rawJson: String,
        courseId: Long,
        forumId: Long,
        forumCmId: Long,
        baseUrl: String,
    ): List<ParsedAnnouncement> {
        return parseForumDiscussionsPageJson(
            rawJson = rawJson,
            courseId = courseId,
            forumId = forumId,
            forumCmId = forumCmId,
            baseUrl = baseUrl,
        ).discussions
    }

    fun parseForumDiscussionsPageJson(
        rawJson: String,
        courseId: Long,
        forumId: Long,
        forumCmId: Long,
        baseUrl: String,
    ): ParsedForumDiscussionsPage {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val warningsCount = (root["warnings"] as? JsonArray)?.size ?: 0
        val discussions = root["discussions"] as? JsonArray
            ?: return ParsedForumDiscussionsPage(emptyList(), warningsCount)
        val normalizedBase = baseUrl.trimEnd('/')

        val parsed = discussions.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val discussionId = obj["discussion"]?.jsonPrimitive?.longOrNull
                ?: obj["id"]?.jsonPrimitive?.longOrNull
                ?: return@mapNotNull null
            val subject = obj["subject"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.ifBlank { obj["name"]?.jsonPrimitive?.contentOrNull?.trim() }
                .orEmpty()
                .ifBlank { "Discussion #$discussionId" }
            val authorName = obj["userfullname"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val authorAvatar = obj["userpictureurl"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val createdSec = obj["created"]?.jsonPrimitive?.longOrNull
                ?: obj["timemodified"]?.jsonPrimitive?.longOrNull
                ?: 0L
            val modifiedSec = obj["timemodified"]?.jsonPrimitive?.longOrNull ?: createdSec
            val createdMs = createdSec * 1000L
            val modifiedMs = modifiedSec * 1000L
            val replyCount = obj["numreplies"]?.jsonPrimitive?.intOrNull ?: 0
            val isPinned = obj["pinned"]?.jsonPrimitive?.booleanOrNull == true
            val isLocked = obj["locked"]?.jsonPrimitive?.booleanOrNull == true
            val messageHtml = obj["message"]?.jsonPrimitive?.contentOrNull
            val preview = extractPlainPreview(messageHtml.orEmpty())
            val attachments = parseAttachmentsArray(obj["attachments"] as? JsonArray)

            ParsedAnnouncement(
                discussionId = discussionId,
                courseId = courseId,
                forumId = forumId,
                forumCmId = forumCmId,
                subject = subject,
                authorName = authorName,
                authorAvatarUrl = authorAvatar,
                createdAtEpochMs = createdMs,
                modifiedAtEpochMs = modifiedMs,
                createdText = formatEpochMs(createdMs),
                replyCount = replyCount,
                isPinned = isPinned,
                isLocked = isLocked,
                discussionUrl = "$normalizedBase/mod/forum/discuss.php?d=$discussionId",
                bodyHtml = messageHtml,
                bodyPreview = preview,
                attachments = attachments,
            )
        }
        return ParsedForumDiscussionsPage(
            discussions = parsed,
            warningsCount = warningsCount,
        )
    }

    fun parseDiscussionDetailJson(rawJson: String): ParsedDiscussionDetail {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val posts = root["posts"] as? JsonArray
            ?: return ParsedDiscussionDetail(null, "", emptyList(), emptyList())

        val postObjs = posts.mapNotNull { it as? JsonObject }
        if (postObjs.isEmpty()) {
            return ParsedDiscussionDetail(null, "", emptyList(), emptyList())
        }

        // Identify the root post (hasparent == false OR parentid == null/0; fallback to earliest post)
        val rootPostObj = postObjs.firstOrNull { obj ->
            val hasParent = obj["hasparent"]?.jsonPrimitive?.booleanOrNull
            val parentId = obj["parentid"]?.jsonPrimitive?.longOrNull ?: 0L
            hasParent == false || parentId <= 0L
        } ?: postObjs.minByOrNull { obj ->
            obj["timecreated"]?.jsonPrimitive?.longOrNull ?: Long.MAX_VALUE
        }
        val rootPostId = rootPostObj?.get("id")?.jsonPrimitive?.longOrNull

        val rootBodyHtml = rootPostObj?.get("message")?.jsonPrimitive?.contentOrNull?.trim()
        val rootPreview = extractPlainPreview(rootBodyHtml.orEmpty())
        val rootAttachments = parseAttachmentsArray(rootPostObj?.get("attachments") as? JsonArray)

        val seenReplyIds = HashSet<Long>()
        val replies = postObjs.mapNotNull { obj ->
            val postId = obj["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val hasParent = obj["hasparent"]?.jsonPrimitive?.booleanOrNull
            val parentId = obj["parentid"]?.jsonPrimitive?.longOrNull ?: 0L
            if (postId == rootPostId || hasParent == false || parentId <= 0L) return@mapNotNull null
            if (!seenReplyIds.add(postId)) return@mapNotNull null

            val subject = obj["subject"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val messageHtml = obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val authorObj = obj["author"] as? JsonObject
            val authorName = authorObj?.get("fullname")?.jsonPrimitive?.contentOrNull?.trim()
                ?: obj["userfullname"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: ""
            val avatarUrl = (authorObj?.get("urls") as? JsonObject)
                ?.get("profileimage")?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
            val createdSec = obj["timecreated"]?.jsonPrimitive?.longOrNull ?: 0L
            val createdMs = createdSec * 1000L
            val attachments = parseAttachmentsArray(obj["attachments"] as? JsonArray)
            val isPrivateReply = obj["isprivatereply"]?.jsonPrimitive?.booleanOrNull == true
            val isDeleted = obj["isdeleted"]?.jsonPrimitive?.booleanOrNull == true

            AnnouncementReply(
                postId = postId,
                subject = subject,
                authorName = authorName,
                authorAvatarUrl = avatarUrl,
                createdAtEpochMs = createdMs,
                createdText = formatEpochMs(createdMs),
                bodyHtml = messageHtml,
                attachments = attachments,
                parentPostId = parentId,
                isPrivateReply = isPrivateReply,
                isDeleted = isDeleted,
            )
        }.sortedBy { it.createdAtEpochMs }

        return ParsedDiscussionDetail(
            bodyHtml = rootBodyHtml?.takeIf { it.isNotBlank() },
            bodyPreview = rootPreview,
            attachments = rootAttachments,
            replies = replies,
        )
    }

    fun parseDiscussionPostsJson(rawJson: String): List<AnnouncementReply> {
        return parseDiscussionDetailJson(rawJson).replies
    }

    private fun parseAttachmentsArray(array: JsonArray?): List<AnnouncementAttachment> {
        if (array == null) return emptyList()
        return array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val url = obj["fileurl"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: obj["url"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: return@mapNotNull null
            if (url.isEmpty()) return@mapNotNull null
            val filename = obj["filename"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.ifBlank { url.substringAfterLast('/').substringBefore('?') }
                ?: "attachment"
            val size = obj["filesize"]?.jsonPrimitive?.longOrNull ?: 0L
            val mime = obj["mimetype"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: inferMimeType(filename)
            AnnouncementAttachment(
                filename = filename,
                fileSize = size,
                fileUrl = url,
                mimeType = mime,
            )
        }
    }

    /**
     * HTML fallback: discovers all non-news discussion forums from `course/view.php?id=<cid>`.
     */
    fun parseCourseForumsFromHtml(
        html: String,
        baseUrl: String,
        courseId: Long,
    ): List<ParsedForumInfo> {
        val doc = Jsoup.parse(html, baseUrl)
        val announcementsCmId = parseAnnouncementsForumCmIdFromCourseHtml(html, baseUrl)
        val anchors = doc.select("""li.activity.modtype_forum a[href*="mod/forum/view.php"]""")
        val seen = mutableSetOf<Long>()
        val results = mutableListOf<ParsedForumInfo>()

        for (anchor in anchors) {
            val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }
            val cmId = MoodleParsers.extractQueryParam(href, "id")?.toLongOrNull() ?: continue
            if (cmId == announcementsCmId || !seen.add(cmId)) continue

            val rawName = anchor.selectFirst(".instancename")?.let { inst ->
                inst.clone().apply { select(".accesshide").remove() }.text()
            } ?: anchor.text()
            val name = rawName.trim().ifBlank { "Forum #$cmId" }
            val lower = name.lowercase()
            if (announcementTitleHints.any { hint -> lower == hint }) continue

            results += ParsedForumInfo(
                forumId = -cmId, // Stable negative key when HTML fallback lacks Moodle's internal forumId
                cmId = cmId,
                courseId = courseId,
                name = name,
                type = "general",
                numDiscussions = 0,
                timeModifiedSec = 0L,
            )
        }
        return results
    }

    /**
     * HTML fallback: discovers the course's Announcements forum cmid from `course/view.php?id=<cid>`.
     */
    fun parseAnnouncementsForumCmIdFromCourseHtml(html: String, baseUrl: String): Long? {
        val doc = Jsoup.parse(html, baseUrl)

        // 1. Check section 0 forums matching English/Hebrew announcements titles
        val section0Forums = doc.select(
            """#section-0 li.activity.modtype_forum a[href*="mod/forum/view.php"], li.section.main:first-of-type li.modtype_forum a[href*="mod/forum/view.php"]""",
        )
        val titledInSec0 = section0Forums.firstOrNull { anchor ->
            val text = anchor.text().lowercase()
            announcementTitleHints.any { hint -> text.contains(hint) }
        }
        if (titledInSec0 != null) {
            MoodleParsers.extractQueryParam(titledInSec0.attr("href"), "id")?.toLongOrNull()?.let { return it }
        }
        section0Forums.firstOrNull()?.let { first ->
            MoodleParsers.extractQueryParam(first.attr("href"), "id")?.toLongOrNull()?.let { return it }
        }

        // 2. Sidebar Latest Announcements block
        val newsBlockLink = doc.selectFirst(""".block_news_items a[href*="mod/forum/view.php"]""")
        if (newsBlockLink != null) {
            MoodleParsers.extractQueryParam(newsBlockLink.attr("href"), "id")?.toLongOrNull()?.let { return it }
        }

        // 3. Any forum link matching announcements title anywhere on course page
        val allForums = doc.select("""a[href*="mod/forum/view.php"]""")
        val titledAnywhere = allForums.firstOrNull { anchor ->
            val text = anchor.text().lowercase()
            announcementTitleHints.any { hint -> text.contains(hint) }
        }
        if (titledAnywhere != null) {
            MoodleParsers.extractQueryParam(titledAnywhere.attr("href"), "id")?.toLongOrNull()?.let { return it }
        }

        return allForums.firstOrNull()?.let {
            MoodleParsers.extractQueryParam(it.attr("href"), "id")?.toLongOrNull()
        }
    }

    /**
     * HTML fallback: parses Moodle 4.5 Boost (`table.discussion-list`) and legacy (`table.forumheaderlist`)
     * discussion tables from `mod/forum/view.php?id=<cmid>`.
     */
    fun parseForumDiscussionsHtml(
        html: String,
        baseUrl: String,
        courseId: Long,
        forumCmId: Long,
    ): List<ParsedAnnouncement> {
        val doc = Jsoup.parse(html, baseUrl)
        val rows = doc.select("table.discussion-list tbody tr.discussion, table.forumheaderlist tbody tr")
        val seen = LinkedHashSet<Long>()
        val results = mutableListOf<ParsedAnnouncement>()

        for (row in rows) {
            val discussLink = row.selectFirst("""th.topic a[href*="discuss.php"]""")
                ?: row.selectFirst("""td.topic a[href*="discuss.php"]""")
                ?: row.selectFirst("""a[href*="mod/forum/discuss.php"]""")
                ?: continue

            val absUrl = discussLink.attr("abs:href").ifBlank { resolveUrl(baseUrl, discussLink.attr("href")) }
            val discussionId = MoodleParsers.extractQueryParam(absUrl, "d")?.toLongOrNull() ?: continue
            if (!seen.add(discussionId)) continue

            val subject = discussLink.attr("title").trim()
                .ifBlank { discussLink.text().trim() }
                .ifBlank { "Announcement #$discussionId" }

            val isPinned = row.hasClass("pinned") ||
                row.selectFirst("""[data-region="pinned-icon"], i.fa-map-pin, img[src*="pinned"]""") != null
            val lockedLabel = row.selectFirst("""[data-region="locked-label"]""")
            val isLocked = row.hasClass("locked") ||
                (lockedLabel != null && !lockedLabel.hasAttr("hidden")) ||
                row.selectFirst("""[data-region="locked-icon"], i.fa-lock""") != null

            val authorCell = row.selectFirst("td.author") ?: row.select("td").getOrNull(1)
            val authorName = authorCell?.selectFirst(".author-info .text-truncate, a")?.text()?.trim()
                ?.ifBlank { authorCell.text().trim() }
                .orEmpty()
            val avatarUrl = authorCell?.selectFirst("img.userpicture, img.rounded-circle")?.let { img ->
                img.attr("abs:src").ifBlank { resolveUrl(baseUrl, img.attr("src")) }
            }?.takeIf { it.isNotBlank() }

            // Moodle 4.5 Boost (`core/time_element`) renders `time#time-created-<id>` & `time#time-modified-<id>` with `data-timestamp`
            val createdTimeEl = row.selectFirst("""time[id^="time-created-"]""")
                ?: authorCell?.selectFirst("time[data-timestamp], time[datetime], time")
                ?: row.selectFirst("td.created time, td.lastpost time, time[data-timestamp], time[datetime]")
            val createdFallbackText = row.selectFirst("td.created")?.text()?.trim().orEmpty()
            val createdEpochMs = parseTimeElementMs(createdTimeEl, createdFallbackText)

            val modifiedTimeEl = row.selectFirst("""time[id^="time-modified-"]""")
                ?: row.selectFirst("td.lastpost time")
                ?: row.select("time[data-timestamp], time[datetime]").getOrNull(1)
            val modifiedFallbackText = row.selectFirst("td.lastpost")?.text()?.trim().orEmpty()
            val modifiedEpochMs = parseTimeElementMs(modifiedTimeEl, modifiedFallbackText)
                .takeIf { it > 0L }
                ?: createdEpochMs

            // Moodle 4.5 `discussion_list.mustache` omits `.replies` on the replies <td> (placed immediately after the last-post <td>)
            val legacyRepliesEl = row.selectFirst("td.replies a, td.replies")
            val repliesText = if (legacyRepliesEl != null) {
                legacyRepliesEl.text().trim()
            } else {
                val lastPostCell = row.selectFirst("""time[id^="time-modified-"]""")?.closest("td")
                    ?: authorCell?.nextElementSibling()
                val boostRepliesCell = lastPostCell?.nextElementSibling()
                // Prefer direct `<span>{{replies}}</span>` so unread pill `<span class="lead">` isn't merged
                boostRepliesCell?.selectFirst("> span")?.text()?.trim()
                    ?: boostRepliesCell?.text()?.trim().orEmpty()
            }
            val replyCount = Regex("""\d+""").find(repliesText)?.value?.toIntOrNull() ?: 0
            val fallbackTimeText = createdTimeEl?.text()?.trim().orEmpty().ifBlank { createdFallbackText }

            results.add(
                ParsedAnnouncement(
                    discussionId = discussionId,
                    courseId = courseId,
                    forumId = 0L,
                    forumCmId = forumCmId,
                    subject = subject,
                    authorName = authorName,
                    authorAvatarUrl = avatarUrl,
                    createdAtEpochMs = createdEpochMs,
                    modifiedAtEpochMs = modifiedEpochMs,
                    createdText = if (createdEpochMs > 0L) formatEpochMs(createdEpochMs) else fallbackTimeText,
                    replyCount = replyCount,
                    isPinned = isPinned,
                    isLocked = isLocked,
                    discussionUrl = absUrl,
                    bodyHtml = null,
                    bodyPreview = "",
                    attachments = emptyList(),
                ),
            )
        }
        return results
    }

    /**
     * HTML fallback: parses main post body, attachments, and follow-up replies from `mod/forum/discuss.php?d=<id>`.
     */
    fun parseDiscussionDetailHtml(
        html: String,
        baseUrl: String,
        discussionId: Long,
    ): ParsedDiscussionDetail {
        val doc = Jsoup.parse(html, baseUrl)
        // Prefer Boost <article class="forum-post-container"> ONLY (never match both <article> AND its inner <div.forumpost>)
        val boostArticles = doc.select("article.forum-post-container")
        val containers = if (boostArticles.isNotEmpty()) {
            boostArticles
        } else {
            doc.select("div.forumpost")
        }
        if (containers.isEmpty()) {
            return ParsedDiscussionDetail(null, "", emptyList(), emptyList())
        }

        fun ownPostElement(container: Element): Element {
            // Clone and remove nested child posts/replies so selectors only inspect THIS post
            return container.clone().apply {
                select("""[data-region="replies-container"], article.forum-post-container""").remove()
            }
        }

        // Prefer explicit `.firstpost` / `.starter` marker (handles flat newest-first display mode)
        val firstRaw = containers.firstOrNull { container ->
            val own = ownPostElement(container)
            own.hasClass("firstpost") || own.hasClass("starter") ||
                own.selectFirst(".firstpost, .starter") != null
        } ?: containers.first()!!
        val rootPostId = firstRaw.attr("data-post-id").toLongOrNull()
            ?: firstRaw.selectFirst("[data-post-id]")?.attr("data-post-id")?.toLongOrNull()
        val firstOwn = ownPostElement(firstRaw)
        val mainBodyEl = firstOwn.selectFirst(POST_BODY_SELECTOR)
        val mainBodyHtml = mainBodyEl?.html()?.trim()
        val mainPreview = extractPlainPreview(mainBodyHtml.orEmpty())
        val mainAttachments = extractHtmlAttachments(firstOwn, baseUrl)

        val seenReplyIds = HashSet<Long>()
        val replies = containers.filter { it !== firstRaw }.mapIndexedNotNull { idx, rawPost ->
            val postId = rawPost.attr("data-post-id").toLongOrNull()
                ?: rawPost.selectFirst("[data-post-id]")?.attr("data-post-id")?.toLongOrNull()
                ?: (discussionId * 1000L + idx + 1L)
            if (rootPostId != null && postId == rootPostId) return@mapIndexedNotNull null
            if (!seenReplyIds.add(postId)) return@mapIndexedNotNull null

            val parentPostId = rawPost.parent()?.closest("article.forum-post-container")
                ?.attr("data-post-id")?.toLongOrNull()
                ?: (rootPostId ?: 0L)

            val post = ownPostElement(rawPost)
            val bodyHtml = post.selectFirst(POST_BODY_SELECTOR)
                ?.html()?.trim()
                ?: return@mapIndexedNotNull null
            val subject = post.selectFirst("""[data-region-content="forum-post-core-subject"], h3, h2.post-subject, .subject""")
                ?.text()?.trim().orEmpty()
            val authorName = post.selectFirst("""header a[data-region="author-name"], header a[href*="user/view.php"], .author a, address a""")
                ?.text()?.trim().orEmpty()
            val avatarUrl = post.selectFirst("""header img.rounded-circle, .author-image-container img.rounded-circle, img.userpicture""")?.let { img ->
                img.attr("abs:src").ifBlank { resolveUrl(baseUrl, img.attr("src")) }
            }?.takeIf { it.isNotBlank() }
            val timeEl = post.selectFirst("time[data-timestamp], time[datetime], time")
            val epochMs = parseTimeElementMs(timeEl)
            val isPrivateReply = post.selectFirst(".privatereplyinfo") != null
            AnnouncementReply(
                postId = postId,
                subject = subject,
                authorName = authorName,
                authorAvatarUrl = avatarUrl,
                createdAtEpochMs = epochMs,
                createdText = if (epochMs > 0L) formatEpochMs(epochMs) else timeEl?.text()?.trim().orEmpty(),
                bodyHtml = bodyHtml,
                attachments = extractHtmlAttachments(post, baseUrl),
                parentPostId = parentPostId,
                isPrivateReply = isPrivateReply,
            )
        }

        return ParsedDiscussionDetail(
            bodyHtml = mainBodyHtml,
            bodyPreview = mainPreview,
            attachments = mainAttachments,
            replies = replies,
        )
    }

    private fun extractHtmlAttachments(post: Element, baseUrl: String): List<AnnouncementAttachment> {
        val results = mutableListOf<AnnouncementAttachment>()
        val seen = LinkedHashSet<String>()

        fun normalizeDedupKey(url: String): String =
            url.replace(Regex("(?i)([?&])forcedownload=1(&|$)"), "$1").trimEnd('?', '&')

        val links = post.select(""".attachments a[href*="pluginfile.php"], a[href*="mod_forum/attachment"]""")
        for (link in links) {
            val url = link.attr("abs:href").ifBlank { resolveUrl(baseUrl, link.attr("href")) }
            if (url.isBlank() || !seen.add(normalizeDedupKey(url))) continue
            val filename = link.text().trim()
                .ifBlank { url.substringAfterLast('/').substringBefore('?') }
                .ifBlank { "attachment" }
            results += AnnouncementAttachment(
                filename = filename,
                fileSize = 0L,
                fileUrl = url,
                mimeType = inferMimeType(filename),
            )
        }

        // Moodle 4.5 `forum_discussion_post.mustache` renders image attachments inside `.attachedimages > img`
        val attachedImages = post.select(""".attachedimages img[src*="pluginfile.php"], .attachedimages img[src*="mod_forum/attachment"]""")
        for (img in attachedImages) {
            val url = img.attr("abs:src").ifBlank { resolveUrl(baseUrl, img.attr("src")) }
            if (url.isBlank() || !seen.add(normalizeDedupKey(url))) continue
            val fromPath = runCatching {
                java.net.URLDecoder.decode(url.substringAfterLast('/').substringBefore('?'), "UTF-8")
            }.getOrDefault(url.substringAfterLast('/').substringBefore('?')).trim()
            val filename = fromPath.ifBlank { img.attr("alt").trim() }.ifBlank { "image" }
            results += AnnouncementAttachment(
                filename = filename,
                fileSize = 0L,
                fileUrl = url,
                mimeType = inferMimeType(filename),
            )
        }

        return results
    }

    private const val POST_BODY_SELECTOR =
        """[id^="post-content-"], .post-content-container, .post-message, .posting.fullpost, .posting"""

    fun extractPlainPreview(html: String, maxLength: Int = 200): String {
        if (html.isBlank()) return ""
        val doc = Jsoup.parseBodyFragment(html)
        doc.select("script, style").remove()
        val text = doc.body().text().replace(Regex("""\s+"""), " ").trim()
        return if (text.length > maxLength) text.substring(0, maxLength).trimEnd() + "…" else text
    }

    /**
     * Converts sanitized announcement HTML into structured native Compose blocks
     * (paragraphs, headings, bullet/numbered items, inline spans, links, and images).
     */
    fun parseHtmlBlocks(html: String, baseUrl: String = MoodleHttpClient.BASE_URL): List<HtmlBlock> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parseBodyFragment(html, baseUrl)
        doc.select("script, style, iframe, noscript").remove()

        val blocks = mutableListOf<HtmlBlock>()
        val pendingInline = mutableListOf<HtmlInlineSpan>()

        fun flushPendingParagraph() {
            val cleaned = normalizeSpans(pendingInline)
            if (cleaned.isNotEmpty()) {
                blocks.add(HtmlBlock.Paragraph(cleaned))
            }
            pendingInline.clear()
        }

        fun visitBlockContainer(parent: Element) {
            for (child in parent.childNodes()) {
                when (child) {
                    is TextNode -> {
                        val txt = child.text()
                        if (txt.isNotBlank()) {
                            pendingInline.addAll(splitTextWithAutoLinks(txt))
                        }
                    }
                    is Element -> {
                        val tag = child.tagName().lowercase()
                        when (tag) {
                            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                                flushPendingParagraph()
                                val level = tag.removePrefix("h").toIntOrNull() ?: 3
                                val spans = collectInlineSpans(child, baseUrl)
                                if (spans.isNotEmpty()) {
                                    blocks.add(HtmlBlock.Heading(level, spans))
                                }
                            }
                            "p", "div", "blockquote", "section", "article" -> {
                                flushPendingParagraph()
                                // If container has nested block children or images, recurse; else treat as paragraph
                                val hasBlockChildren = child.children().any { c ->
                                    c.tagName().lowercase() in setOf(
                                        "p", "div", "ul", "ol", "h1", "h2", "h3", "h4", "h5", "h6", "img", "blockquote", "table", "hr",
                                    )
                                }
                                if (hasBlockChildren) {
                                    visitBlockContainer(child)
                                    flushPendingParagraph()
                                } else {
                                    val spans = collectInlineSpans(child, baseUrl)
                                    if (spans.isNotEmpty()) {
                                        blocks.add(HtmlBlock.Paragraph(spans))
                                    }
                                }
                            }
                            "table" -> {
                                flushPendingParagraph()
                                val trElements = child.select("tr")
                                val parsedRows = mutableListOf<List<List<HtmlInlineSpan>>>()
                                var firstRowIsHeader = false
                                trElements.forEachIndexed { rowIdx, tr ->
                                    val cells = tr.select("> th, > td")
                                    if (cells.isEmpty()) return@forEachIndexed
                                    if (rowIdx == 0 && cells.all { it.tagName().equals("th", ignoreCase = true) }) {
                                        firstRowIsHeader = true
                                    }
                                    val rowSpans = cells.map { cell ->
                                        collectInlineSpans(cell, baseUrl).ifEmpty {
                                            val plain = cell.text().trim()
                                            if (plain.isNotEmpty()) listOf(HtmlInlineSpan.Plain(plain)) else emptyList()
                                        }
                                    }
                                    if (rowSpans.any { it.isNotEmpty() }) {
                                        parsedRows.add(rowSpans)
                                    }
                                }
                                if (parsedRows.isNotEmpty()) {
                                    blocks.add(HtmlBlock.Table(rows = parsedRows, hasHeaderRow = firstRowIsHeader))
                                }
                            }
                            "hr" -> {
                                flushPendingParagraph()
                                blocks.add(HtmlBlock.Divider)
                            }
                            "ul", "ol" -> {
                                flushPendingParagraph()
                                val isOrdered = tag == "ol"
                                child.select("> li").forEachIndexed { index, li ->
                                    val prefix = if (isOrdered) "${index + 1}." else "•"
                                    val spans = collectInlineSpans(li, baseUrl)
                                    if (spans.isNotEmpty()) {
                                        blocks.add(HtmlBlock.BulletItem(prefix, spans))
                                    }
                                    li.select("img").forEach { img ->
                                        val src = img.attr("abs:src").ifBlank { resolveUrl(baseUrl, img.attr("src")) }
                                        if (src.isNotBlank()) {
                                            blocks.add(HtmlBlock.Image(src, img.attr("alt").trim()))
                                        }
                                    }
                                }
                            }
                            "img" -> {
                                flushPendingParagraph()
                                val src = child.attr("abs:src").ifBlank { resolveUrl(baseUrl, child.attr("src")) }
                                if (src.isNotBlank()) {
                                    blocks.add(HtmlBlock.Image(src, child.attr("alt").trim()))
                                }
                            }
                            "br" -> {
                                pendingInline.add(HtmlInlineSpan.Plain("\n"))
                            }
                            else -> {
                                pendingInline.addAll(collectInlineSpans(child, baseUrl))
                            }
                        }
                    }
                }
            }
        }

        visitBlockContainer(doc.body())
        flushPendingParagraph()
        return blocks
    }

    private val autoLinkRegex = Regex(
        """(?i)(https?://[^\s<>"]+|www\.[^\s<>"]+|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,})""",
    )

    internal fun splitTextWithAutoLinks(text: String): List<HtmlInlineSpan> {
        if (text.isEmpty()) return emptyList()
        val spans = mutableListOf<HtmlInlineSpan>()
        var cursor = 0
        for (match in autoLinkRegex.findAll(text)) {
            val start = match.range.first
            if (start > cursor) {
                spans.add(HtmlInlineSpan.Plain(text.substring(cursor, start)))
            }
            var raw = match.value
            // Trim trailing sentence punctuation unless balanced parentheses
            var trailing = ""
            while (raw.isNotEmpty()) {
                val last = raw.last()
                val shouldStrip = when (last) {
                    '.', ',', ';', ':', '!', '?' -> true
                    ')' -> raw.count { it == ')' } > raw.count { it == '(' }
                    ']' -> raw.count { it == ']' } > raw.count { it == '[' }
                    else -> false
                }
                if (shouldStrip) {
                    trailing = last + trailing
                    raw = raw.dropLast(1)
                } else {
                    break
                }
            }
            if (raw.isNotEmpty()) {
                val targetUrl = when {
                    raw.startsWith("http://", ignoreCase = true) ||
                        raw.startsWith("https://", ignoreCase = true) -> raw
                    raw.startsWith("www.", ignoreCase = true) -> "https://$raw"
                    raw.contains("@") -> "mailto:$raw"
                    else -> raw
                }
                spans.add(HtmlInlineSpan.Link(text = raw, url = targetUrl))
            }
            if (trailing.isNotEmpty()) {
                spans.add(HtmlInlineSpan.Plain(trailing))
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            spans.add(HtmlInlineSpan.Plain(text.substring(cursor)))
        }
        return spans
    }

    private fun collectInlineSpans(element: Element, baseUrl: String): List<HtmlInlineSpan> {
        val spans = mutableListOf<HtmlInlineSpan>()
        fun walk(node: Node) {
            when (node) {
                is TextNode -> {
                    val t = node.text()
                    if (t.isNotEmpty()) spans.addAll(splitTextWithAutoLinks(t))
                }
                is Element -> {
                    when (node.tagName().lowercase()) {
                        "br" -> spans.add(HtmlInlineSpan.Plain("\n"))
                        "a" -> {
                            val rawHref = node.attr("href").trim()
                            val href = if (
                                rawHref.startsWith("mailto:", ignoreCase = true) ||
                                rawHref.startsWith("tel:", ignoreCase = true)
                            ) {
                                rawHref
                            } else {
                                node.attr("abs:href").ifBlank { resolveUrl(baseUrl, rawHref) }
                            }
                            val label = node.text().trim().ifBlank { href }
                            if (href.isNotBlank()) {
                                spans.add(HtmlInlineSpan.Link(label, href))
                            } else if (label.isNotBlank()) {
                                spans.addAll(splitTextWithAutoLinks(label))
                            }
                        }
                        "strong", "b" -> {
                            if (node.selectFirst("a") != null) {
                                node.childNodes().forEach(::walk)
                            } else {
                                val t = node.text()
                                if (t.isNotEmpty()) spans.add(HtmlInlineSpan.Bold(t))
                            }
                        }
                        "em", "i" -> {
                            if (node.selectFirst("a") != null) {
                                node.childNodes().forEach(::walk)
                            } else {
                                val t = node.text()
                                if (t.isNotEmpty()) spans.add(HtmlInlineSpan.Italic(t))
                            }
                        }
                        "code", "pre" -> {
                            val t = node.text()
                            if (t.isNotEmpty()) spans.add(HtmlInlineSpan.Code(t))
                        }
                        "img" -> Unit // Images are handled as top-level HtmlBlock.Image
                        else -> node.childNodes().forEach(::walk)
                    }
                }
            }
        }
        element.childNodes().forEach(::walk)
        return normalizeSpans(spans)
    }

    private fun normalizeSpans(raw: List<HtmlInlineSpan>): List<HtmlInlineSpan> {
        val result = raw.filter { span ->
            when (span) {
                is HtmlInlineSpan.Plain -> span.text.isNotEmpty()
                is HtmlInlineSpan.Bold -> span.text.isNotEmpty()
                is HtmlInlineSpan.Italic -> span.text.isNotEmpty()
                is HtmlInlineSpan.Code -> span.text.isNotEmpty()
                is HtmlInlineSpan.Link -> span.text.isNotEmpty()
            }
        }
        val combinedText = result.joinToString("") {
            when (it) {
                is HtmlInlineSpan.Plain -> it.text
                is HtmlInlineSpan.Bold -> it.text
                is HtmlInlineSpan.Italic -> it.text
                is HtmlInlineSpan.Code -> it.text
                is HtmlInlineSpan.Link -> it.text
            }
        }
        return if (combinedText.isBlank()) emptyList() else result
    }

    fun formatEpochMs(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        return runCatching {
            Instant.ofEpochMilli(epochMs).atZone(bguZoneId).format(displayDateFormatter)
        }.getOrDefault("")
    }

    fun inferMimeType(filename: String): String {
        return when (filename.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "zip" -> "application/zip"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "txt" -> "text/plain"
            "mp4" -> "video/mp4"
            else -> "application/octet-stream"
        }
    }

    private fun parseTimeElementMs(timeEl: Element?, fallbackText: String = ""): Long {
        if (timeEl != null) {
            val dataTs = timeEl.attr("data-timestamp").trim().toLongOrNull()
            if (dataTs != null && dataTs > 0L) {
                return dataTs * 1000L
            }
            val iso = timeEl.attr("datetime").trim()
            val text = timeEl.text().trim().ifBlank { fallbackText }
            return parseFlexibleTimestampMs(iso, text)
        }
        return parseFlexibleTimestampMs("", fallbackText)
    }

    private fun parseFlexibleTimestampMs(isoDatetime: String, displayText: String): Long {
        if (isoDatetime.isNotBlank()) {
            runCatching { OffsetDateTime.parse(isoDatetime).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
            runCatching { Instant.parse(isoDatetime).toEpochMilli() }.getOrNull()?.let { return it }
            isoDatetime.toLongOrNull()?.let { sec -> if (sec > 1_000_000_000L) return sec * 1000L }
        }
        val trimmed = displayText.trim()
        if (trimmed.isNotEmpty()) {
            for (fmt in htmlDateFormatters) {
                runCatching {
                    LocalDateTime.parse(trimmed, fmt).atZone(bguZoneId).toInstant().toEpochMilli()
                }.getOrNull()?.let { return it }
            }
        }
        return 0L
    }

    private fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
        val trimmed = relativeOrAbsolute.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        return runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrDefault(trimmed)
    }
}
