package com.betterbgu.app.core.network.gezer

import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import org.jsoup.Jsoup
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

sealed interface GezerAuthPageState {
    data object Authenticated : GezerAuthPageState
    data object SessionExpired : GezerAuthPageState
    data class InvalidCredentials(val message: String) : GezerAuthPageState
}

data class ParsedGezerExamRow(
    val id: String,
    val semesterOrder: Int,
    val semesterTitle: String,
    val courseNumber: String,
    val courseName: String,
    val groupNumber: String,
    val examPeriod: String,
    val moed: String,
    val examDateText: String,
    val examDateEpochDay: Long?,
    val notebookStatus: String,
    val notebookStatusText: String,
    val scanInputName: String?,
    val scanInputValue: String?,
    val examGradeText: String?,
    val examGradeValue: Double?,
    val finalGradeText: String?,
    val finalGradeValue: Double?,
    val gradeStatus: String,
    val gradeStatusText: String,
    val publishedAtText: String,
    val publishedAtEpochMs: Long,
    val rowOrder: Int,
)

data class ParsedGezerSemester(
    val semesterOrder: Int,
    val semesterTitle: String,
    val rows: List<ParsedGezerExamRow>,
)

data class ParsedGezerPdfForm(
    val actionPath: String,
    val submitName: String,
    val submitValue: String,
    val expars: String,
)

/**
 * Pure-JVM HTML & encoding parsers for BGU Gezer / Meser (`gezer1.bgu.ac.il/meser/`).
 * Zero Android dependencies so every parsing rule is directly unit-testable.
 */
object GezerExamsParsers {

    val WINDOWS_1255: Charset = Charset.forName("windows-1255")
    private val ISRAEL_ZONE: ZoneId = ZoneId.of("Asia/Jerusalem")
    private val EXAM_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val PUBLISHED_AT_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")

    private val EXAM_GRADE_REGEX = Regex("""ציון בחינה:\s*([0-9]+(?:\.[0-9]+)?)""")
    private val FINAL_GRADE_REGEX = Regex("""ציון סופי:\s*([0-9]+(?:\.[0-9]+)?)""")
    private val UTF8_META_REGEX = Regex("""(?i)charset\s*=\s*["']?\s*utf-8""")
    private val EMPTY_SEMESTER_SUFFIX_REGEX = Regex("""\s*-\s*לא נמצאו מבחנים.*$""")

    /**
     * Decodes raw Gezer HTML bytes using [contentTypeCharset] when provided by the HTTP header,
     * falling back to UTF-8 only when valid UTF-8 Hebrew/BOM/meta is detected, and defaulting
     * to `windows-1255` (BGU Gezer's native PHP encoding).
     */
    fun decodeGezerHtml(
        bytes: ByteArray,
        contentTypeCharset: Charset? = null,
    ): String {
        if (bytes.isEmpty()) return ""
        if (contentTypeCharset != null) {
            return String(bytes, contentTypeCharset)
        }
        // Check UTF-8 BOM
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        // Try strict UTF-8 decode: Windows-1255 Hebrew bytes (0xE0..0xFA) are invalid UTF-8 sequences
        // and immediately fail strict decoding, falling through cleanly to windows-1255.
        val strictUtf8 = tryStrictUtf8Decode(bytes)
        if (strictUtf8 != null) {
            val hasHebrewUnicode = strictUtf8.any { it in '\u0590'..'\u05FF' }
            if (hasHebrewUnicode || UTF8_META_REGEX.containsMatchIn(strictUtf8.take(1024))) {
                return strictUtf8
            }
        }
        return String(bytes, WINDOWS_1255)
    }

    private fun tryStrictUtf8Decode(bytes: ByteArray): String? = runCatching {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()

    /**
     * Inspects a Gezer HTML response to distinguish authenticated exam pages from
     * expired-session login forms and invalid-credential login errors.
     */
    fun inspectAuthState(html: String): GezerAuthPageState {
        if (html.isBlank()) return GezerAuthPageState.SessionExpired
        val doc = Jsoup.parse(html)
        val hasLoginForm = doc.selectFirst("form[action*=main.php] input[name=pass]") != null ||
            (doc.selectFirst("input[name=username]") != null && doc.selectFirst("input[name=pass]") != null)
        if (!hasLoginForm) {
            return GezerAuthPageState.Authenticated
        }

        val errorText = doc.selectFirst("#errorfound")?.text()?.trim().orEmpty()
        if (errorText.contains("כניסה שגויה")) {
            return GezerAuthPageState.InvalidCredentials(errorText)
        }
        val hasMissingFieldPrompt = errorText.isBlank() ||
            errorText.contains("נמצאו שגיאות במילוי השדות") ||
            doc.selectFirst("#usernameerror, #passerror, #iderror") != null
        return if (hasMissingFieldPrompt) {
            GezerAuthPageState.SessionExpired
        } else {
            GezerAuthPageState.InvalidCredentials(errorText)
        }
    }

    /**
     * Parses either `main.php` (current + previous semester) or
     * `crslist.php?moresemesters=1&isheb=1` (historical semesters).
     */
    fun parseExamListPage(
        html: String,
        baseSemesterOrder: Int = 0,
    ): List<ParsedGezerSemester> {
        val doc = Jsoup.parse(html)
        val forms = doc.select("form[action*=tiflink.php]")
        val semesters = mutableListOf<ParsedGezerSemester>()
        val seenIds = HashMap<String, Int>()

        forms.forEachIndexed { formIdx, form ->
            val semesterOrder = baseSemesterOrder + formIdx
            val headingText = findPrecedingSemesterHeading(form)
            val table = form.selectFirst("table")

            if (table == null) {
                val emptySpan = form.selectFirst("span.hebLargerText")?.text()?.trim().orEmpty()
                val cleanedTitle = emptySpan.replace(EMPTY_SEMESTER_SUFFIX_REGEX, "").trim()
                    .ifBlank { headingText.ifBlank { "Semester ${semesterOrder + 1}" } }
                semesters += ParsedGezerSemester(
                    semesterOrder = semesterOrder,
                    semesterTitle = cleanedTitle,
                    rows = emptyList(),
                )
                return@forEachIndexed
            }

            val semesterTitle = table.selectFirst("caption")?.text()?.trim().orEmpty()
                .ifBlank { headingText.ifBlank { "Semester ${semesterOrder + 1}" } }

            val parsedRows = mutableListOf<ParsedGezerExamRow>()
            var rowOrder = 0

            for (tr in table.select("tr")) {
                if (tr.selectFirst("th[scope=col]") != null) continue
                // Column 0 is <th scope="row">, remaining columns are <td>
                val cells = tr.select("> th, > td")
                if (cells.size < 6) continue

                val courseNumber = cleanCellText(cells[0].text())
                val courseName = cleanCellText(cells[1].text())
                if (courseNumber.isEmpty() && courseName.isEmpty()) continue

                val groupNumber = cleanCellText(cells[2].text())
                val examPeriod = cleanCellText(cells[3].text())
                val moed = cleanCellText(cells[4].text())
                val examDateText = cleanCellText(cells[5].text())
                val examDateEpochDay = parseExamDateEpochDay(examDateText)

                // Column 6: Exam notebook / scan status
                val notebookCell = cells.getOrNull(6)
                val scanInput = notebookCell?.selectFirst("input[type=submit][name^=ex]")
                val scanInputName: String?
                val scanInputValue: String?
                val notebookStatus: String
                val notebookStatusText: String

                if (scanInput != null) {
                    scanInputName = scanInput.attr("name").trim().takeIf { it.isNotEmpty() }
                    scanInputValue = scanInput.attr("value").trim().ifBlank { "קובץ המחברת" }
                    notebookStatus = ExamNotebookStatus.AVAILABLE
                    notebookStatusText = scanInputValue
                } else {
                    scanInputName = null
                    scanInputValue = null
                    val rawNotebookText = cleanCellText(notebookCell?.text().orEmpty())
                    notebookStatusText = rawNotebookText
                    notebookStatus = when {
                        rawNotebookText.contains("חשיפת בחינה") -> ExamNotebookStatus.LECTURER_VIEWING
                        rawNotebookText.contains("טרם התקיימה") -> ExamNotebookStatus.UPCOMING
                        rawNotebookText.contains("טרם נסרקה") -> ExamNotebookStatus.NOT_SCANNED
                        else -> ExamNotebookStatus.NONE
                    }
                }

                // Column 7: Grades / questionnaire status
                val gradeCell = cells.getOrNull(7)
                val rawGradeText = cleanCellText(gradeCell?.text().orEmpty())
                val examGradeText = EXAM_GRADE_REGEX.find(rawGradeText)?.groupValues?.getOrNull(1)
                val finalGradeText = FINAL_GRADE_REGEX.find(rawGradeText)?.groupValues?.getOrNull(1)
                val examGradeValue = examGradeText?.toDoubleOrNull()
                val finalGradeValue = finalGradeText?.toDoubleOrNull()

                val gradeStatus = when {
                    examGradeText != null || finalGradeText != null -> ExamGradeStatus.GRADED
                    rawGradeText.contains("לא דווח") -> ExamGradeStatus.NOT_REPORTED
                    else -> ExamGradeStatus.PENDING
                }
                val gradeStatusText = when (gradeStatus) {
                    ExamGradeStatus.GRADED -> ""
                    else -> rawGradeText
                }

                // Column 10 (may be omitted on ungraded rows): grade publication timestamp
                val publishedAtText = cleanCellText(cells.getOrNull(10)?.text().orEmpty())
                val publishedAtEpochMs = parsePublishedAtEpochMs(publishedAtText)

                val baseId = buildDeterministicRowId(
                    semesterTitle = semesterTitle,
                    courseNumber = courseNumber,
                    groupNumber = groupNumber,
                    examPeriod = examPeriod,
                    moed = moed,
                    examDateText = examDateText,
                )
                val occurrence = seenIds.getOrDefault(baseId, 0)
                seenIds[baseId] = occurrence + 1
                val uniqueId = if (occurrence == 0) baseId else "$baseId#$occurrence"

                parsedRows += ParsedGezerExamRow(
                    id = uniqueId,
                    semesterOrder = semesterOrder,
                    semesterTitle = semesterTitle,
                    courseNumber = courseNumber,
                    courseName = courseName,
                    groupNumber = groupNumber,
                    examPeriod = examPeriod,
                    moed = moed,
                    examDateText = examDateText,
                    examDateEpochDay = examDateEpochDay,
                    notebookStatus = notebookStatus,
                    notebookStatusText = notebookStatusText,
                    scanInputName = scanInputName,
                    scanInputValue = scanInputValue,
                    examGradeText = examGradeText,
                    examGradeValue = examGradeValue,
                    finalGradeText = finalGradeText,
                    finalGradeValue = finalGradeValue,
                    gradeStatus = gradeStatus,
                    gradeStatusText = gradeStatusText,
                    publishedAtText = publishedAtText,
                    publishedAtEpochMs = publishedAtEpochMs,
                    rowOrder = rowOrder++,
                )
            }

            semesters += ParsedGezerSemester(
                semesterOrder = semesterOrder,
                semesterTitle = semesterTitle,
                rows = parsedRows,
            )
        }

        return semesters
    }

    /**
     * Parses the Step-1 `tiflink.php` confirmation page to extract the `exam.php` POST form
     * (`toopen:...` submit button + `expars` hidden input).
     */
    fun parseTiflinkPdfForm(html: String): ParsedGezerPdfForm? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html)
        val form = doc.selectFirst("form[action*=exam.php]") ?: return null
        val actionPath = form.attr("action").trim().ifBlank { "exam.php" }
        val submit = form.selectFirst("input[type=submit][name^=toopen]")
            ?: form.selectFirst("input[type=submit]")
            ?: return null
        val submitName = submit.attr("name").trim().takeIf { it.isNotEmpty() } ?: return null
        val submitValue = submit.attr("value").trim().ifBlank { "הורדה כקובץ PDF" }
        val expars = form.selectFirst("input[name=expars]")?.attr("value")?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null

        return ParsedGezerPdfForm(
            actionPath = actionPath,
            submitName = submitName,
            submitValue = submitValue,
            expars = expars,
        )
    }

    /**
     * Locates the `%PDF-` magic header within the first 1024 bytes when preceded only by
     * optional UTF-8 BOM and/or ASCII whitespace (BGU Gezer's PHP `exam.php` emits
     * `0x20 0x0D 0x0A` before `%PDF-1.2`). Returns the byte offset of `%PDF-`, or `-1`
     * if non-whitespace (such as HTML) precedes it or the signature is missing.
     */
    fun findPdfHeaderOffset(bytes: ByteArray, length: Int = bytes.size): Int {
        val limit = minOf(length, bytes.size, 1024)
        if (limit < 5) return -1
        var idx = 0
        if (limit >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            idx = 3
        }
        while (idx <= limit - 5) {
            val b = bytes[idx].toInt() and 0xFF
            if (b == '%'.code &&
                bytes[idx + 1] == 'P'.code.toByte() &&
                bytes[idx + 2] == 'D'.code.toByte() &&
                bytes[idx + 3] == 'F'.code.toByte() &&
                bytes[idx + 4] == '-'.code.toByte()
            ) {
                return idx
            }
            if (b == 0x20 || b == 0x09 || b == 0x0A || b == 0x0D || b == 0x00) {
                idx++
            } else {
                return -1
            }
        }
        return -1
    }

    /**
     * Verifies the `%PDF-` magic header (allowing BGU Gezer's leading whitespace) so HTML
     * error pages are never cached as `.pdf` files.
     */
    fun isValidPdfHeader(bytes: ByteArray, length: Int = bytes.size): Boolean =
        findPdfHeaderOffset(bytes, length) >= 0

    fun parseExamDateEpochDay(dateText: String): Long? {
        val trimmed = dateText.trim()
        if (trimmed.isEmpty() || trimmed == "טרם שובצה" || trimmed == "עבודה") return null
        return runCatching {
            LocalDate.parse(trimmed, EXAM_DATE_FORMATTER).toEpochDay()
        }.getOrNull()
    }

    fun parsePublishedAtEpochMs(publishedAtText: String): Long {
        val trimmed = publishedAtText.trim()
        if (trimmed.isEmpty()) return 0L
        return runCatching {
            LocalDateTime.parse(trimmed, PUBLISHED_AT_FORMATTER)
                .atZone(ISRAEL_ZONE)
                .toInstant()
                .toEpochMilli()
        }.getOrDefault(0L)
    }

    private fun findPrecedingSemesterHeading(form: org.jsoup.nodes.Element): String {
        var sibling = form.previousElementSibling()
        var steps = 0
        while (sibling != null && steps < 4) {
            if (sibling.tagName().equals("h3", ignoreCase = true)) {
                return cleanCellText(sibling.text())
            }
            sibling = sibling.previousElementSibling()
            steps++
        }
        return ""
    }

    private fun cleanCellText(raw: String): String =
        raw.replace('\u00A0', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun buildDeterministicRowId(
        semesterTitle: String,
        courseNumber: String,
        groupNumber: String,
        examPeriod: String,
        moed: String,
        examDateText: String,
    ): String = listOf(
        semesterTitle,
        courseNumber,
        groupNumber,
        examPeriod,
        moed,
        examDateText,
    ).joinToString("|") { it.trim() }
}
