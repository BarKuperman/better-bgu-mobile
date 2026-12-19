package com.betterbgu.app.core.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

data class ParsedSiteInfo(
    val userId: Long,
    val username: String,
    val fullName: String,
    val release: String,
    val version: String,
)

data class ParsedAssignment(
    val assignId: Long,
    val cmId: Long,
    val courseId: Long,
    val courseName: String,
    val name: String,
    val introHtml: String,
    val activityHtml: String,
    val dueDateMs: Long,
    val allowSubmissionsFromMs: Long,
    val cutoffDateMs: Long,
    val maxGrade: Int,
    val isTeamSubmission: Boolean,
    val noSubmissions: Boolean,
    val introAttachments: List<AnnouncementAttachment>,
    val assignUrl: String,
)

data class ParsedAssignmentStatus(
    val submissionStatus: String,
    val gradingStatus: String,
    val isGraded: Boolean,
    val isLocked: Boolean,
    val extensionDueDateMs: Long,
    val submittedAtMs: Long,
    val submittedFiles: List<AnnouncementAttachment>,
    val submittedTextHtml: String,
    val gradeForDisplay: String,
    val gradedAtMs: Long,
    val feedbackCommentHtml: String,
    val feedbackFiles: List<AnnouncementAttachment>,
    val activityHtml: String,
    val extraIntroAttachments: List<AnnouncementAttachment>,
)

data class ParsedGradeItem(
    val id: String,
    val gradeItemId: Long,
    val courseId: Long,
    val courseName: String,
    val itemName: String,
    val itemType: String,
    val itemModule: String,
    val cmId: Long,
    val categoryId: Long,
    val categoryName: String,
    val sortOrder: Int,
    val gradeRaw: Double?,
    val gradeFormatted: String,
    val gradeMin: Double?,
    val gradeMax: Double?,
    val rangeFormatted: String,
    val percentageFormatted: String,
    val letterGradeFormatted: String,
    val weightFormatted: String,
    val averageFormatted: String,
    val feedbackHtml: String,
    val isHidden: Boolean,
    val isLocked: Boolean,
)

data class ParsedCourseGradeOverview(
    val courseId: Long,
    val gradeFormatted: String,
    val rawGrade: String,
    val rank: Int?,
)

enum class AssignmentDisplayState {
    GRADED,
    SUBMITTED,
    DRAFT,
    DUE_SOON,
    OVERDUE,
    UPCOMING,
    NO_DUE_DATE,
}

/**
 * Pure JVM parsers for Moodle 4.5 (`MOODLE_405_STABLE`) Assignments (`mod_assign`)
 * and Grades (`gradereport_user`, `gradereport_overview`, `core_webservice_get_site_info`),
 * plus Boost HTML fallback parsers and deadline classification helpers.
 */
object MoodleAssignmentsGradesParsers {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val bguZoneId: ZoneId = runCatching { ZoneId.of("Asia/Jerusalem") }.getOrElse { ZoneId.of("UTC") }
    private val dueDateFormatter = DateTimeFormatter.ofPattern("EEE, d MMM · HH:mm", Locale.ENGLISH)
    private val shortDateFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm", Locale.US)

    const val DUE_SOON_WINDOW_MS = 48L * 60L * 60L * 1000L

    fun parseSiteInfoJson(rawJson: String): ParsedSiteInfo? {
        val obj = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val userId = obj.longField("userid") ?: return null
        return ParsedSiteInfo(
            userId = userId,
            username = obj.strField("username").orEmpty().trim(),
            fullName = obj.strField("fullname").orEmpty().trim(),
            release = obj.strField("release").orEmpty().trim(),
            version = obj.strField("version").orEmpty().trim(),
        )
    }

    /**
     * Parses `mod_assign_get_assignments` JSON (`courses[].assignments[]`).
     * Verified against `mod/assign/externallib.php` on `MOODLE_405_STABLE`.
     */
    fun parseAssignmentsByCoursesJson(
        rawJson: String,
        baseUrl: String = MoodleHttpClient.BASE_URL,
        requestedCourseIds: List<Long>,
    ): Map<Long, List<ParsedAssignment>> {
        val response = DeadlineResponse(
            rawJson = rawJson,
            field = "courses",
            requestedIds = requestedCourseIds,
            allowModuleAccessWarnings = true,
        )
        val normalizedBase = baseUrl.trimEnd('/')
        val byCourse = mutableMapOf<Long, List<ParsedAssignment>>()
        val seenIds = mutableSetOf<Long>()

        for (courseEl in response.rows) {
            val courseObj = courseEl as? JsonObject ?: throw IncompleteDeadlineResponse("invalid_course_row")
            val courseId = courseObj.deadlineId("id", "invalid_course_row")
            if (courseId !in requestedCourseIds || courseId in byCourse) {
                throw IncompleteDeadlineResponse("unexpected_course_row")
            }
            if (courseId !in response.eligibleCourses) continue
            val courseName = cleanHtmlText(courseObj.strField("fullname").orEmpty())
            val assignments = courseObj["assignments"] as? JsonArray
                ?: throw IncompleteDeadlineResponse("missing_assignments_array")
            // Only an explicit course with an assignments array authorizes replacement.
            val results = mutableListOf<ParsedAssignment>()
            byCourse[courseId] = results
            for (assignEl in assignments) {
                val obj = assignEl as? JsonObject ?: throw IncompleteDeadlineResponse("invalid_assignment_row")
                val assignId = obj.deadlineId("id", "invalid_assignment_row")
                if (!seenIds.add(assignId) || ("course" in obj && obj.deadlineId("course", "invalid_assignment_row") != courseId)) {
                    throw IncompleteDeadlineResponse("invalid_assignment_row")
                }
                val cmId = obj.longField("cmid") ?: 0L
                val name = cleanHtmlText(obj.strField("name").orEmpty()).ifBlank { "Assignment #$assignId" }
                val introHtml = obj.strField("intro").orEmpty().trim()
                val activityHtml = obj.strField("activity").orEmpty().trim()
                val dueSec = obj.longField("duedate") ?: 0L
                val allowSec = obj.longField("allowsubmissionsfromdate") ?: 0L
                val cutoffSec = obj.longField("cutoffdate") ?: 0L
                val maxGrade = obj.intField("grade") ?: 0
                val isTeam = (obj.intField("teamsubmission") ?: 0) != 0
                val noSubmissions = (obj.intField("nosubmissions") ?: 0) != 0

                val introAttachments = mergeAttachments(
                    parseExternalFilesArray(obj["introattachments"] as? JsonArray),
                    parseExternalFilesArray(obj["activityattachments"] as? JsonArray),
                )

                val assignUrl = if (cmId > 0L) {
                    "$normalizedBase/mod/assign/view.php?id=$cmId"
                } else {
                    "$normalizedBase/course/view.php?id=$courseId"
                }

                results += ParsedAssignment(
                    assignId = assignId,
                    cmId = cmId,
                    courseId = courseId,
                    courseName = courseName,
                    name = name,
                    introHtml = introHtml,
                    activityHtml = activityHtml,
                    dueDateMs = if (dueSec > 0L) dueSec * 1000L else 0L,
                    allowSubmissionsFromMs = if (allowSec > 0L) allowSec * 1000L else 0L,
                    cutoffDateMs = if (cutoffSec > 0L) cutoffSec * 1000L else 0L,
                    maxGrade = maxGrade,
                    isTeamSubmission = isTeam,
                    noSubmissions = noSubmissions,
                    introAttachments = introAttachments,
                    assignUrl = assignUrl,
                )
            }
        }
        return byCourse
    }

    /**
     * Parses `mod_assign_get_submission_status` JSON.
     * Handles both individual (`submission`) and group (`teamsubmission`) submissions,
     * extension overrides, submitted files/online text, and grader feedback comments/files.
     */
    fun parseSubmissionStatusJson(rawJson: String): ParsedAssignmentStatus {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyAssignmentStatus()

        val lastAttempt = root["lastattempt"] as? JsonObject
        val teamSub = lastAttempt?.get("teamsubmission") as? JsonObject
        val indSub = lastAttempt?.get("submission") as? JsonObject
        val activeSub = teamSub ?: indSub

        val submissionStatus = activeSub?.strField("status")?.trim()?.lowercase(Locale.US)
            ?.takeIf { it.isNotBlank() }
            ?: "new"
        val gradingStatus = lastAttempt?.strField("gradingstatus")?.trim()?.lowercase(Locale.US)
            ?: activeSub?.strField("gradingstatus")?.trim()?.lowercase(Locale.US)
            ?: "notgraded"
        val isGraded = lastAttempt?.boolField("graded") == true || gradingStatus == "graded"
        val isLocked = lastAttempt?.boolField("locked") == true
        val extSec = lastAttempt?.longField("extensionduedate") ?: 0L
        val subModSec = activeSub?.longField("timemodified") ?: 0L

        val (submittedFiles, submittedTextHtml) = extractPluginsFilesAndText(activeSub?.get("plugins") as? JsonArray)

        val feedbackObj = root["feedback"] as? JsonObject
        val rawGradeDisplay = feedbackObj?.strField("gradefordisplay").orEmpty()
        val gradeForDisplay = cleanHtmlText(rawGradeDisplay)
        val gradedSec = feedbackObj?.longField("gradeddate") ?: 0L
        val (feedbackFiles, feedbackCommentHtml) = extractPluginsFilesAndText(feedbackObj?.get("plugins") as? JsonArray)

        val assignData = root["assignmentdata"] as? JsonObject
        val activityHtml = assignData?.strField("activity").orEmpty().trim()
        val assignDataAttachments = assignData?.get("attachments") as? JsonObject
        val extraIntroAttachments = mergeAttachments(
            parseExternalFilesArray(assignDataAttachments?.get("intro") as? JsonArray),
            parseExternalFilesArray(assignDataAttachments?.get("activity") as? JsonArray),
        )

        return ParsedAssignmentStatus(
            submissionStatus = submissionStatus,
            gradingStatus = gradingStatus,
            isGraded = isGraded,
            isLocked = isLocked,
            extensionDueDateMs = if (extSec > 0L) extSec * 1000L else 0L,
            submittedAtMs = if (subModSec > 0L) subModSec * 1000L else 0L,
            submittedFiles = submittedFiles,
            submittedTextHtml = submittedTextHtml,
            gradeForDisplay = gradeForDisplay,
            gradedAtMs = if (gradedSec > 0L) gradedSec * 1000L else 0L,
            feedbackCommentHtml = feedbackCommentHtml,
            feedbackFiles = feedbackFiles,
            activityHtml = activityHtml,
            extraIntroAttachments = extraIntroAttachments,
        )
    }

    /**
     * Parses `gradereport_user_get_grade_items` JSON (`usergrades[0].gradeitems[]`).
     * Verified against `grade/report/user/classes/external/user.php` on `MOODLE_405_STABLE`.
     */
    fun parseCourseGradeItemsJson(
        rawJson: String,
        courseId: Long,
        courseName: String,
    ): List<ParsedGradeItem> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        val userGrades = root["usergrades"] as? JsonArray ?: return emptyList()
        val firstUser = userGrades.firstOrNull() as? JsonObject ?: return emptyList()
        val itemsArray = firstUser["gradeitems"] as? JsonArray ?: return emptyList()

        // First pass: map categoryId -> readable category name from category summary rows
        val categoryNames = mutableMapOf<Long, String>()
        for (el in itemsArray) {
            val obj = el as? JsonObject ?: continue
            val itemType = obj.strField("itemtype").orEmpty().lowercase(Locale.US)
            if (itemType == "category") {
                val catId = obj.longField("iteminstance") ?: obj.longField("categoryid") ?: continue
                val cleanName = cleanGradeItemName(obj.strField("itemname").orEmpty(), itemType)
                if (cleanName.isNotBlank()) {
                    categoryNames[catId] = cleanName
                }
            }
        }

        val results = mutableListOf<ParsedGradeItem>()
        itemsArray.forEachIndexed { idx, el ->
            val obj = el as? JsonObject ?: return@forEachIndexed
            val gradeItemId = obj.longField("id") ?: return@forEachIndexed
            val itemType = obj.strField("itemtype").orEmpty().lowercase(Locale.US).ifBlank { "mod" }
            val itemModule = obj.strField("itemmodule").orEmpty().lowercase(Locale.US)
            val cmId = obj.longField("cmid") ?: 0L
            val categoryId = if (itemType == "category") {
                obj.longField("iteminstance") ?: obj.longField("categoryid") ?: 0L
            } else {
                obj.longField("categoryid") ?: 0L
            }

            val itemName = cleanGradeItemName(obj.strField("itemname").orEmpty(), itemType)
            val catName = when (itemType) {
                "course" -> "Course total"
                "category" -> itemName
                else -> categoryNames[categoryId].orEmpty()
            }

            val gradeRaw = obj.doubleField("graderaw")
            val gradeMin = obj.doubleField("grademin")
            val gradeMax = obj.doubleField("grademax")
            val gradeFormatted = cleanHtmlText(obj.strField("gradeformatted").orEmpty())
            val rangeFormatted = cleanHtmlText(obj.strField("rangeformatted").orEmpty())
            val percentageFormatted = cleanHtmlText(obj.strField("percentageformatted").orEmpty())
            val letterFormatted = cleanHtmlText(obj.strField("lettergradeformatted").orEmpty())
            val weightFormatted = cleanHtmlText(obj.strField("weightformatted").orEmpty())
            val averageFormatted = cleanHtmlText(obj.strField("averageformatted").orEmpty())
            val feedbackHtml = obj.strField("feedback").orEmpty().trim()
            val isHidden = obj.boolField("gradeishidden") == true
            val isLocked = obj.boolField("gradeislocked") == true || obj.boolField("locked") == true

            results += ParsedGradeItem(
                id = "$courseId:$gradeItemId",
                gradeItemId = gradeItemId,
                courseId = courseId,
                courseName = courseName,
                itemName = itemName,
                itemType = itemType,
                itemModule = itemModule,
                cmId = cmId,
                categoryId = categoryId,
                categoryName = catName,
                sortOrder = idx,
                gradeRaw = gradeRaw,
                gradeFormatted = gradeFormatted,
                gradeMin = gradeMin,
                gradeMax = gradeMax,
                rangeFormatted = rangeFormatted,
                percentageFormatted = percentageFormatted,
                letterGradeFormatted = letterFormatted,
                weightFormatted = weightFormatted,
                averageFormatted = averageFormatted,
                feedbackHtml = feedbackHtml,
                isHidden = isHidden,
                isLocked = isLocked,
            )
        }
        return results
    }

    /**
     * Parses `gradereport_overview_get_course_grades` JSON (`grades[]`).
     */
    fun parseOverviewCourseGradesJson(rawJson: String): List<ParsedCourseGradeOverview> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        val grades = root["grades"] as? JsonArray ?: return emptyList()
        return grades.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val courseId = obj.longField("courseid") ?: return@mapNotNull null
            val gradeFormatted = cleanHtmlText(obj.strField("grade").orEmpty())
            val rawGrade = obj.strField("rawgrade").orEmpty().trim()
            val rank = obj.intField("rank")
            ParsedCourseGradeOverview(
                courseId = courseId,
                gradeFormatted = gradeFormatted,
                rawGrade = rawGrade,
                rank = rank,
            )
        }
    }

    /**
     * HTML fallback: discovers assignments from `/course/view.php?id=<courseId>`.
     */
    fun parseCourseAssignmentsFromHtml(
        html: String,
        baseUrl: String,
        courseId: Long,
        courseName: String,
    ): List<ParsedAssignment> {
        val doc = Jsoup.parse(html, baseUrl)
        val anchors = doc.select("""li.activity.modtype_assign a[href*="mod/assign/view.php"]""")
        val seen = mutableSetOf<Long>()
        val results = mutableListOf<ParsedAssignment>()

        for (anchor in anchors) {
            val href = anchor.absUrl("href").ifBlank { resolveUrl(baseUrl, anchor.attr("href")) }
            val cmId = MoodleParsers.extractQueryParam(href, "id")?.toLongOrNull() ?: continue
            if (!seen.add(cmId)) continue
            val name = anchor.selectFirst(".instancename")?.let { inst ->
                inst.clone().apply { select(".accesshide").remove() }.text()
            }?.trim()?.ifBlank { anchor.text().trim() }.orEmpty().ifBlank { "Assignment #$cmId" }

            results += ParsedAssignment(
                assignId = -cmId, // Stable negative key when HTML fallback lacks Moodle's internal assignId
                cmId = cmId,
                courseId = courseId,
                courseName = courseName,
                name = name,
                introHtml = "",
                activityHtml = "",
                dueDateMs = 0L,
                allowSubmissionsFromMs = 0L,
                cutoffDateMs = 0L,
                maxGrade = 0,
                isTeamSubmission = false,
                noSubmissions = false,
                introAttachments = emptyList(),
                assignUrl = href,
            )
        }
        return results
    }

    /**
     * HTML fallback: parses submission status, attachments, and grade/feedback from `/mod/assign/view.php?id=<cmId>`.
     */
    fun parseAssignmentDetailFromHtml(
        html: String,
        baseUrl: String,
    ): ParsedAssignmentStatus {
        val doc = Jsoup.parse(html, baseUrl)
        val statusTableText = doc.select(".submissionstatustable td, .submissionstatustable th")
            .joinToString(" ") { it.text().trim() }
            .lowercase(Locale.US)

        val submissionStatus = when {
            statusTableText.contains("submitted for grading") || statusTableText.contains("הוגש למתן ציון") -> "submitted"
            statusTableText.contains("draft") || statusTableText.contains("טיוטה") -> "draft"
            else -> "new"
        }
        val isGraded = statusTableText.contains("graded") && !statusTableText.contains("not graded") ||
            statusTableText.contains("ניתן ציון")

        val introAttachments = doc.select(""".activity-description a[href*="pluginfile.php"], #intro a[href*="pluginfile.php"]""")
            .mapNotNull { link ->
                val url = link.absUrl("href").ifBlank { resolveUrl(baseUrl, link.attr("href")) }
                if (url.isBlank()) return@mapNotNull null
                val filename = link.text().trim().ifBlank { url.substringAfterLast('/').substringBefore('?') }
                AnnouncementAttachment(
                    filename = filename,
                    fileUrl = url,
                    mimeType = MoodleAnnouncementParsers.inferMimeType(filename),
                )
            }

        val submittedFiles = doc.select(""".submissionstatustable a[href*="assignsubmission_file"]""")
            .mapNotNull { link ->
                val url = link.absUrl("href").ifBlank { resolveUrl(baseUrl, link.attr("href")) }
                if (url.isBlank()) return@mapNotNull null
                val filename = link.text().trim().ifBlank { url.substringAfterLast('/').substringBefore('?') }
                AnnouncementAttachment(
                    filename = filename,
                    fileUrl = url,
                    mimeType = MoodleAnnouncementParsers.inferMimeType(filename),
                )
            }

        val feedbackFiles = doc.select(""".feedbacktable a[href*="assignfeedback_file"]""")
            .mapNotNull { link ->
                val url = link.absUrl("href").ifBlank { resolveUrl(baseUrl, link.attr("href")) }
                if (url.isBlank()) return@mapNotNull null
                val filename = link.text().trim().ifBlank { url.substringAfterLast('/').substringBefore('?') }
                AnnouncementAttachment(
                    filename = filename,
                    fileUrl = url,
                    mimeType = MoodleAnnouncementParsers.inferMimeType(filename),
                )
            }

        val gradeCell = doc.selectFirst(".feedbacktable td.cell.c1")?.text()?.trim().orEmpty()
        val feedbackHtml = doc.selectFirst(".feedbacktable .assignfeedback_comments")?.html()?.trim().orEmpty()

        return ParsedAssignmentStatus(
            submissionStatus = submissionStatus,
            gradingStatus = if (isGraded) "graded" else "notgraded",
            isGraded = isGraded,
            isLocked = false,
            extensionDueDateMs = 0L,
            submittedAtMs = 0L,
            submittedFiles = submittedFiles,
            submittedTextHtml = "",
            gradeForDisplay = gradeCell,
            gradedAtMs = 0L,
            feedbackCommentHtml = feedbackHtml,
            feedbackFiles = feedbackFiles,
            activityHtml = doc.selectFirst(".activity-description, #intro")?.html()?.trim().orEmpty(),
            extraIntroAttachments = introAttachments,
        )
    }

    /**
     * HTML fallback: parses `/grade/report/user/index.php?id=<courseId>` Boost `table.user-grade`.
     */
    fun parseCourseGradesFromHtml(
        html: String,
        courseId: Long,
        courseName: String,
    ): List<ParsedGradeItem> {
        val doc = Jsoup.parse(html)
        val rows = doc.select("table.user-grade tbody tr")
        val results = mutableListOf<ParsedGradeItem>()
        var currentCategory = ""

        rows.forEachIndexed { idx, row ->
            val headerCell = row.selectFirst("th.column-itemname") ?: return@forEachIndexed
            val isCategoryHeader = headerCell.hasClass("category") && row.selectFirst("td.column-grade") == null
            if (isCategoryHeader) {
                currentCategory = headerCell.text().trim()
                return@forEachIndexed
            }

            val isCourseTotal = headerCell.hasClass("course") ||
                headerCell.text().contains("course total", ignoreCase = true) ||
                headerCell.text().contains("ציון סופי", ignoreCase = true)
            val isCategoryTotal = headerCell.hasClass("baggt") || headerCell.hasClass("categoryitem")
            val itemType = when {
                isCourseTotal -> "course"
                isCategoryTotal -> "category"
                else -> "mod"
            }

            val itemName = headerCell.text().trim().ifBlank { if (isCourseTotal) "Course total" else "Item #$idx" }
            val gradeFormatted = row.selectFirst("td.column-grade")?.text()?.trim().orEmpty()
            val rangeFormatted = row.selectFirst("td.column-range")?.text()?.trim().orEmpty()
            val percentageFormatted = row.selectFirst("td.column-percentage")?.text()?.trim().orEmpty()
            val weightFormatted = row.selectFirst("td.column-weight")?.text()?.trim().orEmpty()
            val letterFormatted = row.selectFirst("td.column-lettergrade")?.text()?.trim().orEmpty()
            val averageFormatted = row.selectFirst("td.column-average")?.text()?.trim().orEmpty()
            val feedbackHtml = row.selectFirst("td.column-feedback")?.html()?.trim().orEmpty()
            val cmId = headerCell.selectFirst("a[href*=\"view.php\"]")?.attr("href")
                ?.let { MoodleParsers.extractQueryParam(it, "id")?.toLongOrNull() } ?: 0L

            val syntheticId = -(idx + 1L)
            results += ParsedGradeItem(
                id = "$courseId:$syntheticId",
                gradeItemId = syntheticId,
                courseId = courseId,
                courseName = courseName,
                itemName = itemName,
                itemType = itemType,
                itemModule = "",
                cmId = cmId,
                categoryId = 0L,
                categoryName = if (isCourseTotal) "Course total" else currentCategory,
                sortOrder = idx,
                gradeRaw = gradeFormatted.replace(",", ".").toDoubleOrNull(),
                gradeFormatted = gradeFormatted,
                gradeMin = null,
                gradeMax = null,
                rangeFormatted = rangeFormatted,
                percentageFormatted = percentageFormatted,
                letterGradeFormatted = letterFormatted,
                weightFormatted = weightFormatted,
                averageFormatted = averageFormatted,
                feedbackHtml = feedbackHtml,
                isHidden = false,
                isLocked = false,
            )
        }
        return results
    }

    fun effectiveDueDateMs(dueDateMs: Long, extensionDueDateMs: Long): Long {
        return if (extensionDueDateMs > 0L) extensionDueDateMs else dueDateMs
    }

    fun classifyAssignmentState(
        submissionStatus: String,
        isGraded: Boolean,
        gradeForDisplay: String,
        dueDateMs: Long,
        extensionDueDateMs: Long,
        nowMs: Long,
    ): AssignmentDisplayState {
        if (isGraded || gradeForDisplay.isNotBlank() && gradeForDisplay != "-") {
            return AssignmentDisplayState.GRADED
        }
        if (submissionStatus.equals("submitted", ignoreCase = true)) {
            return AssignmentDisplayState.SUBMITTED
        }
        val effectiveDue = effectiveDueDateMs(dueDateMs, extensionDueDateMs)
        if (effectiveDue <= 0L) {
            return if (submissionStatus.equals("draft", ignoreCase = true)) {
                AssignmentDisplayState.DRAFT
            } else {
                AssignmentDisplayState.NO_DUE_DATE
            }
        }
        val delta = effectiveDue - nowMs
        return when {
            delta < 0L -> AssignmentDisplayState.OVERDUE
            delta <= DUE_SOON_WINDOW_MS -> AssignmentDisplayState.DUE_SOON
            submissionStatus.equals("draft", ignoreCase = true) -> AssignmentDisplayState.DRAFT
            else -> AssignmentDisplayState.UPCOMING
        }
    }

    fun formatDueDate(epochMs: Long): String {
        if (epochMs <= 0L) return "No due date"
        return runCatching {
            Instant.ofEpochMilli(epochMs).atZone(bguZoneId).format(dueDateFormatter)
        }.getOrDefault("")
    }

    fun formatShortDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        return runCatching {
            Instant.ofEpochMilli(epochMs).atZone(bguZoneId).format(shortDateFormatter)
        }.getOrDefault("")
    }

    fun formatDueCountdown(
        dueDateMs: Long,
        extensionDueDateMs: Long,
        nowMs: Long,
    ): String {
        val effective = effectiveDueDateMs(dueDateMs, extensionDueDateMs)
        if (effective <= 0L) return "No deadline"
        val deltaMs = effective - nowMs
        val absMinutes = abs(deltaMs) / 60_000L
        val days = absMinutes / (60L * 24L)
        val hours = (absMinutes % (60L * 24L)) / 60L
        val mins = absMinutes % 60L
        val duration = when {
            days > 0L && hours > 0L -> "${days}d ${hours}h"
            days > 0L -> "${days}d"
            hours > 0L && mins > 0L -> "${hours}h ${mins}m"
            hours > 0L -> "${hours}h"
            else -> "${mins.coerceAtLeast(1L)}m"
        }
        return if (deltaMs >= 0L) "Due in $duration" else "Overdue by $duration"
    }

    fun extractNumericPercentage(
        percentageFormatted: String,
        gradeRaw: Double?,
        gradeMin: Double?,
        gradeMax: Double?,
    ): Float? {
        val fromPct = Regex("""(\d+(?:[.,]\d+)?)""").find(percentageFormatted)
            ?.groupValues?.getOrNull(1)
            ?.replace(',', '.')
            ?.toFloatOrNull()
        if (fromPct != null) return fromPct.coerceIn(0f, 100f)
        if (gradeRaw != null && gradeMax != null) {
            val min = gradeMin ?: 0.0
            val span = gradeMax - min
            if (span > 0.0) {
                return (((gradeRaw - min) / span) * 100.0).toFloat().coerceIn(0f, 100f)
            }
        }
        return null
    }

    private fun extractPluginsFilesAndText(plugins: JsonArray?): Pair<List<AnnouncementAttachment>, String> {
        if (plugins == null) return emptyList<AnnouncementAttachment>() to ""
        val files = mutableListOf<AnnouncementAttachment>()
        val textParts = mutableListOf<String>()

        for (pluginEl in plugins) {
            val pluginObj = pluginEl as? JsonObject ?: continue
            val fileAreas = pluginObj["fileareas"] as? JsonArray
            if (fileAreas != null) {
                for (areaEl in fileAreas) {
                    val areaObj = areaEl as? JsonObject ?: continue
                    files += parseExternalFilesArray(areaObj["files"] as? JsonArray)
                }
            }
            val editorFields = pluginObj["editorfields"] as? JsonArray
            if (editorFields != null) {
                for (fieldEl in editorFields) {
                    val fieldObj = fieldEl as? JsonObject ?: continue
                    val text = fieldObj.strField("text").orEmpty().trim()
                    if (text.isNotBlank()) {
                        textParts += text
                    }
                }
            }
        }
        return deduplicateAttachments(files) to textParts.joinToString("\n")
    }

    private fun parseExternalFilesArray(array: JsonArray?): List<AnnouncementAttachment> {
        if (array == null) return emptyList()
        return array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val url = obj.strField("fileurl")?.trim()
                ?: obj.strField("url")?.trim()
                ?: return@mapNotNull null
            if (url.isBlank()) return@mapNotNull null
            val filename = obj.strField("filename")?.trim()
                ?.ifBlank { url.substringAfterLast('/').substringBefore('?') }
                ?: "file"
            val size = obj.longField("filesize") ?: 0L
            val mime = obj.strField("mimetype")?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: MoodleAnnouncementParsers.inferMimeType(filename)
            AnnouncementAttachment(
                filename = filename,
                fileSize = size.coerceAtLeast(0L),
                fileUrl = url,
                mimeType = mime,
            )
        }
    }

    private fun mergeAttachments(
        first: List<AnnouncementAttachment>,
        second: List<AnnouncementAttachment>,
    ): List<AnnouncementAttachment> = deduplicateAttachments(first + second)

    private fun deduplicateAttachments(list: List<AnnouncementAttachment>): List<AnnouncementAttachment> {
        val seen = LinkedHashSet<String>()
        return list.filter { att ->
            val key = att.fileUrl.substringBefore('?') + "|" + att.filename
            seen.add(key)
        }
    }

    private fun cleanGradeItemName(raw: String, itemType: String): String {
        val cleaned = cleanHtmlText(raw)
        return when {
            cleaned.isNotBlank() -> cleaned
            itemType == "course" -> "Course total"
            itemType == "category" -> "Category total"
            else -> "Grade item"
        }
    }

    private fun cleanHtmlText(raw: String): String {
        if (raw.isBlank()) return ""
        return Jsoup.parse(raw).text().replace(Regex("""\s+"""), " ").trim()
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

    private fun emptyAssignmentStatus() = ParsedAssignmentStatus(
        submissionStatus = "new",
        gradingStatus = "notgraded",
        isGraded = false,
        isLocked = false,
        extensionDueDateMs = 0L,
        submittedAtMs = 0L,
        submittedFiles = emptyList(),
        submittedTextHtml = "",
        gradeForDisplay = "",
        gradedAtMs = 0L,
        feedbackCommentHtml = "",
        feedbackFiles = emptyList(),
        activityHtml = "",
        extraIntroAttachments = emptyList(),
    )

    private fun JsonObject.strField(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.longField(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.intField(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.doubleField(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.boolField(key: String): Boolean? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.booleanOrNull ?: prim.intOrNull?.let { it != 0 }
    }
}
