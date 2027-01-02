package com.betterbgu.app.core.exams

import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.download.FilenameSanitizer
import com.betterbgu.app.core.settings.AcademicYearFormat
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
    val weightedAverage: Double? = null,
    val weightedCredits: Double = 0.0,
    val weightedCourseCount: Int = 0,
    val creditsMatchedCourseCount: Int = 0,
    val count90Plus: Int = 0,
    val count80To89: Int = 0,
    val countBelow80: Int = 0,
) {
    val displayAverage: Double? get() = weightedAverage ?: unweightedAverage
    val isWeighted: Boolean get() = weightedAverage != null
    val isPartiallyWeighted: Boolean
        get() = weightedAverage != null && creditsMatchedCourseCount < gradedCourseCount
}

data class CourseExamGroup(
    val groupKey: String,
    val semesterOrder: Int,
    val semesterTitle: String,
    val courseNumber: String,
    val courseName: String,
    val headlineGradeText: String?,
    val headlineGradeValue: Double?,
    val sittings: List<ExamRecordEntity>,
)

/**
 * Pure-JVM business rules for BGU Gezer exam schedule filtering, moed classification,
 * Moodle course accent matching, semester averages, course grouping, Hebrew date formatting,
 * and privacy-safe PDF filenames.
 */
object GezerExamRules {

    private val ISRAEL_ZONE: ZoneId = ZoneId.of("Asia/Jerusalem")
    private val NON_DIGITS_REGEX = Regex("""[^0-9]""")
    private val QUIZ_NUMBER_REGEX = Regex("""בוחן\s*(\d+)""")
    private val PUBLISHED_SECONDS_REGEX = Regex("""^(\d{2}/\d{2}/\d{4}\s+\d{2}:\d{2}):\d{2}$""")

    private val HEBREW_MONTHS_FULL = arrayOf(
        "ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני",
        "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר",
    )
    private val HEBREW_MONTHS_SHORT = arrayOf(
        "ינו׳", "פבר׳", "מרץ", "אפר׳", "מאי", "יוני",
        "יולי", "אוג׳", "ספט׳", "אוק׳", "נוב׳", "דצמ׳",
    )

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
     * Toggles a moed chip in the Upcoming tab's multi-select filter bar.
     * An empty set represents "All" (`הכל`). Passing `toggledMoed = null` resets to "All",
     * and selecting every available moed normalizes back to "All".
     */
    fun toggleUpcomingMoedFilter(
        currentSelected: Set<String>,
        toggledMoed: String?,
        allAvailableMoeds: Set<String>,
    ): Set<String> {
        if (toggledMoed == null) return emptySet()
        val normalized = normalizeMoedLabel(toggledMoed)
        val next = if (normalized in currentSelected) {
            currentSelected - normalized
        } else {
            currentSelected + normalized
        }
        val normalizedAll = allAvailableMoeds.map { normalizeMoedLabel(it) }.toSet()
        return if (normalizedAll.isNotEmpty() && next.containsAll(normalizedAll)) {
            emptySet()
        } else {
            next
        }
    }

    /**
     * Filters [upcomingExams] for display in the Upcoming tab.
     * An empty [selectedMoeds] set means "All" and returns every upcoming exam.
     */
    fun filterUpcomingForDisplay(
        upcomingExams: List<ExamRecordEntity>,
        selectedMoeds: Set<String>,
    ): List<ExamRecordEntity> {
        if (selectedMoeds.isEmpty()) return upcomingExams
        val normalizedSet = selectedMoeds.map { normalizeMoedLabel(it) }.toSet()
        return upcomingExams.filter { normalizeMoedLabel(it.moed) in normalizedSet }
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
     * Selects the most recent semester that has at least one graded exam as the initial Grades
     * tab filter, avoiding landing on an empty current semester before exams are graded.
     */
    fun defaultGradesSemesterTitle(
        exams: List<ExamRecordEntity>,
        bgu4uFallbackExamIds: Set<String> = emptySet(),
    ): String? {
        return exams
            .filter { it.gradeStatus == ExamGradeStatus.GRADED || it.id in bgu4uFallbackExamIds }
            .minByOrNull { it.semesterOrder }
            ?.semesterTitle
    }

    /**
     * Filters exams for the Grades view. When [showAllMoeds] is `false`, hides unattempted
     * moed rows (`NOT_REPORTED` such as untaken Moed B / special moeds) and unscheduled
     * placeholder rows that have no grade yet (unless backed by a BGU4U fallback grade in
     * [bgu4uFallbackExamIds]).
     */
    fun filterForGradesView(
        exams: List<ExamRecordEntity>,
        selectedSemesterTitle: String?,
        showAllMoeds: Boolean,
        bgu4uFallbackExamIds: Set<String> = emptySet(),
    ): List<ExamRecordEntity> {
        return exams.asSequence()
            .filter { exam ->
                selectedSemesterTitle == null || exam.semesterTitle == selectedSemesterTitle
            }
            .filter { exam ->
                if (showAllMoeds) {
                    true
                } else {
                    val hasGrade = exam.gradeStatus == ExamGradeStatus.GRADED || exam.id in bgu4uFallbackExamIds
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
     * Groups filtered Grades rows into one card per course within each semester, preserving
     * semester ordering and sorting each course's sittings logically (Moed א' → ב' → מיוחד → quizzes).
     */
    fun groupGradesByCourse(exams: List<ExamRecordEntity>): List<CourseExamGroup> {
        if (exams.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<String, MutableList<ExamRecordEntity>>()
        for (exam in exams) {
            val courseKey = exam.courseNumber.ifBlank { exam.courseName }
            val key = "${exam.semesterOrder}|${exam.semesterTitle}|$courseKey"
            grouped.getOrPut(key) { ArrayList() }.add(exam)
        }

        return grouped.entries.map { (key, rows) ->
            val sortedSittings = rows.sortedWith(
                compareBy<ExamRecordEntity> { moedSortRank(it.moed) }
                    .thenBy { it.examDateEpochDay ?: Long.MAX_VALUE }
                    .thenBy { it.rowOrder },
            )
            val first = sortedSittings.first()
            // Course headline grade must come strictly from the latest exam's final grade
            // ("ציון סופי"), never from a midterm ("בוחן") or a raw exam score ("ציון בחינה").
            val latestFinalRow = sortedSittings
                .filter { !isMidtermMoed(it.moed) && it.finalGradeValue != null }
                .maxWithOrNull(
                    compareBy<ExamRecordEntity> { it.examDateEpochDay ?: Long.MIN_VALUE }
                        .thenBy { it.publishedAtEpochMs }
                        .thenBy { moedSortRank(it.moed) },
                )
            CourseExamGroup(
                groupKey = key,
                semesterOrder = first.semesterOrder,
                semesterTitle = first.semesterTitle,
                courseNumber = first.courseNumber,
                courseName = first.courseName.ifBlank { first.courseNumber },
                headlineGradeText = latestFinalRow?.finalGradeText,
                headlineGradeValue = latestFinalRow?.finalGradeValue,
                sittings = sortedSittings,
            )
        }
    }

    /**
     * Computes unweighted and (when BGU4U credits are available) credit-weighted averages plus
     * score-band distribution (`90+`, `80-89`, `<80`) of graded final courses in [semesterExams].
     */
    fun computeSemesterSummary(
        semesterTitle: String,
        semesterExams: List<ExamRecordEntity>,
        bgu4uFallbackFinalGradesByCourseKey: Map<String, Double> = emptyMap(),
        creditsByCourseKey: Map<String, Double> = emptyMap(),
    ): SemesterGradeSummary {
        val byCourse = semesterExams
            .filter { !isMidtermMoed(it.moed) && it.finalGradeValue != null }
            .groupBy { "${it.semesterTitle}|${it.courseNumber.ifBlank { it.courseName }}" }

        val courseFinalGrades = LinkedHashMap<String, Double>()
        for ((courseKey, rows) in byCourse) {
            val latest = rows.maxWithOrNull(
                compareBy<ExamRecordEntity> { it.examDateEpochDay ?: Long.MIN_VALUE }
                    .thenBy { it.publishedAtEpochMs }
                    .thenBy { moedSortRank(it.moed) },
            )
            latest?.finalGradeValue?.let { courseFinalGrades[courseKey] = it }
        }
        for ((courseKey, fallbackGrade) in bgu4uFallbackFinalGradesByCourseKey) {
            if (courseKey !in courseFinalGrades) {
                courseFinalGrades[courseKey] = fallbackGrade
            }
        }

        val grades = courseFinalGrades.values
        val unweightedAverage = if (grades.isNotEmpty()) {
            grades.average()
        } else {
            null
        }

        var weightedSum = 0.0
        var weightedCredits = 0.0
        var weightedCourseCount = 0
        var creditsMatchedCourseCount = 0
        for ((courseKey, grade) in courseFinalGrades) {
            val credits = creditsByCourseKey[courseKey]
            if (credits != null && credits >= 0.0) {
                creditsMatchedCourseCount++
                if (credits > 0.0) {
                    weightedSum += grade * credits
                    weightedCredits += credits
                    weightedCourseCount++
                }
            }
        }
        val weightedAverage = if (weightedCredits > 0.0) {
            weightedSum / weightedCredits
        } else {
            null
        }

        return SemesterGradeSummary(
            semesterTitle = semesterTitle,
            gradedCourseCount = courseFinalGrades.size,
            unweightedAverage = unweightedAverage,
            weightedAverage = weightedAverage,
            weightedCredits = weightedCredits,
            weightedCourseCount = weightedCourseCount,
            creditsMatchedCourseCount = creditsMatchedCourseCount,
            count90Plus = grades.count { it >= 90.0 },
            count80To89 = grades.count { it >= 80.0 && it < 90.0 },
            countBelow80 = grades.count { it < 80.0 },
        )
    }

    fun formatCredits(value: Double): String {
        return if (value % 1.0 == 0.0) {
            value.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", value)
        }
    }

    fun formatSummarySubtitleHe(summary: SemesterGradeSummary): String {
        return when {
            summary.isWeighted && !summary.isPartiallyWeighted ->
                "${summary.gradedCourseCount} קורסים עם ציון · ${formatCredits(summary.weightedCredits)} נק\"ז · ממוצע משוקלל"
            summary.isWeighted ->
                "${summary.gradedCourseCount} קורסים · ממוצע משוקלל (${summary.creditsMatchedCourseCount}/${summary.gradedCourseCount} עם נק\"ז · ${formatCredits(summary.weightedCredits)} נק\"ז)"
            else ->
                "${summary.gradedCourseCount} קורסים עם ציון · ממוצע לא משוקלל"
        }
    }

    /**
     * Formats an exam moed label for display (e.g., `"א'"` -> `"מועד א'"`, `"בוחן 1"` -> `"בוחן 1"`).
     */
    fun formatMoedDisplay(moed: String): String {
        val trimmed = normalizeMoedLabel(moed)
        return when {
            trimmed.isEmpty() -> "בחינה"
            trimmed.startsWith("בוחן") -> trimmed
            trimmed.startsWith("מועד") -> trimmed
            else -> "מועד $trimmed"
        }
    }

    fun isMidtermMoed(moed: String): Boolean =
        normalizeMoedLabel(moed).startsWith("בוחן")

    fun normalizeMoedLabel(moed: String): String =
        moed.trim().replace(Regex("""\s+"""), " ")

    fun formatSemesterTitle(
        semesterTitle: String,
        yearFormat: AcademicYearFormat = AcademicYearFormat.HEBREW,
    ): String {
        if (yearFormat == AcademicYearFormat.HEBREW) return semesterTitle
        val parsed = Bgu4uRules.parseGezerSemesterTitle(semesterTitle)
        if (parsed != null) {
            val (year, semester) = parsed
            val semName = when (semester) {
                1 -> "סמסטר א'"
                2 -> "סמסטר ב'"
                3 -> "סמסטר קיץ"
                else -> "סמסטר $semester"
            }
            return "שנה\"ל $year $semName"
        }
        return replaceHebrewYearTokensWithGregorian(semesterTitle)
    }

    fun formatShortSemesterChip(
        semesterTitle: String,
        yearFormat: AcademicYearFormat = AcademicYearFormat.HEBREW,
    ): String {
        if (yearFormat == AcademicYearFormat.GREGORIAN) {
            val parsed = Bgu4uRules.parseGezerSemesterTitle(semesterTitle)
            if (parsed != null) {
                val (year, semester) = parsed
                val semName = when (semester) {
                    1 -> "א'"
                    2 -> "ב'"
                    3 -> "קיץ"
                    else -> semester.toString()
                }
                return "$year $semName"
            }
            return replaceHebrewYearTokensWithGregorian(
                semesterTitle
                    .removePrefix("שנה\"ל ")
                    .replace("סמסטר ", "")
                    .replace(Regex("""\s+"""), " ")
                    .trim(),
            )
        }
        return semesterTitle
            .removePrefix("שנה\"ל ")
            .replace("סמסטר ", "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private val HEBREW_YEAR_TOKEN_REGEX = Regex("""תש([נסעפצ])["'״׳]{0,2}([א-ט])?""")

    private fun replaceHebrewYearTokensWithGregorian(text: String): String {
        return HEBREW_YEAR_TOKEN_REGEX.replace(text) { match ->
            val tens = when (match.groupValues[1]) {
                "נ" -> 50
                "ס" -> 60
                "ע" -> 70
                "פ" -> 80
                "צ" -> 90
                else -> return@replace match.value
            }
            val ones = when (match.groupValues[2]) {
                "" -> 0
                "א" -> 1
                "ב" -> 2
                "ג" -> 3
                "ד" -> 4
                "ה" -> 5
                "ו" -> 6
                "ז" -> 7
                "ח" -> 8
                "ט" -> 9
                else -> return@replace match.value
            }
            (5700 + tens + ones - 3760).toString()
        }
    }

    fun formatShortPublishedAt(publishedAtText: String): String {
        val trimmed = publishedAtText.trim()
        if (trimmed.isEmpty()) return ""
        return PUBLISHED_SECONDS_REGEX.matchEntire(trimmed)?.groupValues?.getOrNull(1) ?: trimmed
    }

    fun formatHebrewMonthYear(examDateEpochDay: Long): String {
        val date = LocalDate.ofEpochDay(examDateEpochDay)
        val monthName = HEBREW_MONTHS_FULL[(date.monthValue - 1).coerceIn(0, 11)]
        return "$monthName ${date.year}"
    }

    fun formatHebrewShortMonth(examDateEpochDay: Long): String {
        val date = LocalDate.ofEpochDay(examDateEpochDay)
        return HEBREW_MONTHS_SHORT[(date.monthValue - 1).coerceIn(0, 11)]
    }

    fun formatDayOfMonth(examDateEpochDay: Long): String {
        val day = LocalDate.ofEpochDay(examDateEpochDay).dayOfMonth
        return String.format(Locale.US, "%02d", day)
    }

    fun formatHebrewCountdownLabel(
        examDateEpochDay: Long,
        todayEpochDay: Long = todayEpochDay(),
    ): String {
        val diff = examDateEpochDay - todayEpochDay
        return when {
            diff < -1L -> "לפני ${-diff} ימים"
            diff == -1L -> "אתמול"
            diff == 0L -> "היום"
            diff == 1L -> "מחר"
            diff == 2L -> "בעוד יומיים"
            else -> "בעוד $diff ימים"
        }
    }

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

    /**
     * Number of card columns for the Gezer Upcoming & Grades grids based on available content
     * width (window width after subtracting any persistent NavigationRail).
     * Uses 2 columns on Expanded tablets (>= 720dp content width) and 1 column on phones / narrow screens.
     */
    fun gezerGridColumns(availableWidthDp: Int): Int =
        if (availableWidthDp >= 720) 2 else 1

    /**
     * Uses a single-row compact horizontal summary hero card on wide tablets so average and
     * grade-band pills sit cleanly together instead of stretching edge-to-edge.
     */
    fun useCompactHorizontalSummary(availableWidthDp: Int): Boolean =
        availableWidthDp >= 720

    /**
     * Greedily distributes variable-height cards (e.g., course grade cards with 1..4 sittings)
     * across [columnCount] vertical columns to keep column heights balanced while preserving
     * reading order (ties go to the earliest column: Right first in RTL).
     */
    fun <T> distributeIntoBalancedColumns(
        items: List<T>,
        columnCount: Int,
        itemWeight: (T) -> Int,
    ): List<List<T>> {
        if (columnCount <= 1 || items.isEmpty()) return listOf(items)
        val columns = List(columnCount) { mutableListOf<T>() }
        val weights = IntArray(columnCount)
        for (item in items) {
            var bestCol = 0
            for (c in 1 until columnCount) {
                if (weights[c] < weights[bestCol]) {
                    bestCol = c
                }
            }
            columns[bestCol].add(item)
            weights[bestCol] += itemWeight(item).coerceAtLeast(1)
        }
        return columns
    }

    fun resolveLastSyncedAtMs(
        hasGezerId: Boolean,
        exams: List<ExamRecordEntity>,
        sessionSyncedAtMs: Long,
    ): Long {
        if (!hasGezerId) return 0L
        val persistedMax = exams.maxOfOrNull { it.lastSyncedAt } ?: 0L
        return maxOf(persistedMax, sessionSyncedAtMs.coerceAtLeast(0L))
    }

    /**
     * Returns `true` when an incoming Gezer exam row differs from [previous] in a way that
     * invalidates a previously downloaded scanned exam notebook PDF (grade appeal / re-grade,
     * new publish timestamp, or updated scan form token).
     */
    fun hasExamPdfInvalidatingChange(
        previous: ExamRecordEntity?,
        incoming: ExamRecordEntity,
    ): Boolean {
        if (previous == null) return false
        return previous.examGradeValue != incoming.examGradeValue ||
            previous.examGradeText != incoming.examGradeText ||
            previous.finalGradeValue != incoming.finalGradeValue ||
            previous.finalGradeText != incoming.finalGradeText ||
            previous.publishedAtEpochMs != incoming.publishedAtEpochMs ||
            previous.publishedAtText != incoming.publishedAtText ||
            previous.scanInputName != incoming.scanInputName ||
            previous.scanInputValue != incoming.scanInputValue
    }

    /**
     * Returns `true` when a Gezer exam row's grade or publish timestamp changed (or a newly
     * synced row carries a grade), indicating cached course distributions should be invalidated.
     */
    fun hasExamGradeChanged(
        previous: ExamRecordEntity?,
        incoming: ExamRecordEntity,
        hadExistingExams: Boolean,
    ): Boolean {
        if (previous == null) {
            return hadExistingExams && (
                incoming.gradeStatus == ExamGradeStatus.GRADED ||
                    incoming.examGradeValue != null ||
                    incoming.finalGradeValue != null
                )
        }
        return previous.examGradeValue != incoming.examGradeValue ||
            previous.examGradeText != incoming.examGradeText ||
            previous.finalGradeValue != incoming.finalGradeValue ||
            previous.finalGradeText != incoming.finalGradeText ||
            previous.gradeStatus != incoming.gradeStatus ||
            previous.publishedAtEpochMs != incoming.publishedAtEpochMs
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
