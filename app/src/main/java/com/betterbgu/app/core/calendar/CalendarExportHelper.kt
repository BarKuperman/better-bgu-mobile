package com.betterbgu.app.core.calendar

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.core.content.FileProvider
import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.QuizEntity
import com.betterbgu.app.core.database.ZoomMeetingEntity
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.network.MoodleQuizParsers
import com.betterbgu.app.core.network.MoodleZoomParsers
import com.betterbgu.app.core.network.QuizDisplayState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class CalendarEventSpec(
    val uid: String,
    val title: String,
    val description: String,
    val startMs: Long,
    val endMs: Long,
    val url: String,
)

/**
 * Pure Kotlin RFC 5545 `.ics` builder and event formatter for Moodle assignments and quizzes.
 */
object IcsCalendarBuilder {
    const val EVENT_DURATION_MS: Long = 30L * 60L * 1000L

    fun buildEventSpec(assignment: AssignmentEntity): CalendarEventSpec? {
        val dueMs = assignment.effectiveDueDateMs
        if (dueMs <= 0L) return null

        val courseName = assignment.courseName.trim()
        val title = if (courseName.isNotBlank()) {
            "${assignment.name.trim()} — $courseName"
        } else {
            assignment.name.trim()
        }

        val dueFormatted = MoodleAssignmentsGradesParsers.formatDueDate(dueMs)
        val descLines = buildList {
            if (courseName.isNotBlank()) add("Course: $courseName")
            if (assignment.extensionDueDateMs > 0L) {
                add("Extended due date: $dueFormatted")
            } else {
                add("Due date: $dueFormatted")
            }
            if (assignment.submissionStatus.isNotBlank()) {
                add("Status: ${assignment.submissionStatus}")
            }
            if (assignment.assignUrl.isNotBlank()) {
                add("")
                add("Open in Moodle: ${assignment.assignUrl}")
            }
        }

        val startMs = (dueMs - EVENT_DURATION_MS).coerceAtLeast(0L)
        return CalendarEventSpec(
            uid = "betterbgu-assign-${assignment.assignId}@moodle.bgu.ac.il",
            title = title,
            description = descLines.joinToString("\n"),
            startMs = startMs,
            endMs = dueMs,
            url = assignment.assignUrl.trim(),
        )
    }

    fun buildQuizEventSpec(quiz: QuizEntity): CalendarEventSpec? {
        val closeMs = quiz.timeCloseMs
        if (closeMs <= 0L) return null

        val courseName = quiz.courseName.trim()
        val title = if (courseName.isNotBlank()) {
            "${quiz.name.trim()} (Quiz) — $courseName"
        } else {
            "${quiz.name.trim()} (Quiz)"
        }

        val closeFormatted = MoodleAssignmentsGradesParsers.formatDueDate(closeMs)
        val descLines = buildList {
            if (courseName.isNotBlank()) add("Course: $courseName")
            add("Closes: $closeFormatted")
            add("Time limit: ${MoodleQuizParsers.formatTimeLimit(quiz.timeLimitSec)}")
            if (quiz.quizUrl.isNotBlank()) {
                add("")
                add("Open in Moodle: ${quiz.quizUrl}")
            }
        }

        val durationMs = if (quiz.timeLimitSec > 0) {
            (quiz.timeLimitSec * 1000L).coerceIn(15L * 60_000L, 4L * 60L * 60_000L)
        } else {
            EVENT_DURATION_MS
        }
        val startMs = (closeMs - durationMs).coerceAtLeast(0L)
        return CalendarEventSpec(
            uid = "betterbgu-quiz-${quiz.quizId}@moodle.bgu.ac.il",
            title = title,
            description = descLines.joinToString("\n"),
            startMs = startMs,
            endMs = closeMs,
            url = quiz.quizUrl.trim(),
        )
    }

    fun buildZoomMeetingEventSpec(
        meeting: ZoomMeetingEntity,
        courseName: String = "",
    ): CalendarEventSpec? {
        val startMs = meeting.startTimeEpochMs
        if (startMs <= 0L) return null

        val cleanCourse = courseName.trim()
        val topic = meeting.topic.trim().ifBlank { meeting.activityName.trim().ifBlank { "Zoom Meeting" } }
        val title = if (cleanCourse.isNotBlank() && !topic.contains(cleanCourse, ignoreCase = true)) {
            "$topic — $cleanCourse"
        } else {
            topic
        }

        val durationMin = if (meeting.durationMinutes > 0) meeting.durationMinutes else 60
        val endMs = startMs + durationMin * 60_000L

        val descLines = buildList {
            if (cleanCourse.isNotBlank()) add("Course: $cleanCourse")
            if (meeting.host.isNotBlank()) add("Host: ${meeting.host.trim()}")
            if (meeting.modeText.isNotBlank()) add("Mode: ${meeting.modeText.trim()}")
            val durationLabel = MoodleZoomParsers.formatDuration(meeting.durationMinutes)
            if (durationLabel.isNotBlank()) add("Duration: $durationLabel")
            if (meeting.joinUrl.isNotBlank()) {
                add("")
                add("Join Zoom: ${meeting.joinUrl.trim()}")
            }
        }

        return CalendarEventSpec(
            uid = "betterbgu-zoom-${meeting.id}@moodle.bgu.ac.il",
            title = title,
            description = descLines.joinToString("\n"),
            startMs = startMs,
            endMs = endMs,
            url = meeting.joinUrl.trim(),
        )
    }

    /**
     * Selects active (unmuted, unsubmitted, ungraded) assignments whose effective due date
     * is strictly in the future, ordered chronologically.
     */
    fun selectExportableUpcoming(
        assignments: List<AssignmentEntity>,
        nowMs: Long,
    ): List<AssignmentEntity> {
        return assignments
            .filter { entity ->
                if (entity.isMuted) return@filter false
                val dueMs = entity.effectiveDueDateMs
                if (dueMs <= nowMs) return@filter false
                val state = MoodleAssignmentsGradesParsers.classifyAssignmentState(
                    submissionStatus = entity.submissionStatus,
                    isGraded = entity.isGraded,
                    gradeForDisplay = entity.gradeForDisplay,
                    dueDateMs = entity.dueDateMs,
                    extensionDueDateMs = entity.extensionDueDateMs,
                    nowMs = nowMs,
                )
                state != AssignmentDisplayState.SUBMITTED && state != AssignmentDisplayState.GRADED
            }
            .sortedBy { it.effectiveDueDateMs }
    }

    /**
     * Selects active (unmuted, not completed/graded) quizzes whose close date is strictly in the future.
     */
    fun selectExportableUpcomingQuizzes(
        quizzes: List<QuizEntity>,
        nowMs: Long,
    ): List<QuizEntity> {
        return quizzes
            .filter { entity ->
                if (entity.isMuted) return@filter false
                if (entity.timeCloseMs <= nowMs) return@filter false
                val state = MoodleQuizParsers.classifyQuizState(
                    hasInProgressAttempt = entity.hasInProgressAttempt,
                    attemptCount = entity.attemptCount,
                    maxAttempts = entity.maxAttempts,
                    latestAttemptState = entity.latestAttemptState,
                    bestGradeRaw = entity.bestGradeRaw,
                    bestGradeFormatted = entity.bestGradeFormatted,
                    timeOpenMs = entity.timeOpenMs,
                    timeCloseMs = entity.timeCloseMs,
                    nowMs = nowMs,
                )
                state != QuizDisplayState.COMPLETED && state != QuizDisplayState.GRADED
            }
            .sortedBy { it.timeCloseMs }
    }

    /**
     * Builds an RFC 5545 iCalendar document containing all provided assignments and quizzes with valid deadlines.
     */
    fun buildIcsContent(
        assignments: List<AssignmentEntity>,
        quizzes: List<QuizEntity> = emptyList(),
        reminderHoursBefore: Int = 24,
        generatedAtMs: Long = System.currentTimeMillis(),
    ): String {
        val specs = (assignments.mapNotNull { buildEventSpec(it) } + quizzes.mapNotNull { buildQuizEventSpec(it) })
            .sortedBy { it.endMs }
        val dtStamp = formatUtcTimestamp(generatedAtMs)
        val primaryAlarmHours = reminderHoursBefore.coerceIn(1, 168)

        val lines = mutableListOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//Better BGU//Moodle Deadlines//EN",
            "CALSCALE:GREGORIAN",
            "METHOD:PUBLISH",
            "X-WR-CALNAME:Better BGU Deadlines",
        )

        for (spec in specs) {
            lines += "BEGIN:VEVENT"
            lines += "UID:${spec.uid}"
            lines += "DTSTAMP:$dtStamp"
            lines += "DTSTART:${formatUtcTimestamp(spec.startMs)}"
            lines += "DTEND:${formatUtcTimestamp(spec.endMs)}"
            lines += "SUMMARY:${escapeIcsText(spec.title)}"
            lines += "DESCRIPTION:${escapeIcsText(spec.description)}"
            if (spec.url.isNotBlank()) {
                lines += "URL:${spec.url}"
            }
            // Primary reminder (matches Settings)
            lines += "BEGIN:VALARM"
            lines += "ACTION:DISPLAY"
            lines += "DESCRIPTION:${escapeIcsText("Deadline in ${primaryAlarmHours}h: ${spec.title}")}"
            lines += "TRIGGER:-PT${primaryAlarmHours}H"
            lines += "END:VALARM"
            // Secondary 1-hour reminder if primary is > 1h
            if (primaryAlarmHours > 1) {
                lines += "BEGIN:VALARM"
                lines += "ACTION:DISPLAY"
                lines += "DESCRIPTION:${escapeIcsText("Deadline in 1h: ${spec.title}")}"
                lines += "TRIGGER:-PT1H"
                lines += "END:VALARM"
            }
            lines += "END:VEVENT"
        }

        lines += "END:VCALENDAR"
        return lines.joinToString("\r\n") { foldIcsLine(it) } + "\r\n"
    }

    internal fun escapeIcsText(raw: String): String {
        return raw
            .replace("\\", "\\\\")
            .replace("\r\n", "\\n")
            .replace("\n", "\\n")
            .replace("\r", "\\n")
            .replace(",", "\\,")
            .replace(";", "\\;")
    }

    /**
     * Folds a single RFC 5545 content line at <= 75 UTF-8 octets without splitting multi-byte
     * code points (such as Hebrew characters).
     */
    internal fun foldIcsLine(line: String, maxOctets: Int = 75): String {
        if (line.toByteArray(Charsets.UTF_8).size <= maxOctets) return line
        val out = StringBuilder()
        var currentBytes = 0
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val charCount = Character.charCount(cp)
            val chunk = line.substring(i, i + charCount)
            val chunkBytes = chunk.toByteArray(Charsets.UTF_8).size
            if (currentBytes > 0 && currentBytes + chunkBytes > maxOctets) {
                out.append("\r\n ")
                currentBytes = 1 // leading space continuation octet
            }
            out.append(chunk)
            currentBytes += chunkBytes
            i += charCount
        }
        return out.toString()
    }

    internal fun formatUtcTimestamp(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(epochMs))
    }
}

/**
 * Android Intent & FileProvider helper for 1-tap single-assignment calendar insert and
 * batch `.ics` deadline export.
 */
object CalendarExportHelper {
    const val EXPORT_CACHE_SUBDIR = "calendar_exports"
    private const val EXPORT_FILENAME = "better_bgu_deadlines.ics"

    fun openInsertEventIntent(
        activityContext: Context,
        assignment: AssignmentEntity,
    ): Result<Unit> = runCatching {
        val spec = IcsCalendarBuilder.buildEventSpec(assignment)
            ?: throw IllegalStateException("This assignment has no due date")

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, spec.title)
            putExtra(CalendarContract.Events.DESCRIPTION, spec.description)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, spec.startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, spec.endMs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            activityContext.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            throw IllegalStateException("No calendar app found on this device")
        }
    }

    fun openInsertQuizEventIntent(
        activityContext: Context,
        quiz: QuizEntity,
    ): Result<Unit> = runCatching {
        val spec = IcsCalendarBuilder.buildQuizEventSpec(quiz)
            ?: throw IllegalStateException("This quiz has no close date")

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, spec.title)
            putExtra(CalendarContract.Events.DESCRIPTION, spec.description)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, spec.startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, spec.endMs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            activityContext.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            throw IllegalStateException("No calendar app found on this device")
        }
    }

    fun openInsertZoomMeetingIntent(
        activityContext: Context,
        meeting: ZoomMeetingEntity,
        courseName: String = "",
    ): Result<Unit> = runCatching {
        val spec = IcsCalendarBuilder.buildZoomMeetingEventSpec(meeting, courseName)
            ?: throw IllegalStateException("This meeting has no scheduled start time")

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, spec.title)
            putExtra(CalendarContract.Events.DESCRIPTION, spec.description)
            if (spec.url.isNotBlank()) {
                putExtra(CalendarContract.Events.EVENT_LOCATION, spec.url)
            }
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, spec.startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, spec.endMs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            activityContext.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            throw IllegalStateException("No calendar app found on this device")
        }
    }

    suspend fun exportAndShareIcs(
        activityContext: Context,
        assignments: List<AssignmentEntity>,
        quizzes: List<QuizEntity> = emptyList(),
        reminderHoursBefore: Int = 24,
    ): Result<Int> = runCatching {
        val nowMs = System.currentTimeMillis()
        val exportableAssignments = IcsCalendarBuilder.selectExportableUpcoming(
            assignments = assignments,
            nowMs = nowMs,
        )
        val exportableQuizzes = IcsCalendarBuilder.selectExportableUpcomingQuizzes(
            quizzes = quizzes,
            nowMs = nowMs,
        )
        val totalCount = exportableAssignments.size + exportableQuizzes.size
        if (totalCount == 0) {
            return@runCatching 0
        }

        val icsText = IcsCalendarBuilder.buildIcsContent(
            assignments = exportableAssignments,
            quizzes = exportableQuizzes,
            reminderHoursBefore = reminderHoursBefore,
        )

        val icsFile = withContext(Dispatchers.IO) {
            val dir = File(activityContext.cacheDir, EXPORT_CACHE_SUBDIR).apply { mkdirs() }
            File(dir, EXPORT_FILENAME).apply {
                writeText(icsText, Charsets.UTF_8)
            }
        }

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                activityContext,
                "${activityContext.packageName}.fileprovider",
                icsFile,
            )
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "text/calendar")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                activityContext.startActivity(Intent.createChooser(viewIntent, "Import deadlines to calendar"))
            } catch (_: ActivityNotFoundException) {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/calendar"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Better BGU Deadlines")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                activityContext.startActivity(
                    Intent.createChooser(shareIntent, "Share deadlines (.ics)").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
        }

        totalCount
    }
}
