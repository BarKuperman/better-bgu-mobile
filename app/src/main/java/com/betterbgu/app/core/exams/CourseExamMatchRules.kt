package com.betterbgu.app.core.exams

import com.betterbgu.app.core.bgu4u.Bgu4uRules
import com.betterbgu.app.core.bgu4u.GezerCourseDistributionTarget
import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import java.time.Instant
import java.time.ZoneId

data class CourseExamMatchResult(
    val courseNumber8: String?,
    val upcomingExams: List<MergedUpcomingExam>,
    val pastOrGradedSittings: List<ExamRecordEntity>,
    val hasHiddenUnattemptedSittings: Boolean,
    val semesterTitle: String?,
    val matchedBgu4u: Bgu4uCourseRecordEntity?,
    val headlineGradeText: String?,
    val headlineGradeValue: Double?,
    val isHeadlineFromBgu4u: Boolean,
    val distributionTarget: GezerCourseDistributionTarget?,
    val sittingBgu4uFallbacks: Map<String, String>,
) {
    val hasAnyExamData: Boolean
        get() = upcomingExams.isNotEmpty() ||
            pastOrGradedSittings.isNotEmpty() ||
            hasHiddenUnattemptedSittings ||
            !headlineGradeText.isNullOrBlank() ||
            distributionTarget != null
}

/**
 * Pure-JVM matching and projection rules linking a single Moodle [CourseEntity] to its BGU
 * Gezer exams, Mobitti exam hours/rooms, and BGU4U official fallback grades & distributions.
 */
object CourseExamMatchRules {

    private val ISRAEL_ZONE: ZoneId = ZoneId.of("Asia/Jerusalem")
    private val DOTTED_CODE_REGEX = Regex("""(?<!\d)(\d{3})[.\-_\s/](\d)[.\-_\s/](\d{4})(?!\d)""")
    private val DIGITS_8_REGEX = Regex("""(?<!\d)(\d{8})(?!\d)""")
    private val NUMERIC_TERM_REGEX = Regex("""(?<!\d)(20[1-3]\d)[\s._/\-]?([123]|[AaBb])(?!\d)""")
    private val HEBREW_COMPACT_TERM_REGEX = Regex("""תש([פצ])["'״׳]{0,2}([א-ט])?\s*(?:סמסטר\s*)?(א['׳]?|ב['׳]?|קיץ)""")
    private val ANY_CODE_IN_TITLE_REGEX = Regex("""(?<!\d)(?:\d{3}[.\-_\s/]\d[.\-_\s/]\d{4}|\d{8})(?!\d)""")
    private val SEMESTER_TAG_IN_TITLE_REGEX = Regex(
        """(?:\s*[-–:|/]\s*)?(?:שנה["'״׳]?ל\s*)?תש[פצ]["'״׳]{0,2}[א-ט]?(?:\s*סמסטר\s*(?:א['׳]?|ב['׳]?|קיץ))?|\s*[-–:|/]\s*סמסטר\s*(?:א['׳]?|ב['׳]?|קיץ)|\b20[1-3]\d(?:[\s._/\-]?[123AaBb])?\b""",
    )
    private val PARENS_SEGMENT_REGEX = Regex("""\s*\([^)]*\)""")
    private val NON_DIGITS_REGEX = Regex("""[^0-9]""")

    /**
     * Extracts the canonical 8-digit BGU course number (e.g., `20212081`) from a Moodle course's
     * [CourseEntity.shortname] or [CourseEntity.fullname], supporting dotted, dashed, spaced,
     * slashed, and plain 8-digit formats.
     */
    fun extractCourseNumber8(course: CourseEntity): String? {
        extractCourseNumber8FromText(course.shortname)?.let { return it }
        return extractCourseNumber8FromText(course.fullname)
    }

    internal fun extractCourseNumber8FromText(text: String): String? {
        if (text.isBlank()) return null
        DOTTED_CODE_REGEX.find(text)?.let { match ->
            return "${match.groupValues[1]}${match.groupValues[2]}${match.groupValues[3]}"
        }
        return DIGITS_8_REGEX.find(text)?.groupValues?.getOrNull(1)
    }

    /**
     * Derives `(gregorianAcademicYear, semesterNumber)` for a Moodle course when possible,
     * used strictly to disambiguate retaken courses spanning multiple semesters.
     */
    fun extractMoodleTerm(course: CourseEntity): Pair<Int, Int>? {
        val sources = listOf(course.courseCategory, course.shortname, course.fullname)
        for (text in sources) {
            if (text.isBlank()) continue
            Bgu4uRules.parseGezerSemesterTitle(text)?.let { return it }
            parseCompactHebrewTerm(text)?.let { return it }
            parseNumericTerm(text)?.let { return it }
        }
        if (course.startDate > 0L) {
            return termFromMoodleStartDate(course.startDate)
        }
        return null
    }

    /**
     * Resolves all upcoming exams (with Mobitti hours/rooms), past & graded sittings, BGU4U
     * official fallback grades, and distribution target for [course].
     */
    fun matchCourseExams(
        course: CourseEntity,
        allGezerExams: List<ExamRecordEntity>,
        allMobittiExams: List<MobittiExamEntity>,
        allBgu4uCourses: List<Bgu4uCourseRecordEntity>,
        alternateCourseNumbers8: Set<String> = emptySet(),
        showAllSittings: Boolean = false,
        todayEpochDay: Long = GezerExamRules.todayEpochDay(),
    ): CourseExamMatchResult {
        val courseNumber8 = extractCourseNumber8(course)
        val candidateCodes = buildSet {
            if (courseNumber8 != null) add(courseNumber8)
            for (alt in alternateCourseNumbers8) {
                val digits = alt.replace(NON_DIGITS_REGEX, "")
                if (digits.length == 8) add(digits)
            }
        }

        val rawGezerMatches = matchRawGezerRows(
            course = course,
            candidateCodes = candidateCodes,
            allGezerExams = allGezerExams,
        )
        val scopedGezerRows = scopeRowsToSingleSemester(
            course = course,
            matchedRows = rawGezerMatches,
        )
        val scopedGezerIds = scopedGezerRows.map { it.id }.toSet()

        // Reconcile Gezer <-> Mobitti across the full student exam list first so single-candidate
        // date+moed reconciliation matches the main Exams screen identically.
        val allGezerUpcoming = GezerExamRules.selectUpcomingScheduled(
            exams = allGezerExams,
            todayEpochDay = todayEpochDay,
        )
        val allMergedUpcoming = MobittiExamMatchRules.mergeUpcomingExams(
            gezerUpcoming = allGezerUpcoming,
            mobittiExams = allMobittiExams,
            todayEpochDay = todayEpochDay,
        )

        val allowMobittiTitleFallback = isCourseActiveForMobittiFallback(course, todayEpochDay)
        val upcomingForCourse = allMergedUpcoming.filter { item ->
            if (!item.isMobittiOnly) {
                item.exam.id in scopedGezerIds && item.exam.gradeStatus != ExamGradeStatus.GRADED
            } else {
                allowMobittiTitleFallback && isHighConfidenceTitleMatch(course, item.exam.courseName)
            }
        }
        val upcomingExamIds = upcomingForCourse
            .filterNot { it.isMobittiOnly }
            .map { it.exam.id }
            .toSet()

        val semesterTitle = scopedGezerRows.firstOrNull()?.semesterTitle
        val matchedBgu4u = resolveMatchedBgu4uRecord(
            course = course,
            candidateCodes = candidateCodes,
            gezerCourseNumber = scopedGezerRows.firstOrNull()?.courseNumber,
            gezerSemesterTitle = semesterTitle,
            allBgu4uCourses = allBgu4uCourses,
        )

        val bgu4uFallbackExamIds = Bgu4uRules.collectGezerExamIdsWithBgu4uFallback(
            exams = scopedGezerRows,
            bgu4uCourses = listOfNotNull(matchedBgu4u),
        )

        // Exclude rows already shown in the Upcoming block (ungraded future exams) unless the user
        // explicitly toggles "show all sittings".
        val nonUpcomingRows = scopedGezerRows.filter { it.id !in upcomingExamIds }
        val filteredDefaultRows = nonUpcomingRows.filter { exam ->
            isRelevantPastOrGradedRow(exam, bgu4uFallbackExamIds)
        }
        val hiddenCount = nonUpcomingRows.size - filteredDefaultRows.size
        val displayPastRows = (if (showAllSittings) nonUpcomingRows else filteredDefaultRows)
            .sortedWith(
                compareBy<ExamRecordEntity> { GezerExamRules.moedSortRank(it.moed) }
                    .thenBy { it.examDateEpochDay ?: Long.MAX_VALUE }
                    .thenBy { it.rowOrder },
            )

        // Course final headline grade: strictly from non-midterm finalGradeValue in Gezer,
        // falling back to BGU4U official transcript grade when Gezer hasn't published one.
        val latestFinalRow = scopedGezerRows
            .filter { !GezerExamRules.isMidtermMoed(it.moed) && it.finalGradeValue != null }
            .maxWithOrNull(
                compareBy<ExamRecordEntity> { it.examDateEpochDay ?: Long.MIN_VALUE }
                    .thenBy { it.publishedAtEpochMs }
                    .thenBy { GezerExamRules.moedSortRank(it.moed) },
            )
        val bgu4uHeadlineFallback = if (latestFinalRow?.finalGradeText.isNullOrBlank()) {
            Bgu4uRules.resolveBgu4uCourseFallbackGrade(matchedBgu4u)
        } else {
            null
        }
        val headlineGradeText = latestFinalRow?.finalGradeText?.takeIf { it.isNotBlank() }
            ?: bgu4uHeadlineFallback?.gradeText
        val headlineGradeValue = if (!latestFinalRow?.finalGradeText.isNullOrBlank()) {
            latestFinalRow?.finalGradeValue
        } else {
            bgu4uHeadlineFallback?.gradeValue
        }

        val sittingBgu4uFallbacks = buildMap {
            for (sitting in displayPastRows) {
                Bgu4uRules.resolveBgu4uSittingFallbackGrade(sitting, matchedBgu4u)
                    ?.let { put(sitting.id, it) }
            }
        }

        val resolvedCourseNumber8 = scopedGezerRows.firstOrNull()?.courseNumber
            ?.replace(NON_DIGITS_REGEX, "")
            ?.takeIf { it.length == 8 }
            ?: matchedBgu4u?.courseNumber8?.takeIf { it.length == 8 }
            ?: courseNumber8

        val distributionTarget = resolveDistributionTarget(
            courseNumber8 = resolvedCourseNumber8,
            semesterTitle = semesterTitle,
            sittings = scopedGezerRows,
            matchedBgu4u = matchedBgu4u,
        )

        return CourseExamMatchResult(
            courseNumber8 = resolvedCourseNumber8,
            upcomingExams = upcomingForCourse,
            pastOrGradedSittings = displayPastRows,
            hasHiddenUnattemptedSittings = hiddenCount > 0,
            semesterTitle = semesterTitle
                ?: matchedBgu4u?.let { Bgu4uRules.formatSemesterLabelHe(it.year, it.semester) },
            matchedBgu4u = matchedBgu4u,
            headlineGradeText = headlineGradeText,
            headlineGradeValue = headlineGradeValue,
            isHeadlineFromBgu4u = bgu4uHeadlineFallback != null,
            distributionTarget = distributionTarget,
            sittingBgu4uFallbacks = sittingBgu4uFallbacks,
        )
    }

    private fun matchRawGezerRows(
        course: CourseEntity,
        candidateCodes: Set<String>,
        allGezerExams: List<ExamRecordEntity>,
    ): List<ExamRecordEntity> {
        if (allGezerExams.isEmpty()) return emptyList()

        // 1. Digit-containment match (mirrors battle-tested GezerExamRules.matchMoodleCourse so
        // concatenated shortnames like `2026120212011` or spaced/slashed codes always match).
        val shortDigits = course.shortname.replace(NON_DIGITS_REGEX, "")
        val fullDigits = course.fullname.replace(NON_DIGITS_REGEX, "")
        val byCode = allGezerExams.filter { exam ->
            val digits = exam.courseNumber.replace(NON_DIGITS_REGEX, "")
            digits.length >= 6 && (
                digits in candidateCodes ||
                    shortDigits.contains(digits) ||
                    fullDigits.contains(digits)
                )
        }
        if (byCode.isNotEmpty()) return byCode

        // 2. Safe normalized title fallback (handles department-renumbered/cross-listed courses
        // like 202.1.3051 <-> 232.1.3051 and courses whose Moodle title omits the course number).
        return allGezerExams.filter { exam ->
            isHighConfidenceTitleMatch(course, exam.courseName)
        }
    }

    private fun scopeRowsToSingleSemester(
        course: CourseEntity,
        matchedRows: List<ExamRecordEntity>,
    ): List<ExamRecordEntity> {
        if (matchedRows.isEmpty()) return emptyList()
        val bySemester = matchedRows.groupBy { it.semesterTitle }
        if (bySemester.size <= 1) return matchedRows

        val moodleTerm = extractMoodleTerm(course)
        if (moodleTerm != null) {
            // 1. Exact (year, semester) match
            val exact = bySemester.entries.firstOrNull { (title, _) ->
                Bgu4uRules.parseGezerSemesterTitle(title) == moodleTerm
            }
            if (exact != null) return exact.value

            // 2. Closest semester within 1 academic term (tolerates early Moodle startDate)
            val targetOrdinal = moodleTerm.first * 3 + moodleTerm.second
            val closest = bySemester.entries
                .mapNotNull { entry ->
                    val parsed = Bgu4uRules.parseGezerSemesterTitle(entry.key) ?: return@mapNotNull null
                    val diff = kotlin.math.abs((parsed.first * 3 + parsed.second) - targetOrdinal)
                    Triple(entry.value, diff, entry.value.minOf { it.semesterOrder })
                }
                .filter { it.second <= 1 }
                .minWithOrNull(compareBy<Triple<List<ExamRecordEntity>, Int, Int>> { it.second }.thenBy { it.third })
            if (closest != null) return closest.first
        }

        // Fallback: pick the most recent semester (lowest semesterOrder) rather than mixing retakes.
        return bySemester.values.minByOrNull { rows -> rows.minOf { it.semesterOrder } }.orEmpty()
    }

    private fun resolveMatchedBgu4uRecord(
        course: CourseEntity,
        candidateCodes: Set<String>,
        gezerCourseNumber: String?,
        gezerSemesterTitle: String?,
        allBgu4uCourses: List<Bgu4uCourseRecordEntity>,
    ): Bgu4uCourseRecordEntity? {
        if (allBgu4uCourses.isEmpty()) return null
        val shortDigits = course.shortname.replace(NON_DIGITS_REGEX, "")
        val fullDigits = course.fullname.replace(NON_DIGITS_REGEX, "")
        val gezerDigits = gezerCourseNumber?.replace(NON_DIGITS_REGEX, "")?.takeIf { it.length >= 6 }

        val byCode = allBgu4uCourses.filter { record ->
            val digits = record.courseNumber8.replace(NON_DIGITS_REGEX, "")
            digits.length >= 6 && (
                digits in candidateCodes ||
                    digits == gezerDigits ||
                    shortDigits.contains(digits) ||
                    fullDigits.contains(digits)
                )
        }
        val candidates = byCode.ifEmpty {
            allBgu4uCourses.filter { record ->
                val heMatch = !record.titleHe.isNullOrBlank() &&
                    isHighConfidenceTitleMatch(course, record.titleHe)
                val enMatch = record.titleEn.isNotBlank() &&
                    isHighConfidenceTitleMatch(course, record.titleEn)
                heMatch || enMatch
            }
        }
        if (candidates.isEmpty()) return null

        val gezerTerm = gezerSemesterTitle?.let { Bgu4uRules.parseGezerSemesterTitle(it) }
        if (gezerTerm != null) {
            return candidates.firstOrNull { it.year == gezerTerm.first && it.semester == gezerTerm.second }
        }
        if (candidates.size == 1) return candidates.single()

        val moodleTerm = extractMoodleTerm(course)
        if (moodleTerm != null) {
            candidates.firstOrNull { it.year == moodleTerm.first && it.semester == moodleTerm.second }
                ?.let { return it }
        }
        return candidates.maxWithOrNull(compareBy<Bgu4uCourseRecordEntity> { it.year }.thenBy { it.semester })
    }

    private fun resolveDistributionTarget(
        courseNumber8: String?,
        semesterTitle: String?,
        sittings: List<ExamRecordEntity>,
        matchedBgu4u: Bgu4uCourseRecordEntity?,
    ): GezerCourseDistributionTarget? {
        if (courseNumber8 != null && semesterTitle != null && sittings.isNotEmpty()) {
            Bgu4uRules.resolveGezerCourseDistributionTarget(
                semesterTitle = semesterTitle,
                courseNumber = courseNumber8,
                sittings = sittings,
                matchedBgu4u = matchedBgu4u,
            )?.let { return it }
        }
        // Also allow distribution lookup when a past course has a graded BGU4U record even if
        // Gezer no longer lists that older semester.
        if (matchedBgu4u != null) {
            return Bgu4uRules.resolveGezerCourseDistributionTarget(
                semesterTitle = "",
                courseNumber = matchedBgu4u.courseNumber8,
                sittings = emptyList(),
                matchedBgu4u = matchedBgu4u,
            )
        }
        return null
    }

    private fun isRelevantPastOrGradedRow(
        exam: ExamRecordEntity,
        bgu4uFallbackExamIds: Set<String>,
    ): Boolean {
        val hasGrade = exam.gradeStatus == ExamGradeStatus.GRADED || exam.id in bgu4uFallbackExamIds
        val hasPdfOrViewing = exam.notebookStatus == ExamNotebookStatus.AVAILABLE ||
            exam.notebookStatus == ExamNotebookStatus.LECTURER_VIEWING
        val isUnattempted = exam.gradeStatus == ExamGradeStatus.NOT_REPORTED
        val isUnscheduledPlaceholder = exam.examDateEpochDay == null && !hasGrade
        val isPaperWithoutGrade = exam.examDateText.trim() == "עבודה" && !hasGrade
        return hasGrade || hasPdfOrViewing || (!isUnattempted && !isUnscheduledPlaceholder && !isPaperWithoutGrade)
    }

    private fun isCourseActiveForMobittiFallback(
        course: CourseEntity,
        todayEpochDay: Long,
    ): Boolean {
        if (course.isInProgress) return true
        if (course.endDate <= 0L) return true
        val endDay = Instant.ofEpochSecond(course.endDate).atZone(ISRAEL_ZONE).toLocalDate().toEpochDay()
        return endDay >= todayEpochDay - 60L
    }

    internal fun isHighConfidenceTitleMatch(
        course: CourseEntity,
        examCourseName: String,
    ): Boolean {
        val examNorm = MobittiExamMatchRules.normalizeCourseTitle(cleanTitleNoise(examCourseName))
        if (examNorm.length < 3) return false

        val cleanedFull = cleanTitleNoise(course.fullname)
        val withoutParens = PARENS_SEGMENT_REGEX.replace(cleanedFull, " ").trim()
        val candidates = buildList {
            add(MobittiExamMatchRules.normalizeCourseTitle(cleanedFull))
            if (withoutParens != cleanedFull) {
                add(MobittiExamMatchRules.normalizeCourseTitle(withoutParens))
            }
        }.filter { it.isNotEmpty() }.distinct()

        val examPartNums = extractSmallPartNumbers(examNorm)
        val examTokens = examNorm.split(' ').filter { it.length >= 2 }.toSet()

        for (courseNorm in candidates) {
            if (courseNorm == examNorm) return true
            val courseTokens = courseNorm.split(' ').filter { it.length >= 2 }.toSet()
            if (courseTokens.isEmpty() || examTokens.isEmpty()) continue

            // Reject mismatches on course part numbers (e.g., "אלגברה לינארית 1" vs "אלגברה לינארית 2"),
            // ignoring 3+ digit course codes and academic years that were stripped by cleanTitleNoise.
            val coursePartNums = extractSmallPartNumbers(courseNorm)
            if (coursePartNums != examPartNums) continue

            val intersection = courseTokens.intersect(examTokens).size
            val union = courseTokens.union(examTokens).size
            val jaccard = intersection.toDouble() / union.toDouble()
            if (jaccard >= 0.75 || (intersection >= 2 && intersection == examTokens.size)) {
                return true
            }
        }
        return false
    }

    private fun cleanTitleNoise(raw: String): String {
        val withoutCodes = ANY_CODE_IN_TITLE_REGEX.replace(raw.trim(), " ")
        return SEMESTER_TAG_IN_TITLE_REGEX.replace(withoutCodes, " ").trim()
    }

    private fun extractSmallPartNumbers(normalizedTitle: String): Set<String> {
        return normalizedTitle.split(' ')
            .filter { token -> token.length in 1..2 && token.all(Char::isDigit) }
            .toSet()
    }

    private fun parseCompactHebrewTerm(text: String): Pair<Int, Int>? {
        val m = HEBREW_COMPACT_TERM_REGEX.find(text) ?: return null
        val tens = when (m.groupValues[1]) {
            "פ" -> 80
            "צ" -> 90
            else -> return null
        }
        val ones = when (m.groupValues[2]) {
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
            else -> return null
        }
        val gregorianYear = (5700 + tens + ones) - 3760
        val sem = when {
            m.groupValues[3].startsWith("קיץ") -> 3
            m.groupValues[3].startsWith("ב") -> 2
            m.groupValues[3].startsWith("א") -> 1
            else -> return null
        }
        return gregorianYear to sem
    }

    private fun parseNumericTerm(text: String): Pair<Int, Int>? {
        val m = NUMERIC_TERM_REGEX.find(text) ?: return null
        val year = m.groupValues[1].toIntOrNull() ?: return null
        val sem = when (m.groupValues[2].uppercase()) {
            "1", "A" -> 1
            "2", "B" -> 2
            "3" -> 3
            else -> return null
        }
        return year to sem
    }

    private fun termFromMoodleStartDate(startDateEpochSec: Long): Pair<Int, Int> {
        val date = Instant.ofEpochSecond(startDateEpochSec).atZone(ISRAEL_ZONE).toLocalDate()
        return when (date.monthValue) {
            in 9..12 -> (date.year + 1) to 1
            1 -> date.year to 1
            in 2..6 -> date.year to 2
            else -> date.year to 3
        }
    }
}
