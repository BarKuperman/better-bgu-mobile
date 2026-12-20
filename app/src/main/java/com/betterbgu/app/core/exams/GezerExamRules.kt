package com.betterbgu.app.core.exams

import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.download.FilenameSanitizer
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

data class ExamMoedOption(
    val moed: String,
    val count: Int,
)

data class SemesterGradeSummary(
    val semesterTitle: String,
    val gradedCourseCount: Int,
    val unweightedAverage: Double?,
)

/**
 * Pure-JVM business rules for BGU Gezer exam schedule filtering, moed classification,
 * Moodle course accent matching, semester averages, and privacy-safe PDF filenames.
 */
object GezerExamRules {

    private val ISRAEL_ZONE: ZoneId = ZoneId.of("Asia/Jerusalem")
    private val NON_DIGITS_REGEX = Regex("""[^0-9]""")
    private val QUIZ_NUMBER_REGEX = Regex("""בוחן\s*(\d+)""")

    fun todayEpochDay(nowMs: Long = System.currentTimeMillis()): Long {
        return java.time.Instant.ofEpochMilli(nowMs)
            .atZone(ISRAEL_ZONE)
            .toLocalDate()
            .toEpochDay()
    }

    /**
     * Returns scheduled exams occurring today or in the future, ordered chronologically.
     * Excludes unscheduled (`טרם שובצה`), paper (`עבודה`), and past exams.
     */
    fun selectUpcomingScheduled(
        exams: List<ExamRecordEntity>,
        todayEpochDay: Long = todayEpochDay(),
    ): List<ExamRecordEntity> {
        return exams.asSequence()
            .filter { exam ->
                val day = exam.examDateEpochDay
                day != null && day >= todayEpochDay
            }
            .sortedWith(
                compareBy<ExamRecordEntity> { it.examDateEpochDay ?: Long.MAX_VALUE }
                    .thenBy { moedSortRank(it.moed) }
                    .thenBy { it.courseName.lowercase(Locale.ROOT) },
            )
            .toList()
    }

    /**
     * Builds ordered multi-select moed options from [upcomingExams] (e.g. `א'`, `ב'`, `מיוחד`, `בוחן 1`, `בוחן 2`).
     */
    fun extractMoedOptions(upcomingExams: List<ExamRecordEntity>): List<ExamMoedOption> {
        if (upcomingExams.isEmpty()) return emptyList()
        val counts = LinkedHashMap<String, Int>()
        for (exam in upcomingExams) {
            val normalized = normalizeMoedLabel(exam.moed)
            if (normalized.isNotEmpty()) {
                counts[normalized] = (counts[normalized] ?: 0) + 1
            }
        }
        return counts.entries
            .map { (moed, count) -> ExamMoedOption(moed = moed, count = count) }
            .sortedWith(
                compareBy<ExamMoedOption> { moedSortRank(it.moed) }
                    .thenBy { it.moed },
            )
    }

    /**
     * Default selection for selective calendar export: Moed א' and mid-semester quizzes (`בוחן*`)
     * are pre-selected while Moed ב' / מיוחד / ד' are opt-in to avoid calendar clutter.
     */
    fun defaultSelectedMoeds(options: List<ExamMoedOption>): Set<String> {
        val preferred = options.map { it.moed }
            .filter { moed -> moed == "א'" || moed.startsWith("בוחן") }
            .toSet()
        return preferred.ifEmpty { options.map { it.moed }.toSet() }
    }

    fun filterUpcomingBySelectedMoeds(
        upcomingExams: List<ExamRecordEntity>,
        selectedMoeds: Set<String>,
    ): List<ExamRecordEntity> {
        if (selectedMoeds.isEmpty()) return emptyList()
        val normalizedSet = selectedMoeds.map { normalizeMoedLabel(it) }.toSet()
        return upcomingExams.filter { normalizeMoedLabel(it.moed) in normalizedSet }
    }

    /**
     * Filters exams for the Grades view. When [showAllMoeds] is `false`, hides unattempted
     * moed rows (`NOT_REPORTED` such as untaken Moed B / special moeds) and unscheduled
     * placeholder rows that have no grade yet.
     */
    fun filterForGradesView(
        exams: List<ExamRecordEntity>,
        selectedSemesterTitle: String?,
        showAllMoeds: Boolean,
    ): List<ExamRecordEntity> {
        return exams.asSequence()
            .filter { exam ->
                selectedSemesterTitle == null || exam.semesterTitle == selectedSemesterTitle
            }
            .filter { exam ->
                if (showAllMoeds) {
                    true
                } else {
                    val hasGrade = exam.gradeStatus == ExamGradeStatus.GRADED
                    val isUnattempted = exam.gradeStatus == ExamGradeStatus.NOT_REPORTED
                    val isUnscheduledPlaceholder = exam.examDateEpochDay == null && !hasGrade
                    val isPaperWithoutGrade = exam.examDateText.trim() == "עבודה" && !hasGrade
                    hasGrade || (!isUnattempted && !isUnscheduledPlaceholder && !isPaperWithoutGrade)
                }
            }
            .sortedWith(
                compareBy<ExamRecordEntity> { it.semesterOrder }
                    .thenBy { it.rowOrder }
                    .thenBy { it.courseNumber },
            )
            .toList()
    }

    /**
     * Computes an unweighted average of graded final courses in [semesterExams].
     * When a course has multiple graded moeds (e.g., Moed א' and Moed ב'), prefers the latest
     * published/dated sitting's final grade (falling back to exam grade if no final grade exists).
     */
    fun computeSemesterSummary(
        semesterTitle: String,
        semesterExams: List<ExamRecordEntity>,
    ): SemesterGradeSummary {
        val byCourse = semesterExams
            .filter { it.finalGradeValue != null }
            .groupBy { it.courseNumber.ifBlank { it.courseName } }

        val courseFinalGrades = byCourse.values.mapNotNull { rows ->
            val latest = rows.maxWithOrNull(
                compareBy<ExamRecordEntity> { it.examDateEpochDay ?: Long.MIN_VALUE }
                    .thenBy { it.publishedAtEpochMs }
                    .thenBy { moedSortRank(it.moed) },
            )
            latest?.finalGradeValue
        }

        val average = if (courseFinalGrades.isNotEmpty()) {
            courseFinalGrades.average()
        } else {
            null
        }

        return SemesterGradeSummary(
            semesterTitle = semesterTitle,
            gradedCourseCount = courseFinalGrades.size,
            unweightedAverage = average,
        )
    }

    /**
     * Formats an exam moed label for display (e.g., `"א'"` -> `"מועד א'"`, `"בוחן 1"` -> `"בוחן 1"`).
     */
    fun formatMoedDisplay(moed: String): String {
        val trimmed = normalizeMoedLabel(moed)
        return when {
            trimmed.isEmpty() -> "Exam"
            trimmed.startsWith("בוחן") -> trimmed
            trimmed.startsWith("מועד") -> trimmed
            else -> "מועד $trimmed"
        }
    }

    fun normalizeMoedLabel(moed: String): String =
        moed.trim().replace(Regex("""\s+"""), " ")

    /**
     * Matches an 8-digit BGU Gezer course number (e.g., `20212011`) against cached Moodle courses
     * whose `shortname` or `fullname` embeds the course code with or without separators
     * (e.g., `202.1.2011`, `202-1-2011`, `20212011`).
     */
    fun matchMoodleCourse(
        courseNumber: String,
        courseName: String,
        moodleCourses: List<CourseEntity>,
    ): CourseEntity? {
        val normalizedCode = courseNumber.replace(NON_DIGITS_REGEX, "")
        if (normalizedCode.length >= 6) {
            val byCode = moodleCourses.firstOrNull { course ->
                val shortDigits = course.shortname.replace(NON_DIGITS_REGEX, "")
                val fullDigits = course.fullname.replace(NON_DIGITS_REGEX, "")
                shortDigits.contains(normalizedCode) || fullDigits.contains(normalizedCode)
            }
            if (byCode != null) return byCode
        }
        val cleanName = courseName.trim()
        if (cleanName.isNotEmpty()) {
            return moodleCourses.firstOrNull { course ->
                course.fullname.contains(cleanName, ignoreCase = true)
            }
        }
        return null
    }

    /**
     * Builds a privacy-safe local PDF filename without any student ID number.
     */
    fun buildSafePdfFilename(exam: ExamRecordEntity): String {
        val coursePart = exam.courseNumber.replace(NON_DIGITS_REGEX, "").ifBlank { "exam" }
        val moedSlug = when (val norm = normalizeMoedLabel(exam.moed)) {
            "א'" -> "moed_a"
            "ב'" -> "moed_b"
            "מיוחד" -> "moed_special"
            "ד'" -> "moed_d"
            else -> {
                val quizMatch = QUIZ_NUMBER_REGEX.find(norm)
                if (quizMatch != null) {
                    "quiz_${quizMatch.groupValues[1]}"
                } else {
                    FilenameSanitizer.sanitize(norm, maxLength = 24, fallback = "moed")
                }
            }
        }
        val dateSlug = exam.examDateEpochDay?.let { epochDay ->
            LocalDate.ofEpochDay(epochDay).toString()
        } ?: "undated"
        val shortHash = shortSha256Hex(exam.id, length = 8)
        return FilenameSanitizer.sanitize(
            input = "${coursePart}_${moedSlug}_${dateSlug}_${shortHash}.pdf",
            maxLength = 96,
            fallback = "exam_${shortHash}.pdf",
        )
    }

    fun formatCountdownLabel(
        examDateEpochDay: Long,
        todayEpochDay: Long = todayEpochDay(),
    ): String {
        val diff = examDateEpochDay - todayEpochDay
        return when {
            diff < 0L -> "${-diff}d ago"
            diff == 0L -> "Today"
            diff == 1L -> "Tomorrow"
            else -> "In ${diff}d"
        }
    }

    fun moedSortRank(moed: String): Int {
        val norm = normalizeMoedLabel(moed)
        return when {
            norm == "א'" -> 0
            norm == "ב'" -> 1
            norm == "מיוחד" -> 2
            norm == "ד'" -> 3
            norm.startsWith("בוחן") -> {
                val quizNum = QUIZ_NUMBER_REGEX.find(norm)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 99
                10 + quizNum
            }
            else -> 100
        }
    }

    private fun shortSha256Hex(input: String, length: Int): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(length)
        for (b in digest) {
            if (sb.length >= length) break
            sb.append(String.format(Locale.US, "%02x", b))
        }
        return sb.substring(0, length.coerceAtMost(sb.length))
    }
}
