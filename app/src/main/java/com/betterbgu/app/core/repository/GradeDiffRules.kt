package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.CourseGradeItemEntity
import com.betterbgu.app.core.network.MoodleAnnouncementParsers
import kotlin.math.abs

enum class GradeNotificationKind {
    NEW_GRADE,
    GRADE_UPDATED,
    NEW_FEEDBACK,
}

data class GradeNotificationEvent(
    val courseId: Long,
    val courseName: String,
    val itemId: String,
    val itemName: String,
    val kind: GradeNotificationKind,
    val previousGradeText: String,
    val newGradeText: String,
    val percentageText: String,
    val feedbackPreview: String,
)

/**
 * Pure JVM grade diff engine for background Grade Update notifications.
 *
 * Anti-spam invariants:
 * - If a course has never synced grades before (`hasSyncedGradesBefore == false` and `existing.isEmpty()`),
 *   all current grades are seeded silently (0 notifications).
 * - Only visible leaf grade items (`!isHidden`, `itemType != "course"`, `itemType != "category"`)
 *   produce alerts so publishing 1 homework grade doesn't also spam "Course total updated".
 * - Numeric grades are compared by `gradeRaw` (within epsilon) when available so cosmetic
 *   formatting differences (`85` vs `85.00`) do not produce false alerts.
 */
object GradeDiffRules {

    private val emptyGradeMarkers = setOf("", "-", "–", "—", "empty", "n/a")

    fun diffCourseGrades(
        existing: List<CourseGradeItemEntity>,
        fetched: List<CourseGradeItemEntity>,
        hasSyncedGradesBefore: Boolean,
        fallbackCourseName: String = "",
    ): List<GradeNotificationEvent> {
        if (fetched.isEmpty()) return emptyList()
        if (!hasSyncedGradesBefore && existing.isEmpty()) {
            // Initial seed: baseline current grades silently without flooding the user.
            return emptyList()
        }

        val existingById = existing.associateBy { it.id }
        val existingByGradeItemId = existing
            .filter { it.gradeItemId > 0L }
            .associateBy { it.gradeItemId }

        val events = mutableListOf<GradeNotificationEvent>()

        for (item in fetched) {
            if (!isNotifiableLeafItem(item)) continue

            val prev = existingById[item.id]
                ?: item.gradeItemId.takeIf { it > 0L }?.let { existingByGradeItemId[it] }

            val prevHasGrade = prev != null && hasGradeValue(prev.gradeRaw, prev.gradeFormatted)
            val newHasGrade = hasGradeValue(item.gradeRaw, item.gradeFormatted)

            val prevFeedback = prev?.feedbackHtml?.let(::extractFeedbackPreview).orEmpty()
            val newFeedback = extractFeedbackPreview(item.feedbackHtml)

            val courseName = item.courseName.ifBlank { fallbackCourseName.ifBlank { prev?.courseName.orEmpty() } }
            val itemName = item.itemName.ifBlank { "Graded item" }
            val newGradeDisplay = formatGradeValue(item.gradeRaw, item.gradeFormatted)
            val prevGradeDisplay = prev?.let { formatGradeValue(it.gradeRaw, it.gradeFormatted) }.orEmpty()
            val pct = normalizeDisplayText(item.percentageFormatted)
                .takeIf { it.lowercase() !in emptyGradeMarkers }
                .orEmpty()

            when {
                newHasGrade && !prevHasGrade -> {
                    events += GradeNotificationEvent(
                        courseId = item.courseId,
                        courseName = courseName,
                        itemId = item.id,
                        itemName = itemName,
                        kind = GradeNotificationKind.NEW_GRADE,
                        previousGradeText = "",
                        newGradeText = newGradeDisplay,
                        percentageText = pct,
                        feedbackPreview = newFeedback,
                    )
                }

                prev != null && prevHasGrade && newHasGrade && didGradeChange(prev, item) -> {
                    events += GradeNotificationEvent(
                        courseId = item.courseId,
                        courseName = courseName,
                        itemId = item.id,
                        itemName = itemName,
                        kind = GradeNotificationKind.GRADE_UPDATED,
                        previousGradeText = prevGradeDisplay,
                        newGradeText = newGradeDisplay,
                        percentageText = pct,
                        feedbackPreview = newFeedback,
                    )
                }

                newFeedback.isNotBlank() && prevFeedback.isBlank() -> {
                    events += GradeNotificationEvent(
                        courseId = item.courseId,
                        courseName = courseName,
                        itemId = item.id,
                        itemName = itemName,
                        kind = GradeNotificationKind.NEW_FEEDBACK,
                        previousGradeText = prevGradeDisplay,
                        newGradeText = newGradeDisplay,
                        percentageText = pct,
                        feedbackPreview = newFeedback,
                    )
                }
            }
        }

        return events
    }

    fun isNotifiableLeafItem(item: CourseGradeItemEntity): Boolean {
        if (item.isHidden) return false
        val type = item.itemType.trim().lowercase()
        return type != "course" && type != "category"
    }

    fun hasGradeValue(gradeRaw: Double?, gradeFormatted: String): Boolean {
        if (gradeRaw != null) return true
        val cleaned = normalizeDisplayText(gradeFormatted).lowercase()
        return cleaned !in emptyGradeMarkers
    }

    fun formatGradeValue(gradeRaw: Double?, gradeFormatted: String): String {
        val cleaned = normalizeDisplayText(gradeFormatted)
        if (cleaned.lowercase() !in emptyGradeMarkers) return cleaned
        if (gradeRaw != null) {
            return if (abs(gradeRaw - gradeRaw.toLong().toDouble()) < 1e-4) {
                gradeRaw.toLong().toString()
            } else {
                String.format(java.util.Locale.US, "%.2f", gradeRaw).trimEnd('0').trimEnd('.')
            }
        }
        return ""
    }

    fun formatEventSummaryLine(event: GradeNotificationEvent): String = when (event.kind) {
        GradeNotificationKind.NEW_GRADE -> {
            val pctSuffix = if (event.percentageText.isNotBlank() && !event.newGradeText.contains("%")) {
                " (${event.percentageText})"
            } else {
                ""
            }
            "${event.itemName}: ${event.newGradeText}$pctSuffix"
        }
        GradeNotificationKind.GRADE_UPDATED -> {
            "${event.itemName} updated: ${event.previousGradeText} → ${event.newGradeText}"
        }
        GradeNotificationKind.NEW_FEEDBACK -> {
            if (event.feedbackPreview.isNotBlank()) {
                "Feedback on ${event.itemName}: ${event.feedbackPreview}"
            } else {
                "New feedback on ${event.itemName}"
            }
        }
    }

    private fun didGradeChange(
        prev: CourseGradeItemEntity,
        next: CourseGradeItemEntity,
    ): Boolean {
        if (prev.gradeRaw != null && next.gradeRaw != null) {
            return abs(prev.gradeRaw - next.gradeRaw) > 1e-4
        }
        val prevText = normalizeDisplayText(prev.gradeFormatted)
        val nextText = normalizeDisplayText(next.gradeFormatted)
        return prevText != nextText
    }

    private fun extractFeedbackPreview(feedbackHtml: String): String {
        if (feedbackHtml.isBlank()) return ""
        return MoodleAnnouncementParsers.extractPlainPreview(feedbackHtml, maxLength = 180)
            .replace('\u00A0', ' ')
            .trim()
    }

    private fun normalizeDisplayText(raw: String): String {
        return raw.replace('\u00A0', ' ').trim()
    }
}
