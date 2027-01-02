package com.betterbgu.app.core.bgu4u

import com.betterbgu.app.core.database.Bgu4uCourseRecordEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.core.network.bgu4u.Bgu4uGradeStatus
import com.betterbgu.app.core.network.bgu4u.Bgu4uMoedGrade
import com.betterbgu.app.core.network.bgu4u.Bgu4uParsers
import com.betterbgu.app.core.network.bgu4u.Bgu4uSittingType
import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.core.network.bgu4u.ParsedPage22ExamRow
import com.betterbgu.app.core.settings.AcademicYearFormat
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

enum class DistributionKind(
    val displayTitleHe: String,
    val sourceSubtitleHe: String,
    val badgeHe: String,
    val isExamGrade: Boolean,
) {
    FINAL_ALL(
        displayTitleHe = "ציון סופי · כלל הנבחנים",
        sourceSubtitleHe = "מנהל תלמידים · דוח רשמי (PDF)",
        badgeHe = "ציון סופי",
        isExamGrade = false,
    ),
    FINAL_MOED_A(
        displayTitleHe = "ציון סופי · מועד א'",
        sourceSubtitleHe = "מנהל תלמידים · דוח רשמי (PDF)",
        badgeHe = "ציון סופי",
        isExamGrade = false,
    ),
    FINAL_MOED_B(
        displayTitleHe = "ציון סופי · מועד ב'",
        sourceSubtitleHe = "מנהל תלמידים · דוח רשמי (PDF)",
        badgeHe = "ציון סופי",
        isExamGrade = false,
    ),
    FINAL_MOED_C(
        displayTitleHe = "ציון סופי · מועד ג'",
        sourceSubtitleHe = "מנהל תלמידים · דוח רשמי (PDF)",
        badgeHe = "ציון סופי",
        isExamGrade = false,
    ),
    FINAL_MOED_D(
        displayTitleHe = "ציון סופי · מועד ד'",
        sourceSubtitleHe = "מנהל תלמידים · דוח רשמי (PDF)",
        badgeHe = "ציון סופי",
        isExamGrade = false,
    ),
    EXAM_MOED_A(
        displayTitleHe = "ציון בחינה/עבודה · מועד א'",
        sourceSubtitleHe = "כפי שדווח ע\"י המרצה · התפלגות בחינה",
        badgeHe = "ציון בחינה",
        isExamGrade = true,
    ),
    EXAM_MOED_B(
        displayTitleHe = "ציון בחינה/עבודה · מועד ב'",
        sourceSubtitleHe = "כפי שדווח ע\"י המרצה · התפלגות בחינה",
        badgeHe = "ציון בחינה",
        isExamGrade = true,
    ),
    EXAM_MOED_C(
        displayTitleHe = "ציון בחינה/עבודה · מועד ג'",
        sourceSubtitleHe = "כפי שדווח ע\"י המרצה · התפלגות בחינה",
        badgeHe = "ציון בחינה",
        isExamGrade = true,
    ),
    EXAM_MOED_D(
        displayTitleHe = "ציון בחינה/עבודה · מועד ד'",
        sourceSubtitleHe = "כפי שדווח ע\"י המרצה · התפלגות בחינה",
        badgeHe = "ציון בחינה",
        isExamGrade = true,
    ),
    EXAM_MIDTERM(
        displayTitleHe = "ציון בחינה · בוחן",
        sourceSubtitleHe = "כפי שדווח ע\"י המרצה · התפלגות בוחן",
        badgeHe = "בוחן",
        isExamGrade = true,
    ),
    LECTURER_FINAL_MOED_A(
        displayTitleHe = "ציון סופי · מועד א' (מרצה)",
        sourceSubtitleHe = "כפי שדווח ע\"י המרצה · ציונים סופיים",
        badgeHe = "ציון סופי",
        isExamGrade = false,
    ),
    LECTURER_FINAL_MOED_B(
        displayTitleHe = "ציון סופי · מועד ב' (מרצה)",
        sourceSubtitleHe = "כפי שדווח ע\"י המרצה · ציונים סופיים",
        badgeHe = "ציון סופי",
        isExamGrade = false,
    ),
    LECTURER_FINAL_MOED_C(
        displayTitleHe = "ציון סופי · מועד ג' (מרצה)",
        sourceSubtitleHe = "כפי שדווח ע\"י המרצה · ציונים סופיים",
        badgeHe = "ציון סופי",
        isExamGrade = false,
    ),
    LECTURER_FINAL_MOED_D(
        displayTitleHe = "ציון סופי · מועד ד' (מרצה)",
        sourceSubtitleHe = "כפי שדווח ע\"י המרצה · ציונים סופיים",
        badgeHe = "ציון סופי",
        isExamGrade = false,
    ),
}

enum class DistributionSource {
    REGISTRAR_PDF,
    LECTURER_JSON,
}

@Serializable
data class StoredDistributionBucket(
    val label: String,
    val count: Int,
)

data class Bgu4uSemesterKey(
    val year: Int,
    val semester: Int,
) {
    val id: String get() = if (year == 0 && semester == 0) "EXEMPT" else "$year-$semester"
    val displayLabelHe: String get() = Bgu4uRules.formatSemesterLabelHe(year, semester)
    fun displayLabel(yearFormat: AcademicYearFormat = AcademicYearFormat.HEBREW): String =
        Bgu4uRules.formatSemesterLabelHe(year, semester, yearFormat)
}

data class Bgu4uSemesterSummary(
    val key: Bgu4uSemesterKey,
    val totalCredits: Double,
    val gradedCredits: Double,
    val weightedAverage: Double?,
    val gradedCourseCount: Int,
)

enum class Bgu4uSittingChipKind {
    EXAM,
    FINAL_MOED,
    MIDTERM,
}

data class Bgu4uSittingChip(
    val label: String,
    val gradeText: String,
    val kind: Bgu4uSittingChipKind,
    val gezerExamId: String? = null,
    val gezerSemesterTitle: String? = null,
)

data class DistributionCohortOption(
    val id: String,
    val label: String,
    val sittingType: Bgu4uSittingType?,
    val midtermNumber: Int? = null,
) {
    val isAll: Boolean get() = sittingType == null
    val isMidterm: Boolean get() = sittingType == Bgu4uSittingType.MIDTERM
    val supportsFinalGrade: Boolean get() = !isMidterm
    val supportsExamGrade: Boolean get() = !isAll

    companion object {
        val ALL = DistributionCohortOption("ALL", "כללי", null)
        val MOED_A = DistributionCohortOption("MOED_A", "מועד א'", Bgu4uSittingType.MOED_A)
        val MOED_B = DistributionCohortOption("MOED_B", "מועד ב'", Bgu4uSittingType.MOED_B)
        val MOED_C = DistributionCohortOption("MOED_C", "מועד ג'", Bgu4uSittingType.MOED_C)
        val MOED_D = DistributionCohortOption("MOED_D", "מועד ד'", Bgu4uSittingType.MOED_D)

        fun midterm(number: Int?, label: String? = null): DistributionCohortOption {
            val resolvedLabel = label?.takeIf { it.isNotBlank() }
                ?: if (number != null) "בוחן $number" else "בוחן"
            return DistributionCohortOption(
                id = "MIDTERM_${number ?: 0}",
                label = resolvedLabel,
                sittingType = Bgu4uSittingType.MIDTERM,
                midtermNumber = number,
            )
        }
    }
}

data class StudentDistributionPosition(
    val score: Double,
    val bucketIndex: Int,
    val deltaFromMean: Double?,
    val estimatedPercentile: Int?,
)

data class GezerBgu4uGradeFallback(
    val gradeText: String,
    val gradeValue: Double?,
)

data class GezerCourseDistributionTarget(
    val courseCode: String,
    val year: Int,
    val semester: Int,
)

data class GradeBandShares(
    val failPct: Float,
    val lowPct: Float,
    val midPct: Float,
    val highPct: Float,
)

data class MultiYearRowMetrics(
    val semester: Int,
    val mean: Double?,
    val totalExaminees: Int,
    val buckets: List<GradeDistributionBucket>,
)

data class MultiYearAggregateSummary(
    val loadedTermCount: Int,
    val totalExaminees: Int,
    val weightedMean: Double?,
    val minMean: Double?,
    val maxMean: Double?,
    val combinedPassRatePercent: Double?,
    val combinedHigh90Percent: Double?,
    val seasonGapInsightHe: String?,
)

/**
 * Pure-JVM rules for BGU4U course-code bridging, Hebrew/English title resolution,
 * semester labeling, weighted semester averages, and distribution math.
 */
object Bgu4uRules {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val digits8Regex = Regex("""\b(\d{8})\b""")
    private val dottedCodeRegex = Regex("""\b(\d{3})\.(\d)\.(\d{4})\b""")

    /**
     * Converts a 3-part BGU course code (`101.1.2031`) to the 8-digit code (`10112031`) used by
     * Gezer and Moodle.
     */
    fun toCourseNumber8(courseCode: String): String {
        val m = dottedCodeRegex.find(courseCode.trim()) ?: return courseCode.filter { it.isDigit() }
        return "${m.groupValues[1]}${m.groupValues[2]}${m.groupValues[3]}"
    }

    /**
     * Converts an 8-digit Gezer/Moodle course number (`10112031`) to a 3-part BGU code
     * (`101.1.2031`), or normalizes an already dotted 3-part code.
     */
    fun fromCourseNumber8ToCode(courseNumber: String): String? {
        val trimmed = courseNumber.trim()
        dottedCodeRegex.find(trimmed)?.let { m ->
            return "${m.groupValues[1]}.${m.groupValues[2]}.${m.groupValues[3]}"
        }
        val digits = trimmed.filter { it.isDigit() }
        if (digits.length != 8) return null
        return "${digits.substring(0, 3)}.${digits[3]}.${digits.substring(4)}"
    }

    /**
     * Finds the matching BGU4U course record for a Gezer course card by 8-digit course number
     * and parsed `(year, semester)`, strictly scoping to the same semester when parseable so
     * retakes in other semesters never collide.
     */
    fun matchBgu4uRecordForGezerCourse(
        courseNumber: String,
        semesterTitle: String,
        bgu4uCourses: List<Bgu4uCourseRecordEntity>,
    ): Bgu4uCourseRecordEntity? {
        val digits = toCourseNumber8(courseNumber)
        if (digits.length != 8) return null
        val candidates = bgu4uCourses.filter { it.courseNumber8 == digits }
        if (candidates.isEmpty()) return null
        val parsedTerm = parseGezerSemesterTitle(semesterTitle)
        return if (parsedTerm != null) {
            candidates.firstOrNull { it.year == parsedTerm.first && it.semester == parsedTerm.second }
        } else {
            candidates.singleOrNull()
        }
    }

    /**
     * Resolves course credits (`נק"ז`) for a Gezer course from BGU4U transcript records.
     * Prefers an exact `(courseNumber8, year, semester)` match, falling back to the most recent
     * BGU4U record with matching `courseNumber8` and positive credits when the semester is not
     * yet present on the transcript.
     */
    fun resolveCreditsForGezerCourse(
        courseNumber: String,
        semesterTitle: String,
        bgu4uCourses: List<Bgu4uCourseRecordEntity>,
    ): Double? {
        matchBgu4uRecordForGezerCourse(courseNumber, semesterTitle, bgu4uCourses)?.let { matched ->
            return matched.credits.takeIf { it >= 0.0 }
        }
        val digits = toCourseNumber8(courseNumber)
        if (digits.length != 8) return null
        return bgu4uCourses
            .filter { it.courseNumber8 == digits && it.credits > 0.0 }
            .maxWithOrNull(compareBy<Bgu4uCourseRecordEntity> { it.year }.thenBy { it.semester })
            ?.credits
    }

    /**
     * Resolves a course-level fallback grade from BGU4U when Gezer has no grade yet.
     */
    fun resolveBgu4uCourseFallbackGrade(
        record: Bgu4uCourseRecordEntity?,
    ): GezerBgu4uGradeFallback? {
        if (record == null) return null
        val status = runCatching { Bgu4uGradeStatus.valueOf(record.gradeStatus) }
            .getOrDefault(Bgu4uGradeStatus.PENDING)
        return when (status) {
            Bgu4uGradeStatus.GRADED -> record.numericGrade?.let { grade ->
                GezerBgu4uGradeFallback(
                    gradeText = grade.toString(),
                    gradeValue = grade.toDouble(),
                )
            }
            Bgu4uGradeStatus.PASS -> GezerBgu4uGradeFallback(
                gradeText = "עובר",
                gradeValue = null,
            )
            Bgu4uGradeStatus.EXEMPT -> GezerBgu4uGradeFallback(
                gradeText = "פטור",
                gradeValue = null,
            )
            Bgu4uGradeStatus.FAILED -> GezerBgu4uGradeFallback(
                gradeText = record.numericGrade?.toString() ?: "נכשל",
                gradeValue = record.numericGrade?.toDouble() ?: 0.0,
            )
            Bgu4uGradeStatus.PENDING,
            Bgu4uGradeStatus.TUITION_HOLD,
            -> {
                val latestMoed = decodeMoedGrades(record.moedGradesJson)
                    .lastOrNull { it.numericGrade != null || it.gradeText.isNotBlank() }
                latestMoed?.let { moed ->
                    GezerBgu4uGradeFallback(
                        gradeText = moed.gradeText.ifBlank { moed.numericGrade?.toString().orEmpty() },
                        gradeValue = moed.numericGrade?.toDouble(),
                    )
                }
            }
        }
    }

    /**
     * Resolves a sitting-level fallback grade from BGU4U's per-moed transcript breakdown when
     * Gezer has not reported a grade for this sitting yet. Never overrides an existing Gezer grade
     * and never maps midterms (`בוחן`) to a moed final grade.
     */
    fun resolveBgu4uSittingFallbackGrade(
        exam: ExamRecordEntity,
        record: Bgu4uCourseRecordEntity?,
    ): String? {
        if (record == null) return null
        val hasGezerGrade = exam.gradeStatus == ExamGradeStatus.GRADED &&
            (!exam.examGradeText.isNullOrBlank() || !exam.finalGradeText.isNullOrBlank())
        if (hasGezerGrade) return null

        val moedNum = when (Bgu4uParsers.classifySittingLabel(exam.moed).type) {
            Bgu4uSittingType.MOED_A -> 1
            Bgu4uSittingType.MOED_B -> 2
            Bgu4uSittingType.MOED_C -> 3
            Bgu4uSittingType.MOED_D -> 4
            Bgu4uSittingType.MIDTERM,
            Bgu4uSittingType.OTHER,
            -> null
        } ?: return null

        val matchedMoed = decodeMoedGrades(record.moedGradesJson)
            .firstOrNull { it.moedNumber == moedNum }
            ?: return null
        return matchedMoed.gradeText.trim().takeIf { it.isNotEmpty() }
            ?: matchedMoed.numericGrade?.toString()
    }

    /**
     * Collects Gezer [ExamRecordEntity.id]s that should remain visible in the Gezer grades view
     * (even when `showAllMoeds == false`) because BGU4U has a grade for that sitting or course.
     */
    fun collectGezerExamIdsWithBgu4uFallback(
        exams: List<ExamRecordEntity>,
        bgu4uCourses: List<Bgu4uCourseRecordEntity>,
    ): Set<String> {
        if (exams.isEmpty() || bgu4uCourses.isEmpty()) return emptySet()
        val result = HashSet<String>()
        val grouped = exams.groupBy { "${it.semesterTitle}|${it.courseNumber.ifBlank { it.courseName }}" }
        for ((_, rows) in grouped) {
            val first = rows.first()
            val matchedRecord = matchBgu4uRecordForGezerCourse(
                courseNumber = first.courseNumber,
                semesterTitle = first.semesterTitle,
                bgu4uCourses = bgu4uCourses,
            ) ?: continue

            var matchedAnySitting = false
            for (row in rows) {
                if (resolveBgu4uSittingFallbackGrade(row, matchedRecord) != null) {
                    result.add(row.id)
                    matchedAnySitting = true
                }
            }

            val hasAnyGezerGrade = rows.any { it.gradeStatus == ExamGradeStatus.GRADED }
            if (!hasAnyGezerGrade && !matchedAnySitting && resolveBgu4uCourseFallbackGrade(matchedRecord) != null) {
                val primaryRow = rows.minWithOrNull(
                    compareBy<ExamRecordEntity> { GezerExamRules.moedSortRank(it.moed) }
                        .thenBy { it.rowOrder },
                )
                if (primaryRow != null) {
                    result.add(primaryRow.id)
                }
            }
        }
        return result
    }

    /**
     * Resolves the Registrar/BGU4U distribution target for a Gezer course card, returning `null`
     * when the semester or 3-part course code cannot be resolved or no distribution-eligible grade
     * exists yet (matching [com.betterbgu.app.feature.bgu4u.Bgu4uCourseCardModel.canShowDistribution]).
     */
    fun resolveGezerCourseDistributionTarget(
        semesterTitle: String,
        courseNumber: String,
        sittings: List<ExamRecordEntity>,
        matchedBgu4u: Bgu4uCourseRecordEntity?,
    ): GezerCourseDistributionTarget? {
        val (year, semester) = matchedBgu4u
            ?.takeIf { it.year > 0 && it.semester > 0 }
            ?.let { it.year to it.semester }
            ?: parseGezerSemesterTitle(semesterTitle)
            ?: return null
        val courseCode = matchedBgu4u?.courseCode?.trim()?.takeIf { it.isNotEmpty() }
            ?: fromCourseNumber8ToCode(courseNumber)
            ?: return null

        val hasGezerGrade = sittings.any { it.examGradeValue != null || it.finalGradeValue != null }
        val hasBgu4uGrade = if (matchedBgu4u != null) {
            val status = runCatching { Bgu4uGradeStatus.valueOf(matchedBgu4u.gradeStatus) }
                .getOrDefault(Bgu4uGradeStatus.PENDING)
            status == Bgu4uGradeStatus.GRADED ||
                status == Bgu4uGradeStatus.FAILED ||
                decodeMoedGrades(matchedBgu4u.moedGradesJson).isNotEmpty()
        } else {
            false
        }

        if (!hasGezerGrade && !hasBgu4uGrade) return null
        return GezerCourseDistributionTarget(
            courseCode = courseCode,
            year = year,
            semester = semester,
        )
    }

    fun buildCourseRecordId(year: Int, semester: Int, courseCode: String, rowIndex: Int): String {
        val base = if (year == 0 && semester == 0) "EXEMPT_${courseCode.trim()}" else "${year}_${semester}_${courseCode.trim()}"
        return if (rowIndex == 0) base else "${base}_$rowIndex"
    }

    fun buildDistributionCacheKey(
        courseCode: String,
        year: Int,
        semester: Int,
        kind: DistributionKind,
        qualifier: String? = null,
        institution: Int = 0,
    ): String {
        val base = "${courseCode.trim()}_${year}_${semester}_${kind.name}"
        val withQualifier = if (qualifier.isNullOrBlank()) base else "${base}_${qualifier.trim()}"
        return if (institution == 0) withQualifier else "${withQualifier}_ins$institution"
    }

    private val gezerYearRegex = Regex("""תש([פצ])["'״׳]{0,2}([א-ט])?""")

    /**
     * Parses a Gezer semester header such as `שנה"ל תשפ''ו סמסטר ב'` or `שנה"ל תשפ''ה סמסטר קיץ`
     * into `(gregorianAcademicYear, semesterNumber)` matching BGU4U transcript coordinates.
     */
    fun parseGezerSemesterTitle(semesterTitle: String): Pair<Int, Int>? {
        val yearMatch = gezerYearRegex.find(semesterTitle) ?: return null
        val tens = when (yearMatch.groupValues[1]) {
            "פ" -> 80
            "צ" -> 90
            else -> return null
        }
        val onesChar = yearMatch.groupValues[2]
        val ones = when (onesChar) {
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
        val hebrewYear = 5700 + tens + ones
        val gregorianYear = hebrewYear - 3760

        val semester = when {
            semesterTitle.contains("קיץ") -> 3
            semesterTitle.contains("סמסטר ב") -> 2
            semesterTitle.contains("סמסטר א") -> 1
            else -> return null
        }
        return gregorianYear to semester
    }

    /**
     * Matches Gezer exam records to a specific BGU4U course record by 8-digit course number AND
     * `(year, semester)` when available, preventing retakes across different semesters from colliding.
     */
    fun matchGezerExamsForCourse(
        record: Bgu4uCourseRecordEntity,
        allGezerExams: List<ExamRecordEntity>,
    ): List<ExamRecordEntity> {
        val byCourse = allGezerExams.filter { it.courseNumber.trim() == record.courseNumber8 }
        if (byCourse.isEmpty() || record.year <= 0 || record.semester <= 0) return byCourse

        val parsedPairs = byCourse.map { it to parseGezerSemesterTitle(it.semesterTitle) }
        if (parsedPairs.none { it.second != null }) return byCourse

        return parsedPairs
            .filter { it.second == (record.year to record.semester) }
            .map { it.first }
    }

    /**
     * Finds the Gezer exam row matching a specific sitting type (and optional midterm number),
     * using strict sitting classification so `בוחן` never collides with Moed B.
     */
    fun findMatchingGezerExam(
        gezerExams: List<ExamRecordEntity>,
        sittingType: Bgu4uSittingType,
        midtermNumber: Int? = null,
    ): ExamRecordEntity? {
        return gezerExams.firstOrNull { exam ->
            val classified = Bgu4uParsers.classifySittingLabel(exam.moed)
            classified.type == sittingType &&
                (sittingType != Bgu4uSittingType.MIDTERM ||
                    midtermNumber == null ||
                    classified.midtermNumber == midtermNumber)
        }
    }

    /**
     * Resolves the best matching Gezer exam record for the currently active distribution cohort,
     * so tapping the student grade or position card in the distribution screen jumps directly to
     * that exam on the Gezer tab.
     */
    fun findGezerExamForDistributionCohort(
        gezerExams: List<ExamRecordEntity>,
        cohort: DistributionCohortOption,
    ): ExamRecordEntity? {
        if (gezerExams.isEmpty()) return null
        val sittingType = cohort.sittingType
        if (sittingType != null) {
            return findMatchingGezerExam(gezerExams, sittingType, cohort.midtermNumber)
        }
        // For "ALL" (כללי), prefer the latest graded non-midterm moed, falling back to any graded exam.
        val nonMidterms = gezerExams.filter {
            Bgu4uParsers.classifySittingLabel(it.moed).type != Bgu4uSittingType.MIDTERM
        }
        return nonMidterms.lastOrNull { it.examGradeValue != null || it.finalGradeValue != null }
            ?: gezerExams.lastOrNull { it.examGradeValue != null || it.finalGradeValue != null }
            ?: nonMidterms.firstOrNull()
            ?: gezerExams.firstOrNull()
    }

    fun matchMoodleCourse(courseNumber8: String, moodleCourses: List<CourseEntity>): CourseEntity? {
        if (courseNumber8.length != 8) return null
        return moodleCourses.firstOrNull { course ->
            extractCourseNumber8(course.shortname) == courseNumber8 ||
                extractCourseNumber8(course.fullname) == courseNumber8 ||
                course.shortname.contains(courseNumber8) ||
                course.fullname.contains(courseNumber8)
        }
    }

    private fun extractCourseNumber8(text: String): String? {
        dottedCodeRegex.find(text)?.let { m ->
            return "${m.groupValues[1]}${m.groupValues[2]}${m.groupValues[3]}"
        }
        return digits8Regex.find(text)?.groupValues?.getOrNull(1)
    }

    /**
     * Title resolution priority:
     * 1. Hebrew title from `SCRR031W`
     * 2. Matched Gezer Hebrew course title
     * 3. Matched Moodle course fullname (cleaned of leading course code)
     * 4. English title from `SCRRE31W`
     */
    fun resolveDisplayTitle(
        record: Bgu4uCourseRecordEntity,
        matchedMoodle: CourseEntity?,
        matchedGezerExams: List<ExamRecordEntity>,
    ): String {
        record.titleHe?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        matchedGezerExams.firstOrNull()?.courseName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        matchedMoodle?.fullname?.trim()?.takeIf { it.isNotEmpty() }?.let { full ->
            val stripped = full
                .replace(Regex("""^\s*\d{3}\.\d\.\d{4}\s*[-–:]?\s*"""), "")
                .replace(Regex("""^\s*\d{8}\s*[-–:]?\s*"""), "")
                .trim()
            if (stripped.isNotEmpty()) return stripped
        }
        return record.titleEn.ifBlank { record.courseCode }
    }

    fun resolveDisplayLecturer(record: Bgu4uCourseRecordEntity): String {
        return record.lecturerHe?.trim()?.takeIf { it.isNotEmpty() }
            ?: record.lecturerEn.trim()
    }

    fun formatSemesterLabelHe(
        year: Int,
        semester: Int,
        yearFormat: AcademicYearFormat = AcademicYearFormat.HEBREW,
    ): String {
        if (year == 0 && semester == 0) return "פטורים"
        val yearLabel = formatAcademicYear(year, yearFormat)
        val semName = when (semester) {
            1 -> "א'"
            2 -> "ב'"
            3 -> "קיץ"
            else -> semester.toString()
        }
        return "$yearLabel · $semName"
    }

    /**
     * Formats an academic year according to the user's [yearFormat] preference
     * (e.g. `2025` -> `"תשפ\"ה"` in [AcademicYearFormat.HEBREW] or `"2025"` in [AcademicYearFormat.GREGORIAN]).
     */
    fun formatAcademicYear(
        gregorianYear: Int,
        yearFormat: AcademicYearFormat = AcademicYearFormat.HEBREW,
    ): String = when (yearFormat) {
        AcademicYearFormat.GREGORIAN -> gregorianYear.toString()
        AcademicYearFormat.HEBREW -> formatHebrewAcademicYear(gregorianYear) ?: gregorianYear.toString()
    }

    fun formatAcademicYearRange(
        minYear: Int,
        maxYear: Int,
        yearFormat: AcademicYearFormat = AcademicYearFormat.HEBREW,
    ): String {
        val lo = formatAcademicYear(minYear, yearFormat)
        if (minYear == maxYear) return lo
        val hi = formatAcademicYear(maxYear, yearFormat)
        return "$lo–$hi"
    }

    /**
     * Maps Gregorian academic year (e.g. 2015 -> תשע"ה, 2026 -> תשפ"ו, 2027 -> תשפ"ז) for compact
     * Hebrew chip labels across 1998..2039.
     */
    fun formatHebrewAcademicYear(gregorianYear: Int): String? {
        if (gregorianYear !in 1998..2039) return null
        val ones = arrayOf("", "א", "ב", "ג", "ד", "ה", "ו", "ז", "ח", "ט")
        val hebrewNum = gregorianYear + 3760 // 2015 -> 5775 (תשע"ה), 2026 -> 5786 (תשפ"ו)
        val rem = hebrewNum % 100
        return when (rem) {
            in 50..59 -> {
                val u = rem - 50
                if (u == 0) "תש\"נ" else "תשנ\"${ones[u]}"
            }
            in 60..69 -> {
                val u = rem - 60
                if (u == 0) "תש\"ס" else "תשס\"${ones[u]}"
            }
            in 70..79 -> {
                val u = rem - 70
                if (u == 0) "תש\"ע" else "תשע\"${ones[u]}"
            }
            in 80..89 -> {
                val u = rem - 80
                if (u == 0) "תש\"פ" else "תשפ\"${ones[u]}"
            }
            in 90..99 -> {
                val u = rem - 90
                if (u == 0) "תש\"צ" else "תשצ\"${ones[u]}"
            }
            else -> null
        }
    }

    fun computeSemesterSummary(
        key: Bgu4uSemesterKey,
        courses: List<Bgu4uCourseRecordEntity>,
    ): Bgu4uSemesterSummary {
        var totalCredits = 0.0
        var gradedCredits = 0.0
        var weightedSum = 0.0
        var gradedCount = 0
        for (c in courses) {
            totalCredits += c.credits
            if (c.gradeStatus == Bgu4uGradeStatus.GRADED.name && c.numericGrade != null && c.credits > 0.0) {
                weightedSum += c.numericGrade * c.credits
                gradedCredits += c.credits
                gradedCount++
            }
        }
        return Bgu4uSemesterSummary(
            key = key,
            totalCredits = totalCredits,
            gradedCredits = gradedCredits,
            weightedAverage = if (gradedCredits > 0.0) weightedSum / gradedCredits else null,
            gradedCourseCount = gradedCount,
        )
    }

    fun bucketIndexForGrade(score: Double?): Int {
        if (score == null) return -1
        return when {
            score <= 55.0 -> 0
            score <= 59.0 -> 1
            score <= 64.0 -> 2
            score <= 69.0 -> 3
            score <= 74.0 -> 4
            score <= 79.0 -> 5
            score <= 84.0 -> 6
            score <= 89.0 -> 7
            score <= 94.0 -> 8
            else -> 9
        }
    }

    fun formatSeasonLabelHe(semester: Int): String = when (semester) {
        1 -> "סמסטר א'"
        2 -> "סמסטר ב'"
        3 -> "קיץ"
        else -> "סמסטר $semester"
    }

    /**
     * Identifies `(courseCode, year, semester)` tuples whose grade, status, or per-moed breakdown
     * changed between [previous] and [incoming] BGU4U transcript syncs (or newly appeared with a
     * reported grade), so cached grade distributions and Registrar PDFs for those courses are
     * invalidated cleanly without re-fetching unchanged courses.
     */
    fun findChangedCourseTerms(
        previous: List<Bgu4uCourseRecordEntity>,
        incoming: List<Bgu4uCourseRecordEntity>,
    ): Set<Triple<String, Int, Int>> {
        if (incoming.isEmpty()) return emptySet()
        val prevById = previous.associateBy { it.id }
        val prevByCourseTerm = previous.associateBy { Triple(it.courseCode, it.year, it.semester) }
        val changed = HashSet<Triple<String, Int, Int>>()

        for (next in incoming) {
            if (next.year <= 0 || next.semester <= 0 || next.courseCode.isBlank()) continue
            val key = Triple(next.courseCode, next.year, next.semester)
            val prev = prevById[next.id] ?: prevByCourseTerm[key]
            if (prev == null) {
                val hasGradeSignal = next.numericGrade != null ||
                    next.gradeStatus == Bgu4uGradeStatus.GRADED.name ||
                    next.gradeStatus == Bgu4uGradeStatus.FAILED.name ||
                    decodeMoedGrades(next.moedGradesJson).isNotEmpty()
                if (hasGradeSignal && previous.isNotEmpty()) {
                    changed.add(key)
                }
            } else if (
                prev.numericGrade != next.numericGrade ||
                prev.gradeStatus != next.gradeStatus ||
                prev.gradeRaw != next.gradeRaw ||
                prev.moedGradesJson != next.moedGradesJson
            ) {
                changed.add(key)
            }
        }
        return changed
    }

    /**
     * Formats a freshness timestamp in natural Hebrew for the RTL Grade Distribution view
     * (e.g., `"עכשיו"`, `"לפני 12 דק'"`, `"לפני 3 שעות"`, `"אתמול"`, or `"01/01/2027"`).
     */
    fun formatHebrewLastUpdated(
        timestampMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        if (timestampMs <= 0L) return ""
        val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
        val minutes = diffMs / 60_000L
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            minutes < 1L -> "עכשיו"
            minutes < 60L -> "לפני $minutes דק'"
            hours == 1L -> "לפני שעה"
            hours == 2L -> "לפני שעתיים"
            hours < 24L -> "לפני $hours שעות"
            days == 1L -> "אתמול"
            days == 2L -> "לפני יומיים"
            days < 7L -> "לפני $days ימים"
            else -> {
                val date = java.time.Instant.ofEpochMilli(timestampMs)
                    .atZone(java.time.ZoneId.of("Asia/Jerusalem"))
                    .toLocalDate()
                String.format(java.util.Locale.US, "%02d/%02d/%04d", date.dayOfMonth, date.monthValue, date.year)
            }
        }
    }

    fun computeGradeBandShares(
        buckets: List<GradeDistributionBucket>,
        totalExaminees: Int = 0,
    ): GradeBandShares? {
        val bucketTotal = buckets.sumOf { it.count.coerceAtLeast(0) }
        val total = if (bucketTotal > 0) bucketTotal else totalExaminees
        if (total <= 0) return null
        var fail = 0
        var low = 0
        var mid = 0
        var high = 0
        for (bucket in buckets) {
            val count = bucket.count.coerceAtLeast(0)
            when (bucket.label) {
                "0-55" -> fail += count
                "56-59", "60-64", "65-69", "70-74" -> low += count
                "75-79", "80-84", "85-89" -> mid += count
                "90-94", "94<" -> high += count
            }
        }
        val denom = total.toFloat()
        return GradeBandShares(
            failPct = (fail * 100f) / denom,
            lowPct = (low * 100f) / denom,
            midPct = (mid * 100f) / denom,
            highPct = (high * 100f) / denom,
        )
    }

    fun computeMultiYearSummary(
        rows: List<MultiYearRowMetrics>,
        showSeasonInsight: Boolean,
    ): MultiYearAggregateSummary? {
        if (rows.isEmpty()) return null
        var totalExaminees = 0
        var weightedMeanSum = 0.0
        var weightedMeanDenom = 0.0
        var simpleMeanSum = 0.0
        var simpleMeanCount = 0
        var minMean: Double? = null
        var maxMean: Double? = null
        var totalBucketCount = 0
        var totalFailCount = 0
        var totalHigh90Count = 0

        for (row in rows) {
            val examinees = row.totalExaminees.coerceAtLeast(0)
            totalExaminees += examinees
            val mean = row.mean
            if (mean != null) {
                simpleMeanSum += mean
                simpleMeanCount++
                minMean = if (minMean == null) mean else minOf(minMean, mean)
                maxMean = if (maxMean == null) mean else maxOf(maxMean, mean)
                if (examinees > 0) {
                    weightedMeanSum += mean * examinees
                    weightedMeanDenom += examinees
                }
            }
            for (b in row.buckets) {
                val c = b.count.coerceAtLeast(0)
                totalBucketCount += c
                if (b.label == "0-55") totalFailCount += c
                if (b.label == "90-94" || b.label == "94<") totalHigh90Count += c
            }
        }

        val weightedMean = when {
            weightedMeanDenom > 0.0 -> weightedMeanSum / weightedMeanDenom
            simpleMeanCount > 0 -> simpleMeanSum / simpleMeanCount
            else -> null
        }
        val passRate = if (totalBucketCount > 0) {
            ((totalBucketCount - totalFailCount).coerceAtLeast(0) * 100.0) / totalBucketCount.toDouble()
        } else {
            null
        }
        val high90Rate = if (totalBucketCount > 0) {
            (totalHigh90Count * 100.0) / totalBucketCount.toDouble()
        } else {
            null
        }

        var insight: String? = null
        if (showSeasonInsight) {
            val semAMeans = rows.filter { it.semester == 1 }.mapNotNull { it.mean }
            val semBMeans = rows.filter { it.semester == 2 }.mapNotNull { it.mean }
            if (semAMeans.size >= 2 && semBMeans.size >= 2) {
                val avgA = semAMeans.average()
                val avgB = semBMeans.average()
                val diff = kotlin.math.abs(avgA - avgB)
                if (diff >= 3.0) {
                    val higherLabel = if (avgA > avgB) "סמסטר א'" else "סמסטר ב'"
                    val lowerLabel = if (avgA > avgB) "סמסטר ב'" else "סמסטר א'"
                    val higherVal = String.format(java.util.Locale.US, "%.1f", maxOf(avgA, avgB))
                    val lowerVal = String.format(java.util.Locale.US, "%.1f", minOf(avgA, avgB))
                    val diffStr = String.format(java.util.Locale.US, "%.1f", diff)
                    insight = "ב$higherLabel הממוצע גבוה ב-+$diffStr נק׳ מ$lowerLabel ($higherVal מול $lowerVal)"
                }
            }
        }

        return MultiYearAggregateSummary(
            loadedTermCount = rows.size,
            totalExaminees = totalExaminees,
            weightedMean = weightedMean,
            minMean = minMean,
            maxMean = maxMean,
            combinedPassRatePercent = passRate,
            combinedHigh90Percent = high90Rate,
            seasonGapInsightHe = insight,
        )
    }

    fun computePassRatePercent(buckets: List<GradeDistributionBucket>, totalExaminees: Int): Double? {
        val total = if (totalExaminees > 0) totalExaminees else buckets.sumOf { it.count }
        if (total <= 0) return null
        val failCount = buckets.firstOrNull { it.label == "0-55" }?.count ?: 0
        return ((total - failCount).coerceAtLeast(0) * 100.0) / total.toDouble()
    }

    fun computeStudentPosition(
        score: Double?,
        buckets: List<GradeDistributionBucket>,
        totalExaminees: Int,
        mean: Double?,
    ): StudentDistributionPosition? {
        if (score == null) return null
        val idx = bucketIndexForGrade(score)
        val total = if (totalExaminees > 0) totalExaminees else buckets.sumOf { it.count }
        val percentile = if (idx in buckets.indices && total > 0) {
            val below = buckets.take(idx).sumOf { it.count }
            val halfOwn = buckets[idx].count / 2.0
            (((below + halfOwn) / total.toDouble()) * 100.0).roundToInt().coerceIn(1, 99)
        } else {
            null
        }
        return StudentDistributionPosition(
            score = score,
            bucketIndex = idx,
            deltaFromMean = mean?.let { score - it },
            estimatedPercentile = percentile,
        )
    }

    /**
     * Builds the per-sitting grade chips shown on a BGU4U course card:
     * - Prefers raw exam grades (`ציון בחינה`) from matched Gezer rows (e.g. `מועד א': 89`,
     *   `מועד ב': 87`) instead of displaying the course's `סופי` grade as a moed exam grade.
     * - Falls back to explicitly labeled transcript moed final grades (`סופי א': 92`) when no
     *   Gezer raw exam grade exists for that moed.
     * - Appends graded midterms (`בוחן 1: 76`, `בוחן 2: 55.7`) from Gezer with [Bgu4uSittingChipKind.MIDTERM].
     */
    fun buildCourseSittingChips(
        moedGrades: List<Bgu4uMoedGrade>,
        matchedGezerExams: List<ExamRecordEntity>,
    ): List<Bgu4uSittingChip> {
        val chips = ArrayList<Bgu4uSittingChip>()
        val gezerByType = matchedGezerExams.groupBy { Bgu4uParsers.classifySittingLabel(it.moed).type }
        val transcriptByMoedNum = moedGrades.mapNotNull { m -> m.moedNumber?.let { it to m } }.toMap()

        val orderedMoeds = listOf(
            Triple(1, Bgu4uSittingType.MOED_A, "א'"),
            Triple(2, Bgu4uSittingType.MOED_B, "ב'"),
            Triple(3, Bgu4uSittingType.MOED_C, "ג'"),
            Triple(4, Bgu4uSittingType.MOED_D, "ד'"),
        )

        for ((moedNum, sittingType, letter) in orderedMoeds) {
            val gezerRow = gezerByType[sittingType]?.firstOrNull { it.examGradeValue != null }
            val transcriptRow = transcriptByMoedNum[moedNum]
            when {
                gezerRow?.examGradeValue != null -> {
                    chips.add(
                        Bgu4uSittingChip(
                            label = "מועד $letter",
                            gradeText = formatSittingGrade(gezerRow.examGradeValue),
                            kind = Bgu4uSittingChipKind.EXAM,
                            gezerExamId = gezerRow.id,
                            gezerSemesterTitle = gezerRow.semesterTitle,
                        ),
                    )
                }
                transcriptRow != null -> {
                    chips.add(
                        Bgu4uSittingChip(
                            label = "סופי $letter",
                            gradeText = transcriptRow.gradeText,
                            kind = Bgu4uSittingChipKind.FINAL_MOED,
                        ),
                    )
                }
            }
        }

        val gradedMidterms = matchedGezerExams
            .mapNotNull { exam ->
                val grade = exam.examGradeValue ?: return@mapNotNull null
                val classified = Bgu4uParsers.classifySittingLabel(exam.moed)
                if (classified.type != Bgu4uSittingType.MIDTERM) return@mapNotNull null
                Pair(classified.midtermNumber ?: Int.MAX_VALUE, Triple(classified.displayLabelHe, grade, exam))
            }
            .sortedBy { it.first }
            .distinctBy { it.second.first }

        for ((_, triple) in gradedMidterms) {
            val (label, grade, exam) = triple
            chips.add(
                Bgu4uSittingChip(
                    label = label,
                    gradeText = formatSittingGrade(grade),
                    kind = Bgu4uSittingChipKind.MIDTERM,
                    gezerExamId = exam.id,
                    gezerSemesterTitle = exam.semesterTitle,
                ),
            )
        }

        return chips
    }

    private fun formatSittingGrade(value: Double): String {
        return if (value % 1.0 == 0.0) {
            value.toInt().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", value)
        }
    }

    /**
     * Builds the deduplicated list of distribution cohort tabs for a course across transcript
     * moed grades, Gezer exam rows, and Page 22 sittings:
     * - Ignores empty ungraded Gezer placeholder rows (e.g. ungraded `מיוחד` / `ד'`).
     * - Deduplicates Page 22 `11(בוחן 1)` and Gezer `בוחן 1` into one `בוחן 1` tab.
     * - On ongoing (`PENDING`) courses where only specific sittings (e.g. `בוחן 1` or Gezer Moed A)
     *   have grades/Page 22 data, surfaces only those active cohorts instead of empty future moeds.
     * - On completed courses (even when Gezer has no rows), always includes `כללי · מועד א' · מועד ב'`
     *   plus any `מועד ג'` / `מועד ד'` / `בוחן` backed by actual grades or Page 22 data.
     */
    fun buildAvailableCohorts(
        status: Bgu4uGradeStatus,
        moedGrades: List<Bgu4uMoedGrade>,
        matchedGezerExams: List<ExamRecordEntity>,
        page22Rows: List<ParsedPage22ExamRow>,
    ): List<DistributionCohortOption> {
        fun ExamRecordEntity.hasGrade(): Boolean = examGradeValue != null || finalGradeValue != null
        fun ParsedPage22ExamRow.hasData(): Boolean =
            examGrade != null ||
                finalGrade != null ||
                examDistributionId != null ||
                finalDistributionId != null ||
                hiddenDistributionId != null

        val gradedGezer = matchedGezerExams.filter { it.hasGrade() }
        val activePage22 = page22Rows.filter { it.hasData() }
        val classifiedGradedGezer = gradedGezer.map { Bgu4uParsers.classifySittingLabel(it.moed) }

        fun hasMoed(num: Int, sittingType: Bgu4uSittingType): Boolean {
            return moedGrades.any { it.moedNumber == num } ||
                classifiedGradedGezer.any { it.type == sittingType } ||
                activePage22.any { it.sittingType == sittingType }
        }

        val midterms = LinkedHashMap<Int, DistributionCohortOption>()
        for (item in classifiedGradedGezer) {
            if (item.type == Bgu4uSittingType.MIDTERM) {
                val key = item.midtermNumber ?: 0
                midterms.putIfAbsent(key, DistributionCohortOption.midterm(item.midtermNumber, item.displayLabelHe))
            }
        }
        for (row in activePage22) {
            if (row.sittingType == Bgu4uSittingType.MIDTERM) {
                val key = row.midtermNumber ?: 0
                val label = Bgu4uParsers.classifySittingLabel(row.moedLabel).displayLabelHe
                midterms.putIfAbsent(key, DistributionCohortOption.midterm(row.midtermNumber, label))
            }
        }
        val sortedMidterms = midterms.entries.sortedBy { it.key }.map { it.value }

        if (status == Bgu4uGradeStatus.PENDING) {
            val result = mutableListOf<DistributionCohortOption>()
            val hasFinalSignal = moedGrades.isNotEmpty() ||
                gradedGezer.any { it.finalGradeValue != null } ||
                activePage22.any {
                    it.sittingType != Bgu4uSittingType.MIDTERM &&
                        (it.finalGrade != null || it.finalDistributionId != null)
                }
            if (hasFinalSignal) {
                result.add(DistributionCohortOption.ALL)
            }
            if (hasMoed(1, Bgu4uSittingType.MOED_A)) result.add(DistributionCohortOption.MOED_A)
            if (hasMoed(2, Bgu4uSittingType.MOED_B)) result.add(DistributionCohortOption.MOED_B)
            if (hasMoed(3, Bgu4uSittingType.MOED_C)) result.add(DistributionCohortOption.MOED_C)
            if (hasMoed(4, Bgu4uSittingType.MOED_D)) result.add(DistributionCohortOption.MOED_D)
            result.addAll(sortedMidterms)
            return if (result.isNotEmpty()) {
                result
            } else {
                listOf(
                    DistributionCohortOption.ALL,
                    DistributionCohortOption.MOED_A,
                    DistributionCohortOption.MOED_B,
                )
            }
        }

        val result = mutableListOf(
            DistributionCohortOption.ALL,
            DistributionCohortOption.MOED_A,
            DistributionCohortOption.MOED_B,
        )
        if (hasMoed(3, Bgu4uSittingType.MOED_C)) result.add(DistributionCohortOption.MOED_C)
        if (hasMoed(4, Bgu4uSittingType.MOED_D)) result.add(DistributionCohortOption.MOED_D)
        result.addAll(sortedMidterms)
        return result
    }

    /**
     * Picks the best initial cohort when opening a course's distribution screen.
     */
    fun resolveInitialCohort(
        status: Bgu4uGradeStatus,
        cohorts: List<DistributionCohortOption>,
    ): DistributionCohortOption {
        if (status == Bgu4uGradeStatus.PENDING) {
            cohorts.firstOrNull { !it.isAll }?.let { return it }
        }
        return cohorts.firstOrNull { it.isAll } ?: cohorts.firstOrNull() ?: DistributionCohortOption.ALL
    }

    fun encodeMoedGrades(moeds: List<Bgu4uMoedGrade>): String = json.encodeToString(moeds)

    fun decodeMoedGrades(raw: String): List<Bgu4uMoedGrade> {
        if (raw.isBlank() || raw == "[]") return emptyList()
        return runCatching { json.decodeFromString<List<Bgu4uMoedGrade>>(raw) }.getOrDefault(emptyList())
    }

    fun encodeBuckets(buckets: List<GradeDistributionBucket>): String {
        val stored = buckets.map { StoredDistributionBucket(it.label, it.count) }
        return json.encodeToString(stored)
    }

    fun decodeBuckets(raw: String): List<GradeDistributionBucket> {
        if (raw.isBlank()) return Bgu4uParsers.normalizeBuckets(emptyMap())
        val stored = runCatching { json.decodeFromString<List<StoredDistributionBucket>>(raw) }
            .getOrDefault(emptyList())
        return Bgu4uParsers.normalizeBuckets(stored.associate { it.label to it.count })
    }

    fun formatBucketShortLabel(canonicalLabel: String): String = when (canonicalLabel) {
        "0-55" -> "≤55"
        "56-59" -> "56"
        "60-64" -> "60"
        "65-69" -> "65"
        "70-74" -> "70"
        "75-79" -> "75"
        "80-84" -> "80"
        "85-89" -> "85"
        "90-94" -> "90"
        "94<" -> "95+"
        else -> canonicalLabel
    }

    fun formatBucketDisplayRange(canonicalLabel: String): String = when (canonicalLabel) {
        "94<" -> "95-100"
        else -> canonicalLabel
    }

    /**
     * Formats the banner line drawn on the shared distribution PNG card, removing the verbose
     * lecturer attribution (`כפי שדווח ע"י המרצה`) while keeping all other scope/source details.
     */
    fun formatShareBannerText(displayTitle: String, sourceSubtitle: String): String {
        val cleanedSubtitle = sourceSubtitle
            .split("·")
            .map { it.trim() }
            .filter { part ->
                part.isNotEmpty() &&
                    !part.contains("כפי שדווח ע\"י המרצה") &&
                    !part.contains("כפי שדווח על ידי המרצה")
            }
            .joinToString(" · ")
        return if (cleanedSubtitle.isNotEmpty()) {
            "$displayTitle · $cleanedSubtitle"
        } else {
            displayTitle
        }
    }

    /**
     * Pure-JVM helper building a privacy-safe Hebrew share caption for a grade distribution
     * (never includes personal student grade or student PII).
     */
    fun buildDistributionShareCaption(
        courseTitle: String,
        courseCode: String,
        semesterLabel: String,
        displayTitle: String,
        mean: Double?,
        stdDev: Double?,
        totalExaminees: Int,
        passRatePercent: Double?,
    ): String {
        val stats = buildList {
            mean?.let { add("ממוצע ${String.format(java.util.Locale.US, "%.2f", it)}") }
            stdDev?.let { add("סטיית תקן ${String.format(java.util.Locale.US, "%.2f", it)}") }
            if (totalExaminees > 0) add("$totalExaminees נבחנים")
            passRatePercent?.let { add("${String.format(java.util.Locale.US, "%.1f", it)}% עוברים") }
        }.joinToString(" · ")
        return buildString {
            append(courseTitle)
            append(" (")
            append(courseCode)
            append(" · ")
            append(semesterLabel)
            append(")\n")
            append(displayTitle)
            if (stats.isNotEmpty()) {
                append("\n")
                append(stats)
            }
        }
    }
}
