package com.betterbgu.app.core.network.bgu4u

import kotlinx.serialization.Serializable

enum class Bgu4uGradeStatus {
    GRADED,
    PENDING,
    EXEMPT,
    PASS,
    FAILED,
    TUITION_HOLD,
}

@Serializable
data class Bgu4uMoedGrade(
    val termName: String,
    val moedNumber: Int?,
    val gradeText: String,
    val numericGrade: Int?,
)

data class ParsedTranscriptCourse(
    val year: Int,
    val semester: Int,
    val groupNumber: String,
    val courseCode: String,
    val titleEn: String,
    val lecturerEn: String,
    val courseType: String,
    val gradeRaw: String,
    val numericGrade: Int?,
    val status: Bgu4uGradeStatus,
    val credits: Double,
    val hours: Double,
    val moedGrades: List<Bgu4uMoedGrade>,
)

data class ParsedBgu4uTranscript(
    val institutionName: String? = null,
    val departmentName: String?,
    val degreeTitleEn: String?,
    val officialGpa: Double?,
    val officialCredits: Double?,
    val courses: List<ParsedTranscriptCourse>,
)

data class HebrewCourseTitleMeta(
    val courseCode: String,
    val titleHe: String,
    val lecturerHe: String,
)

data class ParsedHebrewTranscriptOverlay(
    val institutionNameHe: String? = null,
    val degreeTitleHe: String?,
    val coursesByCode: Map<String, HebrewCourseTitleMeta>,
)

/**
 * Pure-JVM text parsers for BGU Oracle Reports PDFs extracted via PDFBox (`sortByPosition = true`):
 * - `SCRR016w`: Official Registrar course grade distribution (~14 clean lines)
 * - `SCRRE31W`: English academic transcript (`p_terms=0` or `p_terms=1`)
 * - `SCRR031W`: Hebrew academic transcript (`p_terms=0`, logical UTF-8 order) for Hebrew course titles
 */
object Bgu4uPdfParsers {

    // SCRR016w patterns
    private val distHeaderRegex = Regex(
        """^(\d{4})/([123])\s*\(([^)]+)\)\s+קורס\s+(\d+\.\d+\.\d+)\s*-\s*(.+)$""",
    )
    private val distBucketRegex = Regex(
        """^(\d+)\s+(0-55|56-59|60-64|65-69|70-74|75-79|80-84|85-89|90-94|94<|>94)$""",
    )
    private val distTotalRegex = Regex("""^(\d+)\s+סך תלמידים$""")
    private val distMeanRegex = Regex("""^ממוצע\s+([0-9]+(?:\.[0-9]+)?)$""")
    private val distStdRegex = Regex("""^סטיית תקן\s+([0-9]+(?:\.[0-9]+)?)$""")

    // SCRRE31W (English transcript) patterns
    private val engInstitutionRegex = Regex("""^Institution:\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val engDeptDegreeRegex = Regex(
        """^Department:\s*(.+?)\s+Degree:\s*(.+)$""",
    )
    private val engPathSummaryRegex = Regex(
        """Path Credits:\s*([0-9]+(?:\.[0-9]+)?)\s+Path Average:\s*([0-9]+(?:\.[0-9]+)?)""",
    )
    private val engTotalSummaryRegex = Regex(
        """Credits:\s*([0-9]+(?:\.[0-9]+)?)\s+Total Average:\s*([0-9]+(?:\.[0-9]+)?)""",
    )
    private val engSemesterPrefixRegex = Regex("""^(\d{4})\s*-\s*([123])\s+(.+)$""")
    private val courseCodeRegex = Regex("""\b(\d{3}\.\d\.\d{4})\b""")
    private val engGradedTailRegex = Regex(
        """^(.*?)\s+(Lecture|Online|Lab|Seminar|Project|Exercise|Workshop|Practicum|Course|Other)\s+(====|\*600|#\d+|400|9999|F|\d{1,3})\s+([0-9]+(?:\.[0-9]+)?)\s+([0-9]+(?:\.[0-9]+)?)(?:\s+(Pass|Exempt|Fail|Failed))?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val engExemptTailRegex = Regex(
        """^(.*?)\s+(\*600|#\d+)\s+([0-9]+(?:\.[0-9]+)?)\s+(Exempt|Not Approved)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val engLecturerStartRegex = Regex(
        """\b((?:Prof\.|Dr\.|Mr\.|Ms\.|Mrs\.)\s+.+)$""",
    )
    private val engTermGradeRegex = Regex(
        """Term\s+(One|Two|Three|Four|Five|Special|[A-Za-z0-9]+)\s*:\s*(\d{1,4}|F)""",
        RegexOption.IGNORE_CASE,
    )

    // SCRR031W (Hebrew transcript) patterns
    private val hebInstitutionRegex = Regex("""מוסד:\s*(.+?)(?:\s+מחלקה:|$)""")
    private val hebDegreeRegex = Regex("""^(.+?)\s*-\s*נק"ז מצטבר\s*:""")
    private val hebTrailingSemRegex = Regex("""\s+\d{4}\s*-\s*[123]\s*$""")
    private val hebTrailingGroupRegex = Regex("""\s+(?:\d{1,3}|-)\s*$""")
    private val hebLeadingColsRegex = Regex(
        """^(?:פטור\s+\d+(?:\.\d+)?\s+600\*|עובר\s+\d+(?:\.\d+)?\s+\S+\s+400\s+\d+(?:\.\d+)?|[\d.]+\s+[\d.]+\s+====\s+\S+|[\d.]+\s+[\d.]+\s+\S+\s+\d{1,4}\s*|\d+(?:\.\d+)?\s+\S+\s+\d{1,4}\s+\d+(?:\.\d+)?)\s+""",
    )
    private val hebLecturerPrefixRegex = Regex(
        """^((?:פרופ'|ד"ר|מר|גב')\s+[א-ת]"?\.\s+(?:(?:בן|בר|אבו|אבן|אל|דה|ואן)\s+\S+|\S+))\s+(.+)$""",
    )
    private val hebrewLetterRegex = Regex("""[א-ת]""")

    /**
     * Parses `SCRR016w` text extracted with `PDFTextStripper(sortByPosition = true)`.
     * Returns `null` when the PDF is blank (e.g. `1,910`-byte empty report) or has no histogram data.
     */
    fun parseDistributionPdfText(text: String): ParsedGradeDistribution? {
        val lines = text.replace("\r\n", "\n").replace("\r", "\n")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        var year: Int? = null
        var semester: Int? = null
        var termLabel: String? = null
        var courseCode: String? = null
        var courseName: String? = null
        var totalExaminees: Int? = null
        var mean: Double? = null
        var stdDev: Double? = null
        val countsByLabel = HashMap<String, Int>()

        for (line in lines) {
            val headerMatch = distHeaderRegex.matchEntire(line)
            if (headerMatch != null) {
                year = headerMatch.groupValues[1].toIntOrNull()
                semester = headerMatch.groupValues[2].toIntOrNull()
                termLabel = headerMatch.groupValues[3].trim()
                courseCode = headerMatch.groupValues[4].trim()
                courseName = headerMatch.groupValues[5].trim()
                continue
            }
            val bucketMatch = distBucketRegex.matchEntire(line)
            if (bucketMatch != null) {
                val count = bucketMatch.groupValues[1].toIntOrNull() ?: 0
                val bucket = Bgu4uParsers.normalizeBucketLabel(bucketMatch.groupValues[2])
                countsByLabel[bucket] = count
                continue
            }
            val totalMatch = distTotalRegex.matchEntire(line)
            if (totalMatch != null) {
                totalExaminees = totalMatch.groupValues[1].toIntOrNull()
                continue
            }
            val meanMatch = distMeanRegex.matchEntire(line)
            if (meanMatch != null) {
                mean = meanMatch.groupValues[1].toDoubleOrNull()
                continue
            }
            val stdMatch = distStdRegex.matchEntire(line)
            if (stdMatch != null) {
                stdDev = stdMatch.groupValues[1].toDoubleOrNull()
                continue
            }
        }

        if (countsByLabel.isEmpty() && totalExaminees == null && mean == null) {
            return null
        }

        val normalizedBuckets = Bgu4uParsers.normalizeBuckets(countsByLabel)
        val bucketSum = normalizedBuckets.sumOf { it.count }
        val resolvedTotal = totalExaminees ?: bucketSum
        if (resolvedTotal <= 0 && mean == null) return null

        return ParsedGradeDistribution(
            courseCode = courseCode,
            courseName = courseName,
            year = year,
            semester = semester,
            termLabel = termLabel,
            buckets = normalizedBuckets,
            totalExaminees = resolvedTotal,
            mean = mean,
            stdDev = stdDev,
        )
    }

    /**
     * Parses `SCRRE31W` (English academic transcript, `p_terms=0` or `p_terms=1`) extracted via
     * PDFBox `sortByPosition = true`.
     */
    fun parseEnglishTranscriptText(text: String): ParsedBgu4uTranscript {
        val rawLines = text.replace("\r\n", "\n").replace("\r", "\n")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        var institutionName: String? = null
        var departmentName: String? = null
        var degreeTitleEn: String? = null
        var officialGpa: Double? = null
        var officialCredits: Double? = null

        var currentYear = 0
        var currentSemester = 0
        val courses = ArrayList<MutableEnglishCourse>()

        for (line in rawLines) {
            // Skip repeated page headers and footers
            if (isEnglishBoilerplateLine(line)) {
                if (institutionName == null) {
                    engInstitutionRegex.matchEntire(line)?.let { m ->
                        institutionName = m.groupValues[1].trim().takeIf { it.isNotEmpty() }
                    }
                }
                engDeptDegreeRegex.matchEntire(line)?.let { m ->
                    if (departmentName == null) departmentName = m.groupValues[1].trim()
                    if (degreeTitleEn == null) degreeTitleEn = cleanDegreeTitle(m.groupValues[2].trim())
                }
                continue
            }

            val pathSummaryMatch = engPathSummaryRegex.find(line)
            if (pathSummaryMatch != null) {
                officialCredits = pathSummaryMatch.groupValues[1].toDoubleOrNull() ?: officialCredits
                officialGpa = pathSummaryMatch.groupValues[2].toDoubleOrNull() ?: officialGpa
                continue
            }
            val totalSummaryMatch = engTotalSummaryRegex.find(line)
            if (totalSummaryMatch != null) {
                if (officialCredits == null) officialCredits = totalSummaryMatch.groupValues[1].toDoubleOrNull()
                if (officialGpa == null) officialGpa = totalSummaryMatch.groupValues[2].toDoubleOrNull()
                continue
            }

            // Check if this line starts a new course row (contains a 3-part BGU course code)
            val codeMatch = courseCodeRegex.find(line)
            if (codeMatch != null) {
                var workLine = line
                engSemesterPrefixRegex.matchEntire(workLine)?.let { semMatch ->
                    currentYear = semMatch.groupValues[1].toIntOrNull() ?: currentYear
                    currentSemester = semMatch.groupValues[2].toIntOrNull() ?: currentSemester
                    workLine = semMatch.groupValues[3].trim()
                }

                val updatedCodeMatch = courseCodeRegex.find(workLine) ?: continue
                val code = updatedCodeMatch.groupValues[1]
                val beforeCode = workLine.substring(0, updatedCodeMatch.range.first).trim()
                val afterCode = workLine.substring(updatedCodeMatch.range.last + 1).trim()

                val groupNum = beforeCode.removePrefix("-").trim()
                val isExemptionRow = currentYear == 0 || beforeCode.startsWith("-")

                val parsed = parseEnglishCourseTail(
                    year = if (isExemptionRow) 0 else currentYear,
                    semester = if (isExemptionRow) 0 else currentSemester,
                    groupNumber = groupNum,
                    courseCode = code,
                    afterCode = afterCode,
                )
                if (parsed != null) {
                    courses.add(parsed)
                }
            } else if (courses.isNotEmpty()) {
                // Continuation line belonging to the most recent course (wrapped title, 2nd lecturer, or Term One/Two grades)
                courses.last().continuationLines.add(line)
            }
        }

        val finalized = courses.map { mc ->
            val joinedContinuation = mc.continuationLines.joinToString(" ")
            val moedGrades = ArrayList<Bgu4uMoedGrade>()
            for (m in engTermGradeRegex.findAll(joinedContinuation)) {
                val termLabel = m.groupValues[1]
                val gradeStr = m.groupValues[2]
                val num = gradeStr.toIntOrNull()
                // Ignore synthetic 400 pass marker as numeric grade
                val effectiveNumeric = if (num != null && num in 0..100) num else null
                moedGrades.add(
                    Bgu4uMoedGrade(
                        termName = normalizeEnglishTermName(termLabel),
                        moedNumber = englishTermToNumber(termLabel),
                        gradeText = if (gradeStr == "400") "Pass" else gradeStr,
                        numericGrade = effectiveNumeric,
                    ),
                )
            }

            // Strip Term ... fragments to keep clean wrapped title/lecturer words
            val titleContinuation = mc.continuationLines
                .map { l -> l.substringBefore("Term ").trim() }
                .filter { l ->
                    l.isNotEmpty() &&
                        !l.matches(Regex("""^(?:One|Two|Three|Four|Five|Special)\s*:.*""", RegexOption.IGNORE_CASE)) &&
                        !l.startsWith("Completed Studies", ignoreCase = true) &&
                        !engLecturerStartRegex.matches(l)
                }
                .joinToString(" ")
                .trim()

            val fullTitle = if (titleContinuation.isNotEmpty() && !titleContinuation.equals("Course", ignoreCase = true)) {
                "${mc.titleEn} $titleContinuation".replace(Regex("""\s+"""), " ").trim()
            } else {
                mc.titleEn.replace(Regex("""\s+"""), " ").trim()
            }

            ParsedTranscriptCourse(
                year = mc.year,
                semester = mc.semester,
                groupNumber = mc.groupNumber,
                courseCode = mc.courseCode,
                titleEn = fullTitle,
                lecturerEn = mc.lecturerEn,
                courseType = mc.courseType,
                gradeRaw = mc.gradeRaw,
                numericGrade = mc.numericGrade,
                status = mc.status,
                credits = mc.credits,
                hours = mc.hours,
                moedGrades = moedGrades,
            )
        }

        return ParsedBgu4uTranscript(
            institutionName = institutionName,
            departmentName = departmentName,
            degreeTitleEn = degreeTitleEn,
            officialGpa = officialGpa,
            officialCredits = officialCredits,
            courses = finalized,
        )
    }

    /**
     * Parses `SCRR031W` (Hebrew transcript, `p_terms=0`, logical UTF-8 order) solely to extract
     * official Hebrew course & lecturer titles keyed by `courseCode` (`101.1.2031`) plus the Hebrew degree title.
     */
    fun parseHebrewTranscriptTitles(text: String): ParsedHebrewTranscriptOverlay {
        val rawLines = text.replace("\r\n", "\n").replace("\r", "\n")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        var institutionNameHe: String? = null
        var degreeTitleHe: String? = null
        val coursesByCode = LinkedHashMap<String, HebrewCourseTitleMeta>()
        var lastCourseCode: String? = null

        for (line in rawLines) {
            if (isHebrewBoilerplateLine(line)) {
                if (institutionNameHe == null && line.contains("מוסד:")) {
                    hebInstitutionRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { institutionNameHe = it }
                }
                continue
            }

            val degreeMatch = hebDegreeRegex.find(line)
            if (degreeMatch != null) {
                val candidate = degreeMatch.groupValues[1].trim()
                if (candidate.isNotEmpty() && hebrewLetterRegex.containsMatchIn(candidate)) {
                    degreeTitleHe = candidate
                }
                lastCourseCode = null
                continue
            }

            val codeMatch = courseCodeRegex.find(line)
            if (codeMatch != null) {
                val code = codeMatch.groupValues[1]
                val beforeCode = line.substring(0, codeMatch.range.first).trim()
                val afterCode = line.substring(codeMatch.range.last + 1).trim()

                val cleanedAfter = afterCode
                    .replace(hebTrailingSemRegex, "")
                    .replace(hebTrailingGroupRegex, "")
                    .trim()
                val cleanedBefore = beforeCode
                    .replace(hebLeadingColsRegex, "")
                    .trim()

                val (lecturerHe, titleHe) = if (hebrewLetterRegex.containsMatchIn(cleanedAfter)) {
                    // Long title appeared after the course code; text before code is the lecturer
                    cleanedBefore to cleanedAfter
                } else {
                    splitHebrewLecturerAndTitle(cleanedBefore)
                }

                if (titleHe.isNotBlank()) {
                    coursesByCode[code] = HebrewCourseTitleMeta(
                        courseCode = code,
                        titleHe = titleHe.replace(Regex("""\s+"""), " ").trim(),
                        lecturerHe = lecturerHe.replace(Regex("""\s+"""), " ").trim(),
                    )
                    lastCourseCode = code
                } else {
                    lastCourseCode = null
                }
            } else if (lastCourseCode != null && hebrewLetterRegex.containsMatchIn(line)) {
                // Append wrapped Hebrew title continuation (skip standalone second lecturer lines)
                if (!line.startsWith("פרופ'") && !line.startsWith("ד\"ר") && !line.startsWith("מר ") && !line.startsWith("גב' ")) {
                    val prev = coursesByCode[lastCourseCode]
                    if (prev != null) {
                        val cleanedCont = line.replace(Regex("""^(?:פרופ'|ד"ר)\s+[א-ת]"?\.\s+\S+\s*"""), "").trim()
                        if (cleanedCont.isNotEmpty()) {
                            coursesByCode[lastCourseCode!!] = prev.copy(
                                titleHe = "${prev.titleHe} $cleanedCont".replace(Regex("""\s+"""), " ").trim(),
                            )
                        }
                    }
                }
            }
        }

        return ParsedHebrewTranscriptOverlay(
            institutionNameHe = institutionNameHe,
            degreeTitleHe = degreeTitleHe,
            coursesByCode = coursesByCode,
        )
    }

    private fun splitHebrewLecturerAndTitle(text: String): Pair<String, String> {
        val m = hebLecturerPrefixRegex.matchEntire(text)
        return if (m != null) {
            m.groupValues[1].trim() to m.groupValues[2].trim()
        } else {
            "" to text.trim()
        }
    }

    private fun parseEnglishCourseTail(
        year: Int,
        semester: Int,
        groupNumber: String,
        courseCode: String,
        afterCode: String,
    ): MutableEnglishCourse? {
        engGradedTailRegex.matchEntire(afterCode)?.let { m ->
            val titleAndLecturer = m.groupValues[1].trim()
            val courseType = m.groupValues[2].trim()
            val gradeRaw = m.groupValues[3].trim()
            val credits = m.groupValues[4].toDoubleOrNull() ?: 0.0
            val hours = m.groupValues[5].toDoubleOrNull() ?: 0.0
            val comment = m.groupValues[6].trim()

            val (titleEn, lecturerEn) = splitEnglishTitleAndLecturer(titleAndLecturer)
            val (status, numericGrade) = classifyGradeToken(gradeRaw, comment)

            return MutableEnglishCourse(
                year = year,
                semester = semester,
                groupNumber = groupNumber,
                courseCode = courseCode,
                titleEn = titleEn,
                lecturerEn = lecturerEn,
                courseType = courseType,
                gradeRaw = gradeRaw,
                numericGrade = numericGrade,
                status = status,
                credits = credits,
                hours = hours,
            )
        }

        engExemptTailRegex.matchEntire(afterCode)?.let { m ->
            val titleEn = m.groupValues[1].trim().removeSuffix("-").trim()
            val gradeRaw = m.groupValues[2].trim()
            val credits = m.groupValues[3].toDoubleOrNull() ?: 0.0
            val comment = m.groupValues[4].trim()
            val (status, _) = classifyGradeToken(gradeRaw, comment)
            return MutableEnglishCourse(
                year = 0,
                semester = 0,
                groupNumber = "",
                courseCode = courseCode,
                titleEn = titleEn,
                lecturerEn = "",
                courseType = "Exempt",
                gradeRaw = gradeRaw,
                numericGrade = null,
                status = status,
                credits = credits,
                hours = 0.0,
            )
        }

        return null
    }

    private fun splitEnglishTitleAndLecturer(titleAndLecturer: String): Pair<String, String> {
        val m = engLecturerStartRegex.find(titleAndLecturer)
        return if (m != null && m.range.first > 0) {
            val title = titleAndLecturer.substring(0, m.range.first).trim()
            val lecturer = m.groupValues[1].trim()
            title to lecturer
        } else {
            titleAndLecturer.trim() to ""
        }
    }

    private fun classifyGradeToken(gradeRaw: String, comment: String): Pair<Bgu4uGradeStatus, Int?> {
        return when {
            gradeRaw == "====" -> Bgu4uGradeStatus.PENDING to null
            gradeRaw.startsWith("*") || comment.equals("Exempt", ignoreCase = true) -> Bgu4uGradeStatus.EXEMPT to null
            gradeRaw.startsWith("#") -> Bgu4uGradeStatus.EXEMPT to null
            gradeRaw == "400" || comment.equals("Pass", ignoreCase = true) -> Bgu4uGradeStatus.PASS to null
            gradeRaw.equals("F", ignoreCase = true) || comment.equals("Failed", ignoreCase = true) -> Bgu4uGradeStatus.FAILED to null
            gradeRaw == "9999" -> Bgu4uGradeStatus.TUITION_HOLD to null
            else -> {
                val n = gradeRaw.toIntOrNull()
                if (n != null && n in 0..100) {
                    Bgu4uGradeStatus.GRADED to n
                } else {
                    Bgu4uGradeStatus.PENDING to null
                }
            }
        }
    }

    private fun isEnglishBoilerplateLine(line: String): Boolean {
        return line.startsWith("Ben-Gurion University", ignoreCase = true) ||
            line.startsWith("Student Administration", ignoreCase = true) ||
            line.startsWith("Academic Secretariat", ignoreCase = true) ||
            line.startsWith("To:", ignoreCase = true) ||
            line.startsWith("ID. Number:", ignoreCase = true) ||
            line.equals("Academic Record", ignoreCase = true) ||
            line.equals("Year/", ignoreCase = true) ||
            line.startsWith("Semester Group Course", ignoreCase = true) ||
            line.startsWith("Institution:", ignoreCase = true) ||
            line.startsWith("Department:", ignoreCase = true) ||
            line.equals("Note:", ignoreCase = true) ||
            line.startsWith("* - Exemption", ignoreCase = true) ||
            line.startsWith("This document is for internal use", ignoreCase = true)
    }

    private fun isHebrewBoilerplateLine(line: String): Boolean {
        return line.contains("אוניברסיטת בן-גוריון") ||
            line.contains("מינהל סטודנטים") ||
            line.contains("המזכירות האקדמית") ||
            line.contains("תקציר רשומה אקדמי") ||
            line.contains("אופן") && line.contains("סמסטר") ||
            line.contains("הערה שעות נק\"ז") ||
            line.contains("ממוצע מצטבר:") ||
            line.startsWith("מקרא:") ||
            line.startsWith("* - פטור") ||
            line.startsWith("התדפיס מציג") ||
            line.startsWith("מסמך זה נועד") ||
            line.contains("מחלקה:") && line.contains("מוסד:")
    }

    private fun cleanDegreeTitle(raw: String): String = raw.removePrefix(".").trim()

    private fun normalizeEnglishTermName(raw: String): String = when (raw.lowercase()) {
        "one" -> "מועד א'"
        "two" -> "מועד ב'"
        "three" -> "מועד ג'"
        "four" -> "מועד ד'"
        "special" -> "מועד מיוחד"
        else -> "מועד $raw"
    }

    private fun englishTermToNumber(raw: String): Int? = when (raw.lowercase()) {
        "one" -> 1
        "two" -> 2
        "three" -> 3
        "four" -> 4
        "five" -> 5
        else -> raw.toIntOrNull()
    }

    private class MutableEnglishCourse(
        val year: Int,
        val semester: Int,
        val groupNumber: String,
        val courseCode: String,
        val titleEn: String,
        val lecturerEn: String,
        val courseType: String,
        val gradeRaw: String,
        val numericGrade: Int?,
        val status: Bgu4uGradeStatus,
        val credits: Double,
        val hours: Double,
        val continuationLines: MutableList<String> = ArrayList(),
    )
}
